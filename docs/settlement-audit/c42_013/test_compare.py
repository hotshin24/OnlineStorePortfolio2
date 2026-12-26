import importlib.util
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location('compare', Path(__file__).with_name('compare.py'))
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)

class EvidenceCompareTest(unittest.TestCase):
    def row(self, **changes):
        r = dict(feature='F052', metric='paidAmt', candidate='a'*40,
                 snapshot='review-01', period='2026-12-01/2026-12-26',
                 scope='all-channels;test=N', screen='9007199254740993',
                 api='9007199254740993', ledger='9007199254740993',
                 screen_ref='screen-01', api_ref='api-01', ledger_ref='sql-01')
        return r | changes

    def test_exact_large_integer(self):
        self.assertEqual(m.check([self.row()]), [])

    def test_small_difference(self):
        self.assertTrue(m.check([self.row(api='9007199254740992')]))

    def test_missing_is_not_zero(self):
        self.assertTrue(m.check([self.row(screen='0', api='0', ledger='')]))

    def test_nonfinite_and_bad_number(self):
        for value in ['NaN', 'Infinity', 'null', 'N/A']:
            with self.subTest(value=value):
                self.assertTrue(m.check([self.row(ledger=value)]))

    def test_empty_duplicate_and_mixed_candidate(self):
        self.assertTrue(m.check([]))
        self.assertTrue(m.check([self.row(), self.row()]))
        self.assertTrue(m.check([self.row(), self.row(metric='netSalesAmt', candidate='b'*40)]))

    def test_provenance_required(self):
        for key in ['candidate', 'snapshot', 'period', 'scope', 'screen_ref', 'api_ref', 'ledger_ref']:
            with self.subTest(key=key):
                self.assertTrue(m.check([self.row(**{key: ''})]))


class SqlSafetyTest(unittest.TestCase):
    def test_read_only_and_expected_sections(self):
        import re
        sql = Path(__file__).with_name('evidence.sql').read_text()
        body = re.sub(r'--[^\n]*', '', sql)
        self.assertNotRegex(body.upper(), r'\b(INSERT|UPDATE|DELETE|CALL|ALTER|DROP|CREATE|TRUNCATE|COMMIT)\b')
        self.assertIn('READ ONLY', sql)
        self.assertIn('ROLLBACK;', sql)
        for feature in ['F052', 'F053', 'F099', 'F100']:
            self.assertIn(feature, sql)

if __name__ == '__main__':
    unittest.main()
