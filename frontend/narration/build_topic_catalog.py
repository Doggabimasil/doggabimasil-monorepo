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
    # 심우장(만해 한용운). 사실 대조표: frontend/docs/simwoojang-sources.md
    "SJ-ENC": ("한국민족문화대백과사전", "만해 한용운 심우장", "https://encykorea.aks.ac.kr/Article/E0017767"),
    "SJ-PERSON": ("한국민족문화대백과사전", "한용운", "https://encykorea.aks.ac.kr/Article/E0061853"),
    "SJ-POEM": ("한국민족문화대백과사전", "님의 침묵", "https://encykorea.aks.ac.kr/Article/E0013398"),
    "SJ-KHS": ("국가유산청 국가유산포털", "만해 한용운 심우장", "https://www.heritage.go.kr/heri/cul/culSelectDetail.do?ccbaKdcd=13&ccbaAsno=05500000&ccbaCtcd=11"),
    # 의릉(경종·선의왕후). 사실 대조표: frontend/docs/uireung-sources.md
    "UR-ENC": ("한국민족문화대백과사전", "의릉(懿陵)", "https://encykorea.aks.ac.kr/Article/E0043200"),
    "UR-NRICH": ("국립문화유산연구원 국가유산 지식이음", "의릉", "https://portal.nrich.go.kr/kor/royalTombView.do?menuIdx=&royal_idx=30"),
    "UR-KING": ("한국민족문화대백과사전", "경종", "https://encykorea.aks.ac.kr/Article/E0002808"),
    "UR-QUEEN": ("한국민족문화대백과사전", "선의왕후", "https://encykorea.aks.ac.kr/Article/E0028886"),
    "UR-SINIM": ("한국민족문화대백과사전", "신임사화", "https://encykorea.aks.ac.kr/Article/E0033313"),
    "UR-MEDIA": ("서울시 미디어허브(시민기자 기고)", "의릉, 비밀의 숲 거닐며 현대사를 만나다", "https://mediahub.seoul.go.kr/archives/2002023"),
    "SJ-PRESS": ("아주경제(문화재청 사적 지정 예고 보도)", "만해 한용운 심우장 사적 지정 예고", "https://www.ajunews.com/view/20190212101242130"),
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

# 심우장 해설. 목소리는 서버 doggabi.voice.personas.simujang(onyx)·instructions.simujang과 같다.
SIMWOOJANG_TOPICS = [
    (1, "sj_topic_01_life", "인물", "만해 한용운, 시대에 맞선 사람",
     "홍성에서 태어나 승려·독립운동가·시인이 되기까지.", "sj_bgm_life",
     [(1, "footsteps"), (4, "brush")], ["SJ-PERSON"]),
    (2, "sj_topic_02_north", "건축", "심우장, 남향을 거부한 집",
     "북향에 얽힌 전해지는 이야기와 집의 짜임.", "sj_bgm_north",
     [("start", "wind"), (3, "door"), (4, "floor_steps")], ["SJ-ENC", "SJ-PRESS", "SJ-KHS"]),
    (3, "sj_topic_03_march", "사건", "독립을 향한 외침, 3·1운동과 만해",
     "민족 대표 33인, 옥살이, 그리고 신간회.", "sj_bgm_march",
     [("start", "low_drum"), (3, "door")], ["SJ-PERSON"]),
    (4, "sj_topic_04_poetry", "문학", "시와 글에 담긴 만해의 정신",
     "『님의 침묵』의 구조와 님의 의미, 그리고 소설.", "sj_bgm_poetry",
     [("start", "paper"), (4, "brush")], ["SJ-POEM", "SJ-PERSON"]),
    (5, "sj_topic_05_lastyears", "생활", "심우장에서 보낸 마지막 시간",
     "1933년부터 1944년까지, 이 집에서의 날들.", "sj_bgm_last",
     [("start", "floor_steps"), (1, "brush"), (5, "wind")], ["SJ-PERSON", "SJ-ENC"]),
    (6, "sj_topic_06_legacy", "유산", "오늘날까지 이어지는 만해의 유산",
     "훈장, 불교 개혁, 문학, 그리고 남겨진 집.", "sj_bgm_legacy",
     [("start", "birds"), (5, "leaves")], ["SJ-PERSON", "SJ-POEM", "SJ-KHS", "SJ-ENC"]),
]

# 의릉 해설. 목소리는 서버 doggabi.voice.personas.uireung(cedar)·instructions.uireung과 같다.
# 배경음은 같은 조선 왕릉인 정릉 주제 배경음을 다시 쓴다(새 음원 파일을 늘리지 않음).
UIREUNG_TOPICS = [
    (1, "ur_topic_01_king", "인물", "경종, 서른 해를 기다린 임금",
     "세 살에 세자가 되어 서른 해 만에 왕위에 오르기까지.", "bgm_queen",
     [("start", "palace_tone"), (5, "wind")], ["UR-KING"]),
    (2, "ur_topic_02_succession", "사건", "세제 책봉과 신임사화",
     "후사가 없던 임금, 아우 연잉군, 그리고 두 해의 옥사.", "bgm_strife",
     [("start", "low_drum"), (3, "low_drum")], ["UR-KING", "UR-SINIM"]),
    (3, "ur_topic_03_tombs", "건축", "한 언덕, 위아래 두 봉분",
     "동원상하릉은 어떻게, 왜 이런 모습이 되었을까.", "bgm_architecture",
     [("start", "footsteps"), (4, "wind")], ["UR-ENC", "UR-NRICH"]),
    (4, "ur_topic_04_stones", "석물", "의릉의 돌들이 들려주는 것",
     "병풍석 없는 난간석, 한쪽에만 있는 곡장, 표범가죽 무석인.", "bgm_timeline",
     [("start", "footsteps"), (5, "palace_tone")], ["UR-NRICH", "UR-ENC"]),
    (5, "ur_topic_05_modern", "역사", "닫혀 있던 숲, 다시 열린 왕릉",
     "중앙정보부가 있던 시절과 능역을 되살리기까지.", "bgm_bridge",
     [("start", "wind"), (3, "footsteps")], ["UR-ENC", "UR-MEDIA"]),
    (6, "ur_topic_06_queen", "인물", "선의왕후, 곁에 묻히기를 바란 왕비",
     "언덕 아래쪽 봉분에 잠든 왕비의 이야기.", "bgm_landscape",
     [("start", "birds"), (4, "leaves")], ["UR-QUEEN", "UR-ENC"]),
]

# 기본 해설 배경음·효과음(앱 BasicAmbience가 음원 옆 *.ambience.json으로 읽는다).
# (음원, 말소리 지도, 배경음, 효과음 계획). 지도가 없는 항목은 이미 만든 파일을 그대로 둔다.
BASIC = [
    # 정릉은 한옥풍 배경음만 깐다(효과음 없음, 2026-11-18 사극체 재녹음 때 말소리 지도를 새로 만듦).
    ("narration/jeongneung_01.wav", "jeongneung_01", "bgm_hanok", []),
    ("narration/simwoojang_01.wav", "simwoojang_01", "sj_bgm_basic",
     [("start", "birds"), (4, "door"), (5, "wind"), (6, "brush")]),
    ("narration/uireung_01.wav", "uireung_01", "bgm_landscape",
     [("start", "birds"), (3, "palace_tone"), (6, "wind")]),
]

SITES = [
    ("JEONGNEUNG", TOPICS, "OpenAI TTS gpt-4o-mini-tts-2025-12-15 · coral(신덕왕후 연출 목소리)"),
    ("SIMWOOJANG", SIMWOOJANG_TOPICS, "OpenAI TTS gpt-4o-mini-tts-2025-12-15 · onyx(만해 한용운 연출 목소리, 실제 녹음 아님)"),
    ("UIREUNG", UIREUNG_TOPICS, "OpenAI TTS gpt-4o-mini-tts-2025-12-15 · cedar(경종 연출 목소리, 실제 녹음 아님)"),
]

CHARS_PER_SEC = 5.0  # 생성된 1~4편 평균(공백·문장부호 제외 글자 기준)


def main():
    out = []
    for site_id, topics, voice in SITES:
        build_site(out, site_id, topics, voice)
    for audio, map_name, bgm, sfx_plan in BASIC:
        map_path = os.path.join(MAPS, map_name + ".json")
        if not os.path.isfile(map_path) or not os.path.isfile(os.path.join(ASSETS, audio)):
            continue
        m = json.load(open(map_path, encoding="utf-8"))
        ambience = {"bgmAsset": "narration/bgm/%s.wav" % bgm, "durationMs": m["durationMs"],
                    "sfxCues": cues_for(sfx_plan, m["paragraphBreaks"]), "speech": m["speech"]}
        with open(os.path.join(ASSETS, audio[:-4] + ".ambience.json"), "w", encoding="utf-8") as f:
            json.dump(ambience, f, separators=(",", ":"))
        print("basic %-22s %5.1fs cues=%s" % (audio, m["durationMs"] / 1000, ambience["sfxCues"]))
    doc = {
        "version": 1,
        "note": "해설은 공개 자료 기반 OpenAI TTS 합성 음성(정릉 coral, 심우장 onyx, 의릉 cedar). 실제 인물의 녹음·복원 음성이 아니다. 배경음악·효과음은 synth_sound.py로 직접 합성한 연출 음향(당시 실제 소리 아님).",
        "narrations": out,
    }
    with open(os.path.join(ASSETS, "narration", "topics", "catalog.json"), "w", encoding="utf-8") as f:
        json.dump(doc, f, ensure_ascii=False, separators=(",", ":"))


def cues_for(sfx_plan, breaks):
    """("start", 이름) = 시작 직후, (k, 이름) = k번째 문단 경계(문단 k와 k+1 사이의 쉼)."""
    cues = []
    for at, sfx in sfx_plan:
        if at == "start":
            cues.append({"atMs": 100, "sfx": sfx})
        elif at - 1 < len(breaks):
            cues.append({"atMs": breaks[at - 1][0] + 120, "sfx": sfx})
    return cues


def build_site(out, site_id, topics, voice):
    for order, name, category, title, desc, bgm, sfx_plan, sources in topics:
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
            cues = cues_for(sfx_plan, breaks)
        else:
            text = open(os.path.join(ASSETS, script), encoding="utf-8").read()
            chars = len(re.sub(r"[^0-9A-Za-z가-힣]", "", text))
            duration = int((chars / CHARS_PER_SEC + 1.5) * 1000)
        out.append({
            "narrationId": name.rsplit("_", 1)[0],
            "siteId": site_id,
            "displayOrder": order,
            "category": category,
            "title": title,
            "description": desc,
            "scriptAsset": script,
            "audioAsset": audio if has_audio else None,
            "audioUrl": None,
            "durationMs": duration,
            "voice": voice if has_audio else None,
            "bgmAsset": "narration/bgm/%s.wav" % bgm,
            "sfxCues": cues,
            "speech": speech,
            "sourceReferences": [{"publisher": SRC[s][0], "title": SRC[s][1], "url": SRC[s][2]} for s in sources],
        })
        print("%d %-28s audio=%s %5.1fs cues=%s" % (order, name, has_audio, duration / 1000,
                                                    [(c["sfx"], round(c["atMs"] / 1000, 1)) for c in cues]))


if __name__ == "__main__":
    main()
