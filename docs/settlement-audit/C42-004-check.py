"""DB를 켜지 않는 검수 자료 안전장치 확인. SQL 실행 검증을 대신하지 않는다."""
from pathlib import Path
import unittest

class FixtureContract(unittest.TestCase):
    def test_fixture_is_opt_in_and_reversible(self):
        sql = Path('docs/settlement-audit/F099_자료.sql').read_text()
        self.assertIn('DATABASE() = @f099_allowed_db', sql)
        self.assertIn("SET @f099_allowed_db = NULL", sql)
        self.assertIn('START TRANSACTION', sql)
        self.assertIn('ROLLBACK;', sql)
        self.assertIn('NOT EXISTS', sql)
        self.assertNotRegex(sql, r'(?im)^\s*(UPDATE|DELETE|ALTER|DROP|CREATE|TRUNCATE)\s')

    def test_transaction_reconciliation_has_both_refund_scopes(self):
        sql = Path('docs/settlement-audit/C42-004-ST17.sql').read_text()
        for column in ('PAYMENT_REFUND_COMPLETED_AMT', 'REFUND_TOTAL_AMT',
                       'POINT_RESTORE_AMT', 'DEPOSIT_RESTORE_AMT',
                       'ORDER_TEST_ACCOUNT_YN', 'WITHDRAWAL_DEPOSIT_REFUND'):
            self.assertIn(column, sql)
        self.assertIn('stat_refund - dashboard_refund', sql)

if __name__ == '__main__':
    unittest.main()
