#!/bin/bash
# 발표 예비 녹화와 사진: 시연 사이트(3001, 5173)를 맥북의 Chrome으로 따라 하며 남긴다.
# 사용: present.sh [흐름 번호 …]   예) present.sh        여섯 모두
#                                    present.sh 1 3    고객 주문과 AI STUDIO만
# 결과: ~/OnlineStorePortfolio2-data/발표예비/<날짜_때>/ (바탕화면은 iCloud로 올라가므로 쓰지 않음) (영상 .mp4(H.264, QuickTime이 인터넷 없이 틂), 사진 .png, 목록.txt). 저장소에는 올리지 않는다.
# 시연 자료가 늘어난다: 주문 두 건, 회원 하나, 배송지 하나, 출고 한 건, 관리자 2차 인증 번호 한 번.
set -euo pipefail
cd "$(dirname "$0")/.."
export PRESENT_OUT="${PRESENT_OUT:-$HOME/OnlineStorePortfolio2-data/발표예비/$(date +%m%d_%H%M)}"
export PRESENT_COMMIT="${PRESENT_COMMIT:-적지 않음}"   # 시연 사이트에 올라가 있는 커밋
mkdir -p "$PRESENT_OUT"
want=""; for n in "$@"; do want="$want|흐름 $n"; done
code=0; npx playwright test -c playwright.present.config.ts ${want:+--grep "${want#|}"} || code=$?   # 하나가 멈춰도 찍힌 것은 바꿔 남긴다
command -v ffmpeg >/dev/null || { echo "ffmpeg이 없어 WebM 그대로 둠: $PRESENT_OUT"; exit 1; }
for w in "$PRESENT_OUT"/*.webm; do
  [ -e "$w" ] || continue
  # 바뀐 것을 끝까지 읽어 본 뒤에만 원본을 지운다
  if ffmpeg -nostdin -v error -y -i "$w" -c:v libx264 -pix_fmt yuv420p -crf 18 -movflags +faststart "${w%.webm}.mp4" && ffmpeg -nostdin -v error -i "${w%.webm}.mp4" -f null -; then rm -f "$w"; else echo "바꾸지 못함: $w"; code=1; fi
done
rm -rf "$PRESENT_OUT/.pw"
echo "남긴 곳: $PRESENT_OUT"; ls "$PRESENT_OUT"
exit $code
