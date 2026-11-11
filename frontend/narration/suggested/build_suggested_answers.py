#!/usr/bin/env python3
"""추천 질문 칩의 검수 답변 원본에 AI 콘텐츠 manifest의 출처를 붙여 앱 자산을 만든다.

모든 문장의 근거 앵커가 같은 장소·이야기·버전의 manifest에 있는지, 3문장 이내인지 검사한다.
외부 호출은 하지 않는다. 음성은 실시간 답변과 같은 OpenAI TTS(coral, 서버 doggabi.voice.instructions.jeongneung와 같은 말투 지시)로 따로 만든다.

사용(저장소 루트):
  python3 frontend/narration/suggested/build_suggested_answers.py \
      frontend/narration/suggested/jeongneung-01.json \
      --output frontend/app/src/main/assets/suggested/jeongneung-01.json \
      --scripts build/suggested-scripts
"""
import argparse
import json
import re
import sys
from pathlib import Path

MODERN_ATTRIBUTION = re.compile(r"국가\s*유산청|문화재청|한국학\s*중앙\s*연구원|대백과|아카이브|위키|자료에\s*따르면")
SENTENCE_END = re.compile(r"[.!?]$")


def fail(message):
    sys.exit("추천 답변 검사 실패: " + message)


def build(source_path, root):
    source = json.loads(source_path.read_text(encoding="utf-8"))
    manifest = json.loads((root / source["manifest"]).read_text(encoding="utf-8"))
    site, story = source["siteId"], source["storyId"]
    if manifest.get("stories", {}).get(story) != site:
        fail("manifest의 이야기·장소가 원본과 다릅니다")
    anchors = {}
    for chunk in manifest["chunks"].values():
        if chunk.get("siteId") == site and chunk.get("storyId") == story:
            anchors.update(chunk["anchors"])
    slug = story.lower()
    items, seen = [], set()
    for item in source["items"]:
        if item["id"] in seen or not re.fullmatch(r"[a-z0-9-]{1,40}", item["id"]):
            fail("항목 ID가 중복되거나 형식이 다릅니다: %s" % item["id"])
        seen.add(item["id"])
        sentences = item["sentences"]
        if not 1 <= len(sentences) <= 3:
            fail("%s: 답변은 1~3문장이어야 합니다" % item["id"])
        source_ids, excerpts = [], {}
        for sentence in sentences:
            text = sentence["text"]
            if not SENTENCE_END.search(text) or re.search(r"[.!?]\s+\S", text) or MODERN_ATTRIBUTION.search(text):
                fail("%s: 한 문장이 아니거나 현대 출처 표현이 있습니다: %s" % (item["id"], text))
            if not sentence["anchorIds"]:
                fail("%s: 근거 없는 문장입니다" % item["id"])
            for aid in sentence["anchorIds"]:
                anchor = anchors.get(aid)
                if anchor is None:
                    fail("%s: manifest에 없는 앵커 %s" % (item["id"], aid))
                for sid in anchor["sourceIds"]:
                    if sid not in manifest["sources"]:
                        fail("%s: manifest에 없는 출처 %s" % (item["id"], sid))
                    if sid not in source_ids:
                        source_ids.append(sid)
                    if not aid.split("-")[-1].startswith("L"):
                        excerpts.setdefault(sid, []).append(anchor["text"])
        sources = []
        for sid in source_ids:
            meta = manifest["sources"][sid]
            if not meta["url"].startswith("https://"):
                fail("%s: https 출처만 허용합니다" % sid)
            sources.append({"title": meta["title"], "publisher": meta["publisher"], "url": meta["url"],
                            "excerpt": "\n".join(dict.fromkeys(excerpts.get(sid, [])))})
        items.append({"id": item["id"], "question": item["question"],
                      "text": " ".join(s["text"] for s in sentences), "sources": sources,
                      "audio": "suggested/%s/%s.wav" % (slug, item["id"])})
    return {"schemaVersion": 1, "siteId": site, "storyId": story, "contentVersion": manifest["version"],
            "items": items}


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("source")
    parser.add_argument("--output", required=True)
    parser.add_argument("--scripts", help="음성 합성용 대본(txt)을 쓸 폴더")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[3]
    value = build(Path(args.source), root)
    Path(args.output).parent.mkdir(parents=True, exist_ok=True)
    Path(args.output).write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if args.scripts:
        Path(args.scripts).mkdir(parents=True, exist_ok=True)
        for item in value["items"]:
            (Path(args.scripts) / (item["id"] + ".txt")).write_text(item["text"] + "\n", encoding="utf-8")
    print("추천 답변 %d개, 콘텐츠 버전 %s" % (len(value["items"]), value["contentVersion"]))


if __name__ == "__main__":
    main()
