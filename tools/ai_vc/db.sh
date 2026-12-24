#!/bin/bash
# 가상 고객 시험 DB. 사용: db.sh up <커밋> | save | restore | stop | start [paid] | front | down   (1번 세션의 시작 확인 뒤에만)
set -euo pipefail; . "$(dirname "$0")/env.sh"; BASE="$VC/out/base.sql.gz"; COMMIT_F="$VC/src/COMMIT"
root() { docker exec -i -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" shop-vc "$@"; }
case "${1:-}" in
  up) C="${2:?커밋}"; [ -f "$VC/GO" ] || { echo "1번 시작 확인 기록($VC/GO)이 없음" >&2; exit 1; }
    docker ps --format '{{.Names}}' | grep -q '^testcontainers-ryuk' && { echo "다른 세션 시험이 도는 중" >&2; exit 1; }
    for p in 3337 8289 3289; do lsof -nP -t -iTCP:$p -sTCP:LISTEN >/dev/null 2>&1 && { echo "포트 $p를 누가 쓰는 중" >&2; exit 1; }; done
    unset SHOP_AI_ANTHROPIC_API_KEY
    [ -e "$VC/src" ] && { [ "$(cat "$COMMIT_F" 2>/dev/null)" = "$C" ] || { echo "$VC/src가 다른 커밋임. 이름을 바꾼 뒤 다시" >&2; exit 1; }; }
    [ -e "$VC/src" ] || { mkdir -p "$VC/src"; git -C "$REPO_MAIN" archive "$C" backend db frontend compose.yaml | tar -x -C "$VC/src"; echo "$C" > "$COMMIT_F"; }
    mkdir -p "$VC/out"; bash "$VC/src/frontend/e2e/scripts/db.sh" up; docker update --memory 1536m --memory-swap 1536m shop-vc >/dev/null; bash "$VC_CODE/guard.sh"; "$0" save ;;
  save) bash "$VC_CODE/guard.sh"; root mysqldump -uroot --single-transaction --routines --events --triggers --hex-blob --no-tablespaces shop | gzip > "$BASE.tmp"
    gzip -t "$BASE.tmp"; gunzip -c "$BASE.tmp" | tail -1 | grep -q 'Dump completed'; mv "$BASE.tmp" "$BASE"; shasum -a 256 "$BASE" > "$BASE.sha256"; echo "기준 저장 $(du -h "$BASE" | cut -f1)" ;;
  restore) bash "$VC_CODE/guard.sh"; (cd / && shasum -a 256 -c "$BASE.sha256" >/dev/null)
    # 백엔드가 켜진 채로 표를 비웠다 채우면 요청이 섞이므로 먼저 끈 상태여야 한다
    lsof -nP -t -iTCP:"$E2E_BACKEND_PORT" -sTCP:LISTEN >/dev/null 2>&1 && { echo "백엔드(8289)를 먼저 끄세요" >&2; exit 1; }
    root mysql -uroot -e 'DROP DATABASE shop; CREATE DATABASE shop CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci'
    gunzip -c "$BASE" | root mysql -uroot --default-character-set=utf8mb4 shop; echo "기준으로 되돌림" ;;
  stop) # 되돌리기 전에 이 폴더에서 띄운 8289 백엔드만 끈다
    for p in $(lsof -nP -t -iTCP:"$E2E_BACKEND_PORT" -sTCP:LISTEN 2>/dev/null || true); do ps -o command= -p "$p" | grep -q "$VC/src" && kill "$p" || { echo "이 폴더의 백엔드가 아님 $p" >&2; exit 1; }; done ;;
  start) # start = 가짜 모델, start paid = 유료(1번 허가 기록 PAID_OK와 환경변수 키가 있어야 함. 키 값은 찍지 않는다)
    bash "$VC_CODE/guard.sh"; lsof -nP -t -iTCP:"$E2E_BACKEND_PORT" -sTCP:LISTEN >/dev/null 2>&1 && { echo "8289가 이미 켜져 있음" >&2; exit 1; }
    if [ "${2:-}" = paid ]; then [ -s "$VC/PAID_OK" ] && [ -n "${SHOP_AI_ANTHROPIC_API_KEY:-}" ] || { echo "유료 허가나 키가 없음" >&2; exit 1; }; else unset SHOP_AI_ANTHROPIC_API_KEY; fi
    (cd "$E2E_BACKEND_DIR" && nohup bash ./gradlew -q bootRun --args="--server.port=$E2E_BACKEND_PORT --shop.batch.scheduling.enabled=false" >"$VC/out/backend.log" 2>&1 &)
    for i in $(seq 1 90); do curl -s -o /dev/null "http://127.0.0.1:$E2E_BACKEND_PORT/" && { echo "백엔드 8289 켜짐"; exit 0; }; sleep 2; done; echo "백엔드가 뜨지 않음, $VC/out/backend.log" >&2; exit 1 ;;
  front) # 고객 앱 운영 빌드 3289 (복사본 폴더에서만)
    bash "$VC_CODE/guard.sh"; cd "$VC/src/frontend/customer"; [ -d node_modules ] || npm ci --no-audit --no-fund; NEXT_DIST_DIR=.next-vc BACKEND_URL="$BACKEND_URL" npm run build
    (NEXT_DIST_DIR=.next-vc BACKEND_URL="$BACKEND_URL" nohup npm start -- -p "$E2E_CUSTOMER_PORT" -H 127.0.0.1 >"$VC/out/front.log" 2>&1 &); for i in $(seq 1 60); do curl -s -o /dev/null "http://127.0.0.1:$E2E_CUSTOMER_PORT/" && { echo "고객 앱 3289 켜짐"; exit 0; }; sleep 1; done; exit 1 ;;
  down) [ "$E2E_DB_CONTAINER" = shop-vc ]; bash "$VC/src/frontend/e2e/scripts/db.sh" down; rm -f "$VC/out/admin.json" "$VC/out/backend.log" "$VC/src/frontend/e2e/.logs/"* ;;   # 세션 쿠키와 가짜 문자 번호가 든 로그도 지움
  *) echo "사용: db.sh up <커밋>|save|restore|stop|start [paid]|front|down" >&2; exit 2 ;;
esac
