"""Offline retrieval metrics, never answer-quality or production-approval evidence."""
import argparse
import json
import math
from pathlib import Path


def _ids(value, field, *, empty=True):
    if (not isinstance(value, list) or (not empty and not value)
            or any(not isinstance(v, str) or not v.strip() for v in value)
            or len(value) != len(set(value))):
        raise ValueError('Invalid or duplicate ' + field)
    return set(value)


def evaluate(suite, results, available_documents):
    """Keep missing/error cases in the denominator; separate corpus gaps from ranking."""
    available = _ids(available_documents, 'available documents', empty=False)
    cases = suite.get('cases')
    if not isinstance(cases, list) or not cases:
        raise ValueError('A nonempty retrieval suite is required')
    if not isinstance(results, list):
        raise ValueError('Results must be a list')
    expected, observed = {}, {}
    for case in cases:
        identity = case.get('id')
        if not isinstance(identity, str) or not identity.strip() or identity in expected:
            raise ValueError('Invalid or duplicate case ID')
        expected[identity] = _ids(case.get('relevantDocumentIds'), 'relevant documents')
    for row in results:
        identity = row.get('id')
        if identity not in expected or identity in observed:
            raise ValueError('Unexpected or duplicate result ID')
        retrieved = row.get('retrievedDocumentIds')
        candidates = row.get('candidateDocumentIds', retrieved)
        selected = _ids(retrieved, 'retrieved documents')
        pool = _ids(candidates, 'candidate documents')
        if len(retrieved) > 4 or not selected <= pool or not pool <= available:
            raise ValueError('Retrieval must use at most four available candidate documents')
        elapsed = row.get('elapsedMs')
        if elapsed is not None and (type(elapsed) not in (int, float) or not math.isfinite(elapsed) or elapsed < 0):
            raise ValueError('Invalid retrieval latency')
        if row.get('error') is not None and (selected or pool):
            raise ValueError('Failed retrieval cannot expose selected candidates')
        observed[identity] = row
    outcomes, latencies = [], []
    for identity, gold in expected.items():
        row = observed.get(identity)
        successful = row is not None and row.get('error') is None
        got = set(row['retrievedDocumentIds']) if successful else set()
        pool = set(row.get('candidateDocumentIds', row['retrievedDocumentIds'])) if successful else set()
        if successful and row.get('elapsedMs') is not None:
            latencies.append(row['elapsedMs'])
        outcomes.append({'id': identity, 'hasGold': bool(gold),
                         'missingGoldDocumentIds': sorted(gold - available),
                         'missingOrFailed': not successful,
                         'allGoldTop4': bool(gold) and gold <= got,
                         'allGoldInCandidates': bool(gold) and gold <= pool,
                         'recallTop4': len(gold & got) / len(gold) if gold else None})
    grounded = [r for r in outcomes if r['hasGold']]
    return {'totalCases': len(cases), 'groundedCases': len(grounded),
            'noGoldCases': len(cases) - len(grounded),
            'missingOrFailed': sum(r['missingOrFailed'] for r in outcomes),
            'corpusGapCases': sum(bool(r['missingGoldDocumentIds']) for r in grounded),
            'allGoldTop4': sum(r['allGoldTop4'] for r in grounded),
            'allGoldInCandidates': sum(r['allGoldInCandidates'] for r in grounded),
            'meanRecallTop4': sum(r['recallTop4'] for r in grounded) / len(grounded) if grounded else None,
            'localLatencySamples': len(latencies),
            'localRetrievalP95Ms': sorted(latencies)[math.ceil(.95 * len(latencies)) - 1] if latencies else None,
            'answerQualityEvaluated': False, 'cases': outcomes}


def evaluate_bundle(suite, results, corpus):
    version = suite.get('contentVersion')
    if not version or version != corpus.get('version') or version != results.get('contentVersion'):
        raise ValueError('Suite, results and corpus versions must match')
    return evaluate(suite, results.get('rows'), [d['document_id'] for d in corpus['documents']])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--suite', type=Path, required=True)
    parser.add_argument('--results', type=Path, required=True)
    parser.add_argument('--corpus', type=Path, required=True)
    args = parser.parse_args()
    read = lambda p: json.loads(p.read_text(encoding='utf-8'))
    suite, results, corpus = read(args.suite), read(args.results), read(args.corpus)
    print(json.dumps(evaluate_bundle(suite, results, corpus), ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
