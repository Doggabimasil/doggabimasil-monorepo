"""Grounding/latency architecture guards using synthetic content and no network."""
import importlib
import json
import os
from pathlib import Path
import types
import unittest
from unittest.mock import Mock, patch

from doggabi_rag import _index, _openai


class CompactPipelineTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        # Contract import records paths, but these tests never read a real corpus.
        settings = types.SimpleNamespace(index_path=Path('/synthetic/index'),
                                         corpus_path=Path('/synthetic/corpus'),
                                         catalog_path=Path('/synthetic/catalog'), site_id='JEONGNEUNG')
        with patch('doggabi_rag.settings.load_settings', return_value=settings):
            cls.compact = importlib.import_module('doggabi_rag._compact')
            cls.planner = importlib.import_module('doggabi_rag._planner')
        cls.settings = settings

    def matches(self):
        return [{'chunk_id': 'chunk-one', 'title': 'Synthetic', 'classification': 'historical_fact',
                 'answer_constraints': [], 'anchors': [{'anchor_id': 'anchor-one', 'text': 'Synthetic evidence.'}]}]

    def candidate(self, text='확인한 내용입니다.', ids=None, status='ANSWERED', kind='fact'):
        return {'status': status, 'sentences': [{'kind': kind, 'text': text,
                'anchor_ids': ['anchor-one'] if ids is None else ids}]}

    def test_source_identity_is_derived_from_retrieved_anchors(self):
        result = self.compact.validate_output(self.candidate(), self.matches(), 'question')
        self.assertEqual(result['sentences'][0]['citations'],
                         [{'chunk_id': 'chunk-one', 'anchor_id': 'anchor-one'}])
        payload = self.compact.build_payload('question', self.matches())
        body = json.loads(payload['contents'][0]['parts'][0]['text'])
        self.assertNotIn('chunk_id', body['evidence'][0])
        self.assertNotIn('sources', body['evidence'][0])

    def test_invalid_or_foreign_evidence_never_becomes_an_answer(self):
        for ids in [['other-site-anchor'], ['anchor-one', 'anchor-one'], [], [{}]]:
            with self.subTest(ids=ids), self.assertRaises(ValueError):
                self.compact.validate_output(self.candidate(ids=ids), self.matches(), 'question')
        for status in ['PARTIAL', 'INSUFFICIENT_EVIDENCE', 'REFUSED', 'NEEDS_CLARIFICATION']:
            with self.subTest(status=status), self.assertRaises(ValueError):
                self.compact.validate_output(self.candidate(status=status), self.matches(), 'question')

    def test_visible_sentence_cap_and_malformed_output(self):
        value = self.compact.validate_output(self.candidate(text='첫째입니다. 둘째입니다.'), self.matches(), 'q')
        self.assertEqual(len(value['sentences']), 2)
        for value in [self.candidate(text='하나입니다. 둘입니다. 셋입니다. 넷입니다.'),
                      self.candidate(text=None), {**self.candidate(), 'url': 'https://invalid.example'},
                      self.candidate(text='https://invalid.example 에서 확인하세요.')]:
            with self.assertRaises(ValueError):self.compact.validate_output(value, self.matches(), 'q')

    def test_folklore_and_nonanswer_states_keep_guards(self):
        matches = self.matches(); matches[0]['classification'] = self.compact._contract.LEGEND
        with self.assertRaises(ValueError):self.compact.validate_output(self.candidate(), matches, 'q')
        self.compact.validate_output(self.candidate(text='그렇다고 전해집니다.'), matches, 'q')
        for status in ['INSUFFICIENT_EVIDENCE', 'REFUSED', 'NEEDS_CLARIFICATION']:
            result = self.compact.validate_output(self.candidate(ids=[], kind='limitation', status=status), matches, 'q')
            self.assertEqual(result['status'], status)
            self.assertEqual(result['sentences'][0]['citations'], [])

    def test_mode_is_opt_in_and_one_generation_uses_answer_budget(self):
        with patch('doggabi_rag.settings.load_settings', return_value=self.settings), \
             patch('doggabi_rag._planner.load_settings', return_value=self.settings), \
             patch.dict(os.environ, {'RAG_PIPELINE': 'compact-hybrid-v1'}):
            engine = self.planner.create_engine()
        self.assertIsInstance(engine, self.compact.CompactAnswerEngine)
        with patch.object(engine, '_key', return_value='synthetic'), patch.object(self.compact, 'post') as post:
            engine._generate({}, 9)
        self.assertEqual(post.call_args.kwargs['generation_stage'], 'answer')
        with patch('doggabi_rag.settings.load_settings', return_value=self.settings), \
             patch('doggabi_rag._planner.load_settings', return_value=self.settings), \
             patch.dict(os.environ, {'RAG_PIPELINE': 'unknown'}), self.assertRaises(ValueError):
            self.planner.create_engine()

    def test_default_planner_and_unimplemented_persona_do_not_silently_change(self):
        with patch.dict(os.environ):
            os.environ.pop('RAG_PIPELINE', None)
            with patch('doggabi_rag._planner.load_settings', return_value=self.settings), \
                 patch.object(self.planner, 'PlanningAnswerEngine') as old:
                self.planner.create_engine()
                old.assert_called_once()
        other = types.SimpleNamespace(site_id='UIREUNG')
        with patch('doggabi_rag.settings.load_settings', return_value=other), self.assertRaises(ValueError):
            self.compact.CompactAnswerEngine(Mock(), '/synthetic/index')

    def test_model_selection_is_bounded(self):
        for model in ['gpt-6-luna', 'gpt-6-sol']:
            with patch.dict(os.environ, {'RAG_OPENAI_MODEL': model}):self.assertEqual(_openai.selected_model(), model)
        with patch.dict(os.environ, {'RAG_OPENAI_MODEL': 'arbitrary'}), self.assertRaises(ValueError):
            _openai.selected_model()

    def test_hybrid_uses_reviewed_rows_only_and_preserves_top_four_and_path(self):
        from doggabi_rag import _hybrid
        vector = _index.pack_vector([1.0] + [0.0] * 767)
        rows = [{'chunk_id': str(i), 'document_id': 'doc-' + str(i), 'site_id': 'JEONGNEUNG',
                 'title': 'synthetic', 'content': 'synthetic fact', 'classification': 'historical_fact',
                 'embedding': vector, 'answer_constraints': '[]', 'claim_evidence': '[]',
                 'production_index_ready': 0} for i in range(8)]
        conn = Mock(); conn.execute.return_value = [{'source_id': 'synthetic-source'}]
        cache = Mock(); cache.get.return_value = vector
        with patch('doggabi_rag.settings.load_settings', return_value=self.settings), \
             patch.object(_index, '_open', return_value=(conn, {})), \
             patch.object(_index, '_eligible_rows', return_value=rows) as eligible:
            result = _hybrid.search_hybrid(cache, 'JEONGNEUNG', 'synthetic')
            self.assertEqual(len(result['matches']), 4)
            self.assertTrue(all(not row['production_index_ready'] for row in result['matches']))
            eligible.assert_called_once_with(conn, {}, 'JEONGNEUNG')
            conn.close.assert_called_once()
            with self.assertRaises(ValueError):_hybrid.search_hybrid(cache, 'UIREUNG', 'synthetic')
            with self.assertRaises(ValueError):_hybrid.search_hybrid(cache, 'JEONGNEUNG', 'synthetic', '/other/index')
            cache.get.assert_called_once_with('synthetic', 'query')


if __name__ == '__main__':unittest.main()
