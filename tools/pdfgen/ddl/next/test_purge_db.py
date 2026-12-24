"""주문 10년 삭제를 실제 MySQL에서 테스트 데이터의 모든 주문으로 돌린다 (Docker 차례 안에서, 약 1분).
① 주문마다 하나만 지우고 되돌림: 오류 없이 DELETED 또는 REFERENCED ② 번호 순·거꾸로 모두 지움: 남은 주문이 0이고, 값으로 가리키는 표(REFS)에 끊긴 참조가 없음
③ 단계를 하나씩 뺀 프로시저로 ②를 다시 하면 오류나 끊긴 참조가 나옴 (이 시험이 단계를 정말 보는지)
사용: python3 tools/pdfgen/ddl/next/test_purge_db.py"""
import os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE); sys.path.insert(0, os.path.dirname(HERE))
import purge as P, verify as V, verify_next as VN
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:600]}', flush=True)
TMP = 'DROP TEMPORARY TABLE IF EXISTS TMP_ORD10_SHIPMENT; CREATE TEMPORARY TABLE TMP_ORD10_SHIPMENT (SHIPMENT_ID BIGINT PRIMARY KEY) ENGINE = InnoDB;'
# 알림 발송이 주문을 가리키면 건너뛰므로 먼저 지운다 (보관 기한이 더 짧아 실제로도 먼저 지워진다)
CLEAN = 'SET FOREIGN_KEY_CHECKS=0; DELETE FROM SYS_NOTIFICATION_SEND WHERE ORDER_ID IS NOT NULL; SET FOREIGN_KEY_CHECKS=1;'
def dangling():
    q = []
    for c, p in P.REFS:
        k = {'ORD_ORDER': 'ORDER_ID', 'CLM_CLAIM': 'CLAIM_ID', 'CLM_CLAIM_ITEM': 'CLAIM_ITEM_ID'}[p]
        q.append(f"SELECT CONCAT('끊긴 참조 {c}.{k} ', COUNT(*)) FROM {c} x WHERE NOT EXISTS (SELECT 1 FROM {p} y WHERE y.{k} = x.{k}) HAVING COUNT(*) > 0;")
    return ''.join(q)
def sweep(m, ids, twice=True):
    s = 'SET NAMES utf8mb4;' + TMP + 'START TRANSACTION;' + CLEAN + ''.join(f"CALL ORD_TEN_YEAR_PURGE_ONE({i}, @r, @n);" for i in (ids + ids if twice else ids))
    o, e = m.run(s + "SELECT CONCAT('남은 주문 ', COUNT(*)) FROM ORD_ORDER;" + dangling() + 'ROLLBACK;'); return o.strip().split('\n'), e
def install(m, steps):
    _o, e = m.run(f'SET NAMES utf8mb4;\nDROP PROCEDURE {P.PROC};\nDELIMITER $$\n{P.assemble(steps)}DELIMITER ;\n'); return e
m = V.start()
try:
    er = [(os.path.basename(f), x) for f in VN.vfiles() for x in m.run(open(f, encoding='utf-8').read())[1][:2]]; say('V 파일 전부 오류 0', not er, er)
    e = m.run(open(os.path.join(P.N.ROOT, 'backend/src/test/resources/db/testdata/afterMigrate.sql'), encoding='utf-8').read())[1]; say('테스트 데이터 오류 0', not e, e[:2])
    ids = [int(x) for x in m.run('SELECT ORDER_ID FROM ORD_ORDER ORDER BY 1;')[0].split()]; print('   테스트 주문', len(ids))
    for i in ids:
        o, e = m.run('SET NAMES utf8mb4;' + TMP + 'START TRANSACTION;' + CLEAN + f'CALL ORD_TEN_YEAR_PURGE_ONE({i}, @r, @n); SELECT @r;' + dangling() + 'ROLLBACK;')
        say(f'주문 {i} 하나만: {o.strip()}', not e and o.strip() in ('DELETED', 'REFERENCED'), (o, e))
    for nm, x in (('번호 순', ids), ('거꾸로', ids[::-1])):
        o, e = sweep(m, x); say(f'{nm}으로 모두 지움', not e and o == ['남은 주문 0'], (o, e))
    for i, st in enumerate(P.STEPS):
        e0 = install(m, P.STEPS[:i] + P.STEPS[i + 1:]); r = [sweep(m, x, False) for x in (ids, ids[::-1])]
        say(f'단계 "{st[0]}"를 빼면 탈이 남', not e0 and any(e or len(o) > 1 for o, e in r), (e0, r))
finally: V.stop() if hasattr(V, 'stop') else os.system(f'docker rm -fv {V.NAME} >/dev/null 2>&1')
print('실패', fail); sys.exit(1 if fail else 0)
