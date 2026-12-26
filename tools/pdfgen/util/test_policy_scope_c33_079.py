"""승인 원문의 적용 시점과 서버 배포 목록을 대조한다."""
import unittest
from pathlib import Path
from policy_range import SCOPE, scope_tsv


class PolicyScopeTest(unittest.TestCase):
    def test_approved_scopes(self):
        for group, key, expected in (
            ('DELIVERY_POLICY', 'PICKUP_COUNT_DUE_BUSINESS_DAYS', 'NEXT_DECISION'),
            ('MEMBER_POLICY', 'PROFILE_IMAGE_REJECTED_RETENTION_PERIOD', 'NEW_TRANSACTION'),
            ('PROMOTION_POLICY', 'DISCOUNT_STAT_CHANGE_RETENTION_PERIOD', 'EXISTING_RECORD'),
        ):
            self.assertEqual(SCOPE.get((group, key)), expected, key)

    def test_server_resource_matches_source(self):
        server = Path(__file__).resolve().parents[3] / 'backend/src/main/resources/ops/policy_apply_scope.tsv'
        self.assertEqual(server.read_text(), scope_tsv())


if __name__ == '__main__':
    unittest.main()
