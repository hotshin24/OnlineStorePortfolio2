#!/bin/bash
# 유료-2 실행기를 실제 서버와 이어 연습한다 (7번). 업체 대신 가짜(paid2_gate.mjs stub), 돈 0원, 밖으로 나가지 않음. 아무것도 지우지 않는다(연습마다 새 이름의 기록)
# 먼저 서버를 유료 방식으로 켜 둔다: SHOP_AI_MODEL_MODE=ANTHROPIC, SHOP_AI_PAID_ENABLED=true, SHOP_AI_BASE_URL=http://127.0.0.1:8398, 가짜 키, SHOP_AI_CUSTOMER_OPEN=true, SHOP_AI_PHOTO_EXTERNAL_ENABLED=true
# 쓰는 값: VC_DATA(새로 만든 기록 폴더. photo.jpg가 있어야 함), VC_BACKEND, PRICE_NO(결재 대기 요청), SQL(한 줄 SQL을 실행하는 명령)
set -uo pipefail
cd "$(dirname "$0")"
O="$VC_DATA/out"
S="$VC_DATA/rehearsal2.md"
L="$O/paid2_rehearsal.jsonl"
BAD=0
N=0
mkdir -p "$O"
[ -e "$L" ] && { echo "앞선 연습의 기록이 있음. 새 VC_DATA로 시작할 것"; exit 2; }
python3 -B - "$PRICE_NO" "$VC_DATA/paid2_data.json" <<'P'
import json, sys
json.dump({"price": sys.argv[1], "photo1": "photo.jpg", "photo2": "photo.jpg", "asked": [{"q": f"결재를 기다리는 할인 요청을 살펴봐 주세요. {i + 1}", "follows": i % 2 == 1} for i in range(8)]}, open(sys.argv[2], "w"), ensure_ascii=False)
P
printf '# 유료-2 연습 (%s, 가짜 업체, 실제 서버)\n\n| 확인 | 결과 | 끝줄 |\n|---|---|---|\n' "$(date '+%F %T')" > "$S"
row() { local r=통과; [ "$2" = 0 ] || { r=틀림; BAD=1; }; echo "| $1 | $r | $(echo "$3" | tr '|\n' '/ ' | cut -c1-260) |" | tee -a "$S"; }
p() { node paid2_run.mjs "$@" 2>&1; }
want() { local n="$1" re="$2" out ok; shift 2; out="$("$@")"; echo "$out" > "$O/log_$n.txt"; grep -qE "$re" "$O/log_$n.txt"; ok=$?; row "$n" $ok "$(echo "$out" | tail -2)"; }
count() { grep -c "\"state\":\"$1\"" "$L" 2>/dev/null; }
is() { local ok=1; [ "$2" = "$3" ] && ok=0; row "$1" $ok "$2 (기대 $3)"; }
# 답의 종류를 바꾸고 새 기록으로 시작한다. 앞의 기록은 번호를 붙여 남긴다
kind() { N=$((N + 1)); [ -e "$L" ] && mv -n "$L" "$O/ledger_$N.jsonl"; GATE="$O/paid2_sent_stub_$1-$N.jsonl"; [ "$(curl -s -X POST "http://127.0.0.1:8397/kind/$1-$N")" = "$1-$N" ] || row "종류_$1" 1 "바꾸지 못함"; }
all() { local i out; for i in $(seq 1 30); do out="$(p run --rehearsal "$@")"; echo "$out" | grep -q '\[confirm\]' || break; p confirm --rehearsal 연습 > /dev/null; done; echo "$out"; }

want 문_없이 "켜져 있지 않거나" p run --rehearsal
STUB_SLOW_MS=300 node paid2_gate.mjs stub ok-0 > "$O/gate.log" 2>&1 &
G=$!
trap 'kill $G 2>/dev/null' EXIT
GATE="$O/paid2_sent_stub_ok-0.jsonl"
for i in $(seq 1 20); do curl -s http://127.0.0.1:8398/health | grep -q 유료2 && break; sleep 0.5; done
want 큰_하루한도 "하루 한도가 승인 금액보다 큼" p run --rehearsal
$SQL "UPDATE SYS_CODE SET ATTR1_VAL='0.40' WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD IN ('DAILY_COST_LIMIT','CUSTOMER_DAILY_COST_LIMIT','ADMIN_DAILY_COST_LIMIT','TEST_DAILY_COST_LIMIT')"
want 쓰기_전 "아직 쓰기 시작하지 않음" p run --rehearsal
want 쓰기_시작 "여섯 설정 사용 중" p use --rehearsal

# 1. 첫 회차의 답을 기다리는 도중에 실행기를 끈다. 다시 켜면 같은 질문을 사지 않고 결과만 읽는다
node paid2_run.mjs run --rehearsal > "$O/log_끊음.txt" 2>&1 &
K=$!
for i in $(seq 1 200); do grep -q ACCEPTED "$L" 2>/dev/null && break; sleep 0.1; done
kill -9 $K
wait $K 2>/dev/null
is 끊긴_뒤의_기록 "$(count SENT)/$(count ACCEPTED)/$(count DONE)" "1/1/0"
want 다시_켬 "회의1-1 뒤 멈춤" p run --rehearsal
is 한_번만_보냄 "$(count SENT)/$(count DONE)" "1/1"
want 확인_전 "회의1-1 뒤 멈춤" p run --rehearsal
is 확인_전에는_안_보냄 "$(count SENT)" 1
p confirm --rehearsal 연습 > /dev/null

# 2. 27일의 차례 끝까지, 그리고 무대까지
want 스물일곱일 "27일의 차례를 모두 보냄" all
is 보낸_질문 "$(count SENT)" 18
want 무대까지 "모두 보냄" all --stage
is 보낸_질문_무대 "$(count SENT)" 23

# 3. 셈을 세 곳에서 견준다: 실행기의 기록, 문이 업체로 보낸 것, 서버의 DB
python3 -B - "$L" "$GATE" "$($SQL "SELECT COUNT(*) FROM SYS_AI_MODEL_CALL" | tail -1)" "$($SQL "SELECT CONCAT(SUM(PARENT_AI_RUN_ID IS NULL),'+',SUM(PARENT_AI_RUN_ID IS NOT NULL)) FROM SYS_AI_RUN" | tail -1)" <<'P' > "$O/three.txt"
import json, sys
rd = lambda f: [json.loads(x) for x in open(f, encoding="utf-8") if x.strip()]
d = [x for x in rd(sys.argv[1]) if x["state"] == "DONE"]; g = rd(sys.argv[2]); db, runs = sys.argv[3:]
calls = sum(x["calls"] for x in d); sent = sum(bool(x.get("sent")) for x in g); usd = sum(x["usd"] for x in d); gusd = sum(x.get("usd") or 0 for x in g); mine = f"{len(d)}+{sum(x['children'] for x in d)}"
print(f"호출 기록 {calls} 문 {sent} DB {db}, 실행+자식 기록 {mine} DB {runs}, 금액 기록 ${usd:.6f} 문 ${gusd:.6f}")
print("세 곳이 같음" if calls == sent == int(db) and mine == runs and abs(usd - gusd) < 0.0002 else "세 곳이 다름")
P
grep -q "세 곳이 같음" "$O/three.txt"
row 세_곳의_셈 $? "$(cat "$O/three.txt")"

want 시간_가르기 "종합 [0-9.]+초 " node meeting_speed.mjs "$(python3 -B -c 'import json,sys; print(next(x["runNo"] for x in map(json.loads,open(sys.argv[1])) if x["state"]=="DONE"))' "$L")"

# 4. 답이 끊긴 에이전트, 다른 모델, 한 건의 상한을 넘는 답
kind cut
want 끊긴_답 "끊김 SALES_ANALYST" p run --rehearsal
want 끊긴_답의_상태 "PARTIALLY_SUCCEEDED" p status --rehearsal
kind model
want 다른_모델 "모델이 다름.*모든 유료 시험" p run --rehearsal
kind dear
want 비싼_답 "모든 유료 시험" p run --rehearsal

# 5. 호출 400에 닿은 기록이 있으면 실행기가 보내지 않고, 문도 스스로 막는다
N=$((N + 1))
[ -e "$L" ] && mv -n "$L" "$O/ledger_$N.jsonl"
GATE="$O/paid2_sent_stub_ok-$N.jsonl"
node --input-type=module -e 'import { seed } from "./paid2_gate.mjs"; seed(process.argv[1], Array.from({ length: 400 }, (_, i) => JSON.stringify({ n: i + 1, sent: true, max: 0 }) + "\n").join(""));' "$GATE"
curl -s -X POST "http://127.0.0.1:8397/kind/ok-$N" > /dev/null
want 호출_400 "호출 .* > 400" p run --rehearsal
is 호출_400_안_보냄 "$(count SENT)" ""
is 문도_막음 "$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'content-type: application/json' -d '{"model":"claude-haiku-5-5","messages":[{"role":"user","content":"hi"}]}' http://127.0.0.1:8398/v1/messages)" 402

# 5-1. 사람이 화면에서 직접 묻는 자리 (STB-166): 문만 자리로 다시 켜고, 실행기가 아니라 관리자 API로 묻는다. 실행 수와 호출 수의 근거는 문의 셈 파일이다
kill $G; wait $G 2>/dev/null
echo "유료2-자리 연습 0.10 4 96" > "$VC_DATA/PAID_OK"
SEAT="$O/paid2_sent_stub_ok-900.jsonl"
# 문을 다시 켜면 서버가 쥔 연결이 모두 끊겨 있다. 서버는 10초 넘게 쉰 연결만 살아 있는지 보고 쓰므로 그만큼 기다린 뒤 묻는다 (무대에서도 같게)
seat() { STUB_SLOW_MS="${2:-0}" node paid2_gate.mjs stub ok-900 --seat 연습 > "$O/gate_seat_$1.log" 2>&1 & G=$!; for i in $(seq 1 20); do curl -s http://127.0.0.1:8398/health | grep -q '"seat":{' && break; sleep 0.5; done; sleep 12; }
sent() { cat "$SEAT" 2>/dev/null | grep -c '"sent":true'; }
runs() { cat "$SEAT" 2>/dev/null | grep -c '"run":true'; }
ANY="^SUCCEEDED|^PARTIALLY_SUCCEEDED"; NOTICE="이 시험의 한도에 닿아 멈췄습니다"; KEY="$(node -p 'crypto.randomUUID()')"
seat 1
[ -e "$L" ] && mv -n "$L" "$O/ledger_seat.jsonl"
want 자리_첫_질문 "$ANY" node seat_ask.mjs "지난주 매출을 정리해 주세요." "$KEY"
is 첫_질문의_실행 "$(runs)" 1
A="$(sent)"; is 도우미의_호출까지_셈 "$([ "$A" -gt 2 ] && echo 예)" 예
want 새로고침하고_같은_질문 "$ANY" node seat_ask.mjs "지난주 매출을 정리해 주세요." "$KEY"
is 새로고침에_나간_호출 "$(sent)" "$A"
want 자리가_열려_있으면 "화면의 자리.*열려 있음" p run --rehearsal
kill $G; wait $G 2>/dev/null
seat 2
want 껐다_켠_뒤_새_회의 "$ANY" node seat_ask.mjs "급한 주문을 정리해 주세요."
is 둘째의_실행 "$(runs)" 2
kill $G; wait $G 2>/dev/null
# 답을 기다리는 도중 문이 죽음: 그 호출은 최대로 남고, 실행도 하나 쓴 것이다
seat 3 3000
node seat_ask.mjs "재고를 정리해 주세요." > "$O/log_도중에_끊김.txt" 2>&1 & Q=$!
for i in $(seq 1 100); do [ "$(runs)" = 3 ] && break; sleep 0.1; done
kill -9 $G; wait $G 2>/dev/null; wait $Q
seat 4
want 도중에_끊긴_것도_셈 '"held":0\.0[0-9]*[1-9].*"used":\{"runs":3,' curl -s http://127.0.0.1:8398/health
# 하나 남았을 때 둘이 함께 물음
node seat_ask.mjs "지난주 매출을 정리해 주세요." > "$O/log_함께_1.txt" 2>&1 & Q=$!
node seat_ask.mjs "급한 주문을 정리해 주세요." > "$O/log_함께_2.txt" 2>&1; wait $Q
is 함께_물어_된_것 "$(cat "$O"/log_함께_[12].txt | grep -cE "$ANY")" 1
is 함께_물은_뒤의_실행 "$(runs)" 4
B="$(sent)"
want 한도에_닿은_질문의_말 "$NOTICE" node seat_ask.mjs "재고를 정리해 주세요."
want 그_다음_새_회의의_말 "$NOTICE" node seat_ask.mjs "재고를 정리해 주세요."
is 막은_뒤_나간_호출 "$(sent)" "$B"
is 서버가_센_호출이_문보다_적지_않음 "$([ "$($SQL "SELECT COUNT(*) FROM SYS_AI_MODEL_CALL")" -ge "$B" ] && echo 예)" 예
want 자리의_셈 '"used":\{"runs":4,' curl -s http://127.0.0.1:8398/health
kill $G; wait $G 2>/dev/null
node paid2_gate.mjs stub ok-900 > "$O/gate_after.log" 2>&1 & G=$!
for i in $(seq 1 20); do curl -s http://127.0.0.1:8398/health | grep -q '"seat":null' && break; sleep 0.5; done; sleep 12
want 실행기의_35에_더함 "실행 4/35" p status --rehearsal
$SQL "UPDATE SYS_AI_RUN SET FAILURE_REASON_CD='MODEL_ERROR' WHERE FAILURE_REASON_CD='SPEND_LIMIT'"

# 6. 서버의 하루 한도가 먼저 닿으면 서버가 받지 않고, 실행기는 멈춘다
kind ok
$SQL "UPDATE SYS_CODE SET ATTR1_VAL='0.0001' WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD='ADMIN_DAILY_COST_LIMIT'"
want 서버의_하루한도 "서버가 받지 않음" p run --rehearsal
is 업체로_0번 "$([ -e "$GATE" ] && echo 있음 || echo 없음)" 없음
is 기록에_키와_계정_없음 "$(cat "$O"/ledger_*.jsonl "$O"/paid2_*.jsonl | grep -cE 'rehearsal-not-a-key|@example.com|Paid!2026pw')" 0

if [ $BAD = 0 ]; then echo "모두 통과" | tee -a "$S"; else echo "틀린 것이 있음" | tee -a "$S"; exit 1; fi
