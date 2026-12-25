"""4차 정산 한 달 전체 시험(S-9)의 기대값. 손으로 적은 입력에서 확정 규칙만으로 계산한다. DB와 서버를 부르지 않는다 (10번, 2026-12-25).
사용: python3 tools/pdfgen/stl/month_test.py <기대값.json>   서로 맞지 않으면 assert로 멈춘다."""
import json, sys
from collections import defaultdict
from decimal import Decimal, ROUND_HALF_UP
rd = lambda x: int(Decimal(x).quantize(Decimal(1), ROUND_HALF_UP)) if x >= 0 else -rd(-x)
vat = lambda a: rd(Decimal(a) / 11)          # 부가세 포함 금액 안의 부가세
J = {'202701': [], '202702': []}


def post(ym, name, *lines):                   # (계정, 차변 +, 대변 −)
    assert sum(a for _, a in lines) == 0, (name, lines); J[ym].append((name, lines))


# 입력: 1월 (니트 KN, 양말 SO)
OPEN = {'KN': (10, 200000), 'SO': (20, 220000)}; IN = {'KN': (90, 22500)}
FEE, CARRIER = Decimal('0.022'), 3100
fee = lambda a: (rd(a * FEE), rd(rd(a * FEE) * Decimal('0.1')))
ORD = {1: dict(sku='KN', qty=3, price=110000, disc=33000, dlv=0, deposit=50000), 2: dict(sku='SO', qty=1, price=33000, disc=0, dlv=3000, deposit=0),
       3: dict(sku='KN', qty=2, price=110000, disc=0, dlv=0, deposit=0), 4: dict(sku='KN', qty=1, price=110000, disc=0, dlv=0, deposit=0), 5: dict(sku='KN', qty=1, price=110000, disc=0, dlv=0, deposit=0)}
card = {n: o['qty'] * o['price'] - o['disc'] + o['dlv'] - o['deposit'] for n, o in ORD.items()}
E = {}
# 원가
avg = {k: Decimal(OPEN[k][1] + IN.get(k, (0, 0))[0] * IN.get(k, (0, 0))[1]) / (OPEN[k][0] + IN.get(k, (0, 0))[0]) for k in OPEN}
SCRAP = {'KN': 1}


def rev(o, q, disc=0, dlv=0):
    g = q * o['price']; n = g - disc; return dict(qty=q, gross=g, disc=disc, net=n, vat=vat(n), supply=n - vat(n), cost=rd(q * avg[o['sku']]))


L1 = {'RECOGNIZE 주문1': rev(ORD[1], 3, 33000), 'RECOGNIZE 주문2': rev(ORD[2], 1), 'RECOGNIZE 주문3': rev(ORD[3], 2), 'RETURN 주문3 1장': rev(ORD[3], -1)}
fee_line = dict(net=3000, vat=vat(3000), supply=3000 - vat(3000))
sm = lambda L, k: sum(x[k] for x in L.values())
E['매출 원장 1월'] = {**L1, 'DELIVERY_FEE 주문2': fee_line}
E['월 매출 1월'] = dict(판매=sm(L1, 'gross'), 할인=sm(L1, 'disc'), 순매출=sm(L1, 'net'), 부가세=sm(L1, 'vat'), 공급가액=sm(L1, 'supply'), 원가=sm(L1, 'cost'), 배송비=3000)
sold = {'KN': 3 + 2 - 1, 'SO': 1}; C = {}
for k in OPEN:
    iq, ia = IN.get(k, (0, 0))[0], IN.get(k, (0, 0))[0] * IN.get(k, (0, 0))[1]; sc = SCRAP.get(k, 0); cg = rd(sold[k] * avg[k]); so = rd(sc * avg[k])
    q, a = OPEN[k][0] + iq - sold[k] - sc, OPEN[k][1] + ia - cg - so; assert a == rd(q * avg[k])
    C[k] = dict(평균단가=str(avg[k]), 월초=[OPEN[k][0], OPEN[k][1]], 입고=[iq, ia], 판매=[sold[k], cg], 폐기=[sc, so], 월말=[q, a], 배송중=1 if k == 'KN' else 0)
E['품목 월 원가 1월'] = C; assert sm(L1, 'cost') == sum(x['판매'][1] for x in C.values())
# PG: 거래일의 달에 수수료
PG = [('주문1 승인', card[1]), ('주문2 승인', card[2]), ('주문3 승인', card[3]), ('주문3 부분 취소', -110000), ('주문4 승인', card[4]), ('주문5 승인', card[5]), ('주문5 취소', -card[5])]
pay = lambda rows: dict(거래=sum(a for _, a in rows), 수수료=sum(fee(a)[0] for _, a in rows), 수수료부가세=sum(fee(a)[1] for _, a in rows), 입금=sum(a - sum(fee(a)) for _, a in rows))
P1, P2 = pay(PG[:4]), pay(PG[4:]); ALL = pay(PG); E['PG 지급'] = {'2027-01-20': P1, '2027-02-02': P2}
# 매입, 택배, 전기
buy = IN['KN'][0] * IN['KN'][1]; bvat = buy // 10; ship = [CARRIER] * 4; done = 3 * CARRIER; un = CARRIER; cvat = sum(ship) // 10; late = 5000
Y = '202701'
post(Y, '카드 결제와 취소', ('RECEIVABLE', ALL['거래']), ('ADVANCE_RECEIVED*', -ALL['거래']))
post(Y, '예치금 사용', ('DEPOSIT_LIABILITY', 50000), ('ADVANCE_RECEIVED*', -50000))
m = E['월 매출 1월']
post(Y, '매출 인식과 반품', ('ADVANCE_RECEIVED*', m['순매출'] + 3000), ('PRODUCT_SALES', -m['공급가액']), ('DELIVERY_FEE_SALES', -fee_line['supply']), ('VAT_PAYABLE', -(m['부가세'] + fee_line['vat'])))
post(Y, '매출원가', ('COST_OF_GOODS_SOLD', m['원가']), ('INVENTORY', -m['원가'])); post(Y, '폐기', ('LOSS', C['KN']['폐기'][1]), ('INVENTORY', -C['KN']['폐기'][1]))
post(Y, '매입 확정', ('INVENTORY', buy), ('VAT_RECEIVABLE', bvat), ('ACCOUNTS_PAYABLE', -buy - bvat)); post(Y, '협력사 지급', ('ACCOUNTS_PAYABLE', buy + bvat), ('BANK_DEPOSIT', -buy - bvat))
post(Y, '택배 청구', ('FREIGHT_EXPENSE', done), ('PREPAID_FREIGHT*', un), ('VAT_RECEIVABLE', cvat), ('OTHER_PAYABLE*', -sum(ship) - cvat))
post(Y, 'PG 수수료', ('PAYMENT_FEE', ALL['수수료']), ('VAT_RECEIVABLE', ALL['수수료부가세']), ('RECEIVABLE', -ALL['수수료'] - ALL['수수료부가세'])); post(Y, 'PG 입금', ('BANK_DEPOSIT', P1['입금']), ('RECEIVABLE', -P1['입금']))
post(Y, '12월 택배비 누락 조정 (원래 달 202612)', ('FREIGHT_EXPENSE', late), ('OTHER_PAYABLE*', -late))
# 2월: 주문4 배송 완료, 1월에 마감된 주문3의 남은 1장 반품, 마이너스 정산
Y = '202702'; r4 = rev(ORD[4], 1); r3 = rev(ORD[3], -1); rf = fee(-110000); E['매출 원장 2월'] = {'RECOGNIZE 주문4': r4, 'RETURN 주문3 1장 (원래 달 202701)': r3}
assert all(r4[k] + r3[k] == 0 for k in r4)
post(Y, '매출 인식과 반품', ('ADVANCE_RECEIVED*', 0), ('PRODUCT_SALES', 0)); post(Y, '운임 인식', ('FREIGHT_EXPENSE', un), ('PREPAID_FREIGHT*', -un))
post(Y, '환불', ('ADVANCE_RECEIVED*', 110000), ('RECEIVABLE', -110000)); post(Y, 'PG 수수료 취소', ('RECEIVABLE', -sum(rf)), ('PAYMENT_FEE', rf[0]), ('VAT_RECEIVABLE', rf[1])); post(Y, 'PG 입금', ('BANK_DEPOSIT', P2['입금']), ('RECEIVABLE', -P2['입금']))
E['PG 모자란 금액 2027-02-08'] = 110000 + sum(rf)
# 부가세 자료 1월: 증빙 발급일
ev = {'카드전표': [card[1], card[2], card[3], -110000, card[4], card[5], -card[5]], '증빙 없음(예치금 사용분)': [50000]}
E['부가세 자료 1월'] = {k: dict(부가세=sum(map(vat, v)), 공급가액=sum(a - vat(a) for a in v)) for k, v in ev.items()} | {'국내 매입': dict(부가세=bvat, 공급가액=buy), '경비 매입(택배, PG)': dict(부가세=cvat + ALL['수수료부가세'], 공급가액=sum(ship) + ALL['수수료'])}
book = m['부가세'] + fee_line['vat']; filed = sum(E['부가세 자료 1월'][k]['부가세'] for k in ev)
E['부가세 차이'] = dict(회계=book, 신고자료=filed, 차이=filed - book, 까닭='주문 4는 1월에 카드로 냈지만 2월에 배송 완료'); assert filed - book == vat(card[4])
# 달의 잔액: 앞 달 월말 = 다음 달 월초, 원천과 대조
bal = defaultdict(int, {'DEPOSIT_LIABILITY': -50000, 'INVENTORY': 420000, 'BANK_DEPOSIT': 10000000}); E['전기'] = {}; E['월말 잔액'] = {}
for ym, rows in J.items():
    d = defaultdict(int)
    for _, ls in rows:
        for a, x in ls: d[a] += x; bal[a] += x
    D, K = sum(x for _, ls in rows for _, x in ls if x > 0), -sum(x for _, ls in rows for _, x in ls if x < 0); assert D == K
    E['전기'][ym] = dict(줄=[[n, [list(x) for x in ls if x[1]]] for n, ls in rows if any(x[1] for x in ls)], 차변합=D, 대변합=K)
    E['월말 잔액'][ym] = {a: bal[a] for a in ('BANK_DEPOSIT', 'RECEIVABLE', 'INVENTORY', 'ADVANCE_RECEIVED*', 'DEPOSIT_LIABILITY', 'PREPAID_FREIGHT*', 'ACCOUNTS_PAYABLE', 'OTHER_PAYABLE*')}
z = E['월말 잔액']; assert z['202701']['RECEIVABLE'] == P2['입금'] and z['202701']['ADVANCE_RECEIVED*'] == -card[4] and z['202701']['INVENTORY'] == sum(x['월말'][1] for x in C.values())
assert z['202702']['RECEIVABLE'] == -E['PG 모자란 금액 2027-02-08'] and z['202702']['ADVANCE_RECEIVED*'] == 0 and z['202702']['PREPAID_FREIGHT*'] == 0 and z['202702']['INVENTORY'] == z['202701']['INVENTORY']
json.dump(E, open(sys.argv[1], 'w', encoding='utf-8'), ensure_ascii=False, indent=1); print('맞음', E['월 매출 1월'], E['PG 지급'], z, E['부가세 차이'], E['PG 모자란 금액 2027-02-08'], {k: v['차변합'] for k, v in E['전기'].items()}, E['부가세 자료 1월'], sep='\n')
