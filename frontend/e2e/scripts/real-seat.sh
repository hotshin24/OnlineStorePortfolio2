#!/bin/bash
# 실제 모델로 해 보는 회의 자리 (13번). DB는 이 자리만의 새 것(shop-ai-seat)이고 끝난 뒤 다시 쓰지 않는다. 지우지도 않는다.
#   real-seat.sh ready            새 DB, 서버(가짜 모델), 화면(5199)을 띄우고 실행 파일을 짓는다. 돈 0원
#   real-seat.sh on [--first]     실제 모델로 바꾼다. 사용자가 직접 실행한다. --first는 맨 처음 한 번만(7번의 셈 파일을 만든다). 물으면 "네"라고 써야 켜진다
#   real-seat.sh on --rehearsal   같은 차례를 가짜 업체로. 밖으로 나가지 않고 돈 0원
#   real-seat.sh fake             실제 모델만 끄고 가짜 모델로 되돌린다
#   real-seat.sh off              모두 끈다. DB는 멈추기만 하고 남긴다
#   real-seat.sh times            말한 끝부터 소리 끝까지의 시각 (글은 없음)
# 진짜 키는 7번의 문만 열쇠고리의 monowave-paid-test에서 읽는다. 이 스크립트와 서버는 키를 읽지 않고, 서버에는 가짜 값을 준다
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"; E="$DIR/.."; R="$(cd "$E/../.." && pwd)"; L="$E/.logs"; NAME="${SEAT_NAME:-오후}"; KEY_NAME=monowave-paid-test
GATE="$R/tools/ai_vc/paid2_gate.mjs"; HTML="$E/../admin/dist-show/index.html"; JAR="$L/seat.jar"; export VC_DATA="${VC_DATA:-$HOME/OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc}"
export SEAT_DB="${SEAT_DB:-shop-ai-seat}"   # 맥북의 연습은 shop-ai-seat-dry로 하고, 실제 자리의 DB는 새 것으로 시작한다
[ "$SEAT_DB" = shop-ai-seat ] || [ "$SEAT_DB" = shop-ai-seat-dry ] || { echo "모르는 DB 이름: $SEAT_DB" >&2; exit 2; }
export E2E_DB_CONTAINER="$SEAT_DB" E2E_DB_PORT=3327 E2E_BACKEND_PORT=8199 E2E_CUSTOMER_PORT=3199 E2E_ADMIN_PORT=5199
. "$DIR/env.sh"; set +u
# 14번이 통과시킨 문의 커밋만 여기에 적는다(공백으로 나눔). 비어 있으면 실제 AI는 켜지지 않는다. bde3932c6은 통과가 거두어졌다(STB-166)
GATE_OK=""
gate_ok() { local c; for c in $GATE_OK; do (cd "$R" && git cat-file -e "$c^{commit}" 2>/dev/null && git diff --quiet "$c" -- tools/ai_vc) && { echo "통과한 문: $c"; return 0; }; done; return 1; }
# 고객 앱의 npm run build는 공용 파일을 관리자 앱에도 덮는다. 파일이 커밋과 다르거나 빌드에 시스템 검증의 결과(systemCheck)가 없으면 자리를 쓰지 않는다
clean_src() { git -C "$R" diff --quiet HEAD -- frontend/admin frontend/shared backend/src tools/ai_vc; }
has_check() { grep -rqs systemCheck "$R/frontend/admin/dist-show/assets" --include='*.js'; }
bye() { echo "켜지 않았습니다: $1" >&2; exit 1; }
listen() { lsof -nP -t -iTCP:"$1" -sTCP:LISTEN 2>/dev/null; }
stop_port() { local p; for p in $(listen "$1"); do kill "$p" 2>/dev/null; done; for _ in $(seq 1 40); do [ -z "$(listen "$1")" ] && return 0; sleep 0.5; done; return 1; }
DOOR=http://127.0.0.1:8398   # 서버의 AI 주소는 언제나 문이다. 다른 곳이면 켜지 않는다
serve() { # <방식>
  ( cd "$R/backend"; export SHOP_AI_APPLICATION_VERSION="$(git -C "$R" rev-parse --short HEAD)" SHOP_AI_ENVIRONMENT_NM=shop-l2
    if [ "$1" = ANTHROPIC ]; then [ "$DOOR" = http://127.0.0.1:8398 ] && curl -s -m 2 "$DOOR/health" | grep -q '"seat":{' || { echo "서버의 AI 주소가 문이 아니라 띄우지 않음" >"$L/seat-server.log"; exit 1; }; unset SHOP_AI_FAKE_SCRIPT; export SHOP_AI_MODEL_MODE=ANTHROPIC SHOP_AI_PAID_ENABLED=true SHOP_AI_BASE_URL="$DOOR" SHOP_AI_ANTHROPIC_API_KEY=not-a-key SHOP_AI_HIDDEN_CHATS=OPERATIONS_ASSISTANT,SALES_ANALYST,DAILY_CHECK_EXPLAINER,BUSINESS_SIMULATOR,PRODUCT_DRAFT,PRICE_REVIEW,AD_LABEL_REVIEW SHOP_AI_LIMIT_NOTICE="이 시험의 한도에 닿아 멈췄습니다."
    else unset SHOP_AI_ANTHROPIC_API_KEY SHOP_AI_PAID_ENABLED; export SHOP_AI_MODEL_MODE=FAKE SHOP_AI_FAKE_SCRIPT="$L/show-script.json"; fi
    exec nohup "$(cat "$L/seat.java")" -Xmx768m -jar "$JAR" --server.port=8199 --shop.batch.scheduling.enabled=false >"$L/seat-server.log" 2>&1 ) &
  for _ in $(seq 1 120); do curl -s -o /dev/null -m 2 http://127.0.0.1:8199/ && return 0; sleep 1; done; return 1; }
agents() { (cd "$E" && CI= SEAT_VENDOR="$1" AI_L2=HACDSREAL npx playwright test hacds-voice-l2 -c show.config.ts --project=admin-chromium --reporter=line >"$L/seat-agents.log" 2>&1); }
# 회의실 말고는 관리자도 고객도 부를 수 없는지 이 서버를 불러 본다. 하나라도 열려 있거나 확인하지 못하면 켜지 않는다. 돈이 들지 않는 글로만 부른다
hidden_ok() { (cd "$E" && CI= SEAT_REHEARSAL="$REH" AI_L2=HACDSHIDDEN npx playwright test hacds-voice-l2 -c show.config.ts --project=admin-chromium --reporter=line >"$L/seat-hidden.log" 2>&1) && grep -q "1 passed" "$L/seat-hidden.log"; }
# 12번의 판정에 줄 기록 (읽기만). 시작 직전과 끝난 뒤에 같은 SQL을 돌리고, 질문한 차례대로 회의의 응답을 남긴다. 저장소 밖
OUT() { [ -f "$L/seat.rehearsal" ] && echo "$L/evidence" || echo "${SEAT_OUT:-$HOME/OnlineStorePortfolio2-data/s12/room_pm/오후}"; }
SQL_FILE="${SEAT_SQL:-$HOME/OnlineStorePortfolio2-data/s12/room_pm/기록.sql}"
db() { docker exec -i "$SEAT_DB" mysql -ushop_owner -pe2e-owner -N -B --default-character-set=utf8mb4 shop 2>/dev/null; }
record() { # before | after
  local o; o="$(OUT)"; mkdir -p "$o"; [ "$1" = before ] && echo "SELECT NOW(6);" | db >"$o/T0.txt"
  [ -s "$o/T0.txt" ] || { echo "기록: 시작 시각이 없어 $1을 남기지 못함" >&2; return 1; }
  [ -f "$SQL_FILE" ] || { echo "기록: SQL이 없음 ($SQL_FILE)" >&2; return 1; }
  { echo "SET @T0='$(cat "$o/T0.txt")';"; cat "$SQL_FILE"; } | db >"$o/$1.tsv" && [ -s "$o/$1.tsv" ] || { echo "기록: $1.tsv를 만들지 못함" >&2; return 1; }
  [ "$1" = before ] && return 0
  (cd "$E" && CI= AI_L2=HACDSRUNS SEAT_OUT_DIR="$o" SEAT_T0="$(cat "$o/T0.txt")" npx playwright test hacds-voice-l2 -c show.config.ts --project=admin-chromium --reporter=line >"$L/seat-runs.log" 2>&1) || { echo "기록: 회의의 응답을 남기지 못함 ($L/seat-runs.log)" >&2; return 1; }
  cp "$L/seat-times.jsonl" "$o/때.jsonl" 2>/dev/null; echo "기록을 남겼습니다: $o ($(ls "$o" | grep -c json$)개의 응답)"; }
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
# 앞서 쓴 돈의 기록이 몇 자리에 있나(0 = 아직 처음, 3 = 앞서 씀, 1~2 = 망가짐). 보기만 하고 만들거나 고치지 않는다
ledgers() { local n=0 f; for f in "$VC_DATA/out/paid2_sent_real.jsonl" "$HOME/.monowave-paid2/sent_real.jsonl" "$HOME/.monowave-paid2-begun"; do [ -e "$f" ] && n=$((n+1)); done; echo $n; }
first_ok() {   # $1: --first 또는 빈칸
  case "$(ledgers)$1" in 0--first|3) return 0 ;; 0) echo "아직 한 번도 켠 적이 없습니다. 맨 처음 한 번은 --first를 붙여 켜세요" ;; 3--first) echo "앞서 켠 기록이 있습니다. --first를 빼고 켜세요" ;; *) echo "앞서 쓴 돈의 기록이 일부만 있습니다. 파일을 만들거나 지우지 말고 13번에 알려 주세요" ;; esac; return 1
}
# 문은 기다리는 호출이 없고 5초 동안 새 호출도 없을 때만 멈춘다: 셈을 적는 도중에 끄면 다시 켜지지 않을 수 있다(7번). 강제로(kill -9) 끄지 않는다
quiet() {
  local a b=x n=0 i; [ -n "$(listen 8398)" ] || return 0
  for i in $(seq 1 "${1:-90}"); do
    a="$(curl -s -m 2 http://127.0.0.1:8398/health | python3 -c 'import json,sys;h=json.load(sys.stdin);print(h["calls"],h["held"])' 2>/dev/null)"
    if [ -n "$a" ] && [ "$a" = "$b" ] && [ "${a#* }" = 0 ]; then n=$((n+1)); else n=0; fi; b="$a"; [ $n -ge 5 ] && return 0
    [ "$i" = 8 ] && echo "회의가 끝나기를 기다립니다"; sleep 1
  done; return 1
}
back() { quiet || bye "회의가 아직 돌고 있어 끄지 않았습니다. 끝난 뒤에 다시 하세요"; stop_port 8199; for p in 8398 8397 5197; do [ -f "$L/seat.pids" ] && stop_port $p; done; rm -f "$L/seat.pids"; [ -f "$HTML.fake" ] && page off; serve FAKE && agents FAKE; }
case "${1:-}" in
  ready)
    docker ps -a --format '{{.Names}}' | grep -qx "$SEAT_DB" && bye "${SEAT_DB}가 이미 있습니다. 쓴 DB는 다시 쓰지 않습니다"
    clean_src || bye "폴더의 파일이 커밋과 다릅니다. git status를 보세요"
    bash "$DIR/show-hacds.sh" up || bye "자리를 띄우지 못했습니다"
    clean_src && has_check || bye "화면의 빌드에 시스템 검증 결과가 빠졌거나 파일이 바뀌었습니다"
    [ -f "$GATE" ] || bye "7번의 문(paid2_gate.mjs)이 이 폴더에 없습니다"
    P=$(listen 8199 | head -1); [ -n "$P" ] || bye "서버(8199)가 없습니다"; ps -o command= -p "$P" | cut -d' ' -f1 >"$L/seat.java"
    (cd "$R/backend" && nice -n 10 bash ./gradlew -q --no-daemon bootJar) || bye "실행 파일을 짓지 못했습니다"
    cp "$(ls "$R"/backend/build/libs/*.jar | grep -v plain | head -1)" "$JAR" || bye "실행 파일을 옮기지 못했습니다"
    [ "$SEAT_DB" != shop-ai-seat ] || case "$(ledgers)" in 0) echo "실제로 켠 기록: 아직 없음 (다음은 --first)" ;; 3) echo "실제로 켠 기록: 있음 (다음은 --first 없이)" ;; *) bye "실제로 켠 기록이 일부만 있습니다. 13번에 알려 주세요" ;; esac
    echo "준비됨: $(git -C "$R" rev-parse --short HEAD)" ;;
  on)
    REH=; FIRST=; [ "${2:-}" = --rehearsal ] && REH=1; [ "${2:-}" = --first ] && FIRST=--first
    [ -f "$JAR" ] && [ -f "$HTML" ] && [ -n "$(listen 5199)" ] || bye "준비가 끝나지 않았습니다 (real-seat.sh ready)"
    for p in 8398 8397 5197; do [ -z "$(listen $p)" ] || bye "$p 자리를 다른 프로그램이 쓰고 있습니다"; done
    rm -f "$L/seat.rehearsal"; if [ -n "$REH" ]; then touch "$L/seat.rehearsal"; export VC_DATA="$L/rehearsal-vc" PAID2_MIRROR="$L/rehearsal-vc/mirror"; mkdir -p "$VC_DATA/out"; printf '유료2-자리 %s 0.10 %s 96\n' "$NAME" "${SEAT_DRY_RUNS:-8}" >"$VC_DATA/PAID_OK"; KIND="연습 · 가짜 업체"
    else
      [ "$SEAT_DB" = shop-ai-seat ] || bye "연습용 DB로는 실제 AI를 켜지 않습니다"
      gate_ok >/dev/null || bye "비용을 세는 문이 아직 확인을 통과하지 못했습니다. 13번이 새 문으로 바꾼 뒤에 켤 수 있습니다"
      [ -t 0 ] || bye "이 명령은 사용자가 터미널에서 직접 실행해야 합니다"
      M="$(first_ok "$FIRST")" || bye "$M"
      security find-generic-password -s "$KEY_NAME" >/dev/null 2>&1 || bye "열쇠고리에 $KEY_NAME 이름의 키가 없습니다"
      grep -qxE "유료2 claude-haiku-5-5 0\.40" "$VC_DATA/PAID_OK" 2>/dev/null || bye "허가 줄(유료2)이 없습니다. 1번에 알려 주세요"
      grep -qE "^유료2-자리 $NAME " "$VC_DATA/PAID_OK" 2>/dev/null || bye "허가 줄(유료2-자리 $NAME)이 없습니다. 1번에 알려 주세요"
      grep -E "^유료2-자리 $NAME " "$VC_DATA/PAID_OK" | awk '{print "실제 AI를 켭니다. 돈이 나갑니다: 최대 $" $3 ", 질문 " $4 "번까지."; print "알아 두실 것: 답을 받지 못하고 끊긴 질문도 한 번으로 셉니다. 끊김이 여러 번이면 금액에 닿기 전에 닫힐 수 있고, 고장이 아닙니다."}'; printf '켜려면 네 라고 쓰고 Enter: '; read -r A; [ "$A" = 네 ] || bye "\"네\"가 아니어서 그만두었습니다"
      KIND="실제 AI"
    fi
    touch "$L/seat.pids"; MODE="real $FIRST"; [ -n "$REH" ] && MODE="stub ok-1"
    GH="$HOME"; [ -n "$REH" ] && { GH="$L/rehearsal-home"; mkdir -p "$GH"; }   # 연습은 실제 홈에 아무것도 남기지 않는다
    HOME="$GH" nohup node "$GATE" $MODE --seat "$NAME" >"$L/seat-gate.log" 2>&1 &
    nohup node "$DIR/seat-side.mjs" "$L/seat-times.jsonl" >"$L/seat-side.log" 2>&1 &
    for _ in $(seq 1 120); do curl -s -m 1 http://127.0.0.1:8398/health | grep -q '"seat"' && break; sleep 0.5; done
    curl -s -m 1 http://127.0.0.1:8398/health | grep -q '"seat"' || { M="$(grep -m1 "Error:" "$L/seat-gate.log" | cut -c1-200)"; back; echo "$M" >&2; case "$M" in *"처음이 아님"*) bye "앞서 쓴 기록이 있습니다. --first를 빼고 다시 켜세요" ;; *셈*) bye "앞서 쓴 돈의 기록을 확인할 수 없어 켜지 않았습니다. 파일을 만들거나 지우지 말고 13번에 알려 주세요" ;; esac; bye "문이 열리지 않아 가짜 모델로 되돌렸습니다"; }
    stop_port 8199; serve ANTHROPIC; OK=$?
    [ $OK = 0 ] && agents ANTHROPIC && { hidden_ok || { back; bye "회의실 말고도 부를 수 있는 AI가 있거나 확인하지 못해 켜지 않았습니다. 13번에 알려 주세요 ($L/seat-hidden.log)"; }; } && page "$KIND" || { grep -E "IllegalState|Caused by|문이 아니라" "$L/seat-server.log" | head -2 | cut -c1-200; back; bye "서버를 바꾸지 못해 가짜 모델로 되돌렸습니다"; }
    rm -f "$L/seat-times.jsonl"; record before || echo "기록 없이 켜졌습니다. 13번에 알려 주세요" >&2
    echo "$KIND 켜짐. Chrome에서 http://127.0.0.1:5199/ai/meeting 을 새로고침하세요. 이제 물어도 됩니다. 끝나면: bash $DIR/real-seat.sh off" ;;
  fake) back && echo "실제 AI를 껐습니다. 지금은 가짜 모델입니다. 화면을 새로고침하세요" ;;
  off)
    docker ps -a --format '{{.Names}}' | grep -qx "$SEAT_DB" || bye "실제 모델 자리가 없습니다. 아무것도 끄지 않았습니다"
    [ ! -f "$L/seat.pids" ] || quiet || bye "회의가 아직 돌고 있어 끄지 않았습니다. 끝난 뒤에 다시 하세요"
    for p in 8398 8397; do [ -f "$L/seat.pids" ] && stop_port $p; done   # 돈이 나가는 문을 먼저 닫는다
    [ -f "$L/seat.pids" ] && record after
    stop_port 8199; stop_port 5197; [ -f "$L/admin.pid" ] && stop_port 5199
    docker stop "$SEAT_DB" >/dev/null; rm -f "$L/seat.pids" "$L/admin.pid" "$L/show-hacds.mine"; echo "모두 껐습니다. 더는 돈이 나가지 않습니다. DB($SEAT_DB)와 기록은 남아 있습니다" ;;
  ledgers) ledgers ;;
  gate) gate_ok || { echo "통과한 문이 아닙니다: 실제 AI는 켜지지 않습니다"; exit 1; } ;;
  times) python3 - "$L/seat-times.jsonl" <<'P'
import json, sys, time
r = [json.loads(x) for x in open(sys.argv[1], encoding="utf-8")]; prev = None
for x in r:
    print(time.strftime("%H:%M:%S", time.localtime(x["at"] / 1000)), f"{(x['at'] - prev) / 1000:6.1f}초" if prev and x["name"] != "말하기 누름" else "   ----", x["name"]); prev = x["at"]
P
    ;;
  *) echo "사용: real-seat.sh ready|on [--rehearsal]|off|times" >&2; exit 2 ;;
esac
