"""회원 개인 설정 V270~V272을 실제 MySQL에서 확인한다 (Docker나 GitHub, 약 3분). 17번 세션
회원 50만 명이 이미 있는 DB에 얹는 시간, 두 번 실행해도 안전한지, 휴면은 넣고 탈퇴 확정은 빼는지, 저장 결제수단을 지우면 칸만 비는지.
사용: python3 tools/pdfgen/ddl/next/test_setting_db.py"""
import os, subprocess, sys, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
fail = 0; S = 'MBR_MEMBER_SETTING'; BIG = 500000
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:700]}', flush=True)
m = V.start()
def one(q): return m.run(q)[0].strip()
no = lambda f: int(os.path.basename(f)[1:].split('__')[0]); load = lambda f: m.run(open(f, encoding='utf-8').read())[1]
try:
    fs = sorted(VN.vfiles(), key=no); er = [(os.path.basename(f), e) for f in fs if no(f) < 270 for e in load(f)[:2]]; say('V269까지 오류 0', not er, er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); m.run(sql, force=True)   # 뒤 V 파일의 표는 아직 없어 그 행만 오류다
    m.run('SET GLOBAL group_concat_max_len = 100000;', db=None)
    cs = one("SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'MBR_MEMBER' AND EXTRA NOT LIKE '%VIRTUAL%' AND EXTRA NOT LIKE '%STORED%';").split(',')
    o = dict(MEMBER_ID='1000000 + n', MEMBER_NO="CONCAT('M9', LPAD(n, 9, '0'))", ANALYTICS_IDENTIFIER_VAL='UUID()', CI_HASH="UNHEX(SHA2(CONCAT('t', n), 256))")
    e = m.run(f"SET SESSION cte_max_recursion_depth = {BIG + 1}; INSERT INTO MBR_MEMBER ({', '.join(cs)}) WITH RECURSIVE k (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM k WHERE n < {BIG}) SELECT {', '.join(o.get(c, 'b.' + c) for c in cs)} FROM k JOIN MBR_MEMBER b ON b.MEMBER_ID = 1;")[1]; say(f'회원 {BIG:,}명 준비', not e, e)
    e = m.run("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'DORMANT', DORMANT_CONVERTED_AT = NOW(6), DORMANT_RELEASED_AT = NULL, DORMANT_NOTICE_PROCESSED_AT = NOW(6) - INTERVAL 30 DAY, LAST_ACTIVITY_AT = NOW(6) - INTERVAL 1 YEAR WHERE MEMBER_ID = 1000001;")[1]; print('  휴면으로 바꾸기', e or '됨', flush=True)
    before = one("SELECT CONCAT(COUNT(*), '/', SUM(MEMBER_STATUS_CD = 'WITHDRAWN')) FROM MBR_MEMBER;"); al, wd = map(int, before.split('/'))
    for f in (f for f in fs if 270 <= no(f) <= 272):
        t = time.time(); e = load(f); say(f'{os.path.basename(f)}: {time.time() - t:.1f}초, 오류 0', not e, e)
    g = one(f'SELECT COUNT(*) FROM {S};'); say(f'탈퇴 확정 {wd}명을 뺀 모두에게 1행: {g}', wd >= 1 and int(g) == al - wd, (g, al, wd))
    g = one(f"SELECT CONCAT(SUM(m.MEMBER_STATUS_CD = 'DORMANT'), '/', SUM(m.MEMBER_STATUS_CD = 'WITHDRAWN')) FROM {S} s JOIN MBR_MEMBER m USING (MEMBER_ID);"); say('휴면은 있고 탈퇴 확정은 없음', g == '1/0', g)
    g = one(f"SELECT COUNT(*) FROM {S} WHERE COALESCE(PAYMENT_PIN_HASH, PAYMENT_PIN_CHANGED_AT, PAYMENT_PIN_LOCKED_AT, LAST_SAVED_PAYMENT_METHOD_ID, CASH_RECEIPT_PURPOSE_CD, CASH_RECEIPT_IDENTIFIER_NUMBER_ENC, REFUND_BANK_CD, REFUND_ACCOUNT_NUMBER_ENC, REFUND_ACCOUNT_HOLDER_NM, REFUND_ACCOUNT_VERIFIED_AT, HEIGHT_CM_VAL, WEIGHT_KG_VAL, USUAL_TOP_SIZE_CD, USUAL_BOTTOM_SIZE_CD, USUAL_WAIST_SIZE_CD, USUAL_SHOE_SIZE_CD) IS NOT NULL;"); say('아직 쓰지 않는 칸은 모두 비어 있음', g == '0', g)
    m.run(f"UPDATE {S} SET RESTOCK_NOTIFICATION_YN = 'N' WHERE MEMBER_ID = 1; DELETE FROM {S} WHERE MEMBER_ID = 1000002;")
    t = time.time(); e = load(next(f for f in fs if no(f) == 272)); g = one(f"SELECT CONCAT(COUNT(*), '/', (SELECT RESTOCK_NOTIFICATION_YN FROM {S} WHERE MEMBER_ID = 1)) FROM {S};"); say(f'두 번 실행({time.time() - t:.1f}초): 빠진 행만 채우고 회원이 바꾼 값은 그대로', not e and g == f'{al - wd}/N', (e, g))
    e = m.run(f"UPDATE {S} SET LAST_SAVED_PAYMENT_METHOD_ID = 1 WHERE MEMBER_ID = 1; DELETE FROM MBR_SAVED_PAYMENT_METHOD WHERE SAVED_PAYMENT_METHOD_ID = 1;")[1]; g = one(f"SELECT CONCAT(COUNT(*), '/', SUM(LAST_SAVED_PAYMENT_METHOD_ID IS NULL)) FROM {S} WHERE MEMBER_ID = 1;"); say('저장 결제수단을 지우면 칸만 비고 행은 남음', not e and g == '1/1', (e, g))
    m.run('DELETE FROM PRM_DISPLAY_EXCEPTION WHERE DISPLAY_CATEGORY_ID IS NOT NULL; SET FOREIGN_KEY_CHECKS = 0; DELETE FROM SCM_PURCHASE_ORDER_LINE WHERE FABRIC_ID IS NOT NULL; SET FOREIGN_KEY_CHECKS = 1;')   # 뒤 파일이 만드는 메뉴와 원단을 가리키는 예시 행. 그때는 있을 수 없는 행이라 있으면 V290과 V296이 멈춘다
    er = [(os.path.basename(f), e) for f in fs if no(f) > 272 for e in load(f)[:2]]; say('뒤 V 파일 오류 0', not er, er)
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('실패', fail); sys.exit(1 if fail else 0)
