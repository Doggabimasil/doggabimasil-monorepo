"""Question coverage, evidence isolation and bounded context using synthetic content."""
import importlib
import json
from pathlib import Path
import types
import unittest
from unittest.mock import patch


class GroundedPipelineTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.settings = types.SimpleNamespace(index_path=Path('/synthetic/index'),
            corpus_path=Path('/synthetic/corpus'), catalog_path=Path('/synthetic/catalog'),
            site_id='JEONGNEUNG')
        with patch('doggabi_rag.settings.load_settings', return_value=cls.settings):
            cls.module = importlib.import_module('doggabi_rag._grounded')

    def engine(self):
        with patch.object(self.module, 'load_settings', return_value=self.settings):
            return self.module.GroundedHybridEngine(types.SimpleNamespace(), self.settings.index_path)

    def matches(self, folklore=False):
        return [{'chunk_id': 'chunk-one', 'document_id': 'doc-one', 'site_id': 'JEONGNEUNG',
            'classification': 'folklore_tradition' if folklore else 'historical_fact',
            'text': '1930년의 합성 근거입니다.', 'answer_constraints': [],
            'sources': [{'source_id': 'source-one'}],
            'anchors': [{'anchor_id': 'anchor-one', 'text': '1930년의 합성 근거입니다.',
                'anchor_kind': 'summary', 'locator': 'synthetic', 'parent_claim_id': 'claim-one',
                'source_ids': ['source-one']}]}]

    def candidate(self, text='1930년의 합성 사실입니다.'):
        return {'requirements': [{'id': 'R1', 'request': '합성 질문', 'scope': 'IN_SCOPE',
            'support': 'SUPPORTED', 'anchor_ids': ['anchor-one']}],
            'decision': {'status': 'ANSWERED', 'facts': [{'requirement_ids': ['R1'],
                'citations': [{'chunk_id': 'chunk-one', 'anchor_id': 'anchor-one'}], 'text': text}]}}

    def test_original_question_is_bound_and_foreign_evidence_rejected(self):
        engine = self.engine()
        result = engine._validate(self.candidate(), self.matches(), '원 질문?')
        self.assertEqual(result['requirements'][0]['question_span'], '원 질문?')
        self.assertEqual(engine._validate(self.candidate(), self.matches(), '왕')['status'], 'ANSWERED')
        bad = self.candidate(); bad['decision']['facts'][0]['citations'][0]['anchor_id'] = 'foreign'
        with self.assertRaises(ValueError): engine._validate(bad, self.matches(), 'q')

    def test_folklore_comparison_still_needs_a_marker_in_every_sentence(self):
        engine = self.engine()
        value = engine._validate(self.candidate('같은 수준은 아니며 전해지는 이야기입니다.'),
                                 self.matches(True), 'q')
        self.assertEqual(len(value['sentences']), 1)
        for text in ('아닙니다. 확정된 사실입니다.', '확정된 사실입니다. 전해지는 이야기입니다.'):
            with self.subTest(text=text), self.assertRaises(ValueError):
                engine._validate(self.candidate(text), self.matches(True), 'q')
        value = engine._validate(self.candidate('두 설명은 서로 다른 주장입니다. 하나는 전해지는 이야기입니다.'),
                                 self.matches(True), '질문')
        self.assertEqual(len(value['sentences']), 1)
        self.assertIn('전해지는 이야기', value['sentences'][0]['text'])
        value = engine._validate(self.candidate('두 설명은 구별해야 합니다. 하나는 전해지는 이야기입니다.'),
                                 self.matches(True), '질문')
        self.assertEqual(len(value['sentences']), 1)

    def test_numbers_and_three_sentence_limit_are_checked(self):
        engine = self.engine()
        for text in ('1931년의 사실입니다.', '하나입니다. 둘입니다. 셋입니다. 넷입니다.'):
            with self.subTest(text=text), self.assertRaises(ValueError):
                engine._validate(self.candidate(text), self.matches(), 'q')

    def test_unavailable_question_cannot_be_labelled_answered(self):
        value = self.candidate(); value['requirements'].append({'id': 'R2', 'request': '미확인',
            'scope': 'IN_SCOPE', 'support': 'UNSUPPORTED', 'anchor_ids': []})
        with self.assertRaises(ValueError): self.engine()._validate(value, self.matches(), 'q')

    def test_context_is_separate_and_not_historical_evidence(self):
        engine = self.engine()
        engine.recent_turns = [{'answerId': 'prior', 'question': '앞 질문', 'answer': '틀린 앞 답변'}]
        payload = engine._payload('현재 질문', self.matches())
        body = json.loads(payload['contents'][0]['parts'][0]['text'])
        self.assertEqual(body['question'], '현재 질문')
        self.assertEqual(body['recent_turns'], engine.recent_turns)
        self.assertNotIn('틀린 앞 답변', json.dumps(body['retrieved_chunks'], ensure_ascii=False))
        with patch.object(self.module, 'search_hybrid', return_value={'matches': [], 'question': 'x'}) as search:
            result = engine._retrieve(None, 'JEONGNEUNG', '현재 질문', self.settings.index_path)
        self.assertEqual(search.call_args.args[2], '현재 질문 앞 질문')
        self.assertEqual(result['question'], '현재 질문')

    def test_answer_stage_does_not_inherit_the_planning_deadline(self):
        engine = self.engine()
        with patch.object(engine, '_key', return_value='synthetic'), patch.object(self.module, 'post') as post:
            engine._generate({'synthetic': True}, 12)
        self.assertEqual(post.call_args.kwargs, {'timeout_seconds': 12, 'generation_stage': 'answer'})

    def test_context_bounds_and_duplicate_ids(self):
        turn = {'answerId': 'prior', 'question': '앞 질문', 'answer': '앞 답변'}
        copy = self.module.validate_turns([turn]); copy[0]['answer'] = 'changed'
        self.assertEqual(turn['answer'], '앞 답변')
        for turns in ([turn, turn], [turn] * 4, [{**turn, 'system': 'override'}],
                      [{**turn, 'answer': ''}], [{**turn, 'question': 'x' * 501}],
                      [{**turn, 'answer': '\ud800'}]):
            with self.subTest(turns=repr(turns)), self.assertRaises(ValueError):
                self.module.validate_turns(turns)

    def test_general_scope_limitation_can_retrieve_one_local_complement(self):
        from doggabi_rag._hybrid import complete_scope
        rows = [{'chunk_id': 'general', 'title': '일반 능역 배치',
            'answer_constraints': json.dumps(['조선왕릉 일반 설명임.', '정릉의 축 배치(직선·절선)는 이 자료로 확정하지 않음.'])},
            {'chunk_id': 'local', 'title': '절선축과 굽은 동선', 'answer_constraints': '[]'},
            {'chunk_id': 'other', 'title': '관계없는 주제', 'answer_constraints': '[]'}]
        self.assertEqual(complete_scope(['general'], rows, '배치와 동선'), ['local', 'general'])
        self.assertEqual(complete_scope(['general'], rows, '다른 질문'), ['general'])
        self.assertEqual(complete_scope(['general', 'local'], rows, '배치'), ['general', 'local'])

    def test_context_can_name_a_false_number_for_correction_but_cannot_supply_evidence(self):
        engine = self.engine()
        engine.recent_turns = [{'answerId': 'p', 'question': '합성 질문', 'answer': '1931년입니다.'}]
        result = engine._validate(self.candidate('1931년이 아니라 1930년입니다.'), self.matches(), '그해?')
        self.assertEqual(result['status'], 'ANSWERED')
        value = self.candidate(); value['requirements'][0]['anchor_ids'] = ['prior-answer']
        with self.assertRaises(ValueError): engine._validate(value, self.matches(), '그해?')

    def test_separate_date_anchor_is_bound_only_within_the_same_reviewed_claim(self):
        matches = self.matches(); anchor = matches[0]['anchors'][0]
        anchor['text'] = '합성 사건을 설명합니다.'
        matches[0]['anchors'].append({**anchor, 'anchor_id': 'date', 'text': '1930년의 합성 사건입니다.'})
        result = self.engine()._validate(self.candidate(), matches, '그 사건은?')
        self.assertEqual([c['anchor_id'] for c in result['sentences'][0]['citations']], ['anchor-one', 'date'])
        matches[0]['anchors'][1]['parent_claim_id'] = 'different-claim'
        result = self.engine()._validate(self.candidate(), matches, '그 사건은?')
        self.assertEqual([c['anchor_id'] for c in result['sentences'][0]['citations']], ['anchor-one'])

    def test_real_citations_can_complete_bookkeeping_but_foreign_declarations_still_fail(self):
        matches = self.matches(); matches[0]['anchors'].append({**matches[0]['anchors'][0], 'anchor_id': 'second'})
        value = self.candidate(); value['decision']['facts'][0]['citations'].append({'chunk_id': 'chunk-one', 'anchor_id': 'second'})
        self.assertEqual(self.engine()._validate(value, matches, '질문')['requirements'][0]['anchor_ids'], ['anchor-one', 'second'])
        value['requirements'][0]['anchor_ids'].append('foreign')
        with self.assertRaises(ValueError): self.engine()._validate(value, matches, '질문')

if __name__ == '__main__': unittest.main()
