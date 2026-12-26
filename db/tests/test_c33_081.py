"""DB를 켜지 않고 조회 경로와 기존 SQL의 결과 동등성을 검사한다."""
from pathlib import Path
import sqlite3
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]

class SlowReadTest(unittest.TestCase):
    def test_flow_uses_date_leading_indexes(self):
        sql = (ROOT / 'db/migration/V349__admin_order_flow_indexes.sql').read_text()
        for col in ('SHIPPED_AT', 'DELIVERED_AT', 'PURCHASE_CONFIRMED_AT'):
            self.assertIn('(' + col + ')', sql)

    def test_payment_uses_required_and_order_index(self):
        sql = (ROOT / 'db/migration/V350__admin_payment_exception_indexes.sql').read_text()
        self.assertIn('MANUAL_CHECK_REQUIRED_YN, (MANUAL_CHECK_RESOLVED_AT IS NOT NULL), UPDATED_AT', sql)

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

if __name__ == '__main__':
    unittest.main()
