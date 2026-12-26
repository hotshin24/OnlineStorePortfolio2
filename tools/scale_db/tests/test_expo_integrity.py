import pathlib
import re
import sqlite3
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[3]
SQL = ROOT / 'docs/settlement-audit/C42-010/무결성.sql'

class IntegrityTest(unittest.TestCase):
    def test_sql_is_read_only_and_bounded(self):
        sql = SQL.read_text()
        clean = re.sub(r'--[^\n]*', '', sql)
        self.assertNotRegex(clean, r'(?i)\b(INSERT|UPDATE|DELETE|ALTER|DROP|CREATE|CALL)\b')
        self.assertIn('max_execution_time = 55000', sql)
        for name in ['order_payment', 'refund_balance', 'stock_ledger', 'stock_commitment', 'shipment_qty', 'sales_stat', 'product_stat', 'settlement', 'duplicate', 'orphan', 'status']:
            self.assertIn(name, sql)

    def test_stock_missing_ledger_and_canceling_deltas_still_fail(self):
        sql = SQL.read_text()
        query = sql.split('-- BEGIN stock_ledger\n')[1].split('-- END stock_ledger')[0]
        db = sqlite3.connect(':memory:')
        db.executescript('''CREATE TABLE INV_STOCK(STOCK_ID INT, NORMAL_QTY INT, INSPECTION_PENDING_QTY INT, DEFECTIVE_QTY INT, HOLD_QTY INT);
CREATE TABLE INV_STOCK_LEDGER(STOCK_ID INT,NORMAL_DELTA_QTY INT,INSPECTION_PENDING_DELTA_QTY INT,DEFECTIVE_DELTA_QTY INT,HOLD_DELTA_QTY INT);
INSERT INTO INV_STOCK VALUES(1,10,0,0,0),(2,10,0,0,0),(3,0,0,0,0),(4,5,0,0,0);
INSERT INTO INV_STOCK_LEDGER VALUES(1,10,0,0,0),(2,9,0,1,0),(4,5,0,0,0);''')
        name, count, amount = db.execute(query, {'stock_lo': 1, 'stock_hi': 1001}).fetchone()
        self.assertEqual(name, 'stock_ledger')
        self.assertEqual(count, 2)  # 2번은 정상 -1/불량 +1, 3번은 0개여도 원장 없음
        self.assertEqual(amount, 0)  # 수량 차이를 돈으로 꾸미지 않음

    def test_dispatch_before_courier_pickup_counts_as_shipped(self):
        sql = SQL.read_text()
        query = sql.split('-- BEGIN shipment_qty\n')[1].split('-- END shipment_qty')[0]
        db = sqlite3.connect(':memory:')
        db.executescript("""CREATE TABLE DLV_SHIPMENT_REQUEST_ITEM(SHIPMENT_REQUEST_ITEM_ID INT, SHIPPED_QTY INT, REMAINING_SHIP_QTY INT);
CREATE TABLE DLV_SHIPMENT_WAYBILL_ITEM(SHIPMENT_REQUEST_ITEM_ID INT, SHIPMENT_WAYBILL_ID INT, NET_SHIPPED_QTY INT);
CREATE TABLE DLV_SHIPMENT_WAYBILL(SHIPMENT_WAYBILL_ID INT,SHIPMENT_ID INT,PICKED_UP_AT TEXT,SHIPMENT_WAYBILL_STATUS_CD TEXT);
CREATE TABLE DLV_SHIPMENT(SHIPMENT_ID INT,SHIPPED_AT TEXT,SHIPMENT_STATUS_CD TEXT);
INSERT INTO DLV_SHIPMENT_REQUEST_ITEM VALUES(1,2,0),(2,0,1),(3,0,2);
INSERT INTO DLV_SHIPMENT_WAYBILL_ITEM VALUES(1,1,2),(2,2,1),(3,3,2);
INSERT INTO DLV_SHIPMENT_WAYBILL VALUES(1,1,NULL,'WAYBILL_ISSUED'),(2,2,NULL,'WAYBILL_ISSUED'),(3,3,'2026-12-21','WAYBILL_ISSUED');
INSERT INTO DLV_SHIPMENT VALUES(1,'2026-12-21','SHIPPED'),(2,NULL,'AWAITING_DISPATCH'),(3,'2026-12-21','DISPATCH_VOIDED');""")
        self.assertEqual(db.execute(query, {'entity_lo':1,'entity_hi':4}).fetchone(), ('shipment_qty',0,0))

    def test_monthly_fee_line_does_not_make_item_cost_unknown(self):
        sql = SQL.read_text()
        query = sql.split('-- BEGIN settlement_monthly\n')[1].split('-- END settlement_monthly')[0]
        query = query.replace('<=>', 'IS')
        db = sqlite3.connect(':memory:')
        db.create_function('DATE_FORMAT', 2, lambda value, fmt: value[:7].replace('-', ''))
        cols = 'RECOGNITION_YM TEXT,SALES_CHANNEL_CD TEXT,BRAND_ID INT,TAXATION_TYPE_CD TEXT,NET_REVENUE_AMT INT,SUPPLY_REVENUE_AMT INT,VAT_AMT INT,GROSS_SALES_AMT INT,DISCOUNT_AMT INT,POINT_USED_AMT INT,RECOGNIZED_QTY INT,COST_AMT INT,FREIGHT_COST_AMT INT,RETURN_REVENUE_AMT INT'
        db.execute('CREATE TABLE SCM_SETTLEMENT_REVENUE_LEDGER('+cols+',SKU_ID INT,REVENUE_EVENT_CD TEXT,ORDER_ITEM_ID INT)')
        db.execute('CREATE TABLE SCM_SETTLEMENT_MONTHLY_REVENUE('+cols+',LEDGER_ROW_CNT INT)')
        db.executescript("""INSERT INTO SCM_SETTLEMENT_REVENUE_LEDGER VALUES('202612','PC',NULL,'TAXABLE',110,100,10,110,0,0,0,NULL,NULL,0,NULL,'DELIVERY_FEE',NULL);
INSERT INTO SCM_SETTLEMENT_MONTHLY_REVENUE VALUES('202612','PC',NULL,'TAXABLE',110,100,10,110,0,0,0,0,0,0,1);""")
        self.assertEqual(db.execute(query, {'from':'2026-12-01'}).fetchone(), ('settlement_monthly_revenue',0,0))

if __name__ == '__main__':
    unittest.main()
