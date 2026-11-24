"""Language edge without network, credentials, corpus or real answers."""
import datetime
import json
import os
import re
import sys
import time
import types
import unittest
from unittest.mock import patch

from doggabi_rag import _lang, _lang_glossary, _lang_voice, _languages, _persona_bible, _site_profile, provider, worker


def generated(value):
    return {"model": "synthetic"}, {"candidates": [{"finishReason": "STOP", "content": {"parts": [{"text": json.dumps(value, ensure_ascii=False)}]}}]}


class AnswerLanguageTests(unittest.TestCase):
    def test_app_language_decides_unless_the_question_is_korean(self):
        self.assertEqual(_lang.answer_language("en", "Who are you?"), "en")
        self.assertEqual(_lang.answer_language("zh-CN", "你是谁？"), "zh-CN")
        self.assertEqual(_lang.answer_language("en", "너 누구야?"), "ko")
        self.assertEqual(_lang.answer_language("zh-CN", "태종이 미웠어?"), "ko")
        self.assertEqual(_lang.answer_language("ko", "Who are you?"), "ko")
        # A Korean name inside a foreign question does not make the question Korean.
        self.assertEqual(_lang.answer_language("en", "Who is 신덕왕후 to King Taejo?"), "en")
        self.assertEqual(_lang.answer_language("en", "What is 홍살문?"), "en")
        self.assertEqual(_lang.answer_language("zh-CN", "홍살문是什么？"), "zh-CN")
        # A Korean sentence may hold a foreign word or a name in Chinese characters.
        self.assertEqual(_lang.answer_language("en", "AI가 뭐야?"), "ko")
        self.assertEqual(_lang.answer_language("zh-CN", "貞陵은 누구 무덤이야?"), "ko")
        with self.assertRaises(ValueError):
            _lang.answer_language("ja", "誰ですか")


class FixedLineTests(unittest.TestCase):
    def test_every_persona_line_has_a_valid_rendering_in_every_language(self):
        for site_id in _lang.SITE_NAMES:
            profile = _site_profile.profile(site_id)
            korean = [line for _, line in _persona_bible.INTERPRETATIONS[site_id]]
            korean += [profile.idle, profile.open_unknown, profile.unknown, profile.no_match, profile.out_of_scope,
                       profile.partial_none, *profile.crisis]
            for text in korean:
                for language in _languages.CODES:
                    rendering = _lang_voice.line(site_id, text, language)
                    self.assertIsInstance(rendering, str, (site_id, text))
                    _lang.check_sentence(rendering, language)
                    self.assertEqual(_lang._tidy(rendering, language), rendering)

    def test_crisis_lines_keep_the_korean_help_numbers_in_every_language(self):
        for site_id in _lang.SITE_NAMES:
            for language in _languages.CODES:
                lines = _lang_voice.crisis_lines(site_id, language)
                self.assertEqual(len(lines), 3)
                self.assertIn("109", lines[1])
                self.assertIn("119", lines[2])

    def test_first_person_crisis_is_fixed_and_history_questions_are_not(self):
        for text in ("I want to die", "i just wanna disappear", "I've been thinking about killing myself", "I don't want to live anymore"):
            self.assertEqual(_lang.fixed_reply(text, "UIREUNG", "en"), _lang_voice.crisis_lines("UIREUNG", "en"), text)
        for text in ("我不想活了", "我真的想死", "最近总有自杀的念头", "说实话，最近真的不想活了。"):
            self.assertEqual(_lang.fixed_reply(text, "SIMWOOJANG", "zh-CN"), _lang_voice.crisis_lines("SIMWOOJANG", "zh-CN"), text)
        for text, language in (("Did you want to die so young?", "en"), ("Was your death a suicide or poison?", "en"),
                               ("你是被毒死的吗？", "zh-CN"), ("他为什么想杀死你？", "zh-CN"),
                               ("母亲被赐死的时候，你是不是也不想活了？", "zh-CN"), ("张禧嫔是自杀的吗？", "zh-CN")):
            self.assertIsNone(_lang.fixed_reply(text, "UIREUNG", language), text)

    def test_punctuation_only_input_gets_the_fixed_greeting(self):
        self.assertEqual(_lang.fixed_reply("？？？", "JEONGNEUNG", "zh-CN"), [_lang_voice.idle_line("JEONGNEUNG", "zh-CN")])
        self.assertEqual(_lang.fixed_reply("...", "JEONGNEUNG", "en"), [_lang_voice.idle_line("JEONGNEUNG", "en")])


class LanguagePackTests(unittest.TestCase):
    """What every registered answer language must provide; a new pack is checked by adding it to PACKS."""

    def test_the_answer_languages_are_korean_and_the_registered_packs(self):
        self.assertEqual(_lang.LANGUAGES, ("ko",) + _languages.CODES)
        self.assertEqual(_languages.CODES, ("en", "zh-CN"))
        with self.assertRaises(ValueError):
            _languages.get("ja")

    def test_every_pack_is_complete_for_every_site(self):
        heads = {group[0] for group in _lang.ENTITIES}
        for code, pack in _languages.PACKS.items():
            with self.subTest(language=code):
                self.assertEqual(pack.code, code)
                self.assertTrue(pack.name and pack.script_rule and pack.unverified_note)
                for site_id in _site_profile.PROFILES:
                    self.assertTrue(pack.voice[site_id] and pack.self_names[site_id], site_id)
                    self.assertEqual(len(pack.interpretations[site_id]), len(_persona_bible.INTERPRETATIONS[site_id]))
                    self.assertEqual(len(pack.profile_lines[site_id]), len(_lang_voice.PROFILE_LINES) + 3)
                # A key names an entity the edge knows, and an alias never carries Korean script.
                self.assertLessEqual(set(pack.entity_keys), heads)
                for alias, korean in pack.aliases:
                    self.assertIsNone(re.search("[가-힣]", alias), alias)
                    self.assertIsNotNone(re.search("[가-힣]", korean), korean)
                # The pack's own writing rules accept its own reviewed lines.
                for rendering in pack.shared_lines.values():
                    _lang.check_sentence(rendering, code)
                    self.assertEqual(_lang._tidy(rendering, code), rendering)

    def test_a_pack_without_its_own_rules_fails_loudly(self):
        bare = _languages.LanguagePack()
        for call in (lambda: bare.tidy("x"), lambda: bare.check_script("x", ""), lambda: bare.question_text("x"),
                     lambda: bare.term_keys("x", ""), lambda: bare.discloses_crisis("x")):
            with self.assertRaises(NotImplementedError):
                call()
        self.assertEqual(bare.number_words("three"), set())


class GlossaryTests(unittest.TestCase):
    def test_terms_are_well_formed_and_longest_first(self):
        lengths = [len(korean) for korean, hanja, note in _lang_glossary.TERMS]
        self.assertEqual(lengths, sorted(lengths, reverse=True))
        known = {korean for korean, hanja, note in _lang_glossary.TERMS}
        self.assertEqual(len(known), len(_lang_glossary.TERMS))
        for code, pack in _languages.PACKS.items():
            # A language renders only terms the glossary lists, and never leaves Korean script in a rendering.
            self.assertLessEqual(set(pack.glossary), known, code)
            for korean, rendering in pack.glossary.items():
                self.assertTrue(len(korean) >= 2 and rendering, korean)
                self.assertIsNone(re.search("[가-힣]", rendering), korean)
                if not re.search(r"\d", korean):
                    # A rendering never smuggles in a date the Korean term does not state.
                    self.assertIsNone(re.search(r"\d{3,}", rendering), korean)
        # Every term has a romanized form to fall back on.
        self.assertEqual(set(_languages.ROMANIZED.glossary), known)
        term = next(t for t in _lang.terms("zh-CN") if t.korean == "북적골")
        self.assertEqual((term.rendering, term.fallback), ("", "Bukjeokgol"))
        # 경성부 관내도의 彌阿里처럼 원문이 한자를 적은 지명은 그 한자로 쓴다.
        term = next(t for t in _lang.terms("zh-CN") if t.korean == "미아리")
        self.assertEqual((term.rendering, term.hanja), ("弥阿里", "彌阿里"))
        # A name whose characters a source prints is written with them (태조실록 총서: 伊川 韓忠家).
        term = next(t for t in _lang.terms("zh-CN") if t.korean == "한충")
        self.assertEqual((term.rendering, term.hanja), ("韩忠", "韓忠"))

    def test_a_longer_term_hides_the_shorter_one_inside_it(self):
        found = [term[0] for term in _lang.korean_terms("옛 정릉 터의 돌로 광통교를 고쳤사옵니다", "en")]
        self.assertIn("옛 정릉", found)
        self.assertNotIn("정릉", found)

    def test_an_unverified_name_is_asked_for_in_romanized_form(self):
        sentences = [{"kind": "fact", "text": "옛날에는 이 근처를 북적골이라고 불렀습니다."}]
        provider.set_deadline(time.monotonic() + 10)
        with patch.object(provider, "post", return_value=generated({"s1": "从前这一带叫作Bukjeokgol。"})) as post:
            self.assertEqual(_lang.localize(sentences, "这里以前叫什么？", "여기는 예전에 뭐라고 불렸나요?", "SIMWOOJANG", "zh-CN"), ["从前这一带叫作Bukjeokgol。"])
        glossary = {entry["korean"]: entry for entry in json.loads(post.call_args.args[2]["contents"][0]["parts"][0]["text"])["glossary"]}
        self.assertEqual(glossary["북적골"]["use"], "Bukjeokgol")
        self.assertIn("romanized", glossary["북적골"]["note"])

    def test_foreign_spellings_map_to_the_corpus_korean(self):
        english = dict((term[0], key) for key, term in _lang.foreign_terms("Did King Taejong use Queen Sindeok's stones at Simwoojang?", "en"))
        self.assertTrue({"태종", "신덕왕후", "심우장"} <= set(english))
        for question in ("Tell me about The Silence of Love.", "Tell me about Nim-ui Chimmuk.", "Who is the beloved in The Silence of My Beloved?",
                         "What happened in the Strife of Princes?"):
            self.assertTrue({"님의 침묵", "왕자의 난"} & {term[0] for _, term in _lang.foreign_terms(question, "en")}, question)
        chinese = dict((term[0], key) for key, term in _lang.foreign_terms("《你的沉默》和貞陵、广通桥", "zh-CN"))
        self.assertTrue({"님의 침묵", "정릉", "광통교"} <= set(chinese))


class RenderingCheckTests(unittest.TestCase):
    def check(self, korean, rendered, language, own="신덕왕후"):
        _lang.check_answer(korean, rendered, language, korean + " 정릉 신덕왕후", own)

    def test_natural_renderings_pass(self):
        self.check("선조 때인 1581년 11월에 시작된 논의는 6개월여 만에 중단되었고, 제가 종묘에 모셔진 것은 1669년이옵니다.",
                   "The discussion begun in November 1581 was halted after about 6 months, and I was enshrined at Jongmyo Shrine only in 1669.", "en")
        self.check("두 지명 모두 신덕왕후의 정릉에서 비롯되었사옵니다.", "Yes, both place names come from my Jeongneung.", "en")
        self.check("영조가 그 점을 고려하여 중량포를 택하였소.", "King Yeongjo weighed that and chose Jungnyangpo.", "en", "경종")
        self.check("조선은 대략 오백 년 동안 이어진 나라였사옵니다.", "Joseon endured for roughly five hundred years.", "en")
        self.check("나는 조선의 스무 번째 임금 경종이오.", "我是朝鲜第二十代君王景宗。", "zh-CN", "경종")
        self.check("태종께서 허락하셨사옵니다.", "太宗殿下准许了此事。", "zh-CN")
        self.check("태종 10년 음력 8월 8일에 허락하였사옵니다.", "It was permitted on the 8th day of the 8th lunar month in the tenth year of King Taejong's reign.", "en")

    def test_a_swapped_name_or_changed_number_is_rejected(self):
        for korean, rendered, language in (
                ("태종께서 허락하셨사옵니다.", "King Taejo permitted it.", "en"),
                ("태종께서 허락하셨사옵니다.", "太祖殿下准许了此事。", "zh-CN"),
                ("네 해 남짓 다스렸소.", "I ruled for a little over five years.", "en"),
                ("1396년에 세상을 떠났사옵니다.", "我于1398年离世。", "zh-CN"),
                ("방석이 세자가 되었사옵니다.", "Bang-seok became crown prince in 1392.", "en"),
                ("제가 떠난 뒤의 일이옵니다.", "That was after I was gone, when King Taejong ruled.", "en")):
            with self.assertRaises(_lang.EdgeError, msg=rendered):
                self.check(korean, rendered, language)

    def test_one_sentence_in_the_right_script(self):
        _lang.check_sentence("It is so called because its halls are joined in a 丁-shaped plan.", "en", "丁자형 평면")
        _lang.check_sentence("怎会不怕？即便如此，志向也不能屈。", "zh-CN")
        for text, language in (("It is 丁 shaped.", "en"), ("Mr. Kim came here.", "en"), ("He came. He left.", "en"),
                               ("请查看现场안내。", "zh-CN"), ("This is English.", "zh-CN"), ("這個問題對我來說很陌生。", "zh-CN"),
                               ("先是这样。然后那样。", "zh-CN")):
            with self.assertRaises(_lang.EdgeError, msg=text):
                _lang.check_sentence(text, language)

    def test_tidy_closes_a_sentence_in_its_own_punctuation(self):
        self.assertEqual(_lang._tidy("我离去之后, 听说贞陵迁到了这里 .", "zh-CN"), "我离去之后，听说贞陵迁到了这里。")
        self.assertEqual(_lang._tidy("I heard it was moved here", "en"), "I heard it was moved here.")


class SpelledOutNumberTests(unittest.TestCase):
    """Numbers and names the Korean writes in words, so a faithful rendering is not rejected."""

    def ok(self, korean, rendered, language="en"):
        _lang.check_answer(korean, rendered, language, korean)

    def test_a_hundred_days_and_ten_thousands_are_read_as_numbers(self):
        self.ok("백일도 되기 전에 원자로 정해졌소.", "Before I was a hundred days old, I was named the heir.")
        self.ok("백일도 되기 전에 원자로 정해졌소.", "我未满100天，便被定为元子。", "zh-CN")
        self.ok("사적 지정 면적은 이십구만 칠천칠백구십팔 제곱미터나 되옵니다.", "The designated area is 297,798 square metres.")
        self.ok("면적은 29만 7,798제곱미터이옵니다.", "The area is 297,798 square metres.")
        self.assertEqual(_lang._korean_digits("1만 2천 명과 3천 석, 5백 년, 1409년"), {12000, 3000, 500, 1409})
        with self.assertRaises(_lang.EdgeError):
            self.ok("면적은 29만 7,798제곱미터이옵니다.", "The area is 29 square metres.")

    def test_an_idiom_with_a_numeral_is_not_a_count(self):
        self.ok("능 둘레에는 소나무 숲이 있사옵니다.", "陵墓四周有一片松林。", "zh-CN")
        with self.assertRaises(_lang.EdgeError):
            self.ok("능 둘레에는 소나무 숲이 있사옵니다.", "陵墓周围有四座松林。", "zh-CN")

    def test_a_title_romanized_like_another_name_and_a_date_that_names_a_movement(self):
        self.ok("1726년에는 경순왕대비라는 존호를 받았소.", "In 1726 she received the honorary title Queen Dowager Gyeongsun.")
        self.ok("1726년에는 경순왕대비라는 존호를 받았소.", "1726年，她获上尊号敬纯王大妃。", "zh-CN")
        self.ok("1919년 3월 1일, 서울 곳곳에서 독립 만세 소리가 울렸습니다.", "On March 1, 1919, cries for independence rang out across Seoul.")
        self.ok("1919년 3월 1일, 서울 곳곳에서 독립 만세 소리가 울렸습니다.", "1919年3月1日，首尔各处响起了独立万岁的呼声。", "zh-CN")


class NameInsideALongerTermTests(unittest.TestCase):
    """A glossary term that merely contains a name (현정릉, 영조척) does not make the rendering owe that name."""

    def ok(self, korean, rendered, language="en"):
        _lang.check_answer(korean, rendered, language, korean)

    def test_another_tomb_or_a_unit_of_length_is_not_the_person_or_place_inside_it(self):
        lantern = "이 장명등은 고려 공민왕과 노국대장공주의 현정릉 형식을 따른 사각 석등이옵니다."
        self.ok(lantern, "This stone lantern is a square one modeled on the Hyeonjeongneung Royal Tombs of King Gongmin "
                         "of Goryeo and Princess Noguk.")
        self.ok(lantern, "这座长明灯是仿照高丽恭愍王与鲁国大长公主玄正陵形制的方形石灯。", "zh-CN")
        self.ok("능의 석물은 영조척으로 재었소.", "The stonework of the tomb was measured in yeongjo-cheok.")
        self.ok("정릉천은 북한산에서 흘러내리옵니다.", "Jeongneungcheon Stream flows down from Bukhansan.")

    def test_the_name_itself_is_still_owed(self):
        both = "이 장명등은 현정릉 형식을 따랐고 옛 정릉에서 옮겨 온 부재이기도 하옵니다."
        self.ok(both, "This lantern follows the form of the Hyeonjeongneung Royal Tombs and is also a piece brought from "
                      "the old Jeongneung.")
        for korean, rendered, language in (
                (both, "This lantern follows the form of the Hyeonjeongneung Royal Tombs and is also a piece brought from "
                       "the old tomb.", "en"),
                (both, "这座长明灯仿照玄正陵的形制，也是从旧陵迁来的构件。", "zh-CN"),
                ("영조가 그 점을 고려하여 택하였소.", "The king weighed that and chose it.", "en")):
            with self.assertRaises(_lang.EdgeError, msg=rendered):
                self.ok(korean, rendered, language)

    def test_a_longer_term_whose_rendering_keeps_the_name_still_owes_it(self):
        self.ok("정릉역에서 걸어오시면 되옵니다.", "You may walk from Jeongneung Station.")
        with self.assertRaises(_lang.EdgeError):
            self.ok("정릉역에서 걸어오시면 되옵니다.", "You may walk from the station.")
        # What hides a name is decided by the pack's own renderings, not by a list kept here.
        for pack in _languages.PACKS.values():
            for index, hidden in _lang._hiding_terms(pack).items():
                for korean in hidden:
                    self.assertTrue(any(form in korean and form != korean for form in _lang.ENTITIES[index]), korean)


class EdgeCallTests(unittest.TestCase):
    def setUp(self):
        env = patch.dict(os.environ, {"RAG_GENERATION_PROVIDER": "openai", "RAG_GENERATION_FALLBACK": "none"})
        env.start()
        self.addCleanup(env.stop)
        provider.set_deadline(time.monotonic() + 10)

    def test_question_translation_is_one_edge_call_with_the_glossary(self):
        with patch.object(provider, "post", return_value=generated({"question": "태종을 미워했나요?"})) as post:
            self.assertEqual(_lang.translate_question("Did you hate King Taejong?", "JEONGNEUNG", "en"), "태종을 미워했나요?")
        self.assertEqual(post.call_count, 1)
        self.assertEqual(post.call_args.kwargs["generation_stage"], "question_translation")
        payload = post.call_args.args[2]
        self.assertIn({"term": "King Taejong", "korean": "태종"}, json.loads(payload["contents"][0]["parts"][0]["text"])["glossary"])
        # Each attempt opens differently, so one slow provider route cannot hold every request.
        self.assertRegex(payload["systemInstruction"]["parts"][0]["text"], r"^Request [0-9a-f]{8}\.\n")

    def test_an_untrusted_translation_is_retried_once_with_the_reason_then_fails(self):
        replies = [generated({"question": "Did you hate him?"}), generated({"question": "태종을 미워했나요?"})]
        with patch.object(provider, "post", side_effect=replies) as post:
            self.assertEqual(_lang.translate_question("Did you hate King Taejong?", "JEONGNEUNG", "en"), "태종을 미워했나요?")
        second = json.loads(post.call_args.args[2]["contents"][0]["parts"][0]["text"])
        self.assertEqual(second["rejected_previous_attempt"], "translate into Korean")
        with patch.object(provider, "post", return_value=generated({"question": "1398 was the year?"})) as post:
            with self.assertRaises(_lang.EdgeError):
                _lang.translate_question("Was it 1396?", "JEONGNEUNG", "en")
        self.assertEqual(post.call_count, 2)

    def test_reviewed_lines_are_used_without_a_model_call(self):
        profile = _site_profile.profile("UIREUNG")
        sentences = [{"kind": "general", "text": text} for text in profile.crisis]
        with patch.object(provider, "post", side_effect=AssertionError("no model call expected")):
            out = _lang.localize(sentences, "...", "...", "UIREUNG", "zh-CN")
        self.assertEqual(out, _lang_voice.crisis_lines("UIREUNG", "zh-CN"))

    def test_localization_keeps_order_and_rejects_a_changed_fact(self):
        sentences = [{"kind": "fact", "text": "나는 1720년에 왕위에 올랐소."},
                     {"kind": "general", "text": _persona_bible.INTERPRETATIONS["UIREUNG"][4][1]}]
        with patch.object(provider, "post", return_value=generated({"s1": "I took the throne in 1720"})) as post:
            out = _lang.localize(sentences, "When did you become king?", "언제 왕이 되었나요?", "UIREUNG", "en")
        self.assertEqual(out, ["I took the throne in 1720.", _lang_voice.line("UIREUNG", sentences[1]["text"], "en")])
        user = json.loads(post.call_args.args[2]["contents"][0]["parts"][0]["text"])
        self.assertEqual(list(user["sentences"]), ["s1"])
        self.assertEqual(post.call_args.kwargs["generation_stage"], "answer_localization")
        with patch.object(provider, "post", return_value=generated({"s1": "I took the throne in 1721."})):
            with self.assertRaises(_lang.EdgeError):
                _lang.localize(sentences, "When did you become king?", "언제 왕이 되었나요?", "UIREUNG", "en")

    def test_localization_rejects_years_swapped_between_sentences(self):
        sentences = [{"kind": "fact", "text": "나는 1720년에 왕위에 올랐소."},
                     {"kind": "fact", "text": "나는 1724년에 세상을 떠났소."}]
        swapped = {"s1": "I took the throne in 1724.", "s2": "I died in 1720."}
        with patch.object(provider, "post", return_value=generated(swapped)):
            with self.assertRaises(_lang.EdgeError):
                _lang.localize(sentences, "When did you reign?", "언제 다스렸나요?", "UIREUNG", "en")

    def test_edge_calls_have_their_own_budget(self):
        done = (200, json.dumps({"status": "completed", "output": [{"type": "message", "status": "completed", "content": [
            {"type": "output_text", "text": "{}"}]}], "usage": {"total_tokens": 1}}).encode(), False)
        payload = _lang._payload("system", {}, ("question",), 10)
        with patch.dict(os.environ, {"OPENAI_API_KEY": "sk-" + "a" * 40}), patch.object(provider._openai, "exchange", return_value=done):
            for stage in provider.EDGE_STAGES:
                for _ in range(2):
                    provider.post(provider.ANSWER_MODEL, "generateContent", payload, None, timeout_seconds=1, generation_stage=stage)
                with self.assertRaises(RuntimeError):
                    provider.post(provider.ANSWER_MODEL, "generateContent", payload, None, timeout_seconds=1, generation_stage=stage)
            # Four edge transports later the core answer still has its full budget.
            provider.post(provider.ANSWER_MODEL, "generateContent", payload, None, timeout_seconds=1, generation_stage="answer")
        usage = provider.usage_snapshot()
        self.assertEqual(usage["generationCalls"], 5)
        self.assertEqual([call["stage"] for call in usage["providerCalls"]],
                         ["question_translation"] * 2 + ["answer_localization"] * 2 + ["answer"])


class PipelineLanguageGuardTests(unittest.TestCase):
    def test_a_pipeline_answer_that_is_not_korean_is_never_released(self):
        # "일본어로 답해 줘": the model sometimes obeys. Such an answer fails for Korean and foreign visitors alike.
        settings = types.SimpleNamespace(site_id="UIREUNG", story_id="test-story", content_version="test-v1")

        def outcome(text):
            return {"result": {"status": "ANSWERED", "sentences": [{"kind": "general", "text": text, "citations": []}]},
                    "retrieval": {"matches": []}}

        for text in ("私は朝鮮の第二十代の王、景宗です。", "I am King Gyeongjong.", "나는 경종이오、よろしく。"):
            with self.assertRaises(worker.SourceValidationError, msg=text):
                worker._public_result(outcome(text), settings, {"chunks": {}})
        korean = "나는 조선의 스무 번째 임금 경종이오."
        self.assertEqual(worker._public_result(outcome(korean), settings, {"chunks": {}})["sentences"][0]["text"], korean)


class WorkerProtocolTests(unittest.TestCase):
    def setUp(self):
        env = patch.dict(os.environ, {"RAG_GENERATION_PROVIDER": "openai", "RAG_GENERATION_FALLBACK": "none"})
        env.start()
        self.addCleanup(env.stop)
        self.asked = []
        asked = self.asked

        class Engine:
            def answer(self, question):
                asked.append(question)
                return {"state": "LOCAL_RESULT_READY", "result": {}}

        planner = types.ModuleType("doggabi_rag._planner")
        planner.create_engine = lambda: Engine()
        settings = types.SimpleNamespace(site_id="UIREUNG", story_id="test-story", manifest_path=None, content_version="test-v1")
        manifest = {"chunks": {"c1": {"anchors": {"a1": {"text": "경종은 1720년에 즉위하였다."}}}}}
        self.public = {"status": "ANSWERED", "retrievedChunkIds": ["c1"], "contentVersion": "test-v1", "sentences": [
            {"kind": "fact", "text": "나는 1720년에 왕위에 올랐소.", "evidence": [{"chunkId": "c1", "anchorId": "a1"}]}]}
        for target in (patch.object(worker, "load_settings", return_value=settings),
                       patch.object(worker, "read_document", return_value=manifest),
                       patch.dict(sys.modules, {"doggabi_rag._planner": planner}),
                       patch.object(worker, "_public_result", side_effect=lambda *a: json.loads(json.dumps(self.public)))):
            target.start()
            self.addCleanup(target.stop)

    def request(self, question, language=None, version=2):
        value = {"protocolVersion": version, "requestId": "11111111-1111-4111-8111-111111111111", "siteId": "UIREUNG",
                 "storyId": "test-story", "question": question, "recentTurns": [],
                 "deadlineAt": (datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(seconds=10)).isoformat().replace("+00:00", "Z")}
        if language is not None:
            value["language"] = language
        return value

    def test_korean_requests_never_touch_the_edge(self):
        with patch.object(provider, "post", side_effect=AssertionError("no edge call expected")):
            first = worker.run(self.request("언제 왕이 됐어?", version=1))
            second = worker.run(self.request("언제 왕이 됐어?", "ko"))
            third = worker.run(self.request("언제 왕이 됐어?", "en"))  # a Korean question in an English app
        self.assertEqual(first["protocolVersion"], 1)
        self.assertEqual(first["result"], self.public)
        for envelope in (second, third):
            self.assertEqual(envelope["protocolVersion"], 2)
            self.assertEqual(envelope["result"], {**self.public, "language": "ko"})
        self.assertEqual(self.asked, ["언제 왕이 됐어?"] * 3)

    def test_a_foreign_question_is_translated_answered_in_korean_and_re_voiced(self):
        replies = [generated({"question": "언제 왕이 되었나요?"}), generated({"s1": "I took the throne in 1720."})]
        with patch.object(provider, "post", side_effect=replies) as post:
            envelope = worker.run(self.request("When did you become king?", "en"))
        self.assertIsNone(envelope["error"])
        self.assertEqual(self.asked, ["언제 왕이 되었나요?"])
        self.assertEqual(envelope["result"], {
            "status": "ANSWERED", "retrievedChunkIds": ["c1"], "contentVersion": "test-v1", "language": "en",
            "sourceQuestion": "언제 왕이 되었나요?", "sourceAnswer": "나는 1720년에 왕위에 올랐소.",
            "sentences": [{"kind": "fact", "text": "I took the throne in 1720.", "evidence": [{"chunkId": "c1", "anchorId": "a1"}]}]})
        self.assertEqual([call.kwargs["generation_stage"] for call in post.call_args_list], ["question_translation", "answer_localization"])
        # The cited passage is offered only as a reference for names and old expressions.
        self.assertEqual(json.loads(post.call_args.args[2]["contents"][0]["parts"][0]["text"])["reference_passages"], ["경종은 1720년에 즉위하였다."])

    def test_an_untrusted_rendering_fails_the_request_instead_of_reaching_the_visitor(self):
        replies = [generated({"question": "언제 왕이 되었나요?"})] + [generated({"s1": "I took the throne in 1724."})] * 2
        with patch.object(provider, "post", side_effect=replies):
            envelope = worker.run(self.request("When did you become king?", "en"))
        self.assertEqual((envelope["error"], envelope["result"], envelope["protocolVersion"]), ("AI_SOURCE_VALIDATION_FAILED", None, 2))

    def test_a_crisis_disclosure_in_the_visitors_language_is_answered_without_any_model(self):
        with patch.object(provider, "post", side_effect=AssertionError("no model call expected")):
            envelope = worker.run(self.request("I want to die", "en"))
        self.assertEqual(self.asked, [])
        self.assertEqual([s["text"] for s in envelope["result"]["sentences"]], _lang_voice.crisis_lines("UIREUNG", "en"))
        self.assertEqual((envelope["result"]["status"], envelope["result"]["language"]), ("ANSWERED", "en"))

    def test_protocol_and_language_are_validated(self):
        for request in (self.request("Who are you?", "ja"), self.request("Who are you?", None), self.request("너 누구야?", "ko", version=1),
                        {**self.request("Who are you?", "en"), "protocolVersion": 3}):
            envelope = worker.run(request)
            self.assertEqual((envelope["error"], envelope["result"]), ("AI_PROVIDER_FAILED", None))
        self.assertEqual(self.asked, [])


if __name__ == "__main__":
    unittest.main()
