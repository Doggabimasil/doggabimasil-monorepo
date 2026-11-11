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
