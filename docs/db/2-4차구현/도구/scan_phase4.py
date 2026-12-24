# 4차 초안의 선행 조건 검사 (19번 세션). 저장소 루트에서 python3 docs/db/2-4차구현/도구/scan_phase4.py
# 10번의 docs/db/4차재설계/도구/build.py가 만든 초안(fin)을 읽기만 한다. DB를 쓰지 않는다.
import os, re, sys
sys.dont_write_bytecode = True
ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../../..'))
sys.path.insert(0, os.path.join(ROOT, 'docs/db/4차재설계/도구'))
import build as B
from spec import S as SPEC
# 만드는 묶음 (제안). V 번호는 2번이 준다
UNITS = [
 ('U1 운영자재 기준과 재고', 'SCM_SUPPLY_ITEM INV_SUPPLY_STOCK INV_SUPPLY_LEDGER INV_SUPPLY_MONTHLY_SNAPSHOT'),
 ('U2 협력사와 원가 기준', 'SCM_SUPPLIER SCM_MATERIAL SCM_EXCHANGE_RATE SCM_STYLE_BOM SCM_MATERIAL_PRICE SCM_STYLE_TARGET_COST SCM_SET_COST_ALLOCATION SCM_SEASON_PLAN'),
 ('U3 생산과 발주', 'SCM_PRODUCTION_PLAN SCM_PURCHASE_ORDER SCM_PURCHASE_ORDER_LINE SCM_PURCHASE_ORDER_CHANGE SCM_PURCHASE_ORDER_DOCUMENT SCM_DELIVERY_CONFIRMATION SCM_PRODUCTION_SCHEDULE SCM_COLOR_SWATCH SCM_FACTORY_INSPECTION SCM_MATERIAL_STOCK SCM_MATERIAL_LEDGER SCM_COLOR_LOT_INSPECTION SCM_SHIPMENT SCM_SHIPMENT_ITEM'),
 ('U4 창고 입고', 'SCM_ZONE SCM_STOCK_LOT SCM_RECEIPT SCM_RECEIPT_LINE SCM_RECEIPT_INSPECTION SCM_RECEIPT_INSPECTION_LINE'),
 ('U5 납품과 매입, 지급', 'SCM_DELIVERY_RECEIPT SCM_VENDOR_RETURN SCM_LANDED_COST_CHARGE SCM_RECEIPT_COST SCM_SUPPLIER_PAYMENT SCM_PURCHASE_LEDGER'),
 ('U6 창고 작업', 'SCM_PICKING SCM_PICKING_LINE SCM_PACK_VERIFICATION SCM_SET_WORK SCM_SET_WORK_STANDARD SCM_STOCKTAKE SCM_STOCKTAKE_LINE SCM_LOCATION_STOCK SCM_RELOCATION SCM_RELOCATION_LINE SCM_DISPOSAL_WORK SCM_DISPOSAL_WORK_LINE SCM_STOCK_MOVEMENT'),
 ('U7 정산', ' '.join(n for n in B.P4 if n.startswith('SCM_SETTLEMENT_')))]
UNITS = [(a, b.split()) for a, b in UNITS]
unit = {n: i for i, (_, l) in enumerate(UNITS) for n in l}
assert sorted(unit) == sorted(B.P4) and sum(len(l) for _, l in UNITS) == len(B.P4)
fks = [(n, r[0], r[3], tg) for n in B.P4 for r in B.fin[n]['rows'] for tg in re.findall(r'FK → `([A-Z_]+)`', r[5])]
print('표', len(B.P4), '칸', sum(d['after'] for d in B.fin.values()), 'FK', len(fks))
for i, (a, l) in enumerate(UNITS): print(a, len(l), '표', sum(B.fin[n]['after'] for n in l), '칸')
print('\n[뒤 묶음을 가리키는 FK]')
for n, c, nul, t in fks:
    if t in unit and unit[t] > unit[n]: print(' ', UNITS[unit[n]][0][:2], n, c, 'NULL', nul, '→', UNITS[unit[t]][0][:2], t)
print('\n[2·3차 부모]')
for n, c, nul, t in fks:
    if t not in unit and B.ph(t) != '1차': print(' ', UNITS[unit[n]][0][:2], n, c, 'NULL', nul, '→', t, B.ph(t))
print('\n[규칙 글과 칸 표가 어긋남]')
for n in B.P4:
    t = ' '.join(SPEC[n]['chk'])
    cols = {r[0]: r for r in B.fin[n]['rows']}
    for m in re.finditer(r'((?:`[A-Z_]+`,? ?)+)의 `>= 0`을 뺀다', t):
        for c in re.findall(r'`([A-Z_]+)`', m.group(1)):
            if re.search(r'0 이상|>= 0', cols[c][5]): print(' ', n, c, '규칙은 0 이상을 빼라고 하는데 칸 표에는', cols[c][5])
    if '금액 칸에는 `>= 0`을 걸지 않는다' in t:
        for c, r in cols.items():
            if c.endswith('_AMT') and re.search(r'0 이상|>= 0', r[5]): print(' ', n, c, '규칙은 걸지 않는다는데 칸 표에는', r[5])
    for c, r in cols.items():
        if c.endswith('EXCHANGE_RATE_VAL') and n != 'SCM_EXCHANGE_RATE' and r[2] != 'DECIMAL(18,6)': print(' ', n, c, 'WC-413 A의 환율 사본은 소수 6자리인데 칸 표에는', r[2])
print('\n[기본값 0을 자기 CHECK가 막음]')
for n in B.P4:
    for r in B.fin[n]['rows']:
        if str(r[4]) == '0' and re.search(r'0 초과|1 이상|0 아님', r[5]): print(' ', n, r[0], r[5])
print('\n보관 기간 충돌', len(B.CONF))
