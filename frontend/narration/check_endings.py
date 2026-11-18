#!/usr/bin/env python3
"""해설 대본의 말투 점검: 문장 끝맺음 분포, 같은 끝맺음 3문장 이상 연속, 사극체 어미, 인칭 대명사.

사용: python3 frontend/narration/check_endings.py 대본.txt [...]
"""
import re
import sys
from collections import Counter

ARCHAIC = re.compile(r"(옵니다|사옵|이니이다|나이다|하였나이다|소서|하오)")
# 해요체 어미. 하오체에서 받침 없는 명사 뒤의 '~요'(예: 선의왕후요)는 잡지 않도록 동사·형용사 어미만 본다.
HAEYO = re.compile(r"(어요|아요|에요|예요|세요|지요|죠|까요|고요|해요|네요|게요|든요|래요|데요|군요|가요|워요|여요|져요|혀요|봐요|줘요|와요|려요|대요|나요)$")
PRONOUNS = re.compile(r"(?<![가-힣])(저는|제가|저도|저의|나는|내가|나의|과인|소신|우리)(?![가-힣])")


def ending(sentence):
    s = re.sub(r"[\s\"'”’.!?…]+$", "", sentence)
    for key in ("습니다", "니다", "지요", "죠", "까요", "세요", "네요", "어요", "아요", "해요", "에요", "예요"):
        if s.endswith(key):
            # "~습니다"는 바로 앞 글자까지 보아 "있습니다/했습니다"처럼 구분하지 않고 하나로 센다
            return "-습니다" if key in ("습니다", "니다") else "-" + key
    return "-" + s[-2:]


def is_haeyo(sentence):
    return bool(HAEYO.search(re.sub(r"[\s\"'”’.!?…]+$", "", sentence)))


def main():
    strict = "--no-haeyo" in sys.argv
    total_haeyo = 0
    for path in [a for a in sys.argv[1:] if a != "--no-haeyo"]:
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
        haeyo = [s for s in sentences if is_haeyo(s)]
        total_haeyo += len(haeyo)
        print("  해요체 문장: %d%s" % (len(haeyo), "" if not haeyo else " → " + " / ".join(h[-20:] for h in haeyo[:5])))
    print("해요체 합계: %d" % total_haeyo)
    if strict and total_haeyo:
        sys.exit(1)


if __name__ == "__main__":
    main()
