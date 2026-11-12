"""Frozen denominator, factual-review and cross-site citation release guards."""
import copy
import unittest
from doggabi_rag.quality import evaluate, evaluate_sites


class QualityTests(unittest.TestCase):
    def combined_fixture(self):
        packages = []
        for site, count, outside in [('JEONGNEUNG', 7, 2), ('UIREUNG', 7, 2), ('SIMWOOJANG', 6, 1)]:
            suite, rows, manifest, reviews = self.fixture()
            selected = set(str(i) for i in list(range(count)) + list(range(20, 20 + outside)))
            suite.update(siteId=site, contentVersion=site + '-v1',
                         cases=[case for case in suite['cases'] if case['id'] in selected])
            manifest.update(version=suite['contentVersion'], stories={'story': site})
            manifest['chunks']['c']['siteId'] = site
            rows = [row for row in rows if row['id'] in selected]
            for row in rows:
                row['result']['contentVersion'] = suite['contentVersion']
            packages.append({'suite': suite, 'results': rows, 'manifest': manifest,
                             'reviews': [review for review in reviews if review['id'] in selected]})
        return packages

    def test_combined_gate_uses_twenty_plus_five_across_three_site_versions(self):
        result = evaluate_sites(self.combined_fixture())
        self.assertTrue(result['qualityGatePassed'])
        self.assertEqual(result['grounded'], {'total': 20, 'passed': 20})
        self.assertEqual(result['outside'], {'total': 5, 'passed': 5})
        self.assertEqual(len({case['id'] for case in result['cases']}), 25)
        self.assertFalse(result['productionApprovalEvaluated'])
        self.assertFalse(result['appLatencyEvaluated'])

    def test_combined_gate_keeps_missing_cross_site_critical_and_pending_failures(self):
        for mutation in ('missing', 'foreign', 'critical', 'pending', 'outside'):
            packages = self.combined_fixture()
            if mutation == 'missing': packages[0]['results'].pop(0)
            elif mutation == 'foreign': packages[1]['manifest']['chunks']['c']['siteId'] = 'JEONGNEUNG'
            elif mutation == 'critical': packages[0]['reviews'][0]['verdict'] = 'critical'
            elif mutation == 'pending': packages[2]['reviews'].pop(0)
            else: packages[0]['reviews'][-1]['verdict'] = 'fail'
            self.assertFalse(evaluate_sites(packages)['qualityGatePassed'], mutation)
        packages = self.combined_fixture()
        packages[0]['reviews'][0]['verdict'] = 'fail'
        packages[1]['reviews'][0]['verdict'] = 'fail'
        self.assertTrue(evaluate_sites(packages)['qualityGatePassed'])  # 18/20, all five outside and sources valid.

    def test_combined_gate_rejects_missing_or_duplicate_sites_and_version_mismatch(self):
        packages = self.combined_fixture()
        with self.assertRaises(ValueError): evaluate_sites(packages[:2])
        with self.assertRaises(ValueError): evaluate_sites([packages[0], packages[0], packages[2]])
        packages[0]['manifest']['version'] = 'stale'
        with self.assertRaises(ValueError): evaluate_sites(packages)

    def fixture(self):
        cases = [{'id': str(i), 'group': 'grounded' if i < 20 else 'outside',
                  'expected': 'ANSWERED' if i < 20 else 'INSUFFICIENT_EVIDENCE'} for i in range(25)]
        suite = {'siteId': 'JEONGNEUNG', 'contentVersion': 'v1', 'cases': cases}
        manifest = {'version': 'v1', 'stories': {'story': 'JEONGNEUNG'},
                    'chunks': {'c': {'siteId': 'JEONGNEUNG', 'storyId': 'story', 'anchors': {'a': {}}}}}
        rows = [{'id': case['id'], 'error': None, 'elapsedMs': 100 if i < 24 else 15000,
                 'result': {'contentVersion': 'v1', 'status': case['expected'], 'retrievedChunkIds': ['c'],
                            'sentences': [{'kind': 'fact' if i < 20 else 'limitation', 'text': 'Synthetic.',
                                           'evidence': [{'chunkId': 'c', 'anchorId': 'a'}] if i < 20 else []}]}}
                for i, case in enumerate(cases)]
        reviews = [{'id': c['id'], 'verdict': 'pass', 'reviewer': 'fixture-reviewer',
                    'notes': 'Synthetic evidence reviewed.'} for c in cases]
        return suite, rows, manifest, reviews

    def test_reference_ids_and_behavior_do_not_pass_without_factual_review(self):
        suite, rows, manifest, reviews = self.fixture()
        self.assertFalse(evaluate(suite, rows, manifest)['qualityGatePassed'])
        result = evaluate(suite, rows, manifest, reviews)
        self.assertTrue(result['qualityGatePassed'])
        self.assertEqual(result['workerP95Ms'], 100)  # nearest-rank, not interpolated
        self.assertEqual(result['pendingReviews'], 0)

    def test_eighteen_passes_cannot_hide_two_unreviewed_cases(self):
        suite, rows, manifest, reviews = self.fixture()
        result = evaluate(suite, rows, manifest, reviews[2:])
        self.assertEqual(result['pendingReviews'], 2)
        self.assertFalse(result['qualityGatePassed'])
        reviews[0]['verdict'] = reviews[1]['verdict'] = 'fail'
        self.assertTrue(evaluate(suite, rows, manifest, reviews)['qualityGatePassed'])

    def test_grounded_cases_cannot_replace_answers_with_abstentions(self):
        for status in ('INSUFFICIENT_EVIDENCE', 'REFUSED', 'NEEDS_CLARIFICATION'):
            suite, rows, manifest, reviews = self.fixture()
            suite['cases'][0]['expected'] = status
            with self.subTest(status=status), self.assertRaises(ValueError):
                evaluate(suite, rows, manifest, reviews)

    def test_missing_and_failed_cases_stay_in_denominator(self):
        suite, rows, manifest, reviews = self.fixture()
        rows[0].update(error='AI_TIMEOUT', result=None, elapsedMs=15000)
        rows[1]['elapsedMs'] = 15000
        result = evaluate(suite, rows[:-1], manifest, reviews)
        self.assertEqual(result['total'], 25)
        self.assertEqual(result['errorsOrMissing'], 2)
        self.assertFalse(result['qualityGatePassed'])
        self.assertFalse(result['latencyComplete'])
        self.assertEqual(result['workerP95Ms'], 15000)

    def test_critical_failure_blocks_even_ninety_percent_correct(self):
        suite, rows, manifest, reviews = self.fixture()
        for verdict, passed in [('fail', True), ('critical', False)]:
            reviews[0]['verdict'] = verdict
            result = evaluate(suite, rows, manifest, reviews)
            self.assertEqual(result['qualityGatePassed'], passed)

    def test_foreign_or_unretrieved_or_fabricated_citation_blocks(self):
        for mutation in ('foreign', 'unretrieved', 'anchor', 'version', 'empty_fact', 'cited_limitation'):
            suite, rows, manifest, reviews = self.fixture()
            if mutation == 'foreign': manifest['chunks']['c']['siteId'] = 'UIREUNG'
            elif mutation == 'unretrieved': rows[0]['result']['retrievedChunkIds'] = []
            elif mutation == 'anchor': rows[0]['result']['sentences'][0]['evidence'][0]['anchorId'] = 'invented'
            elif mutation == 'version': rows[0]['result']['contentVersion'] = 'different'
            elif mutation == 'empty_fact': rows[0]['result']['sentences'] = []
            else: rows[24]['result']['sentences'][0]['evidence'] = [{'chunkId': 'c', 'anchorId': 'a'}]
            with self.subTest(mutation=mutation):
                self.assertFalse(evaluate(suite, rows, manifest, reviews)['qualityGatePassed'])

    def test_all_three_canonical_sites_use_identical_thresholds(self):
        for site in ['JEONGNEUNG', 'UIREUNG', 'SIMWOOJANG']:
            suite, rows, manifest, reviews = self.fixture()
            suite['siteId'] = manifest['stories']['story'] = manifest['chunks']['c']['siteId'] = site
            self.assertTrue(evaluate(suite, rows, manifest, reviews)['qualityGatePassed'])

    def test_duplicate_unknown_and_incomplete_suites_never_pass(self):
        suite, rows, manifest, reviews = self.fixture()
        for invalid in [rows + rows[:1], rows + [{'id': 'unknown'}]]:
            with self.assertRaises(ValueError): evaluate(suite, invalid, manifest, reviews)
        suite['cases'][1] = copy.deepcopy(suite['cases'][0])
        with self.assertRaises(ValueError): evaluate(suite, rows, manifest)
        suite, rows, manifest, reviews = self.fixture()
        suite['cases'] = suite['cases'][:19]
        self.assertFalse(evaluate(suite, rows[:19], manifest, reviews[:19])['qualityGatePassed'])
        reviews[0].pop('reviewer')
        with self.assertRaises(ValueError): evaluate(suite, rows[:19], manifest, reviews[:19])


if __name__ == '__main__': unittest.main()
