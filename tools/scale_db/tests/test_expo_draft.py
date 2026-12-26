import datetime as dt
import importlib.util
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[3]
SPEC = importlib.util.spec_from_file_location('expo_draft', ROOT / 'tools/scale_db/expo_draft.py')

class ExpoDraftTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.m = importlib.util.module_from_spec(SPEC)
        SPEC.loader.exec_module(cls.m)

    def test_week_total_and_weekday_event_variation(self):
        rows = self.m.plan(dt.datetime(2026, 12, 28))
        self.assertEqual(len(rows), 7)
        self.assertEqual(sum(r['orders'] for r in rows), 2150 * 7)
        self.assertEqual(sum(r['net_target_won'] for r in rows), 2150 * 7 * 600000)
        self.assertGreater(rows[4]['orders'], rows[0]['orders'])
        self.assertGreater(rows[5]['orders'], rows[0]['orders'])
        self.assertTrue(all(r['until_exclusive'][:10] > r['day'] for r in rows))

    def test_morning_is_prefix_of_same_day(self):
        midnight = self.m.plan(dt.datetime(2026, 12, 28))
        morning = self.m.plan(dt.datetime(2026, 12, 28, 9))
        later = self.m.plan(dt.datetime(2026, 12, 28, 10))
        self.assertEqual(morning[:7], midnight)
        self.assertEqual(morning[-1]['orders'], 2150 * 9 // 24)
        self.assertLess(morning[-1]['orders'], later[-1]['orders'])
        self.assertEqual(self.m.request_key(morning[-1]['day'], 0),
                         self.m.request_key(later[-1]['day'], 0))

    def test_reject_outside_scope(self):
        for end in [dt.datetime(2026,12,20), dt.datetime(2026,12,29), dt.datetime(2026,12,28,13)]:
            with self.assertRaises(ValueError):
                self.m.plan(end)

    def test_schema_gate_and_official_aggregation(self):
        sql = self.m.preflight_sql()
        self.assertIn("version = '342'", sql)
        for name in ['PAY_PAYMENT_REFUND', 'DLV_SHIPMENT_WAYBILL_ITEM', 'PRD_SKU_SALES_DAILY_STAT', 'PRD_STYLE_DISPLAY_CONTENT_HIST']:
            self.assertIn(name, sql)
        sql = self.m.aggregate_sql('2026-12-27')
        self.assertIn('SYS_STAT_DAILY_AGGREGATE_RUN', sql)
        self.assertIn('PRD_SALES_AGGREGATE_RUN', sql)
        self.assertNotRegex(sql, r'(?i)\b(INSERT|UPDATE|DELETE|ALTER)\b')

    def test_today_is_live_and_morning_aggregate_stops_at_yesterday(self):
        with self.assertRaises(ValueError):
            self.m.aggregate_sql('2026-12-28')

    def test_preflight_columns_exist_in_checkout_ddl(self):
        ddl = '\n'.join(p.read_text() for p in (ROOT / 'db/migration').glob('*.sql'))
        for table, columns in self.m.COLUMNS.items():
            match = re.search(r'CREATE TABLE ' + table + r' \((.*?)\) ENGINE', ddl, re.S)
            self.assertIsNotNone(match, table)
            for column in columns:
                self.assertRegex(match.group(1), r'(?m)^  ' + column + r' ', table + '.' + column)

if __name__ == '__main__':
    unittest.main()
