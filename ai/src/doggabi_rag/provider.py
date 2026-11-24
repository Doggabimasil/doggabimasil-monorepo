"""Bounded, request-local provider transport; no same-provider retries or private diagnostic bodies."""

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
from . import _openai
from ._transport import ConnectTimeout, phase


ANSWER_MODEL = "gemini-3.5-flash-lite"
EMBED_MODEL = _openai.EMBED_MODEL
MAX_PAYLOAD_BYTES = 256 * 1024
MAX_RESPONSE_BYTES = 1024 * 1024
_deadline = None
_calls = {"generateContent": 0, "embedContent": 0}
_token_counts = []
_connection = None
_trace = []
_logical_generation_calls = 0
# Language-edge calls (question translation, answer localization) sit outside the core two-call budget:
# at most two attempts per stage, so a Korean request can never spend them.
EDGE_STAGES = ('question_translation', 'answer_localization')
_edge_calls = {}
_edge_transports = 0


def set_deadline(deadline):
    """Begin one worker request with an absolute monotonic deadline (at most 15s)."""
    global _deadline, _calls, _token_counts, _trace, _logical_generation_calls, _edge_calls, _edge_transports
    now = time.monotonic()
    if type(deadline) not in (int, float) or not math.isfinite(deadline) or not now < deadline <= now + 15:
        raise TimeoutError("Invalid or expired worker deadline")
    _close_connection()
    _openai.reset()
    _trace = []
    _deadline = deadline
    _calls = {"generateContent": 0, "embedContent": 0}
    _token_counts = []
    _logical_generation_calls = 0
    _edge_calls = {stage: 0 for stage in EDGE_STAGES}
    _edge_transports = 0


def remaining():
    """Seconds left before this request's shared deadline; zero when none is set."""
    return 0.0 if _deadline is None else _deadline - time.monotonic()


def usage_snapshot():
    """Count attempted transports, including attempts that raised before engine tracing."""
    value = {"generationCalls": _calls["generateContent"], "embeddingCalls": _calls["embedContent"],
             "totalTokens": sum(_token_counts) if all(type(n) is int and n >= 0 for n in _token_counts) else None}
    if _trace:
        value["providerCalls"] = [dict(event) for event in _trace]
    return value


def provider_error():
    """Expose a fixed failure category only; never provider messages or response bodies."""
    for event in _trace[-1:]:
        if event["httpStatus"] == 429:
            return "AI_PROVIDER_RATE_LIMITED"
        if event["httpStatus"] in (500, 502, 503, 504):
            return "AI_PROVIDER_UNAVAILABLE"
    return "AI_PROVIDER_FAILED"


def load_key():
    """Use an injected key or an external owner-only 0600 key file; no profile lookup."""
    if generation_provider() == 'openai':
        return _load_credential('OPENAI_API_KEY', r'sk-[A-Za-z0-9_-]{30,4000}')
    return _load_credential('GEMINI_API_KEY', r'(?:AQ\.|AIza)[A-Za-z0-9._-]{10,4000}')


def _load_credential(name, pattern):
    direct, filename = os.environ.get(name), os.environ.get(name + '_FILE')
    if bool(direct) == bool(filename):
        raise ValueError("Configure exactly one provider credential source")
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
        if direct.startswith(name + '='):
            direct = direct.partition("=")[2]
    if not isinstance(direct, str) or not re.fullmatch(pattern, direct):
        raise ValueError("Invalid provider credential format")
    return direct


def generation_provider():
    value = os.environ.get('RAG_GENERATION_PROVIDER', 'openai')
    if value not in ('gemini', 'openai'):
        raise ValueError('Unsupported generation provider')
    return value


# Capacity failures only: another provider has its own capacity and quota.
CAPACITY_STATUSES = (429, 500, 502, 503, 504)
# Time kept for the other provider inside the single 15s request deadline.
FALLBACK_RESERVE_SECONDS = 5.0


def fallback_provider():
    # Alternate generation providers require explicit configuration.
    default = 'none'
    value = os.environ.get('RAG_GENERATION_FALLBACK', default)
    if value not in ('none', 'gemini', 'openai') or value == generation_provider():
        raise ValueError('The generation fallback must be a different provider')
    return None if value == 'none' else value


def generation_order():
    """The server puts the fallback first while the primary provider's circuit is open."""
    order = os.environ.get('RAG_GENERATION_ORDER', 'primary-first')
    if order not in ('primary-first', 'fallback-first'):
        raise ValueError('Invalid generation order')
    primary, fallback = generation_provider(), fallback_provider()
    if fallback is None:
        return [primary]
    return [fallback, primary] if order == 'fallback-first' else [primary, fallback]


def _capacity_failure(meta):
    return meta.get('http_status') in CAPACITY_STATUSES or meta.get('status') == 'transport_failed'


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
        raise ConnectTimeout("Provider connection unavailable") from None
    if error is not None:
        if isinstance(error, TimeoutError) and time.monotonic() < deadline:
            raise ConnectTimeout("Provider connection unavailable") from error
        raise error


def _exchange(path, body, key, deadline, event=None):
    """Reuse TLS only inside this worker request; a broken connection is never replayed."""
    global _connection
    reused = _connection is not None
    event = {} if event is None else event
    try:
        if _connection is None:
            with phase(event, "connect"):
                _connection = http.client.HTTPSConnection("generativelanguage.googleapis.com",
                        timeout=min(5, _remaining(deadline)), context=ssl.create_default_context())
                _connect(_connection, deadline)
        _connection.sock.settimeout(_remaining(deadline))
        with phase(event, "send"):
            _connection.request("POST", path, body=body, headers={
                "Content-Type": "application/json", "x-goog-api-key": key})
        _connection.sock.settimeout(_remaining(deadline))
        wire_socket = _connection.sock
        with phase(event, "headers"):
            response = _connection.getresponse()
        with phase(event, "body"):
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


def post(model, method, payload, key, *, timeout_seconds=15, generation_stage=None):
    """One attempt per provider: a capacity failure may move once to the configured other provider."""
    global _logical_generation_calls
    # Validate before using or reserving the experiment's physical-attempt budget.
    if (model, method) not in ((ANSWER_MODEL, 'generateContent'), (EMBED_MODEL, 'embedContent')):
        raise ValueError('Unsupported provider operation')
    if (generation_stage not in (None, 'planning', 'answer') + EDGE_STAGES
            or (method != 'generateContent' and generation_stage is not None)):
        raise ValueError('Invalid generation stage')
    if (type(timeout_seconds) not in (int, float) or not math.isfinite(timeout_seconds)
            or not 0 < timeout_seconds <= 20 or _deadline is None):
        raise ValueError('Invalid provider deadline')
    if time.monotonic() >= _deadline:
        raise TimeoutError('The worker deadline has expired')
    order = generation_order()
    enabled = len(order) > 1
    if method == 'embedContent':
        return _attempt(model, method, payload, key, timeout_seconds=timeout_seconds,
                        use_openai=True, stage='embedding', max_generation=4 if enabled else 2)
    if generation_stage in EDGE_STAGES:
        # One provider per attempt: the caller's second attempt moves to the configured fallback, if any.
        if _edge_calls[generation_stage] >= 2:
            raise RuntimeError('The language edge call budget is exhausted')
        attempt = _edge_calls[generation_stage]
        _edge_calls[generation_stage] += 1
        return _attempt(model, method, payload, key, timeout_seconds=timeout_seconds,
                        use_openai=order[min(attempt, len(order) - 1)] == 'openai', stage=generation_stage,
                        max_generation=2 * len(EDGE_STAGES))
    if _logical_generation_calls >= 2:
        raise RuntimeError('The logical generation call budget is exhausted')
    stage = generation_stage or ('planning' if _logical_generation_calls == 0 else 'answer')
    _logical_generation_calls += 1
    # Planning must leave time for retrieval and the grounded answer, including replacement.
    overall_deadline = min(_deadline, time.monotonic() + min(timeout_seconds, 5.0 if stage == 'planning' else 15.0))
    primary_budget = overall_deadline - time.monotonic()
    if enabled:
        # Leave room for the replacement. The single shared 15s deadline is never renewed.
        primary_budget = min(3.0 if stage == 'planning' else 8.0,
                             max(.01, primary_budget - (2.0 if stage == 'planning' else FALLBACK_RESERVE_SECONDS)))
    try:
        meta, result = _attempt(model, method, payload, key, timeout_seconds=primary_budget,
                                use_openai=order[0] == 'openai', stage=stage, max_generation=4 if enabled else 2)
    except TimeoutError:
        if not enabled or time.monotonic() >= overall_deadline:
            raise
    else:
        # Invalid output and credential errors are not capacity failures and are never replaced.
        if not enabled or not _capacity_failure(meta):
            return meta, result
    remaining = overall_deadline - time.monotonic()
    if remaining <= 0:
        raise TimeoutError('The shared deadline has expired before replacement')
    return _attempt(model, method, payload, key, timeout_seconds=remaining,
                    use_openai=order[1] == 'openai', stage=stage, max_generation=4)


def _attempt(model, method, payload, key, *, timeout_seconds, use_openai, stage, max_generation):
    """Make one non-retrying, allowlisted call within this request's shared budget."""
    global _edge_transports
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
    # Edge and core transports are capped separately; usage still reports their sum.
    edge = stage in EDGE_STAGES
    used = _edge_transports if edge else _calls[method] - (_edge_transports if method == "generateContent" else 0)
    if used >= (max_generation if method == "generateContent" else 1):
        raise RuntimeError("The request model call budget is exhausted")
    if use_openai:
        key = _load_credential('OPENAI_API_KEY', r'sk-[A-Za-z0-9_-]{30,4000}')
        body = (_openai.embedding_body(payload["content"]["parts"][0]["text"])
                if method == "embedContent" else _openai.request_body(payload))
    else:
        # Resolve the fallback credential only when Gemini is actually attempted.
        if not isinstance(key, str) or not re.fullmatch(r"(?:AQ\.|AIza)[A-Za-z0-9._-]{10,4000}", key):
            key = _load_credential('GEMINI_API_KEY', r'(?:AQ\.|AIza)[A-Za-z0-9._-]{10,4000}')
        body = json.dumps(payload, ensure_ascii=False, allow_nan=False, separators=(",", ":")).encode("utf-8")
    if len(body) > MAX_PAYLOAD_BYTES:
        raise ValueError("Gemini payload exceeded its size limit")
    started = time.monotonic()
    if started >= _deadline:
        raise TimeoutError("The worker deadline expired before transport")
    _calls[method] += 1
    if edge:
        _edge_transports += 1
    token_index = len(_token_counts)
    _token_counts.append(None)
    event = {"stage": stage, "provider": "openai" if use_openai else "gemini",
             "elapsedMs": 0, "httpStatus": None, "outcome": "transport_failed",
             "connectionReused": (_openai._connection if use_openai else _connection) is not None}
    _trace.append(event)
    meta = {"model": (EMBED_MODEL if method == "embedContent" else _openai.selected_model()) if use_openai else model, "method": method, "attempts": 1, "automatic_retries": 0}
    try:
        try:
            if use_openai:
                status, raw, reused = _openai.exchange(body, key, min(_deadline, started + remaining), _connect, event,
                    endpoint="/v1/embeddings" if method == "embedContent" else "/v1/responses")
            else:
                status, raw, reused = _exchange(f"/v1beta/models/{model}:{method}", body, key,
                                                min(_deadline, started + remaining), event)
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
            if use_openai:
                response = (_openai.normalize_embedding(response) if method == "embedContent"
                            else _openai.normalize(response))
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
