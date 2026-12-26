from pathlib import Path
import re
import unittest

class AuditContract(unittest.TestCase):
    def test_read_only_and_window(self):
        sql = Path(__file__).with_name('통계대조.sql').read_text()
        code = re.sub(r'--[^\n]*', '', sql)
        self.assertFalse(re.search(r'\b(INSERT|UPDATE|DELETE|CALL|CREATE|DROP|ALTER)\b', code, re.I))
        self.assertIn('INTERVAL 28 DAY', sql)
        self.assertIn('START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY', sql)
    def test_scopes_and_missing_rows(self):
        sql = Path(__file__).with_name('통계대조.sql').read_text()
        for term in ['F025', 'F026', 'F027', 'F052', 'WITHDRAWAL_DEPOSIT_REFUND',
                     'MISSING\\_REFUND', 'WITHDRAW_RETURN', 'stored_missing', 'raw_missing',
                     'SYS_STAT_DAILY_MEMBER', 'MBR_JOIN_ATTRIBUTION', 'PAYMENT_METHOD_DISCOUNT_AMT']:
            self.assertIn(term, sql)
        self.assertIn('LAG(k.CUM)', sql)
        self.assertIn('ROLLBACK;', sql)

if __name__ == '__main__':
    unittest.main()
