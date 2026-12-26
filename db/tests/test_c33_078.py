"""DB 없이 실제 동의 SQL의 경계·동률·반복 선택을 독립적인 상태 계산과 대조한다.
SQLite는 MySQL 실행계획 검증을 대신하지 않는다. DATETIME CAST만 SQLite에 맞춰 생략한다.
"""
from pathlib import Path
from collections import defaultdict
import random
import sqlite3
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
ITEMS = ('ADVERTISING_SMS', 'ADVERTISING_EMAIL', 'NIGHT_ADVERTISING')

class ConsentEquivalenceTest(unittest.TestCase):
    def test_real_sql_matches_state_at_boundaries(self):
        tree = ET.parse(ROOT / 'backend/src/main/resources/mapper/admin/AdminDashboardMapper.xml')
        sql = tree.find(".//select[@id='consents']").text
        sql = sql.replace('CAST(#{to} AS DATETIME(6))', ':toAt').replace('CAST(#{from} AS DATETIME(6))', ':fromAt')
        rng = random.Random(33078)
        with sqlite3.connect(':memory:') as db:
            db.execute('CREATE TABLE MBR_MEMBER (MEMBER_ID INTEGER, MEMBER_STATUS_CD TEXT, TEST_ACCOUNT_YN TEXT)')
            db.execute('CREATE TABLE MBR_CONSENT (CONSENT_ID INTEGER, MEMBER_ID INTEGER, CONSENT_ITEM_CD TEXT, AGREED_YN TEXT, CONSENT_CHANGED_AT TEXT)')
            members = [(i, rng.choice(['ACTIVE', 'DORMANT', 'WITHDRAWAL_PENDING', 'SUSPENDED', 'WITHDRAWN']), rng.choice(['N','N','N','Y'])) for i in range(1, 101)]
            db.executemany('INSERT INTO MBR_MEMBER VALUES (?,?,?)', members)
            history = [(i, rng.randrange(1, 101), rng.choice(ITEMS), rng.choice(['Y','N']), f'2026-12-{rng.randrange(20, 29):02d} 00:00:00') for i in range(1, 2001)]
            db.executemany('INSERT INTO MBR_CONSENT VALUES (?,?,?,?,?)', history)
            eligible = {i for i, state, test in members if state != 'WITHDRAWN' and test == 'N'}
            for start, end in [(f'2026-12-{d:02d} 00:00:00', f'2026-12-{d+1:02d} 00:00:00') for d in range(20, 28)]:
                groups = defaultdict(list)
                for row in history:
                    if row[1] in eligible:
                        groups[row[1], row[2]].append(row)
                expected = {item: [0, 0, 0] for item in ITEMS}
                for (_, item), rows in groups.items():
                    def choice(boundary):
                        choices = [r for r in rows if r[4] < boundary]
                        return max(choices, key=lambda r: (r[4], r[0]))[3] if choices else 'N'
                    before, after = choice(start), choice(end)
                    v = expected[item]
                    v[0] += after == 'Y'
                    v[1] += before == 'N' and after == 'Y'
                    v[2] += before == 'Y' and after == 'N'
                actual = {r[0]: list(r[1:]) for r in db.execute(sql, {'toAt': end, 'fromAt': start})}
                self.assertEqual(expected, actual, (start, end))

if __name__ == '__main__':
    unittest.main()
