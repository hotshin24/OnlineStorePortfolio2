import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location('affected', Path(__file__).with_name('affected_tests.py'))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class PlanTest(unittest.TestCase):
    def selected(self, plan):
        return {row['file'] for row in plan['selected']}

    def test_final_and_common_inputs_never_exclude(self):
        for files, final in [([], False), (['frontend/customer/src/page.tsx'], True),
                             (['backend/src/main/resources/mapper/order.xml'], False),
                             (['frontend/e2e/lib/global-setup.ts'], False),
                             (['deleted/unknown.file'], False)]:
            result = module.plan(files, final)
            self.assertEqual(result['mode'], 'full')
            self.assertFalse(result['excluded'])

    def test_customer_change_retains_mock_and_mandatory_suites(self):
        result = module.plan(['frontend/customer/src/app/page.tsx'])
        selected = self.selected(result)
        self.assertEqual(result['mode'], 'affected')
        self.assertIn('frontend/e2e/tests/customer/auth.spec.ts', selected)
        self.assertIn('frontend/e2e/mock/customer.spec.ts', selected)
        self.assertTrue(any('AppAccountTest' in path for path in selected))
        self.assertTrue(any('RaceTest' in path for path in selected))
        self.assertTrue(any('perm-ai' in path for path in selected))
        self.assertTrue(result['excluded'])
        self.assertTrue(all(row['reason'] for row in result['excluded']))

    def test_java_retains_integration_and_clients(self):
        result = module.plan(['backend/src/main/java/com/shop/product/service/SalePeriod.java'])
        selected = self.selected(result)
        # Even an absent/renamed input safely falls back to full.
        self.assertIn('frontend/e2e/tests/customer/auth.spec.ts', selected)
        self.assertTrue(any('AppAccountTest' in path for path in selected))

    def test_removed_java_is_full(self):
        self.assertEqual(module.plan(['backend/src/main/java/com/shop/Missing.java'])['mode'], 'full')


if __name__ == '__main__':
    unittest.main()
