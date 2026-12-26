"""DB를 켜지 않고 조회 경로와 기존 SQL의 결과 동등성을 검사한다."""
from pathlib import Path
import sqlite3
import unittest
import xml.etree.ElementTree as ET

try:
    from .c33_081_queries import render
except ImportError:
    from c33_081_queries import render

ROOT = Path(__file__).resolve().parents[2]

class SlowReadTest(unittest.TestCase):
    def test_flow_uses_date_leading_indexes(self):
        sql = (ROOT / 'db/migration/V349__admin_order_flow_indexes.sql').read_text()
        for col in ('SHIPPED_AT', 'DELIVERED_AT', 'PURCHASE_CONFIRMED_AT'):
            self.assertIn('(' + col + ')', sql)

    def test_payment_uses_required_and_order_index(self):
        sql = (ROOT / 'db/migration/V350__admin_payment_exception_indexes.sql').read_text()
        self.assertIn('MANUAL_CHECK_REQUIRED_YN, (MANUAL_CHECK_RESOLVED_AT IS NOT NULL), UPDATED_AT', sql)
        self.assertIn('(PAYMENT_STATUS_CD, NEXT_INQUIRY_AT)', sql)

    def test_stock_has_covering_correlated_indexes(self):
        sql = (ROOT / 'db/migration/V351__inventory_exception_read_indexes.sql').read_text()
        self.assertIn('STOCK_EXCEPTION_ID, STOCK_LEDGER_REASON_CD, ADJUSTMENT_DETAIL_REASON_CD, NORMAL_DELTA_QTY', sql)
        self.assertIn('RECONCILIATION_TYPE_CD, RECONCILIATION_TARGET_CD, RECONCILIATION_SCOPE_CD, RECONCILIATION_RUN_STATUS_CD, RECONCILIATION_DT, COMPARISON_CUTOFF_AT', sql)

    def test_flow_test_account_and_half_open_boundary(self):
        tree = ET.parse(ROOT / 'backend/src/main/resources/mapper/admin/AdminHomeMapper.xml')
        sql = ''.join(tree.find(".//select[@id='orderFlow']").itertext())
        sql = sql.replace('#{from}', ':start').replace('#{to}', ':end')
        with sqlite3.connect(':memory:') as db:
            db.executescript('''CREATE TABLE ORD_ORDER(ORDER_ID INTEGER PRIMARY KEY, PAYMENT_COMPLETED_AT TEXT);
CREATE TABLE ORD_MEMBER_ORDER_DETAIL(ORDER_ID INTEGER PRIMARY KEY, ORDER_TEST_ACCOUNT_YN TEXT);
CREATE TABLE DLV_SHIPMENT(SHIPPED_AT TEXT);
CREATE TABLE ORD_ORDER_ITEM_DETAIL(DELIVERED_AT TEXT, PURCHASE_CONFIRMED_AT TEXT);
INSERT INTO ORD_ORDER VALUES (1,'2026-12-26'),(2,'2026-12-26'),(3,'2026-12-27'),(4,'2026-12-26'),(5,NULL),(6,'2026-12-25');
INSERT INTO ORD_MEMBER_ORDER_DETAIL VALUES(1,'Y'),(2,'N');
INSERT INTO DLV_SHIPMENT VALUES ('2026-12-26'),('2026-12-27');
INSERT INTO ORD_ORDER_ITEM_DETAIL VALUES ('2026-12-26','2026-12-26'),(NULL,'2026-12-27');''')
            rows = db.execute(sql, {'start':'2026-12-26','end':'2026-12-27'}).fetchall()
            self.assertEqual(rows, [('2026-12-26',2,1,1,1)])

    def test_payment_actual_sql_keeps_resolved_unknown_exception(self):
        import re
        tree = ET.parse(ROOT / 'backend/src/main/resources/mapper/admin/AdminPaymentMapper.xml')
        node = tree.find(".//select[@id='findPaymentExceptions']")
        with sqlite3.connect(':memory:') as db:
            db.executescript("""CREATE TABLE PAY_PAYMENT(PAYMENT_ID INTEGER PRIMARY KEY, PAYMENT_NO TEXT, ORDER_ID INTEGER, PAYMENT_STATUS_CD TEXT, REQUEST_AMT INT, APPROVED_AMT INT, UNKNOWN_OCCURRED_AT TEXT, INQUIRY_CNT INT, NEXT_INQUIRY_AT TEXT);
CREATE TABLE ORD_ORDER(ORDER_ID INTEGER PRIMARY KEY, ORDER_NO TEXT);
CREATE TABLE PAY_PAYMENT_PROCESSING(PAYMENT_ID INTEGER PRIMARY KEY, MANUAL_CHECK_REQUIRED_YN TEXT, MANUAL_CHECK_REASON_CD TEXT, RESULT_CONFIRM_REASON_CN TEXT, MANUAL_CHECK_RESOLVED_AT TEXT, MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID INT, PG_PAYMENT_STATUS_RAW_VAL TEXT, PG_RESULT_CODE_RAW_VAL TEXT, CREATED_AT TEXT, UPDATED_AT TEXT);""")
            expected = []
            for ident, (required, resolved, status, next_at) in enumerate([
                ('Y',None,'UNKNOWN',None), ('Y','2026-12-25','UNKNOWN',None),
                ('Y','2026-12-25','UNKNOWN','2026-12-28'), ('Y','2026-12-25','APPROVED',None),
                ('N',None,'UNKNOWN',None), ('Y',None,'APPROVED',None)], 1):
                db.execute('INSERT INTO PAY_PAYMENT VALUES (?,?,?, ?,0,0,NULL,0,?)', (ident,str(ident),ident,status,next_at))
                db.execute('INSERT INTO ORD_ORDER VALUES (?,?)', (ident,str(ident)))
                db.execute('INSERT INTO PAY_PAYMENT_PROCESSING VALUES (?,?,NULL,NULL,?,NULL,NULL,NULL,NULL,?)', (ident,required,resolved,f'2026-12-{ident:02d}'))
                expected.append((ident, required, resolved, status, next_at))
            for include in (False, True):
                sql = render(tree, node, {'includeResolved': include, 'limit': ':limit'})
                sql = re.sub(r' FORCE INDEX \(.*?\)', '', sql).replace('STRAIGHT_JOIN', 'JOIN').replace('#{limit}', ':limit')
                for limit in (1, 3, 200):
                    actual = [r[0] for r in db.execute(sql, {'limit':limit})]
                    wanted = [r for r in expected if r[1] == 'Y' and (include or r[2] is None or r[3] == 'UNKNOWN' and r[4] is None)]
                    wanted.sort(key=lambda r: (r[2] is not None, r[0]))
                    self.assertEqual(actual, [r[0] for r in wanted[:limit]])

    def test_outdated_actual_expression_preserves_null_and_tuple_rules(self):
        import itertools
        tree = ET.parse(ROOT / 'backend/src/main/resources/mapper/inventory/ReconMapper.xml')
        text = ''.join(tree.find(".//sql[@id='excCols']").itertext())
        expression = text[text.index('CASE WHEN e.LAST_RECONCILIATION_RUN_ID'):text.index(' END AS OUTDATED')+4]
        with sqlite3.connect(':memory:') as db:
            db.executescript('CREATE TABLE INV_RECONCILIATION_RUN(RECONCILIATION_RUN_ID INT, RECONCILIATION_TYPE_CD TEXT, RECONCILIATION_TARGET_CD TEXT, RECONCILIATION_SCOPE_CD TEXT, RECONCILIATION_RUN_STATUS_CD TEXT, RECONCILIATION_DT TEXT, COMPARISON_CUTOFF_AT TEXT); CREATE TABLE INV_STOCK_EXCEPTION(LAST_RECONCILIATION_RUN_ID INT); INSERT INTO INV_STOCK_EXCEPTION VALUES(1);')
            for ld, lc, nd, nc, scope, state in itertools.product([None,'2026-12-25','2026-12-26'], [None,'01','02'], [None,'2026-12-25','2026-12-26'], [None,'01','02'], ['ALL','SELECTED'], ['COMPLETED','RUNNING']):
                db.execute('DELETE FROM INV_RECONCILIATION_RUN')
                db.executemany('INSERT INTO INV_RECONCILIATION_RUN VALUES (?,?,?,?,?,?,?)', [(1,'T','A','SELECTED','COMPLETED',ld,lc),(2,'T','A',scope,state,nd,nc)])
                actual = db.execute('SELECT '+expression+' FROM INV_STOCK_EXCEPTION e').fetchone()[0]
                wanted = db.execute("SELECT EXISTS(SELECT 1 FROM INV_RECONCILIATION_RUN lr JOIN INV_RECONCILIATION_RUN nr ON nr.RECONCILIATION_TYPE_CD=lr.RECONCILIATION_TYPE_CD AND nr.RECONCILIATION_TARGET_CD=lr.RECONCILIATION_TARGET_CD AND nr.RECONCILIATION_SCOPE_CD='ALL' AND nr.RECONCILIATION_RUN_STATUS_CD='COMPLETED' AND (nr.RECONCILIATION_DT,nr.COMPARISON_CUTOFF_AT)>(lr.RECONCILIATION_DT,lr.COMPARISON_CUTOFF_AT) WHERE lr.RECONCILIATION_RUN_ID=1)").fetchone()[0]
                self.assertEqual(actual, wanted)
            db.execute('UPDATE INV_STOCK_EXCEPTION SET LAST_RECONCILIATION_RUN_ID=NULL')
            self.assertIsNone(db.execute('SELECT '+expression+' FROM INV_STOCK_EXCEPTION e').fetchone()[0])

if __name__ == '__main__':
    unittest.main()
