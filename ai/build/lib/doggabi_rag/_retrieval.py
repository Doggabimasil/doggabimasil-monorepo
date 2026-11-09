"""Read-only Top 4 retrieval with query vectors retained only during one request."""

import hashlib
import json

from ._index import (DIMENSIONS, MODEL, eligible_chunk_count, pack_vector,
                     search_database)
from .settings import load_settings


FORMAT = "qa-text-only-v1"
TITLED_FORMAT = "qa-titled-v2"


def digest(data):
    return hashlib.sha256(data).hexdigest()


def json_bytes(value):
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode()


class EmbeddingCache:
    def __init__(self, provider=None, max_calls=1):
        if type(max_calls) is not int or max_calls != 1:
            raise ValueError("The runtime allows one external embedding call per request")
        self.provider = provider
        self.max_calls = max_calls
        self.begin_request()

    def begin_request(self):
        """Discard the preceding request's query vectors and operational metadata."""
        self._vectors = {}
        self.events = []
        self.api_calls = 0
        self.cache_hits = 0

    def get(self, text, purpose, title=None):
        if purpose not in ("document", "query") or not isinstance(text, str) or not text.strip():
            raise ValueError("Expected a nonempty document or query")
        if title is not None and (purpose != "document" or not isinstance(title, str) or not title.strip()):
            raise ValueError("A nonempty title is supported only for documents")
        formatted = ("title: " + (title if title is not None else "none") + " | text: "
                     if purpose == "document" else "task: question answering | query: ") + text
        input_format = TITLED_FORMAT if title is not None else FORMAT
        identity = {"model": MODEL, "dimensions": DIMENSIONS, "input_format": input_format,
                    "purpose": purpose, "input_sha256": digest(formatted.encode())}
        cache_key = digest(json_bytes(identity))
        if cache_key in self._vectors:
            self.cache_hits += 1
            self.events.append({**identity, "status": "cache_hit"})
            return self._vectors[cache_key]
        if self.api_calls >= self.max_calls:
            raise ValueError("Explicit external embedding call budget exhausted")
        if self.provider is None:
            raise RuntimeError("Embedding provider has not been configured")
        self.api_calls += 1
        meta, response = self.provider(formatted)
        event = {**identity, **meta}
        self.events.append(event)
        if response is None:
            raise RuntimeError("Embedding request failed")
        try:
            if not isinstance(response, dict):
                raise ValueError("Invalid embedding response object")
            embedding = response.get("embedding")
            if not isinstance(embedding, dict):
                raise ValueError("Invalid embedding response object")
            blob = pack_vector(embedding.get("values"))
        except ValueError:
            event["status"] = "invalid_embedding_response"
            raise
        event.update({"status": "embedding_validated", "bytes": len(blob),
                      "usage": response.get("usageMetadata", response.get("usage"))})
        self._vectors[cache_key] = blob
        return blob


def search(cache, site_id, question, db_path=None):
    if db_path is None:
        db_path = load_settings().index_path
    if not isinstance(question, str):
        raise ValueError("Question must be text")
    question = " ".join(question.split())
    if not 1 <= len(question) <= 500:
        raise ValueError("Question must contain 1..500 characters after whitespace normalization")
    if not eligible_chunk_count(db_path, site_id):
        return {"status": "no_indexed_material", "site_id": site_id, "matches": []}
    query = cache.get(question, "query")
    matches = search_database(db_path, site_id, query)
    return {"status": "retrieved" if matches else "no_valid_vectors", "site_id": site_id,
            "question": question, "matches": matches,
            "note": "Top 4 retrieval only; similarity is not evidence sufficiency or answer confidence."}
