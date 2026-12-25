"""S-9 둘째 판(main 9fb2e106f)의 독립 기대값 (23번). 1·2장, 10번이 전한 결정, 정의서의 칸 설명만 보고 만들었다.
3장, 기대값.json, month_test.py의 새 판을 보기 전에 커밋했다."""
import json
from fractions import Fraction as F
t = int                                   # 0 쪽으로 버림
vat = lambda g: t(F(g, 11))
A = F(10*20_000 + 90*22_500, 100); S = 11_000
rows = [('1',3,330_000,33_000,A),('2',1,33_000,0,S),('3',2,220_000,0,A),('3r',-1,-110_000,0,A),
        ('6K',1,110_000,11_000,A),('6S',1,33_000,3_300,S),('6Sr',-1,-33_000,-3_300,S)]
net = sum(r[2]-r[3] for r in rows); v = sum(vat(r[2]-r[3]) for r in rows); cogs = t(sum(r[1]*r[4] for r in rows))
def pg(a): f = t(F(a*22,1000)); return a, f, t(F(f,10)), a-f-t(F(f,10))
add = lambda xs: [sum(c) for c in zip(*map(pg, xs))]
p20 = add([247_000,36_000,220_000,-110_000,128_700,-29_700]); traded = add([247_000,36_000,220_000,-110_000,128_700,-29_700,110_000,110_000,-110_000])
kb, sb = t(F(3_100*110,143)), t(F(3_100*33,143)); kb += 3_100-kb-sb
bank = 10_000_000 + p20[3] - 2_227_500
kq = 100-5-1; kamt = t(kq*A); samt = 19*S
profit = (net-v) + (3_000-vat(3_000)) - cogs - 4*3_100 - t(A) - traded[1] - 5_000
assets = bank + (traded[3]-p20[3]) + kamt + samt + 202_500 + traded[2] + 1_550 + 3_100
debts = v + vat(3_000) + 110_000 + 15_500 + 1_550 + 5_000
assert assets - debts == 10_370_000 + profit
avg2 = F(kamt + 300_000, kq + 10); c2 = round(avg2) - 22_250; close2 = t(avg2*(kq+10)); other2 = kamt + 300_000 - c2 - close2
card = [247_000,36_000,220_000,-110_000,128_700,-29_700,110_000,110_000,-110_000]
deb1 = sum(card) + 50_000 + (net+3_000) + cogs + t(A) + 2*2_227_500 + 17_050 + traded[1]+traded[2] + p20[3] + 5_000
print(json.dumps(dict(net=net, vat=v, supply=net-v, discount=sum(r[3] for r in rows), gross=sum(r[2] for r in rows), ship_vat=vat(3_000), cogs=cogs,
 knit=(kq, kamt), sock=(19, samt), freight=(12_400, 3_100), split_order6=dict(knit=kb, sock=sb), pg_jan20=p20, pg_jan_fee=traded[1:3], receivable=traded[3]-p20[3],
 bank=(bank, bank+pg(110_000)[3]), stat=(net+110_000, 110_000), vat_card=(sum(card), sum(map(vat,card))), vat_deposit=vat(50_000),
 vat_gap=sum(map(vat,card))+vat(50_000)-v-vat(3_000), vat_expense=traded[2]+1_550, profit=profit, debit_jan=deb1,
 feb=dict(avg=float(avg2), cogs=c2, other_out=other2, closing=(kq+10, close2), debit=3_100+110_000+2_662+107_338+330_000+2*c2)), ensure_ascii=False, indent=1))
