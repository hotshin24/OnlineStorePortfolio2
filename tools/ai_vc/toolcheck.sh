#!/bin/bash
# AI 도구의 실제 DB 결과를 정답 SQL과 비교 (#19, #4). shop-vc가 떠 있어야 한다. 모델을 부르지 않는다
set -euo pipefail; . "$(dirname "$0")/env.sh"; bash "$VC_CODE/guard.sh"; unset SHOP_AI_ANTHROPIC_API_KEY; O="$VC/out/tools"; mkdir -p "$O"
export SHOP_AI_APPLICATION_VERSION="$(cat "$VC/src/COMMIT")" VC_CP_FILE="$O/cp.txt"
cp "$VC_CODE/java/VcToolDump.java" "$E2E_BACKEND_DIR/src/test/java/com/shop/demo/"
python3 "$VC_CODE/toolcheck.py" calls "$O/calls.json"
(cd "$E2E_BACKEND_DIR" && bash ./gradlew -q --init-script "$VC_CODE/java/vc.init.gradle.kts" vcClasspath 2>&1 | { grep -v '^Note' || true; })
J="$(ls -d "$HOME"/.gradle/jdks/*25*/*/Contents/Home/bin/java | head -1)"; rm -f "$O/out.jsonl"
(cd "$E2E_BACKEND_DIR" && "$J" -Xmx512m -cp "$(cat "$O/cp.txt")" com.shop.demo.VcToolDump "$O/calls.json" "$O/out.jsonl" > "$O/dump.log" 2>&1) || { tail -15 "$O/dump.log"; exit 1; }
python3 "$VC_CODE/toolcheck.py" compare "$O/calls.json" "$O/out.jsonl" --out "$O/result.md"
