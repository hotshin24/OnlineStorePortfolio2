#!/bin/bash
# 실제 모델로 해 보는 회의 자리 (13번). DB와 화면은 show-hacds.sh가 띄운 것(shop-l2, 5199)을 그대로 쓰고 서버만 바꾼다.
#   real-seat.sh ready            준비를 확인하고 실행 파일을 짓는다. 돈 0원
#   real-seat.sh on               실제 모델로 바꾼다. 사용자가 직접 실행한다. 물으면 "네"라고 써야 켜진다
#   real-seat.sh on --rehearsal   같은 차례를 가짜 업체로. 밖으로 나가지 않고 돈 0원
#   real-seat.sh off              실제 모델을 끄고 가짜 모델로 되돌린다
#   real-seat.sh times            말한 끝부터 소리 끝까지의 시각 (글은 없음)
# 키는 열쇠고리의 monowave-paid-test에서 읽어 서버에만 넘긴다. 화면, 기록, 파일에 적지 않는다. 다른 이름의 키는 쓰지 않는다
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"; E="$DIR/.."; R="$(cd "$E/../.." && pwd)"; L="$E/.logs"; NAME="${SEAT_NAME:-오후}"; KEY_NAME=monowave-paid-test
GATE="$R/tools/ai_vc/paid2_gate.mjs"; HTML="$E/../admin/dist-show/index.html"; JAR="$L/seat.jar"; export VC_DATA="${VC_DATA:-$HOME/OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc}"
export E2E_DB_CONTAINER=shop-l2 E2E_DB_PORT=3327 E2E_BACKEND_PORT=8199 E2E_CUSTOMER_PORT=3199 E2E_ADMIN_PORT=5199
. "$DIR/env.sh"; set +u
bye() { echo "켜지 않았습니다: $1" >&2; exit 1; }
listen() { lsof -nP -t -iTCP:"$1" -sTCP:LISTEN 2>/dev/null; }
stop_port() { local p; for p in $(listen "$1"); do kill "$p" 2>/dev/null; done; for _ in $(seq 1 40); do [ -z "$(listen "$1")" ] && return 0; sleep 0.5; done; return 1; }
# 서버를 띄운다. 키는 이 함수의 환경에서 자바 하나에만 간다
serve() { # <방식> [키]
  ( cd "$R/backend"; export SHOP_AI_APPLICATION_VERSION="$(git -C "$R" rev-parse --short HEAD)" SHOP_AI_ENVIRONMENT_NM=shop-l2
    if [ "$1" = ANTHROPIC ]; then unset SHOP_AI_FAKE_SCRIPT; export SHOP_AI_MODEL_MODE=ANTHROPIC SHOP_AI_PAID_ENABLED=true SHOP_AI_BASE_URL=http://127.0.0.1:8398 SHOP_AI_ANTHROPIC_API_KEY="$2" SHOP_AI_HIDDEN_CHATS=OPERATIONS_ASSISTANT,SALES_ANALYST,DAILY_CHECK_EXPLAINER,BUSINESS_SIMULATOR,PRODUCT_DRAFT,PRICE_REVIEW,AD_LABEL_REVIEW SHOP_AI_LIMIT_NOTICE="이 시험의 한도에 닿아 멈췄습니다."
    else unset SHOP_AI_ANTHROPIC_API_KEY SHOP_AI_PAID_ENABLED; export SHOP_AI_MODEL_MODE=FAKE SHOP_AI_FAKE_SCRIPT="$L/show-script.json"; fi
    exec nohup "$(cat "$L/seat.java")" -Xmx768m -jar "$JAR" --server.port=8199 --shop.batch.scheduling.enabled=false >"$L/seat-server.log" 2>&1 ) &
  for _ in $(seq 1 120); do curl -s -o /dev/null -m 2 http://127.0.0.1:8199/ && return 0; sleep 1; done; return 1; }
agents() { (cd "$E" && CI= SEAT_VENDOR="$1" AI_L2=HACDSREAL npx playwright test hacds-voice-l2 -c show.config.ts --project=admin-chromium --reporter=line >"$L/seat-agents.log" 2>&1); }
page() { python3 - "$HTML" "$1" "$DIR/seat-page.js" <<'P'
import os, re, sys
p, kind, js = sys.argv[1:]; keep = p + ".fake"
if not os.path.exists(keep): open(keep, "w", encoding="utf-8").write(open(p, encoding="utf-8").read())
t = open(keep, encoding="utf-8").read()
if kind != "off":
    t, n = re.subn(r'<div role="note" style="([^"]*)">.*?</div>', lambda m: f'<div role="note" id="seat-bar" data-kind="{kind}" style="{m[1]}">{kind}</div>', t, count=1); assert n == 1 and t.count("<head>") == 1
    if kind.startswith("실제"): t = t.replace("background:#a64b00", "background:#0b6b3a", 1)
    t = t.replace("<head>", "<head><script>" + open(js, encoding="utf-8").read() + "</script>", 1)
open(p, "w", encoding="utf-8").write(t)
if kind == "off": os.remove(keep)
P
}
back() { stop_port 8199; for p in 8398 8397 5197; do [ -f "$L/seat.pids" ] && stop_port $p; done; rm -f "$L/seat.pids"; [ -f "$HTML.fake" ] && page off; serve FAKE && agents FAKE; }
case "${1:-}" in
  ready)
    [ -f "$E/.logs/show-hacds.mine" ] || bye "먼저 show-hacds.sh up으로 자리를 띄워야 합니다"
    [ -f "$GATE" ] || bye "7번의 문(paid2_gate.mjs)이 이 폴더에 없습니다"
    P=$(listen 8199 | head -1); [ -n "$P" ] || bye "서버(8199)가 없습니다"; ps -o command= -p "$P" | cut -d' ' -f1 >"$L/seat.java"
    (cd "$R/backend" && nice -n 10 bash ./gradlew -q --no-daemon bootJar) || bye "실행 파일을 짓지 못했습니다"
    cp "$(ls "$R"/backend/build/libs/*.jar | grep -v plain | head -1)" "$JAR" && echo "준비됨: $(git -C "$R" rev-parse --short HEAD)" ;;
  on)
    REH=; [ "${2:-}" = --rehearsal ] && REH=1
    [ -f "$JAR" ] && [ -f "$HTML" ] && [ -n "$(listen 5199)" ] || bye "준비가 끝나지 않았습니다 (real-seat.sh ready)"
    for p in 8398 8397 5197; do [ -z "$(listen $p)" ] || bye "$p 자리를 다른 프로그램이 쓰고 있습니다"; done
    if [ -n "$REH" ]; then export VC_DATA="$L/rehearsal-vc"; mkdir -p "$VC_DATA/out"; printf '유료2-자리 %s 0.10 8 96\n' "$NAME" >"$VC_DATA/PAID_OK"; KEY=rehearsal-not-a-key; KIND="연습 · 가짜 업체"
    else
      [ -t 0 ] || bye "이 명령은 사용자가 터미널에서 직접 실행해야 합니다"
      security find-generic-password -s "$KEY_NAME" >/dev/null 2>&1 || bye "열쇠고리에 $KEY_NAME 이름의 키가 없습니다"
      grep -qxE "유료2 claude-haiku-5-5 0\.40" "$VC_DATA/PAID_OK" 2>/dev/null || bye "허가 줄(유료2)이 없습니다. 1번에 알려 주세요"
      grep -qE "^유료2-자리 $NAME " "$VC_DATA/PAID_OK" 2>/dev/null || bye "허가 줄(유료2-자리 $NAME)이 없습니다. 1번에 알려 주세요"
      grep -E "^유료2-자리 $NAME " "$VC_DATA/PAID_OK" | awk '{print "실제 AI를 켭니다. 돈이 나갑니다: 최대 $" $3 ", 질문 " $4 "번까지."}'; printf '켜려면 네 라고 쓰고 Enter: '; read -r A; [ "$A" = 네 ] || bye "\"네\"가 아니어서 그만두었습니다"
      KEY="$(security find-generic-password -s "$KEY_NAME" -w 2>/dev/null)"; [ -n "$KEY" ] || bye "열쇠고리에서 키를 읽지 못했습니다"; KIND="실제 AI"
    fi
    touch "$L/seat.pids"; MODE=real; [ -n "$REH" ] && MODE="stub ok-1"
    nohup node "$GATE" $MODE --seat "$NAME" >"$L/seat-gate.log" 2>&1 &
    nohup node "$DIR/seat-side.mjs" "$L/seat-times.jsonl" >"$L/seat-side.log" 2>&1 &
    for _ in $(seq 1 20); do curl -s -m 1 http://127.0.0.1:8398/health | grep -q '"seat"' && break; sleep 0.5; done
    curl -s -m 1 http://127.0.0.1:8398/health | grep -q '"seat"' || { tail -2 "$L/seat-gate.log"; back; bye "문이 열리지 않아 가짜 모델로 되돌렸습니다"; }
    stop_port 8199; serve ANTHROPIC "$KEY"; OK=$?; unset KEY
    [ $OK = 0 ] && agents ANTHROPIC && page "$KIND" || { grep -E "IllegalState|Caused by" "$L/seat-server.log" | head -2 | cut -c1-200; back; bye "서버를 바꾸지 못해 가짜 모델로 되돌렸습니다"; }
    echo "$KIND 켜짐. Chrome에서 http://127.0.0.1:5199/ai/meeting 을 새로고침하세요. 끝나면: bash $DIR/real-seat.sh off" ;;
  off) back && echo "실제 AI를 껐습니다. 지금은 가짜 모델입니다. 화면을 새로고침하세요" ;;
  times) python3 - "$L/seat-times.jsonl" <<'P'
import json, sys, time
r = [json.loads(x) for x in open(sys.argv[1], encoding="utf-8")]; prev = None
for x in r:
    print(time.strftime("%H:%M:%S", time.localtime(x["at"] / 1000)), f"{(x['at'] - prev) / 1000:6.1f}초" if prev and x["name"] != "말하기 누름" else "   ----", x["name"]); prev = x["at"]
P
    ;;
  *) echo "사용: real-seat.sh ready|on [--rehearsal]|off|times" >&2; exit 2 ;;
esac
