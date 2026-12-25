#!/bin/bash
# 발표 예비 녹화와 사진: 시연 사이트(3001, 5173)를 맥북의 Chrome으로 따라 하며 남긴다.
# 사용: present.sh [흐름 번호 …]   예) present.sh        여섯 모두
#                                    present.sh 1 3    고객 주문과 AI STUDIO만
# 결과: 바탕화면의 발표_예비녹화_<날짜_때>/ (영상 .webm, 사진 .png, 목록.txt). 저장소에는 올리지 않는다.
# 시연 자료가 늘어난다: 주문 두 건, 회원 하나, 배송지 하나, 출고 한 건, 관리자 2차 인증 번호 한 번.
set -euo pipefail
cd "$(dirname "$0")/.."
export PRESENT_OUT="${PRESENT_OUT:-$HOME/Desktop/발표_예비녹화_$(date +%m%d_%H%M)}"
export PRESENT_COMMIT="${PRESENT_COMMIT:-적지 않음}"   # 시연 사이트에 올라가 있는 커밋
mkdir -p "$PRESENT_OUT"
want=""; for n in "$@"; do want="$want|흐름 $n"; done
npx playwright test -c playwright.present.config.ts ${want:+--grep "${want#|}"}
rm -rf "$PRESENT_OUT/.pw"
echo "남긴 곳: $PRESENT_OUT"; ls "$PRESENT_OUT"
