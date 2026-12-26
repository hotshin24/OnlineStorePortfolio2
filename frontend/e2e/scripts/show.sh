#!/bin/bash
# AI 시연 화면을 브라우저에서 직접 보기 (11번). 테스트 모델이라 유료 호출이 없고, 전용 컨테이너 shop-l2와 포트 3327·8199·3199·5199만 쓴다
# show.sh up     DB, 서버, 두 앱을 띄우고 시연 자료를 만든다. 끝나면 주소와 붙여 넣을 글이 나온다
# show.sh open   로그인된 브라우저 창 둘(회의실, 쇼핑몰)
# show.sh down   이 명령이 띄운 것만 끈다
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"; E="$DIR/.."; IMAGES="${SHOP_DEMO_IMAGE_SOURCE:-/Volumes/Extreme SSD/fastcampus/jw-anderson/images}"
THUMBS="${SHOW_THUMBS:-/Volumes/Extreme SSD/fastcampus/OnlineStorePortfolio2/db/demo/thumbs}"
export SHOP_AI_FAKE_SCRIPT="$E/.logs/show-script.json"
wait_url() { for _ in $(seq 1 300); do curl -s -o /dev/null "$1" && return 0; sleep 2; done; echo "$1 이 열리지 않습니다. 기록: $E/.logs/$2.log" >&2; exit 1; }
stop_apps() {   # up이 남긴 pid가 있을 때만, 그 앱의 포트를 듣는 프로그램을 끈다
  for x in customer:3199 admin:5199; do f="$E/.logs/${x%%:*}.pid"; [ -f "$f" ] || continue
    for p in $(cat "$f") $(lsof -nP -t -iTCP:"${x##*:}" -sTCP:LISTEN 2>/dev/null); do kill "$p" 2>/dev/null; done; rm -f "$f"; done
}
case "${1:-}" in
  up)
    for p in 3327 8199 3199 5199; do lsof -nP -t -iTCP:$p -sTCP:LISTEN >/dev/null 2>&1 && { echo "포트 $p을 다른 프로그램이 쓰고 있습니다. 끄지 않고 멈춥니다" >&2; exit 1; }; done
    mkdir -p "$E/.logs"; cp "$DIR/fake-l2.json" "$SHOP_AI_FAKE_SCRIPT"
    # 상품 사진: 시안 폴더와 썸네일이 있으면 진짜, 없으면 회색 칸
    [ -d "$IMAGES" ] && export SHOP_DEMO_IMAGE_SOURCE="$IMAGES"
    [ -d "$THUMBS" ] && [ ! -e "$E/../../db/demo/thumbs" ] && ln -s "$THUMBS" "$E/../../db/demo/thumbs"
    bash "$DIR/l2.sh" up || exit 1
    export BACKEND_URL=http://127.0.0.1:8199 NEXT_PUBLIC_AI_ASSISTANT=on NEXT_PUBLIC_AI_VOICE=on NEXT_PUBLIC_AI_SIZE=on NEXT_PUBLIC_AI_STUDIO=find=demo,size=demo,style=demo,photo=demo,voice=demo SITE_ENV=test SITE_URL=http://127.0.0.1:3199 NEXT_DIST_DIR=.next-show
    (cd "$E/../customer" && npm run build && exec npx next start -p 3199 -H 127.0.0.1) >"$E/.logs/customer.log" 2>&1 & echo $! >"$E/.logs/customer.pid"
    (cd "$E/../admin" && npx vite build --outDir dist-show --emptyOutDir && exec npx vite preview --outDir dist-show --port 5199 --strictPort --host 127.0.0.1) >"$E/.logs/admin.log" 2>&1 & echo $! >"$E/.logs/admin.pid"
    wait_url http://127.0.0.1:3199 customer; wait_url http://127.0.0.1:5199 admin
    CI= L2_FILES=show-ai-l2 bash "$DIR/l2.sh" test SHOW --project=admin-chromium --reporter=line || exit 1
    echo; cat "$E/.logs/show.txt"; echo; echo "창 열기: bash $DIR/show.sh open   끄기: bash $DIR/show.sh down" ;;
  open)
    cd "$E"
    npx playwright open --viewport-size=1920,1080 --load-storage=.auth/admin.json http://127.0.0.1:5199/ai/meeting &
    npx playwright open --viewport-size=1920,1080 --load-storage=.auth/show-customer.json http://127.0.0.1:3199 & wait ;;
  down) stop_apps; bash "$DIR/l2.sh" down; [ -L "$E/../../db/demo/thumbs" ] && rm "$E/../../db/demo/thumbs"; rm -rf "$E/../customer/.next-show" "$E/../admin/dist-show" ;;
  *) echo "사용: show.sh up|open|down" >&2; exit 2 ;;
esac
