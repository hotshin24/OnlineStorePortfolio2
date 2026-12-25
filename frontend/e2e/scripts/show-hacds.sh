#!/bin/bash
# 실제 마이크로 HACDS 회의를 처음부터 끝까지 해 보는 자리 (13번). 서버와 DB는 실제, 모델은 가짜라 유료 호출이 없다.
# 전용 컨테이너 shop-l2와 포트 3327·8199·5199만 쓴다. 쇼핑몰 앱은 띄우지 않는다.
#   show-hacds.sh up     DB, 서버, 관리자 앱을 띄우고 시연 자료를 만든다
#   show-hacds.sh mem    지금 쓰는 메모리
#   show-hacds.sh down   이 명령이 띄운 것만 끈다
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"; E="$DIR/.."; T="${SHOW_THUMBS:-/Volumes/Extreme SSD/fastcampus/OnlineStorePortfolio2/db/demo/thumbs}"; I="${SHOP_DEMO_IMAGE_SOURCE:-/Volumes/Extreme SSD/fastcampus/jw-anderson/images}"
export SHOP_AI_FAKE_SCRIPT="$E/.logs/show-script.json"
admin_pid() { lsof -nP -t -iTCP:5199 -sTCP:LISTEN 2>/dev/null; }
case "${1:-}" in
  up)
    for p in 3327 8199 5199; do lsof -nP -t -iTCP:$p -sTCP:LISTEN >/dev/null 2>&1 && { echo "포트 $p을 다른 프로그램이 쓰고 있습니다. 끄지 않고 멈춥니다" >&2; exit 1; }; done
    mkdir -p "$E/.logs"; cp "$DIR/fake-l2.json" "$SHOP_AI_FAKE_SCRIPT"
    [ -d "$I" ] && export SHOP_DEMO_IMAGE_SOURCE="$I"
    [ -d "$T" ] && [ ! -e "$E/../../db/demo/thumbs" ] && ln -s "$T" "$E/../../db/demo/thumbs"
    bash "$DIR/l2.sh" up || exit 1
    export BACKEND_URL=http://127.0.0.1:8199
    (cd "$E/../admin" && npx vite build --outDir dist-show --emptyOutDir && exec npx vite preview --outDir dist-show --port 5199 --strictPort --host 127.0.0.1) >"$E/.logs/admin.log" 2>&1 & echo $! >"$E/.logs/admin.pid"
    for _ in $(seq 1 150); do curl -s -o /dev/null http://127.0.0.1:5199 && break; sleep 2; done
    CI= L2_FILES=hacds-voice-l2 bash "$DIR/l2.sh" test HACDSREADY --project=admin-chromium --reporter=line || exit 1
    echo; cat "$E/.logs/show-hacds.txt" ;;
  mem)
    docker stats --no-stream --format 'DB {{.MemUsage}}' shop-l2; for x in 서버:8199 관리자앱:5199; do for p in $(lsof -nP -t -iTCP:"${x##*:}" -sTCP:LISTEN); do echo "${x%%:*} $(($(ps -o rss= -p "$p") / 1024))MB"; done; done ;;
  down)
    if [ -f "$E/.logs/admin.pid" ]; then kill $(cat "$E/.logs/admin.pid") $(admin_pid) 2>/dev/null; rm -f "$E/.logs/admin.pid"; fi
    bash "$DIR/l2.sh" down; [ -L "$E/../../db/demo/thumbs" ] && rm "$E/../../db/demo/thumbs"; rm -rf "$E/../admin/dist-show"; true ;;
  *) echo "사용: show-hacds.sh up|mem|down" >&2; exit 2 ;;
esac
