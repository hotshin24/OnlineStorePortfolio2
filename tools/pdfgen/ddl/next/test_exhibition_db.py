"""기획전 V102~V104를 실제 MySQL에서 확인한다 (Docker나 GitHub, 약 1분). 9번 세션
PM-406 A의 조건 13: 등록, 결재, 예약 게시, 종료, 게시 이력, 긴급 숨김, 다시 게시할 때 승인.
사용: python3 tools/pdfgen/ddl/next/test_exhibition_db.py"""
import os, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:700]}', flush=True)
m = V.start(); U = 'SET NAMES utf8mb4; SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; START TRANSACTION; '; X, H = 'PRM_EXHIBITION', 'PRM_DISPLAY_PUBLISH_HIST'
def one(q): return m.run(q)[0].strip()
def do(name, q):
    e = m.run(U + q + ' COMMIT;')[1]; say(name, not e, e)
def no(name, q, ck):
    e = m.run(U + q + ' COMMIT;')[1]; say(name, bool(e) and ck in str(e), e or '막지 못함')
APPROVE = f"UPDATE {X} SET DISPLAY_STATUS_CD = 'SCHEDULED', APPROVED_BY_ADMIN_USER_ID = 3, APPROVED_AT = NOW(6), STATUS_CHANGED_AT = NOW(6) WHERE EXHIBITION_ID = 900 AND DISPLAY_STATUS_CD = 'IN_REVIEW'; "
ASK = f"UPDATE {X} SET DISPLAY_STATUS_CD = 'IN_REVIEW', REVIEW_REQUESTED_AT = NOW(6), REVOCATION_REASON_CN = NULL, REJECTION_REASON_CN = NULL, APPROVED_BY_ADMIN_USER_ID = NULL, APPROVED_AT = NULL, STATUS_CHANGED_AT = NOW(6) WHERE EXHIBITION_ID = 900; "
def pub(ver, why, items): return (f"SELECT EXHIBITION_ID FROM {X} WHERE EXHIBITION_ID = 900 FOR UPDATE; UPDATE {H} SET PUBLISH_END_AT = NOW(6), PUBLISH_END_REASON_CD = 'NEW_VERSION', RETAIN_UNTIL_AT = NOW(6) + INTERVAL 7 MONTH WHERE OPEN_VERSION_KEY_VAL = 'E:900'; "
    f"INSERT INTO {H} (EXHIBITION_ID, PUBLISH_VER, PUBLISH_START_AT, PUBLISH_CHANGE_REASON_CD, CHANGED_ITEM_KEY_JSON, CONTENT_JSON, CONTENT_HASH, WRITTEN_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, CREATED_BY_TYPE_CD, CREATED_BY) "
    f"VALUES (900, {ver}, NOW(6), '{why}', {items}, '{{}}', UNHEX(SHA2('{ver}', 256)), 7, 3, NOW(6), 'BATCH', 'PRM_DISPLAY_PUBLISH'); UPDATE {X} SET DISPLAY_STATUS_CD = 'PUBLISHED', STATUS_CHANGED_AT = NOW(6) WHERE EXHIBITION_ID = 900 AND DISPLAY_STATUS_CD = 'SCHEDULED'; ")
try:
    er = [(os.path.basename(f), x) for f in VN.vfiles() for x in m.run(open(f, encoding='utf-8').read())[1][:2]]; say('V 파일 전부 오류 0', not er, er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; say(f'테스트 데이터 {n}행 오류 0', not e, e[:3])
    do('등록', f"INSERT INTO {X} (EXHIBITION_ID, EXHIBITION_NO, EXHIBITION_TYPE_CD, EXHIBITION_NM, CUSTOMER_DISPLAY_NM, DISPLAY_START_AT, DISPLAY_STATUS_CD, STATUS_CHANGED_AT, WRITTEN_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) "
       "VALUES (900, 'EXH2612-0900', 'SALE', '시험', '시험', NOW(6) + INTERVAL 1 DAY, 'DRAFT', NOW(6), 7, 'ADMIN', '7');")
    do('검수 요청과 다른 관리자의 승인, 예약', ASK + APPROVE)
    with ThreadPoolExecutor(2) as ex: r = list(ex.map(lambda _x: m.run(U + pub(1, 'INITIAL', 'NULL').replace("FOR UPDATE; ", "FOR UPDATE; DO SLEEP(1); ") + 'COMMIT;'), range(2)))
    k = one(f"SELECT COUNT(*) FROM {H} WHERE EXHIBITION_ID = 900;"); say('공개 작업이 두 번 겹쳐도 게시 버전은 하나', k == '1' and sum(bool(e) for _o, e in r) == 1, (k, r))
    do('공개 중에 고쳐 검수를 기다림', ASK); k = one(f"SELECT PUBLISH_VER FROM {H} WHERE OPEN_VERSION_KEY_VAL = 'E:900';"); say('그동안 고객은 승인된 버전 1을 봄', k == '1', k)
    do('다시 승인하면 버전 2로 바뀜', APPROVE + pub(2, 'WORDING_CHANGE', "'[\"name\"]'"))
    do('긴급 숨김', f"UPDATE {X} SET DISPLAY_STATUS_CD = 'EMERGENCY_HIDDEN', REVOCATION_REASON_CN = '가격 오류', APPROVED_BY_ADMIN_USER_ID = NULL, APPROVED_AT = NULL, STATUS_CHANGED_AT = NOW(6) WHERE EXHIBITION_ID = 900 AND DISPLAY_STATUS_CD = 'PUBLISHED'; "
       f"UPDATE {H} SET PUBLISH_END_AT = NOW(6), PUBLISH_END_REASON_CD = 'EMERGENCY_HIDDEN', RETAIN_UNTIL_AT = NOW(6) + INTERVAL 7 MONTH WHERE OPEN_VERSION_KEY_VAL = 'E:900'; "
       "INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, BEFORE_STATUS_CD, AFTER_STATUS_CD, STATUS_CHANGE_REASON_CN, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('PRM_EXHIBITION', 900, 'DISPLAY_STATUS_CD', 'PUBLISHED', 'EMERGENCY_HIDDEN', '가격 오류', NOW(6), 'ADMIN', '7');")
    k = one(f"SELECT COUNT(*) FROM {H} WHERE OPEN_VERSION_KEY_VAL = 'E:900';"); say('고객에게 보이는 버전이 없음', k == '0', k)
    no('승인 없이 공개로 되돌리지 못함', f"UPDATE {X} SET DISPLAY_STATUS_CD = 'PUBLISHED', REVOCATION_REASON_CN = NULL WHERE EXHIBITION_ID = 900;", 'CK_PRM_EXHIBITION_APPROVAL')
    do('검수와 승인을 다시 거쳐 공개', ASK + APPROVE + pub(3, 'REPUBLISHED', "'[]'"))
    k = one(f"SELECT GROUP_CONCAT(CONCAT(PUBLISH_VER, COALESCE(PUBLISH_END_REASON_CD, '진행 중')) ORDER BY PUBLISH_VER) FROM {H} WHERE EXHIBITION_ID = 900;"); say('게시 이력 3개가 남음', k == '1NEW_VERSION,2EMERGENCY_HIDDEN,3진행 중', k)
    no('기획전을 가리키는 할인 정책이 있으면 지우지 못함', "UPDATE PRM_DISCOUNT_POLICY SET EXHIBITION_ID = 900 LIMIT 1; DELETE FROM PRM_EXHIBITION WHERE EXHIBITION_ID = 900;", 'FK_PRM_DISCOUNT_POLICY_EXHIBITION_ID')
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('실패', fail); sys.exit(1 if fail else 0)
