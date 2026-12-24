#!/bin/bash
# 격리 확인이 잘못된 환경을 거절하는지 (가짜 docker로, 컨테이너 없음)
H="$(cd "$(dirname "$0")" && pwd)"; R="$(cd "$H/../.." && pwd)"; T=$(mktemp -d); trap 'rm -rf "$T"' EXIT; mkdir -p "$T/d/src/backend/src/main/resources" "$T/d/src/frontend/e2e/scripts" "$T/bin"
cp "$R/frontend/e2e/scripts/env.sh" "$T/d/src/frontend/e2e/scripts/"; Y="$T/d/src/backend/src/main/resources/application.yml"; cp "$R/backend/src/main/resources/application.yml" "$Y"
printf '#!/bin/bash\n[ "$1" = inspect ] && echo "${FAKE_UP:-true}" || echo "${FAKE_PORT:-127.0.0.1:3337}"\n' > "$T/bin/docker"; chmod +x "$T/bin/docker"; export PATH="$T/bin:$PATH" VC_DATA="$T/d"; bad=0
t() { want=$1 n=$2; shift 2; env "$@" bash "$H/guard.sh" >"$T/o" 2>&1; rc=$?; [ $rc = "$want" ] || { bad=1; echo "틀림 $n rc=$rc $(tail -1 "$T/o")"; }; }
t 0 정상 A=1; t 1 꺼짐 FAKE_UP=false; t 1 바깥에_열림 FAKE_PORT=0.0.0.0:3337; t 1 옛_포트 FAKE_PORT=127.0.0.1:3327; t 1 실제업체_환경변수 SHOP_PAYMENT_PG_CLIENT=toss
perl -0pi -e 's/client: fake/client: toss/' "$Y"; t 1 실제업체_설정 A=1; [ $bad = 0 ] && echo "격리 확인 시험 6개 통과"; exit $bad
