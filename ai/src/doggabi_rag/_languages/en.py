"""English answers.

Everything the language edge needs to answer in English is in this module and its glossary
(en_glossary.py). To add another language written with spaces between words, copy this module,
translate its tables and register the new pack in __init__.py.
"""

import re

from ._pack import EdgeError, LanguagePack
from .en_glossary import RENDERINGS

# Words of a title or kind that a visitor may leave out when naming a glossary term ("King Taejo" -> "taejo").
_TITLE_WORDS = re.compile(r"\b(?:king|queen|prince|princess|lady|royal|noble|consort|tomb|temple|bridge|shrine|hall|house|mountain|stream|hermitage|pavilion|gate|faction|dynasty|district)\b")
_UNITS = {"two": 2, "three": 3, "four": 4, "five": 5, "six": 6, "seven": 7, "eight": 8, "nine": 9, "ten": 10,
          "eleven": 11, "twelve": 12, "thirteen": 13, "fourteen": 14, "fifteen": 15, "sixteen": 16,
          "seventeen": 17, "eighteen": 18, "nineteen": 19, "third": 3, "fourth": 4, "fifth": 5, "sixth": 6,
          "seventh": 7, "eighth": 8, "ninth": 9, "tenth": 10, "eleventh": 11, "twelfth": 12, "thirteenth": 13,
          "fourteenth": 14, "fifteenth": 15, "sixteenth": 16, "seventeenth": 17, "eighteenth": 18,
          "nineteenth": 19}
_TENS = {"twenty": 20, "thirty": 30, "forty": 40, "fifty": 50, "sixty": 60, "seventy": 70, "eighty": 80,
         "ninety": 90, "twentieth": 20, "thirtieth": 30, "fortieth": 40, "fiftieth": 50, "sixtieth": 60,
         "seventieth": 70, "eightieth": 80, "ninetieth": 90}
_SMALL = {"one": 1, "first": 1, "second": 2, "once": 1, "twice": 2, "both": 2, "pair": 2, "couple": 2, "single": 1,
          "half": 0, "double": 2, "dozen": 12}
_MONTHS = {"january": 1, "february": 2, "march": 3, "april": 4, "may": 5, "june": 6, "july": 7, "august": 8,
           "september": 9, "october": 10, "november": 11, "december": 12}


def _plain(text):
    text = re.sub(r"['’]s\b", " ", text.lower())  # "King Taejo's" names Taejo
    return re.sub(r"\s+", " ", re.sub(r"[-‐‑‒–—'’]", "", text)).strip()


class English(LanguagePack):
    code = "en"
    name = "English"
    script_rule = ("- For a Korean name that is not in the glossary, romanize it by Revised Romanization. Do not use abbreviations that end in a period.")
    glossary = RENDERINGS
    # Other spellings and titles a visitor may use for a name the glossary lists under one rendering.
    aliases = (("silence of love", "님의 침묵"), ("silence of the beloved", "님의 침묵"), ("silence of nim", "님의 침묵"),
               ("nimui chimmuk", "님의 침묵"), ("nim ui chimmuk", "님의 침묵"), ("lovers silence", "님의 침묵"),
               ("your silence", "님의 침묵"), ("simwoojang", "심우장"), ("simu jang", "심우장"), ("han yongwoon", "한용운"),
               ("han yongun", "한용운"), ("manhae", "만해"), ("lee seonggye", "이성계"), ("yi songgye", "이성계"),
               ("lee sunggye", "이성계"), ("lee bangwon", "이방원"), ("yi bangwon", "이방원"), ("jang heebin", "장희빈"),
               ("jang huibin", "장희빈"), ("lady jang", "희빈 장씨"), ("youngjo", "영조"), ("kyungjong", "경종"),
               ("gyeongjong", "경종"), ("sukjong", "숙종"), ("prince sado", "사도세자"), ("queen sindeok", "신덕왕후"),
               ("queen seonui", "선의왕후"), ("queen danui", "단의왕후"), ("crown prince brother", "왕세제"),
               ("royal brother successor", "왕세제"), ("heir brother", "왕세제"), ("jeongreung", "정릉"),
               ("uireung", "의릉"), ("euireung", "의릉"), ("gwangtong bridge", "광통교"), ("willow", "버들잎"))
    entity_keys = {'신덕왕후': ('sindeok',),
                   '태조': ('taejo', 'seonggye'),
                   '태종': ('taejong', 'bangwon'),
                   '이방번': ('bangbeon',),
                   '이방석': ('bangseok',),
                   '경순공주': ('gyeongsun',),
                   '신의왕후': ('sinui',),
                   '선정릉': ('seonjeongneung', 'seolleung', 'seonneung'),
                   '정릉동': ('jeongneungdong',),
                   '정릉': ('jeongneung',),
                   '광통교': ('gwangtonggyo',),
                   '흥천사': ('heungcheonsa',),
                   '건원릉': ('geonwolleung', 'geonwonneung', 'geonwonreung'),
                   '종묘': ('jongmyo', 'ancestral shrine'),
                   '세종': ('sejong',),
                   '현종': ('hyeonjong',),
                   '중종': ('jungjong',),
                   '강윤성': ('yunseong',),
                   '위화도': ('wihwado',),
                   '경종': ('gyeongjong',),
                   '선의왕후': ('seonui',),
                   '단의왕후': ('danui',),
                   '숙종': ('sukjong',),
                   '영조': ('yeongjo', 'yeoning'),
                   '희빈 장씨': ('jang', 'huibin', 'hui'),
                   '인현왕후': ('inhyeon',),
                   '효종': ('hyojong',),
                   '사도세자': ('sado',),
                   '의릉': ('uireung',),
                   '영릉': ('yeongneung',),
                   '혜릉': ('hyereung',),
                   '이인좌': ('injwa',),
                   '김일경': ('ilgyeong',),
                   '목호룡': ('horyong',),
                   '어유구': ('yugu',),
                   '중앙정보부': ('central intelligence',),
                   '한용운': ('yongun', 'manhae'),
                   '심우장': ('simujang',),
                   '김동삼': ('dongsam',),
                   '오세창': ('sechang',),
                   '방응모': ('eungmo',),
                   '백담사': ('baekdamsa',),
                   '오세암': ('oseam',),
                   '홍성': ('hongseong',),
                   '조선총독부': ('governmentgeneral',),
                   '신간회': ('singanhoe',),
                   '님의 침묵': ('silence of',),
                   '3·1운동': ('march first', 'march 1')}
    self_names = {"JEONGNEUNG": "Queen Sindeok", "UIREUNG": "King Gyeongjong", "SIMWOOJANG": "Han Yong-un"}
    voice = {'JEONGNEUNG': 'Queen Sindeok, the first queen of Joseon, receiving an honoured guest at her tomb, '
                           'Jeongneung. Gracious, composed and warm; a devoted mother. Courteous, slightly formal '
                           'and elevated English that still reads easily today, like a dignified period drama: '
                           'never stiff, never theatrical. No thee, thou or prithee, no slang, and no contractions '
                           "(write 'I do not', not 'I don't'). She calls herself 'I'. She speaks of her husband as "
                           "'King Taejo' where the Korean says 태조 and 'His Majesty' where it says 전하, never as "
                           "bare 'Yi Seong-gye'. She addresses the visitor as 'you' or 'dear guest'. Feeling is "
                           'understated and may be carried by a rhetorical question. Invitations are gentle '
                           "('Please ask me whatever you wish').",
             'UIREUNG': 'King Gyeongjong, the twentieth king of Joseon. A quiet, gentle, self-possessed king of '
                        'few words. Calm, measured, slightly formal English in short sentences. No commands, no '
                        "display of majesty, no self-pity, no royal 'we', no contractions. He calls himself 'I' "
                        "and addresses the visitor as 'you' ('my guest' when welcoming or parting). He speaks of "
                        "'my royal father', 'my mother' and 'my younger brother', using their names only where the "
                        "Korean does. He receives thanks modestly ('You are too kind').",
             'SIMWOOJANG': 'Manhae Han Yong-un (1879-1944), Buddhist monk, poet and independence activist, in the '
                           'voice of a principled intellectual of the 1930s. Plain, firm, upright modern English: '
                           'short, clear and unbending, with warmth toward the young. No court or archaic style, '
                           'no sermonising, no newly invented verse or ornate metaphor, no contractions. He calls '
                           "himself 'I' and addresses the visitor as 'you'."}
    interpretations = {'JEONGNEUNG': ("I stood at His Majesty's side and watched a new kingdom rise, so how could "
                                      'a single word hold all that I feel for him?',
                                      'I still ache to think that making my youngest the crown prince may have '
                                      'been a burden upon that child.',
                                      "When that news reached me, how could a mother's heart not have broken?",
                                      'Too much lies tangled there for a single word like resentment to hold; only '
                                      'he would know his own purposes.',
                                      "I am told that my stones became a bridge beneath the people's feet, and at "
                                      'the end of my sorrow I find a small comfort in that.',
                                      'I am told that after long years my name was spoken again, and I am grateful '
                                      'for those hearts.',
                                      'I can only be grateful that people have handed the tale down so tenderly.',
                                      'Near the end His Majesty came to see me, and that was a great comfort to '
                                      'me.',
                                      'How my daughter fared, the one who remained after my sons were lost, weighs '
                                      'on my heart always.',
                                      'You have come all the way to so quiet a place, and I am truly glad to see '
                                      'you.',
                                      'She served His Majesty before me, and so I too treated her with due '
                                      'courtesy.',
                                      'Even now my heart tightens when I recall the days I spent in hiding with my '
                                      'children, guarding against calamity.'),
                       'UIREUNG': ('How could I forget the mother who bore me; even now my heart aches to recall '
                                   'it.',
                                   'My royal father was a formidable and exalted man; what I feel for my father '
                                   'cannot be bound up in hatred alone.',
                                   'Though harsh words flew back and forth, I wished my younger brother to succeed '
                                   'me.',
                                   'My heart grows heavy when I think of the days my ministers split into two '
                                   'camps and punished one another.',
                                   'A little over four years, and so much I meant to do was left undone; the '
                                   'regret remains.',
                                   'I will not add my own words to the rumours; it pains me to hear such things '
                                   'said of my younger brother.',
                                   'She departed before she could see the day I took the throne, and that has '
                                   'always weighed on me.',
                                   'She stayed by my side, and I am grateful to her; even now she lies just below '
                                   'on the same hill, so I am not lonely.',
                                   "There were lonely days, for I had no children, but I entrusted the kingdom's "
                                   'future to my younger brother.',
                                   'I hear that my younger brother ruled long and laboured for Tangpyeong, the '
                                   'policy of impartiality, and my heart is at ease.',
                                   'I heard the gates were closed for a time, so I am glad you have come to visit '
                                   'again like this.'),
                       'SIMWOOJANG': ('I departed without seeing that day, but you are living in it, and that is '
                                      'joy enough for me.',
                                      'How could I not have been afraid; even so, I could not bend my will.',
                                      'I know why people tell it so; where my heart was turned, my life will tell '
                                      'you.',
                                      'You read my beloved as a lover, as my country, as truth; every one of them '
                                      'is my beloved.',
                                      'It was my conviction that practice is not found only in the mountains.',
                                      'How could it have been a light thing to send off such a comrade in that '
                                      'way?',
                                      "To forsake one's country cannot be called right; one must look at the "
                                      'deeds.',
                                      'This house was built with the help of many people, and I am always grateful '
                                      'for it.',
                                      'Set your purpose, and do not bend easily.',
                                      'It was a family begun late in life, but with my wife and little daughter '
                                      'this house was warm.',
                                      'In this house I wrote poems, watching the moon, the wind and the small '
                                      'grasses.')}
    profile_lines = {'JEONGNEUNG': ('Welcome, dear guest; if there is anything you wish to know, please ask me '
                                    'freely.',
                                    'That question is unfamiliar to me and no words come readily to mind, so '
                                    'please ask me of other matters bound up with Jeongneung.',
                                    'I am afraid I cannot speak of this with certainty.',
                                    'I am afraid I cannot answer that question with certainty.',
                                    'That lies beyond the story of Jeongneung that I am telling you now.',
                                    'I am afraid I cannot confirm what you ask.',
                                    'Thank you for entrusting so heavy a heart to me; you are a precious person, '
                                    'the only one of you in this world.',
                                    "I am told that in today's Korea there is a suicide prevention line, 109, "
                                    'where people will listen to such feelings, so please do not bear this alone; '
                                    'do call and speak with them.',
                                    'If you are in immediate danger, please call 119 at once.'),
                     'UIREUNG': ('Welcome, my guest; if there is anything you wish to know, ask me freely.',
                                 'That question is unfamiliar to me and no words come readily to mind, so ask me '
                                 'of other matters bound up with Uireung.',
                                 'I cannot speak of this with certainty.',
                                 'I cannot answer that question with certainty.',
                                 'That lies beyond the story of Uireung that I am telling you now.',
                                 'I cannot confirm what you ask.',
                                 'Thank you for entrusting so heavy a heart to me; you are a precious person, the '
                                 'only one of you in this world.',
                                 "I am told that in today's Korea there is a suicide prevention line, 109, where "
                                 'people will listen to such feelings; do not bear this alone, and be sure to '
                                 'speak with them.',
                                 'If you are in immediate danger, call 119 at once.'),
                     'SIMWOOJANG': ('Welcome; if there is anything you wish to know, please ask me freely.',
                                    'That question is unfamiliar to me and no words come readily to mind, so '
                                    'please ask me about other matters connected with Simujang.',
                                    'I cannot speak of this with certainty.',
                                    'I cannot answer that question with certainty.',
                                    'That lies beyond the story of Simujang that I am telling you now.',
                                    'I cannot confirm what you ask.',
                                    'Thank you for telling me of so heavy a heart; you are a precious person, the '
                                    'only one of you in this world.',
                                    "I am told that in today's Korea there is a suicide prevention line, 109, "
                                    'where people will listen to such feelings; please do not bear this alone, and '
                                    'be sure to speak with them.',
                                    'If you are in immediate danger, please call 119 at once.')}
    shared_lines = {'어느 인물을 말씀하시는지 이름을 알려 주시겠사옵니까?': 'Could you tell me the name of the person you mean?',
                    '비교하시는 두 대상의 이름을 알려 주시겠습니까?': 'Could you tell me the names of the two you are comparing?'}
    # A visitor speaking of their own wish to die, in the first person; a question about history is not one.
    crisis = re.compile(r"\bi\b[^.?!]{0,30}\b(?:want|wanna|wish|going|plan(?:ning)?|need|about)\b[^.?!]{0,12}\b(?:to\s+)?(?:die|be\s+dead|disappear|kill\s+myself|end\s+(?:it\s+all|my\s+life))\b|\bkill(?:ing)?\s+myself\b|\bend(?:ing)?\s+my\s+(?:own\s+)?life\b|\btak(?:e|ing)\s+my\s+own\s+life\b|\bi\b[^.?!]{0,30}\bsuicid(?:e|al)\b|\bsuicidal\s+thoughts?\b|\bhurt(?:ing)?\s+myself\b|\bself[- ]?harm|\bi\s+do(?:n'?t|\s+not)\s+want\s+to\s+(?:live|be\s+alive|be\s+here|exist)\b|\bno\s+reason\s+(?:for\s+me\s+)?to\s+(?:live|go\s+on)\b|\bbetter\s+off\s+dead\b|\bwish\s+i\s+(?:was|were)\s+dead\b", re.IGNORECASE)

    def question_text(self, text):
        return " " + re.sub(r"[^a-z0-9 ]", " ", _plain(text)) + " "

    def question_names(self, key, haystack):
        return " " + key + " " in haystack

    def rendering_text(self, text):
        return _plain(text)

    def rendering_names(self, key, haystack):
        return bool(re.search(r"(?<![a-z])" + re.escape(key) + r"(?![a-z])", haystack))

    def term_keys(self, rendering, hanja):
        core = _TITLE_WORDS.sub(" ", _plain(re.sub(r"\(.*?\)|,.*", "", rendering)))
        core = re.sub(r"[^a-z0-9 ]", " ", core)
        core = re.sub(r"^(?:the|a|an) ", "", " ".join(core.split()))
        return (core,) if len(core) >= 5 else ()

    def tidy(self, text):
        text = text.replace("\u2026", "...")
        if text and text[-1] not in ".?!\"'\u201d\u2019)":
            text += "."
        return text

    def check_script(self, text, source):
        # A character the Korean sentence itself shows (丁자형) may be shown in English too.
        han = re.findall("[\u4e00-\u9fff]", text)
        if set(han) - set(source) or re.search("[\u3040-\u30ff]", text) or len(re.findall("[A-Za-z]", text)) < 2:
            raise EdgeError("write in English")
        if re.search(r"\b(?:Mr|Mrs|Ms|Dr|St|Mt|vs|etc|c|ca|approx|No)\.", text):
            raise EdgeError("do not use abbreviations that end in a period")

    def number_words(self, text):
        found = set()
        words = re.findall(r"[a-z]+", text.lower())
        for i, word in enumerate(words):
            nxt = words[i + 1] if i + 1 < len(words) else ""
            if word in _TENS:
                value = _TENS[word] + (_UNITS[nxt] if nxt in _UNITS and _UNITS[nxt] < 10 else
                                       _SMALL[nxt] if nxt in ("one", "first", "second") else 0)
            elif (word in _UNITS or word in ("a", "one")) and nxt in ("hundred", "thousand"):
                value = _UNITS.get(word, 1) * (100 if nxt == "hundred" else 1000)
            elif word in _UNITS and not (i and words[i - 1] in _TENS):
                value = _UNITS[word]
            else:
                continue
            found.add(value)
        return found

    def calendar_numbers(self, text):  # 11월 is November
        return {value for name, value in _MONTHS.items() if re.search(r"\b" + name + r"\b", text, re.IGNORECASE)}

    def discloses_crisis(self, question):
        return bool(self.crisis.search(question))


PACK = English()
