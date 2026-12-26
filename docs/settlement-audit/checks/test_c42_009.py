"""원본 출력만 읽는 C42-009 검산. DB/네트워크/외부 패키지를 사용하지 않는다.

C42_SALES_SOURCE=/.../jobs/규모조사 python3 -B -m unittest discover \
  -s docs/settlement-audit/checks -p test_c42_009.py -v
"""
import datetime as dt
from decimal import Decimal as D, ROUND_HALF_UP
import os
from pathlib import Path
import unittest


def rounded(value, places=0):
    return D(value).quantize(D(10) ** -places, rounding=ROUND_HALF_UP)


def rows(path):
    return [[cell.strip() for cell in line.strip().strip('|').split('|')]
            for line in path.read_text().splitlines() if line.startswith('|')]


class SnapshotArithmeticTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        source = Path(os.environ.get('C42_SALES_SOURCE',
                      str(Path(__file__).parent / 'fixtures' / 'C42-009')))
        cls.data = {name: rows(source / f'shop-{name}.2.txt')
                    for name in ('preview', 'view')}

    def test_period_subtraction_divisors_and_aov(self):
        divisors = {'today': 1, 'yesterday': 1, 'last7': 7, 'last30': 30,
                    'last90': 90, '2026': (dt.date(2026, 12, 26) - dt.date(2026, 1, 1)).days + 1}
        self.assertEqual(divisors['2026'], 360)
        for name, data in self.data.items():
            selected = [r for r in data if r[0] in divisors]
            self.assertEqual(len(selected), 6)
            for r in selected:
                with self.subTest(database=name, period=r[0]):
                    count, paid, refund, net, daily, opd = map(D, r[1:7])
                    self.assertEqual(paid - refund, net)
                    self.assertEqual(rounded(net / divisors[r[0]]), daily)
                    self.assertEqual(rounded(count / divisors[r[0]], 2), opd)
                    self.assertEqual(str(rounded(paid / count)) if count else 'NULL', r[7])

    def test_quantity_denominators(self):
        for name, data in self.data.items():
            header = next(i for i, r in enumerate(data) if r[0] == 'qty')
            qty, canceled, returned, cp, rp, oc, ort, orders = map(D, data[header + 1])
            with self.subTest(database=name):
                self.assertEqual(rounded(100 * canceled / qty, 1), cp)
                self.assertEqual(rounded(100 * returned / qty, 1), rp)
                self.assertLessEqual(oc, orders)
                self.assertLessEqual(ort, orders)

    def test_preview_monthly_and_period_have_different_cutoffs(self):
        data = self.data['preview']
        year = next(r for r in data if r[0] == '2026')
        months = [r for r in data if r[0] in ('202611', '202612')]
        self.assertEqual(len(months), 2)
        # 미확정 원인의 차이 자체를 보존한다. 미래 날짜 여부는 추가 SQL로 확인한다.
        self.assertEqual([sum(int(r[i]) for r in months) - int(year[i])
                          for i in (1, 2, 3, 4)], [2, 827000, 504000, 323000])

    def test_pre_today_source_stat_differences(self):
        expected = {'preview': (3, 428300, 360300, 68000),
                    'view': (28, 32925780, 3943200, 28982580)}
        for name, data in self.data.items():
            raw = next(r for r in data if r[0] == 'last90')
            header = next(i for i, r in enumerate(data) if r[0] == 'stat_days')
            stat = data[header + 1]
            self.assertEqual(tuple(int(raw[i]) - int(stat[i + 2]) for i in (1, 2, 3, 4)), expected[name])


class ScaleArithmeticTest(unittest.TestCase):
    def test_net_scale_requires_more_paid_orders_when_refunded(self):
        daily = D(470_000_000_000) / 365
        net91 = daily * 91
        self.assertEqual(rounded(daily), 1287671233)
        self.assertEqual(rounded(net91), 117178082192)
        self.assertEqual(rounded(daily / 720000), 1788)
        self.assertEqual(rounded(net91 / D('.83') / 720000), 196081)
        self.assertEqual(rounded(net91 / D('.83') / 720000 / 91), 2155)


if __name__ == '__main__':
    unittest.main()
