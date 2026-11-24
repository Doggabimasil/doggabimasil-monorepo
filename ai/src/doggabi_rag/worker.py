"""One protocol request per process; no HTTP server, replay, or diagnostic output.

Protocol 1 is the Korean request. Protocol 2 adds `language`: a Korean question (or language "ko") runs
exactly as protocol 1, and any other question passes through the language edge around the same pipeline.
"""

import contextlib
from datetime import datetime, timezone
import json
import os
import re
import sys
import time
from uuid import UUID

from .provider import set_deadline, usage_snapshot, provider_error
from .settings import IDENTITY, _invalid_constant, _unique_object, load_settings, read_document


MAX_INPUT_BYTES = 65536
MAX_OUTPUT_BYTES = 131072
REQUEST_FIELDS = {"protocolVersion", "requestId", "siteId", "storyId", "question", "recentTurns", "deadlineAt"}
ERRORS = {"AI_TIMEOUT", "AI_PROVIDER_FAILED", "AI_PROVIDER_UNAVAILABLE", "AI_PROVIDER_RATE_LIMITED", "AI_SOURCE_VALIDATION_FAILED", "AI_CONTEXT_UNAVAILABLE"}
STATUSES = {"ANSWERED", "PARTIAL", "INSUFFICIENT_EVIDENCE", "REFUSED", "NEEDS_CLARIFICATION"}
UTC_TIMESTAMP = re.compile(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?Z\Z")


class SourceValidationError(ValueError):
    pass


def _identity(value):
    if not isinstance(value, str) or not IDENTITY.fullmatch(value):
        raise ValueError("Invalid protocol identity")
    return value


def _request_deadline(request):
    if not isinstance(request, dict) or type(request.get("protocolVersion")) is not int:
        raise ValueError("Invalid protocol object")
    version = request["protocolVersion"]
    if version not in (1, 2):
        raise ValueError("Unsupported protocol version")
    if set(request) != (REQUEST_FIELDS | {"language"} if version == 2 else REQUEST_FIELDS):
        raise ValueError("Invalid protocol object")
    language = request["language"] if version == 2 else "ko"
    if language != "ko":
        # The answer languages are the registered packs; a Korean request never loads them.
        from ._languages import CODES
        if language not in CODES:
            raise ValueError("Unsupported answer language")
    for field in ("requestId", "siteId", "storyId"):
        _identity(request[field])
    if str(UUID(request["requestId"])) != request["requestId"].lower():
        raise ValueError("Request ID must be a canonical UUID")
    question = request["question"]
    if not isinstance(question, str) or len(question) > 4000:
        raise ValueError("Invalid question")
    question.encode("utf-8")  # Reject escaped lone surrogates before model transport.
    normalized = " ".join(question.split())
    if not 1 <= len(normalized) <= 500 or any(ord(c) < 32 or 127 <= ord(c) <= 159 for c in normalized):
        raise ValueError("Invalid question bounds")
    turns = request["recentTurns"]
    if not isinstance(turns, list) or len(turns) > 10:
        raise ValueError("Invalid recent context")
    # Context-capable engines validate the individual turns after runtime selection.
    deadline_at = request["deadlineAt"]
    if not isinstance(deadline_at, str) or not UTC_TIMESTAMP.fullmatch(deadline_at):
        raise ValueError("A UTC protocol deadline is required")
    deadline = datetime.fromisoformat(deadline_at.replace("Z", "+00:00"))
    remaining = (deadline - datetime.now(timezone.utc)).total_seconds()
    if remaining <= 0:
        raise TimeoutError("The protocol deadline has expired")
    return time.monotonic() + min(15, remaining), normalized, language


def _usage(engine):
    if engine is None:
        return {"generationCalls": None, "embeddingCalls": None, "totalTokens": None}
    return usage_snapshot()


def response(result=None, error=None, engine=None, version=1):
    if error is not None and error not in ERRORS:
        error = "AI_PROVIDER_FAILED"
    return {"protocolVersion": version, "result": None if error else result, "error": error, "usage": _usage(engine)}


def _version(request):
    """The envelope answers in the caller's protocol, even when the request itself is rejected."""
    return 2 if isinstance(request, dict) and request.get("protocolVersion") == 2 else 1


def _localized(result, question, korean_question, language, settings, manifest):
    """Re-voice the validated Korean result; kinds, order and evidence stay exactly as validated."""
    from . import _lang
    references = []
    for sentence in result["sentences"]:
        for ref in sentence.get("evidence", []):
            text = manifest["chunks"][ref["chunkId"]]["anchors"][ref["anchorId"]].get("text")
            if isinstance(text, str) and text not in references:
                references.append(text)
    texts = _lang.localize(result["sentences"], question, korean_question, settings.site_id, language, references)
    korean = " ".join(sentence["text"] for sentence in result["sentences"])
    sentences = [{**sentence, "text": text} for sentence, text in zip(result["sentences"], texts)]
    return {**result, "sentences": sentences, "language": language,
            "sourceQuestion": korean_question, "sourceAnswer": korean}


def _public_result(outcome, settings, manifest):
    """Expose only backend-reviewed sentence/evidence IDs; discard internal traces."""
    result = outcome.get("result")
    if not isinstance(result, dict) or result.get("status") not in STATUSES:
        raise SourceValidationError("Invalid result status")
    raw_sentences = result.get("sentences")
    retrieval = outcome.get("retrieval")
    matches = retrieval.get("matches", []) if isinstance(retrieval, dict) else []
    if not isinstance(raw_sentences, list) or not 1 <= len(raw_sentences) <= 3 or not isinstance(matches, list) or len(matches) > 4:
        raise SourceValidationError("Invalid result bounds")
    retrieved = []
    for match in matches:
        if not isinstance(match, dict):
            raise SourceValidationError("Invalid retrieval result")
        identity = match.get("chunk_id")
        if not isinstance(identity, str) or identity in retrieved or identity not in manifest["chunks"]:
            raise SourceValidationError("Unexpected retrieved chunk")
        chunk = manifest["chunks"][identity]
        if chunk.get("siteId") != settings.site_id or chunk.get("storyId") != settings.story_id:
            raise SourceValidationError("Retrieved chunk is outside the current story")
        retrieved.append(identity)
    sentences, facts, limits, generals = [], 0, 0, 0
    for item in raw_sentences:
        if not isinstance(item, dict):
            raise SourceValidationError("Invalid sentence")
        kind, text = item.get("kind"), item.get("text")
        if (not isinstance(text, str) or not text.strip() or len(text) > 1500
                or any(ord(c) < 32 or 127 <= ord(c) <= 159 for c in text)
                or re.search(r"[.!?。！？]\s+\S", text)):
            raise SourceValidationError("Invalid sentence text")
        # The persona answers in Korean whatever language a visitor asks it to use ("일본어로 답해 줘");
        # other languages are produced only by the language edge, from a validated Korean sentence.
        if not re.search("[가-힣]", text) or re.search("[\u3040-\u30ff]", text):
            raise SourceValidationError("The pipeline answer is not Korean")
        text.encode("utf-8")
        sentence = {"kind": kind, "text": text}
        citations = item.get("citations", [])
        if kind == "fact":
            facts += 1
            if not isinstance(citations, list) or not 1 <= len(citations) <= 10:
                raise SourceValidationError("Fact sentence needs bounded evidence")
            evidence, seen = [], set()
            for citation in citations:
                if not isinstance(citation, dict):
                    raise SourceValidationError("Invalid citation")
                cid, aid = citation.get("chunk_id"), citation.get("anchor_id")
                if (not isinstance(cid, str) or not isinstance(aid, str) or cid not in retrieved
                        or aid not in manifest["chunks"][cid]["anchors"] or (cid, aid) in seen):
                    raise SourceValidationError("Citation is outside retrieved reviewed evidence")
                seen.add((cid, aid))
                evidence.append({"chunkId": cid, "anchorId": aid})
            sentence["evidence"] = evidence
        elif kind in ("limitation", "general"):
            if kind == "limitation":
                limits += 1
            else:
                generals += 1
            if citations != []:
                raise SourceValidationError("Uncited sentences cannot cite historical evidence")
        else:
            raise SourceValidationError("Unexpected sentence kind")
        sentences.append(sentence)
    status = result["status"]
    if generals and status != "ANSWERED":
        raise SourceValidationError("General sentences belong only to answered results")
    if ((status == "ANSWERED" and (not (facts or generals) or limits))
            or (status == "PARTIAL" and (not facts or not limits))
            or (status not in {"ANSWERED", "PARTIAL"} and (facts or not limits))):
        raise SourceValidationError("Sentence kinds do not match result status")
    return {"status": status, "sentences": sentences, "retrievedChunkIds": retrieved,
            "contentVersion": settings.content_version}


def _run(request):
    engine, deadline, version = None, None, _version(request)
    try:
        deadline, question, language = _request_deadline(request)
        settings = load_settings()
        if request["siteId"] != settings.site_id or request["storyId"] != settings.story_id:
            raise ValueError("Request site or story differs from runtime configuration")
        manifest = read_document(settings.manifest_path)
        if time.monotonic() >= deadline:
            raise TimeoutError("Configuration exceeded the protocol deadline")
        set_deadline(deadline)
        # Do not import planner/contract, read their topic registry, or create a cache
        # until protocol, configuration, context support, and deadline are accepted.
        from ._planner import create_engine
        engine = create_engine()
        if request["recentTurns"] and not getattr(engine, "supports_context", False):
            return response(error="AI_CONTEXT_UNAVAILABLE", version=version)
        if time.monotonic() >= deadline:
            raise TimeoutError("Engine initialization exceeded the protocol deadline")
        turns = None
        if getattr(engine, "supports_context", False):
            from ._grounded import validate_turns
            try:
                turns = validate_turns(request["recentTurns"])
            except ValueError:
                return response(error="AI_CONTEXT_UNAVAILABLE", version=version)
        korean_question = question
        if version == 2:
            from . import _lang
            language = _lang.answer_language(language, question)
            if language != "ko":
                fixed = _lang.fixed_reply(question, settings.site_id, language)
                if fixed is not None:
                    return response(result={
                        "status": "ANSWERED", "sentences": [{"kind": "general", "text": text} for text in fixed],
                        "retrievedChunkIds": [], "contentVersion": settings.content_version, "language": language,
                        "sourceQuestion": question, "sourceAnswer": " ".join(fixed)}, engine=engine, version=version)
                korean_question = _lang.translate_question(question, settings.site_id, language)
                if time.monotonic() >= deadline:
                    raise TimeoutError("Question translation exceeded the protocol deadline")
        outcome = (engine.answer(korean_question, recent_turns=turns) if turns is not None
                   else engine.answer(korean_question))
        if time.monotonic() >= deadline:
            raise TimeoutError("Late result discarded")
        if not isinstance(outcome, dict):
            raise SourceValidationError("Unexpected engine envelope")
        if outcome.get("state") != "LOCAL_RESULT_READY" or not isinstance(outcome.get("result"), dict):
            error = outcome.get("error")
            if error == "AI_OUTPUT_VALIDATION_FAILED":
                error = "AI_SOURCE_VALIDATION_FAILED"
            return response(error=error if error in ERRORS else provider_error(), engine=engine, version=version)
        result = _public_result(outcome, settings, manifest)
        if version == 2:
            result = (_localized(result, question, korean_question, language, settings, manifest)
                      if language != "ko" else {**result, "language": "ko"})
        if time.monotonic() >= deadline:
            raise TimeoutError("Late result discarded")
        return response(result=result, engine=engine, version=version)
    except TimeoutError:
        return response(error="AI_TIMEOUT", engine=engine, version=version)
    except SourceValidationError:
        return response(error="AI_SOURCE_VALIDATION_FAILED", engine=engine, version=version)
    except Exception as failure:
        # A rendering the edge could not trust is a validation failure, never a provider outage.
        untrusted = type(failure).__name__ == "EdgeError"
        error = ("AI_TIMEOUT" if deadline is not None and time.monotonic() >= deadline
                 else "AI_SOURCE_VALIDATION_FAILED" if untrusted
                 else provider_error() if engine is not None else "AI_PROVIDER_FAILED")
        return response(error=error, engine=engine, version=version)


def run(request):
    """Return one public protocol envelope without emitting any engine diagnostics."""
    with open(os.devnull, "w") as sink, contextlib.redirect_stdout(sink), contextlib.redirect_stderr(sink):
        return _run(request)


def main():
    """Read bounded UTF-8 JSON stdin and write exactly one bounded JSON line."""
    started = time.monotonic()
    try:
        raw = sys.stdin.buffer.read(MAX_INPUT_BYTES + 1)
        if len(raw) > MAX_INPUT_BYTES:
            raise ValueError("Protocol input exceeds its size limit")
        request = json.loads(raw.decode("utf-8"), object_pairs_hook=_unique_object,
                             parse_constant=_invalid_constant)
        envelope = run(request)
        encoded = json.dumps(envelope, ensure_ascii=False, allow_nan=False, separators=(",", ":")).encode("utf-8") + b"\n"
        # Serialization is also within the worker's final acceptance window.
        if envelope["result"] is not None and (time.monotonic() >= started + 15
                or datetime.fromisoformat(request["deadlineAt"].replace("Z", "+00:00")) <= datetime.now(timezone.utc)):
            envelope = {**envelope, "result": None, "error": "AI_TIMEOUT"}
            encoded = json.dumps(envelope, separators=(",", ":")).encode("utf-8") + b"\n"
        if len(encoded) > MAX_OUTPUT_BYTES:
            envelope = response(error="AI_SOURCE_VALIDATION_FAILED", version=_version(request))
            encoded = json.dumps(envelope, separators=(",", ":")).encode("utf-8") + b"\n"
    except Exception:
        encoded = json.dumps(response(error="AI_PROVIDER_FAILED"), separators=(",", ":")).encode("utf-8") + b"\n"
    sys.stdout.buffer.write(encoded)
    sys.stdout.buffer.flush()


if __name__ == "__main__":
    main()
