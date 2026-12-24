#!/bin/bash
# 화면 테스트 DB와 백엔드 (구현 IM-841 A): 새 MySQL 컨테이너 → 백엔드(Flyway) → demoSeed → demoOrders → demoProducts.
# up: 준비하고 백엔드를 띄워 둔다(PID는 .backend.pid) · down: 백엔드를 끄고 컨테이너를 지운다
set -euo pipefail
. "$(dirname "$0")/env.sh"
PIDFILE="$E2E_DIR/.backend.pid"
LOG="$E2E_DIR/.logs/backend.log"

down() {
  if [ -f "$PIDFILE" ]; then kill "$(cat "$PIDFILE")" 2>/dev/null || true; rm -f "$PIDFILE"; fi
  # bootRun이 띄운 자바 프로세스 (포트로 찾음)
  for p in $(lsof -nP -t -iTCP:"$E2E_BACKEND_PORT" -sTCP:LISTEN 2>/dev/null || true); do kill "$p" 2>/dev/null || true; done
  docker rm -fv "$E2E_DB_CONTAINER" >/dev/null 2>&1 || true
}

wait_db() {
  for i in $(seq 1 90); do
    if docker exec "$E2E_DB_CONTAINER" mysql -u"$MYSQL_OWNER_USER" -p"$MYSQL_OWNER_PASSWORD" -h127.0.0.1 -e "SELECT 1" shop >/dev/null 2>&1; then return 0; fi
    sleep 2
  done
  echo "테스트 DB가 뜨지 않습니다" >&2; docker logs "$E2E_DB_CONTAINER" | tail -20; exit 1
}

wait_port() {
  for i in $(seq 1 180); do
    if curl -s -o /dev/null "http://127.0.0.1:$1/"; then return 0; fi
    sleep 2
  done
  echo "포트 $1이 열리지 않습니다" >&2; tail -40 "$LOG"; exit 1
}

up() {
  down
  mkdir -p "$E2E_DIR/.logs"
  rm -rf "$SHOP_MEDIA_ROOT"
  docker run -d --name "$E2E_DB_CONTAINER" -p "127.0.0.1:$MYSQL_PORT:3306" \
    -e MYSQL_ROOT_PASSWORD -e MYSQL_DATABASE -e MYSQL_USER="$MYSQL_OWNER_USER" -e MYSQL_PASSWORD="$MYSQL_OWNER_PASSWORD" \
    -e SHOP_APP_USER="$MYSQL_USER" -e SHOP_APP_PASSWORD="$MYSQL_PASSWORD" -e TZ=Asia/Seoul \
    -v "$REPO/db/conf/my.cnf:/etc/mysql/conf.d/shop.cnf:ro" -v "$E2E_DIR/scripts/initdb:/docker-entrypoint-initdb.d:ro" \
    mysql:8.4 >/dev/null
  wait_db
  cd "$E2E_BACKEND_DIR"
  # 백엔드: Flyway가 V 파일을 모두 적용, 정기 배치는 끔(테스트가 데이터를 직접 만든다, IM-849 A)
  nohup bash ./gradlew -q bootRun --args="--server.port=$E2E_BACKEND_PORT --shop.batch.scheduling.enabled=false" >"$LOG" 2>&1 &
  echo $! >"$PIDFILE"
  wait_port "$E2E_BACKEND_PORT"
  bash ./gradlew -q demoSeed
  bash ./gradlew -q demoOrders >"$E2E_DIR/.logs/demoOrders.log" 2>&1 || { tail -30 "$E2E_DIR/.logs/demoOrders.log"; exit 1; }
  bash ./gradlew -q demoProducts >"$E2E_DIR/.logs/demoProducts.log" 2>&1 || { tail -30 "$E2E_DIR/.logs/demoProducts.log"; exit 1; }
  echo "테스트 DB·백엔드 준비 끝: DB $MYSQL_PORT · 백엔드 $E2E_BACKEND_PORT"
}

case "${1:-}" in
  up) up ;;
  down) down ;;
  *) echo "사용: db.sh up|down" >&2; exit 2 ;;
esac
