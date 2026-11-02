#!/usr/bin/env python3
"""Protocol v1 adapter for an independently maintained RAG engine. No API framework or model SDK."""
import contextlib
import importlib
import inspect
import json
import os
from pathlib import Path
import sys


def run(request):
    engine = None
    try:
        if set(request) != {"protocolVersion", "requestId", "siteId", "storyId", "question", "recentTurns", "deadlineAt"}:
            raise ValueError("Invalid protocol")
        if request["protocolVersion"] != 1 or request["siteId"] != os.environ.get("RAG_SITE_ID"):
            raise ValueError("Invalid site")
        if request["storyId"] != os.environ.get("RAG_STORY_ID"):
            raise ValueError("Invalid story")
        runtime = Path(os.environ["RAG_RUNTIME_DIR"])
        if not runtime.is_absolute() or not runtime.is_dir():
            raise ValueError("Invalid runtime")
        entry = os.environ.get("RAG_ENGINE_FACTORY", "question_planner:local_engine")
        module_name, separator, factory_name = entry.partition(":")
        if not separator or not all(part.isidentifier() for part in module_name.split(".")) or not factory_name.isidentifier():
            raise ValueError("Invalid factory")
        sys.path.insert(0, str(runtime))
        module = importlib.import_module(module_name)
        engine = getattr(module, factory_name)()
        # This adapter supports the current experiment's cache interface, but never its disk cache.
        # The change is isolated to this short-lived process; no RAG source file is edited.
        cache = engine.cache
        cache_module = sys.modules[type(cache).__module__]
        if not hasattr(cache, "directory") or not callable(getattr(cache_module, "write_json", None)):
            raise ValueError("Runtime needs an API-safe cache adapter")
        cache.directory = Path(os.devnull) / "disabled-query-cache"
        cache_module.write_json = lambda *args, **kwargs: None
        engine.capture_rejected_candidate = False
        parameters = inspect.signature(engine.answer).parameters
        if request["recentTurns"] and "recent_turns" not in parameters:
            return response(None, "AI_CONTEXT_UNAVAILABLE", engine)
        kwargs = {"recent_turns": request["recentTurns"]} if "recent_turns" in parameters else {}
        outcome = engine.answer(request["question"], **kwargs)
        if outcome.get("state") != "LOCAL_RESULT_READY" or not isinstance(outcome.get("result"), dict):
            error = outcome.get("error")
            return response(None, error if error in {"AI_TIMEOUT", "AI_SOURCE_VALIDATION_FAILED", "AI_CONTEXT_UNAVAILABLE"} else "AI_PROVIDER_FAILED", engine)
        result = outcome["result"]
        sentences = []
        for item in result["sentences"]:
            sentence = {"kind": item["kind"], "text": item["text"]}
            if item["kind"] == "fact":
                sentence["evidence"] = [{"chunkId": c["chunk_id"], "anchorId": c["anchor_id"]} for c in item["citations"]]
            sentences.append(sentence)
        retrieved = [item["chunk_id"] for item in (outcome.get("retrieval") or {}).get("matches", [])]
        answer = {"status": result["status"], "sentences": sentences, "retrievedChunkIds": retrieved,
                  "contentVersion": os.environ["RAG_CONTENT_VERSION"]}
        return response(answer, None, engine)
    except Exception:
        return response(None, "AI_PROVIDER_FAILED", engine)


def response(result, error, engine):
    if engine is None:
        usage = {"generationCalls": None, "embeddingCalls": None, "totalTokens": None}
    else:
        events = getattr(engine, "events", [])
        tokens = [e.get("usage", {}).get("totalTokenCount") if isinstance(e.get("usage"), dict) else None for e in events]
        usage = {"generationCalls": getattr(engine, "generation_calls", None),
                 "embeddingCalls": getattr(getattr(engine, "cache", None), "api_calls", None),
                 "totalTokens": sum(tokens) if tokens and all(isinstance(t, int) for t in tokens) else None}
    return {"protocolVersion": 1, "result": result, "error": error, "usage": usage}


def main():
    try:
        raw = sys.stdin.buffer.read(65537)
        if len(raw) > 65536:
            raise ValueError("Input too large")
        request = json.loads(raw)
        # Engine diagnostics are not part of the protocol and may contain user text.
        with open(os.devnull, "w") as sink, contextlib.redirect_stdout(sink), contextlib.redirect_stderr(sink):
            result = run(request)
    except Exception:
        result = response(None, "AI_PROVIDER_FAILED", None)
    sys.stdout.write(json.dumps(result, ensure_ascii=False) + "\n")


if __name__ == "__main__":
    main()
