"""Grounded request execution with a shared 15-second deadline and no automatic retries."""

import hashlib
import json
import time

from ._retrieval import search
from . import _site_profile
from .provider import ANSWER_MODEL, EMBED_MODEL, load_key, post


class OutputValidationError(ValueError):
    pass


def _object(value, keys):
    if not isinstance(value, dict) or set(value) != set(keys):
        raise OutputValidationError("Unexpected output fields")


def parse_generated_json(response):
    """Accept one complete JSON candidate; never treat envelope failures as absent evidence."""
    if not isinstance(response, dict):
        raise OutputValidationError("Invalid generation response object")
    candidates = response.get("candidates", [])
    if (not isinstance(candidates, list) or len(candidates) != 1 or not isinstance(candidates[0], dict)
            or candidates[0].get("finishReason") != "STOP"):
        raise OutputValidationError("No single complete STOP candidate")
    content = candidates[0].get("content", {})
    parts = content.get("parts", []) if isinstance(content, dict) else None
    if (not isinstance(parts, list) or not parts or any(not isinstance(p, dict)
            or ("text" in p and not isinstance(p["text"], str)) for p in parts)):
        raise OutputValidationError("Invalid generation text parts")
    text = "".join(p.get("text", "") for p in parts if not p.get("thought"))
    try:
        return json.loads(text)
    except (ValueError, TypeError) as exc:
        raise OutputValidationError("Invalid JSON generation") from exc


def _empty_result(value):
    """Preserve the original no-retrieval result without the obsolete v2 answer contract."""
    sentences = value["sentences"]
    return {"status": value["status"], "reason": value["reason"],
            "text": " ".join(sentence["text"] for sentence in sentences),
            "sentences": sentences, "sources": [], "voice_eligible": False,
            "summary_fact_candidates": [],
            "validation": {"citation_links_valid": True, "support_anchors_valid": True,
                           "semantic_entailment": "pending_independent_review"}}


# Typical query embedding is under 1s; a stalled call must leave time to answer.
EMBEDDING_TIMEOUT_SECONDS = 5


class AnswerEngine:
    open_answers = False

    def _no_match_text(self):
        profile = _site_profile.profile(self.site_id)
        return profile.open_unknown if self.open_answers and profile.open_unknown else profile.no_match

    def __init__(self, cache, *, db_path, claim_binder, payload_builder, validator, prompt_version,
                 provider=None, clock=time.monotonic, retriever=None, site_id):
        self.cache, self.provider, self.clock, self.db_path = cache, provider or self._generate, clock, db_path
        self.key, self.deadline, self.generation_calls = None, None, 0
        self.claim_binder = claim_binder
        self.payload_builder = payload_builder
        self.validator = validator
        self.site_id = site_id
        self.prompt_version = prompt_version
        self.embedding_timeout_seconds = EMBEDDING_TIMEOUT_SECONDS
        self.capture_rejected_candidate = False  # Enable only for frozen, non-personal development fixtures.
        self.retriever = retriever
        self.events = []

    def _key(self):
        if self.key is None:
            self.key = load_key()
        return self.key

    def _remaining(self):
        remaining = self.deadline - self.clock()
        if remaining <= 0:
            raise TimeoutError("The complete question exceeded its 15-second deadline")
        return remaining

    def embed(self, formatted):
        return post(EMBED_MODEL, "embedContent", {"model": "models/" + EMBED_MODEL,
                    "content": {"parts": [{"text": formatted}]}, "outputDimensionality": 768},
                    None, timeout_seconds=min(self.embedding_timeout_seconds, self._remaining()))

    def _generate(self, payload, remaining):
        return post(ANSWER_MODEL, "generateContent", payload, self._key(), timeout_seconds=remaining)

    def answer(self, question):
        self.events = []
        self.generation_calls = 0
        self.cache.begin_request()
        started = self.clock()
        self.deadline = started + 15
        candidate_for_debug = None
        output = {"state": "PROCESSING", "result": None, "error": None, "retrieval": None,
                  "scope": "local_experiment_only", "prompt_version": self.prompt_version,
                  "model": ANSWER_MODEL, "automatic_retries": 0}
        try:
            output["retrieval"] = (self.retriever or search)(self.cache, self.site_id, question, self.db_path)
            remaining = self._remaining()
            matches = output["retrieval"]["matches"]
            if matches:
                matches = self.claim_binder(matches)
                output["retrieval"]["matches"] = matches
            if not matches:
                value = {"status": "INSUFFICIENT_EVIDENCE", "reason": "MISSING_FACTS", "sentences": [{
                    "kind": "limitation", "text": self._no_match_text(), "citations": []}]}
            else:
                payload = self.payload_builder(output["retrieval"]["question"], matches)
                output["payload_sha256"] = hashlib.sha256(json.dumps(payload, ensure_ascii=False, sort_keys=True).encode()).hexdigest()
                self.generation_calls += 1
                meta, response = self.provider(payload, self._remaining())
                response_dict = response if isinstance(response, dict) else {}
                event = {**meta, "usage": response_dict.get("usageMetadata"),
                         "model_version": response_dict.get("modelVersion")}
                self.events.append(event)
                output["generation"] = event
                self._remaining()  # Late responses never become a usable result.
                if response is None:
                    raise RuntimeError("Generation request failed")
                value = parse_generated_json(response)
                candidate_for_debug = value
            output["result"] = (self.validator(value, matches, output["retrieval"]["question"])
                                if matches else _empty_result(value))
            self._remaining()
            output["state"] = "LOCAL_RESULT_READY"
        except TimeoutError:
            output.update({"state": "TIMED_OUT", "result": None, "error": "AI_TIMEOUT"})
        except OutputValidationError as exc:
            output.update({"state": "FAILED", "result": None, "error": "AI_OUTPUT_VALIDATION_FAILED",
                           "validation_error": str(exc)})
            if self.capture_rejected_candidate and candidate_for_debug is not None:
                output["rejected_development_candidate"] = candidate_for_debug
        except (ValueError, RuntimeError, OSError):
            # Curl timeout gets this classification only if the complete request deadline has passed.
            timed_out = self.clock() >= self.deadline
            output.update({"state": "TIMED_OUT" if timed_out else "FAILED", "result": None,
                           "error": "AI_TIMEOUT" if timed_out else "AI_PROCESSING_FAILED"})
        output["elapsed_ms"] = round((self.clock() - started) * 1000)
        return output
