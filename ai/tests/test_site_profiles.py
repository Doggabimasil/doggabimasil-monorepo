"""Three-site storyteller wording without network or real content."""
import hashlib
import importlib
import os
from pathlib import Path
import tempfile
import types
import unittest
from unittest.mock import patch

from doggabi_rag import _site_profile, settings as rag_settings

# Changing Jeongneung wording invalidates its evaluated answer quality; re-evaluate before updating.
JEONGNEUNG_PROMPTS = {
    'contract': '8099089680c6b82e106c9fa9281f11c08bcfdf4cd0cde142cd22ada76536d604',
    'compact': 'f38e13d6771e1737579b99e898278e7fc569d90430de8e8e5016932ee34db573',
    'planner': '2793f7b8420a90c2f0da2e93d16615036c19fae1c99bce44f61a2a39275075fb',
    'plan': 'b3c9de2e8480718e0c86723597f72d804d6f269595a4b44682d3e46c9ca9a970',
}
JEONGNEUNG_WORDS = ('정릉', '신덕왕후', '태조', '태종', '이옵니다', '사옵니다')


class SiteProfileTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        loaded = types.SimpleNamespace(index_path=Path('/synthetic/index'), corpus_path=Path('/synthetic/corpus'),
                                       catalog_path=Path('/synthetic/catalog'), site_id='JEONGNEUNG')
        with patch('doggabi_rag.settings.load_settings', return_value=loaded):
            cls.contract = importlib.import_module('doggabi_rag._contract')
            cls.compact = importlib.import_module('doggabi_rag._compact')
            cls.planner = importlib.import_module('doggabi_rag._planner')

    def prompts(self, site):
        return {'contract': self.contract.system(site), 'compact': self.compact.system(site),
                'planner': self.planner.system(site), 'plan': self.planner.plan_system(site)}

    def test_jeongneung_prompts_are_unchanged(self):
        for name, text in self.prompts('JEONGNEUNG').items():
            self.assertEqual(hashlib.sha256(text.encode()).hexdigest(), JEONGNEUNG_PROMPTS[name], name)

    def test_other_sites_render_their_own_storyteller_only(self):
        for site, persona in (('UIREUNG', '경종'), ('SIMWOOJANG', '한용운')):
            profile = _site_profile.profile(site)
            for name, text in self.prompts(site).items():
                self.assertNotIn('{', text, name)
                self.assertTrue(profile.site in text, name)
                for word in JEONGNEUNG_WORDS:
                    self.assertNotIn(word, text, (site, name, word))
            self.assertIn(persona + '이 1인칭으로', self.contract.system(site))
            self.assertIn(persona + '이나 다른', self.contract.system(site))

    def test_fixed_messages_follow_the_site(self):
        for site in _site_profile.PROFILES:
            profile = _site_profile.profile(site)
            value = importlib.import_module('doggabi_rag._partial_review').apply_review(
                {'status': 'PARTIAL', 'sentences': [
                    {'kind': 'fact', 'text': '사실입니다.', 'citations': []},
                    {'kind': 'limitation', 'text': '한계입니다.', 'citations': []}]},
                {'direct_fact_indices': []}, site)
            self.assertEqual(value['sentences'][0]['text'], profile.partial_none)
            self.assertIn(profile.unknown.rstrip('.'), self.contract._persona.instruction(site))
        with self.assertRaises(ValueError):
            _site_profile.profile('GYEONGBOKGUNG')

    def test_only_the_three_launch_sites_can_start(self):
        with tempfile.TemporaryDirectory() as directory:
            paths = {}
            for key in ('RAG_INDEX_PATH', 'RAG_CORPUS_PATH', 'RAG_CATALOG_PATH', 'RAG_MANIFEST_PATH'):
                paths[key] = os.path.join(directory, key.lower())
                Path(paths[key]).write_text('{}')
            environment = {**paths, 'RAG_CONTENT_VERSION': 'v1', 'RAG_SITE_ID': 'UIREUNG',
                           'RAG_STORY_ID': 'UIREUNG-01', 'RAG_ALLOW_UNAPPROVED_CONTENT': 'false'}
            with patch.dict(os.environ, environment, clear=True), \
                    patch.object(rag_settings, '_validate_snapshot') as snapshot:
                self.assertEqual(rag_settings.load_settings().site_id, 'UIREUNG')
                snapshot.assert_called_once()
            environment['RAG_SITE_ID'] = 'GYEONGBOKGUNG'
            with patch.dict(os.environ, environment, clear=True), self.assertRaises(ValueError):
                rag_settings.load_settings()

    def test_storyteller_tone_is_specific_to_each_person(self):
        self.assertIn('하오체', self.compact.system('UIREUNG'))
        self.assertIn('명령조', self.compact.system('UIREUNG'))
        self.assertIn('자신의 시처럼', self.compact.system('SIMWOOJANG'))
        self.assertIn('자칭은 ‘나’', self.compact.system('SIMWOOJANG'))
        self.assertNotIn('말투 성격', self.compact.system('JEONGNEUNG'))

if __name__ == '__main__':
    unittest.main()


class PersonaExamplePhraseTests(unittest.TestCase):
    def test_declining_or_rhetorical_inner_state_is_not_an_assertion(self):
        from doggabi_rag import _contract
        for text in ('마지막 속마음은 제 가슴에만 담아 두겠사옵니다.',
                     '아들을 둔 어미의 마음이 어찌 가볍기만 하였겠사옵니까.',
                     '그 속마음은 저만의 비밀로 남겨 두겠사옵니다.'):
            with self.subTest(text=text):
                _contract._general_sentence(text)
        with self.assertRaises(_contract.OutputValidationError):
            _contract._general_sentence('저는 태종을 원망하였사옵니다.')
        for present in ('저는 그분을 그리워하며 이곳을 지키고 있사옵니다.', '너무 슬퍼하지 마시옵소서.'):
            _contract._general_sentence(present)  # The persona speaking now, not a recorded feeling.
        for past in ('그 일로 속마음이 무너졌사옵니다.', '태조께서는 저를 그리워하셨사옵니다.'):
            with self.assertRaises(_contract.OutputValidationError):
                _contract._general_sentence(past)

    def test_every_persona_has_the_ten_personality_layers_in_its_prompt(self):
        from doggabi_rag import _persona_bible
        layers = [layer for layer, _ in _persona_bible.PERSONALITY["JEONGNEUNG"]]
        self.assertEqual(len(layers), 10)
        for site in _site_profile.PROFILES:
            self.assertEqual([layer for layer, _ in _persona_bible.PERSONALITY[site]], layers)
            rendered = _site_profile.render("{personality}", site)
            for layer in layers:
                self.assertIn(f"- {layer}: ", rendered)

    def test_approved_interpretations_are_valid_uncited_persona_sentences(self):
        from doggabi_rag import _contract, _persona, _persona_bible
        for site in _site_profile.PROFILES:
            lines = _persona_bible.INTERPRETATIONS[site]
            self.assertGreaterEqual(len(lines), 10)
            for topic, line in lines:
                with self.subTest(site=site, topic=topic):
                    _contract._general_sentence(line)
                    self.assertFalse(_persona.distances(line))
            self.assertIn(lines[0][1], _site_profile.render("{interpretations}", site))

    def test_example_phrases_pass_the_uncited_sentence_rules(self):
        # A prompt example the validator rejects teaches the model to fail whole answers.
        from doggabi_rag import _contract
        for site, profile in _site_profile.PROFILES.items():
            with self.subTest(site=site, name='open_unknown'):
                _contract._sentence(profile.open_unknown)
                _contract._general_sentence(profile.open_unknown)
            with self.subTest(site=site, name='crisis'):
                self.assertEqual(len(profile.crisis), 3)
                for line in profile.crisis:
                    _contract._sentence(line)
                _contract._general_sentence(profile.idle)
            with self.subTest(site=site, name='card'):
                self.assertTrue(profile.card)
