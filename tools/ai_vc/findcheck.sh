#!/bin/bash
# find_products를 직접 불러 정답 SQL과 비교 (격리 DB, 모델 없음). 같은 커밋에서 toolcheck.sh를 먼저 돌려 실행 준비(cp.txt)가 있어야 한다
set -euo pipefail; . "$(dirname "$0")/env.sh"; bash "$VC_CODE/guard.sh"; unset SHOP_AI_ANTHROPIC_API_KEY; O="$VC/out/tools"; export SHOP_AI_APPLICATION_VERSION="$(cat "$VC/src/COMMIT")"
grep -q '"priceBelow"' "$VC/src/backend/src/main/java/com/shop/ai/agent/FindTools.java" && grep -q askToRemove "$VC/src/backend/src/main/java/com/shop/ai/agent/FindTools.java" && { echo "새 상품 찾기(AI-103~AI-112)라 옛 시험은 하지 않음. finder_run이 봄"; exit 0; }
python3 "$VC_CODE/findcheck.py" calls "$O/find_calls.json"; J="$(ls -d "$HOME"/.gradle/jdks/*25*/*/Contents/Home/bin/java | head -1)"; rm -f "$O/find.jsonl"
(cd "$E2E_BACKEND_DIR" && "$J" -Xmx512m -cp "$(cat "$O/cp.txt")" com.shop.demo.VcToolDump "$O/find_calls.json" "$O/find.jsonl" > "$O/find.log" 2>&1) || { tail -15 "$O/find.log"; exit 1; }
python3 "$VC_CODE/findcheck.py" compare "$O/find.jsonl"
