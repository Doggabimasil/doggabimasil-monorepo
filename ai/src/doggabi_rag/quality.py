"""Offline quality accounting. Valid references never substitute for factual review."""
import argparse
import json
import math
from pathlib import Path

SITES = ('JEONGNEUNG', 'UIREUNG', 'SIMWOOJANG')
STATUSES = {'ANSWERED', 'PARTIAL', 'INSUFFICIENT_EVIDENCE', 'REFUSED', 'NEEDS_CLARIFICATION'}


def evaluate(suite, rows, manifest, reviews=()):
    """Count missing/error results in the frozen denominator; use explicit human verdicts."""
    if not isinstance(suite, dict) or suite.get('siteId') not in SITES:
        raise ValueError('A canonical site is required')
    version, cases = suite.get('contentVersion'), suite.get('cases')
    if not isinstance(version, str) or not version or not isinstance(cases, list) or not cases:
        raise ValueError('A version and nonempty frozen case set are required')
    if manifest.get('version') != version:
        raise ValueError('Manifest and suite version differ')
    ids = set()
    for case in cases:
        if (not isinstance(case, dict) or not isinstance(case.get('id'), str) or not case['id']
                or case['id'] in ids or case.get('expected') not in STATUSES
                or case.get('group') not in {'grounded', 'outside', 'regression'}):
            raise ValueError('Invalid or duplicate frozen case')
        if case['group'] == 'grounded' and case['expected'] not in {'ANSWERED', 'PARTIAL'}:
            raise ValueError('Grounded cases must require an evidence-bearing answer')
        if case['group'] == 'outside' and case['expected'] != 'INSUFFICIENT_EVIDENCE':
            raise ValueError('Outside cases must require abstention')
        ids.add(case['id'])

    def keyed(values):
        result = {}
        for value in values:
            if not isinstance(value, dict) or value.get('id') not in ids or value['id'] in result:
                raise ValueError('Unknown or duplicate result/review')
            result[value['id']] = value
        return result

    by_id, reviewed = keyed(rows), keyed(reviews)
    outcomes, latencies = [], []
    for case in cases:
        row = by_id.get(case['id'], {})
        result = row.get('result')
        error = row.get('error') or ('MISSING_RESULT' if not isinstance(result, dict) else None)
        references_valid = True
        if not error:
            sentences = result.get('sentences')
            retrieved = result.get('retrievedChunkIds')
            references_valid = (result.get('contentVersion') == version and isinstance(sentences, list)
                                and 1 <= len(sentences) <= 3 and isinstance(retrieved, list))
            for cid in retrieved if isinstance(retrieved, list) else []:
                chunk = manifest.get('chunks', {}).get(cid, {})
                references_valid &= (chunk.get('siteId') == suite['siteId']
                                     and manifest.get('stories', {}).get(chunk.get('storyId')) == suite['siteId'])
            fact_count = limitation_count = 0
            for sentence in sentences if isinstance(sentences, list) else []:
                if not isinstance(sentence, dict):
                    references_valid = False
                    continue
                kind, refs = sentence.get('kind'), sentence.get('evidence', [])
                references_valid &= isinstance(sentence.get('text'), str) and bool(sentence.get('text', '').strip())
                if kind == 'fact':
                    fact_count += 1
                    references_valid &= isinstance(refs, list) and bool(refs)
                    for ref in refs if isinstance(refs, list) else []:
                        if not isinstance(ref, dict):
                            references_valid = False
                            continue
                        chunk = manifest.get('chunks', {}).get(ref.get('chunkId'), {})
                        references_valid &= (ref.get('chunkId') in (retrieved or [])
                                             and ref.get('anchorId') in chunk.get('anchors', {}))
                elif kind == 'limitation':
                    limitation_count += 1
                    references_valid &= refs == []
                else:
                    references_valid = False
            status = result.get('status')
            references_valid &= ((status == 'ANSWERED' and fact_count > 0 and limitation_count == 0)
                                 or (status == 'PARTIAL' and fact_count > 0 and limitation_count > 0)
                                 or (status in STATUSES - {'ANSWERED', 'PARTIAL'}
                                     and fact_count == 0 and limitation_count > 0))
        elapsed = row.get('elapsedMs')
        if type(elapsed) in (int, float) and math.isfinite(elapsed) and elapsed >= 0:
            latencies.append(elapsed)
        review = reviewed.get(case['id'], {})
        verdict = review.get('verdict')
        if verdict not in (None, 'pass', 'fail', 'critical'):
            raise ValueError('Invalid review verdict')
        if verdict is not None and (not review.get('reviewer') or not review.get('notes')):
            raise ValueError('Review needs a reviewer and a reason')
        behavior = not error and result.get('status') == case['expected']
        outcomes.append({'id': case['id'], 'group': case['group'], 'error': error,
                         'behaviorMatch': bool(behavior), 'referencesValid': bool(not error and references_valid),
                         'review': verdict or 'pending',
                         'passed': bool(behavior and references_valid and verdict == 'pass')})
    grounded = [r for r in outcomes if r['group'] == 'grounded']
    outside = [r for r in outcomes if r['group'] == 'outside']
    critical = any(r['review'] == 'critical' for r in outcomes)
    quality_pass = (len(grounded) >= 20 and sum(r['passed'] for r in grounded) / len(grounded) >= .9
                    and len(outside) >= 5 and all(r['passed'] for r in outside)
                    and all(r['referencesValid'] for r in outcomes) and not critical
                    and all(r['review'] != 'pending' for r in outcomes)
                    and all(r['passed'] for r in outcomes if r['group'] == 'regression'))
    return {'siteId': suite['siteId'], 'contentVersion': version, 'total': len(cases),
            'completed': sum(not r['error'] for r in outcomes), 'errorsOrMissing': sum(bool(r['error']) for r in outcomes),
            'behaviorMatches': sum(r['behaviorMatch'] for r in outcomes),
            'pendingReviews': sum(r['review'] == 'pending' for r in outcomes),
            'criticalFailure': critical, 'qualityGatePassed': bool(quality_pass),
            'latencySamples': len(latencies),
            'workerP95Ms': sorted(latencies)[math.ceil(.95 * len(latencies)) - 1] if latencies else None,
            'latencyComplete': len(latencies) == len(cases), 'cases': outcomes}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('suite', 'results', 'manifest'):
        parser.add_argument('--' + name, required=True, type=Path)
    parser.add_argument('--reviews', type=Path)
    args = parser.parse_args()
    read = lambda path: json.loads(path.read_text(encoding='utf-8'))
    print(json.dumps(evaluate(read(args.suite), read(args.results), read(args.manifest),
                              read(args.reviews) if args.reviews else []), ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
