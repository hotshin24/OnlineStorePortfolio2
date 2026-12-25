"""상품 알림 신청 V99~V101을 실제 MySQL에서 확인한다 (Docker나 GitHub, 약 1분). 9번 세션
C-402 A의 조건: 대상 식별, 중복 발송 방지, 신청 취소, 탈퇴. 종류별 수신 설정은 회원 개인 설정 표가 없어 여기서 확인하지 않는다.
사용: python3 tools/pdfgen/ddl/next/test_wishlist_db.py"""
import os, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:700]}', flush=True)
m = V.start(); U = 'SET NAMES utf8mb4; SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; START TRANSACTION; '; R_ = 'MBR_PRODUCT_NOTIFICATION_REQUEST'
def one(q): return m.run(q)[0].strip()
def do(name, q):
    e = m.run(U + q + ' COMMIT;')[1]; say(name, not e, e)
try:
    er = [(os.path.basename(f), x) for f in VN.vfiles() for x in m.run(open(f, encoding='utf-8').read())[1][:2]]; say('V 파일 전부 오류 0', not er, er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; say(f'테스트 데이터 {n}행 오류 0', not e, e[:3])
    ids = one("SELECT GROUP_CONCAT(MEMBER_ID) FROM (SELECT MEMBER_ID FROM MBR_MEMBER ORDER BY MEMBER_ID LIMIT 4) x;").split(',')
    do('같은 사이즈를 기다리는 신청', f"DELETE FROM {R_}; INSERT INTO {R_} (MEMBER_ID, NOTIFICATION_REQUEST_TYPE_CD, STYLE_COLOR_ID, SKU_ID, REQUESTED_AT, REQUEST_SOURCE_CD, STATUS_CHANGED_AT, DELETE_DUE_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES "
       + ', '.join(f"({x}, 'RESTOCK', 2, 3, NOW(6) - INTERVAL {10 - i} MINUTE, 'PRODUCT_DETAIL', NOW(6), NOW(6) + INTERVAL 90 DAY, 'MEMBER', '{x}')" for i, x in enumerate(ids)) + ';')
    # 입고가 겹쳐 두 배치가 함께 잡는다. 잡은 채로 2초를 기다려 서로 겹치게 한다
    CLAIM = U + (f"CREATE TEMPORARY TABLE PICK (ID BIGINT PRIMARY KEY); INSERT INTO PICK SELECT PRODUCT_NOTIFICATION_REQUEST_ID FROM {R_} WHERE SKU_ID = 3 AND STYLE_COLOR_ID = 2 AND REQUEST_STATUS_CD = 'WAITING' ORDER BY REQUESTED_AT LIMIT 2 FOR UPDATE SKIP LOCKED;"
                 "DO SLEEP(2);" f"UPDATE {R_} SET REQUEST_STATUS_CD = 'SEND_REQUESTED', STATUS_CHANGED_AT = NOW(6), SOURCE_STOCK_LEDGER_ID = 1, NOTIFICATION_SEND_ID = 9000 + PRODUCT_NOTIFICATION_REQUEST_ID WHERE PRODUCT_NOTIFICATION_REQUEST_ID IN (SELECT ID FROM PICK) AND REQUEST_STATUS_CD = 'WAITING';"
                 "SELECT GROUP_CONCAT(ID ORDER BY ID) FROM PICK; COMMIT;")
    with ThreadPoolExecutor(2) as ex: r = list(ex.map(lambda _x: m.run(CLAIM), range(2)))
    got = [x for o, _e in r for x in o.strip().split(',') if x and x != 'NULL']
    say(f'두 배치가 동시에 잡아도 한 신청은 한 번만: {[o.strip() for o, _e in r]}', len(got) == len(set(got)) == len(ids) and not any(e for _o, e in r), r)
    o = one(f"SELECT COUNT(*) FROM {R_} WHERE REQUEST_STATUS_CD = 'SEND_REQUESTED';"); say('모두 발송 요청으로 바뀜', o == str(len(ids)), o)
    a = got[0]
    do('다시 신청하면 같은 행이 대기로 돌아감', f"UPDATE {R_} SET REQUEST_STATUS_CD = 'WAITING', NOTIFICATION_SEND_ID = NULL, SOURCE_STOCK_LEDGER_ID = NULL, REQUESTED_AT = NOW(6), STATUS_CHANGED_AT = NOW(6), DELETE_DUE_AT = NOW(6) + INTERVAL 90 DAY WHERE PRODUCT_NOTIFICATION_REQUEST_ID = {a};")
    m.run(f"UPDATE {R_} SET REQUEST_STATUS_CD = 'SENT', NOTIFICATION_SENT_AT = NOW(6) WHERE PRODUCT_NOTIFICATION_REQUEST_ID = {a} AND NOTIFICATION_SEND_ID = 9000 + {a};")
    o = one(f"SELECT REQUEST_STATUS_CD FROM {R_} WHERE PRODUCT_NOTIFICATION_REQUEST_ID = {a};"); say('늦게 온 옛 발송 결과가 새 신청을 바꾸지 못함', o == 'WAITING', o)
    do('발송 결과 반영', f"UPDATE {R_} SET REQUEST_STATUS_CD = 'SENT', NOTIFICATION_SENT_AT = NOW(6), DELETE_DUE_AT = NOW(6) + INTERVAL 30 DAY WHERE PRODUCT_NOTIFICATION_REQUEST_ID = {got[1]} AND NOTIFICATION_SEND_ID = 9000 + {got[1]};")
    do('취소와 탈퇴는 행을 지움', f"DELETE FROM {R_} WHERE PRODUCT_NOTIFICATION_REQUEST_ID = {a}; DELETE FROM {R_} WHERE MEMBER_ID = {ids[1]}; DELETE FROM MBR_WISHLIST_ITEM WHERE MEMBER_ID = {ids[1]};")
    p = one("EXPLAIN FORMAT=TREE SELECT PRODUCT_NOTIFICATION_REQUEST_ID FROM MBR_PRODUCT_NOTIFICATION_REQUEST WHERE SKU_ID = 3 AND STYLE_COLOR_ID = 2 AND REQUEST_STATUS_CD = 'WAITING' ORDER BY REQUESTED_AT LIMIT 100;")
    say('보낼 신청을 인덱스 순서로 읽음(정렬 없음)', 'SKU_STATUS' in p and 'Sort' not in p, p)
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('실패', fail); sys.exit(1 if fail else 0)
