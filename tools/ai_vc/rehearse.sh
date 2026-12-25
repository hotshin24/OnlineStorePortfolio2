#!/bin/bash
# 유료 시험의 연습 (돈이 들지 않음, 밖으로 나가지 않음). 차례를 잡은 뒤: rehearse.sh <커밋>. 결과 <VC_DATA>/night/<커밋>/rehearsal.md. 끝나면 띄운 것을 내린다
set -uo pipefail; H="$(cd "$(dirname "$0")" && pwd)"; . "$H/env.sh"; C="$(git -C "$H" rev-parse --short=8 "$1^{commit}")"; N="$VC/night/$C"; mkdir -p "$N"; S="$N/rehearsal.md"; R="$VC/out/paid_batch1_rehearsal.jsonl"; G=; cd "$H"
gate_off() { [ -n "$G" ] && kill "$G" 2>/dev/null && wait "$G" 2>/dev/null; G=; }
finish() { gate_off; cp "$VC"/out/paid_sent_stub_*.jsonl "$VC"/out/rehearsal_*.jsonl "$N/" 2>/dev/null; bash db.sh down >> "$N/down.log" 2>&1; docker ps -a --format '{{.Names}}' | grep -qx shop-vc && echo "정리 안 됨: shop-vc가 남음" | tee -a "$S" || echo "정리 완료 $(date '+%H:%M')" | tee -a "$S"; }
want() { grep -qE "$2" "$N/$1.log" && echo "| $1 | 통과 | $(grep -E "$2" "$N/$1.log" | tail -1 | tr '|' '/' | cut -c1-200) |" | tee -a "$S" || { echo "| $1 | 틀림 | $(tail -1 "$N/$1.log" | tr '|' '/' | cut -c1-240) |" | tee -a "$S"; return 1; }; }
gate_on() { rm -f "$VC/out/paid_sent_stub_$1.jsonl"; [ -n "$G" ] && { [ "$(curl -s -X POST "http://127.0.0.1:8397/kind/$1")" = "$1" ]; return; }; node paid_gate.mjs stub "$1" > "$N/gate.log" 2>&1 & G=$!; for i in 1 2 3 4 5 6 7 8 9 10; do curl -s http://127.0.0.1:8398/health | grep -q stub && return 0; sleep 0.5; done; echo "문이 열리지 않음"; return 1; }
run() { node paid_run.mjs run 1 --rehearsal > "$N/$1.log" 2>&1; }
yes_() { node paid_run.mjs confirm 1 "연습" --rehearsal > /dev/null 2>&1; }
rm -f "$VC"/out/paid_batch1_rehearsal.jsonl "$VC"/out/rehearsal_*.jsonl "$N"/*.log "$N"/*.jsonl
printf '# %s 유료 시험의 연습 (%s, 가짜 업체)\n\n| 확인 | 결과 | 끝줄 |\n|---|---|---|\n' "$C" "$(date '+%Y-%m-%d %H:%M')" > "$S"; trap finish EXIT
bash db.sh up "$C" > "$N/up_r.log" 2>&1 || { echo "준비 실패: $(tail -1 "$N/up_r.log")" | tee -a "$S"; exit 1; }
sleep 60; bash db.sh stop; for i in $(seq 1 20); do lsof -nP -t -iTCP:8289 -sTCP:LISTEN >/dev/null 2>&1 || break; sleep 1; done
bash db.sh start rehearsal > "$N/한도.log" 2>&1; want 한도 "하루 비용 한도 넷 = .0.0416" || exit 1
node paid_run.mjs run 1 --rehearsal > "$N/문_없이.log" 2>&1; want 문_없이 "문\(paid_gate.mjs\)이 맞지 않음"
gate_on ok && { run 쓰기_전; want 쓰기_전 "아직 쓰기 시작하지 않음"; node paid_run.mjs use 1 --rehearsal > "$N/쓰기_시작.log" 2>&1; want 쓰기_시작 "claude-haiku-5-5 사용 중"; node paid_run.mjs refuse 1 --rehearsal > "$N/치수_거절.log" 2>&1; want 치수_거절 "거절, 업체로 0번"; run 첫_질문; want 첫_질문 "첫 질문 뒤 멈춤"; run 확인_전_다시; want 확인_전_다시 "첫 질문 뒤 멈춤"; yes_; sleep 90; run 여덟_질문; want 여덟_질문 "모두 보냄"; }; mv "$R" "$VC/out/rehearsal_ok.jsonl" 2>/dev/null
gate_on junk && { run 틀린_형식_1; yes_; run 틀린_형식; want 틀린_형식 "오류가 두 번 이어짐|틀림:"; }; mv "$R" "$VC/out/rehearsal_junk.jsonl" 2>/dev/null
gate_on model && { run 다른_모델; want 다른_모델 "답한 모델이 다름"; }; mv "$R" "$VC/out/rehearsal_model.jsonl" 2>/dev/null
gate_on dear && { run 비싼_답; want 비싼_답 "한 건의 최대|문이 닫힘"; }; mv "$R" "$VC/out/rehearsal_dear.jsonl" 2>/dev/null
gate_on bad && { run 조건_빠뜨림; want 조건_빠뜨림 "1-1 틀림:"; }; mv "$R" "$VC/out/rehearsal_bad.jsonl" 2>/dev/null
# 한도: 앞에서 쓴 돈이 남지 않게 기준 DB로 되돌린 뒤, 질문마다 최대로 쓰면 여섯 뒤에 멈추고 서버도 스스로 거절하는지
bash db.sh stop; for i in $(seq 1 20); do lsof -nP -t -iTCP:8289 -sTCP:LISTEN >/dev/null 2>&1 || break; sleep 1; done; rm -f "$VC/out/admin.json"
bash db.sh restore > "$N/되돌림.log" 2>&1; want 되돌림 "기준으로 되돌림" && bash db.sh start rehearsal > "$N/한도_다시.log" 2>&1 && gate_on max && {
  node paid_run.mjs use 1 --rehearsal > "$N/쓰기_다시.log" 2>&1; want 쓰기_다시 "사용 중"; run 최대_첫_질문; yes_; run 최대_여섯; want 최대_여섯 "승인 금액에 닿음"
  [ "$(grep -c '"state":"DONE"' "$R")" = 6 ] && echo "| 여섯까지만 | 통과 | 답 6개 |" | tee -a "$S" || echo "| 여섯까지만 | 틀림 | 답 $(grep -c '"state":"DONE"' "$R")개 |" | tee -a "$S"
  node paid_run.mjs over 1 --rehearsal > "$N/서버_거절.log" 2>&1; want 서버_거절 "서버가 하루 비용 한도로 거절, 업체로 0번"; }; mv "$R" "$VC/out/rehearsal_max.jsonl" 2>/dev/null
python3 - "$VC/out" <<'P' | tee -a "$S"
import json, glob, sys, os
for f in sorted(glob.glob(sys.argv[1] + '/paid_sent_stub_*.jsonl')):
    l = [json.loads(x) for x in open(f, encoding='utf-8')]; print(f"보낸 글 {os.path.basename(f)}: 보냄 {sum('sent' in x for x in l)}, 막음 {sum('refused' in x for x in l)}, 계산한 금액 ${sum(x.get('usd') or 0 for x in l):.6f}")
P
