"""V121: 재고 확보 5년 정리(INV_COMMITMENT_PURGE_RUN)를 V39 바탕으로 다시 만든다 (2번).
할인 실적이 아직 확정되지 않은 주문의 확보는 남긴다. 조건은 tools/pdfgen/prm/purge_p2.py의 HOLD_COMMITMENT (PM-189 A).
사용: python3 tools/pdfgen/ddl/next/commit_purge.py [--out db/migration/V121__inv_commitment_purge_discount.sql]"""
import importlib.util, os, re, sys
ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), *['..'] * 4))
sp = importlib.util.spec_from_file_location('prm_purge_p2', os.path.join(ROOT, 'tools/pdfgen/prm/purge_p2.py'))
P = importlib.util.module_from_spec(sp); sp.loader.exec_module(P)
src = open(os.path.join(ROOT, 'db/migration/V39__purge_skip_locked.sql'), encoding='utf-8').read()
body = re.search(r'CREATE PROCEDURE INV_COMMITMENT_PURGE_RUN\(.*?\nEND\$\$', src, re.S)[0]
def sub(a, b):
    global body
    assert body.count(a) == 1, a
    body = body.replace(a, b)
sub('  DECLARE v_open INT DEFAULT 0;\n', '  DECLARE v_open INT DEFAULT 0;\n  DECLARE v_held INT DEFAULT 0;\n')
sub("""        SELECT STOCK_COMMITMENT_ID FROM INV_STOCK_COMMITMENT
         WHERE STOCK_COMMITMENT_ID > v_last AND COMMITTED_AT < CURDATE() - INTERVAL 5 YEAR AND STOCK_COMMITMENT_STATUS_CD = 'CLOSED'
         ORDER BY STOCK_COMMITMENT_ID LIMIT 1000;""",
    f"""        SELECT c.STOCK_COMMITMENT_ID FROM INV_STOCK_COMMITMENT c
         WHERE c.STOCK_COMMITMENT_ID > v_last AND c.COMMITTED_AT < CURDATE() - INTERVAL 5 YEAR AND c.STOCK_COMMITMENT_STATUS_CD = 'CLOSED'
           AND NOT {P.HOLD_COMMITMENT}
         ORDER BY c.STOCK_COMMITMENT_ID LIMIT 1000;""")
sub("""    SELECT COUNT(*) INTO v_open FROM INV_STOCK_COMMITMENT WHERE COMMITTED_AT < CURDATE() - INTERVAL 5 YEAR AND STOCK_COMMITMENT_STATUS_CD <> 'CLOSED';   -- 진행 중이라 남긴 행""",
    """    SELECT COALESCE(SUM(STOCK_COMMITMENT_STATUS_CD <> 'CLOSED'), 0), COALESCE(SUM(STOCK_COMMITMENT_STATUS_CD = 'CLOSED'), 0) INTO v_open, v_held
      FROM INV_STOCK_COMMITMENT WHERE COMMITTED_AT < CURDATE() - INTERVAL 5 YEAR;   -- 진행 중이라 남긴 행, 끝났는데 남은 행
    SET v_held = GREATEST(v_held - v_locked, 0);   -- 끝났는데 남은 행에서 잠겨 넘긴 수를 빼면 할인 실적이 확정되지 않아 남긴 행""")
sub("'keptOpen', v_open)", "'keptOpen', v_open, 'keptUnsettledDiscount', v_held)")
out = f"""-- V121__inv_commitment_purge_discount.sql: 재고 확보 5년 정리가 할인 실적이 확정되지 않은 주문의 확보를 남긴다
-- tools/pdfgen/ddl/next/commit_purge.py가 V39와 할인 정리 조건에서 만든다. 손으로 고치지 않는다.
-- 근거: PM-189 A, PM-173 A, IC-403 A

SET NAMES utf8mb4;
DROP PROCEDURE INV_COMMITMENT_PURGE_RUN;
DELIMITER $$
{body}
DELIMITER ;
"""
if '--out' in sys.argv: open(sys.argv[sys.argv.index('--out') + 1], 'w', encoding='utf-8').write(out)
else: print(out)
