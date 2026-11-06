"""Bounded, request-local Gemini HTTPS transport; no retries or private diagnostic bodies."""

import json
import math
import os
from pathlib import Path
import re
import http.client
import ssl
import queue
import threading
import stat
import time


ANSWER_MODEL = "gemini-3.5-flash-lite"
EMBED_MODEL = "gemini-embedding-2"
MAX_PAYLOAD_BYTES = 256 * 1024
MAX_RESPONSE_BYTES = 1024 * 1024
_deadline = None
_calls = {"generateContent": 0, "embedContent": 0}
_token_counts = []
_connection = None
_trace = []


def set_deadline(deadline):
    """Begin one worker request with an absolute monotonic deadline (at most 15s)."""
    global _deadline, _calls, _token_counts, _trace
    now = time.monotonic()
    if type(deadline) not in (int, float) or not math.isfinite(deadline) or not now < deadline <= now + 15:
        raise TimeoutError("Invalid or expired worker deadline")
    _close_connection()
    _trace = []
    _deadline = deadline
    _calls = {"generateContent": 0, "embedContent": 0}
    _token_counts = []


def usage_snapshot():
    """Count attempted transports, including attempts that raised before engine tracing."""
    value = {"generationCalls": _calls["generateContent"], "embeddingCalls": _calls["embedContent"],
             "totalTokens": sum(_token_counts) if all(type(n) is int and n >= 0 for n in _token_counts) else None}
    if _trace:
        value["providerCalls"] = [dict(event) for event in _trace]
    return value


def provider_error():
    """Expose a fixed failure category only; never provider messages or response bodies."""
    for event in reversed(_trace):
        if event["httpStatus"] == 429:
            return "AI_PROVIDER_RATE_LIMITED"
        if event["httpStatus"] in (500, 502, 503, 504):
            return "AI_PROVIDER_UNAVAILABLE"
    return "AI_PROVIDER_FAILED"


def load_key():
    """Use an injected key or an external owner-only 0600 key file; no profile lookup."""
    direct, filename = os.environ.get("GEMINI_API_KEY"), os.environ.get("GEMINI_API_KEY_FILE")
    if bool(direct) == bool(filename):
        raise ValueError("Configure exactly one Gemini credential source")
    if filename:
        path = Path(filename)
        if not path.is_absolute() or path.is_symlink() or not path.is_file():
            raise ValueError("Credential file must be an absolute regular file")
        path = path.resolve(strict=True)
        # Installed distributions have no repository-relative credential fallback.
        if any((directory / ".git").exists() for directory in (path.parent, *path.parents)):
            raise ValueError("Credential file must be outside a repository")
        descriptor = os.open(path, os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_NONBLOCK", 0))
        with os.fdopen(descriptor, "r", encoding="utf-8") as stream:
            info = os.fstat(stream.fileno())
            if (not stat.S_ISREG(info.st_mode) or stat.S_IMODE(info.st_mode) != 0o600
                    or info.st_uid != os.getuid()):
                raise ValueError("Credential file must be owned by this user with mode 0600")
            direct = stream.read(4097).strip()
        if direct.startswith("GEMINI_API_KEY="):
            direct = direct.partition("=")[2]
    if not isinstance(direct, str) or not re.fullmatch(r"(?:AQ\.|AIza)[A-Za-z0-9._-]{10,4000}", direct):
        raise ValueError("Invalid Gemini credential format")
    return direct


def _close_connection():
    global _connection
    if _connection is not None:
        _connection.close()
        _connection = None


def _remaining(deadline):
    value = deadline - time.monotonic()
    if value <= 0:
        raise TimeoutError("Gemini request exceeded the worker deadline")
    return value


def _connect(connection, deadline):
    """Bound DNS as well as TLS; an abandoned daemon cannot send or retain a late connection."""
    result = queue.Queue(maxsize=1)
    abandoned = threading.Event()
    def connect():
        try:
            connection.connect()
            result.put(None)
        except BaseException as error:
            result.put(error)
        finally:
            if abandoned.is_set():
                connection.close()
    thread = threading.Thread(target=connect, name="rag-provider-connect", daemon=True)
    thread.start()
    try:
        error = result.get(timeout=min(5, _remaining(deadline)))
    except queue.Empty:
        abandoned.set()
        connection.close()
        if time.monotonic() >= deadline:
            raise TimeoutError("Gemini request deadline expired during connection") from None
        raise OSError("Gemini connection unavailable") from None
    if error is not None:
        if isinstance(error, TimeoutError) and time.monotonic() < deadline:
            raise OSError("Gemini connection unavailable") from None
        raise error


def _exchange(path, body, key, deadline):
    """Reuse TLS only inside this worker request; a broken connection is never replayed."""
    global _connection
    reused = _connection is not None
    try:
        if _connection is None:
            _connection = http.client.HTTPSConnection("generativelanguage.googleapis.com",
                    timeout=min(5, _remaining(deadline)), context=ssl.create_default_context())
            _connect(_connection, deadline)
        _connection.sock.settimeout(_remaining(deadline))
        _connection.request("POST", path, body=body, headers={
            "Content-Type": "application/json", "x-goog-api-key": key})
        _connection.sock.settimeout(_remaining(deadline))
        wire_socket = _connection.sock
        response = _connection.getresponse()
        declared = response.getheader("Content-Length")
        if declared is not None and (not declared.isdigit() or int(declared) > MAX_RESPONSE_BYTES):
            raise ValueError("Gemini response size is invalid")
        output = bytearray()
        while True:
            if response.isclosed():
                break
            wire_socket.settimeout(_remaining(deadline))
            data = response.read1(min(65536, MAX_RESPONSE_BYTES + 1 - len(output)))
            if not data:
                break
            output.extend(data)
            if len(output) > MAX_RESPONSE_BYTES:
                raise ValueError("Gemini response exceeded its size limit")
        if declared is not None and len(output) != int(declared):
            raise ValueError("Incomplete Gemini response")
        _remaining(deadline)
        status = response.status
        if response.will_close:
            _close_connection()
        return status, bytes(output), reused
    except BaseException:
        _close_connection()
        raise


def post(model, method, payload, key, *, timeout_seconds=15):
    """Make one non-retrying, allowlisted call within this request's shared budget."""
    if (model, method) not in ((ANSWER_MODEL, "generateContent"), (EMBED_MODEL, "embedContent")):
        raise ValueError("Unsupported Gemini model or method")
    if (type(timeout_seconds) not in (int, float) or not math.isfinite(timeout_seconds)
            or not 0 < timeout_seconds <= 20 or not isinstance(payload, dict)):
        raise ValueError("Invalid Gemini request bounds")
    if _deadline is None:
        raise RuntimeError("A worker deadline is required before calling Gemini")
    remaining = min(timeout_seconds, _deadline - time.monotonic())
    if remaining <= 0:
        raise TimeoutError("The worker deadline has expired")
    if _calls[method] >= (2 if method == "generateContent" else 1):
        raise RuntimeError("The request model call budget is exhausted")
    if not isinstance(key, str) or not re.fullmatch(r"(?:AQ\.|AIza)[A-Za-z0-9._-]{10,4000}", key):
        raise ValueError("Invalid Gemini credential format")
    body = json.dumps(payload, ensure_ascii=False, allow_nan=False, separators=(",", ":")).encode("utf-8")
    if len(body) > MAX_PAYLOAD_BYTES:
        raise ValueError("Gemini payload exceeded its size limit")
    started = time.monotonic()
    if started >= _deadline:
        raise TimeoutError("The worker deadline expired before transport")
    _calls[method] += 1
    token_index = len(_token_counts)
    _token_counts.append(None)
    event = {"stage": "embedding" if method == "embedContent" else "planning" if _calls[method] == 1 else "answer",
             "elapsedMs": 0, "httpStatus": None, "outcome": "transport_failed", "connectionReused": _connection is not None}
    _trace.append(event)
    meta = {"model": model, "method": method, "attempts": 1, "automatic_retries": 0}
    try:
        try:
            status, raw, reused = _exchange(f"/v1beta/models/{model}:{method}", body, key,
                                            min(_deadline, started + remaining))
            meta.update({"http_status": status, "connection_reused": reused})
            event.update({"httpStatus": status, "connectionReused": reused})
        except TimeoutError:
            event["outcome"] = "timeout"
            raise
        except (OSError, http.client.HTTPException):
            return {**meta, "elapsed_ms": round((time.monotonic() - started) * 1000), "status": "transport_failed"}, None
        except ValueError:
            event["outcome"] = "invalid_response"
            return {**meta, "elapsed_ms": round((time.monotonic() - started) * 1000), "status": "invalid_http_response"}, None
        _remaining(_deadline)
        if status != 200:
            # Do not parse or retain error bodies, which may echo prompts or credentials.
            event["outcome"] = "api_failed"
            return {**meta, "elapsed_ms": round((time.monotonic() - started) * 1000), "status": "api_failed"}, None
        try:
            response = json.loads(raw)
        except (ValueError, UnicodeError):
            event["outcome"] = "invalid_response"
            return {**meta, "elapsed_ms": round((time.monotonic() - started) * 1000), "status": "invalid_json_response"}, None
        if not isinstance(response, dict) or "error" in response:
            event["outcome"] = "invalid_response"
            return {**meta, "elapsed_ms": round((time.monotonic() - started) * 1000), "status": "invalid_json_response"}, None
        usage = response.get("usageMetadata", response.get("usage"))
        tokens = usage.get("totalTokenCount") if isinstance(usage, dict) else None
        if type(tokens) is int and tokens >= 0:
            _token_counts[token_index] = tokens
        event["outcome"] = "response_received"
        return {**meta, "elapsed_ms": round((time.monotonic() - started) * 1000), "status": "response_received"}, response
    except TimeoutError:
        event["outcome"] = "timeout"
        raise
    finally:
        event["elapsedMs"] = round((time.monotonic() - started) * 1000)
