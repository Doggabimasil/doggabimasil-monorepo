"""Read-only reviewed dense/BM25 retrieval; union Top12 candidates, final Top4 evidence."""

from pathlib import Path
from collections import Counter
import json, math, re, time, unicodedata
from . import _index


def terms(text):
    text = unicodedata.normalize("NFKC", text).lower()
    result = []
    for word in re.findall(r"[가-힣]+|[a-z0-9]+", text):
        if re.fullmatch("[가-힣]+", word):
            result += [
                word[i : i + n]
                for n in (2, 3)
                for i in range(max(0, len(word) - n + 1))
            ]
        else:
            result.append(word)
    return Counter(result)


def search_lexical(cache, site_id, question, db_path=None):
    """Opt-in BM25 over the same validated snapshot, without an embedding call."""
    return search_hybrid(cache, site_id, question, db_path, lexical_only=True)


def complete_scope(selected, rows, question):
    """Reserve at most one slot for local evidence about an explicit general-source limitation."""
    by_id = {row['chunk_id']: row for row in rows}
    for cid in selected:
        for constraint in json.loads(by_id[cid]['answer_constraints']):
            match = re.search(r'의 (.+?)(?:은|는) 이 자료로 확정하지 않음', constraint)
            if not match:
                continue
            attributes = re.findall(r'[가-힣]{2,}', match[1])
            if not any(word in question for word in attributes):
                continue
            query = terms(' '.join(attributes))
            title_terms = {row['chunk_id']: terms(row['title']) for row in rows}
            frequency = {word: sum(word in title for title in title_terms.values()) for word in query}
            options = []
            for row in rows:
                if any('일반 설명' in c for c in json.loads(row['answer_constraints'])):
                    continue
                title = title_terms[row['chunk_id']]
                score = sum(min(n, title[word]) * math.log(1 + len(rows) / max(1, frequency[word]))
                            for word, n in query.items())
                if score:
                    options.append((score, row['chunk_id']))
            if options:
                # Only choose a title whose own reviewed topic names the missing attribute.
                best = sorted(options, key=lambda item: (-item[0], item[1]))[0][1]
                if best in selected:
                    return selected
                return [best, *selected[:3]]
    return selected


def search_hybrid(cache, site_id, question, db_path=None, *, lexical_only=False,
                  timeout_fallback=False, scope_completion=False):
    from .settings import load_settings

    settings = load_settings()
    if site_id != settings.site_id:
        raise ValueError("Site mismatch")
    if db_path is not None and Path(db_path).resolve() != settings.index_path.resolve():
        raise ValueError("Index mismatch")
    if not isinstance(question, str) or not 1 <= len(" ".join(question.split())) <= 500:
        raise ValueError("Invalid question")
    question = " ".join(question.split())
    started = time.monotonic()
    query, embedding_fallback = None, False
    if not lexical_only:
        try:
            query = _index.unpack_vector(cache.get(question, "query"))
        except TimeoutError:
            if not timeout_fallback:
                raise
            # The engine checks the overall deadline before generation. A bounded embedding
            # timeout can use the same approved lexical index without retrying the provider.
            lexical_only = embedding_fallback = True
        except (RuntimeError, OSError):
            # A failed query embedding degrades to the reviewed BM25 ranking instead of failing the question.
            lexical_only = embedding_fallback = True
    embed_ms = round((time.monotonic() - started) * 1000)
    conn, index_settings = _index._open(settings.index_path)
    try:
        rows = list(_index._eligible_rows(conn, index_settings, settings.site_id))
        qnorm = math.sqrt(sum(x * x for x in query)) if query is not None else None
        dense = {}
        for r in ([] if lexical_only else rows):
            v = _index.unpack_vector(r["embedding"])
            dense[r["chunk_id"]] = sum(a * b for a, b in zip(query, v)) / (
                qnorm * math.sqrt(sum(a * a for a in v))
            )
        counts = {
            r["chunk_id"]: terms((r["title"] + " ") * 3 + r["content"]) for r in rows
        }
        qt = terms(question)
        N = len(rows)
        avg = sum(sum(t.values()) for t in counts.values()) / max(1, N)
        df = {term: sum(term in t for t in counts.values()) for term in qt}
        lex = {}
        for cid, t in counts.items():
            length = sum(t.values())
            lex[cid] = sum(
                math.log(1 + (N - df[w] + 0.5) / (df[w] + 0.5))
                * t[w]
                * 2.2
                / (t[w] + 1.2 * (0.25 + 0.75 * length / max(1, avg)))
                for w in qt
                if t[w]
            )
        dr = sorted(dense, key=lambda c: (-dense[c], c))
        lr = sorted(lex, key=lambda c: (-lex[c], c))
        scores = {cid: 0 for cid in set(dr[:12]) | {c for c in lr[:12] if lex[c] > 0}}
        for ranking, values in [(dr, dense), (lr, lex)]:
            for rank, cid in enumerate(ranking[:12], 1):
                if ranking is lr and values[cid] <= 0:
                    continue
                scores[cid] += 1 / (60 + rank)
        selected = sorted(scores, key=lambda c: (-scores[c], c))[:4]
        if scope_completion:
            selected = complete_scope(selected, rows, question)
            # Scope complements are genuine retrieval candidates, never an out-of-band citation.
            for cid in selected:
                scores.setdefault(cid, 0)
        by_id = {r["chunk_id"]: r for r in rows}
        matches = []
        for cid in selected:
            r = by_id[cid]
            sources = [
                dict(s)
                for s in conn.execute(
                    "SELECT s.* FROM experiment_sources s JOIN experiment_chunk_sources cs ON cs.source_id=s.source_id WHERE cs.chunk_id=? ORDER BY s.source_id",
                    (cid,),
                )
            ]
            if not sources:
                raise ValueError("No reviewed sources")
            matches.append(
                dict(
                    chunk_id=cid,
                    document_id=r["document_id"],
                    site_id=r["site_id"],
                    title=r["title"],
                    text=r["content"],
                    classification=r["classification"],
                    score=lex[cid] if lexical_only else dense[cid],
                    sources=sources,
                    answer_constraints=json.loads(r["answer_constraints"]),
                    claim_evidence=json.loads(r["claim_evidence"]),
                    production_index_ready=bool(r["production_index_ready"]),
                )
            )
        return {
            "status": "retrieved",
            "mode": "lexical" if lexical_only else "hybrid",
            "embeddingFallback": embedding_fallback,
            "candidateDocumentIds": sorted({by_id[cid]['document_id'] for cid in scores}),
            "site_id": site_id,
            "question": question,
            "matches": matches,
            "timings": {
                "embeddingMs": embed_ms,
                "localRetrievalMs": round((time.monotonic() - started) * 1000)
                - embed_ms,
            },
        }
    finally:
        conn.close()
