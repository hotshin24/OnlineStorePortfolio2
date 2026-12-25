"""3차 V95~V104의 동시 처리와 규칙이 빈 곳을 실제 MySQL에서 확인한다 (Docker나 GitHub, 약 2분). 17번 세션
서버가 아직 없어, 서버가 쓸 문장을 두 연결에서 겹쳐 실행한다. 서버를 만든 뒤에는 서버 시험을 따로 해야 한다.
사용: python3 tools/pdfgen/ddl/next/test_p3_concurrent_db.py"""
import os, subprocess, sys, time
from concurrent.futures import ThreadPoolExecutor
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:700]}', flush=True)
m = V.start(); U = 'SET NAMES utf8mb4; SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; START TRANSACTION; '
def one(q): return m.run(q)[0].strip()
def do(name, q):
    e = m.run(U + q + ' COMMIT;')[1]; say(name, not e, e)
def both(a, b, gap=1.0):   # b를 gap초 늦게 시작한다. a는 안에서 3초를 기다려 겹치게 한다
    def late(): time.sleep(gap); return m.run(U + b + ' COMMIT;')
    with ThreadPoolExecutor(2) as ex: x = ex.submit(m.run, U + a + ' COMMIT;'); y = ex.submit(late); return x.result(), y.result()
W = 'DO SLEEP(3); '; Q, N = 'CLM_INQUIRY', 'MBR_PRODUCT_NOTIFICATION_REQUEST'
def inquiry(i, st, more=''):
    return (f"INSERT INTO {Q} (INQUIRY_ID, INQUIRY_NO, INQUIRY_KIND_CD, INQUIRY_TYPE_CD, REQUEST_CHANNEL_CD, SALES_CHANNEL_CD, RECEIVED_AT, INQUIRY_TITLE_NM, MEMBER_ID, INQUIRY_STATUS_CD, STATUS_CHANGED_AT, ANSWERED_AT, CREATED_BY_TYPE_CD, CREATED_BY) "
            f"VALUES ({i}, 'Q20261201-{i:06d}', 'GENERAL', 'PAYMENT_REFUND', 'CUSTOMER_SCREEN', 'PC', NOW(6) - INTERVAL 9 DAY, '시험', 1, '{st}', NOW(6) - INTERVAL 8 DAY, {'NOW(6) - INTERVAL 8 DAY' if st == 'ANSWERED' else 'NULL'}, 'MEMBER', '1'); ")
def msg(i, who):
    return (f"INSERT INTO CLM_INQUIRY_MESSAGE (INQUIRY_ID, WRITER_TYPE_CD, WRITTEN_BY_ADMIN_USER_ID, CUSTOMER_VISIBLE_YN, MESSAGE_BODY_CN, SENT_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ({i}, '{who}', {'7' if who == 'AGENT' else 'NULL'}, 'Y', '시험', NOW(6), '{'ADMIN' if who == 'AGENT' else 'MEMBER'}', '1'); ")
lock = lambda i: f"SELECT INQUIRY_ID FROM {Q} WHERE INQUIRY_ID = {i} FOR UPDATE; "
state = lambda i: one(f"SELECT CONCAT_WS('/', INQUIRY_STATUS_CD, COALESCE(CLOSE_REASON_CD, '-'), ROW_VER, COALESCE(ASSIGNED_ADMIN_USER_ID, '-'), (SELECT COUNT(*) FROM CLM_INQUIRY_MESSAGE g WHERE g.INQUIRY_ID = q.INQUIRY_ID)) FROM {Q} q WHERE INQUIRY_ID = {i};")
try:
    er = [(os.path.basename(f), x) for f in VN.vfiles() for x in m.run(open(f, encoding='utf-8').read())[1][:2]]; say('V 파일 전부 오류 0', not er, er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; say(f'테스트 데이터 {n}행 오류 0', not e, e[:3])
    do('시험용 문의', ''.join(inquiry(i, s) for i, s in ((951, 'RECEIVED'), (952, 'ANSWERED'), (953, 'ANSWERED'), (954, 'IN_PROGRESS'), (955, 'IN_PROGRESS'))))
    print('— 문의')
    take = lambda a: f"UPDATE {Q} SET ASSIGNED_ADMIN_USER_ID = {a}, ASSIGNED_AT = NOW(6), INQUIRY_STATUS_CD = 'IN_PROGRESS', STATUS_CHANGED_AT = NOW(6), ROW_VER = ROW_VER + 1 WHERE INQUIRY_ID = 951 AND ROW_VER = 0; SELECT ROW_COUNT(); "
    r = both(take(7) + W, take(9)); say('두 상담원이 함께 맡아도 한 사람만 맡음', [x[0].strip() for x in r] == ['1', '0'] and state(951) == 'IN_PROGRESS/-/1/7/0', (r, state(951)))
    CLOSE = lambda i: f"UPDATE {Q} SET INQUIRY_STATUS_CD = 'CLOSED', CLOSED_AT = NOW(6), CLOSE_REASON_CD = 'ANSWER_PERIOD_PASSED', STATUS_CHANGED_AT = NOW(6), ROW_VER = ROW_VER + 1 WHERE INQUIRY_ID = {i} AND INQUIRY_STATUS_CD = 'ANSWERED' AND ANSWERED_AT < NOW(6) - INTERVAL 7 DAY; SELECT ROW_COUNT(); "
    AGAIN = lambda i: f"UPDATE {Q} SET INQUIRY_STATUS_CD = 'IN_PROGRESS', LAST_MESSAGE_AT = NOW(6), LAST_MESSAGE_WRITER_TYPE_CD = 'CUSTOMER', STATUS_CHANGED_AT = NOW(6), ROW_VER = ROW_VER + 1 WHERE INQUIRY_ID = {i} AND INQUIRY_STATUS_CD = 'ANSWERED'; SELECT ROW_COUNT(); "
    r = both(lock(952) + msg(952, 'CUSTOMER') + AGAIN(952) + W, CLOSE(952)); say('고객이 먼저 이어 물으면 저절로 닫지 않음', r[1][0].strip() == '0' and state(952) == 'IN_PROGRESS/-/1/-/1', (r, state(952)))
    r = both(CLOSE(953) + W, AGAIN(953)); say('먼저 닫혔으면 고객의 이어 묻기는 0행(서버가 새 문의로 안내)', r[1][0].strip() == '0' and state(953) == 'CLOSED/ANSWER_PERIOD_PASSED/1/-/0', (r, state(953)))
    up = lambda i: f"UPDATE {Q} SET LAST_MESSAGE_AT = NOW(6), LAST_MESSAGE_WRITER_TYPE_CD = 'AGENT', ROW_VER = ROW_VER + 1 WHERE INQUIRY_ID = {i}; "
    r = both(lock(954) + msg(954, 'CUSTOMER') + W + up(954), lock(954) + msg(954, 'AGENT') + up(954)); say('문의를 먼저 잠그면 고객과 상담원이 함께 써도 둘 다 남음', not r[0][1] and not r[1][1] and state(954) == 'IN_PROGRESS/-/2/-/2', (r, state(954)))
    r = both(msg(955, 'CUSTOMER') + W + up(955), msg(955, 'AGENT') + up(955)); dead = [e for _o, e in r if e]
    print('  관찰: 잠그지 않고 메시지부터 넣으면', '교착 1213이 남' if '1213' in str(dead) else f'오류 {dead or "없음"}', '/', state(955), flush=True)
    print('— 찜')
    c = one("SELECT STYLE_COLOR_ID FROM PRD_STYLE_COLOR c WHERE NOT EXISTS (SELECT 1 FROM MBR_WISHLIST_ITEM w WHERE w.MEMBER_ID = 1 AND w.STYLE_COLOR_ID = c.STYLE_COLOR_ID) ORDER BY 1 LIMIT 1;")
    wish = f"INSERT INTO MBR_WISHLIST_ITEM (MEMBER_ID, STYLE_COLOR_ID, WISHLIST_SOURCE_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, {c}, 'PRODUCT_DETAIL', 'MEMBER', '1'); "; cnt = lambda: one(f"SELECT COUNT(*) FROM MBR_WISHLIST_ITEM WHERE MEMBER_ID = 1 AND STYLE_COLOR_ID = {c};")
    r = both(wish + W, wish); say('같은 찜을 두 번 누르면 하나만 남고 뒤는 중복 오류 1062', cnt() == '1' and not r[0][1] and '1062' in str(r[1][1]), (cnt(), r))
    r = both(f'DELETE FROM MBR_WISHLIST_ITEM WHERE MEMBER_ID = 1 AND STYLE_COLOR_ID = {c}; ' + W, wish); say('빼는 중에 다시 찜하면 기다렸다가 새 찜이 남음', cnt() == '1' and not r[1][1], (cnt(), r))
    print('— 상품 알림 신청')
    ids = one("SELECT GROUP_CONCAT(MEMBER_ID) FROM (SELECT MEMBER_ID FROM MBR_MEMBER ORDER BY MEMBER_ID LIMIT 3) x;").split(',')
    ask = lambda x: f"INSERT INTO {N} (MEMBER_ID, NOTIFICATION_REQUEST_TYPE_CD, STYLE_COLOR_ID, SKU_ID, REQUEST_SOURCE_CD, STATUS_CHANGED_AT, DELETE_DUE_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ({x}, 'RESTOCK', 2, 3, 'PRODUCT_DETAIL', NOW(6), NOW(6) + INTERVAL 90 DAY, 'MEMBER', '{x}'); "
    TAKE = (f"CREATE TEMPORARY TABLE PICK (ID BIGINT PRIMARY KEY); INSERT INTO PICK SELECT PRODUCT_NOTIFICATION_REQUEST_ID FROM {N} WHERE SKU_ID = 3 AND STYLE_COLOR_ID = 2 AND REQUEST_STATUS_CD = 'WAITING' ORDER BY REQUESTED_AT LIMIT 100 FOR UPDATE SKIP LOCKED; {{w}}"
            f"UPDATE {N} SET REQUEST_STATUS_CD = 'SEND_REQUESTED', STATUS_CHANGED_AT = NOW(6), SOURCE_STOCK_LEDGER_ID = 1, NOTIFICATION_SEND_ID = 9000 + PRODUCT_NOTIFICATION_REQUEST_ID WHERE PRODUCT_NOTIFICATION_REQUEST_ID IN (SELECT ID FROM PICK); ")
    st = lambda: one(f"SELECT GROUP_CONCAT(CONCAT(MEMBER_ID, REQUEST_STATUS_CD) ORDER BY MEMBER_ID) FROM {N} WHERE SKU_ID = 3;")
    do('재입고 신청 1건', f'DELETE FROM {N}; ' + ask(ids[0]))
    r = both(TAKE.format(w=W), ask(ids[1])); say('보내는 중에 들어온 신청은 잃지 않고 대기로 남음', st() == f'{ids[0]}SEND_REQUESTED,{ids[1]}WAITING' and not r[0][1] and not r[1][1], (st(), r))
    r = both(TAKE.format(w=W), f"DELETE FROM {N} WHERE MEMBER_ID = {ids[1]} AND SKU_ID = 3 AND REQUEST_STATUS_CD = 'WAITING'; SELECT ROW_COUNT(); "); say('보내기로 잡힌 뒤의 취소는 0행(대기인 것만 취소)', r[1][0].strip() == '0' and f'{ids[1]}SEND_REQUESTED' in st(), (st(), r))
    r = both(ask(ids[2]) + W, ask(ids[2])); say('같은 신청을 두 번 누르면 하나만 남음', st().count(f'{ids[2]}WAITING') == 1 and '1062' in str(r[1][1]), (st(), r))
    print('— 취소와 발송 결과 (26번의 잠금 순서: 회원 → 발송 → 신청)')
    m.run('SET GLOBAL group_concat_max_len = 100000;', db=None)
    cs = one("SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'SYS_NOTIFICATION_SEND' AND EXTRA NOT LIKE '%VIRTUAL%' AND EXTRA NOT LIKE '%STORED%';").split(',')
    src = one("SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE MEMBER_ID IS NOT NULL AND SEND_ATTEMPT_SN = 1 ORDER BY 1 LIMIT 1;")
    def send(i, x, **o): o = dict(NOTIFICATION_SEND_ID=i, MEMBER_ID=x, SEND_KEY_VAL=f"'t-{i}'", VENDOR_REQUEST_KEY_VAL=f"'t-{i}'", VENDOR_REQUEST_NO=f"IF(VENDOR_REQUEST_NO IS NULL, NULL, 'r-{i}')", **o); return f"INSERT INTO SYS_NOTIFICATION_SEND ({', '.join(cs)}) SELECT {', '.join(str(o.get(c, c)) for c in cs)} FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID = {src}; "
    MEM = f"SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID = {ids[0]} FOR UPDATE; "; SND = lambda i: f"SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID = {i} FOR UPDATE; "
    DEL = f"DELETE FROM {N} WHERE MEMBER_ID = {ids[0]} AND SKU_ID = 3; "
    def ready(i): do(f'준비 {i}', f"DELETE FROM {N} WHERE MEMBER_ID = {ids[0]}; " + send(i, ids[0]) + ask(ids[0]) + f"UPDATE {N} SET REQUEST_STATUS_CD = 'SEND_REQUESTED', SOURCE_STOCK_LEDGER_ID = 1, NOTIFICATION_SEND_ID = {i} WHERE MEMBER_ID = {ids[0]} AND SKU_ID = 3;")
    DONE = lambda i: f"UPDATE {N} SET REQUEST_STATUS_CD = 'SENT', NOTIFICATION_SENT_AT = NOW(6) WHERE NOTIFICATION_SEND_ID = {i} AND REQUEST_STATUS_CD = 'SEND_REQUESTED'; "
    ready(97001); r = both(MEM + W + SND(97001) + DEL, SND(97001) + W + DONE(97001)); say('취소 ∥ 보냄 반영: 교착 없음', not r[0][1] and not r[1][1], r)
    ready(97002); r = both(SND(97002) + W + DONE(97002), MEM + SND(97002) + DEL); say('보냄 반영 ∥ 취소: 교착 없음', not r[0][1] and not r[1][1], r)
    ready(97003); r = both(MEM + W + SND(97003) + DEL, SND(97003) + send(97103, ids[0]))
    print('  관찰: 실패해서 대체 발송 행을 만드는 반영 ∥ 취소 →', '교착 1213이 남' if '1213' in str(r) else f"{[e for _o, e in r]}", flush=True)
    ready(97004); r = both(MEM + W + SND(97004) + DEL, f"SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID = {ids[0]} FOR SHARE; " + SND(97004) + send(97104, ids[0])); say('반영이 회원 행을 먼저 공유로 잠그면 교착 없음', not r[0][1] and not r[1][1], r)
    print('— 단종과 찜')
    stop = f"UPDATE PRD_STYLE_COLOR SET UPDATED_AT = NOW(6) WHERE STYLE_COLOR_ID = {c}; "; drop = f"DELETE w FROM MBR_WISHLIST_ITEM w JOIN PRD_STYLE_COLOR k ON k.STYLE_COLOR_ID = w.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = k.STYLE_ID WHERE k.STYLE_COLOR_ID = {c}; "
    share = "SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID = 1 FOR SHARE; "; m.run(f'DELETE FROM MBR_WISHLIST_ITEM WHERE STYLE_COLOR_ID = {c};')
    r = both(stop + W + drop, share + wish); print('  관찰: 단종 처리 ∥ 새 찜 →', '교착 1213이 남' if '1213' in str(r) else f'교착 없음, 남은 찜 {cnt()}개', flush=True)
    m.run(f'DELETE FROM MBR_WISHLIST_ITEM WHERE STYLE_COLOR_ID = {c};'); r = both(share + wish + W, stop + drop); print('  관찰: 새 찜 ∥ 단종 처리 →', '교착 1213이 남' if '1213' in str(r) else f'교착 없음, 남은 찜 {cnt()}개', flush=True)
    print('— 기획전')
    do('시험용 기획전', "INSERT INTO PRM_EXHIBITION (EXHIBITION_ID, EXHIBITION_NO, EXHIBITION_TYPE_CD, EXHIBITION_NM, CUSTOMER_DISPLAY_NM, DISPLAY_START_AT, DISPLAY_STATUS_CD, STATUS_CHANGED_AT, WRITTEN_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (950, 'EXH2612-0950', 'SALE', '시험', '시험', NOW(6), 'PUBLISHED', NOW(6), 7, 3, NOW(6), 'ADMIN', '7');")
    HIDE = "UPDATE PRM_EXHIBITION SET DISPLAY_STATUS_CD = 'EMERGENCY_HIDDEN', REVOCATION_REASON_CN = '가격 오류', APPROVED_BY_ADMIN_USER_ID = NULL, APPROVED_AT = NULL, STATUS_CHANGED_AT = NOW(6), ROW_VER = ROW_VER + 1 WHERE EXHIBITION_ID = 950 AND DISPLAY_STATUS_CD = 'PUBLISHED'; SELECT ROW_COUNT(); "
    EDIT = "UPDATE PRM_EXHIBITION SET CUSTOMER_DISPLAY_NM = '고친 이름', ROW_VER = ROW_VER + 1 WHERE EXHIBITION_ID = 950 AND ROW_VER = 0; SELECT ROW_COUNT(); "
    r = both(HIDE + W, EDIT); o = one("SELECT CONCAT(DISPLAY_STATUS_CD, '/', CUSTOMER_DISPLAY_NM) FROM PRM_EXHIBITION WHERE EXHIBITION_ID = 950;"); say('긴급 숨김과 겹친 수정은 0행이고 숨김이 유지됨', o == 'EMERGENCY_HIDDEN/시험' and r[1][0].strip() == '0', (o, r))
    print('— 규칙이 비어 있는지 보는 것 (저장되면 빈 곳. 실패로 세지 않음)')
    for name, q in (('답변 완료인데 답변 시각이 없는 문의', f"UPDATE {Q} SET INQUIRY_STATUS_CD = 'ANSWERED', ANSWERED_AT = NULL WHERE INQUIRY_ID = 954;"),
                    ('답변 시각은 있는데 첫 응답 시각이 없는 문의', f"UPDATE {Q} SET ANSWERED_AT = NOW(6), FIRST_RESPONDED_AT = NULL WHERE INQUIRY_ID = 954;"),
                    ('자기 자신을 원래 문의로 가리킴', f"UPDATE {Q} SET PARENT_INQUIRY_ID = INQUIRY_ID WHERE INQUIRY_ID = 954;"),
                    ('상품 Q&A에 다른 상품의 사이즈', "UPDATE CLM_PRODUCT_QNA q SET SKU_ID = (SELECT s.SKU_ID FROM PRD_SKU s JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = s.STYLE_COLOR_ID WHERE c.STYLE_ID <> q.STYLE_ID LIMIT 1) WHERE PRODUCT_QNA_ID = 1;"),
                    ('상품 Q&A에 사이즈만 있고 컬러는 빈칸', "UPDATE CLM_PRODUCT_QNA SET SKU_ID = 1, STYLE_COLOR_ID = NULL WHERE PRODUCT_QNA_ID = 1;"),
                    ('다른 문의의 메시지를 정정', "UPDATE CLM_INQUIRY_MESSAGE a JOIN (SELECT INQUIRY_MESSAGE_ID i, INQUIRY_ID q FROM CLM_INQUIRY_MESSAGE) b ON b.q <> a.INQUIRY_ID SET a.CORRECTED_INQUIRY_MESSAGE_ID = b.i WHERE a.WRITER_TYPE_CD = 'AGENT' AND a.CORRECTED_INQUIRY_MESSAGE_ID IS NULL;"),
                    ('숨김 사유가 빈칸 하나', "UPDATE CLM_INQUIRY_MESSAGE SET HIDDEN_AT = NOW(6), HIDDEN_BY_ADMIN_USER_ID = 7, HIDDEN_REASON_CN = ' ' LIMIT 1;")):
        o, e = m.run('SET NAMES utf8mb4; START TRANSACTION; ' + q + ' SELECT ROW_COUNT(); ROLLBACK;'); print('  ', name, '→', f'막음 {str(e)[:150]}' if e else f'저장됨 ({o.strip()}행)', flush=True)
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('실패', fail); sys.exit(1 if fail else 0)
