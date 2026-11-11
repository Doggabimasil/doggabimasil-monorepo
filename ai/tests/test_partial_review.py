"""Directness filtering cannot invent history, citations or silently accept an invalid review."""
from copy import deepcopy
import unittest
from doggabi_rag._engine import OutputValidationError
from doggabi_rag import _partial_review as review


class PartialReviewTests(unittest.TestCase):
    def draft(self):
        return {'status': 'PARTIAL', 'sentences': [
            {'kind': 'fact', 'text': '확인한 속성입니다.', 'citations': [{'chunk_id': 'c', 'anchor_id': 'a'}]},
            {'kind': 'limitation', 'text': '다른 속성은 현재 자료에서 확인할 수 없습니다.', 'citations': []}]}

    def test_background_only_does_not_remain_partial(self):
        value = review.apply_review(self.draft(), {'direct_fact_indices': []}, 'JEONGNEUNG')
        self.assertEqual(value['status'], 'INSUFFICIENT_EVIDENCE')
        self.assertTrue(all(s['kind'] == 'limitation' and s['citations'] == [] for s in value['sentences']))
        self.assertNotIn('확인한 속성', str(value))

    def test_only_existing_text_and_citations_can_be_retained(self):
        draft = self.draft();original = deepcopy(draft)
        self.assertEqual(review.apply_review(draft, {'direct_fact_indices': [0]}, 'JEONGNEUNG'), original)
        self.assertEqual(draft, original)

    def test_review_uses_original_sentence_indices_including_leading_limitations(self):
        draft = self.draft();draft['sentences'].reverse()
        self.assertEqual(review.apply_review(draft, {'direct_fact_indices': [1]}, 'JEONGNEUNG'), draft)

    def test_invalid_reviewer_output_is_failure_not_missing_data(self):
        for value in [{'direct_fact_indices': [7]}, {'direct_fact_indices': [True]},
                      {'direct_fact_indices': [0, 0]}, {'direct_fact_indices': '0'},
                      {'direct_fact_indices': [1]}, {'direct_fact_indices': [], 'answer': 'invented'}]:
            with self.subTest(value=value), self.assertRaises(OutputValidationError):
                review.apply_review(self.draft(), value, 'JEONGNEUNG')
        draft = self.draft();draft['status'] = 'ANSWERED'
        with self.assertRaises(OutputValidationError):review.apply_review(draft, {'direct_fact_indices': [0]}, 'JEONGNEUNG')


if __name__ == '__main__':unittest.main()
