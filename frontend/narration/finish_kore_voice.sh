#!/bin/bash
# 주제별 1~6편을 신덕왕후 1인칭 대본(narration/first_person) + 신덕왕후 목소리(Kore)로 바꾸는 마무리 스크립트 (WSL에서 실행).
# - frontend/build/narration_kore_1p/raw 에 없는 편만 새로 만든다(TTS 하루 한도 아끼기). 여러 날에 나눠 실행해도 된다.
# - 6편까지 모두 준비되어야만 앱 assets(대본·음성)를 바꾼다(목소리·화자가 섞인 상태로 두지 않기 위해).
# 사용: bash frontend/narration/finish_kore_voice.sh
set -e
cd "$(dirname "$0")/.."
source ~/.profile >/dev/null 2>&1 || true
T=app/src/main/assets/narration/topics
S=narration/first_person
D=build/narration_kore_1p
mkdir -p $D/raw $D/processed
TOPICS="jn_topic_01_queen jn_topic_02_strife jn_topic_03_bridge jn_topic_04_timeline jn_topic_05_architecture jn_topic_06_landscape"

for b in $TOPICS; do
  if [ ! -s $D/raw/$b.wav ]; then
    if ! python3 narration/make_narration_audio.py --script $S/$b.txt --output $D/raw/$b.wav --voice Kore; then
      rm -f $D/raw/$b.wav
      echo "생성 실패: $b (한도 초과일 수 있음). 앱 파일은 바꾸지 않았습니다. 나중에 다시 실행하세요."
      exit 1
    fi
    sleep 20
  fi
done
for b in $TOPICS; do
  if [ ! -s $D/processed/$b.wav ]; then
    python3 narration/process_voice.py --input $D/raw/$b.wav --script $S/$b.txt \
      --output $D/processed/$b.wav --map $D/processed/$b.json --lead-ms 1500
  fi
done
for b in $TOPICS; do
  cp $S/$b.txt $T/$b.txt
  cp $D/processed/$b.wav $T/$b.wav
  cp $D/processed/$b.json narration/topic_maps/$b.json
done
sed -i 's/gemini-3.8-flash-tts · Charon/gemini-3.8-flash-tts · Kore(신덕왕후 목소리)/' narration/build_topic_catalog.py
python3 narration/build_topic_catalog.py
echo "완료: 1~6편이 신덕왕후 1인칭 대본 + Kore 목소리로 바뀌었습니다. 받아쓰기 검수와 앱 재생 확인을 해 주세요."
