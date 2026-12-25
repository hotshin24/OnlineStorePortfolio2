"""장바구니 V273~V275을 실제 MySQL에서 확인한다 (Docker나 GitHub, 약 2분). 17번 세션
① 결제가 끝날 때 지우는 문장이 주문 뒤에 다시 담은 것을 남기는지 (OC-389 A) ② 같은 상품을 두 번 담기 ③ 로그인할 때 비회원 장바구니 합치기
④ 오래된 것 정리 ⑤ 쿠폰·기획전·회원을 지우는 쪽이 장바구니에 막히는지. 서버가 아직 없어 서버가 쓸 문장을 그대로 실행한다.
사용: python3 tools/pdfgen/ddl/next/test_cart_db.py"""
import os, subprocess, sys, time
from concurrent.futures import ThreadPoolExecutor
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:700]}', flush=True)
m = V.start(); U = 'SET NAMES utf8mb4; SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; START TRANSACTION; '; W = 'DO SLEEP(3); '
def one(q): return m.run(q)[0].strip()
def do(name, q):
    e = m.run(U + q + ' COMMIT;')[1]; say(name, not e, e)
def both(a, b, gap=1.0):
    def late(): time.sleep(gap); return m.run(U + b + ' COMMIT;')
    with ThreadPoolExecutor(2) as ex: x = ex.submit(m.run, U + a + ' COMMIT;'); y = ex.submit(late); return x.result(), y.result()
KEY = "UNHEX(SHA2('guest-t', 256))"
def add(who, sku, qty=1, at='NOW(6)'):
    col, val, by = ('MEMBER_ID', who, "'MEMBER', '1'") if who != 'G' else ('GUEST_CART_KEY_HASH', KEY, "'GUEST', 'guest-t'")
    return (f"INSERT INTO ORD_CART ({col}, SKU_ID, ITEM_QTY, LAST_CART_ACTIVITY_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ({val}, {sku}, {qty}, {at}, {by}) "
            f"ON DUPLICATE KEY UPDATE ITEM_QTY = LEAST(ITEM_QTY + {qty}, 99), LAST_CART_ACTIVITY_AT = {at}; ")
cart = lambda w="MEMBER_ID = 1": one(f"SELECT GROUP_CONCAT(CONCAT(SKU_ID, 'x', ITEM_QTY) ORDER BY SKU_ID) FROM ORD_CART WHERE {w};")
try:
    er = [(os.path.basename(f), x) for f in VN.vfiles() for x in m.run(open(f, encoding='utf-8').read())[1][:2]]; say('V 파일 전부 오류 0', not er, er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; say(f'테스트 데이터 {n}행 오류 0', not e, e[:3])
    print('— 결제가 끝날 때 지우기 (OC-389 A)')
    do('10시에 담은 3개, 10시 30분에 주문, 11시에 SKU 2를 또 담음', "DELETE FROM ORD_CART; " + ''.join(add(1, s, 1, "'2026-12-01 10:00:00'") for s in (1, 2, 4)) + add(1, 2, 1, "'2026-12-01 11:00:00'"))
    DEL = "DELETE FROM ORD_CART WHERE MEMBER_ID = 1 AND SKU_ID IN (1, 2) AND LAST_CART_ACTIVITY_AT <= '2026-12-01 10:30:00'; "
    do('SKU 1과 2를 산 주문의 결제 완료', DEL); say('산 뒤 다시 담은 2번과 사지 않은 4번이 남음', cart() == '2x2,4x1', cart())
    print('  관찰: 다시 담은 2번은 산 수량까지 더해진 2개로 남는다. 새로 담은 1개만 남기려면 서버가 산 수량을 빼야 한다', flush=True)
    do('다시 준비', "DELETE FROM ORD_CART; " + add(1, 1, 1, "'2026-12-01 10:00:00'"))
    r = both(add(1, 1, 1, "'2026-12-01 11:00:00'") + W, DEL); say('담는 중에 결제가 끝나도 새로 담은 것이 남음', cart() == '1x2' and not r[0][1] and not r[1][1], (cart(), r))
    do('다시 준비', "DELETE FROM ORD_CART; " + add(1, 1, 1, "'2026-12-01 10:00:00'"))
    r = both(DEL + W, add(1, 1, 1, "'2026-12-01 11:00:00'")); say('결제가 먼저 지우면 새로 1개로 담김', cart() == '1x1' and not r[0][1] and not r[1][1], (cart(), r))
    print('— 함께 담기, 합치기')
    do('비움', 'DELETE FROM ORD_CART;')
    r = both(add(1, 3) + W, add(1, 3)); say('두 창에서 같은 상품을 담으면 한 줄에 2개', cart() == '3x2' and not r[0][1] and not r[1][1], (cart(), r))
    do('비회원이 3번 1개, 4번 2개를 담음', add('G', 3) + add('G', 4, 2))
    MERGE = (f"SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID = 1 FOR UPDATE; INSERT INTO ORD_CART (MEMBER_ID, SKU_ID, ITEM_QTY, LAST_CART_ACTIVITY_AT, CREATED_BY_TYPE_CD, CREATED_BY) SELECT 1, g.SKU_ID, g.ITEM_QTY, g.LAST_CART_ACTIVITY_AT, 'MEMBER', '1' FROM ORD_CART g WHERE g.GUEST_CART_KEY_HASH = {KEY} "
             f"ON DUPLICATE KEY UPDATE ITEM_QTY = LEAST(ORD_CART.ITEM_QTY + g.ITEM_QTY, 99), LAST_CART_ACTIVITY_AT = GREATEST(ORD_CART.LAST_CART_ACTIVITY_AT, g.LAST_CART_ACTIVITY_AT); DELETE FROM ORD_CART WHERE GUEST_CART_KEY_HASH = {KEY}; ")
    r = both(MERGE.replace('DELETE FROM ORD_CART WHERE GUEST', W + 'DELETE FROM ORD_CART WHERE GUEST'), MERGE); g = cart(f'GUEST_CART_KEY_HASH = {KEY}')
    say('두 창에서 함께 로그인해도 한 번만 합쳐짐', cart() == '3x3,4x2' and g in ('', 'NULL') and not r[0][1] and not r[1][1], (cart(), g, r))
    print('— 지우는 쪽')
    e = m.run(U + "UPDATE ORD_CART SET SELECTED_MEMBER_COUPON_ID = (SELECT MIN(MEMBER_COUPON_ID) FROM PRM_MEMBER_COUPON) WHERE MEMBER_ID = 1 AND SKU_ID = 3; COMMIT;")[1]; say('쿠폰을 고름', not e, e)
    CP = "(SELECT SELECTED_MEMBER_COUPON_ID FROM ORD_CART WHERE MEMBER_ID = 1 AND SKU_ID = 3)"; c = one(f"SELECT {CP};")
    f = one("SELECT CONCAT(DELETE_RULE, '') FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME = 'FK_ORD_CART_SELECTED_MEMBER_COUPON_ID';"); say('쿠폰 FK는 막는 방식', f in ('NO ACTION', 'RESTRICT'), f)
    e = m.run(U + f'DELETE FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID = {c}; DELETE FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = {c};')[1]; print('  관찰: 고른 칸을 비우지 않고 쿠폰을 지우면 →', str(e)[:230] or '지워짐', flush=True)
    e = m.run('SET NAMES utf8mb4; ALTER TABLE ORD_CART ADD CONSTRAINT FK_TRY FOREIGN KEY (SELECTED_MEMBER_COUPON_ID) REFERENCES PRM_MEMBER_COUPON (MEMBER_COUPON_ID) ON DELETE SET NULL;')[1]; say('ON DELETE SET NULL은 MySQL이 거절(CHECK가 쓰는 칸)', '3823' in str(e), e)
    print('— 오래된 것 정리')
    do('회원 89일·91일, 비회원 29일·31일', "DELETE FROM ORD_CART; " + add(1, 1, 1, 'NOW(6) - INTERVAL 89 DAY') + add(1, 2, 1, 'NOW(6) - INTERVAL 91 DAY') + add('G', 1, 1, 'NOW(6) - INTERVAL 29 DAY') + add('G', 2, 1, 'NOW(6) - INTERVAL 31 DAY'))
    e = m.run("CALL ORD_CART_PURGE_RUN('MANUAL', 1, NULL, NULL);")[1]; say('정리 작업 실행', not e, e)
    say('기간이 지난 것만 지움', cart() == '1x1' and cart(f'GUEST_CART_KEY_HASH = {KEY}') == '1x1', (cart(), cart(f'GUEST_CART_KEY_HASH = {KEY}')))
    o = one("SELECT CONCAT_WS('/', BATCH_RUN_STATUS_CD, RESULT_SUMMARY_JSON->>'$.deletedMemberRows', RESULT_SUMMARY_JSON->>'$.deletedGuestRows') FROM SYS_BATCH_RUN ORDER BY BATCH_RUN_ID DESC LIMIT 1;"); say('실행 기록', o == 'SUCCEEDED/1/1', o)
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('실패', fail); sys.exit(1 if fail else 0)
