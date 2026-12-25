"""선반 창고(V143~V146)의 W-2~W-10과 하루 작업을 실제 MySQL에서 본다 (GitHub, 약 2분). 17번 세션
W-1(거절)은 neg_P4SHF.sql. 서버가 없어 서버가 할 문장을 그 차례(현재고 → 선반 행 → 이동 기록)로 실행한다. 조건부 UPDATE가 0행이면 서버는 409로 답한다.
사용: python3 tools/pdfgen/ddl/next/test_shelf_db.py"""
import os, subprocess, sys, time
from concurrent.futures import ThreadPoolExecutor
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:600]}', flush=True)
m = V.start(); U = 'SET NAMES utf8mb4; SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; START TRANSACTION; '; W = ' DO SLEEP(3); '
one = lambda q: m.run(q)[0].strip(); last = lambda r: r[0].strip().split('\n')[-1]
def do(name, q): e = m.run(U + q + ' COMMIT;')[1]; say(name, not e, e)
def both(a, b):
    def late(): time.sleep(1); return m.run(U + b + ' COMMIT;')
    with ThreadPoolExecutor(2) as ex: x = ex.submit(lambda: m.run(U + a + W + ' COMMIT;')); y = ex.submit(late); return x.result(), y.result()
LS, MV, SL, PV, RC, DW, IS, SS = 'SCM_LOCATION_STOCK', 'SCM_STOCK_MOVEMENT', 'SCM_STOCKTAKE_LINE', 'SCM_PACK_VERIFICATION', 'SCM_RECEIPT', 'SCM_DISPOSAL_WORK', 'INV_STOCK', 'INV_SUPPLY_STOCK'
N = '; SELECT ROW_COUNT(); '; K = "'ADMIN', '21'"
row = lambda loc, lot: f'WAREHOUSE_LOCATION_ID = {loc} AND STOCK_LOT_ID = {lot}'
get = lambda c, w, t=LS: one(f'SELECT {c} FROM {t} WHERE {w};')
count = lambda w, line: f"UPDATE {LS} SET COUNTING_STOCKTAKE_LINE_ID = {line} WHERE {w} AND COUNTING_STOCKTAKE_LINE_ID IS NULL AND PICK_RESERVED_QTY = 0" + N
pick = lambda w, n=1: f"UPDATE {LS} SET PICK_RESERVED_QTY = PICK_RESERVED_QTY + {n} WHERE {w} AND COUNTING_STOCKTAKE_LINE_ID IS NULL AND ON_HAND_QTY - PICK_RESERVED_QTY >= {n}" + N
# 선반에서 빼고 넣는다. 0이 되면 비운 때를 적고, 다시 차면 지운다
def out(loc, lot, n, res=0): return f"UPDATE {LS} SET EMPTIED_AT = IF(ON_HAND_QTY = {n}, NOW(6), NULL), ON_HAND_QTY = ON_HAND_QTY - {n}, PICK_RESERVED_QTY = PICK_RESERVED_QTY - {res}, LAST_MOVED_AT = NOW(6), ROW_VER = ROW_VER + 1 WHERE {row(loc, lot)} AND COUNTING_STOCKTAKE_LINE_ID IS NULL AND ON_HAND_QTY >= {n}"
def into(loc, lot, n): return (f"INSERT INTO {LS} (WAREHOUSE_LOCATION_ID, STOCK_LOT_ID, SKU_ID, FREEBIE_ITEM_ID, SUPPLY_ITEM_ID, ON_HAND_QTY, FIRST_STOCKED_AT, LAST_MOVED_AT, CREATED_BY_TYPE_CD, CREATED_BY) SELECT {loc}, STOCK_LOT_ID, SKU_ID, FREEBIE_ITEM_ID, SUPPLY_ITEM_ID, {n}, NOW(6), NOW(6), {K} FROM SCM_STOCK_LOT WHERE STOCK_LOT_ID = {lot} "
    f"ON DUPLICATE KEY UPDATE {LS}.EMPTIED_AT = NULL, {LS}.ON_HAND_QTY = IF({LS}.COUNTING_STOCKTAKE_LINE_ID IS NULL, {LS}.ON_HAND_QTY + {n}, NULL), {LS}.LAST_MOVED_AT = NOW(6), {LS}.ROW_VER = {LS}.ROW_VER + 1")   # 세는 중이면 NULL이 되어 1048로 멈춘다
def move(lot, why, n, a, b, **kw): return f"INSERT INTO {MV} (STOCK_LOT_ID, STOCK_MOVEMENT_REASON_CD, FROM_WAREHOUSE_LOCATION_ID, TO_WAREHOUSE_LOCATION_ID, MOVED_QTY, MOVED_AT, MOVED_BY_ADMIN_USER_ID, {', '.join(kw)}, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ({lot}, '{why}', {a or 'NULL'}, {b or 'NULL'}, {n}, NOW(6), 21, {', '.join(map(str, kw.values()))}, {K}); "
# 재고 대사와 같은 비교: 창고와 품목마다 선반 합계 = 재고 실물 합계
SUM = f"""SELECT GROUP_CONCAT(CONCAT(w, '/', k, '=', q) ORDER BY w, k) FROM (SELECT w, k, SUM(q) q FROM (
 SELECT l.WAREHOUSE_ID w, s.ITEM_KEY_VAL k, s.ON_HAND_QTY q FROM {LS} s JOIN SCM_WAREHOUSE_LOCATION l USING (WAREHOUSE_LOCATION_ID) UNION ALL SELECT WAREHOUSE_ID, CONCAT('SKU:', SKU_ID), -(NORMAL_QTY + INSPECTION_PENDING_QTY + DEFECTIVE_QTY + HOLD_QTY) FROM {IS}
 UNION ALL SELECT WAREHOUSE_ID, CONCAT('FREEBIE:', FREEBIE_ITEM_ID), -(NORMAL_QTY + DEFECTIVE_QTY) FROM INV_FREEBIE_STOCK UNION ALL SELECT WAREHOUSE_ID, CONCAT('SUPPLY:', SUPPLY_ITEM_ID), -NORMAL_QTY FROM {SS}) x GROUP BY w, k HAVING SUM(q) <> 0) y;"""
def same(n): x = one(SUM); say(n + ': 선반 합계 = 재고 합계', x in ('', 'NULL'), x)
try:
    er = [(os.path.basename(f), x) for f in VN.vfiles() for x in m.run(open(f, encoding='utf-8').read())[1][:2]]; say('V 파일 전부 오류 0', not er, er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; say(f'테스트 데이터 {n}행 오류 0', not e, e[:3])
    say('선반 재고를 시작한 때가 비면 1차 그대로', one("SELECT COUNT(*) FROM SCM_WAREHOUSE WHERE WAREHOUSE_ID NOT IN (1, 2) AND LOCATION_STOCK_STARTED_AT IS NOT NULL;") == '0'); same('처음')
    print('— W-2, W-3, W-4, W-5: 세는 중'); A = row(18, 1)
    r = both(count(A, 4), pick(A)); say('W-2 세기가 먼저, 지시가 나중 → 세기만', (last(r[0]), last(r[1])) == ('1', '0') and get('COUNTING_STOCKTAKE_LINE_ID', A) == '4' and get('PICK_RESERVED_QTY', A) == '0', r)
    q = m.run(U + out(18, 1, 1) + N + 'ROLLBACK;'); e = m.run(U + into(18, 1, 1) + '; COMMIT;')[1]; say('W-3 세는 중에 적치·보충은 거절', '1048' in str(e), e); say('W-3 세는 중에 꺼내기·출발은 0행', last(q) == '0', q)
    say('W-4 세던 화면이 끊겨도 표시가 남음', get('COUNTING_STOCKTAKE_LINE_ID', A) == '4')
    free = lambda who: (f"UPDATE {LS} SET COUNTING_STOCKTAKE_LINE_ID = NULL, ROW_VER = ROW_VER + 1 WHERE {A} AND COUNTING_STOCKTAKE_LINE_ID = 4; SET @n = ROW_COUNT(); UPDATE {SL} SET BOOK_QTY = NULL, COUNT_STARTED_AT = NULL, FIRST_COUNTED_QTY = NULL, FIRST_COUNTED_AT = NULL, FIRST_COUNTED_BY_ADMIN_USER_ID = NULL WHERE STOCKTAKE_LINE_ID = 4 AND @n = 1; "
        f"INSERT INTO SYS_ADMIN_ACTION_LOG (LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, TARGET_TABLE_NM, TARGET_ROW_ID, ACTION_REASON_CN, REQUEST_IP, RESULT_CD, CREATED_BY_TYPE_CD, CREATED_BY) SELECT NOW(6), {who}, 'STATUS_CHANGE', 'SCM_WAREHOUSE_APPROVAL', 'SCM_STOCKTAKE_LINE', 4, '세던 화면이 꺼짐', '10.0.0.1', 'SUCCESS', 'ADMIN', '{who}' FROM DUAL WHERE @n = 1; SELECT @n; ")
    nlog = lambda: int(one("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'SCM_STOCKTAKE_LINE';")); b = nlog(); r = both(free(1), free(22))
    say('W-5 두 책임자가 함께 풂 → 하나만, 작업 로그 한 줄', not r[0][1] and not r[1][1] and last(r[1]) == '0' and nlog() == b + 1, (r, nlog()))
    r = both(pick(A), count(A, 4)); say('W-2 지시가 먼저, 세기가 나중 → 지시만', last(r[1]) == '0' and get('PICK_RESERVED_QTY', A) == '1' and get('COALESCE(COUNTING_STOCKTAKE_LINE_ID, 0)', A) == '0', r)
    m.run(f"UPDATE {LS} SET PICK_RESERVED_QTY = 0 WHERE {A};"); do('W-4 푼 뒤 다시 셀 수 있음', count(A, 4)); m.run(f"UPDATE {LS} SET COUNTING_STOCKTAKE_LINE_ID = NULL WHERE {A};")
    B = row(14, 1); r = both(pick(B), pick(B)); say('하나 남은 선반을 두 지시가 함께 → 하나만', last(r[1]) == '0' and get('PICK_RESERVED_QTY', B) == '1', r); m.run(f"UPDATE {LS} SET PICK_RESERVED_QTY = 0 WHERE {B};")
    print('— W-6: 입고'); pw = one('SELECT MIN(PICKUP_WAYBILL_ID) FROM DLV_PICKUP_WAYBILL;'); rc = lambda no: f"INSERT INTO {RC} (RECEIPT_NO, WAREHOUSE_ID, RECEIPT_TYPE_CD, PICKUP_WAYBILL_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('{no}', 1, 'CUSTOMER_RETURN', {pw}, {K}); "
    r = both(rc('RC261225-0901'), rc('RC261225-0902')); say('같은 회수 운송장을 함께 찍음 → 입고 하나', one(f"SELECT COUNT(*) FROM {RC} WHERE PICKUP_WAYBILL_ID = {pw} AND WORK_STATUS_CD <> 'CANCELED';") == '1' and '1062' in str(r[1][1]), r)
    do('취소한 뒤에는 다시 받을 수 있음', f"UPDATE {RC} SET WORK_STATUS_CD = 'CANCELED', CANCELED_AT = NOW(6), CANCEL_REASON_CN = '다른 창고' WHERE PICKUP_WAYBILL_ID = {pw}; " + rc('RC261225-0903'))
    print('— W-7: 수선에 쓴 부자재'); cl = one('SELECT MIN(CLAIM_ITEM_ID) FROM CLM_CLAIM_ITEM;'); q0 = get('NORMAL_QTY', 'SUPPLY_STOCK_ID = 1', SS)
    use = lambda key, bad: (f"UPDATE {SS} SET NORMAL_QTY = NORMAL_QTY - 1, ROW_VER = ROW_VER + 1 WHERE SUPPLY_STOCK_ID = 1 AND NORMAL_QTY >= 1; INSERT INTO INV_SUPPLY_LEDGER (SUPPLY_STOCK_ID, SUPPLY_LEDGER_REASON_CD, LEDGER_KEY_VAL, BUSINESS_DT, NORMAL_DELTA_QTY, CLAIM_ITEM_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, 'REPAIR_MATERIAL_USE', '{key}', '2026-12-12', -1, {cl}, {K}); "
        + out(20, 11, 1) + '; ' + move(11, 'REPAIR_MATERIAL_USE', 1, 20, None, **({'PICKING_LINE_ID': 2} if bad else {'CLAIM_ITEM_ID': cl})))
    e = m.run(U + use('REPAIR:T:1', True) + 'COMMIT;')[1]; say('이동 기록에서 오류 → 현재고, 원장, 선반 모두 그대로', '3819' in str(e) and get('NORMAL_QTY', 'SUPPLY_STOCK_ID = 1', SS) == q0 and get('ON_HAND_QTY', row(20, 11)) == q0 and one("SELECT COUNT(*) FROM INV_SUPPLY_LEDGER WHERE LEDGER_KEY_VAL = 'REPAIR:T:1';") == '0', e)
    do('바르게 쓰면 넷이 함께', use('REPAIR:T:1', False)); same('수선 사용 뒤'); e = m.run(U + use('REPAIR:T:1', False) + 'COMMIT;')[1]; say('같은 요청을 다시 보냄 → 거절되고 그대로', '1062' in str(e), e); same('다시 보낸 뒤')
    print('— W-8: 포장 무게'); m.run(f"UPDATE {PV} SET EXPECTED_WEIGHT_GRAM_VAL = 2000, WEIGHT_TOLERANCE_GRAM_VAL = 100, VERIFICATION_RESULT_CD = 'WEIGHT_MISMATCH' WHERE PACK_VERIFICATION_ID = 1;")
    ap = lambda who: f"UPDATE {PV} SET VERIFICATION_RESULT_CD = 'PASSED_WITH_WARNING', OVERRIDE_REASON_CN = '선물 상자', OVERRIDE_APPROVED_BY_ADMIN_USER_ID = {who}, OVERRIDE_APPROVED_AT = NOW(6) WHERE PACK_VERIFICATION_ID = 1 AND VERIFICATION_RESULT_CD = 'WEIGHT_MISMATCH'" + N
    e = m.run(U + ap(21) + 'COMMIT;')[1]; say('확인한 사람의 승인은 거절', '3819' in str(e), e); r = both(ap(1), ap(22)); say('두 책임자가 함께 승인 → 하나만', last(r[1]) == '0' and get('OVERRIDE_APPROVED_BY_ADMIN_USER_ID', 'PACK_VERIFICATION_ID = 1', PV) == '1', r)
    print('— W-9: 처분 정정'); dc = [c for c in one(f"SELECT GROUP_CONCAT(COLUMN_NAME) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = '{DW}' AND EXTRA NOT LIKE '%GENERATED%';").split(',') if c not in ('DISPOSAL_WORK_ID', 'DISPOSAL_NO', 'ORIGINAL_DISPOSAL_WORK_ID')]
    fx = lambda no: f"INSERT INTO {DW} (DISPOSAL_NO, ORIGINAL_DISPOSAL_WORK_ID, {', '.join(dc)}) SELECT '{no}', 1, {', '.join(dc)} FROM {DW} WHERE DISPOSAL_WORK_ID = 1; "
    r = both(fx('DP261225-0901'), fx('DP261225-0902')); say('같은 처분을 두 번 정정 → 하나만', one(f'SELECT COUNT(*) FROM {DW} WHERE ORIGINAL_DISPOSAL_WORK_ID = 1;') == '1' and '1062' in str(r[1][1]), r)
    print('— W-10: 하루 작업')
    do('보충: 보관 선반 → 집는 선반 5개', out(1, 1, 5) + '; ' + into(18, 1, 5) + '; ' + move(1, 'REPLENISHMENT', 5, 1, 18, RELOCATION_LINE_ID=1)); same('보충 뒤')
    do('지시한 3개를 집어 포장장으로', pick(row(18, 1), 3) + out(18, 1, 3, 3) + '; ' + into(17, 1, 3) + '; ' + move(1, 'PICKING', 3, 18, 17, PICKING_LINE_ID=2)); same('집은 뒤')
    do('포장장에서 출발 4개, 재고 정상도 4개 줄임', f"UPDATE {IS} SET NORMAL_QTY = NORMAL_QTY - 4 WHERE WAREHOUSE_ID = 1 AND SKU_ID = 1; " + out(17, 1, 4) + '; ' + move(1, 'DEPARTURE', 4, 17, None, PICKING_LINE_ID=2)); same('출발 뒤'); say('비운 선반은 0개와 비운 때', get('CONCAT(ON_HAND_QTY, EMPTIED_AT IS NOT NULL)', row(17, 1)) == '01')
    do('비운 선반에 다시 놓음', out(1, 1, 1) + '; ' + into(17, 1, 1) + '; ' + move(1, 'REARRANGEMENT', 1, 1, 17, RELOCATION_LINE_ID=1)); say('비운 때가 지워짐', get('CONCAT(ON_HAND_QTY, EMPTIED_AT IS NULL)', row(17, 1)) == '11'); same('다시 놓은 뒤')
    TF = "'TF261226-0001'"; m.run(f"INSERT INTO {SS} (SUPPLY_STOCK_ID, WAREHOUSE_ID, SUPPLY_ITEM_ID, NORMAL_QTY, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (90, 2, 701, 0, {K});")
    led = lambda s, o, why, n: f"INSERT INTO INV_SUPPLY_LEDGER (SUPPLY_STOCK_ID, COUNTERPART_SUPPLY_STOCK_ID, SUPPLY_LEDGER_REASON_CD, LEDGER_KEY_VAL, BUSINESS_DT, NORMAL_DELTA_QTY, STOCK_TRANSFER_NO, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ({s}, {o}, '{why}', CONCAT('{why}:', {TF}, ':{s}'), '2026-12-26', {n}, {TF}, {K}); "
    road = lambda: one(f"SELECT -SUM(NORMAL_DELTA_QTY) FROM INV_SUPPLY_LEDGER WHERE STOCK_TRANSFER_NO = {TF};")
    do('운영자재 50개를 다른 창고로 보냄', f"UPDATE {SS} SET NORMAL_QTY = NORMAL_QTY - 50 WHERE SUPPLY_STOCK_ID = 1; " + led(1, 90, 'TRANSFER_OUT', -50) + out(20, 11, 50) + '; ' + move(11, 'SUPPLY_TRANSFER_OUT', 50, 20, None, STOCK_TRANSFER_NO=TF)); same('보낸 뒤'); say('길 위에 50개', road() == '50', road())
    rcv = f"UPDATE {SS} SET NORMAL_QTY = NORMAL_QTY + 50 WHERE SUPPLY_STOCK_ID = 90; " + led(90, 1, 'TRANSFER_IN', 50) + into(14, 11, 50) + '; ' + move(11, 'SUPPLY_TRANSFER_IN', 50, None, 14, STOCK_TRANSFER_NO=TF)
    r = both(rcv, rcv); say('받음을 함께 두 번 → 하나만', '1062' in str(r[1][1]) and not r[0][1] and road() == '0' and get('NORMAL_QTY', 'SUPPLY_STOCK_ID = 90', SS) == '50', (r, road())); same('받은 뒤')
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('실패', fail); sys.exit(1 if fail else 0)
