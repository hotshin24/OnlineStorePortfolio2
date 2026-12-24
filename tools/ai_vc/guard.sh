#!/bin/bash
# 격리 확인. 하나라도 다르면 시험을 시작하지 않는다
set -euo pipefail; . "$(dirname "$0")/env.sh"; die() { echo "멈춤: $*" >&2; exit 1; }
[ "$E2E_DB_CONTAINER" = shop-vc ] && [ "$MYSQL_PORT" = 3337 ] && [ "$MYSQL_HOST" = 127.0.0.1 ] || die "대상 DB가 shop-vc(3337)가 아님"
docker inspect -f '{{.State.Running}}' shop-vc 2>/dev/null | grep -q true || die "shop-vc가 꺼져 있음"
docker port shop-vc 3306 | grep -q '^127.0.0.1:3337$' || die "shop-vc 포트가 127.0.0.1:3337이 아님"
# 외부 업체 어댑터 자리에 가짜가 아닌 값이 있으면 멈춤 (설정 파일과 환경 변수 모두)
Y="$E2E_BACKEND_DIR/src/main/resources/application.yml"; [ -f "$Y" ] || die "백엔드 설정 파일 없음 $Y"
bad=$(grep -nE '^ +client:' "$Y" | grep -vE 'client: +(fake|demo)\b' || true); [ -z "$bad" ] || die "가짜가 아닌 외부 업체 설정: $bad"
env | grep -E '^SHOP_.*CLIENT=' | grep -vE '=(fake|demo)$' && die "환경 변수로 실제 업체가 지정됨" || true
echo "격리 확인 통과"
