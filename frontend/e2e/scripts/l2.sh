#!/bin/bash
# AI 도우미 L2 시험 (테스트 모델, 유료 호출 없음). 6번 전용 컨테이너·포트를 쓴다. 먼저 Docker 차례를 잡는다(docs/AI집중개발_추가기능6_2026-12-24.md 5장)
# 사용: l2.sh up [vc] | l2.sh test <에이전트,에이전트> [playwright 인자] | l2.sh down
set -uo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
unset SHOP_AI_ANTHROPIC_API_KEY SHOP_AI_PAID_ENABLED
export SHOP_AI_FAKE_SCRIPT="${SHOP_AI_FAKE_SCRIPT:-$DIR/fake-l2.json}"   # 상품 찾기는 도구에 조건이 있어야 상품을 고르므로 대본으로 답한다
<<<<<<< HEAD
export SHOP_AI_HIDDEN_CHATS=""   # 배포 판에서 숨긴 도우미도 이 시험 자리에서는 연다. 배포에는 이 값을 주지 않는다
export SHOP_AI_MODEL_MODE=FAKE NEXT_PUBLIC_AI_ASSISTANT=on NEXT_PUBLIC_AI_VOICE=on NEXT_PUBLIC_AI_SIZE=on NEXT_PUBLIC_AI_STUDIO=find=demo,size=demo,style=demo,photo=demo,voice=demo SHOP_AI_APPLICATION_VERSION="$(git -C "$DIR" rev-parse --short HEAD)"
=======
export SHOP_AI_HIDDEN_CHATS=NONE   # 배포 판에서 숨긴 도우미도 이 시험 자리에서는 연다. 배포에는 이 값을 주지 않는다
export SHOP_AI_MODEL_MODE=FAKE NEXT_PUBLIC_AI_ASSISTANT=on NEXT_PUBLIC_AI_VOICE=on NEXT_PUBLIC_AI_SIZE=on SHOP_AI_APPLICATION_VERSION="$(git -C "$DIR" rev-parse --short HEAD)"
>>>>>>> c9158f695
export E2E_DB_CONTAINER=shop-l2 E2E_DB_PORT=3327 E2E_BACKEND_PORT=8199 E2E_CUSTOMER_PORT=3199 E2E_ADMIN_PORT=5199
export SHOP_AI_TEST_RECORDS_DIR="$DIR/../.ai-records" SHOP_AI_ENVIRONMENT_NM="shop-l2"   # 쇼핑 대회와 가상 고객 시험의 기록 (records-ai-l2)
export E2E_OUTPUT_DIR="${E2E_OUTPUT_DIR:-${TMPDIR:-/tmp}/monowave-l2}"
case "${1:-}" in
  up) rm -f "$DIR/../.auth/"{admin,md,second,wh}.json; rm -rf "$SHOP_AI_TEST_RECORDS_DIR"; mkdir -p "$SHOP_AI_TEST_RECORDS_DIR/contests"
      [ "${2:-}" = vc ] && export SHOP_AI_VIRTUAL_CUSTOMER_DB="127.0.0.1:$E2E_DB_PORT"   # 가상 고객 시험단은 up vc로 띄운 이 시험 DB에서만 켜진다
      exec bash "$DIR/db.sh" up ;;
  down) exec bash "$DIR/db.sh" down ;;
  test) export AI_L2="${2:?에이전트 코드}"; . "$DIR/env.sh"; cd "$E2E_DIR" && exec npx playwright test "${L2_FILES:-ai-l2}" --workers=1 "${@:3}" ;;   # 모든 표를 앞뒤로 비교하므로 한 번에 하나
  *) echo "사용: l2.sh up|test|down" >&2; exit 2 ;;
esac
