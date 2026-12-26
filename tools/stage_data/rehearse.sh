#!/bin/bash
# GitHub의 새 서버와 DB에서 한 번 연습: 계획만 → 만들기 → 다시 돌려 늘지 않는지 (s4-stage-data 가지의 e2e.yml이 부름)
set -uo pipefail
R="$(cd "$(dirname "$0")/../.." && pwd)"; O="$R/frontend/e2e/test-results/stage"; mkdir -p "$O"
bash "$R/frontend/e2e/scripts/db.sh" up || exit 1
export VC_BACKEND=http://127.0.0.1:8189
run() { echo "=== $1"; shift; node "$R/tools/stage_data/make.mjs" --out "$O" "$@"; }
run 계획 ; p=$?
run 만들기 --go --fast ; m=$?
sleep 5; run "다시 한 번" --go --fast ; t=$?
python3 - "$O" <<'P'
import glob, json, os, sys
f = [json.load(open(x, encoding="utf-8")) for x in sorted(glob.glob(sys.argv[1] + "/before_*.json"), key=os.path.getmtime)]
s = json.load(open(sys.argv[1] + "/stage.json", encoding="utf-8")); f.append(s["뒤"])
key = lambda x: (x["오늘주문"], x["결재대기"], tuple(sorted(x["재고"].items())))
for n, x in zip(("계획 앞", "만들기 앞", "만든 뒤", "두 번째 뒤"), f): print(n, key(x), x["순위"][:2])
print("계획은 아무것도 바꾸지 않음:", key(f[0]) == key(f[1])); print("두 번째는 늘지 않음:", key(f[2]) == key(f[3])); sys.exit(not (key(f[0]) == key(f[1]) and key(f[2]) == key(f[3]) and key(f[1]) != key(f[2])))
P
c=$?; rm -f "$O"/.*.json; echo "끝: 계획 $p, 만들기 $m, 다시 $t, 견주기 $c"; exit $((p + m + t + c > 0))
