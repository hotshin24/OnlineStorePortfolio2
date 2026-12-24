#!/bin/bash
# 상품 찾기의 도구와 단추 계산을 내 정답과 (격리 DB, 모델 없음). 같은 커밋에서 toolcheck.sh가 먼저 돌아 실행 준비(cp.txt)가 있어야 한다. 비공개 질문의 결과가 섞이므로 출력은 저장소 밖에만 둔다
set -euo pipefail; . "$(dirname "$0")/env.sh"; bash "$VC_CODE/guard.sh"; unset SHOP_AI_ANTHROPIC_API_KEY; O="$VC/out/tools"; export SHOP_AI_APPLICATION_VERSION="$(cat "$VC/src/COMMIT")"
python3 "$VC_CODE/finder_run.py" calls "$O/fr_calls.json"; J="$(ls -d "$HOME"/.gradle/jdks/*25*/*/Contents/Home/bin/java | head -1)"; rm -f "$O/fr.jsonl"
(cd "$E2E_BACKEND_DIR" && "$J" -Xmx512m -cp "$(cat "$O/cp.txt")" com.shop.demo.VcFinder "$O/fr_calls.json" "$O/fr.jsonl" > "$O/fr.log" 2>&1) || { tail -15 "$O/fr.log"; exit 1; }
python3 "$VC_CODE/finder_run.py" grade "$O/fr.jsonl"
