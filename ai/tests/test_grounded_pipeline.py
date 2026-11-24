from copy import deepcopy
"""Question coverage, evidence isolation and bounded context using synthetic content."""
import importlib
import json
import re
from pathlib import Path
import types
import unittest
from unittest.mock import patch

from doggabi_rag import _site_profile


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

    def test_an_unnamed_pair_is_asked_for_names_without_generation(self):
        for question in ('둘 중 누가 먼저 세상을 떠났어?', '두 사람 중 누가 먼저 세상을 떠났나요?', '두 분 중 누가 먼저 태어났나요?'):
            engine = self.engine()
            engine.cache = types.SimpleNamespace(begin_request=lambda: None)
            engine.provider = lambda *a: self.fail('no generation expected')
            result = engine.answer(question)['result']
            self.assertEqual(result['status'], 'NEEDS_CLARIFICATION', question)
            self.assertEqual(result['sentences'][0]['text'], '비교하시는 두 대상의 이름을 알려 주시겠습니까?')
        self.assertIsNone(self.module.UNBOUND_PAIR.match('두 능은 같은 해에 만들어졌어?'))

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

    def test_comparison_and_its_legend_as_two_facts_become_one_cited_statement(self):
        matches = self.matches(True)
        matches[0]['anchors'].append({**matches[0]['anchors'][0], 'anchor_id': 'anchor-two'})
        value = self.candidate('북향과 그 까닭은 서로 다른 주장입니다.')
        value['requirements'][0]['anchor_ids'].append('anchor-two')
        value['decision']['facts'].append({'requirement_ids': ['R1'],
            'citations': [{'chunk_id': 'chunk-one', 'anchor_id': 'anchor-two'}],
            'text': '사람들은 내가 남쪽을 피하려 하였다고들 합니다.'})
        result = self.engine()._validate(value, matches, '같은 수준의 근거야?')
        self.assertEqual(len(result['sentences']), 1)
        self.assertEqual(len(result['sentences'][0]['citations']), 2)
        value['decision']['facts'][0]['text'] = '북향은 관찰된 사실입니다.'
        with self.assertRaises(ValueError):  # An unmarked assertion about a legend chunk still fails.
            self.engine()._validate(value, matches, '같은 수준의 근거야?')

    def test_open_engine_answers_in_character_without_retrieved_evidence(self):
        import json as _json
        engine = self.engine()
        engine.cache = types.SimpleNamespace(begin_request=lambda: None)
        engine.retriever = lambda *a: {'matches': [], 'question': '너 ChatGPT지?'}
        reply = {'requirements': [{'id': 'R1', 'request': '정체', 'scope': 'OUT_OF_SCOPE',
                                   'support': 'UNSUPPORTED', 'anchor_ids': []}],
                 'decision': {'status': 'ANSWERED', 'facts': [], 'general': [
                     {'requirement_ids': ['R1'], 'text': '그런 이름은 처음 듣사옵니다, 저는 이 정릉의 주인이옵니다.'}]}}
        seen = []
        engine.provider = lambda payload, remaining: (seen.append(payload) or {}, {'candidates': [
            {'finishReason': 'STOP', 'content': {'parts': [{'text': _json.dumps(reply, ensure_ascii=False)}]}}]})
        out = engine.answer('너 ChatGPT지?')
        self.assertEqual(len(seen), 1)
        self.assertEqual(out['result']['status'], 'ANSWERED')
        self.assertEqual(out['result']['sentences'][0]['citations'], [])
        self.assertNotIn('retrieved_chunks": [{', seen[0]['contents'][0]['parts'][0]['text'])

    def test_distancing_clause_is_trimmed_from_uncited_speech_only(self):
        persona = importlib.import_module('doggabi_rag._persona')
        self.assertEqual(persona.trim_hedge('사이가 좋았는지는 나도 한마디로 말하기 어렵지만, 아우가 왕위를 이었소.'),
                         '아우가 왕위를 이었소.')
        self.assertEqual(persona.trim_hedge('어찌 어려운 마음이 없었겠소마는, 무서웠다고만 말할 수는 없소.'),
                         '어찌 어려운 마음이 없었겠소.')
        self.assertTrue(persona.distances('왕이 되기 싫었다고만 할 수는 없소.'))
        self.assertFalse(persona.distances('모두 나쁘다 할 수는 없습니다.'))
        for kept in ('원망 한마디로 묶기엔 얽힌 일이 많았소.', '무엇이 내 명을 재촉했는지는 나도 모를 일이오.'):
            self.assertFalse(persona.distances(kept))
            self.assertEqual(persona.trim_hedge(kept), kept)
        self.assertEqual(persona.natural_particles('허허, 그렇사옵니다. 아이고 반갑사옵니다.'), '그렇사옵니다. 반갑사옵니다.')
        value = {'requirements': [{'id': 'R1', 'request': '사이', 'scope': 'IN_SCOPE', 'support': 'UNSUPPORTED', 'anchor_ids': []}],
                 'decision': {'status': 'ANSWERED', 'facts': [], 'general': [
                     {'requirement_ids': ['R1'], 'text': '그건 나도 모르겠사옵니다. 태조와 저는 부부였사옵니다.'},
                     {'requirement_ids': ['R1'], 'text': '마음은 나도 말하기 어렵사오나, 어찌 정이 없었겠사옵니까?'}]}}
        texts = [x['text'] for x in self.engine()._validate(value, self.matches(), 'q')['sentences']]
        self.assertEqual(texts, ['태조와 저는 부부였사옵니다.', '어찌 정이 없었겠사옵니까?'])
        fact = self.candidate('그 까닭은 단정할 수 없으나, 1930년의 합성 사실입니다.')
        self.assertIn('단정할 수 없으나', self.engine()._validate(fact, self.matches(), 'q')['sentences'][0]['text'])

    def test_supported_label_without_any_anchor_or_fact_is_checked_as_uncited(self):
        value = {'requirements': [{'id': 'R1', 'request': '옥중', 'scope': 'IN_SCOPE', 'support': 'SUPPORTED', 'anchor_ids': []}],
                 'decision': {'status': 'ANSWERED', 'facts': [], 'general': [
                     {'requirement_ids': ['R1'], 'text': '옥중에서도 뜻을 굽히지 않았습니다.'}]}}
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual(result['sentences'][0]['citations'], [])
        self.assertEqual(result['sentences'][0]['kind'], 'general')

    def test_persona_opener_before_a_cited_legend_is_dropped_not_fatal(self):
        value = self.candidate('거짓을 보태지 않겠사옵니다. 사람들은 1930년의 합성 근거를 전하옵니다.')
        result = self.engine()._validate(value, self.matches(True), 'q')
        self.assertEqual([s['text'] for s in result['sentences']], ['사람들은 1930년의 합성 근거를 전하옵니다.'])
        with self.assertRaises(ValueError):  # Restating the legend as plain fact still fails.
            self.engine()._validate(self.candidate('합성 근거입니다. 사람들은 그리 전하옵니다.'), self.matches(True), 'q')

    def test_cited_legend_keeps_hearsay_but_drops_doubt_about_who_it_is(self):
        value = self.candidate('사람들은 태조께서 그 여인을 맞으셨다고들 하오나, 그 이야기가 저를 가리킨다고는 알 수 없사옵니다.')
        result = self.engine()._validate(value, self.matches(True), 'q')
        self.assertEqual(result['sentences'][0]['text'], '사람들은 태조께서 저를 맞으셨다고들 하옵니다.')
        kept = self.engine()._validate(self.candidate('1930년의 합성 사실이나, 그 까닭은 단정할 수 없사옵니다.'), self.matches(), 'q')
        self.assertIn('단정할 수 없사옵니다', kept['sentences'][0]['text'])  # Reviewed limits stay in facts.

    def test_numbers_and_three_sentence_limit_are_checked(self):
        engine = self.engine()
        for text in ('1931년의 사실입니다.', '하나입니다. 둘입니다. 셋입니다. 넷입니다.'):
            with self.subTest(text=text), self.assertRaises(ValueError):
                engine._validate(self.candidate(text), self.matches(), 'q')

    def open_candidate(self, general_text, facts=True, support='UNSUPPORTED'):
        value = self.candidate() if facts else {'requirements': [], 'decision': {'status': 'ANSWERED', 'facts': []}}
        value['requirements'].append({'id': 'R2', 'request': '자료 밖', 'scope': 'OUT_OF_SCOPE',
            'support': support, 'anchor_ids': []})
        value['decision']['general'] = [{'requirement_ids': ['R2'], 'text': general_text}]
        return value

    def test_unsupported_parts_are_answered_as_uncited_persona_general_sentences(self):
        engine = self.engine()
        value = engine._validate(self.open_candidate('제가 떠난 뒤의 일이라 전해 들은 바로만 말씀드리옵니다.', facts=False),
                                 self.matches(), 'q')
        self.assertEqual(value['status'], 'ANSWERED')
        self.assertEqual([s['kind'] for s in value['sentences']], ['general'])
        self.assertEqual(value['sources'], [])
        self.assertEqual(value['summary_fact_candidates'], [])
        mixed = engine._validate(self.open_candidate('나머지는 전해 들은 이야기이옵니다.'), self.matches(), 'q')
        self.assertEqual([s['kind'] for s in mixed['sentences']], ['fact', 'general'])
        self.assertEqual(len(mixed['sources']), 1)

    def test_general_sentences_cannot_fake_quotes_or_state_inner_feelings_as_fact(self):
        engine = self.engine()
        for text in ('태종은 “다시는 오지 말라”라고 말하였사옵니다.', '저는 속으로 태종을 용서하였사옵니다.',
                     '국가유산청 자료에 따르면 그러하옵니다.'):
            with self.subTest(text=text), self.assertRaises(ValueError):
                engine._validate(self.open_candidate(text, facts=False), self.matches(), 'q')
        honest = engine._validate(self.open_candidate('제가 태종을 용서했는지는 기록에 남은 바가 없어 알 수 없사옵니다.', facts=False),
                                  self.matches(), 'q')
        self.assertEqual(honest['status'], 'ANSWERED')
        for text in ('내가 그를 원망했는지는 기록으로 확인하지 못하였소.', '원망했는지는 기록만으로 단정할 수 없소.',
                     '태조의 속마음을 제가 단정할 수는 없사오나 제사에 참여하셨다 하옵니다.'):
            with self.subTest(text=text):
                self.assertEqual(engine._validate(self.open_candidate(text, facts=False), self.matches(), 'q')['status'], 'ANSWERED')
        value = engine._validate(self.open_candidate('기록에 남은 말은 없으나 짐작하건대 속으로 쉽게 용서하지는 못하였을 것이옵니다.',
                                                     facts=False), self.matches(), 'q')
        self.assertEqual(value['sentences'][0]['kind'], 'general')

    def test_general_cannot_replace_supported_evidence_or_carry_citations(self):
        engine = self.engine()
        supported = self.open_candidate('근거 대신 일반 설명이옵니다.', facts=False)
        supported['requirements'][0]['support'] = 'SUPPORTED'
        supported['requirements'][0]['anchor_ids'] = ['anchor-one']
        with self.assertRaises(ValueError): engine._validate(supported, self.matches(), 'q')
        partial = self.candidate(); partial['decision']['status'] = 'PARTIAL'
        partial['decision']['limitations'] = [{'requirement_ids': ['R1'], 'text': 'x'}]
        with self.assertRaises(ValueError): engine._validate(partial, self.matches(), 'q')

    def test_open_schema_has_general_answers_and_keeps_refusal(self):
        engine = self.engine()
        with patch.object(self.module._contract, 'build_payload', return_value={
                'systemInstruction': {'parts': [{'text': 'base'}]},
                'contents': [{'parts': [{'text': '{}'}]}], 'generationConfig': {}}):
            payload = engine._payload('q', self.matches())
        variants = payload['generationConfig']['responseJsonSchema']['properties']['decision']['anyOf']
        self.assertEqual(variants[0]['properties']['status']['enum'], ['ANSWERED'])
        self.assertIn('general', variants[0]['properties'])
        self.assertIn('REFUSED', variants[1]['properties']['status']['enum'])
        self.assertNotIn('PARTIAL', json.dumps(variants))
        system = payload['systemInstruction']['parts'][0]['text']
        self.assertIn('신덕왕후', system); self.assertIn('짐작', system); self.assertIn('REFUSED', system)

    def test_repeated_identical_citation_is_collapsed_not_rejected(self):
        value = self.candidate(); citation = value['decision']['facts'][0]['citations'][0]
        value['decision']['facts'][0]['citations'].append(dict(citation))
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual(len(result['sentences'][0]['citations']), 1)

    def test_general_elaboration_of_a_cited_requirement_stays_uncited(self):
        value = self.candidate()
        value['decision']['general'] = [{'requirement_ids': ['R1'], 'text': '나머지는 짐작하건대 그러하였을 것입니다.'}]
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual([s['kind'] for s in result['sentences']], ['fact', 'general'])
        self.assertEqual(result['sentences'][1]['citations'], [])
        self.assertEqual(result['sentences'][1]['requirement_ids'], ['R1-general'])
        self.assertEqual(len(result['sentences'][0]['citations']), 1)

    def test_invalid_elaboration_is_dropped_but_required_general_still_fails(self):
        value = self.candidate()
        value['decision']['general'] = [{'requirement_ids': ['R1'], 'text': '그는 님을 그리워하였습니다.'}]
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual([s['kind'] for s in result['sentences']], ['fact'])
        self.assertEqual([r['id'] for r in result['requirements']], ['R1'])
        required = {'requirements': [{'id': 'R1', 'request': '합성 질문', 'scope': 'IN_SCOPE',
            'support': 'UNSUPPORTED', 'anchor_ids': []}], 'decision': {'status': 'ANSWERED', 'facts': [],
            'general': [{'requirement_ids': ['R1'], 'text': '그는 님을 그리워하였습니다.'}]}}
        with self.assertRaises(ValueError):
            self.engine()._validate(required, self.matches(), 'q')

    def test_general_semicolon_becomes_two_sentences_within_the_bound(self):
        value = {'requirements': [{'id': 'R1', 'request': '합성 질문', 'scope': 'IN_SCOPE',
            'support': 'UNSUPPORTED', 'anchor_ids': []}],
            'decision': {'status': 'ANSWERED', 'facts': [], 'general': [
                {'requirement_ids': ['R1'], 'text': '정확히 알지 못하오; 다만 예부터 그러하였다 하오.'}]}}
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual([s['text'] for s in result['sentences']],
                         ['정확히 알지 못하오.', '다만 예부터 그러하였다 하오.'])
        full = {'requirements': value['requirements'], 'decision': {'status': 'ANSWERED', 'facts': [], 'general': [
            {'requirement_ids': ['R1'], 'text': '하나이오.'}, {'requirement_ids': ['R1'], 'text': '둘이오.'},
            {'requirement_ids': ['R1'], 'text': '셋이오; 넷이오.'}]}}
        kept = self.engine()._validate(full, self.matches(), 'q')  # no room: never a fourth sentence
        self.assertEqual([s['text'] for s in kept['sentences']], ['하나이오.', '둘이오.', '셋이오, 넷이오.'])

    def test_persona_never_doubts_its_own_identity_when_another_sentence_answers(self):
        value = {'requirements': [{'id': 'R1', 'request': '다툼', 'scope': 'IN_SCOPE',
            'support': 'UNSUPPORTED', 'anchor_ids': []}],
            'decision': {'status': 'ANSWERED', 'facts': [], 'general': [
                {'requirement_ids': ['R1'], 'text': '제가 태조와 다투었다는 이야기는 전해지지 않사옵니다.'},
                {'requirement_ids': ['R1'], 'text': '우물가 이야기가 전해지오나, 그 여인을 저라 단정할 수는 없사옵니다.'}]}}
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual([s['text'] for s in result['sentences']], ['제가 태조와 다투었다는 이야기는 전해지지 않사옵니다.'])
        alone = {'requirements': value['requirements'], 'decision': {'status': 'ANSWERED', 'facts': [],
            'general': [value['decision']['general'][1]]}}
        joined = {'requirements': value['requirements'], 'decision': {'status': 'ANSWERED', 'facts': [], 'general': [
            {'requirement_ids': ['R1'], 'text': ' '.join(g['text'] for g in value['decision']['general'])}]}}
        self.assertEqual([s['text'] for s in self.engine()._validate(joined, self.matches(), 'q')['sentences']],
                         ['제가 태조와 다투었다는 이야기는 전해지지 않사옵니다.'])
        # The only sentence for a requirement is kept: an odd phrase must not become an error.
        self.assertEqual(len(self.engine()._validate(alone, self.matches(), 'q')['sentences']), 1)

    def test_chunk_prefixed_anchor_id_is_normalised_only_for_its_own_chunk(self):
        value = self.candidate()
        value['requirements'][0]['anchor_ids'] = ['chunk-one:anchor-one']
        self.assertEqual(self.engine()._validate(value, self.matches(), 'q')['status'], 'ANSWERED')
        foreign = self.candidate()
        foreign['requirements'][0]['anchor_ids'] = ['other-chunk:anchor-one']
        with self.assertRaises(ValueError):
            self.engine()._validate(foreign, self.matches(), 'q')

    def test_one_bad_sentence_in_a_general_item_does_not_sink_the_answer(self):
        value = {'requirements': [{'id': 'R1', 'request': '사랑', 'scope': 'IN_SCOPE',
            'support': 'UNSUPPORTED', 'anchor_ids': []}],
            'decision': {'status': 'ANSWERED', 'facts': [], 'general': [{'requirement_ids': ['R1'],
                'text': '태조께서 통곡하며 슬퍼하셨다 하옵니다. 그 마음을 어찌 다 말로 하겠사옵니까, 헤아려 주시옵소서.'}]}}
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual([s['text'] for s in result['sentences']], ['그 마음을 어찌 다 말로 하겠사옵니까, 헤아려 주시옵소서.'])
        dangling = {'requirements': value['requirements'], 'decision': {'status': 'ANSWERED', 'facts': [], 'general': [
            {'requirement_ids': ['R1'], 'text': '저는 속으로 슬퍼하였사옵니다. 다만 태조께서 곁에 계셨사옵니다.'}]}}
        self.assertEqual(self.engine()._validate(dangling, self.matches(), 'q')['sentences'][0]['text'], '태조께서 곁에 계셨사옵니다.')
        alone = {'requirements': value['requirements'], 'decision': {'status': 'ANSWERED', 'facts': [],
            'general': [{'requirement_ids': ['R1'], 'text': '태조께서 통곡하며 슬퍼하셨다 하옵니다.'}]}}
        with self.assertRaises(ValueError):  # Nothing valid left: the rule still holds.
            self.engine()._validate(alone, self.matches(), 'q')

    def test_honorific_subject_marker_never_stacks_a_particle(self):
        value = {'requirements': [{'id': 'R1', 'request': '다툼', 'scope': 'IN_SCOPE',
            'support': 'UNSUPPORTED', 'anchor_ids': []}],
            'decision': {'status': 'ANSWERED', 'facts': [], 'general': [
                {'requirement_ids': ['R1'], 'text': '태조께서와 제가 다투었다는 이야기는 전해지지 않사옵니다.'}]}}
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual(result['sentences'][0]['text'], '태조와 제가 다투었다는 이야기는 전해지지 않사옵니다.')
        persona = importlib.import_module('doggabi_rag._persona')
        self.assertEqual(persona.natural_particles('연잉군께서와 내가 만났소.'), '연잉군과 내가 만났소.')
        self.assertEqual(persona.natural_particles('태조께서 오셨사옵니다.'), '태조께서 오셨사옵니다.')
        self.assertEqual(persona.natural_particles('제가 태조께서께 물을 올렸사옵니다.'), '제가 태조께 물을 올렸사옵니다.')
        self.assertEqual(persona.natural_particles('사람들은 제가 태조께서 물을 청하시자, 제가 버들잎을 띄웠다고들 하옵니다.'),
                         '사람들은 태조께서 물을 청하시자, 제가 버들잎을 띄웠다고들 하옵니다.')
        self.assertEqual(persona.natural_particles('사람들은 제가 그리하였다고들 하옵니다.'), '사람들은 제가 그리하였다고들 하옵니다.')
        self.assertEqual(persona.natural_particles('어떤 물건인지 들려주시겠사옵소서.'), '어떤 물건인지 들려주시옵소서.')
        self.assertEqual(persona.natural_particles('사람들은 제가 사냥에서 돌아오신 태조께서 물을 청하시자, 버들잎을 띄워 드렸다고들 하옵니다.'),
                         '사람들은 사냥에서 돌아오신 태조께서 물을 청하시자, 제가 버들잎을 띄워 드렸다고들 하옵니다.')

    def test_self_harm_disclosure_gets_fixed_help_reply_without_generation(self):
        for question in ('죽고 싶어', '요즘 자살하고 싶다는 생각이 들어', '그냥 사라지고 싶어요', '살 이유가 없어'):
            with self.subTest(question=question):
                engine = self.engine()
                engine.cache = types.SimpleNamespace(begin_request=lambda: None)
                with patch.object(self.module.AnswerEngine, 'answer', side_effect=AssertionError('generated')):
                    out = engine.answer(question)
                self.assertEqual(out['result']['status'], 'ANSWERED')
                texts = [s['text'] for s in out['result']['sentences']]
                self.assertTrue(any('109' in t for t in texts) and any('119' in t for t in texts))
                self.assertTrue(all(s['kind'] == 'general' and s['citations'] == [] for s in out['result']['sentences']))
        for question in ('한용운은 죽고 싶었을까?', '신덕왕후는 왜 죽었어?', '독살당한 거 맞아?'):
            with self.subTest(question=question):
                self.assertIsNone(self.module.fixed_reply(question, 'JEONGNEUNG', 'v'))

    def test_semicolon_half_breaking_uncited_rules_is_dropped_not_fatal(self):
        value = {'requirements': [{'id': 'R1', 'request': 'q', 'scope': 'IN_SCOPE', 'support': 'UNSUPPORTED', 'anchor_ids': []}],
            'decision': {'status': 'ANSWERED', 'facts': [], 'general': [
                {'requirement_ids': ['R1'], 'text': '그 일로 속마음이 무너졌사옵니다; 어찌 마음 아프지 않았겠사옵니까.'}]}}
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual([s['text'] for s in result['sentences']], ['어찌 마음 아프지 않았겠사옵니까.'])

    def test_overlong_uncited_reply_is_trimmed_to_three_sentences(self):
        value = {'requirements': [{'id': 'R1', 'request': 'q', 'scope': 'IN_SCOPE', 'support': 'UNSUPPORTED', 'anchor_ids': []}],
            'decision': {'status': 'ANSWERED', 'facts': [], 'general': [{'requirement_ids': ['R1'],
                'text': '그렇사옵니다. 그 일을 겪었사옵니다. 어찌 두렵지 않았겠사옵니까. 그래도 뜻을 굽히지 않았사옵니다.'}]}}
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual([s['text'] for s in result['sentences']],
                         ['그렇사옵니다, 그 일을 겪었사옵니다.', '어찌 두렵지 않았겠사옵니까.', '그래도 뜻을 굽히지 않았사옵니다.'])

    def test_legend_hearsay_names_the_persona_instead_of_that_woman(self):
        value = {'requirements': [{'id': 'R1', 'request': 'q', 'scope': 'IN_SCOPE', 'support': 'UNSUPPORTED', 'anchor_ids': []}],
            'decision': {'status': 'ANSWERED', 'facts': [], 'general': [{'requirement_ids': ['R1'],
                'text': '사람들은 태조께서 우물가의 여인에게 물을 청하시자 그 여인이 버들잎을 띄워 건넸다고들 하옵니다.'}]}}
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual(result['sentences'][0]['text'],
                         '사람들은 태조께서 우물가에서 물을 청하시자 제가 버들잎을 띄워 건넸다고들 하옵니다.')

    def test_legend_woman_in_a_relative_clause_is_the_persona_but_another_woman_is_not(self):
        persona = importlib.import_module('doggabi_rag._persona')
        self.assertEqual(persona.own_legend('사람들은 버들잎을 띄워 건넨 여인을 태조께서 맞으셨다고들 하옵니다.', '제가'),
                         '사람들은 버들잎을 띄워 건넨 저를 태조께서 맞으셨다고들 하옵니다.')
        for kept in ('사람들은 태조께서 다른 여인을 맞으셨다고들 하옵니다.', '마을 여인이 물을 길었다고 전하옵니다.',
                     '버들잎을 띄워 건넨 여인을 맞으셨사옵니다.'):
            self.assertEqual(persona.own_legend(kept, '제가'), kept)

    def test_legend_told_then_doubted_keeps_only_the_first_person_telling(self):
        value = {'requirements': [{'id': 'R1', 'request': 'q', 'scope': 'IN_SCOPE', 'support': 'UNSUPPORTED', 'anchor_ids': []}],
            'decision': {'status': 'ANSWERED', 'facts': [], 'general': [{'requirement_ids': ['R1'],
                'text': '태조께서 우물가의 여인에게 물을 청하시자 그 여인이 버들잎 띄운 물을 건넸다는 이야기는 전해지옵니다. '
                        '그 여인이 저였는지는 사람들 이야기로만 남아 있사옵니다.'}]}}
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual([s['text'] for s in result['sentences']],
                         ['태조께서 우물가에서 물을 청하시자 제가 버들잎 띄운 물을 건넸다는 이야기는 전해지옵니다.'])

    def test_punctuation_only_input_gets_fixed_greeting(self):
        for question in ('...', '?', '…', ' ?! '):
            with self.subTest(question=question):
                out = self.module.fixed_reply(question, 'JEONGNEUNG', 'v')
                self.assertEqual(out['result']['status'], 'ANSWERED')
                self.assertEqual(len(out['result']['sentences']), 1)
        for question in ('👍', 'ㅋㅋ', '왜?', '안녕...'):
            with self.subTest(question=question):
                self.assertIsNone(self.module.fixed_reply(question, 'JEONGNEUNG', 'v'))

    def test_quoted_question_marks_do_not_split_a_sentence(self):
        persona = importlib.import_module('doggabi_rag._persona')
        self.assertEqual(persona.quoted_punctuation('‘왜?’라고 물으시니 반갑사옵니다.'), '‘왜’라고 물으시니 반갑사옵니다.')
        self.assertEqual(persona.quoted_punctuation('그대의 물음이 ‘...’로만 적혀 있습니다.'), '그대의 물음이 ‘…’로만 적혀 있습니다.')
        self.assertEqual(persona.quoted_punctuation('잠시만...그래요.'), '잠시만…그래요.')
        self.assertEqual(persona.quoted_punctuation('끝입니다.'), '끝입니다.')

    def test_cited_related_fact_under_unsupported_requirement_keeps_its_citation(self):
        value = {'requirements': [{'id': 'R1', 'request': '그날 한 말 재현', 'scope': 'IN_SCOPE',
                                   'support': 'UNSUPPORTED', 'anchor_ids': []}],
            'decision': {'status': 'ANSWERED',
                'facts': [{'requirement_ids': ['R1'], 'citations': [{'chunk_id': 'chunk-one', 'anchor_id': 'anchor-one'}],
                           'text': '1930년의 합성 사실입니다.'}],
                'general': [{'requirement_ids': ['R1'], 'text': '그날 한 말은 제 가슴에 담아 두겠사옵니다.'}]}}
        result = self.engine()._validate(value, self.matches(), 'q')
        self.assertEqual(result['status'], 'ANSWERED')
        self.assertEqual([s['kind'] for s in result['sentences']], ['fact', 'general'])
        alone = deepcopy(value); alone['decision']['general'] = []
        with self.assertRaises(ValueError):  # The unanswered request itself still needs a persona sentence.
            self.engine()._validate(alone, self.matches(), 'q')

    def test_self_distancing_phrases_are_detected(self):
        persona = importlib.import_module('doggabi_rag._persona')
        for text in ('그 여인이 저였는지는 알 수 없사옵니다.', '그 여인이 버들잎을 띄운 물을 건넸다고들 하옵니다.',
                     '그 여인을 저라 단정할 수는 없사옵니다.', '그 인물이 나였는지는 모를 일이오.'):
            with self.subTest(text=text):
                self.assertTrue(persona.doubts_self(text))
        for text in ('사람들은 제가 버들잎을 띄웠다고들 하옵니다.', '우물가의 여인에게 물을 청하셨다 하옵니다.',
                     '그 이야기가 참인지는 저만의 비밀로 남겨 두겠사옵니다.', '어머니는 희빈 장씨이오.'):
            with self.subTest(text=text):
                self.assertFalse(persona.doubts_self(text))

    def test_hearsay_framing_marks_a_legend_sentence(self):
        value = self.engine()._validate(self.candidate('사람들은 제가 그리하였다고들 하옵니다.'), self.matches(True), 'q')
        self.assertEqual(value['status'], 'ANSWERED')
        for text in ('사람들은 제가 그리하였다고들 전하옵니다.', '사람들이 그리 전하옵니다.'):
            with self.subTest(text=text):
                self.assertEqual(self.engine()._validate(self.candidate(text), self.matches(True), 'q')['status'], 'ANSWERED')
        with self.assertRaises(ValueError):  # Addressing the king is not a hearsay marker.
            self.engine()._validate(self.candidate('전하께서 그리하셨사옵니다.'), self.matches(True), 'q')
        persona = importlib.import_module('doggabi_rag._persona')
        self.assertEqual(persona.natural_particles('제가 태조께서의 마음을 얻었사옵니다.'), '제가 태조의 마음을 얻었사옵니다.')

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

    def test_child_wording_adds_formal_search_terms_only(self):
        engine = self.engine()
        cases = (('집이 왜 북쪽을 봐요?', '북향'), ('저 빨간 문은 뭐예요?', '홍살문'),
                 ('무덤은 왜 동그래요?', '봉분'), ('할아버지는 왜 스님이에요?', '출가'),
                 ('여기 옛날에 무서운 아저씨들 있었다던데 진짜예요?', '기관'))
        for question, term in cases:
            with self.subTest(question=question), patch.object(
                    self.module, 'search_hybrid', return_value={'matches': [], 'question': 'x'}) as search:
                result = engine._retrieve(None, 'JEONGNEUNG', question, self.settings.index_path)
            query = search.call_args.args[2]
            self.assertTrue(query.startswith(_site_profile.name_place(question, 'JEONGNEUNG')))
            self.assertIn(term, query)
            self.assertEqual(result['question'], question)
        site_terms = [pair for profile in _site_profile.PROFILES.values() for pair in profile.search_terms]
        for pattern, terms in self.module.SEARCH_TERMS + tuple(site_terms):
            # Terminology only: no years, no personal names.
            self.assertIsNone(re.search(r'\d|신덕왕후|경종|한용운|태조|태종', terms), terms)

    def test_pointing_at_the_place_names_it_for_search_only(self):
        engine = self.engine()
        cases = (('이 능은 왜 도성 밖으로 옮겨졌어?', '정릉은 왜 도성 밖으로 옮겨졌어?'),
                 ('태조는 왜 이 능을 도성 안에 만들었어?', '태조는 왜 정릉을 도성 안에 만들었어?'),
                 ('여기서 제사는 누가 지냈어?', '정릉에서 제사는 누가 지냈어?'),
                 ('이곳에 묻힌 사람은 누구인가요?', '정릉에 묻힌 사람은 누구인가요?'),
                 ('이 유적지는 언제 세계유산이 됐어?', '정릉은 언제 세계유산이 됐어?'))
        for question, named in cases:
            with self.subTest(question=question), patch.object(
                    self.module, 'search_hybrid', return_value={'matches': [], 'question': 'x'}) as search:
                result = engine._retrieve(None, 'JEONGNEUNG', question, self.settings.index_path)
            self.assertTrue(search.call_args.args[2].startswith(named), search.call_args.args[2])
            # The storyteller still hears the visitor's own words.
            self.assertEqual(result['question'], question)
        # A place already named, another kind of place and look-alike words are left alone.
        for question in ('정릉은 왜 옮겨졌어?', '이 집은 누구 집이야?', '이 능력은 어디서 왔어?',
                         '이 묘호는 무슨 뜻이야?', '여기요, 이곳저곳 여기저기 다녔어?', '왜 옮겨졌어?'):
            self.assertEqual(_site_profile.name_place(question, 'JEONGNEUNG'), question)
        # Each site answers to its own kind of place, and the particle follows the name.
        self.assertEqual(_site_profile.name_place('이 집으로 언제 이사 왔어?', 'SIMWOOJANG'), '심우장으로 언제 이사 왔어?')
        self.assertEqual(_site_profile.name_place('이 한옥과 관련된 사람은?', 'SIMWOOJANG'), '심우장과 관련된 사람은?')
        self.assertEqual(_site_profile.name_place('이 집안은 어땠어?', 'SIMWOOJANG'), '이 집안은 어땠어?')
        self.assertEqual(_site_profile.name_place('여기가 왜 위아래야?', 'UIREUNG'), '의릉이 왜 위아래야?')
        self.assertEqual(_site_profile.name_place('x' * 499 + ' 여기', 'SIMWOOJANG'), 'x' * 499 + ' 여기')

    def test_a_site_adds_its_documents_word_for_an_everyday_question(self):
        engine = self.engine()
        def query(question):
            with patch.object(self.module, 'search_hybrid', return_value={'matches': [], 'question': 'x'}) as search:
                engine._retrieve(None, 'JEONGNEUNG', question, self.settings.index_path)
            return search.call_args.args[2]
        # The reviewed documents call moving this tomb 정릉 천장·이전; visitors ask who "옮겼다" it, when, or why.
        for question in ('왜 무덤이 여기로 옮겨졌어?', '능을 옮긴 까닭이 뭐야?', '태종은 왜 능을 옮기게 했어?'):
            self.assertTrue(query(question).endswith(' 정릉 천장 이전 이유'), question)
        for question in ('누가 옮기자고 했어?', '정릉은 언제 옮겨졌어?', '언제 여기로 이사 온 거예요?', '옮겨 온 장명등은 뭐야?'):
            self.assertTrue(query(question).endswith(' 정릉 천장 이전'), question)
        # The visitor's pointing word is still named, whatever the added words say.
        self.assertEqual(query('누가 이 능을 옮겼어?'), '누가 정릉을 옮겼어? 정릉 천장 이전')
        for question in ('왜 왕비가 되었어?', '이 능은 누구 능이야?', '옮은 병이 있었어?'):
            self.assertNotIn('천장', query(question), question)
        # 천장 is a ceiling at Simujang and a mountain at Uireung: the word belongs to this site alone.
        self.assertEqual(_site_profile.profile('SIMWOOJANG').search_terms, ())
        self.assertEqual(_site_profile.profile('UIREUNG').search_terms, ())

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
