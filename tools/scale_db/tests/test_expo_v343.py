import pathlib
import unittest
ROOT = pathlib.Path(__file__).resolve().parents[3]
class ExpoV343Test(unittest.TestCase):
    def test_copy_audit_contract(self):
        sql = (ROOT / 'docs/settlement-audit/C42-021/audit.sql').read_text()
        for token in ['READ ONLY', 'information_schema.tables', 'information_schema.columns', 'shop_expo', 'shop', 'AFTER_ORDER_ITEM_ROW_VER', 'stock_baseline_changed', 'source_paid', 'stored_paid', 'ROLLBACK']:
            self.assertIn(token, sql)
    def test_runner_disables_schema_changes_and_guards_version(self):
        source = (ROOT / 'backend/src/test/java/com/shop/demo/ExpoOrders.java').read_text()
        self.assertIn('--spring.flyway.enabled=false', source)
        self.assertIn('CAST(version AS UNSIGNED) >= 344', source)
        self.assertIn('WHERE success = 0', source)
        self.assertIn('ORD_ORDER_ITEM_DETAIL', source)
        self.assertIn('shop_expo', source)

class StockBaselineTest(unittest.TestCase):
    def test_same_count_different_keys_or_vectors_is_detected(self):
        import sqlite3
        db = sqlite3.connect(':memory:')
        for schema in ['shop', 'shop_expo']:
            db.execute(f"ATTACH DATABASE ':memory:' AS {schema}")
            db.execute(f'CREATE TABLE {schema}.INV_STOCK(STOCK_ID, NORMAL_QTY, INSPECTION_PENDING_QTY, DEFECTIVE_QTY, HOLD_QTY)')
            db.execute(f'CREATE TABLE {schema}.INV_STOCK_LEDGER(STOCK_ID, NORMAL_DELTA_QTY, INSPECTION_PENDING_DELTA_QTY, DEFECTIVE_DELTA_QTY, HOLD_DELTA_QTY)')
            db.executemany(f'INSERT INTO {schema}.INV_STOCK VALUES(?,?,0,0,0)', [(1,10),(2,20)])
            db.executemany(f'INSERT INTO {schema}.INV_STOCK_LEDGER VALUES(?,?,0,0,0)', [(1,9),(2,20)])
        sql=(ROOT/'docs/settlement-audit/C42-021/audit.sql').read_text()
        query=sql[sql.index('WITH source_ledger'):sql.index('-- 변경 순서')].strip().replace('<=>',' IS ')
        self.assertEqual(db.execute(query).fetchall(), [])
        db.execute('UPDATE shop_expo.INV_STOCK_LEDGER SET NORMAL_DELTA_QTY=8 WHERE STOCK_ID=1')
        self.assertEqual([r[1] for r in db.execute(query)], [1])
        db.execute('UPDATE shop_expo.INV_STOCK_LEDGER SET NORMAL_DELTA_QTY=10 WHERE STOCK_ID=1')
        db.execute('UPDATE shop_expo.INV_STOCK_LEDGER SET NORMAL_DELTA_QTY=19 WHERE STOCK_ID=2')
        self.assertEqual([r[1] for r in db.execute(query)], [1,2])
        db.execute('DELETE FROM shop_expo.INV_STOCK_LEDGER WHERE STOCK_ID=2')
        self.assertIn(2,[r[1] for r in db.execute(query)])
