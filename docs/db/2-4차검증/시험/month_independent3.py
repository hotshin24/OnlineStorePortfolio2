"""S-9 네 조합의 독립 기대값 (23번). 상대의 json과 3장을 보기 전에 커밋했다. 한 부가세 끝수 규칙을 매출에만 쓴다(PG와 택배의 부가세는 상대가 청구한 숫자)."""
import json
from fractions import Fraction as F
half = lambda x: int(abs(x)+F(1,2))*(1 if x>=0 else -1)
lines=[297_000,33_000,220_000,-110_000,99_000,29_700,-29_700]; card=[247_000,36_000,220_000,-110_000,128_700,-29_700,110_000,110_000,-110_000]
out={}
for rn,rd in (('버림',int),('반올림',half)):
  for m in ('거래','입금'):
    v=lambda g: rd(F(g,11))
    sale=sum(map(v,lines)); ship=v(3_000); fee,fv=(13_244,1_324) if m=='거래' else (10_824,1_082)
    rec=107_338 if m=='거래' else 110_000
    profit=539_000-sale+3_000-ship-122_250-12_400-22_250-fee-5_000
    a=8_252_594+rec+2_300_500+202_500+fv+1_550+3_100; d=sale+ship+110_000+17_050+5_000
    assert a-d==10_370_000+profit,(rn,m)
    rep=sum(map(v,card))+v(50_000)
    out[rn+'/'+m]=dict(sale_vat=sale,ship_vat=ship,ship_supply=3_000-ship,pg_fee=(fee,fv),pg_fee_feb=(-2_420,-242) if m=='거래' else (0,0),receivable_jan=rec,receivable_feb=-107_338,
      report=rep,gap=rep-sale-ship,profit=profit,debit_jan=6_310_212 if m=='거래' else 6_307_550,bank_feb=8_359_932-22_050,other_payable_feb=0)
print(json.dumps(out,ensure_ascii=False,indent=0))
