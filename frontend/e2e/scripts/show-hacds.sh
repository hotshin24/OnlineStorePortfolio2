#!/bin/bash
# 실제 마이크로 HACDS 회의를 처음부터 끝까지 해 보는 자리 (13번). 서버와 DB는 실제, 모델은 가짜라 유료 호출이 없다.
# 전용 컨테이너 shop-l2와 포트 3327·8199·5199만 쓴다. 쇼핑몰 앱은 띄우지 않는다.
#   show-hacds.sh up     DB, 서버, 관리자 앱을 띄우고 시연 자료를 만든다
#   show-hacds.sh mem    지금 쓰는 메모리
#   show-hacds.sh down   이 명령이 띄운 것만 끈다
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"; E="$DIR/.."; T="${SHOW_THUMBS:-/Volumes/Extreme SSD/fastcampus/OnlineStorePortfolio2/db/demo/thumbs}"; I="${SHOP_DEMO_IMAGE_SOURCE:-/Volumes/Extreme SSD/fastcampus/jw-anderson/images}"
export SHOP_AI_FAKE_SCRIPT="$E/.logs/show-script.json"
MINE="$E/.logs/show-hacds.mine"   # 이 명령이 띄웠다는 표. 없으면 아무것도 끄지 않는다
admin_pid() { lsof -nP -t -iTCP:5199 -sTCP:LISTEN 2>/dev/null; }
# 화면 맨 위에 늘 보이는 띠. 앱의 코드는 바꾸지 않고 이 자리에서 만든 파일에만 넣는다
note() { python3 - "$1" <<'P'
import sys
p=sys.argv[1]; t=open(p,encoding='utf-8').read(); assert t.count('<body>')==1
open(p,'w',encoding='utf-8').write(t.replace('<body>','<body style="padding-top:32px"><div role="note" style="position:fixed;top:0;left:0;right:0;z-index:2147483647;height:32px;line-height:32px;text-align:center;font:600 16px/32px sans-serif;color:#fff;background:#a64b00;pointer-events:none">가짜 AI를 쓴 시연 · 질문의 뜻을 알아듣지 못하고 정해 둔 상품으로 답합니다 · 자료는 시험용 DB</div>'))
P
}
case "${1:-}" in
  up)
    for p in 3327 8199 5199; do lsof -nP -t -iTCP:$p -sTCP:LISTEN >/dev/null 2>&1 && { echo "포트 $p을 다른 프로그램이 쓰고 있습니다. 끄지 않고 멈춥니다" >&2; exit 1; }; done
    [ -f "$E/../../db/conf/my.cnf" ] && [ -d "$E/../../db/callback" ] || { echo "db/conf/my.cnf나 db/callback이 없습니다 (sparse 작업 트리면 git sparse-checkout add db)" >&2; exit 1; }
    docker info >/dev/null 2>&1 || { echo "Docker가 켜져 있지 않습니다" >&2; exit 1; }
    docker ps -a --format '{{.Names}}' | grep -qx "${SEAT_DB:-shop-l2}" && { echo "${SEAT_DB:-shop-l2} 컨테이너가 이미 있습니다. 다른 세션의 것일 수 있어 지우지 않고 멈춥니다" >&2; exit 1; }
    mkdir -p "$E/.logs"; touch "$MINE"; cp "$DIR/fake-l2.json" "$SHOP_AI_FAKE_SCRIPT"
    [ -d "$I" ] && export SHOP_DEMO_IMAGE_SOURCE="$I"
    [ -d "$T" ] && [ ! -e "$E/../../db/demo/thumbs" ] && ln -s "$T" "$E/../../db/demo/thumbs"
    export GRADLE_OPTS="-Dorg.gradle.jvmargs=-Xmx512m" JAVA_TOOL_OPTIONS="-Xmx768m"
    nice -n 10 bash "$DIR/l2.sh" up || exit 1
    unset JAVA_TOOL_OPTIONS
    export BACKEND_URL="http://[::1]:8199"   # 다른 세션의 가짜 서버가 127.0.0.1:8199를 따로 잡아도 우리 서버로 간다
    (cd "$E/../admin" && nice -n 10 npx vite build --outDir dist-show --emptyOutDir && note dist-show/index.html && exec npx vite preview --outDir dist-show --port 5199 --strictPort --host 127.0.0.1) >"$E/.logs/admin.log" 2>&1 & echo $! >"$E/.logs/admin.pid"
    for _ in $(seq 1 150); do curl -s -o /dev/null http://127.0.0.1:5199 && break; sleep 2; done
    CI= L2_FILES=hacds-voice-l2 bash "$DIR/l2.sh" test HACDSREADY -c show.config.ts --project=admin-chromium --reporter=line || exit 1
    echo; cat "$E/.logs/show-hacds.txt" ;;
  mem)
    docker stats --no-stream --format 'DB {{.MemUsage}}' "${SEAT_DB:-shop-l2}"; for x in 서버:8199 관리자앱:5199; do for p in $(lsof -nP -t -iTCP:"${x##*:}" -sTCP:LISTEN); do echo "${x%%:*} $(($(ps -o rss= -p "$p") / 1024))MB"; done; done ;;
  down)
    docker ps -a --format '{{.Names}}' | grep -qxE 'shop-ai-seat(-dry)?' && [ "$(docker port shop-ai-seat 2>/dev/null)$(docker port shop-ai-seat-dry 2>/dev/null)" ] && { echo "실제 모델 자리가 떠 있습니다. real-seat.sh off로 끄세요 (그 DB는 지우지 않습니다)" >&2; exit 1; }
    [ -f "$MINE" ] || { echo "이 명령이 띄운 것이 없습니다. 아무것도 끄지 않았습니다"; exit 0; }
    if [ -f "$E/.logs/admin.pid" ]; then kill $(cat "$E/.logs/admin.pid") $(admin_pid) 2>/dev/null; rm -f "$E/.logs/admin.pid"; fi
    bash "$DIR/l2.sh" down; [ -L "$E/../../db/demo/thumbs" ] && rm "$E/../../db/demo/thumbs"; rm -rf "$E/../admin/dist-show"; rm -f "$MINE"; echo "껐습니다" ;;
  *) echo "사용: show-hacds.sh up|mem|down" >&2; exit 2 ;;
esac
