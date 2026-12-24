#!/bin/bash
# #10 #13 #5 #2 도구를 직접 불러 정답 SQL과 비교 (격리 DB, 모델 없음). 같은 커밋에서 stats_prep.mjs와 toolcheck.sh를 먼저 돌린다
set -euo pipefail; . "$(dirname "$0")/env.sh"; bash "$VC_CODE/guard.sh"; unset SHOP_AI_ANTHROPIC_API_KEY; O="$VC/out/tools"; export SHOP_AI_APPLICATION_VERSION="$(cat "$VC/src/COMMIT")"
python3 "$VC_CODE/moretools.py" calls "$O/more_calls.json"; J="$(ls -d "$HOME"/.gradle/jdks/*25*/*/Contents/Home/bin/java | head -1)"; rm -f "$O/more.jsonl"
(cd "$E2E_BACKEND_DIR" && "$J" -Xmx512m -cp "$(cat "$O/cp.txt")" com.shop.demo.VcToolDump "$O/more_calls.json" "$O/more.jsonl" > "$O/more.log" 2>&1) || { tail -15 "$O/more.log"; exit 1; }
python3 "$VC_CODE/moretools.py" compare "$O/more.jsonl"
