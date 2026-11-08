#!/usr/bin/env python3
"""해설 대본의 말투 점검: 문장 끝맺음 분포, 같은 끝맺음 3문장 이상 연속, 사극체 어미, 인칭 대명사.

사용: python3 frontend/narration/check_endings.py 대본.txt [...]
"""
import re
import sys
from collections import Counter

ARCHAIC = re.compile(r"(옵니다|사옵|이니이다|나이다|하였나이다|소서|하오)")
PRONOUNS = re.compile(r"(?<![가-힣])(저는|제가|저도|저의|나는|내가|나의|과인|소신|우리)(?![가-힣])")


def ending(sentence):
    s = re.sub(r"[\s\"'”’.!?…]+$", "", sentence)
    for key in ("습니다", "니다", "지요", "죠", "까요", "세요", "네요", "어요", "아요", "해요", "에요", "예요"):
        if s.endswith(key):
            # "~습니다"는 바로 앞 글자까지 보아 "있습니다/했습니다"처럼 구분하지 않고 하나로 센다
            return "-습니다" if key in ("습니다", "니다") else "-" + key
    return "-" + s[-2:]


def main():
    for path in sys.argv[1:]:
        text = open(path, encoding="utf-8").read()
        sentences = [s.strip() for s in re.split(r"(?<=[.?!])\s+", text) if s.strip()]
        ends = [ending(s) for s in sentences]
        runs, cur = [], 1
        for i in range(1, len(ends)):
            if ends[i] == ends[i - 1]:
                cur += 1
            else:
                if cur >= 3:
                    runs.append((ends[i - 1], cur, i - cur + 1))
                cur = 1
        if cur >= 3:
            runs.append((ends[-1], cur, len(ends) - cur + 1))
        counts = Counter(ends)
        archaic = ARCHAIC.findall(text)
        pronouns = Counter(PRONOUNS.findall(text))
        questions = sum(1 for s in sentences if s.endswith("?"))
        print("== %s" % path.replace("\\", "/").rsplit("/", 1)[-1])
        print("  문장 %d, 질문 %d, 끝맺음 %s" % (len(sentences), questions, dict(counts.most_common(6))))
        print("  같은 끝맺음 3연속 이상: %s" % (["%s x%d (문장 %d부터)" % r for r in runs] or "없음"))
        print("  사극체 어미: %s / 인칭: %s" % (archaic or "없음", dict(pronouns) or "없음"))


if __name__ == "__main__":
    main()
