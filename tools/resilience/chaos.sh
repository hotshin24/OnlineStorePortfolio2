#!/bin/bash
# 장애 시험 환경 한 번에 준비 (구현 IM-1072). 보통은 round 하나로: chaos.sh round <분> "<할 일>" <run|demo> <시나리오…>
# round = 차례 잡기 → up → 시험 → down → 차례 놓기. 중간에 실패하거나 끊겨도 자기 것을 내리고 차례를 놓는다. 나눠서: chaos.sh up | run <시나리오…> | start | stop | kill | save | restore | down | status
# DB는 shop-chaos(3367) 하나만 만들고 지운다. up과 run은 차례표에서 14번 차례일 때만 돈다. 저장소와 다른 세션의 컨테이너는 건드리지 않는다.
set -Eeuo pipefail; trap 'echo "중단: chaos.sh ${LINENO}행, 종료 코드 $?" >&2' ERR
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$(cd "$HERE/../.." && pwd)"; W="${CHAOS_DATA:-$HOME/OnlineStorePortfolio2-data/s14/run}"; mkdir -p "$W"
TURN_SH="${CHAOS_TURN_SH:-/Volumes/Extreme SSD/fastcampus/stability_session1/tools/turn.sh}"
export E2E_DB_CONTAINER=shop-chaos E2E_DB_PORT=3367 E2E_BACKEND_PORT=8499 E2E_OUTPUT_DIR="$W/e2e"
. "$ROOT/frontend/e2e/scripts/env.sh"
export SHOP_ENVIRONMENT=test CHAOS_MODEL_URL=http://127.0.0.1:8497 CHAOS_PG_URL=http://127.0.0.1:8498 CHAOS_CP="$W/cp${CHAOS_SIDE:+-$CHAOS_SIDE}.txt" CHAOS_PROBE="$W/probe.jsonl"
unset SHOP_AI_ANTHROPIC_API_KEY SHOP_AI_PAID_ENABLED SHOP_AI_MODEL_MODE
die() { echo "$*" >&2; exit 1; }
turn() { local o; o="$(bash "$TURN_SH" show)"; o="${o%%$'\n'*}"; case "$o" in "14번 시작 "*) ;; *) die "14번 차례가 아님: $o" ;; esac; }
root() { docker exec -i -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" shop-chaos "$@"; }
port() { lsof -nP -t -iTCP:"$1" -sTCP:LISTEN 2>/dev/null || true; }
# 이 스크립트가 띄운 것만: PID 파일이 있고 그 PID의 명령이 우리 것일 때
mine() { local p; [ -f "$W/$1.pid" ] || return 0; p="$(cat "$W/$1.pid" 2>/dev/null)" && ps -p "$p" -o command= 2>/dev/null | grep -q "$2" && echo "$p" || true; }
halt() { local p; p="$(mine "$1" "$2")"; if [ -n "$p" ]; then kill "${3:--TERM}" "$p"; for _ in $(seq 1 60); do ps -p "$p" >/dev/null || break; sleep .5; done; fi; rm -f "$W/$1.pid"; }
wait_http() { for _ in $(seq 1 240); do curl -s -o /dev/null "http://127.0.0.1:$1/" && return 0; sleep .5; done; tail -30 "$W/server.log"; die "$1 포트가 열리지 않음"; }
helpers() {
  [ -n "$(mine model fake_model.py)" ] || { nohup python3 -B "$HERE/fake_model.py" 8497 >"$W/model.log" 2>&1 & echo $! >"$W/model.pid"; }
  [ -n "$(mine pg fake_pg.py)" ] || { nohup python3 -B "$HERE/fake_pg.py" "$W/pg.db" 8498 >"$W/pg.log" 2>&1 & echo $! >"$W/pg.pid"; }
  [ -n "$(mine proxy db_proxy.py)" ] || { nohup python3 -B "$HERE/db_proxy.py" >"$W/proxy.log" 2>&1 & echo $! >"$W/proxy.pid"; }
  wait_http 8497; wait_http 8498
}
export GRADLE_OPTS="${GRADLE_OPTS:-} -Dorg.gradle.daemon=false"      # 데몬은 여러 세션이 함께 쓴다. 우리 빌드는 붙지도 남기지도 않고, 남의 데몬을 끄지도 않는다
classpath() { (cd "$ROOT/backend" && sh ./gradlew -q -I "$HERE/classpath.gradle" chaosClasspath); }
# 그 커밋 뒤에 마이그레이션이 더해지기만 했고 더한 파일이 표를 만들거나 바꾸지 않으면 같은 DB로 켤 수 있다(Flyway는 모르는 뒤 번호를 넘긴다). 있던 파일이 바뀌면 안 된다. 프로시저 안의 임시 표는 세지 않는다
same_tables() { local st f; while read -r st f; do [ -n "$st" ] || continue; [ "$st" = A ] || return 1
  if git -C "$ROOT" show "HEAD:$f" | grep -iE '^[[:space:]]*(CREATE|ALTER|DROP|RENAME|TRUNCATE)[[:space:]]+(UNIQUE[[:space:]]+)?(TABLE|INDEX)' >/dev/null; then return 1; fi; done < <(git -C "$ROOT" diff --no-renames --name-status "$1" HEAD -- db/migration); }
# 두 커밋의 서버를 견주려고 각각의 작업 트리에 우리 시험 코드만 얹어 컴파일한다. Docker 없음, 차례 전에. 표 구조가 지금과 같은 커밋만
sides() { local s c d; d="$(dirname "$ROOT")/sides"; mkdir -p "$d" "$W"; : >"$W/sides"
  for s in before after; do c="$(git -C "$ROOT" rev-parse --short=8 "$1^{commit}")" || die "커밋이 없음: $1"; shift
    same_tables "$c" || die "${c}의 마이그레이션이 지금과 달라 같은 DB로 견줄 수 없음"
    [ -d "$d/$s" ] || git -C "$ROOT" worktree add -q --detach "$d/$s" "$c"; git -C "$d/$s" checkout -q --detach "$c" || die "작업 트리를 옮기지 못함: $d/$s"
    rm -rf "$d/$s/backend/src/test/java/com/shop/resilience"; cp -R "$ROOT/backend/src/test/java/com/shop/resilience" "$d/$s/backend/src/test/java/com/shop/"
    (cd "$d/$s/backend" && CHAOS_CP="$W/cp-$s.txt" sh ./gradlew -q -I "$HERE/classpath.gradle" chaosClasspath) || die "${s}(${c})가 컴파일되지 않음"; echo "$s $c" >>"$W/sides"; done; cat "$W/sides"; }
start() {
  [ -z "$(port 8499)" ] || die "8499가 이미 쓰이는 중"; helpers
  # DB에는 중계(3368)를 거쳐 붙는다. 이 프로세스를 바로 끌 수 있게 Gradle을 거치지 않고 띄운다
  MYSQL_PORT=3368 nohup "$(cat "$CHAOS_CP.java")" -Xms512m -Xmx1g -cp "$(cat "$CHAOS_CP")" com.shop.resilience.ChaosServer --server.port=8499 >>"$W/server.log" 2>&1 & echo $! >"$W/server.pid"
  wait_http 8499; echo "서버 8499 켜짐 (PID $(cat "$W/server.pid"))"
}
stop() { halt server com.shop.resilience.ChaosServer; }
sums() { root mysql -uroot -N -B shop -e "SET SESSION group_concat_max_len=1000000; SELECT CONCAT('CHECKSUM TABLE ', GROUP_CONCAT(TABLE_NAME ORDER BY TABLE_NAME)) FROM information_schema.TABLES WHERE TABLE_SCHEMA='shop' AND TABLE_TYPE='BASE TABLE'" | root mysql -uroot -N -B shop; }
save() { [ -z "$(port 8499)" ] || die "서버를 먼저 끄세요 (chaos.sh stop)"; root mysqldump -uroot --single-transaction --routines --events --triggers --hex-blob --no-tablespaces shop | gzip -1 >"$W/base.tmp"; gunzip -c "$W/base.tmp" | tail -1 | grep -q 'Dump completed' || die "저장이 끝까지 되지 않음"; mv "$W/base.tmp" "$W/base.sql.gz"; sums >"$W/base.sums"; echo "기준 저장: 표 $(wc -l <"$W/base.sums" | tr -d ' ')개"; }
# 다른 세션이 우리 검사기를 믿지 않고 다시 셀 수 있게 시험 앞과 뒤의 자료를 남긴다 (CHAOS_KEEP=1). 회원과 배송지 표는 넣지 않는다
KEEP="ORD_ORDER ORD_ORDER_ITEM ORD_ORDER_ITEM_DETAIL ORD_ORDER_ITEM_STATUS_HIST PAY_PAYMENT PAY_PAYMENT_PROCESSING PAY_PAYMENT_REFUND PAY_REFUND_REQUEST INV_STOCK INV_STOCK_COMMITMENT INV_STOCK_COMMITMENT_EVENT DLV_SHIPMENT_REQUEST SYS_AI_RUN SYS_AI_MODEL_CALL SYS_AI_TOOL_CALL"
keep() { [ -n "${CHAOS_KEEP:-}" ] || return 0; mkdir -p "$W/keep"; root mysqldump -uroot --single-transaction --hex-blob --no-tablespaces --skip-triggers shop $KEEP | gzip >"$W/keep/$1_$2.sql.gz"; [ ! -f "$W/pg.db" ] || python3 -c "import sqlite3,sys; a=sqlite3.connect(sys.argv[1]); b=sqlite3.connect(sys.argv[2]); a.backup(b); b.close()" "$W/pg.db" "$W/keep/$1_$2_pg.db"; echo "자료 남김: $1 $2"; }
restore() {
  stop; halt pg fake_pg.py; rm -f "$W/pg.db" "$W/pg.db-wal" "$W/pg.db-shm"      # 결제사 장부도 처음부터
  root mysql -uroot -e 'DROP DATABASE shop; CREATE DATABASE shop CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci'
  gunzip -c "$W/base.sql.gz" | root mysql -uroot --default-character-set=utf8mb4 shop
  sums >"$W/now.sums"; cmp -s "$W/base.sums" "$W/now.sums" || { diff "$W/base.sums" "$W/now.sums" | head -5; die "되돌린 자료가 기준과 다름"; }; echo "기준과 같게 되돌림: 표 $(wc -l <"$W/now.sums" | tr -d ' ')개"
}
down() { stop; halt proxy db_proxy.py; halt model fake_model.py; halt pg fake_pg.py
  for p in $(port 8499); do lsof -a -p "$p" -d cwd -Fn | grep -q "$ROOT/backend" && kill "$p"; done      # 준비 중에 Gradle이 띄운 서버. 이 작업 트리의 것만
  docker rm -fv shop-chaos >/dev/null 2>&1 || true; echo "shop-chaos와 도우미를 내림. 결과는 $W"; }
# 차례를 잡기 전에 본다 (12-25, 1번과 정함): 10초 동안 새로 밀려난 메모리 50MB 미만, 여유 30% 이상, 내장 디스크 20GB 이상. 쌓인 스왑의 크기는 보지 않는다
roomy() { local o; o=$(bash "${CHAOS_MEM_OK:-$ROOT/tools/mem_ok.sh}") || die "자원이 모자람: ${o}. 차례를 잡지 않음. 1번에 알릴 것"; echo "$o"; }
free() { local p; for p in 3367 3368 8497 8498 8499; do [ -z "$(port $p)" ] || die "포트 ${p}를 누가 쓰는 중"; done; }
clean() { [ -z "$(git -C "$ROOT" status --porcelain -- backend/src/main db)" ] || die "커밋하지 않은 백엔드 변경이 있음. 어느 코드를 쟀는지 적을 수 없다"; }
# 차례를 잡기 전에 끝낼 수 있는 확인. Docker를 부르지 않는다. 컴파일도 여기서 해 두면 막혀도 배정 시간을 버리지 않는다
ready() { roomy; free; clean; mkdir -p "$W"; [ -n "${CHAOS_NO_BUILD:-}" ] || classpath || die "시험 코드가 컴파일되지 않음"; echo "사전 확인 끝"; }
round() { ready
  local min="$1" what="$2"; shift 2; bash "$TURN_SH" take 14번 "$min" "$what" || exit 1      # 못 잡으면 아무것도 만들지 않고 끝낸다
  rm -f "$W/up_ok"
  trap 'c=$?; trap - EXIT; set +e; [ -f "$W/up_ok" ] || python3 -B "$HERE/scenarios.py" note "$W" PREPARE "준비가 끝나지 않음 (코드 $c): $what"; down; bash "$TURN_SH" done 14번; exit $c' EXIT; trap 'kill -TERM -- "-${job:-$$}" 2>/dev/null; exit 130' INT TERM HUP
  # 정리할 1분을 남기고 시간이 되면 끝나지 않았어도 멈춘다. 따로 묶은 프로세스 무리째 끈다
  local limit="${CHAOS_LIMIT_S:-$((min * 60 - 60))}" end job; end=$((SECONDS + limit))
  set -m; (bash "$HERE/chaos.sh" up && bash "$HERE/chaos.sh" "$@") & job=$!; set +m
  while kill -0 "$job" 2>/dev/null; do
    if [ "$SECONDS" -ge "$end" ]; then echo "시간이 다 됨(${limit}초): 멈추고 정리함" >&2; kill -TERM -- "-$job" 2>/dev/null || true; sleep 2; kill -KILL -- "-$job" 2>/dev/null || true; exit 124; fi
    sleep 1
  done
  wait "$job"
}
case "${1:-}" in
  ready) ready ;;
  sides) shift; [ $# -eq 2 ] || die 'chaos.sh sides <앞 커밋> <뒤 커밋>'; sides "$@" ;;
  round) shift; [ $# -ge 4 ] || die 'chaos.sh round <분> "<할 일>" <run|demo> <시나리오…>'; round "$@" ;;
  up) turn; free
    if docker inspect shop-chaos >/dev/null 2>&1; then die "shop-chaos가 이미 있음. 앞 시험의 것이면 chaos.sh down 뒤에 다시"; fi
    [ "$(df -k "$HOME" | awk 'END{print int($4/1048576)}')" -ge 15 ] || die "내장 디스크 여유가 15GB 아래"
    docker stats --no-stream --format '{{.MemUsage}}' | awk '{v=$1; if (v ~ /GiB/) m+=v*1024; else m+=v} END{exit !(m < 4710)}' || die "Docker 메모리 합계가 4.6GB 이상"
    clean
    git -C "$ROOT" rev-parse --short=8 HEAD >"$W/commit"; : >"$W/server.log"
    (for _ in $(seq 1 120); do docker update --memory 1536m --memory-swap 1536m shop-chaos >/dev/null 2>&1 && exit 0; sleep .5; done) &
    bash "$ROOT/frontend/e2e/scripts/db.sh" up; for p in $(port 8499); do kill "$p"; done; for _ in $(seq 1 60); do [ -z "$(port 8499)" ] && break; sleep .5; done; rm -f "$ROOT/frontend/e2e/.backend.pid"
    [ "$(docker inspect -f '{{.HostConfig.Memory}}' shop-chaos)" = 1610612736 ] || die "메모리 제한이 걸리지 않음"
    classpath; rm -f "$W"/pg.db* "$W/probe.jsonl"; start; python3 -B "$HERE/scenarios.py" prepare "$W"; stop; save; start; touch "$W/up_ok"; echo "준비 끝. 다음: chaos.sh run RACE" ;;
  run) turn; shift; [ -s "$W/base.sql.gz" ] || die "먼저 chaos.sh up"
    for s in "$@"; do restore; keep "$s" before; start; python3 -B "$HERE/scenarios.py" "$s" "$W" || echo "★ $s: 기준에 못 미침 또는 중단 (기록은 남김)"; keep "$s" after || echo "★ $s: 자료를 남기지 못함"; done; python3 -B "$HERE/report.py" "$W" ;;
  demo) turn; [ -s "$W/base.sql.gz" ] || die "먼저 chaos.sh up"; restore; start; CHAOS_DEMO=1 python3 -B "$HERE/scenarios.py" "${2:-RACE}" "$W" ;;
  model) case "${2:-}" in normal) c='{"ttft_ms":800,"calls":1}' ;; slow) c='{"ttft_ms":30000,"sigma":0,"calls":1}' ;; silent) c='{"fault":{"hang":1}}' ;; *) die "model normal|slow|silent" ;; esac; curl -s -XPOST 127.0.0.1:8497/_config -d "$c" >/dev/null && echo "가짜 모델: $2" ;;
  start) start ;; stop) stop ;; save) save ;; restore) restore; start ;;
  kill) halt server com.shop.resilience.ChaosServer -KILL ;;
  down) down ;;
  status) for x in server:ChaosServer proxy:db_proxy.py model:fake_model.py pg:fake_pg.py; do echo "${x%%:*}: $(mine "${x%%:*}" "${x##*:}")"; done; docker ps -a --filter name=shop-chaos --format '{{.Names}} {{.Status}}' ;;
  *) die "사용: chaos.sh round <분> <할 일> <run|demo> <시나리오…> | up | run <RACE|DUPLICATE|MODEL_DOWN|MODEL_STAGE|MODEL_ERRORS|RESTART|PG_SILENT|DB_CUT|AI_FLOOD|OPS_BURDEN|RESTART_TOOL|METRICS_COST|CANCEL_MANY> | start | stop | kill | save | restore | down | status | demo <RACE|DUPLICATE|MODEL_STAGE|RESTART> | model <normal|slow|silent>" ;;
esac
