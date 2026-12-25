"""주문 10년 삭제를 실제 MySQL에서 테스트 데이터의 모든 주문으로 돌린다 (Docker 차례 안에서, 약 1분).
① 주문마다 하나만 지우고 되돌림: 오류 없이 DELETED 또는 REFERENCED ② 번호 순·거꾸로 모두 지움: 남은 주문이 0이고, 값으로 가리키는 표(REFS)에 끊긴 참조가 없음
③ 단계를 하나씩 뺀 프로시저로 ②를 다시 하면 오류나 끊긴 참조가 나옴 (이 시험이 단계를 정말 보는지)
사용: python3 tools/pdfgen/ddl/next/test_purge_db.py"""
import os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE); sys.path.insert(0, os.path.dirname(HERE))
import purge as P, testdata_sql as TS, verify as V, verify_next as VN
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:600]}', flush=True)
TMP = 'DROP TEMPORARY TABLE IF EXISTS TMP_ORD10_SHIPMENT; CREATE TEMPORARY TABLE TMP_ORD10_SHIPMENT (SHIPMENT_ID BIGINT PRIMARY KEY) ENGINE = InnoDB;'
# 알림 발송이 주문을 가리키면 건너뛰므로 먼저 지운다 (보관 기한이 더 짧아 실제로도 먼저 지워진다)
CLEAN = 'SET FOREIGN_KEY_CHECKS=0; DELETE FROM SYS_NOTIFICATION_SEND WHERE ORDER_ID IS NOT NULL; SET FOREIGN_KEY_CHECKS=1;' + \
        "DELETE FROM PRM_REVIEW_MEDIA; DELETE FROM PRM_REVIEW_REPORT WHERE REPORT_RESULT_CD = 'PENDING'; UPDATE PRM_REVIEW_MODERATION SET OBJECTION_AT = NULL, OBJECTION_CN = NULL WHERE OBJECTION_RESULT_CD IS NULL;"   # 상품평 사진과 심사는 끝난 것으로 둔다. 남은 경우는 아래에서 따로 본다
def dangling():
    q = []
    for c, p in P.REFS:
        if not c.startswith('DLV_'): continue   # 마케팅 표는 합칠 때 칸 이름과 함께 더한다
        k = {'ORD_ORDER': 'ORDER_ID', 'CLM_CLAIM': 'CLAIM_ID', 'CLM_CLAIM_ITEM': 'CLAIM_ITEM_ID'}[p]
        q.append(f"SELECT CONCAT('끊긴 참조 {c}.{k} ', COUNT(*)) FROM {c} x WHERE NOT EXISTS (SELECT 1 FROM {p} y WHERE y.{k} = x.{k}) HAVING COUNT(*) > 0;")
    q.append("SELECT CONCAT('끊긴 상품평 이력 ', COUNT(*)) FROM SYS_STATUS_HIST h WHERE h.TARGET_TABLE_NM = 'PRM_REVIEW' AND NOT EXISTS (SELECT 1 FROM PRM_REVIEW r WHERE r.REVIEW_ID = h.TARGET_ROW_ID) HAVING COUNT(*) > 0;")
    return ''.join(q)
def sweep(m, ids, twice=True):
    s = 'SET NAMES utf8mb4;' + TMP + 'START TRANSACTION;' + CLEAN + ''.join(f"CALL ORD_TEN_YEAR_PURGE_ONE({i}, @r, @n);" for i in (ids + ids if twice else ids))
    o, e = m.run(s + "SELECT CONCAT('남은 주문 ', COUNT(*)) FROM ORD_ORDER;" + dangling() + 'ROLLBACK;'); return o.strip().split('\n'), e
def install(m, steps):
    _o, e = m.run(f'SET NAMES utf8mb4;\nDROP PROCEDURE {P.PROC};\nDELIMITER $$\n{P.assemble(steps)}DELIMITER ;\n'); return e
m = V.start()
try:
    m.run('SET GLOBAL event_scheduler = OFF;', db=None)   # 만드는 즉시 도는 이벤트가 실행 기록 번호를 먼저 쓰지 않게
    er = [(os.path.basename(f), x) for f in VN.vfiles() for x in m.run(open(f, encoding='utf-8').read())[1][:2]]; say('V 파일 전부 오류 0', not er, er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; say(f'테스트 데이터 {n}행 오류 0', not e, e[:2])
    ids = [int(x) for x in m.run('SELECT ORDER_ID FROM ORD_ORDER ORDER BY 1;')[0].split()]; print('   테스트 주문', len(ids))
    for i in ids:
        o, e = m.run('SET NAMES utf8mb4;' + TMP + 'START TRANSACTION;' + CLEAN + f'CALL ORD_TEN_YEAR_PURGE_ONE({i}, @r, @n); SELECT @r;' + dangling() + 'ROLLBACK;')
        say(f'주문 {i} 하나만: {o.strip()}', not e and o.strip() in ('DELETED', 'REFERENCED'), (o, e))
    for nm, x in (('번호 순', ids), ('거꾸로', ids[::-1])):
        o, e = sweep(m, x); say(f'{nm}으로 모두 지움', not e and o == ['남은 주문 0'], (o, e))
    # 다른 주문의 회수 상품이 주문 1의 회수 상품을 가리키면 주문 1은 건너뛰어야 한다. 테스트 데이터에는 이런 행이 없어 여기서 만든다
    CROSSED = "UPDATE DLV_PICKUP_REQUEST SET ORDER_ID = 2 WHERE PICKUP_REQUEST_ID = 2; UPDATE DLV_PICKUP_REQUEST_ITEM SET ORIGIN_PICKUP_REQUEST_ITEM_ID = 1 WHERE PICKUP_REQUEST_ITEM_ID = 2;"
    def crossed():
        o, e = m.run('SET NAMES utf8mb4;' + TMP + 'START TRANSACTION;' + CLEAN + CROSSED + 'CALL ORD_TEN_YEAR_PURGE_ONE(1, @r, @n); SELECT @r; ROLLBACK;'); return o.strip(), e
    r = crossed(); say('다른 주문의 회수가 가리키면 주문 1을 건너뜀', r == ('REFERENCED', []), r)
    # 상품평: 사진, 처리 전 신고, 답하지 않은 이의, 진행 중인 임시조치가 남으면 그 주문만 건너뛰고, 모두 끝나면 숨긴 리뷰도 지운다
    rid, oid = m.run('SELECT r.REVIEW_ID, i.ORDER_ID FROM PRM_REVIEW r JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = r.ORDER_ITEM_ID ORDER BY 1 LIMIT 1;')[0].split()
    HID = (f"INSERT INTO PRM_REVIEW_MODERATION (REVIEW_MODERATION_ID, REVIEW_ID, MODERATION_SN, MODERATION_TRIGGER_CD, HIDDEN_REASON_CD, HIDDEN_REASON_CN, HIDDEN_AT, HIDDEN_BY_ADMIN_USER_ID, RIGHTS_REQUEST_RECEIVED_AT, TEMP_MEASURE_END_AT, OBJECTION_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
           f" VALUES (91, {rid}, 91, {{}}, 'SYSTEM', 'TEST'); UPDATE PRM_REVIEW SET REVIEW_STATUS_CD = 'HIDDEN', CURRENT_REVIEW_MODERATION_ID = 91 WHERE REVIEW_ID = {rid};")
    CASES = {
        '사진이 남음': "INSERT INTO PRM_REVIEW_MEDIA SELECT * FROM KEEP_MEDIA;",
        '처리 전 신고': f"UPDATE PRM_REVIEW_REPORT SET REPORT_RESULT_CD = 'PENDING', PROCESSED_AT = NULL, PROCESSED_BY_ADMIN_USER_ID = NULL, PROCESS_COMMENT_CN = NULL, REPORTER_NOTIFIED_AT = NULL WHERE REVIEW_ID = {rid};",
        '답하지 않은 이의': HID.format("'ADMIN', 'ABUSIVE', NULL, NOW(6) - INTERVAL 1 DAY, 7, NULL, NULL, NOW(6)"),
        '진행 중인 임시조치': HID.format("'RIGHTS_REQUEST', 'RIGHTS_INFRINGEMENT_TEMP', '전화 요청', NOW(6), 7, NOW(6) - INTERVAL 1 HOUR, NOW(6) + INTERVAL 29 DAY, NULL"),
        '이의 없는 숨김': HID.format("'ADMIN', 'ABUSIVE', NULL, NOW(6), 7, NULL, NULL, NULL"),
    }
    e = m.run("CREATE TABLE KEEP_MEDIA AS SELECT * FROM PRM_REVIEW_MEDIA;")[1]; o = m.run(f"SELECT COUNT(*) FROM KEEP_MEDIA WHERE REVIEW_ID = {rid}; SELECT COUNT(*) FROM PRM_REVIEW_REPORT WHERE REVIEW_ID = {rid};")[0].split()
    say('시험할 사진과 신고가 테스트 데이터에 있음', not e and all(int(x) for x in o), (o, e))
    def review(nm):
        o, e = m.run('SET NAMES utf8mb4;' + TMP + 'START TRANSACTION;' + CLEAN + CASES[nm] + f'CALL ORD_TEN_YEAR_PURGE_ONE({oid}, @r, @n); SELECT @r; ROLLBACK;'); return o.strip(), e
    WANT = {k: ('DELETED' if k == '이의 없는 숨김' else 'REFERENCED', []) for k in CASES}
    for nm in CASES: r = review(nm); say(f'상품평 {nm}: 주문 {oid} → {r[0]}', r == WANT[nm], r)
    for i, st in enumerate(P.STEPS):
        e0 = install(m, P.STEPS[:i] + P.STEPS[i + 1:]); r = [sweep(m, x, False) for x in (ids, ids[::-1])]
        say(f'단계 "{st[0]}"를 빼면 탈이 남', not e0 and (any(e or len(o) > 1 for o, e in r) or crossed() != ('REFERENCED', []) or any(review(k) != WANT[k] for k in CASES)), (e0, r))
    install(m, P.STEPS)
    # V52: 합친 접수의 개인정보, 취소된 회수 요청
    N = [0]
    def job(cd):
        N[0] += 1; o0 = m.run(f"SELECT MIN(r.BATCH_RUN_ID) FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = '{cd}' AND r.CREATED_AT > NOW(6) - INTERVAL 1 HOUR;")[0].strip()
        o, e = m.run(f"SET NAMES utf8mb4; CALL {cd}_RUN(" + ("'SCHEDULED', NULL, CURDATE(), NULL" if o0 in ('', 'NULL') else f"'RERUN', 7, CURDATE(), {o0}") + ');')
        r = m.run(f"SELECT CONCAT_WS(' ', BATCH_RUN_STATUS_CD, ERROR_SUMMARY_CN, RESULT_SUMMARY_JSON) FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = '{cd}' ORDER BY BATCH_RUN_ID DESC LIMIT 1;")[0].strip()
        return r, e
    due = lambda i: f"UPDATE ORD_ORDER_DETAIL SET PII_RETENTION_BASE_DT = CURDATE() - INTERVAL 5 YEAR - INTERVAL 1 DAY, PII_RETENTION_END_DT = CURDATE() - INTERVAL 1 DAY WHERE ORDER_ID = {i};"
    _o, e = m.run('UPDATE DLV_PICKUP_REQUEST SET ORDER_ID = 2, CURRENT_PICKUP_ID = 1 WHERE PICKUP_REQUEST_ID = 2;' + due(1)); say('합친 접수 준비', not e, e)
    left = "SELECT GROUP_CONCAT(x ORDER BY x) FROM (SELECT CONCAT('요청', PICKUP_REQUEST_ID) x FROM DLV_PICKUP_REQUEST WHERE SENDER_NM IS NOT NULL OR DETAIL_ADDRESS_ENC IS NOT NULL OR SENDER_MOBILE_PHONE_NUMBER_ENC IS NOT NULL OR PII_PURGED_AT IS NULL UNION ALL SELECT CONCAT('접수', PICKUP_ID) FROM DLV_PICKUP WHERE SENDER_NM IS NOT NULL OR PICKUP_REQUEST_ENC IS NOT NULL OR PII_PURGED_AT IS NULL) t;"
    r = job('ORD_PII_PURGE'); o = m.run('SET NAMES utf8mb4;' + left)[0].strip(); say('주문 1의 날: 요청 1만 비우고 합친 접수 1은 기다림', not r[1] and r[0].startswith('SUCCEEDED') and o == '요청2,접수1,접수2,접수3', (r, o))
    m.run(due(2)); r = job('ORD_PII_PURGE'); o = m.run('SET NAMES utf8mb4;' + left)[0].strip(); say('마지막 주문 2의 날: 접수까지 모두 비움', not r[1] and r[0].startswith('SUCCEEDED') and o == 'NULL', (r, o))
    cp = lambda i, at, pk: (f"DROP TEMPORARY TABLE IF EXISTS T1; CREATE TEMPORARY TABLE T1 SELECT * FROM DLV_PICKUP_REQUEST WHERE PICKUP_REQUEST_ID = 1; UPDATE T1 SET PICKUP_REQUEST_ID = {i}, PICKUP_REQUEST_KEY_VAL = 'T:{i}', PICKUP_REQUEST_STATUS_CD = 'CANCELED',"
        f" PICKUP_REQUEST_CANCEL_REASON_CD = 'CLAIM_WITHDRAWN', STATUS_CHANGED_AT = {at}, CURRENT_PICKUP_ID = {pk}; INSERT INTO DLV_PICKUP_REQUEST SELECT * FROM T1;"
        f"INSERT INTO DLV_PICKUP_STATUS_HIST (PICKUP_REQUEST_ID, TARGET_ROW_VER, HISTORY_EVENT_TYPE_CD, AFTER_STATUS_CD, PICKUP_STATUS_CHANGE_REASON_CD, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ({i}, 0, 'CREATED', 'PICKUP_READY', 'PICKUP_REQUEST_CREATED', NOW(6), 'SYSTEM', 't');")
    _o, e = m.run(cp(91, 'CURDATE() - INTERVAL 5 YEAR - INTERVAL 1 SECOND', 'NULL') + cp(92, 'CURDATE() - INTERVAL 5 YEAR', 'NULL') + cp(93, 'CURDATE() - INTERVAL 6 YEAR', '1')); say('취소된 요청 준비', not e, e)
    r = job('DLV_CANCELED_REQUEST_PURGE'); o = m.run('SELECT GROUP_CONCAT(PICKUP_REQUEST_ID ORDER BY 1) FROM DLV_PICKUP_REQUEST WHERE PICKUP_REQUEST_ID > 90;')[0].strip()
    say('5년 지난 것만 지우고, 딱 5년과 접수가 있는 것은 남김', not r[1] and '"deletedPickupRequests": 1' in r[0] and o == '92,93', (r, o))
    # V53: 2028-02-01에 도는 것처럼 세션 시각을 옮겨 파티션을 더하고 지운다 (12개월 지난 2026-12, 2027-01을 지우고 2028-05까지 더함)
    _o, e = m.run("SET NAMES utf8mb4; SET TIMESTAMP = UNIX_TIMESTAMP('2028-02-01 01:00:00'); CALL PARTITION_MAINTENANCE_RUN('SCHEDULED', NULL, CURDATE(), NULL);")
    o = m.run("SELECT CONCAT_WS(' ', BATCH_RUN_STATUS_CD, ERROR_SUMMARY_CN, RESULT_SUMMARY_JSON) FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'PARTITION_MAINTENANCE' ORDER BY BATCH_RUN_ID DESC LIMIT 1;")[0].strip()
    want = all(f'"{t}": {{"added": 13, "dropped": 2}}' in o for t in ('DLV_COURIER_INTERFACE_LOG', 'DLV_SHIPMENT_TRACKING_EVENT', 'DLV_PICKUP_TRACKING_EVENT'))
    want = want and '"PAY_PG_API_LOG": {"added": 13, "dropped": 2}' in o and '"PAY_PG_METRIC_5MIN": {"added": 13, "dropped": 0}' in o   # 결제 집계는 3년이라 지우지 않음
    say('파티션: 10개 표 모두 성공, 12개월 표는 13개 더하고 2개 지움, 3년 표는 지우지 않음', not e and o.startswith('SUCCEEDED') and o.count('"added"') == 10 and want, (e, o))
finally: V.stop() if hasattr(V, 'stop') else os.system(f'docker rm -fv {V.NAME} >/dev/null 2>&1')
print('실패', fail); sys.exit(1 if fail else 0)
