"""4차 핵심 11개 표(sou, wms)의 CHECK·인덱스 문장을 ddl/next/sql_<폴더>.py로 옮긴다 (17번 세션, 2026-12-25).
문장 안 첫 SQL 조각을 그대로 쓰고, 말로 쓴 문장만 HAND에 식을 적는다. HAND의 문장이 원본에서 사라지면 멈춘다. sql_<폴더>.py는 손으로 고치지 않는다(COL, GEN, TABLE은 지킨다).
사용: python3 tools/pdfgen/util/p4_sql.py"""
import os, pprint, re, sys
H = os.path.dirname(os.path.abspath(__file__)); D = os.path.join(os.path.dirname(H), 'ddl'); sys.path.insert(0, D)
import gen as G, model as M
TABLES = {'sou': ('SCM_SUPPLIER', 'SCM_PURCHASE_ORDER', 'SCM_PURCHASE_ORDER_LINE', 'SCM_PURCHASE_ORDER_CHANGE', 'SCM_PURCHASE_ORDER_DOCUMENT', 'SCM_DELIVERY_RECEIPT'),
          'wms': ('SCM_RECEIPT', 'SCM_RECEIPT_LINE', 'SCM_RECEIPT_INSPECTION', 'SCM_RECEIPT_INSPECTION_LINE', 'SCM_STOCK_LOT')}
# (테이블, 문장에 든 표시): CHECK 이름. 이름은 무엇을 막는지로 짓는다
NAME = {('SCM_PURCHASE_ORDER', "'PRODUCTION') = (STYLE_ID"): 'PRODUCTION', ('SCM_PURCHASE_ORDER', '`PRODUCTION_PLAN_ID IS NULL OR'): 'PLAN_PRODUCTION_ONLY', ('SCM_PURCHASE_ORDER', 'OR PRODUCTION_PLAN_ID IS NOT NULL'): 'PLAN_REQUIRED',
 ('SCM_SUPPLIER', 'SEWING_ROLE_YN'): 'ROLE', ('SCM_SUPPLIER', 'TAX_INVOICE_DAY'): 'TAX_INVOICE_DAY', ('SCM_SUPPLIER', 'TERMINATED'): 'TRADE_END_DT', ('SCM_SUPPLIER', 'EVALUATION_GRADE'): 'EVALUATION', ('SCM_SUPPLIER', 'PREPAID_BALANCE'): 'PREPAYMENT',
 ('SCM_PURCHASE_ORDER', '^PO'): 'PURCHASE_ORDER_NO', ('SCM_PURCHASE_ORDER', 'DELIVERY_WAREHOUSE_ID'): 'DELIVERY_PLACE', ('SCM_PURCHASE_ORDER', 'PLAN_EXCHANGE'): 'PLAN_EXCHANGE_RATE', ('SCM_PURCHASE_ORDER', 'WRITTEN_BY'): 'APPROVED_BY_OTHER', ('SCM_PURCHASE_ORDER', "NOT IN ('CONFIRMED'"): 'CONFIRMED', ('SCM_PURCHASE_ORDER', "'CANCELED') ="): 'CANCELED',
 ('SCM_PURCHASE_ORDER_DOCUMENT', "'CHANGE') ="): 'CHANGE', ('SCM_PURCHASE_ORDER_DOCUMENT', "`DOCUMENT_STATUS_CD = 'DRAFT'"): 'ISSUED', ('SCM_PURCHASE_ORDER_DOCUMENT', '`SUBCONTRACT'): 'SUBCONTRACT_TERM', ('SCM_PURCHASE_ORDER_DOCUMENT', '`(PRICE_LINKAGE'): 'PRICE_LINKAGE',
 ('SCM_PURCHASE_ORDER_LINE', '= 1`'): 'ITEM', ('SCM_PURCHASE_ORDER_LINE', 'ROUND'): 'INTEGER_QTY', ('SCM_PURCHASE_ORDER_LINE', 'CANCELED_QTY <='): 'CANCELED_QTY', ('SCM_PURCHASE_ORDER_LINE', '`FABRIC_COST_AMT IS NULL'): 'COST_SUM', ('SCM_PURCHASE_ORDER_LINE', '`(SKU_ID IS NOT NULL) = '): 'COST_SKU_ONLY',
 ('SCM_PURCHASE_ORDER_CHANGE', '`(APPROVED_BY'): 'APPROVED', ('SCM_PURCHASE_ORDER_CHANGE', '`APPLIED_AT IS NULL OR'): 'APPLIED_AFTER_APPROVAL', ('SCM_PURCHASE_ORDER_CHANGE', "'APPLIED') ="): 'APPLIED', ('SCM_PURCHASE_ORDER_CHANGE', "'REJECTED') ="): 'REJECTED', ('SCM_PURCHASE_ORDER_CHANGE', '<> REQUESTED_BY'): 'APPROVED_BY_OTHER', ('SCM_PURCHASE_ORDER_CHANGE', "<> 'APPROVED'"): 'APPROVED_STATUS',
 ('SCM_DELIVERY_RECEIPT', '`SUBCONTRACT'): 'CERTIFICATE', ('SCM_DELIVERY_RECEIPT', '`INSPECTION_NOTIFIED'): 'INSPECTION_NOTICE'}
for _t in ('SCM_RECEIPT', 'SCM_RECEIPT_INSPECTION'): NAME.update({(_t, "'COMPLETED') ="): 'COMPLETED', (_t, "'CANCELED') ="): 'CANCELED', (_t, 'RESPONSIBLE_ADMIN'): 'RESPONSIBLE'})
NAME.update({('SCM_RECEIPT', '^RC'): 'RECEIPT_NO', ('SCM_RECEIPT', 'CUSTOMER_RETURN'): 'RETURN_WAYBILL', ('SCM_RECEIPT', 'ARRIVED_AT'): 'ARRIVED_AT', ('SCM_RECEIPT_INSPECTION', '^IN'): 'INSPECTION_NO', ('SCM_RECEIPT_INSPECTION', 'SAMPLE_RT'): 'SAMPLE',
 ('SCM_RECEIPT_LINE', '<= 1`이고'): 'ITEM', ('SCM_RECEIPT_LINE', 'REVERSED_RECEIPT_LINE_ID IS NULL'): 'RECEIVED_QTY', ('SCM_RECEIPT_LINE', '처리 구분이 `RECEIVE`'): 'RECEIVE_ONLY', ('SCM_RECEIPT_LINE', "<> 'UNIDENTIFIED'"): 'UNIDENTIFIED', ('SCM_RECEIPT_LINE', '^UI'): 'UNIDENTIFIED_INBOUND_NO', ('SCM_RECEIPT_LINE', 'DECIDED_BY'): 'DECIDED', ('SCM_RECEIPT_LINE', 'LEGAL_DISPOSAL'): 'LEGAL_DISPOSAL',
 ('SCM_RECEIPT_INSPECTION_LINE', '= INSPECTED_QTY'): 'QTY_SUM', ('SCM_RECEIPT_INSPECTION_LINE', '네 수량'): 'QTY_SIGN', ('SCM_RECEIPT_INSPECTION_LINE', 'LABEL_FAILED_QTY'): 'LABEL_FAILED', ('SCM_RECEIPT_INSPECTION_LINE', 'LABEL_SCANNED_AT'): 'LABEL_SCANNED',
 ('SCM_STOCK_LOT', '= 1` (WC-130'): 'ITEM', ('SCM_STOCK_LOT', "UNKNOWN_LOT_YN = 'Y'"): 'SOURCE', ('SCM_STOCK_LOT', '^LT'): 'STOCK_LOT_NO', ('SCM_STOCK_LOT', 'SHIPMENT_STOP_YN'): 'SHIPMENT_STOP', ('SCM_STOCK_LOT', 'MEASURED_AT'): 'MEASURED'})
_CAN = "(WORK_STATUS_CD = 'CANCELED') = (CANCELED_AT IS NOT NULL) AND (WORK_STATUS_CD <> 'CANCELED' OR CANCEL_REASON_CN IS NOT NULL)"
_I3 = '(SKU_ID IS NOT NULL) + (FREEBIE_ITEM_ID IS NOT NULL) + (SUPPLY_ITEM_ID IS NOT NULL)'
HAND = {('SCM_RECEIPT', 'CANCELED'): _CAN, ('SCM_RECEIPT_INSPECTION', 'CANCELED'): _CAN,
 ('SCM_RECEIPT', 'RETURN_WAYBILL'): "(RECEIPT_TYPE_CD = 'CUSTOMER_RETURN') = (PICKUP_WAYBILL_ID IS NOT NULL) AND (RECEIPT_TYPE_CD = 'CARRIER_RETURN') = (RETURNED_SHIPMENT_WAYBILL_ID IS NOT NULL)",
 ('SCM_RECEIPT_LINE', 'ITEM'): f"{_I3} <= 1 AND (RECEIPT_LINE_HANDLING_CD IN ('UNIDENTIFIED', 'CUSTOMER_GOODS') OR {_I3} = 1)",
 ('SCM_RECEIPT_LINE', 'RECEIVED_QTY'): '(REVERSED_RECEIPT_LINE_ID IS NULL AND 0 <= RECEIVED_QTY AND RECEIVED_QTY <= COUNTED_QTY) OR (REVERSED_RECEIPT_LINE_ID IS NOT NULL AND COUNTED_QTY <= RECEIVED_QTY AND RECEIVED_QTY <= 0)',
 ('SCM_RECEIPT_LINE', 'RECEIVE_ONLY'): "RECEIPT_LINE_HANDLING_CD = 'RECEIVE' OR RECEIVED_QTY = 0",
 ('SCM_RECEIPT_INSPECTION_LINE', 'QTY_SIGN'): '(REVERSED_RECEIPT_INSPECTION_LINE_ID IS NULL AND INSPECTED_QTY >= 0 AND NORMAL_QTY >= 0 AND DEFECTIVE_QTY >= 0 AND HOLD_QTY >= 0) OR (REVERSED_RECEIPT_INSPECTION_LINE_ID IS NOT NULL AND INSPECTED_QTY <= 0 AND NORMAL_QTY <= 0 AND DEFECTIVE_QTY <= 0 AND HOLD_QTY <= 0)',
 ('SCM_RECEIPT_INSPECTION_LINE', 'LABEL_FAILED'): '(REVERSED_RECEIPT_INSPECTION_LINE_ID IS NOT NULL OR LABEL_FAILED_QTY <= DEFECTIVE_QTY + HOLD_QTY) AND LABEL_FAILED_QTY <= LABEL_SCANNED_QTY',
 ('SCM_STOCK_LOT', 'SOURCE'): "(UNKNOWN_LOT_YN = 'Y' AND INBOUND_PLAN_ID IS NULL AND SOURCE_SET_LOT_ID IS NULL AND MANUFACTURED_YM IS NULL) OR (UNKNOWN_LOT_YN = 'N' AND (INBOUND_PLAN_ID IS NOT NULL) + (SOURCE_SET_LOT_ID IS NOT NULL) = 1)"}
used = set()
def ck(t, s):
    hit = [v for (tt, mark), v in NAME.items() if tt == t and mark in s]; assert len(hit) == 1, (t, s, hit); k = (t, hit[0]); assert k not in used, k; used.add(k)
    if k in HAND: return [('CK', hit[0], HAND[k])]
    parts = re.findall(r'`([^`]+)`', s); head = s[:s.index('`')]; assert head == '' and '이고' not in s and '이면 `' not in s, ('말로 쓴 문장이라 HAND에 식이 필요함', t, s)
    return [('CK', hit[0], parts[0])]
def ix(t, s):
    m = re.match(r'(UK|IX)(?: 함수 인덱스:)? `(\w+)` (.*)', s, re.S); assert m, (t, s); kind, name, rest = m.groups()
    if rest.startswith('`('):
        body = rest[1:rest.index('`', 1)]; assert body[0] == '(' and body[-1] == ')', body; return [(kind, name, body[1:-1])]
    body = rest[1:rest.index(')')]; cols = re.findall(r'`(\w+)`', body); assert cols, (t, s); return [(kind, name, ', '.join(cols))]
for f, names in TABLES.items():
    T = {t['t']: t for t in M._load(f).T}; p = os.path.join(D, 'next', f'sql_{f}.py'); cur = {}; seen = {}
    if os.path.exists(p): exec(open(p, encoding='utf-8').read(), cur)
    out = [f'# {f} 4차 DDL 대응 파일. ROWS는 util/p4_sql.py가 만든다. 손으로 고치지 않는다.', 'ROWS = {']
    for n in names:
        for kind, rows, fn in (('ck', T[n]['check'], ck), ('ix', T[n]['idx'], ix)):
            for s in rows:
                new = []
                for x in fn(n, s):
                    y = G.nm(f'CK_{n}_{x[1]}' if x[0] == 'CK' else x[1], n); assert len(y) <= 64, y; assert y not in seen, y; seen[y] = 1; new.append((x[0], y) + x[2:])
                txt = G.clean(s); out += ['    # ' + txt[j:j + 120] for j in range(0, len(txt), 120)]
                out.append(f'    {(n, kind, G.H(str(s)))!r}: {pprint.pformat(new, width=200)},')
    out.append('}')
    for k in ('COL', 'GEN', 'TABLE'): out.append(f'{k} = {pprint.pformat(cur.get(k, {}), width=200)}')
    open(p, 'w', encoding='utf-8').write('\n'.join(out) + '\n'); print('씀', os.path.basename(p), len(seen), '제약')
left = {(t, v) for (t, _m), v in NAME.items()} - used; assert not left, ('원본에서 사라진 문장', left); assert set(HAND) <= used
