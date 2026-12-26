import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[3]

class ExpoExecuteTest(unittest.TestCase):
    def test_manifest_is_stable_service_keys_and_full_week(self):
        spec = importlib.util.spec_from_file_location('expo_execute', ROOT / 'tools/scale_db/expo_execute.py')
        m = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(m)
        rows = m.manifest()
        self.assertEqual(len(rows), 14996)
        self.assertEqual(len({r['key'] for r in rows}), 14996)
        self.assertEqual(len({r['day'] for r in rows}), 7)
        self.assertEqual(rows[0]['day'], '2026-12-20')
        self.assertEqual(rows[-1]['day'], '2026-12-26')
        from collections import Counter
        counts = Counter(r['day'] for r in rows)
        self.assertGreater(counts['2026-12-20'], counts['2026-12-21'])
        self.assertGreater(counts['2026-12-26'], counts['2026-12-25'])
        self.assertEqual(rows, m.manifest())
        for row in rows:
            self.assertRegex(row['key'], r'^[A-Za-z0-9_-]{8,64}$')
            self.assertIn(row['outcome'], ['DELIVERED', 'CANCELED', 'RETURNED'])
        self.assertEqual({r['outcome'] for r in rows[:50]}, {'DELIVERED', 'CANCELED', 'RETURNED'})

    def test_resume_and_observed_channel_guards(self):
        source = (ROOT / 'backend/src/test/java/com/shop/demo/ExpoOrders.java').read_text()
        self.assertIn('CAST(version AS UNSIGNED) >= 344', source)
        self.assertIn("ORDERED_AT >= '2026-12-13'", source)
        self.assertIn("ORDERED_AT < '2026-12-20'", source)
        self.assertIn('EXPO_SKIP', source)
        self.assertIn('SALES_CHANNEL_CD FROM ORD_ORDER', source)

    def test_runner_has_no_direct_writes_and_uses_services(self):
        source = (ROOT / 'backend/src/test/java/com/shop/demo/ExpoOrders.java').read_text()
        self.assertNotRegex(source, r'(?i)\b(INSERT|UPDATE|DELETE|ALTER)\s')
        for call in ['orders.create(', 'payments.start(', 'payments.confirm(', 's.ship(', 's.deliver(', 's.cancel(', 's.withdraw(', 's.refunds.process(']:
            self.assertIn(call, source)
        self.assertIn('shop-expo', source)
        self.assertIn('FAKE', source)
        self.assertIn('TransactionTemplate', source)

if __name__ == '__main__':
    unittest.main()
