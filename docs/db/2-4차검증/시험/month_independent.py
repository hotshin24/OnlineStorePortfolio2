"""한 달 정산 시험(S-9)의 독립 기대값 (23번). 10번 문서의 1·2장과 정책명세(정산)만 보고 만들었다.
3장, 기대값.json, month_test.py를 보기 전에 커밋했다. 단위는 원."""
import json
from fractions import Fraction as F
def tr(x):  # 0 쪽으로 버림 (WC-434 A)
    return int(x)
def vat(g): return tr(F(g, 11))
K, S = 110_000, 33_000
# 원가: 월 총평균 (WC-45 A)
k_in = 10*20_000 + 90*22_500; k_avg = F(k_in, 100); s_avg = F(11_000)
# 매출 줄 (수량, 품목, 판매금액, 할인): 예치금은 결제 수단이라 빼지 않는다 (WC-20 A)
jan = [(3,'K',3*K,33_000), (1,'S',S,0), (2,'K',2*K,0), (-1,'K',-K,0)]
feb = [(1,'K',K,0), (-1,'K',-K,0)]
def month(rows, fee):
    r = dict(gross=sum(x[2] for x in rows), discount=sum(x[3] for x in rows))
    r['goods_net'] = r['gross'] - r['discount']; r['delivery_fee'] = fee
    r['net'] = r['goods_net'] + fee
    r['vat'] = sum(vat(x[2]-x[3]) for x in rows) + vat(fee); r['supply'] = r['net'] - r['vat']
    r['cogs'] = int(sum(x[0]*(k_avg if x[1]=='K' else s_avg) for x in rows)); return r
J, B = month(jan, 3_000), month(feb, 0)
# PG 수수료: 건마다 2.2%, 부가세 10%, 원 미만 버림
def pg(a): f = tr(F(a)*22/1000); v = tr(F(f,10)); return a, f, v, a-f-v
p120 = [pg(x) for x in (247_000, 36_000, 220_000, -110_000)]
pay = [sum(c) for c in zip(*p120)]; o4 = pg(110_000); o5 = [a+b for a,b in zip(pg(110_000), pg(-110_000))]; f8 = pg(-110_000)
bank = 10_000_000 + pay[3] - 2_227_500
k_amt = k_in - 4*k_avg - k_avg; s_amt = 20*s_avg - s_avg
loss = int(k_avg); fr = 3*3_100
profit = J['supply'] - J['cogs'] - fr - loss - pay[1] - 5_000
# 복식 확인: 자산 = 부채 + 처음 자본 + 이익
assets = bank + k_amt + s_amt + 110_000 + (202_500 + pay[2] + 1_240) + 3_100   # 110,000 = 주문 4의 PG 미수
debts = J['vat'] + 110_000 + (12_400 + 1_240) + 5_000                          # 110,000 = 주문 4의 선수금
assert assets - debts == 10_000_000 + 420_000 - 50_000 + profit, '한 달이 닫히지 않음'
out = dict(JAN=J, FEB=B, knit_avg=str(k_avg), knit_on_hand=94, knit_in_transit=1, knit_closing=int(k_amt), sock_closing=int(s_amt),
  pg_jan=dict(amount=pay[0], fee=pay[1], fee_vat=pay[2], payout=pay[3]), pg_order4=o4, pg_order5=o5, pg_feb8=f8,
  bank_jan31=bank, bank_feb2=bank+o4[3], deposit_end=0, supplier_payable_end=0,
  freight=dict(billed=12_400, recognized=fr, unrecognized=3_100), disposal=loss, dec_adjust=5_000, profit_jan=profit,
  stat_goods_net_jan=297_000+33_000+220_000-110_000+110_000, stat_gap_order4=110_000,
  vat_report=dict(card=247_000+36_000+220_000-110_000+110_000, no_proof_deposit=50_000, purchase_supplier=202_500),
  feb_knit_on_hand=95, feb_knit_closing=int(k_amt))
if __name__ == '__main__': print(json.dumps(out, ensure_ascii=False, indent=1))
