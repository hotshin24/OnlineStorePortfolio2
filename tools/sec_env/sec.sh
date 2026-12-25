#!/bin/bash
# 독립 보안 검증용 격리 환경 (계획: docs/보안검증_Codex_계획_2026-12-27.md 7장). 이름·포트가 정해져 있고 이 환경만 만들고 지운다.
# 사용: sec.sh clone <커밋> | up | check | stop | restore | start | front | down      띄우기(up)는 1번 세션의 시작 확인 뒤에만
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"; REPO="$(cd "$HERE/../.." && pwd)"
ENVF="$(dirname "$(cd "$REPO" && git rev-parse --path-format=absolute --git-common-dir)")/.env"   # 로컬 .env. 값이 같은지만 견주고 쓰지 않는다
S="${SEC_DATA:-$HOME/OnlineStorePortfolio2-data/2026-12-27_security}"
N=shop-sec DB=3347 BE=8299 CU=3299 AD=5299; CODE="$S/code"; SEC="$S/secrets.env"; BASE="$S/base.sql.gz"
# 셸에 있던 값(.env, 키)이 섞이지 않게 비운 환경에서 다시 시작한다
if [ -z "${SEC_CLEAN:-}" ]; then exec env -i SEC_CLEAN=1 HOME="$HOME" PATH="$PATH" TMPDIR="${TMPDIR:-/tmp}" LANG=en_US.UTF-8 SEC_DATA="$S" bash "$0" "$@"; fi
die() { echo "멈춤: $*" >&2; exit 1; }
load() { [ -f "$SEC" ] || die "비밀값이 없음. up이 만든다"; set -a; . "$SEC"; set +a
  export MYSQL_HOST=127.0.0.1 MYSQL_PORT=$DB MYSQL_DATABASE=shop MYSQL_OWNER_USER=shop_owner MYSQL_USER=shop_app SERVER_ADDRESS=127.0.0.1 BACKEND_URL="http://127.0.0.1:$BE" SITE_URL="http://127.0.0.1:$CU"
  export SHOP_ENVIRONMENT=test   # 가짜 외부 업체를 쓰는 시험 환경 (STB-48). 없으면 운영으로 보고 시작을 거절
  export SHOP_AI_MODEL_MODE=FAKE SHOP_AI_PAID_ENABLED=false SHOP_AI_APPLICATION_VERSION="$(git -C "$CODE" rev-parse HEAD)" SHOP_MEDIA_ROOT="$S/media" SHOP_DEMO_IMAGE_PLACEHOLDER=true
  export SHOP_ADMIN_COOKIE_SECURE=false SHOP_MEMBER_COOKIE_SECURE=false; }   # https가 아니라서. 이 환경에만 해당
root() { docker exec -i -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" $N "$@"; }
mine() { lsof -nP -t -iTCP:"$1" -sTCP:LISTEN 2>/dev/null || true; }
kill_port() { for p in $(mine "$1"); do lsof -a -p "$p" -d cwd -Fn | grep -q "$CODE" || die "포트 $1은 이 환경의 프로그램이 아님 ($p)"; kill "$p"; done; for i in $(seq 1 30); do [ -z "$(mine "$1")" ] && return 0; sleep 1; done; die "포트 $1이 닫히지 않음"; }
wait_http() { for i in $(seq 1 120); do curl -s -o /dev/null "http://127.0.0.1:$1/" && return 0; sleep 2; done; die "포트 $1이 열리지 않음 ($S/logs)"; }
backend() { cd "$CODE/backend"; nohup bash ./gradlew -q bootRun --args="--server.port=$BE --shop.batch.scheduling.enabled=false" > "$S/logs/backend.log" 2>&1 & wait_http $BE; }
clean_tree() { [ -z "$(git -C "$CODE" status --porcelain)" ] || { git -C "$CODE" status --short | head; die "복제한 코드에 바뀐 파일이 있음"; }; }
case "${1:-}" in
  clone) # 기준 커밋만 새로 복제. 원래 저장소로 밀어 넣을 수 없게 막는다. docs/pdf는 업무 규칙 대조용 정책명세만 푼다
    C="$(git -C "$REPO" rev-parse --verify "${2:?커밋}^{commit}")"; [ ! -e "$CODE" ] || die "$CODE가 이미 있음. 이름을 바꾼 뒤 다시"; mkdir -p "$S"; chmod 700 "$S"
    export GIT_CONFIG_COUNT=1 GIT_CONFIG_KEY_0=uploadpack.allowAnySHA1InWant GIT_CONFIG_VALUE_0=true
    git init -q "$CODE"; cd "$CODE"; git config core.quotepath false; git remote add origin "file://$REPO"; git remote set-url --push origin DISABLED
    git sparse-checkout set --no-cone '/*' '!/docs/pdf/*' '/docs/pdf/정책명세/'; git fetch -q --depth 1 origin "$C"; git checkout -q --detach FETCH_HEAD; clean_tree; echo "복제 $C, $(du -sh "$CODE" | cut -f1)" ;;
  up) [ -f "$S/GO" ] || die "1번 시작 확인 기록($S/GO)이 없음"; [ -d "$CODE/.git" ] || die "먼저 sec.sh clone <커밋>"; clean_tree
    for p in $DB $BE $CU $AD; do [ -z "$(mine $p)" ] || die "포트 $p를 누가 쓰는 중"; done; ! docker inspect $N >/dev/null 2>&1 || die "$N 컨테이너가 이미 있음. 확인하고 down 뒤 다시"
    [ "$(df -g "$HOME" | awk 'END{print $4}')" -ge 15 ] || die "내장 디스크 여유가 15GB 아래"; docker stats --no-stream --format '{{.MemUsage}}' | awk '{v=$1; if (v ~ /GiB/) m+=v*1024; else m+=v} END{exit !(m < 5120)}' || die "Docker 메모리 합계가 5GB 이상"
    mkdir -p "$S/logs" "$S/media"; [ -f "$SEC" ] || (umask 077; { for k in MYSQL_ROOT_PASSWORD MYSQL_OWNER_PASSWORD MYSQL_PASSWORD; do echo "$k=$(openssl rand -hex 16)"; done; for k in SHOP_CRYPTO_ENC_KEY_1 SHOP_CRYPTO_HMAC_KEY_1 SHOP_CRYPTO_CI_HMAC_KEY SHOP_CRYPTO_PROOF_KEY_1 SHOP_JWT_MEMBER_KEY; do echo "$k=$(openssl rand -base64 32)"; done; } > "$SEC"); load
    docker run -d --name $N --memory 1536m --memory-swap 1536m -p "127.0.0.1:$DB:3306" -e MYSQL_ROOT_PASSWORD -e MYSQL_DATABASE -e MYSQL_USER="$MYSQL_OWNER_USER" -e MYSQL_PASSWORD="$MYSQL_OWNER_PASSWORD" -e SHOP_APP_USER="$MYSQL_USER" -e SHOP_APP_PASSWORD="$MYSQL_PASSWORD" -e TZ=Asia/Seoul \
      -v "$CODE/db/conf/my.cnf:/etc/mysql/conf.d/shop.cnf:ro" -v "$CODE/frontend/e2e/scripts/initdb:/docker-entrypoint-initdb.d:ro" mysql:8.4 >/dev/null
    ok=; for i in $(seq 1 90); do docker exec -e MYSQL_PWD="$MYSQL_OWNER_PASSWORD" $N mysql -u"$MYSQL_OWNER_USER" -h127.0.0.1 -e 'SELECT 1' shop >/dev/null 2>&1 && { ok=1; break; }; sleep 2; done; [ -n "$ok" ] || die "DB가 뜨지 않음"
    (backend); cd "$CODE/backend"; for t in demoSeed demoOrders demoProducts; do bash ./gradlew -q $t > "$S/logs/$t.log" 2>&1 || { tail -20 "$S/logs/$t.log"; die "$t 실패"; }; done
    SEC_LOG="$S/logs/backend.log" VC_BACKEND="http://127.0.0.1:$BE" node "$HERE/accounts.mjs" "$S/accounts.json"
    root mysqldump -uroot --single-transaction --routines --events --triggers --hex-blob --no-tablespaces shop | gzip > "$BASE"; gzip -t "$BASE"; gunzip -c "$BASE" | tail -1 | grep -q 'Dump completed' || die "DB 사본이 끝까지 저장되지 않음"; (cd "$S" && shasum -a 256 base.sql.gz > base.sql.gz.sha256)
    echo "준비 끝: DB $DB, 백엔드 $BE, 계정 $S/accounts.json, 처음 상태 사본 $BASE" ;;
  front) load; cd "$CODE/frontend/customer"; npm ci --no-audit --no-fund --silent; npm run build > "$S/logs/customer_build.log" 2>&1; nohup npm start -- -p $CU -H 127.0.0.1 > "$S/logs/customer.log" 2>&1 &
    load; cd "$CODE/frontend/admin"; npm ci --no-audit --no-fund --silent; npm run build > "$S/logs/admin_build.log" 2>&1; nohup npx vite preview --port $AD --strictPort --host 127.0.0.1 > "$S/logs/admin.log" 2>&1 & wait_http $CU; wait_http $AD; echo "고객 앱 $CU, 관리자 앱 $AD" ;;
  stop) kill_port $BE; echo "백엔드 꺼짐" ;;
  start) load; [ -z "$(mine $BE)" ] || die "백엔드가 이미 켜져 있음"; (backend); echo "백엔드 켜짐" ;;
  restore) load; [ -z "$(mine $BE)" ] || die "백엔드를 먼저 끄세요 (sec.sh stop)"; (cd "$S" && shasum -a 256 -c base.sql.gz.sha256 >/dev/null); root mysql -uroot -e 'DROP DATABASE shop; CREATE DATABASE shop CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci'; gunzip -c "$BASE" | root mysql -uroot --default-character-set=utf8mb4 shop; echo "처음 상태로 되돌림" ;;
  check) load; bad=0; t() { if eval "$2"; then echo "맞음  $1"; else echo "틀림  $1"; bad=1; fi; }; Y="$CODE/backend/src/main/resources/application.yml"; p="$(mine $BE | head -1)"; E="$(ps eww -o command= -p "${p:-1}" | tr ' ' '\n')"
    t "코드가 기준 커밋 그대로" '[ -z "$(git -C "$CODE" status --porcelain)" ]'; t "DB가 127.0.0.1:$DB에만" '[ "$(docker port $N 3306)" = "127.0.0.1:$DB" ]'
    for x in $BE $CU $AD; do t "포트 $x가 127.0.0.1에만" "[ -n \"\$(mine $x)\" ] && ! lsof -nP -iTCP:$x -sTCP:LISTEN | tail -n +2 | grep -qv '127.0.0.1:$x '"; done
    t "외부 업체가 모두 가짜" '[ "$(grep -cE "^ +client: +(fake|demo)" "$Y")" -ge 5 ] && ! grep -E "^ +client:" "$Y" | grep -qvE "client: +(fake|demo)" && ! echo "$E" | grep -E "^SHOP_.*CLIENT=" | grep -qvE "=(fake|demo)$"'
    t "시험 환경이라고 밝힘" 'echo "$E" | grep -qx SHOP_ENVIRONMENT=test'
    t "AI는 가짜, 유료 꺼짐, 키 없음" 'echo "$E" | grep -qx SHOP_AI_MODEL_MODE=FAKE && echo "$E" | grep -qx SHOP_AI_PAID_ENABLED=false && ! echo "$E" | grep -q "ANTHROPIC_API_KEY="'
    t "백엔드 버전 = 기준 커밋" 'echo "$E" | grep -qx "SHOP_AI_APPLICATION_VERSION=$(git -C "$CODE" rev-parse HEAD)"'; t "비밀값이 로컬 .env, 화면 시험 값과 다름" '! cut -d= -f2- "$SEC" | grep -qxFf <(cat "$ENVF" "$CODE/frontend/e2e/scripts/env.sh" "$CODE/backend/src/test/resources/config/application.yml" 2>/dev/null | grep -oE "[A-Za-z0-9+/=-]{8,}")'
    t "비밀값 파일을 나만 읽음" '[ "$(stat -f %Lp "$SEC")" = 600 ] && [ "$(stat -f %Lp "$S/accounts.json")" = 600 ]'; t "처음 상태 사본이 온전함" '(cd "$S" && shasum -a 256 -c base.sql.gz.sha256 >/dev/null)'
    VC_BACKEND="http://127.0.0.1:$BE" node "$HERE/accounts.mjs" --check "$S/accounts.json" || bad=1; exit $bad ;;
  down) for p in $BE $CU $AD; do kill_port $p; done; docker inspect $N >/dev/null 2>&1 && docker rm -f -v $N >/dev/null || true; echo "$N 컨테이너와 그 볼륨을 지움. 코드·기록은 $S에 남음" ;;
  *) echo "사용: sec.sh clone <커밋> | up | check | stop | restore | start | front | down" >&2; exit 2 ;;
esac
