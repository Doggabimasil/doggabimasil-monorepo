#!/usr/bin/env python3
"""주제별 도슨트 해설 목록(assets/narration/topics/catalog.json)을 만든다.

- 음성이 있는 주제: process_voice.py가 만든 말소리 지도(topic_maps/*.json)로 길이·더킹 구간·효과음 시점을 채운다.
- 음성이 없는 주제: audioAsset을 비워 앱이 "음성 준비 중"으로 보여주게 하고, 길이는 대본 글자 수로 어림한다.

사용: python3 frontend/narration/build_topic_catalog.py
"""
import json
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "app", "src", "main", "assets")
MAPS = os.path.join(HERE, "topic_maps")

SRC = {
    "KHS": ("국가유산청", "서울 정릉", "https://digital.khs.go.kr/heri/heriDetail.do?ctptNo=1331102080000&ctptUid=13898859675510300826"),
    "ENC-J": ("한국민족문화대백과사전", "정릉(貞陵)", "https://encykorea.aks.ac.kr/Article/E0050145"),
    "ENC-S": ("한국민족문화대백과사전", "신덕왕후", "https://encykorea.aks.ac.kr/Article/E0032766"),
    "ENC-W1": ("한국민족문화대백과사전", "제1차 왕자의 난", "https://encykorea.aks.ac.kr/Article/E0051385"),
    "ENC-WELL": ("한국민족문화대백과사전", "정천신앙", "https://encykorea.aks.ac.kr/Article/E0077909"),
    "ENC-JUNG": ("한국민족문화대백과사전", "서울특별시 중구", "https://encykorea.aks.ac.kr/Article/E0067021"),
    "ENC-HS": ("한국민족문화대백과사전", "홍살문", "https://encykorea.aks.ac.kr/Article/E0064134"),
    "ENC-JJ": ("한국민족문화대백과사전", "정자각", "https://encykorea.aks.ac.kr/Article/E0071932"),
    "SIL-1396": ("국사편찬위원회 조선왕조실록", "태조실록 태조 5년 8월 13일", "https://sillok.history.go.kr/id/kaa_10508013_001"),
    "SIL-1410": ("국사편찬위원회 조선왕조실록", "태종실록 태종 10년 8월 8일", "https://sillok.history.go.kr/id/kca_11008008_001"),
    "SIL-1669": ("국사편찬위원회 조선왕조실록", "현종개수실록 현종 10년 10월 1일", "https://sillok.history.go.kr/id/krb_11010001_001"),
    "ROYAL": ("국가유산청 궁능유적본부", "조선왕릉 공간·건축물·석물 학술자료", "https://royal.khs.go.kr/ROYAL/contents/R308050000.do?grpCode=acm&pageType=academic_info5"),
    "KHS-TOMBS": ("국가유산청", "조선왕릉", "https://www.heritage.go.kr/html/heritage/heritage_play21.html"),
    "KHS-2025": ("국가유산청 궁능유적본부", "조선왕릉 제향 보도자료(2025-01-10)", "https://www.khs.go.kr/newsBbz/selectNewsBbzView.do?newsItemId=155705230&sectionId=b_sec_1&mn=NS_01_02_01"),
    "SB-DONG": ("성북구청", "동명유래 정릉동", "https://www.sb.go.kr/www/contents.do?key=5964"),
    "SB-STONE": ("성북마을아카이브", "정릉 석물", "https://archive.sb.go.kr/story/1797"),
}

# (번호, 파일 이름, 분류, 제목, 한 줄 설명, 배경음, 효과음 계획, 출처)
# 효과음 계획: ("start", 이름) = 시작 직후 / (k, 이름) = k번째 문단 경계(문단 k와 k+1 사이의 쉼)
TOPICS = [
    (1, "jn_topic_01_queen", "인물", "신덕왕후, 조선의 첫 왕비",
     "조선 첫 왕비가 된 신덕왕후 강씨의 삶을 따라가요.", "bgm_queen",
     [("start", "palace_tone"), (4, "wind"), (6, "leaves")], ["ENC-S", "KHS", "SIL-1396", "ENC-WELL"]),
    (2, "jn_topic_02_strife", "사건", "왕자의 난과 정릉의 비극",
     "세자 책봉과 왕자의 난, 그 뒤 정릉에 찾아온 변화.", "bgm_strife",
     [("start", "low_drum"), (2, "low_drum")], ["KHS", "ENC-W1", "ENC-S", "SIL-1396"]),
    (3, "jn_topic_03_bridge", "흔적", "광통교에 남겨진 정릉의 흔적",
     "청계천 광통교 아래에 남은 옛 정릉의 돌 이야기.", "bgm_bridge",
     [("start", "footsteps"), (6, "footsteps")], ["KHS", "SIL-1410", "ENC-J"]),
    (4, "jn_topic_04_timeline", "역사", "600년의 시간을 건너온 정릉",
     "도성 안에서 산기슭으로, 다시 왕비의 능이 되기까지.", "bgm_timeline",
     [("start", "palace_tone"), (4, "palace_tone")], ["ENC-J", "ENC-S", "SIL-1669", "ENC-JUNG", "SB-DONG", "KHS"]),
    (5, "jn_topic_05_architecture", "건축", "왕릉 속에 숨겨진 건축 이야기",
     "홍살문부터 석물까지, 왕릉 구조물의 쓰임을 살펴봐요.", "bgm_architecture",
     [("start", "footsteps"), (2, "footsteps"), (5, "wind")], ["ROYAL", "ENC-HS", "ENC-JJ", "ENC-J", "KHS", "SB-STONE"]),
    (6, "jn_topic_06_landscape", "풍경", "정릉의 숲과 왕릉의 풍경",
     "왕릉의 공간 구성과 걸으며 바라보는 정릉의 풍경.", "bgm_landscape",
     [("start", "birds"), (3, "leaves"), (6, "birds")], ["KHS", "KHS-TOMBS", "ROYAL", "ENC-J", "KHS-2025"]),
]

CHARS_PER_SEC = 5.0  # 생성된 1~4편 평균(공백·문장부호 제외 글자 기준)


def main():
    out = []
    for order, name, category, title, desc, bgm, sfx_plan, sources in TOPICS:
        script = "narration/topics/%s.txt" % name
        audio = "narration/topics/%s.wav" % name
        map_path = os.path.join(MAPS, name + ".json")
        has_audio = os.path.isfile(os.path.join(ASSETS, audio)) and os.path.isfile(map_path)
        cues, speech = [], []
        if has_audio:
            m = json.load(open(map_path, encoding="utf-8"))
            duration = m["durationMs"]
            speech = m["speech"]
            breaks = m["paragraphBreaks"]
            for at, sfx in sfx_plan:
                if at == "start":
                    cues.append({"atMs": 100, "sfx": sfx})
                elif at - 1 < len(breaks):
                    cues.append({"atMs": breaks[at - 1][0] + 120, "sfx": sfx})
        else:
            text = open(os.path.join(ASSETS, script), encoding="utf-8").read()
            chars = len(re.sub(r"[^0-9A-Za-z가-힣]", "", text))
            duration = int((chars / CHARS_PER_SEC + 1.5) * 1000)
        out.append({
            "narrationId": name.rsplit("_", 1)[0],
            "siteId": "JEONGNEUNG",
            "displayOrder": order,
            "category": category,
            "title": title,
            "description": desc,
            "scriptAsset": script,
            "audioAsset": audio if has_audio else None,
            "audioUrl": None,
            "durationMs": duration,
            "voice": "OpenAI TTS gpt-4o-mini-tts-2025-12-15 · coral(신덕왕후 연출 목소리)" if has_audio else None,
            "bgmAsset": "narration/bgm/%s.wav" % bgm,
            "sfxCues": cues,
            "speech": speech,
            "sourceReferences": [{"publisher": SRC[s][0], "title": SRC[s][1], "url": SRC[s][2]} for s in sources],
        })
        print("%d %-28s audio=%s %5.1fs cues=%s" % (order, name, has_audio, duration / 1000,
                                                    [(c["sfx"], round(c["atMs"] / 1000, 1)) for c in cues]))
    doc = {
        "version": 1,
        "note": "해설은 공개 자료 기반 OpenAI TTS coral 합성 음성. 배경음악·효과음은 synth_sound.py로 직접 합성한 연출 음향(당시 실제 소리 아님).",
        "narrations": out,
    }
    with open(os.path.join(ASSETS, "narration", "topics", "catalog.json"), "w", encoding="utf-8") as f:
        json.dump(doc, f, ensure_ascii=False, separators=(",", ":"))


if __name__ == "__main__":
    main()
