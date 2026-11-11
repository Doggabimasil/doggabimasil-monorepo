"""Read-only search over a reviewed SQLite snapshot; no index building or writes."""

import json
import math
from pathlib import Path
import sqlite3
import struct

from .provider import EMBED_MODEL as MODEL
from .settings import load_settings, read_document


DIMENSIONS = 768
SITES = {"JEONGNEUNG", "UIREUNG", "SIMWOOJANG"}


def pack_vector(values):
    if (not isinstance(values, (list, tuple)) or len(values) != DIMENSIONS
            or not all(type(v) in (int, float) and math.isfinite(v) for v in values)):
        raise ValueError("Embedding must contain 768 finite numbers")
    try:
        blob = struct.pack("<768f", *values)
    except (OverflowError, struct.error) as exc:
        raise ValueError("Embedding cannot be represented as float32") from exc
    unpack_vector(blob)
    return blob


def unpack_vector(blob):
    if not isinstance(blob, (bytes, bytearray)) or len(blob) != DIMENSIONS * 4:
        raise ValueError("Embedding must contain 3072 float32 little-endian bytes")
    values = struct.unpack("<768f", blob)
    if not all(math.isfinite(v) for v in values) or math.fsum(v * v for v in values) <= 0:
        raise ValueError("Embedding must be finite and nonzero")
    return values


def _site(site_id):
    if site_id not in SITES:
        raise ValueError("Unknown canonical site_id")


def _open(db_path):
    path = Path(db_path).resolve()
    wal = Path(str(path) + "-wal")
    # Another local reader (e.g. an IDE viewer) may leave an empty WAL and a shared-memory file.
    # Only pending WAL frames could differ from the checkpointed snapshot that immutable reads use.
    if wal.exists() and wal.stat().st_size > 0:
        raise ValueError("Close existing SQLite readers/writers before reading the index snapshot")
    # Every published local snapshot was checkpointed before atomic replacement.
    # Readers never write it; immutable mode also avoids creating WAL sidecars.
    conn = sqlite3.connect(path.as_uri() + "?mode=ro&immutable=1", uri=True)
    conn.row_factory = sqlite3.Row
    try:
        settings = dict(conn.execute("SELECT key,value FROM experiment_settings"))
        configured = load_settings()
        scope = settings.get("execution_scope")
        if (scope not in {"local_experiment_only", "production"}
                or scope != read_document(configured.corpus_path).get("scope")
                or (not configured.allow_unapproved_content and scope != "production")
                or settings.get("embedding_model") != MODEL
                or settings.get("dimensions") != str(DIMENSIONS)
                or settings.get("index_version") != configured.content_version):
            raise ValueError("Index scope, model, dimensionality or content version mismatch")
        return conn, settings
    except Exception:
        conn.close()
        raise


SELECT_ELIGIBLE = """
SELECT r.*, d.document_id, d.title, d.classification, d.answer_constraints, d.claim_evidence, d.production_index_ready
FROM rag_chunks r
JOIN experiment_chunk_documents cd ON cd.chunk_id=r.chunk_id
JOIN experiment_documents d ON d.document_id=cd.document_id
WHERE r.site_id=? AND d.site_id=r.site_id AND d.experiment_approved=1
AND r.reviewed_at IS NOT NULL AND r.embed_model=? AND r.embed_version=?
"""


def _eligible_rows(conn, index_settings, site_id):
    """Reject index metadata drift before it can influence retrieval or answer policy."""
    settings = load_settings()
    corpus = json.loads(settings.corpus_path.read_text(encoding="utf-8"))
    if corpus.get("version") != settings.content_version:
        raise ValueError("Configured corpus content version mismatch")
    approved = {doc["document_id"]: doc for doc in corpus["documents"]
                if doc.get("experiment_approved") is True}
    rows = conn.execute(SELECT_ELIGIBLE, (site_id, MODEL, index_settings["index_version"])).fetchall()
    for row in rows:
        document = approved.get(row["document_id"])
        if document is None:
            raise ValueError("Indexed document is absent from the approved corpus")
        try:
            constraints = json.loads(row["answer_constraints"])
            claims = json.loads(row["claim_evidence"])
        except (TypeError, ValueError) as exc:
            raise ValueError("Invalid indexed document metadata") from exc
        if (row["site_id"] != document["site_id"]
                or row["title"] != document["title"]
                or row["content"] != document["text"]
                or row["classification"] != document["classification"]
                or constraints != document["answer_constraints"]
                or claims != document.get("claim_evidence", [])
                or type(document.get("production_index_ready")) is not bool
                or row["production_index_ready"] != int(document["production_index_ready"])):
            raise ValueError("Indexed document metadata differs from the approved corpus")
    return rows


def eligible_chunk_count(db_path, site_id):
    _site(site_id)
    conn, settings = _open(db_path)
    try:
        return len(_eligible_rows(conn, settings, site_id))
    finally:
        conn.close()


def search_database(db_path, site_id, query_blob, top_k=4):
    _site(site_id)
    if top_k != 4:
        raise ValueError("The current plan fixes Top 4 retrieval")
    query = unpack_vector(query_blob)
    qnorm = math.sqrt(math.fsum(v * v for v in query))
    conn, settings = _open(db_path)
    try:
        matches = []
        for row in _eligible_rows(conn, settings, site_id):
            try:
                vector = unpack_vector(row["embedding"])
            except ValueError:
                continue
            norm = math.sqrt(math.fsum(v * v for v in vector))
            score = math.fsum(a * b for a, b in zip(query, vector)) / (qnorm * norm)
            matches.append((max(-1.0, min(1.0, score)), row))
        matches.sort(key=lambda pair: (-pair[0], pair[1]["chunk_id"]))
        output = []
        for score, row in matches[:top_k]:
            sources = [dict(s) for s in conn.execute("""SELECT s.* FROM experiment_sources s
                JOIN experiment_chunk_sources cs ON cs.source_id=s.source_id
                WHERE cs.chunk_id=? ORDER BY s.source_id""", (row["chunk_id"],))]
            if not sources:
                raise ValueError("Retrieved chunk has no source metadata")
            output.append({"chunk_id": row["chunk_id"], "document_id": row["document_id"],
                           "site_id": row["site_id"], "title": row["title"], "text": row["content"],
                           "classification": row["classification"], "score": score, "sources": sources,
                           "answer_constraints": json.loads(row["answer_constraints"]),
                           "claim_evidence": json.loads(row["claim_evidence"]),
                           "production_index_ready": bool(row["production_index_ready"])})
        return output
    finally:
        conn.close()
