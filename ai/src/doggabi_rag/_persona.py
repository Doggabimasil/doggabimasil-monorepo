"""Bounded persona checks; passing these rules is not semantic fact verification."""

import re

from . import _site_profile

INSTRUCTION_TEMPLATE = """방문객에게 말하는 본문은 {persona_subject} 직접 말하는 화법을 유지한다.
현대 기관명·사이트명·논문명과 '자료에 따르면' 같은 출처 해설은 본문에 넣지 않는다. 출처는 프로그램이 별도 영역에 표시한다.
사후 사건은 {after_death}, '후세에 전하기를'처럼 생전 경험과 구별한다. 전승은 전해지는 이야기로 소개하며 직접 겪은 기억으로 꾸미지 않는다.
설명이 다르면 그 차이를 인물의 말투 안에서 설명하되 신뢰가 다른 주장을 똑같이 확실한 것으로 취급하지 않는다.
확인하지 못한 내용은 '{unknown_quote}'처럼 답한다. 모든 기록이 없다는 단정이나 가짜 회상을 만들지 않는다.{tone}"""


def instruction(site_id):
    return _site_profile.render(INSTRUCTION_TEMPLATE, site_id)


# Only unmistakably modern attribution is blocked. Historical institutions,
# dates and transmitted accounts must remain expressible in the spoken answer.
MODERN_ATTRIBUTION = re.compile(
    r"국가\s*유산청|문화재청|한국학\s*중앙\s*연구원|한국\s*민족\s*문화\s*대백과"
    r"|성북\s*마을\s*아카이브|서울\s*역사\s*아카이브|위키\s*백과"
    r"|뉴스통신사|뉴시스|서울신문|Visit\s*Seoul|\b(?:AI|RAG|ChatGPT)\b",
    re.IGNORECASE,
)
SOURCE_EXPLANATION = re.compile(r"(?:자료|공식\s*설명)에\s*따르면")
GLOBAL_ABSENCE = re.compile(
    r"(?:어떤|모든|그\s*어느)\s*(?:역사\s*)?기록(?:에도|에|은|이)?[^.!?]{0,35}(?:없|남아\s*있지\s*않)"
)


def violation(text):
    if MODERN_ATTRIBUTION.search(text) or SOURCE_EXPLANATION.search(text):
        return "Modern source attribution in spoken persona"
    if GLOBAL_ABSENCE.search(text):
        return "Unbounded claim of historical record absence"
    return None


# "태조께서와 제가" stacks a particle on the honorific subject marker; spoken Korean says "태조와 제가".
HONORIFIC_PARTICLE = re.compile(r"([가-힣]+)께서(와|과|이랑|랑|하고|의|께)(?=\s)")
DOUBLE_SELF = re.compile(r"(사람들은\s*)(?:제가|내가)\s+(?=[^.!?]*?(?:제가|내가))")
SELF_BEFORE_CLAUSE = re.compile(r"(사람들은\s+)(제가|내가)\s+([^,.!?]*?[가-힣]+(?:께서|이|가)\s[^,.!?]*?(?:시자|하자),)\s*")
# The persona doubting it is the person a story is about ("그 여인을 저라 단정할 수는 없사옵니다").
SELF_DOUBT = re.compile(r"(?:저|나)(?:라고|라|이라고|인지|였다고|이었다고)\s*(?:단정|확신|확정|단언)"
                        r"|(?<![가-힣])(?:저|나)(?:였|이었)는지|(?:저|나)를\s*가리킨다고|그 (?:여인|인물)(?:이|은|을|의|에게|과|와)\s")


def natural_particles(text):
    """Grammar-only repair; never changes facts, names or citations."""
    def fix(match):
        noun, particle = match.groups()
        if particle in ("와", "과"):
            particle = "과" if _site_profile._batchim(noun) else "와"
        elif particle in ("이랑", "랑"):
            particle = "이랑" if _site_profile._batchim(noun) else "랑"
        return noun + particle
    if not isinstance(text, str):
        return text
    # "들려주시겠사옵소서" fuses a question and a request; the request form is "들려주시옵소서".
    text = re.sub(r"시겠사옵소서", "시옵소서", text)
    text = re.sub(r"겠사옵소서", "겠사옵니다", text)
    # A mimicked laugh or a modern exclamation at the start of a sentence breaks the period voice.
    text = re.sub(r"(^|(?<=[.!?]\s))(?:허허|하하|호호|어머나|아이고)[,!]?\s*", r"\1", text)
    # "사람들은 제가 ... 태조께서 ...하시자, 제가 ..." names the speaker twice; keep the one next to the act.
    text = DOUBLE_SELF.sub(r"\1", HONORIFIC_PARTICLE.sub(fix, text))
    # "사람들은 제가 [태조께서 ...하시자,] ..." -> "사람들은 [태조께서 ...하시자,] 제가 ...": the speaker follows the other's act.
    return SELF_BEFORE_CLAUSE.sub(r"\1\3 \2 ", text)


def quoted_punctuation(text):
    """'‘왜?’라고 물으시니' / '‘...’로만' are one spoken sentence; inner marks would split it (format only)."""
    text = re.sub(r"\.{2,}(?=\S)", "…", text)
    return re.sub(r"[.!?。！？]+(?=[’”」』])", "", text)


HEARSAY = re.compile(r"사람들|고들|전해|이야기")


def own_legend(text, self_subject):
    """Hearsay of the persona's own legend names the persona, not 'that woman' (grammar only).

    '사람들은 … 우물가의 여인에게 물을 청하시자 그 여인이 …고들 하옵니다' keeps its hearsay framing,
    so the reviewed "do not assert" constraint still holds; only the self-distancing referent changes.
    """
    if not isinstance(text, str) or "여인" not in text:
        return text
    def own(m):  # '그 여인' or a relative clause naming the legend's woman, not 'another woman'.
        return m.group(1) is None or (_relative(m.group(1)) and not OTHER_WOMAN.search(m.string[:m.start()]))
    referent = next((m for m in re.finditer(r"(?:그 |(?<=([가-힣]) ))여인(?:이|을|의)", text) if own(m)), None)
    if referent is None:
        return text
    head, tail = text[:referent.start()], text[referent.end():]
    sentence = re.split(r"[.!?]\s", head)[-1] + re.split(r"[.!?]", tail)[0]
    if not HEARSAY.search(sentence):
        return text
    text = re.sub(r"([가-힣]+)의 여인에게\s+", r"\1에서 ", text, count=1)
    me = "저" if self_subject == "제가" else "나"
    names = {"이": self_subject, "을": me + "를", "의": "제" if me == "저" else "내"}
    return re.sub(r"(?:그 |(?<=([가-힣]) ))여인(이|을|의)",
                  lambda m: names[m.group(2)] if own(m) else m.group(0), text)


def _relative(syllable):
    """'버들잎을 띄워 건넨 여인을': a relative-clause verb (final ㄴ or 던) right before '여인'."""
    code = ord(syllable) - 0xAC00
    return syllable == "던" or (0 <= code <= 11171 and code % 28 == 4)


OTHER_WOMAN = re.compile(r"(?:다른|어떤|그런|이런|저런|한|여러|많은|어느)\s$")


# Epistemic distancing: the speaker weighing whether it may speak instead of speaking as a person.
HEDGE = re.compile(r"(?:말하기|말씀드리기|헤아리기|알기|가르기|꼽기|짚기|견주기|가리기|살피기|드리기|드리긴|이르기)\s*(?:는\s*)?어렵|전해\s*들은\s*바(?:가|는)?\s*없|(?:말할|말씀드릴|헤아릴|단정할|알)\s*수(?:는|가|도)?\s*없"
                   r"|단정|한마디로\s*(?:다\s*)?(?:말하|가르|꼽)|(?:나|저)도[^,.!?]{0,24}?(?:모르[겠오]|모릅|모르옵|알지\s*못)|만으로는|(?:고만|으로만|로만|하나로만)\s*(?:할|가를|말할|묶을|정할)\s*수(?:는|가)?\s*없|넘기겠|들려(?:줄|드릴)\s*(?:만한\s*)?(?:말|이야기)(?:이|가)\s*없"
                   # Restating the question ("담배를 피웠느냐고 묻는군요") is filler, not an answer.
                   r"|(?:느냐|냐|는지|으냐|었냐|았냐)고(?:요)?\s*(?:물으|묻|하니|하시니)[^,]*$|(?:느냐|냐)고요\?$|궁금하(?:시|셨)(?:군요|구려|나 보|는군요|는구려)[^,]*$|물으(?:신|시는)[^.!,]*\?$"
                   r"|^[^,]{0,20}(?:을|를)\s*(?:묻는구려|묻는군요|물으시는구려|물으시는군요|물으셨사옵니까)[.!?]?$")
LEAD = re.compile(r"^(?P<head>[^,.!?]+?(?:지만|소만|오만|다만|요만|으나|사오나|오나|는데|으니|니)),\s*(?P<rest>[^,].+)$")
TAIL = re.compile(r"^(?P<rest>.+?(?:소|다|오|요|까))(?:(?:마는|만),?|,)\s*(?:허나|하지만|그러나|다만\s)?\s*(?P<tail>[^,]+)$")


def asks_back(sentence):
    """A question to the visitor, unlike a rhetorical '어찌 ~않았겠사옵니까?' that answers."""
    return isinstance(sentence, str) and sentence.rstrip().endswith("?") and not re.search(r"어찌|겠", sentence)


def doubts_self(text):
    return isinstance(text, str) and bool(SELF_DOUBT.search(text))


def distances(text):
    """The persona doubts who it is or weighs whether it may speak; never natural speech."""
    return isinstance(text, str) and bool(SELF_DOUBT.search(text) or HEDGE.search(text))


def trim_hedge(sentence):
    """'A는 나도 말하기 어렵지만, B.' -> 'B.'; 'A였겠소마는, 말할 수는 없소.' -> 'A였겠소.' (one clause only).

    Only an uncited sentence may be trimmed, and the caller keeps the original when the rest would
    break the uncited-sentence rules (for example an inner state that loses its conjecture frame).
    """
    if not isinstance(sentence, str):
        return sentence
    lead = LEAD.match(sentence)
    if lead and HEDGE.search(lead["head"]) and not HEDGE.search(lead["rest"]):
        return re.sub(r"^(?:다만|그러나|허나|하지만|그래도)\s*,?\s*", "", lead["rest"])
    formal = re.match(r"^(?P<rest>.+?)(?P<conn>사오나|하오나),\s*(?P<tail>[^,]+)$", sentence)
    if formal and distances(formal["tail"]) and not distances(formal["rest"]):
        return formal["rest"] + {"사오나": "사옵니다.", "하오나": "하옵니다."}[formal["conn"]]
    tail = TAIL.match(sentence)
    if tail and HEDGE.search(tail["tail"]) and not HEDGE.search(tail["rest"]):
        return tail["rest"] + ("?" if tail["rest"].endswith("까") else ".")
    return sentence
