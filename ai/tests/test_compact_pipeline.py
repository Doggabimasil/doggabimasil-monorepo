"""Grounding/latency architecture guards using synthetic content and no network."""
import importlib
import json
import os
from pathlib import Path
import types
import time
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

    def test_answered_with_a_limitation_is_relabelled_partial_only_in_that_direction(self):
        fact = {'kind': 'fact', 'text': '확인한 내용입니다.', 'anchor_ids': ['anchor-one']}
        limit = {'kind': 'limitation', 'text': '그 부분은 확인하기 어렵습니다.', 'anchor_ids': []}
        result = self.compact.validate_output({'status': 'ANSWERED', 'sentences': [fact, limit]}, self.matches(), 'q')
        self.assertEqual(result['status'], 'PARTIAL')
        for status, sentences in [('PARTIAL', [fact]), ('INSUFFICIENT_EVIDENCE', [fact, limit]),
                                  ('REFUSED', [fact, limit]), ('ANSWERED', [limit])]:
            with self.subTest(status=status), self.assertRaises(ValueError):
                self.compact.validate_output({'status': status, 'sentences': sentences}, self.matches(), 'q')

    def test_dates_must_come_from_the_question_or_retrieved_evidence(self):
        matches = self.matches()
        matches[0]['anchors'][0]['text'] = '1669년 10월 1일 부묘가 거행되었다.'
        ok = self.compact.validate_output(self.candidate(text='1669년 10월 1일에 모셨사옵니다.'), matches, 'q')
        self.assertEqual(ok['status'], 'ANSWERED')
        self.compact.validate_output(self.candidate(text='1398년보다 앞서 1669년에 모셨사옵니다.'), matches, '1398년에도?')
        for text in ['1669년 10월 1분에 모셨사옵니다.', '1670년에 모셨사옵니다.']:
            with self.subTest(text=text), self.assertRaises(ValueError):
                self.compact.validate_output(self.candidate(text=text), matches, 'q')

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

    def test_bare_polarity_stays_with_same_evidence_without_weakening_folklore_checks(self):
        matches = self.matches(); matches[0]['classification'] = self.compact._contract.LEGEND
        value = self.candidate(text='아니옵니다. 그렇게 전해지는 이야기이옵니다.')
        result = self.compact.validate_output(value, matches, 'q')
        self.assertEqual(len(result['sentences']), 1)
        self.assertEqual(result['sentences'][0]['text'], '아니옵니다, 그렇게 전해지는 이야기이옵니다.')
        for text in ['아니옵니다. 확인한 사실입니다.',
                     '아니옵니다. 첫 전승입니다. 둘째 전승입니다. 셋째 전승입니다. 넷째 전승입니다.']:
            with self.assertRaises(ValueError):
                self.compact.validate_output(self.candidate(text=text), matches, 'q')
        separate = self.candidate(text='아니옵니다.')
        separate['sentences'].append(self.candidate(text='전해지는 이야기입니다.')['sentences'][0])
        with self.assertRaises(ValueError):self.compact.validate_output(separate, matches, 'q')

    def test_comparison_can_link_only_previously_selected_reviewed_context(self):
        anchors = {
            'a': ({'chunk_id': 'chunk-a'}, {'text': '보관실은 물건을 보관한다.'}),
            'b': ({'chunk_id': 'chunk-b'}, {'text': '휴게실은 잠시 쉬는 곳이다.'}),
            'unused': ({'chunk_id': 'chunk-c'}, {'text': '보관실의 다른 설명.'}),
        }
        sentences = [
            {'kind': 'fact', 'text': '보관실은 물건을 보관합니다.',
             'citations': [{'chunk_id': 'chunk-a', 'anchor_id': 'a'}]},
            {'kind': 'fact', 'text': '휴게실은 보관실과 달리 잠시 쉬는 곳입니다.',
             'citations': [{'chunk_id': 'chunk-b', 'anchor_id': 'b'}]},
        ]
        result = self.compact.bind_comparison_context(sentences, anchors)
        self.assertEqual([c['anchor_id'] for c in result[1]['citations']], ['b', 'a'])
        self.assertNotIn('unused', str(result))
        self.compact.bind_comparison_context(sentences, anchors)
        self.assertEqual(len(result[1]['citations']), 2)
        # No earlier selected anchor: never invent a reference or borrow another answer.
        isolated = [{'kind': 'fact', 'text': '보관실처럼 다른 곳입니다.',
                     'citations': [{'chunk_id': 'chunk-b', 'anchor_id': 'b'}]}]
        self.assertEqual(len(self.compact.bind_comparison_context(isolated, anchors)[0]['citations']), 1)

    def test_unbound_person_questions_do_not_call_embedding_or_generation(self):
        with patch('doggabi_rag.settings.load_settings', return_value=self.settings):
            engine = self.compact.CompactAnswerEngine(Mock(), '/synthetic/index')
        with patch.object(self.compact.AnswerEngine, 'answer', side_effect=AssertionError('no network')):
            for question in ['그 인물은 어디에서 살았어?', '저 사람의 생애가 궁금해', '이 분은 언제 태어났어?']:
                result = engine.answer(question)
                self.assertEqual(result['result']['status'], 'NEEDS_CLARIFICATION')
                self.assertEqual(result['retrieval']['matches'], [])
                self.assertEqual(engine.generation_calls, 0)
                self.assertEqual(result['result']['sentences'][0]['citations'], [])
        with patch.object(self.compact.AnswerEngine, 'answer', return_value={'state': 'FAILED'}) as normal:
            for question in ['신덕왕후는 언제 죽었어?', '그런데 정릉은 어디에 처음 있었어?',
                             '그분(태조)은 어디에 묻혔어?', '그분은 태조인데 정릉에 묻혔어?', '이 사람은 신덕왕후야?']:
                self.assertEqual(engine.answer(question), {'state': 'FAILED'})
            self.assertEqual(normal.call_count, 5)

    def test_default_planner_clarifies_unbound_people_without_provider_or_retrieval(self):
        cache = Mock()
        with patch.object(self.planner, 'load_settings', return_value=self.settings):
            engine = self.planner.PlanningAnswerEngine(cache, provider=Mock(side_effect=AssertionError('no provider')),
                                                      db_path='/synthetic/index', topic_metadata=[{'document_id': 'synthetic', 'original_title': 'Synthetic', 'embedding_title': 'Synthetic'}])
        engine.current_plan = {'stale': True}
        with patch.object(self.planner.AnswerEngine, 'answer', side_effect=AssertionError('no retrieval')):
            for question in ['그 사람은 언제 태어났어?', '그분이 죽은 날짜가 어떻게 돼?', '저 인물의 이름은 뭐야?']:
                value = engine.answer(question)
                self.assertEqual(value['result']['status'], 'NEEDS_CLARIFICATION')
                self.assertEqual(value['retrieval']['matches'], [])
                self.assertEqual(engine.generation_calls, 0)
                self.assertIsNone(engine.current_plan)
        with patch.object(self.planner.AnswerEngine, 'answer', return_value={'normal': True}) as normal:
            for question in ['신덕왕후는 언제 죽었어?', '그분(태조)은 어디에 묻혔어?', '그분은 태조인데 정릉에 묻혔어?']:
                self.assertEqual(engine.answer(question), {'normal': True})
            self.assertEqual(normal.call_count, 3)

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

    def test_partial_review_failure_and_deadline_do_not_expose_unreviewed_text(self):
        from copy import deepcopy
        with patch('doggabi_rag.settings.load_settings', return_value=self.settings):
            engine = self.compact.CompactAnswerEngine(Mock(), '/synthetic/index')
        draft = {'state': 'LOCAL_RESULT_READY', 'result': {'status': 'PARTIAL', 'sentences': [
            {'kind': 'fact', 'text': '초안입니다.', 'citations': [{'chunk_id': 'chunk-one', 'anchor_id': 'anchor-one'}]},
            {'kind': 'limitation', 'text': '현재 자료에서 확인할 수 없습니다.', 'citations': []}]},
            'retrieval': {'question': '질문', 'matches': self.matches()}}
        with patch.object(self.compact.AnswerEngine, 'answer', side_effect=lambda q: deepcopy(draft)), \
             patch.object(engine, '_remaining', return_value=5), \
             patch.object(engine, '_generate', return_value=({}, None)) as generate:
            value = engine.answer('명시한 대상의 질문')
            self.assertEqual(value['state'], 'FAILED');self.assertIsNone(value['result'])
            self.assertEqual(generate.call_count, 1)
        with patch.object(self.compact.AnswerEngine, 'answer', side_effect=lambda q: deepcopy(draft)), \
             patch.object(engine, '_remaining', side_effect=TimeoutError()):
            value = engine.answer('명시한 대상의 질문')
            self.assertEqual(value['error'], 'AI_TIMEOUT');self.assertIsNone(value['result'])

    def test_default_grounded_engine_and_mismatched_site_are_explicit(self):
        with patch.dict(os.environ):
            os.environ.pop('RAG_PIPELINE', None)
            with patch('doggabi_rag._planner.load_settings', return_value=self.settings), \
             patch('doggabi_rag._grounded.GroundedHybridEngine') as current:
                self.planner.create_engine()
                current.assert_called_once()
        other = types.SimpleNamespace(site_id='UIREUNG')
        with patch('doggabi_rag.settings.load_settings', return_value=other), self.assertRaises(ValueError):
            self.compact.CompactAnswerEngine(Mock(), '/synthetic/index')

    def test_planned_hybrid_preserves_plan_and_uses_one_planning_call(self):
        topics = [{'document_id': 'topic', 'original_title': 'Original', 'embedding_title': 'Search title'}]
        plan = {'topic_ids': ['topic'], 'requirements': [
            {'id': 'R1', 'request': 'time', 'scope': 'IN_SCOPE'}]}
        response = {'candidates': [{'finishReason': 'STOP', 'content': {
            'parts': [{'text': json.dumps(plan)}]}}]}
        provider = Mock(return_value=({}, response))
        with patch.object(self.planner, 'load_settings', return_value=self.settings):
            engine = self.planner.PlanningAnswerEngine(Mock(), provider=provider,
                db_path='/synthetic/index', topic_metadata=topics, retrieval_mode='hybrid')
        engine.deadline = time.monotonic() + 15
        with patch('doggabi_rag._hybrid.search_hybrid', return_value={
                'question': 'compiled query', 'matches': []}) as hybrid, \
             patch.object(self.planner, 'search', side_effect=AssertionError('dense path')):
            result = engine._planned_retrieve(engine.cache, 'JEONGNEUNG', '정릉 질문', '/synthetic/index')
        self.assertEqual(provider.call_count, 1)
        hybrid.assert_called_once_with(engine.cache, 'JEONGNEUNG', '정릉 질문 Search title', '/synthetic/index')
        self.assertEqual(result['question'], '정릉 질문')
        self.assertEqual(result['planning']['requirements'][0]['question_span'], '정릉 질문')
        self.assertFalse(result['planning']['historical_evidence'])

    def test_planned_hybrid_is_explicit_and_ambiguous_subject_uses_no_calls(self):
        topics = [{'document_id': 'topic', 'original_title': 'Original', 'embedding_title': 'Search title'}]
        with patch.object(self.planner, 'load_settings', return_value=self.settings), \
             patch.object(self.planner, 'topic_registry', return_value=topics), \
             patch.dict(os.environ, {'RAG_PIPELINE': 'planned-hybrid-v1'}):
            engine = self.planner.create_engine()
        self.assertEqual(engine.retrieval_mode, 'hybrid')
        with patch.object(engine, '_source_provider', side_effect=AssertionError('provider')), \
             patch.object(engine.cache, 'get', side_effect=AssertionError('embedding')):
            result = engine.answer('그 사람은 언제 태어났어?')
        self.assertEqual(result['result']['status'], 'NEEDS_CLARIFICATION')
        self.assertTrue(result['prompt_version'].endswith('-hybrid'))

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


    def test_spoken_persona_rejects_modern_attribution_in_facts_and_limits(self):
        for text in ['국가유산청에 따르면 그러하옵니다.', '서울신문에서 전하였사옵니다.',
                     '모든 기록에도 남아 있지 않사옵니다.', '공식 설명에 따르면 그러하옵니다.',
                     '자료에 따르면 그러하옵니다.']:
            with self.subTest(text=text), self.assertRaises(ValueError):
                self.compact.validate_output(self.candidate(text=text), self.matches(), 'q')
            with self.subTest(text=text), self.assertRaises(ValueError):
                self.compact.validate_output(self.candidate(text=text, ids=[], kind='limitation',
                    status='INSUFFICIENT_EVIDENCE'), self.matches(), 'q')
        for text in ['제가 떠난 뒤 1669년에 옮겨졌다고 전하옵니다.',
                     '예조에서 의례를 맡았사옵니다.', '이 부분은 제가 확실히 말씀드리기 어렵사옵니다.']:
            self.compact._contract._sentence(text)
        self.assertIn('사후 사건', self.planner.SYSTEM)
        self.assertIn('사후 사건', self.compact.SYSTEM)

    def test_lexical_pipeline_selection_and_clarification_use_no_provider(self):
        from doggabi_rag import _hybrid
        with patch('doggabi_rag.settings.load_settings', return_value=self.settings), \
             patch('doggabi_rag._planner.load_settings', return_value=self.settings), \
             patch.dict(os.environ, {'RAG_PIPELINE': 'compact-lexical-v1'}):
            engine = self.planner.create_engine()
        self.assertIs(engine.retriever, _hybrid.search_lexical)
        with patch.object(engine, '_generate') as generate, patch.object(engine.cache, 'get') as embed:
            value = engine.answer('그 사람은 언제 태어났어?')
        self.assertEqual(value['result']['status'], 'NEEDS_CLARIFICATION')
        self.assertIn('compact-lexical', value['prompt_version'])
        generate.assert_not_called(); embed.assert_not_called()


if __name__ == '__main__':unittest.main()
