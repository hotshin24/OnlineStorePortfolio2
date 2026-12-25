"""리뷰 적립 V276·V277을 실제 MySQL에서 확인한다 (GitHub, 약 2분). 17번 세션. 확정표 5장과 시험계획_리뷰적립_MySQL.md의 R-1·R-2·R-3·R-6·R-7·R-14·R-15 중 이 표가 지키는 부분.
적립금 원장(V69)과 서버가 없어 이 표에 쓰는 문장만 서버의 순서(회원 → 리뷰 → 리뷰 적립)로 실행한다. 원장, 예산, 주문과의 교착(R-4·R-5·R-12·R-13·R-16)은 여기서 확인하지 못한다.
사용: python3 tools/pdfgen/ddl/next/test_reward_db.py"""
import os, subprocess, sys, time
from concurrent.futures import ThreadPoolExecutor
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:600]}', flush=True)
m = V.start(); T = 'PRM_REVIEW_REWARD'; U = 'SET NAMES utf8mb4; SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; START TRANSACTION; '; W = 'DO SLEEP(3); '
def one(q): return m.run(q)[0].strip()
def do(name, q): e = m.run(U + q + ' COMMIT;')[1]; say(name, not e, e)
def both(a, b):
    def late(): time.sleep(1); return m.run(U + b + ' COMMIT;')[1]
    with ThreadPoolExecutor(2) as ex: x = ex.submit(lambda: m.run(U + a + ' COMMIT;')[1]); y = ex.submit(late); return x.result(), y.result()
LOCK = 'SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID = 1 FOR UPDATE; SELECT REVIEW_ID FROM PRM_REVIEW WHERE REVIEW_ID = 1 FOR UPDATE; '
def ins(typ, key, amt, led, basis='107, NULL', lead='SELECT', cond=''):
    return (f"INSERT INTO {T} (REVIEW_ID, MEMBER_ID, REWARD_TYPE_CD, LEDGER_KEY_VAL, DISCOUNT_POLICY_ID, GRANTED_BY_ADMIN_USER_ID, REWARD_AMT, POINT_LEDGER_ID, CREATED_BY_TYPE_CD, CREATED_BY) "
            f"SELECT 1, 1, '{typ}', '{key}', {basis}, {amt}, {led}, 'MEMBER', '1' FROM DUAL {cond}; ")
free = lambda key: f"WHERE NOT EXISTS (SELECT 1 FROM {T} x WHERE x.LEDGER_KEY_VAL = '{key}')"
def revoke(why, led, where, amt='REWARD_AMT - REVOKED_AMT'):   # 남은 금액까지만 거둔다. SET은 왼쪽부터 계산되므로 거둔 합계를 먼저 고친다
    return (f"UPDATE {T} SET REVOKED_AMT = REVOKED_AMT + ({amt}), REVOCATION_TARGET_AMT = REVOKED_AMT, REWARD_STATUS_CD = IF(REVOKED_AMT = REWARD_AMT, 'REVOKED', 'PARTIALLY_REVOKED'), REVOCATION_REASON_CD = COALESCE(REVOCATION_REASON_CD, '{why}'), "
            f"REVOCATION_POINT_LEDGER_ID = {led}, REVOKED_AT = NOW(6) WHERE REVIEW_ID = 1 AND REWARD_STATUS_CD IN ('GRANTED', 'PARTIALLY_REVOKED') AND REVOKED_AMT < REWARD_AMT AND {where}; ")
NET = f"SELECT CONCAT_WS('/', COUNT(*), SUM(REWARD_AMT), SUM(REVOKED_AMT)) FROM {T} WHERE REVIEW_ID = 1;"
clear = lambda: do('비움', f'DELETE FROM {T};')
try:
    er = [(os.path.basename(f), x) for f in VN.vfiles() for x in m.run(open(f, encoding='utf-8').read())[1][:2]]; say('V 파일 전부 오류 0', not er, er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; say(f'테스트 데이터 {n}행 오류 0', not e, e[:3])
    print('— 통과해야 하는 흐름'); clear(); k = 'ACCRUAL:REVIEW:1:WRITTEN:'
    do('글 500원, 사진 추가 500원', LOCK + ins('REVIEW_WRITTEN', k + '1', 500, 1) + ins('PHOTO_ADDED', 'ACCRUAL:REVIEW:1:PHOTO_ADDED', 500, 2)); say('두 행', one(NET) == '2/1000/0', one(NET))
    do('베스트 1,000원을 함께', LOCK + ins('BEST_SELECTED', 'ADMIN:REVIEW_BEST:1:1', 1000, 3, 'NULL, 9')); say('작성과 베스트가 함께 있음', one(NET) == '3/2000/0', one(NET))
    do('사진을 지워 사진 몫만 거둠', LOCK + revoke('PHOTO_REMOVED', 4, "REWARD_TYPE_CD = 'PHOTO_ADDED'")); say('500원만 거둠', one(NET) == '3/2000/500', one(NET))
    e = m.run(U + LOCK + ins('PHOTO_ADDED', 'ACCRUAL:REVIEW:1:PHOTO_ADDED', 500, 5) + 'COMMIT;')[1]; say('다시 올려도 사진 몫은 못 줌', '1062' in str(e), e)
    do('전부 반품', LOCK + revoke('ORDER_RETURNED', 6, '1 = 1')); say('남는 적립 0원', one(NET) == '3/2000/2000', one(NET))
    do('같은 회수를 다시', LOCK + revoke('ORDER_RETURNED', 7, '1 = 1')); say('더 거두지 않음 (R-14)', one(NET) == '3/2000/2000', one(NET))
    clear(); do('포토 적립 → 모두 거둠 → 일반 작성 적립', LOCK + ins('PHOTO_REVIEW_WRITTEN', k + '1', 1000, 1) + revoke('PHOTO_REMOVED', 2, '1 = 1') + ins('REVIEW_WRITTEN', k + '2', 500, 3)
        + f"UPDATE {T} a JOIN {T} b ON b.REVIEW_ID = a.REVIEW_ID AND b.LEDGER_KEY_VAL = '{k}1' SET a.REPLACED_REVIEW_REWARD_ID = b.REVIEW_REWARD_ID WHERE a.LEDGER_KEY_VAL = '{k}2'; ")
    do('잔액이 없어 거둘 금액만 적음', f"UPDATE {T} SET REVOCATION_TARGET_AMT = 500, REVOCATION_REASON_CD = 'ORDER_RETURNED', REWARD_STATUS_CD = 'PARTIALLY_REVOKED' WHERE LEDGER_KEY_VAL = '{k}2';")
    say('못 거둔 500원이 보임 (R-15)', one(f'SELECT SUM(REVOCATION_TARGET_AMT - REVOKED_AMT) FROM {T};') == '500')
    e = m.run(U + 'DELETE FROM PRM_REVIEW_REWARD WHERE REVIEW_ID = 1; COMMIT;')[1]; print('  관찰: 대신한 적립 번호를 비우지 않고 지우면 →', str(e)[:200] or '지워짐', flush=True)
    do('번호를 비운 다음 지움 (10년 삭제의 차례)', f'UPDATE {T} SET REPLACED_REVIEW_REWARD_ID = NULL; DELETE FROM {T};')
    print('— 동시에')
    r = both(LOCK + ins('REVIEW_WRITTEN', k + '1', 500, 1, cond=free(k + '1')) + W, LOCK + ins('REVIEW_WRITTEN', k + '1', 500, 2, cond=free(k + '1'))); say('같은 리뷰 저장 두 건 → 적립 하나 (R-1)', one(NET) == '1/500/0' and r == ([], []), (one(NET), r))
    r = both(ins('PHOTO_ADDED', 'ACCRUAL:REVIEW:1:PHOTO_ADDED', 500, 3) + W, ins('PHOTO_ADDED', 'ACCRUAL:REVIEW:1:PHOTO_ADDED', 500, 4)); say('잠그지 않은 사진 추가 두 건 → 하나만, 뒤의 것은 거절 (R-2)', one(NET) == '2/1000/0' and not r[0] and '1062' in str(r[1]), (one(NET), r))
    kb = 'ADMIN:REVIEW_BEST:1:1'; nob = f"WHERE NOT EXISTS (SELECT 1 FROM {T} x WHERE x.REVIEW_ID = 1 AND x.REWARD_TYPE_CD = 'BEST_SELECTED' AND x.REWARD_STATUS_CD <> 'REVOKED')"
    r = both(LOCK + ins('BEST_SELECTED', kb, 1000, 5, 'NULL, 9', cond=nob) + W, LOCK + ins('BEST_SELECTED', 'ADMIN:REVIEW_BEST:1:2', 1000, 6, 'NULL, 12', cond=nob)); say('관리자 두 명의 베스트 → 지급 하나 (R-3)', one(NET) == '3/2000/0' and r == ([], []), (one(NET), r))
    r = both(LOCK + revoke('PHOTO_REMOVED', 7, "REWARD_TYPE_CD = 'PHOTO_ADDED'") + W, LOCK + revoke('ORDER_RETURNED', 8, '1 = 1')); say('사진 삭제와 전체 반품이 함께 → 준 만큼만 거둠 (R-6·R-7)', one(NET) == '3/2000/2000' and r == ([], []), (one(NET), r))
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('실패', fail); sys.exit(1 if fail else 0)
