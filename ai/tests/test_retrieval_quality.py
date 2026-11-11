import unittest
from doggabi_rag.retrieval_quality import evaluate, evaluate_bundle


class RetrievalQualityTests(unittest.TestCase):
    def test_stale_results_cannot_be_scored_against_a_new_corpus(self):
        suite = {'contentVersion': 'v2', 'cases': [{'id': 'a', 'relevantDocumentIds': ['doc']}]}
        corpus = {'version': 'v2', 'documents': [{'document_id': 'doc'}]}
        results = {'contentVersion': 'v1', 'rows': [{'id': 'a', 'retrievedDocumentIds': ['doc']}]}
        with self.assertRaises(ValueError):
            evaluate_bundle(suite, results, corpus)
        results['contentVersion'] = 'v2'
        self.assertEqual(evaluate_bundle(suite, results, corpus)['allGoldTop4'], 1)

    def test_missing_and_failed_cases_are_not_dropped(self):
        suite = {'cases': [{'id': str(i), 'relevantDocumentIds': ['a']} for i in range(3)]}
        rows = [{'id': '0', 'retrievedDocumentIds': ['a'], 'elapsedMs': 2},
                {'id': '1', 'retrievedDocumentIds': [], 'error': 'timeout'}]
        result = evaluate(suite, rows, ['a'])
        self.assertEqual(result['groundedCases'], 3)
        self.assertEqual(result['allGoldTop4'], 1)
        self.assertEqual(result['missingOrFailed'], 2)
        self.assertEqual(result['meanRecallTop4'], 1 / 3)
        self.assertEqual(result['localLatencySamples'], 1)
        self.assertFalse(result['answerQualityEvaluated'])

    def test_corpus_gaps_and_candidate_ranking_gaps_are_separate(self):
        suite = {'cases': [{'id': 'ranking', 'relevantDocumentIds': ['b']},
                           {'id': 'corpus', 'relevantDocumentIds': ['missing']},
                           {'id': 'outside', 'relevantDocumentIds': []}]}
        rows = [{'id': case['id'], 'retrievedDocumentIds': ['a'],
                 'candidateDocumentIds': ['a', 'b']} for case in suite['cases']]
        result = evaluate(suite, rows, ['a', 'b'])
        self.assertEqual(result['groundedCases'], 2)
        self.assertEqual(result['allGoldTop4'], 0)
        self.assertEqual(result['allGoldInCandidates'], 1)
        self.assertEqual(result['corpusGapCases'], 1)
        self.assertEqual(result['noGoldCases'], 1)

    def test_unknown_duplicate_or_fabricated_results_cannot_inflate_metrics(self):
        suite = {'cases': [{'id': 'a', 'relevantDocumentIds': ['doc']}]}
        row = {'id': 'a', 'retrievedDocumentIds': ['doc']}
        invalid = [[row, row], [{**row, 'id': 'unknown'}],
                   [{**row, 'retrievedDocumentIds': ['fabricated']}],
                   [{**row, 'retrievedDocumentIds': ['doc', 'doc']}],
                   [{**row, 'candidateDocumentIds': []}],
                   [{**row, 'error': 'timeout'}],
                   [{**row, 'elapsedMs': float('nan')}],
                   [{**row, 'retrievedDocumentIds': ['1', '2', '3', '4', '5']}]]
        for rows in invalid:
            with self.subTest(rows=rows), self.assertRaises(ValueError):
                evaluate(suite, rows, ['doc', '1', '2', '3', '4', '5'])

    def test_no_results_never_becomes_success_or_latency_evidence(self):
        result = evaluate({'cases': [{'id': 'a', 'relevantDocumentIds': ['doc']}]}, [], ['doc'])
        self.assertEqual(result['meanRecallTop4'], 0)
        self.assertIsNone(result['localRetrievalP95Ms'])


if __name__ == '__main__':
    unittest.main()
