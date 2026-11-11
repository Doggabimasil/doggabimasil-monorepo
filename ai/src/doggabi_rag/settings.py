"""Explicit operator configuration for a portable, read-only RAG snapshot.

The experimental delivery is unapproved content. The internal-development
override permits reading it; it never changes its approval or rights metadata.
"""

from dataclasses import dataclass
import hashlib
import json
import os
from pathlib import Path
import re
from urllib.parse import urlsplit

from . import _site_profile


MAX_DOCUMENT_BYTES = 16 * 1024 * 1024
IDENTITY = re.compile(r"[A-Za-z0-9][A-Za-z0-9._:-]{0,199}\Z")


@dataclass(frozen=True)
class Settings:
    index_path: Path
    corpus_path: Path
    catalog_path: Path
    manifest_path: Path
    content_version: str
    site_id: str
    story_id: str
    allow_unapproved_content: bool


def _unique_object(pairs):
    value = {}
    for key, item in pairs:
        if key in value:
            raise ValueError("Duplicate JSON object field")
        value[key] = item
    return value


def _invalid_constant(_value):
    raise ValueError("Non-finite JSON value")


def read_document(path):
    """Read one bounded JSON object without importing the RAG implementation."""
    with path.open("rb") as stream:
        data = stream.read(MAX_DOCUMENT_BYTES + 1)
    if len(data) > MAX_DOCUMENT_BYTES:
        raise ValueError("RAG metadata exceeds its configured size limit")
    value = json.loads(data.decode("utf-8"), object_pairs_hook=_unique_object,
                       parse_constant=_invalid_constant)
    if not isinstance(value, dict):
        raise ValueError("RAG metadata must be a JSON object")
    return value


def _required(name):
    value = os.environ.get(name, "")
    if not value or value != value.strip():
        raise ValueError("Missing or invalid RAG configuration")
    return value


def _path(name):
    path = Path(_required(name))
    if not path.is_absolute() or not path.is_file():
        raise ValueError("RAG paths must be existing absolute files")
    return path.resolve(strict=True)


def _identity(value):
    if not isinstance(value, str) or not IDENTITY.fullmatch(value):
        raise ValueError("Invalid RAG identity")
    return value


def _text(value, maximum):
    if not isinstance(value, str) or not value.strip() or len(value) > maximum:
        raise ValueError("Invalid RAG metadata text")
    return value


def _validate_snapshot(settings, corpus, catalog, manifest):
    production = (not settings.allow_unapproved_content or corpus.get("scope") == "production"
                  or catalog.get("execution_scope") == "production")
    if production and (corpus.get("scope") != "production"
                       or catalog.get("execution_scope") != "production"):
        raise ValueError("Production corpus and catalog scopes must agree")
    if corpus.get("version") != settings.content_version or manifest.get("version") != settings.content_version:
        raise ValueError("Corpus and manifest content versions must match configuration")
    stories = manifest.get("stories")
    if not isinstance(stories, dict) or stories.get(settings.story_id) != settings.site_id:
        raise ValueError("Manifest must map the configured real story to the configured site")
    documents, reviewed = corpus.get("documents"), catalog.get("documents")
    sources, chunks = manifest.get("sources"), manifest.get("chunks")
    corpus_sources = corpus.get("sources")
    if (not isinstance(documents, list) or not documents or not isinstance(reviewed, dict)
            or not isinstance(sources, dict) or not sources or not isinstance(chunks, dict) or not chunks
            or not isinstance(corpus_sources, list)):
        raise ValueError("Incomplete RAG snapshot")
    source_ids = set()
    for source in corpus_sources:
        if not isinstance(source, dict):
            raise ValueError("Invalid corpus source")
        identity = _identity(source.get("source_id"))
        if identity in source_ids or not isinstance(sources.get(identity), dict):
            raise ValueError("Duplicate or missing manifest source")
        source_ids.add(identity)
        for field, maximum in (("title", 500), ("publisher", 500), ("url", 2000)):
            value = _text(source.get(field), maximum)
            if sources[identity].get(field) != value:
                raise ValueError("Corpus and manifest source metadata differ")
        url = urlsplit(source["url"])
        if url.scheme != "https" or not url.hostname or url.username or url.password:
            raise ValueError("Source URL must use HTTPS")
    if source_ids != set(sources):
        raise ValueError("Corpus and manifest source sets differ")
    expected, expected_chunks, document_ids = {}, {}, set()
    for document in documents:
        if not isinstance(document, dict):
            raise ValueError("Invalid corpus document")
        identity = _identity(document.get("document_id"))
        if identity in document_ids or document.get("site_id") != settings.site_id:
            raise ValueError("Duplicate document or mismatched site")
        document_ids.add(identity)
        review = reviewed.get(identity)
        body = _text(document.get("text"), 100000)
        digest = hashlib.sha256(body.encode("utf-8")).hexdigest()
        if (document.get("text_sha256") != digest or not isinstance(review, dict)
                or review.get("body_sha256") != digest or review.get("site_id") != settings.site_id
                or document.get("experiment_approved") is not True):
            raise ValueError("Corpus document does not match the reviewed catalog")
        _text(document.get("title"), 1000)
        _text(document.get("embedding_title"), 1000)
        anchors = review.get("anchors")
        if not isinstance(anchors, list) or not anchors:
            raise ValueError("Reviewed document needs evidence anchors")
        document_anchors = {}
        for anchor in anchors:
            if not isinstance(anchor, dict):
                raise ValueError("Invalid catalog anchor")
            aid = _identity(anchor.get("anchor_id"))
            ids = anchor.get("source_ids")
            if (aid in expected or not isinstance(ids, list) or not ids
                    or any(not isinstance(sid, str) or sid not in source_ids for sid in ids)
                    or len(ids) != len(set(ids))):
                raise ValueError("Invalid catalog anchor source linkage")
            expected[aid] = (_text(anchor.get("text"), 3000), ids)
            document_anchors[aid] = expected[aid]
        # v4.11 retrieval_store builds one full-body chunk per document with this ID.
        # Keep ownership as well as global anchor contents bound to that snapshot.
        expected_chunks[identity + "-" + digest[:12] + "-001"] = document_anchors
        if production and (
                document.get("production_index_ready") is not True or review.get("production_approved") is not True):
            raise ValueError("Document is not approved for production")
    if document_ids != set(reviewed):
        raise ValueError("Corpus and catalog document sets differ")
    if set(chunks) != set(expected_chunks):
        raise ValueError("Manifest chunk IDs differ from the reviewed corpus")
    actual = {}
    for identity, chunk in chunks.items():
        _identity(identity)
        if (not isinstance(chunk, dict) or chunk.get("siteId") != settings.site_id
                or chunk.get("storyId") != settings.story_id or not isinstance(chunk.get("anchors"), dict)
                or not chunk["anchors"]):
            raise ValueError("Manifest chunk does not match the configured site and story")
        for aid, anchor in chunk["anchors"].items():
            if aid in actual or not isinstance(anchor, dict):
                raise ValueError("Duplicate or invalid manifest anchor")
            actual[aid] = (anchor.get("text"), anchor.get("sourceIds"))
        if {aid: actual[aid] for aid in chunk["anchors"]} != expected_chunks[identity]:
            raise ValueError("Manifest anchor belongs to a different reviewed document")
    if actual != expected:
        raise ValueError("Manifest evidence anchors differ from the reviewed catalog")
    if production and (
            manifest.get("approvedForProduction") is not True
            or catalog.get("production_approved") is not True
            or catalog.get("legal_clearance") is not True
            or catalog.get("index_into_rag") is not True
            or corpus.get("provenance", {}).get("production_approved") is not True):
        raise ValueError("Snapshot production and rights approvals are required")


def load_settings():
    """Validate required paths, version, reviewed evidence, and real service mapping."""
    override = os.environ.get("RAG_ALLOW_UNAPPROVED_CONTENT", "false")
    if override not in ("true", "false"):
        raise ValueError("RAG_ALLOW_UNAPPROVED_CONTENT must be true or false")
    settings = Settings(_path("RAG_INDEX_PATH"), _path("RAG_CORPUS_PATH"),
                        _path("RAG_CATALOG_PATH"), _path("RAG_MANIFEST_PATH"),
                        _identity(_required("RAG_CONTENT_VERSION")),
                        _identity(_required("RAG_SITE_ID")), _identity(_required("RAG_STORY_ID")),
                        override == "true")
    if settings.story_id.lower().startswith(("demo", "fixture", "synthetic")):
        raise ValueError("This runtime requires a real service story")
    _site_profile.profile(settings.site_id)
    if len({settings.index_path, settings.corpus_path, settings.catalog_path, settings.manifest_path}) != 4:
        raise ValueError("RAG snapshot paths must identify distinct files")
    _validate_snapshot(settings, read_document(settings.corpus_path), read_document(settings.catalog_path),
                       read_document(settings.manifest_path))
    return settings
