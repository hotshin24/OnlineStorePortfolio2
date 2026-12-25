#!/bin/bash
# 가상 고객 시험 DB. 사용: db.sh up <커밋> | save | restore | stop | start [paid|rehearsal] | front | down   (1번 세션의 시작 확인 뒤에만)
set -euo pipefail; . "$(dirname "$0")/env.sh"; BASE="$VC/out/base.sql.gz"; COMMIT_F="$VC/src/COMMIT"
root() { docker exec -i -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" shop-vc "$@"; }
# 컨테이너와 그 컨테이너가 만든 이름 없는 볼륨을 함께 지운다
drop() { docker inspect shop-vc >/dev/null 2>&1 && docker rm -f -v shop-vc >/dev/null || true; }
# 복사본이 그 커밋과 글자까지 같은지 보고 버전을 적는다. 백엔드는 이 커밋 번호를 AI 실행 기록에 남긴다
version() { C="$(cat "$COMMIT_F")"; git -C "$REPO_MAIN" show "$C:frontend/customer/tsconfig.json" > "$VC/src/frontend/customer/tsconfig.json"   # Next 개발 서버가 켤 때마다 다시 쓰는 파일
  python3 - "$REPO_MAIN" "$VC/src" "$C" <<'P' || { echo "복사본이 커밋 ${C}와 다름" >&2; exit 1; }
import hashlib, os, subprocess, sys
repo, src, c = sys.argv[1:]; bad = []; n = 0
for l in subprocess.run(['git', '-C', repo, 'ls-tree', '-r', '-z', c, 'backend', 'db', 'frontend', 'compose.yaml'], capture_output=True, check=True).stdout.decode().split('\0'):
    if not l: continue
    meta, p = l.split('\t', 1); mode, _, h = meta.split(); f = os.path.join(src, p); n += 1
    b = os.readlink(f).encode() if mode == '120000' and os.path.islink(f) else open(f, 'rb').read() if os.path.exists(f) else None
    if b is None or hashlib.sha1(b'blob %d\0' % len(b) + b).hexdigest() != h: bad.append(p)
print(f'커밋 {c}, 파일 {n}개, 다른 파일 {len(bad)}개', *bad[:5]); sys.exit(bool(bad))
P
  export SHOP_AI_APPLICATION_VERSION="$C"; echo "$(date '+%F %T') $C 바뀐 파일 없음" >> "$VC/out/version.txt"; }
# 유료 방식으로 켜기 전에 하루 비용 한도 넷을 승인 금액으로 낮추고, 낮아졌는지 다시 읽는다 (shop-vc만)
cap() { local k="'DAILY_COST_LIMIT','CUSTOMER_DAILY_COST_LIMIT','ADMIN_DAILY_COST_LIMIT','TEST_DAILY_COST_LIMIT'" u="${VC_CAP_USD:-0.0416}"
  root mysql -uroot shop -e "UPDATE SYS_CODE SET ATTR1_VAL = '$u' WHERE CODE_GROUP_CD = 'AI_POLICY' AND CODE_CD IN ($k)"
  [ "$(root mysql -uroot -N shop -e "SELECT COUNT(*) FROM SYS_CODE WHERE CODE_GROUP_CD = 'AI_POLICY' AND CODE_CD IN ($k) AND ATTR1_VAL = '$u'")" = 4 ] || { echo "하루 비용 한도를 낮추지 못함" >&2; exit 1; }; echo "하루 비용 한도 넷 = \$$u"; }
case "${1:-}" in
  up) C="${2:?커밋}"; [ -f "$VC/GO" ] || { echo "1번 시작 확인 기록($VC/GO)이 없음" >&2; exit 1; }
    docker stats --no-stream --format '{{.MemUsage}}' | awk '{v=$1; if (v ~ /GiB/) m+=v*1024; else m+=v} END{exit !(m < 5120)}' || { echo "Docker 메모리 합계가 5GB 이상" >&2; exit 1; }
    for p in 3337 8289 3289 5289; do lsof -nP -t -iTCP:$p -sTCP:LISTEN >/dev/null 2>&1 && { echo "포트 $p를 누가 쓰는 중" >&2; exit 1; }; done
    unset SHOP_AI_ANTHROPIC_API_KEY
    [ -e "$VC/src" ] && { [ "$(cat "$COMMIT_F" 2>/dev/null)" = "$C" ] || { echo "$VC/src가 다른 커밋임. 이름을 바꾼 뒤 다시" >&2; exit 1; }; }
    [ -e "$VC/src" ] || { mkdir -p "$VC/src"; git -C "$REPO_MAIN" archive "$C" backend db frontend compose.yaml | tar -x -C "$VC/src"; echo "$C" > "$COMMIT_F"; }
    [ "$(df -g "$HOME" | awk 'END{print $4}')" -ge 15 ] || { echo "내장 디스크 여유가 15GB 아래" >&2; exit 1; }
    drop; mkdir -p "$VC/out"; version
    # 컨테이너가 생기자마자 메모리를 1.5GB로 묶는다 (준비 스크립트는 공용이라 고치지 않음)
    (for i in $(seq 1 120); do docker update --memory 1536m --memory-swap 1536m shop-vc >/dev/null 2>&1 && exit 0; sleep 0.5; done) &
    bash "$VC/src/frontend/e2e/scripts/db.sh" up; [ "$(docker inspect -f '{{.HostConfig.Memory}}' shop-vc)" = 1610612736 ] || { echo "메모리 제한이 걸리지 않음" >&2; exit 1; }
    bash "$VC_CODE/guard.sh"; bash "$VC_CODE/db.sh" save ;;
  save) bash "$VC_CODE/guard.sh"; root mysqldump -uroot --single-transaction --routines --events --triggers --hex-blob --no-tablespaces shop | gzip > "$BASE.tmp"
    gzip -t "$BASE.tmp"; gunzip -c "$BASE.tmp" | tail -1 | grep -q 'Dump completed'; mv "$BASE.tmp" "$BASE"; shasum -a 256 "$BASE" > "$BASE.sha256"; echo "기준 저장 $(du -h "$BASE" | cut -f1)" ;;
  restore) bash "$VC_CODE/guard.sh"; (cd / && shasum -a 256 -c "$BASE.sha256" >/dev/null)
    # 백엔드가 켜진 채로 표를 비웠다 채우면 요청이 섞이므로 먼저 끈 상태여야 한다
    lsof -nP -t -iTCP:"$E2E_BACKEND_PORT" -sTCP:LISTEN >/dev/null 2>&1 && { echo "백엔드(8289)를 먼저 끄세요" >&2; exit 1; }
    root mysql -uroot -e 'DROP DATABASE shop; CREATE DATABASE shop CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci'
    gunzip -c "$BASE" | root mysql -uroot --default-character-set=utf8mb4 shop; echo "기준으로 되돌림" ;;
  stop) # 되돌리기 전에 이 폴더에서 띄운 8289 백엔드만 끈다
    for p in $(lsof -nP -t -iTCP:"$E2E_BACKEND_PORT" -sTCP:LISTEN 2>/dev/null || true); do { lsof -a -p "$p" -d cwd -Fn | grep -q "$VC/src"; } && kill "$p" || { echo "이 폴더의 백엔드가 아님 $p" >&2; exit 1; }; done ;;
  start) # start = 가짜 모델, rehearsal = 유료 방식 그대로 가짜 업체로, paid = 유료(1번 허가 기록 PAID_OK와 환경변수 키가 있어야 함. 키 값은 찍지 않는다). 둘 다 paid_gate.mjs를 지난다
    bash "$VC_CODE/guard.sh"; version; lsof -nP -t -iTCP:"$E2E_BACKEND_PORT" -sTCP:LISTEN >/dev/null 2>&1 && { echo "8289가 이미 켜져 있음" >&2; exit 1; }
    unset SHOP_AI_CUSTOMER_OPEN; case "${2:-}" in rehearsal|paid) export SHOP_AI_CUSTOMER_OPEN=true ;; esac   # 실제 모델 방식은 고객 도우미에 따로 열어야 한다 (s7-size 3f4ded705). 이 격리 서버에서만 쓰고 시연 서버에는 넣지 않는다
    if [ "${2:-}" = rehearsal ]; then export SHOP_AI_MODEL_MODE=ANTHROPIC SHOP_AI_PAID_ENABLED=true SHOP_AI_ANTHROPIC_API_KEY=rehearsal-not-a-key SHOP_AI_BASE_URL=http://127.0.0.1:8398; cap; elif [ "${2:-}" = paid ]; then [ -s "$VC/PAID_OK" ] && [ -n "${SHOP_AI_ANTHROPIC_API_KEY:-}" ] || { echo "유료 허가나 키가 없음" >&2; exit 1; }; export SHOP_AI_MODEL_MODE=ANTHROPIC SHOP_AI_PAID_ENABLED=true SHOP_AI_BASE_URL=http://127.0.0.1:8398; cap; else unset SHOP_AI_ANTHROPIC_API_KEY; fi
    (cd "$E2E_BACKEND_DIR" && nohup bash ./gradlew -q bootRun --args="--server.port=$E2E_BACKEND_PORT --shop.batch.scheduling.enabled=false" >"$VC/out/backend.log" 2>&1 &)
    for i in $(seq 1 90); do curl -s -o /dev/null "http://127.0.0.1:$E2E_BACKEND_PORT/" && { echo "백엔드 8289 켜짐"; exit 0; }; sleep 2; done; echo "백엔드가 뜨지 않음, $VC/out/backend.log" >&2; exit 1 ;;
  front) # 고객 앱 운영 빌드 3289 (복사본 폴더에서만)
    bash "$VC_CODE/guard.sh"; cd "$VC/src/frontend/customer"; [ -d node_modules ] || npm ci --no-audit --no-fund; NEXT_DIST_DIR=.next-vc BACKEND_URL="$BACKEND_URL" SITE_ENV=test SITE_URL="http://127.0.0.1:3289" NEXT_PUBLIC_AI_ASSISTANT=off npm run build   # 가상 고객은 메뉴와 목록만 쓴다 (AI-272 A). 도우미 단추를 끔
    (NEXT_DIST_DIR=.next-vc BACKEND_URL="$BACKEND_URL" nohup npm start -- -p "$E2E_CUSTOMER_PORT" -H 127.0.0.1 >"$VC/out/front.log" 2>&1 &); for i in $(seq 1 60); do curl -s -o /dev/null "http://127.0.0.1:$E2E_CUSTOMER_PORT/" && { echo "고객 앱 3289 켜짐"; exit 0; }; sleep 1; done; exit 1 ;;
  down) [ "$E2E_DB_CONTAINER" = shop-vc ]; drop; for p in $(lsof -nP -t -iTCP:"$E2E_CUSTOMER_PORT" -sTCP:LISTEN 2>/dev/null || true); do lsof -a -p "$p" -d cwd -Fn | grep -q "$VC/src" && kill "$p"; done; bash "$VC/src/frontend/e2e/scripts/db.sh" down; rm -f "$VC/out/admin.json" "$VC/out/"admin_*.json "$VC/out/backend.log" "$VC/src/frontend/e2e/.logs/"* ;;   # 세션 쿠키와 가짜 문자 번호가 든 로그도 지움
  version) version ;;
  envcheck) # 켜진 백엔드가 기준 커밋 번호를 실제로 받았는지. 그 변수 하나만 읽는다
    C="$(cat "$COMMIT_F")"; p="$(lsof -nP -t -iTCP:"$E2E_BACKEND_PORT" -sTCP:LISTEN | head -1)"; [ -n "$p" ] || { echo "백엔드가 꺼져 있음" >&2; exit 1; }
    v="$(ps eww -o command= -p "$p" | tr ' ' '\n' | sed -n 's/^SHOP_AI_APPLICATION_VERSION=//p' | head -1)"; [ "$v" = "$C" ] && echo "백엔드 버전 = $C" || { echo "백엔드 버전이 다름: '$v' (기준 $C)" >&2; exit 1; } ;;
  *) echo "사용: db.sh up <커밋>|save|restore|stop|start [paid|rehearsal]|front|down" >&2; exit 2 ;;
esac
