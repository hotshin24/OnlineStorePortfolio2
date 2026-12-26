#!/bin/bash
# 한 번에: 테스트 DB·백엔드 준비 → Playwright(두 앱은 webServer가 띄움) → 정리 (구현 IM-845 B)
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
node "$DIR/preflight.mjs" || exit $?
cleanup() {
  code=$?
  trap - EXIT INT TERM
  bash "$DIR/db.sh" down
  cleanup_code=$?
  if [ "$cleanup_code" -ne 0 ]; then
    echo "시험 환경 정리 실패: 종료 $cleanup_code" >&2
    if [ "$code" -eq 0 ]; then code=$cleanup_code; fi
  fi
  exit "$code"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
bash "$DIR/db.sh" up || exit $?
. "$DIR/env.sh"
cd "$E2E_DIR" || exit $?
npx playwright test "$@"
exit $?
