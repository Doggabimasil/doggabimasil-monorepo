"""Bounded Gemini curl transport; request text and credentials stay off argv and disk."""

import json
import math
import os
from pathlib import Path
import re
import selectors
import stat
import subprocess
import time


ANSWER_MODEL = "gemini-3.5-flash-lite"
EMBED_MODEL = "gemini-embedding-2"
MAX_PAYLOAD_BYTES = 256 * 1024
MAX_RESPONSE_BYTES = 1024 * 1024
_deadline = None
_calls = {"generateContent": 0, "embedContent": 0}
_token_counts = []


def set_deadline(deadline):
    """Begin one worker request with an absolute monotonic deadline (at most 15s)."""
    global _deadline, _calls, _token_counts
    now = time.monotonic()
    if type(deadline) not in (int, float) or not math.isfinite(deadline) or not now < deadline <= now + 15:
        raise TimeoutError("Invalid or expired worker deadline")
    _deadline = deadline
    _calls = {"generateContent": 0, "embedContent": 0}
    _token_counts = []


def usage_snapshot():
    """Count attempted transports, including attempts that raised before engine tracing."""
    return {"generationCalls": _calls["generateContent"], "embeddingCalls": _calls["embedContent"],
            "totalTokens": sum(_token_counts) if all(type(n) is int and n >= 0 for n in _token_counts) else None}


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


def _exchange(arguments, config, deadline):
    """Pump bounded pipes without writing prompts, responses, or secrets to files."""
    output, offset = bytearray(), 0
    with subprocess.Popen(arguments, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                          stderr=subprocess.DEVNULL) as process:
        try:
            with selectors.DefaultSelector() as selector:
                os.set_blocking(process.stdin.fileno(), False)
                os.set_blocking(process.stdout.fileno(), False)
                selector.register(process.stdin, selectors.EVENT_WRITE)
                selector.register(process.stdout, selectors.EVENT_READ)
                while selector.get_map():
                    remaining = deadline - time.monotonic()
                    if remaining <= 0:
                        raise TimeoutError("Gemini request exceeded the worker deadline")
                    for event, _mask in selector.select(remaining):
                        if event.fileobj is process.stdin:
                            try:
                                offset += os.write(process.stdin.fileno(), config[offset:offset + 65536])
                            except BrokenPipeError:
                                offset = len(config)
                            if offset == len(config):
                                selector.unregister(process.stdin)
                                process.stdin.close()
                        else:
                            data = os.read(process.stdout.fileno(), min(65536, MAX_RESPONSE_BYTES + 1 - len(output)))
                            if not data:
                                selector.unregister(process.stdout)
                            else:
                                output.extend(data)
                                if len(output) > MAX_RESPONSE_BYTES:
                                    raise ValueError("Gemini response exceeded its size limit")
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise TimeoutError("Gemini response arrived after the worker deadline")
                return process.wait(timeout=remaining), bytes(output)
        finally:
            if process.poll() is None:
                process.kill()
            process.wait()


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
    body = json.dumps(payload, ensure_ascii=False, allow_nan=False, separators=(",", ":"))
    if len(body.encode("utf-8")) > MAX_PAYLOAD_BYTES:
        raise ValueError("Gemini payload exceeded its size limit")
    # curl reads the secret header AND JSON request from stdin config, never argv.
    config = ("header = " + json.dumps("x-goog-api-key: " + key) + "\n"
              + "data-binary = " + json.dumps(body, ensure_ascii=False) + "\n").encode("utf-8")
    url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:{method}"
    arguments = ["curl", "--disable", "--silent", "--show-error", "--proto", "=https",
                 "--connect-timeout", str(min(5, remaining)), "--max-time", str(remaining),
                 "--max-filesize", str(MAX_RESPONSE_BYTES), "--request", "POST", url,
                 "--header", "Content-Type: application/json", "--config", "-",
                 "--write-out", "\n%{http_code}"]
    started = time.monotonic()
    if started >= _deadline:
        raise TimeoutError("The worker deadline expired before transport")
    _calls[method] += 1
    token_index = len(_token_counts)
    _token_counts.append(None)
    meta = {"model": model, "method": method, "attempts": 1, "automatic_retries": 0}
    try:
        code, raw = _exchange(arguments, config, min(_deadline, started + remaining))
    except subprocess.TimeoutExpired as exc:
        raise TimeoutError("The Gemini call exceeded its deadline") from exc
    meta["elapsed_ms"] = round((time.monotonic() - started) * 1000)
    if time.monotonic() >= _deadline or code == 28:
        raise TimeoutError("The Gemini call exceeded its deadline")
    if code:
        return {**meta, "status": "transport_failed", "curl_exit": code}, None
    body_bytes, separator, status = raw.rpartition(b"\n")
    if not separator or not status.isdigit():
        return {**meta, "status": "invalid_http_response"}, None
    meta["http_status"] = int(status)
    try:
        response = json.loads(body_bytes)
    except (ValueError, UnicodeError):
        return {**meta, "status": "invalid_json_response"}, None
    if not isinstance(response, dict):
        return {**meta, "status": "invalid_json_response"}, None
    if status != b"200" or "error" in response:
        # Provider error bodies may echo user content or credentials: never retain them.
        return {**meta, "status": "api_failed"}, None
    usage = response.get("usageMetadata", response.get("usage"))
    tokens = usage.get("totalTokenCount") if isinstance(usage, dict) else None
    if type(tokens) is int and tokens >= 0:
        _token_counts[token_index] = tokens
    return {**meta, "status": "response_received"}, response
