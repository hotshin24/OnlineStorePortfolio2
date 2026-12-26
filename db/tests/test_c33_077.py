"""DB를 켜지 않고 이 변경의 마이그레이션 순서와 제약 누락을 확인한다."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]

class MigrationShapeTest(unittest.TestCase):
    def test_cash_receipt_backfill_precedes_constraints(self):
        sql = (ROOT / 'db/migration/V70__pay_issue.sql').read_text()
        add = sql.index('ADD COLUMN ISSUE_REQUEST_NO')
        fill = sql.index('UPDATE PAY_CASH_RECEIPT')
        required = sql.index('MODIFY COLUMN ISSUE_REQUEST_NO')
        self.assertLess(add, fill)
        self.assertLess(fill, required)
        self.assertIn("CONCAT('CR-LEGACY-', CASH_RECEIPT_ID)", sql)
        self.assertRegex(sql[add:fill], r'utf8mb4_bin NULL COMMENT')

    def test_freebie_is_a_reconciliation_with_a_freebie_target(self):
        sql = (ROOT / 'db/migration/V345__inv_freebie_recon_constraints.sql').read_text()
        self.assertIn("WHEN STOCK_EXCEPTION_TYPE_CD = 'INTERNAL_RECONCILIATION_FREEBIE' THEN FREEBIE_STOCK_ID IS NOT NULL", sql)
        recon = re.search(r'ADD CONSTRAINT CK_INV_STOCK_EXCEPTION_RECON_COLUMNS CHECK (.*);', sql).group(1)
        self.assertEqual(recon.count("'INTERNAL_RECONCILIATION_FREEBIE'"), 2)

    def test_batch_lock_acquire_and_release_use_same_database_name(self):
        sql = (ROOT / 'db/migration/V346__batch_database_named_lock.sql').read_text()
        names = re.findall(r'(?:GET_LOCK|RELEASE_LOCK)\((CONCAT\([^\n]+?\))[,)]', sql)
        self.assertEqual(len(names), 3)
        self.assertTrue(all('DATABASE()' in name and 'SHA2' in name for name in names))
        self.assertEqual(names[0], names[1])

if __name__ == '__main__':
    unittest.main()
