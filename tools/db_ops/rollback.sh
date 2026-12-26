#!/bin/bash
# rollback.sh: 배포를 되돌리는 동안의 제한과, DB까지 되돌릴 때의 목록과 승인 (14번, 2026-12-26)
#
# 서버와 화면만 되돌릴 때 (DB는 V44 그대로)
#   check               되돌려도 되는 상태인지 본다. 하나라도 아니면 1로 끝난다
#   block <관리자 ID>   제한을 건다. 서버를 멈춘 뒤에 돌린다. ID는 권한 이력에 남을 처리한 최고 관리자
#   verify              앱 계정으로 정말 해 보고 거절되는지 본다. 옛 서버를 켠 뒤에도 한 번 더 돌린다
#   notice <포트> <서버 주소>  막힌 까닭을 화면에 보이는 작은 문 (없어도 막힘은 그대로)
#   release <관리자 ID> 제한을 푼다. 새 서버를 켜기 직전에 돌린다. 안 돌리면 새 서버는 뜨지 않는다
#
# DB까지 되돌릴 때 (배포 뒤에 들어온 것을 잃는다)
#   lost <백업.sql.gz>  지금 DB를 따로 뜨고, 백업 뒤에 생기거나 바뀐 것을 뽑는다
#   approve             사용자가 목록을 보고 직접 글을 쳐서 승인한다
#   gate                승인이 지금의 목록과 맞는지 본다. 0일 때만 옛 DB를 멈춘다
#   compare             되살린 DB에 무엇이 없는지 목록과 견준다. 아무것도 넣지 않는다
#
# 환경 변수: N=DB 컨테이너 이름(꼭), OUT=목록을 둘 새 폴더(lost부터 꼭). 비밀번호는 컨테이너 안의 것을 쓰고 화면에 내지 않는다.
set -u; : "${N:?N=DB 컨테이너 이름}"
root(){ docker exec -i "$N" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --default-character-set=utf8mb4 -N "$MYSQL_DATABASE" "$@"' _ "$@"; }
app(){ docker exec -i "$N" sh -c 'MYSQL_PWD="$SHOP_APP_PASSWORD" exec mysql -h127.0.0.1 -u"$SHOP_APP_USER" --default-character-set=utf8mb4 -N "$MYSQL_DATABASE"' 2>&1; }
no(){ echo "아님: $*"; BAD=1; }; ok(){ echo "맞음: $*"; }; BAD=0
OWNER=$(docker exec "$N" printenv MYSQL_USER) && APPU=$(docker exec "$N" printenv SHOP_APP_USER) || { echo "컨테이너 $N 에서 계정 이름을 읽지 못함"; exit 1; }
V(){ root -e "SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success = 1"; }
# 옛 서버가 고쳐도 되는 칸. 도착, 검수, 접수 종료, 정리의 칸은 여기에 없다
PLAN_OK="PLANNED_QTY, PLANNED_DT, LAST_PLANNED_DT_CHANGED_AT, DELAY_REASON_CD, TRANSFER_SHIPPED_QTY, COMMITTED_QTY, TRANSFER_ARRIVAL_DUE_AT, ROW_VER, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT"
MARK="배포 되돌리기 동안 제한 (rollback.sh)"
NEWKIND="'SYS_PII_BREACH_SUSPECTED', 'SYS_PII_BREACH_ADDITIONAL', 'SYS_PII_BREACH_NOT_LEAKED'"
PII="FROM SYS_ADMIN_ROLE_PERMISSION rp JOIN SYS_ADMIN_PERMISSION p USING (ADMIN_PERMISSION_ID) WHERE p.MENU_CD = 'SYS_PII_BREACH' AND p.PERMISSION_ACTION_CD <> 'READ'"
HIST="SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST (ACCESS_RIGHT_CHANGE_TYPE_CD, ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, ACCESS_RIGHT_CHANGE_REASON_CD, ACCESS_RIGHT_CHANGE_REASON_CN, PROCESSED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY)"
SHAPE="SELECT CONCAT_WS(',', (SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = DATABASE() AND ROUTINE_NAME IN ('PRD_SALES_CALC', 'PRD_SALES_AGGREGATE_RUN')),
 (SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = DATABASE() AND ROUTINE_NAME = 'PRD_SALES_CALC' AND ROUTINE_DEFINITION LIKE '%MISSING%REFUND%'),
 (SELECT COUNT(*) FROM information_schema.CHECK_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() AND CHECK_CLAUSE LIKE '%SYS_PII_BREACH_SUSPECTED%'),
 (SELECT COUNT(*) FROM SYS_CODE WHERE CODE_ID IN (104653, 104654, 104655)),
 (SELECT CHECK_CLAUSE LIKE '%TRANSFER%' FROM information_schema.CHECK_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME = 'CK_INV_INBOUND_PLAN_COMMITTED_QTY'))"
# V45: 검사에 새 사유가 있으면 1, 새 코드 2개. 끝났으면 3, 규칙만 바뀌고 멈췄으면 1
SHAPE45="SELECT (SELECT CHECK_CLAUSE LIKE '%NOT_AVAILABLE%' FROM information_schema.CHECK_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME = 'CK_SYS_AI_RUN_FAILURE_REASON_CD') + (SELECT COUNT(*) FROM SYS_CODE WHERE CODE_ID IN (104967, 104968))"
admin_id(){
 local a; case "$1" in ''|*[!A-Za-z0-9._-]*) echo "최고 관리자의 로그인 ID를 적는다" >&2; return 1;; esac
 a=$(root -e "SELECT a.ADMIN_USER_ID FROM SYS_ADMIN_USER a JOIN SYS_ADMIN_USER_ROLE u ON u.ADMIN_USER_ID = a.ADMIN_USER_ID AND u.REVOKED_AT IS NULL JOIN SYS_ADMIN_ROLE r ON r.ADMIN_ROLE_ID = u.ADMIN_ROLE_ID AND r.ROLE_CD = 'SUPER_ADMIN' WHERE a.LOGIN_ID = '$1' LIMIT 1")
 case "$a" in ''|*[!0-9]*) echo "최고 관리자가 아니거나 없는 ID: $1" >&2; return 1;; esac; echo "$a"; }
sessions(){ root -e "SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE USER IN ('$APPU', '$OWNER')"; }

check(){
 local v s n; v=$(V); s=$(root -e "$SHAPE")
 case "$v" in 44|45) ok "DB 버전 $v";; *) no "DB 버전 $v (44와 45에서만 시험함)";; esac
 [ "$(root -e "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 0")" = 0 ] && ok "실패한 기록 없음" || no "실패한 기록이 있음. 복구 문서 1장으로"
 [ "$v" != 45 ] || { [ "$(root -e "$SHAPE45")" = 3 ] && ok "V45가 끝까지 들어감" || no "V45가 끝까지 들어가지 않음. 복구 문서 1장으로"; }
 [ "$s" = 2,1,2,3,1 ] && ok "V42~V44가 끝까지 들어감" || no "V42~V44가 끝까지 들어가지 않음 ($s). 복구 문서 1장으로"
 n=$(root -e "SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD IN ($NEWKIND) AND (NOTIFICATION_SEND_STATUS_CD IN ('PENDING', 'SENDING') OR (NOTIFICATION_SEND_STATUS_CD = 'ACCEPTED' AND RESULT_CONFIRMED_AT IS NULL))")
 [ "$n" = 0 ] && ok "옛 서버가 모르는 종류의 통지 가운데 끝나지 않은 것 없음" || no "옛 서버가 모르는 종류의 통지 ${n}건이 끝나지 않음. 새 서버에서 끝낸 뒤에"
 n=$(root -e "SELECT COUNT(*) FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_TYPE_CD = 'TRANSFER' AND INBOUND_PLAN_STATUS_CD NOT IN ('COMPLETED', 'CANCELED')")
 echo "알림: 끝나지 않은 창고 이동 ${n}건. 되돌린 동안 도착을 등록할 수 없고 새 서버에서 이어 간다"
 [ "$BAD" = 0 ] && echo "서버와 화면만 되돌려도 되는 상태" || echo "서버만 되돌리지 않는다"; return $BAD; }

block(){
 local a v; a=$(admin_id "${1:-}") || exit 1; v=$(V)
 [ "$(sessions)" = 0 ] || { echo "서버가 아직 DB에 붙어 있음. 서버를 멈춘 뒤에 돌린다"; exit 1; }
 check || exit 1
 # 1. 소유 계정 잠금: 보호를 되돌리는 서버(Flyway를 켠 옛 서버)와, 제한을 풀지 않은 새 서버는 뜨지 못한다
 # 2. 재고 원장 고치기와 지우기  3. 창고 이동의 도착, 정정, 접수 종료, 분실 정리의 칸
 # 4. 유출 통지의 등록과 보내기 권한. 화면에서 역할에 다시 주지도 못하게 한다
 root -e "ALTER USER '$OWNER'@'%' ACCOUNT LOCK;
  REVOKE IF EXISTS UPDATE, DELETE ON INV_STOCK_LEDGER FROM '$APPU'@'%';
  REVOKE IF EXISTS UPDATE ON INV_INBOUND_PLAN FROM '$APPU'@'%';
  GRANT UPDATE ($PLAN_OK) ON INV_INBOUND_PLAN TO '$APPU'@'%';
  REVOKE IF EXISTS INSERT ON SYS_ADMIN_ROLE_PERMISSION FROM '$APPU'@'%';
  START TRANSACTION;
  INSERT INTO $HIST SELECT 'ROLE_PERMISSION_REMOVED', rp.ADMIN_ROLE_ID, rp.ADMIN_PERMISSION_ID, 'SECURITY_ACTION', '$MARK', $a, 'ADMIN', '$a' $PII;
  DELETE rp $PII;
  COMMIT" || { echo "제한을 다 걸지 못함. 서버를 켜지 않는다"; exit 1; }
 verify && echo "제한을 걸었음. 옛 서버는 SPRING_FLYWAY_ENABLED=false 로 켠다"; }

try(){ printf 'START TRANSACTION;\n%s;\nSELECT "됨";\nROLLBACK;\n' "$1" | app; }
deny(){ local o; o=$(try "$2"); case "$o" in *"command denied"*) ok "$1: DB가 거절함";; *) no "$1: 거절되지 않음 ($(echo "$o" | head -1 | cut -c1-100))";; esac; }
allow(){ local o; o=$(try "$2"); [ "$(echo "$o" | tail -1)" = 됨 ] && ok "$1: 됨" || no "$1: 안 됨 ($(echo "$o" | head -1 | cut -c1-120))"; }
verify(){
 [ "$(root -e "SELECT account_locked FROM mysql.user WHERE User = '$OWNER' AND Host = '%'")" = Y ] && ok "소유 계정 잠김 (Flyway를 켠 서버는 뜨지 못함)" || no "소유 계정이 잠기지 않음"
 deny "재고 원장 수정" "UPDATE INV_STOCK_LEDGER SET STOCK_ID = STOCK_ID WHERE STOCK_ID = -1"
 deny "재고 원장 삭제" "DELETE FROM INV_STOCK_LEDGER WHERE STOCK_ID = -1"
 deny "창고 이동 도착과 정정" "UPDATE INV_INBOUND_PLAN SET RECEIVED_QTY = RECEIVED_QTY WHERE INBOUND_PLAN_ID = -1"
 deny "창고 이동 접수 종료" "UPDATE INV_INBOUND_PLAN SET INBOUND_PLAN_STATUS_CD = 'COMPLETED' WHERE INBOUND_PLAN_ID = -1"
 deny "창고 이동 분실 정리" "UPDATE INV_INBOUND_PLAN SET TRANSFER_LOST_QTY = 0 WHERE INBOUND_PLAN_ID = -1"
 deny "역할에 권한 다시 주기" "INSERT INTO SYS_ADMIN_ROLE_PERMISSION SELECT * FROM SYS_ADMIN_ROLE_PERMISSION WHERE 1 = 0"
 [ "$(root -e "SELECT COUNT(*) $PII")" = 0 ] && ok "유출 통지를 등록하거나 보낼 수 있는 역할 없음" || no "유출 통지 권한이 남음"
 allow "주문 취소 때 확보 줄이기" "UPDATE INV_INBOUND_PLAN SET COMMITTED_QTY = COMMITTED_QTY WHERE INBOUND_PLAN_ID = -1"
 allow "입고 예정 잠그고 읽기" "SELECT INBOUND_PLAN_ID FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = -1 FOR UPDATE"
 [ "$BAD" = 0 ] && echo "제한이 모두 걸려 있음" || echo "제한이 모두 걸려 있지 않음. 옛 서버를 켜 두지 않는다"; return $BAD; }

release(){
 local a L; a=$(admin_id "${1:-}") || exit 1
 [ "$(sessions)" = 0 ] || { echo "서버가 아직 DB에 붙어 있음. 옛 서버를 멈춘 뒤에 돌린다"; exit 1; }
 # 이 도구가 뺀 것 가운데 그 뒤로 달라지지 않은 것만 되돌린다
 L="FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST h WHERE h.ACCESS_RIGHT_CHANGE_TYPE_CD = 'ROLE_PERMISSION_REMOVED' AND h.ACCESS_RIGHT_CHANGE_REASON_CN = '$MARK' AND NOT EXISTS (SELECT 1 FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST x WHERE x.ADMIN_ROLE_ID = h.ADMIN_ROLE_ID AND x.ADMIN_PERMISSION_ID = h.ADMIN_PERMISSION_ID AND x.CREATED_AT > h.CREATED_AT)"
 root -e "START TRANSACTION;
  CREATE TEMPORARY TABLE rb_back AS SELECT DISTINCT h.ADMIN_ROLE_ID r, h.ADMIN_PERMISSION_ID p $L;
  INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) SELECT r, p, 'ADMIN', '$a' FROM rb_back;
  INSERT INTO $HIST SELECT 'ROLE_PERMISSION_ADDED', r, p, 'SECURITY_ACTION', '배포 되돌리기의 제한을 풂 (rollback.sh)', $a, 'ADMIN', '$a' FROM rb_back;
  COMMIT;
  REVOKE IF EXISTS UPDATE ($PLAN_OK) ON INV_INBOUND_PLAN FROM '$APPU'@'%';
  ALTER USER '$OWNER'@'%' ACCOUNT UNLOCK" || { echo "다 풀지 못함"; exit 1; }
 echo "유출 통지 권한 $(root -e "SELECT COUNT(*) $PII")줄을 되돌리고 소유 계정을 풂. 나머지 권한은 새 서버가 뜨면서 되돌린다. SPRING_FLYWAY_ENABLED 를 빼고 새 서버를 켠다"; }

notice(){ PORT=${1:?포트} BACK=${2:?서버 주소} exec node -e '
const http = require("http"), b = new URL(process.env.BACK);
const stop = (m, p) => /^\/api\/admin\/stock-transfers\/\d+\/(arrivals|close|arrival-corrections|loss-settlement)$/.test(p) && m === "POST" ? "이전 버전으로 운영하는 동안 창고 이동의 도착, 정정, 접수 종료, 분실 정리를 할 수 없습니다. 도착한 물건은 따로 두고, 새 버전으로 돌아온 뒤 등록하세요."
  : /^\/api\/admin\/pii-breaches(\/|$)/.test(p) && m !== "GET" ? "이전 버전으로 운영하는 동안 유출 통지를 등록하거나 보낼 수 없습니다. 유출이 의심되면 바로 책임자에게 알리고 새 버전으로 돌아온 뒤 처리하세요." : null;
http.createServer((q, s) => {
  const why = stop(q.method, q.url.split("?")[0].replace(/\/+$/, ""));
  if (why) { q.resume(); s.writeHead(503, { "Content-Type": "application/problem+json;charset=UTF-8" }); return s.end(JSON.stringify({ title: "Service Unavailable", status: 503, detail: why, code: "ROLLBACK_RESTRICTED" })); }
  const u = http.request({ host: b.hostname, port: b.port, path: q.url, method: q.method, headers: q.headers }, (r) => { s.writeHead(r.statusCode, r.rawHeaders); r.pipe(s); });
  u.on("error", () => { if (!s.headersSent) s.writeHead(502); s.end(); }); q.pipe(u);
}).listen(+process.env.PORT, "127.0.0.1", () => console.log("막힌 까닭을 보이는 문을 열었음"));'; }

# ---------------------------------------------------------------- DB까지 되돌릴 때
need(){ : "${OUT:?OUT=목록을 둘 폴더}"; }
doneat(){ # 백업이 끝난 때를 한국 시각으로 (백업 안에는 컨테이너의 시각으로 적힌다)
 local t e; t=$(gunzip -c "$1" | tail -1 | sed -n 's/^-- Dump completed on *//p'); [ -n "$t" ] || return 1
 e=$(docker exec "$N" date -d "$t" +%s) || return 1; root -e "SET time_zone = '+09:00'; SELECT FROM_UNIXTIME($e)"; }
print(){ (cd "$OUT" && cat [1-9]_*.tsv 요약.txt) | if command -v sha256sum >/dev/null; then sha256sum; else shasum -a 256; fi | cut -c1-16; }
lost(){
 need; local B=${1:?백업 파일} T x k r t f d; [ "$(sessions)" = 0 ] || { echo "서버를 멈춘 뒤에 뽑는다. 뽑는 동안 들어온 주문이 목록에서 빠진다"; exit 1; }
 [ -z "$(ls -A "$OUT" 2>/dev/null)" ] || { echo "$OUT 이 비어 있지 않음. 앞의 목록을 덮지 않게 새 폴더를 쓴다"; exit 1; }
 gzip -t "$B" && T=$(doneat "$B") || { echo "백업이 온전하지 않음"; exit 1; }
 umask 077; mkdir -p "$OUT"
 docker exec "$N" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump -uroot --hex-blob --single-transaction --routines --events --triggers --no-tablespaces --set-gtid-purged=OFF "$MYSQL_DATABASE"' | gzip > "$OUT/keep.sql.gz"
 K=$(doneat "$OUT/keep.sql.gz") || { echo "지금 DB를 따로 뜨지 못함. 되돌리지 않는다"; exit 1; }
 q(){ root -e "SET time_zone = '+09:00'; $2" > "$OUT/$1.tsv" || { echo "$1 을 뽑지 못함"; exit 1; }; }
 q 1_회원 "SELECT MEMBER_NO, JOINED_AT, MEMBER_STATUS_CD FROM MBR_MEMBER WHERE CREATED_AT > '$T' ORDER BY MEMBER_ID"
 q 2_주문 "SELECT o.ORDER_NO, o.ORDERED_AT, o.ORDER_STATUS_CD, o.PAYMENT_AMT, m.MEMBER_NO FROM ORD_ORDER o LEFT JOIN MBR_MEMBER m USING (MEMBER_ID) WHERE o.CREATED_AT > '$T' ORDER BY o.ORDER_ID"
 # 넷째 칸은 결제사에 아직 남은 금액 = 승인 - 이미 취소한 것. 다 돌려준 결제를 또 돌려주지 않게
 q 3_결제 "SELECT p.PAYMENT_NO, o.ORDER_NO, p.PAYMENT_STATUS_CD, COALESCE(p.APPROVED_AMT, 0) - p.PG_CANCELED_AMT - p.OUTSIDE_PG_REFUNDED_AMT, COALESCE(p.PG_CD, ''), COALESCE(p.PG_TRANSACTION_NO, ''), COALESCE(p.APPROVED_AMT, 0), p.PG_CANCELED_AMT + p.OUTSIDE_PG_REFUNDED_AMT, p.REFUND_PENDING_AMT FROM PAY_PAYMENT p JOIN ORD_ORDER o USING (ORDER_ID) WHERE p.CREATED_AT > '$T' OR p.APPROVED_AT > '$T' ORDER BY p.PAYMENT_ID"
 q 4_환불 "SELECT r.REFUND_REQUEST_KEY_VAL, o.ORDER_NO, r.REFUND_REQUEST_STATUS_CD, r.PAYMENT_REFUND_AMT, r.PAYMENT_REFUND_COMPLETED_AMT, IF(o.CREATED_AT <= '$T', '옛 주문', '새 주문') FROM PAY_REFUND_REQUEST r JOIN ORD_ORDER o USING (ORDER_ID) WHERE r.CREATED_AT > '$T' OR r.UPDATED_AT > '$T' ORDER BY r.REFUND_REQUEST_ID"
 q 5_상태가_바뀐_옛_주문 "SELECT ORDER_NO, ORDER_STATUS_CD, UPDATED_AT FROM ORD_ORDER WHERE CREATED_AT <= '$T' AND UPDATED_AT > '$T' ORDER BY ORDER_ID"
 q 6_창고를_떠난_출고 "SELECT DISTINCT s.SHIPMENT_NO, s.SHIPMENT_STATUS_CD, s.SHIPPED_AT, s.DELIVERED_AT, COALESCE(o.ORDER_NO, ''), IF(o.CREATED_AT <= '$T', '옛 주문', '') FROM DLV_SHIPMENT s LEFT JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_ID = s.SHIPMENT_ID LEFT JOIN DLV_SHIPMENT_WAYBILL_ITEM i ON i.SHIPMENT_WAYBILL_ID = w.SHIPMENT_WAYBILL_ID LEFT JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.SHIPMENT_REQUEST_ITEM_ID = i.SHIPMENT_REQUEST_ITEM_ID LEFT JOIN DLV_SHIPMENT_REQUEST rq ON rq.SHIPMENT_REQUEST_ID = ri.SHIPMENT_REQUEST_ID LEFT JOIN ORD_ORDER o ON o.ORDER_ID = rq.ORDER_ID WHERE s.SHIPPED_AT > '$T' OR s.DELIVERED_AT > '$T' OR s.DISPATCH_VOIDED_AT > '$T' ORDER BY 1"
 # 되돌리면 고객의 뜻이 거꾸로 돌아가는 것: 탈퇴 신청과 확정, 동의와 철회
 q 7_탈퇴와_동의 "SELECT m.MEMBER_NO, '회원 상태', m.MEMBER_STATUS_CD, m.MEMBER_STATUS_CHANGED_AT FROM MBR_MEMBER m WHERE m.CREATED_AT <= '$T' AND m.MEMBER_STATUS_CHANGED_AT > '$T' UNION ALL SELECT m.MEMBER_NO, c.CONSENT_ITEM_CD, c.AGREED_YN, c.CONSENT_CHANGED_AT FROM MBR_CONSENT c JOIN MBR_MEMBER m USING (MEMBER_ID) WHERE m.CREATED_AT <= '$T' AND c.CREATED_AT > '$T' AND c.CURRENT_YN = 'Y'"
 q 8_이미_보낸_알림 "SELECT NOTIFICATION_TYPE_CD, COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE CREATED_AT > '$T' AND NOTIFICATION_SEND_STATUS_CD NOT IN ('PENDING', 'NOT_SENT', 'CANCELED') GROUP BY 1 ORDER BY 1"
 # 위의 목록에 없는 표까지: 백업 뒤에 생긴 행 수와 바뀐 행 수
 root -e "SELECT CONCAT('SELECT ''', c.TABLE_NAME, ''', COALESCE(SUM(CREATED_AT > ''$T''), 0), COALESCE(SUM(CREATED_AT <= ''$T'' AND UPDATED_AT > ''$T''), 0) FROM ', c.TABLE_NAME, ';') FROM information_schema.COLUMNS c JOIN information_schema.TABLES t USING (TABLE_SCHEMA, TABLE_NAME) WHERE c.TABLE_SCHEMA = DATABASE() AND t.TABLE_TYPE = 'BASE TABLE' AND c.COLUMN_NAME = 'UPDATED_AT' ORDER BY 1" > "$OUT/표.sql" && root < "$OUT/표.sql" > "$OUT/표.txt" || { echo "모든 표를 세지 못함"; exit 1; }
 awk -F'\t' '$2 > 0 || $3 > 0' "$OUT/표.txt" > "$OUT/9_모든_표.tsv"
 { echo "백업이 끝난 때: $T"; echo "지금 DB를 뜬 때: $K"; (cd "$OUT" && for f in [1-9]_*.tsv; do echo "${f%.tsv}: $(wc -l < "$f" | tr -d ' ')줄"; done)
   echo "결제사에 남은 결제 금액의 합 (이미 돌려준 것은 뺌): $(awk -F'\t' '$3 == "APPROVED" {s += $4} END {printf "%d", s}' "$OUT/3_결제.tsv")원"
   # 백업할 때 적어 둔 수가 있으면, 늘어난 수와 목록의 줄 수가 같은지 견준다
   if [ -s "$B.counts" ]; then for x in 회원:MBR_MEMBER:1_회원 주문:ORD_ORDER:2_주문; do k=${x%%:*}; r=${x#*:}; t=${r%%:*}; f=${r#*:}
     d=$(( $(root -e "SELECT COUNT(*) FROM $t") - $(awk -F'\t' -v k="$k" '$1 == k {print $2}' "$B.counts") ))
     [ "$d" = "$(wc -l < "$OUT/$f.tsv" | tr -d ' ')" ] && echo "$k: 늘어난 수와 목록이 같음 ($d)" || echo "$k: 늘어난 수($d)와 목록이 다름. 되돌리지 않고 까닭을 먼저 찾는다"; done; fi; } > "$OUT/요약.txt"
 cat "$OUT/요약.txt"; echo "이름, 연락처, 주소는 목록에 없음. keep.sql.gz 에는 모든 자료가 있으니 다른 데로 옮기지 않는다"; ! grep -q '목록이 다름' "$OUT/요약.txt"; }
approve(){
 need; [ -s "$OUT/요약.txt" ] || { echo "먼저 lost"; exit 1; }; ! grep -q '목록이 다름' "$OUT/요약.txt" || { echo "목록이 맞지 않아 승인받지 않음"; exit 1; }
 [ -t 0 ] || { echo "사용자가 터미널에서 직접 친다. 다른 프로그램이 넣은 글은 받지 않는다"; exit 1; }
 local n w x; n=$(wc -l < "$OUT/2_주문.tsv" | tr -d ' '); w="주문 ${n}건을 잃는 것을 승인"; cat "$OUT/요약.txt"
 echo; echo "되돌리면 위의 것이 쇼핑몰에서 사라집니다. 승인하면 아래 글을 그대로 치세요."; echo "$w"; read -r x
 [ "$x" = "$w" ] || { echo "글이 다름. 승인하지 않음"; exit 1; }; umask 077; echo "$(print) $(date '+%F %T') $w" > "$OUT/approved"; echo "승인을 적음"; }
gate(){
 need; [ -s "$OUT/approved" ] || { echo "사용자 승인이 없음. 되돌리지 않는다"; exit 1; }
 [ "$(cut -d' ' -f1 "$OUT/approved")" = "$(print)" ] || { echo "승인한 뒤에 목록이 바뀜. 다시 승인받는다"; exit 1; }
 gzip -t "$OUT/keep.sql.gz" || exit 1; [ "$(sessions)" = 0 ] || { echo "서버가 켜져 있음"; exit 1; }
 local t; t=$(sed -n 's/^지금 DB를 뜬 때: *//p' "$OUT/요약.txt"); [ "$(root -e "SET time_zone = '+09:00'; SELECT (SELECT COUNT(*) FROM ORD_ORDER WHERE CREATED_AT > '$t' OR UPDATED_AT > '$t') + (SELECT COUNT(*) FROM MBR_MEMBER WHERE CREATED_AT > '$t' OR UPDATED_AT > '$t') + (SELECT COUNT(*) FROM PAY_PAYMENT WHERE CREATED_AT > '$t' OR UPDATED_AT > '$t')")" = 0 ] || { echo "목록을 뽑은 뒤에 자료가 더 바뀜. 새 폴더로 lost부터 다시"; exit 1; }
 echo "승인됨: $(cat "$OUT/approved")"; }
compare(){
 need; [ -s "$OUT/approved" ] || { echo "승인한 목록이 없음"; exit 1; }
 one(){ local k rest; while IFS="$(printf '\t')" read -r k rest; do case "$k" in ''|*[!A-Za-z0-9:_-]*) echo "SELECT '$1', '이상한 값', 1;";; *) echo "SELECT '$1', '$k', COUNT(*) FROM $2 WHERE $3 = '$k';";; esac; done < "$OUT/$4.tsv"; }
 { one 회원 MBR_MEMBER MEMBER_NO 1_회원; one 주문 ORD_ORDER ORDER_NO 2_주문; one 결제 PAY_PAYMENT PAYMENT_NO 3_결제; one 환불 PAY_REFUND_REQUEST REFUND_REQUEST_KEY_VAL 4_환불; } | root > "$OUT/견줌.txt" || exit 1
 # 결제창만 열어 둔 채 백업되고 그 뒤에 승인된 결제는 되살린 DB에 "결제 전"으로 남는다. 그래서 승인된 결제로 있는지를 따로 본다
 one 승인 "PAY_PAYMENT" "PAYMENT_STATUS_CD = 'APPROVED' AND PAYMENT_NO" 3_결제 | root > "$OUT/승인견줌.txt" || exit 1
 awk -F'\t' '{a[$1]++; if ($3 == 0) m[$1]++; else h = h $1 " " $2 "\n"} END {for (k in a) printf "%s %d개 가운데 되살린 DB에 없는 것 %d개\n", k, a[k], m[k]; if (h) printf "되살린 DB에도 있는 것 (백업 전의 것이 그 뒤에 바뀌었거나 번호가 겹침):\n%s", h}' "$OUT/견줌.txt"
 awk -F'\t' 'FILENAME == ARGV[1] {if ($3 == 0) x[$2] = 1; next} $3 == "APPROVED" && $4 > 0 && ($1 in x) {print $1 "\t" $2 "\t" $4 "\t" $5 "\t" $6 "\t결제사에는 이 금액이 남고 쇼핑몰에는 결제로 남아 있지 않음" ($9 > 0 ? " (환불하던 중이던 " $9 "원이 들어 있음. 결제사에서 먼저 확인)" : "") "\t[돌려줄지 주문을 다시 받을지 사용자가 정함]"}' "$OUT/승인견줌.txt" "$OUT/3_결제.tsv" > "$OUT/맞출_결제.tsv"
 echo "결제사에는 돈이 남고 쇼핑몰에는 결제로 남아 있지 않은 것 $(wc -l < "$OUT/맞출_결제.tsv" | tr -d ' ')건: $OUT/맞출_결제.tsv"
 # 백업 전의 주문인데 그 뒤에 환불했거나, 창고를 떠났거나, 상태가 바뀐 것. 되살린 DB에서는 그 전의 모습이라 그대로 열면 또 내보내거나 또 돌려준다
 { awk -F'\t' '$6 == "옛 주문" {print $2 "\t환불 " $3 " " $5 "원을 이미 돌려줌"}' "$OUT/4_환불.tsv"; awk -F'\t' '$6 == "옛 주문" {print $5 "\t출고 " $1 " " $2}' "$OUT/6_창고를_떠난_출고.tsv"; awk -F'\t' '{print $1 "\t배포 뒤의 상태 " $2}' "$OUT/5_상태가_바뀐_옛_주문.tsv"; } | awk -F'\t' '{if (!($1 in a)) o[++n] = $1; a[$1] = a[$1] (a[$1] ? ", " : "") $2} END {for (i = 1; i <= n; i++) print o[i] "\t" a[o[i]]}' > "$OUT/옛주문.txt"
 awk -F'\t' '$1 ~ /^[A-Za-z0-9-]+$/ {print "SELECT ORDER_NO, ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_NO = \047" $1 "\047;"}' "$OUT/옛주문.txt" | root > "$OUT/지금상태.txt" || exit 1
 awk -F'\t' 'FILENAME == ARGV[1] {s[$1] = $2; next} {print $1 "\t되살린 DB의 상태 " ($1 in s ? s[$1] : "없음") "\t" $2 "\t[고객 화면을 열기 전에 보류를 걸고 하나씩 맞춤]"}' "$OUT/지금상태.txt" "$OUT/옛주문.txt" > "$OUT/열기전_막을_주문.tsv"
 echo "고객 화면을 열기 전에 막을 옛 주문 $(wc -l < "$OUT/열기전_막을_주문.tsv" | tr -d ' ')건: $OUT/열기전_막을_주문.tsv"
  echo "이 도구는 아무것도 넣거나 고치지 않음"; }
c=${1:-}; shift || true; case "$c" in check|block|verify|release|notice|lost|approve|gate|compare) "$c" "$@";; *) sed -n '2,19p' "$0"; exit 2;; esac
