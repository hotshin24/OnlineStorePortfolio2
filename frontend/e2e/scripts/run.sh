#!/bin/bash
# 한 번에: 테스트 DB·백엔드 준비 → Playwright(두 앱은 webServer가 띄움) → 정리 (구현 IM-845 B)
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
node "$DIR/preflight.mjs" || exit $?
bash "$DIR/db.sh" up || { bash "$DIR/db.sh" down; exit 1; }
. "$DIR/env.sh"
cd "$E2E_DIR" && npx playwright test "$@"
code=$?
bash "$DIR/db.sh" down
exit $code
