"""주문 대량 복제 (대용량 DB, 2026-12-20). 템플릿 주문 하나(상품 1개)를 매개 테이블 scl_p 행 수만큼 복제한다.
scl_p는 미리 채운다: n, delta, ordered_at, MEMBER_ID, SKU_ID, STYLE_ID, PRICE_HIST_ID, STOCK_ID, DISPLAY_CONTENT_HIST_ID,
price, order_no, ship_no, tracking, style_no, style_nm, color_nm, size_nm, image_url, recipient"""
import sys
from db import q
import clone

ORDER_TABLES = ['ORD_ORDER', 'ORD_ORDER_DETAIL', 'ORD_MEMBER_ORDER_DETAIL', 'ORD_ORDER_ITEM', 'ORD_ORDER_ITEM_DETAIL',
                'ORD_ORDER_ITEM_STATUS_HIST', 'PAY_PAYMENT', 'PAY_PAYMENT_PROCESSING', 'PAY_PAYMENT_METHOD_DETAIL',
                'PAY_REFUND_REQUEST', 'PAY_PAYMENT_CANCEL', 'PAY_PAYMENT_CANCEL_DETAIL',
                'DLV_SHIPMENT_REQUEST', 'DLV_SHIPMENT_REQUEST_ITEM', 'DLV_SHIPMENT', 'DLV_STATUS_HIST', 'DLV_WAYBILL', 'DLV_WAYBILL_ITEM',
                'INV_STOCK_COMMITMENT', 'INV_STOCK_COMMITMENT_EVENT', 'INV_STOCK_LEDGER', 'ORD_ORDER_RECORD']
EXT = ('MEMBER_ID', 'SKU_ID', 'STYLE_ID', 'PRICE_HIST_ID', 'STOCK_ID', 'DISPLAY_CONTENT_HIST_ID')


def graph_of(order_id):
    """템플릿 주문의 행 묶음: 주문 → 주문 상품 → 결제 → 출고 요청 → 출고·운송장 → 재고 확보·원장"""
    g = {}
    def ids(t, where):
        r = q(f"SELECT {clone.pk_of(t)[0]} id FROM {t} WHERE {where}")
        if r: g[t] = [x['id'] for x in r]
        return [x['id'] for x in r]
    o = order_id
    ids('ORD_ORDER', f'ORDER_ID={o}'); ids('ORD_ORDER_DETAIL', f'ORDER_ID={o}'); ids('ORD_MEMBER_ORDER_DETAIL', f'ORDER_ID={o}')
    it = ids('ORD_ORDER_ITEM', f'ORDER_ID={o}'); its = ','.join(it)
    ids('ORD_ORDER_ITEM_DETAIL', f'ORDER_ITEM_ID IN ({its})'); ids('ORD_ORDER_ITEM_STATUS_HIST', f'ORDER_ITEM_ID IN ({its})')
    ids('ORD_ORDER_RECORD', f'ORDER_ID={o}')
    pay = ids('PAY_PAYMENT', f'ORDER_ID={o}'); ps = ','.join(pay) or '0'
    ids('PAY_PAYMENT_PROCESSING', f'PAYMENT_ID IN ({ps})'); ids('PAY_PAYMENT_METHOD_DETAIL', f'PAYMENT_ID IN ({ps})')
    rr = ids('PAY_REFUND_REQUEST', f'ORDER_ID={o}')
    pc = ids('PAY_PAYMENT_CANCEL', f'PAYMENT_ID IN ({ps})')
    if pc: ids('PAY_PAYMENT_CANCEL_DETAIL', f"PAYMENT_CANCEL_ID IN ({','.join(pc)})")
    req = ids('DLV_SHIPMENT_REQUEST', f'ORDER_ID={o}'); rq = ','.join(req) or '0'
    ri = ids('DLV_SHIPMENT_REQUEST_ITEM', f'SHIPMENT_REQUEST_ID IN ({rq})'); ris = ','.join(ri) or '0'
    wbi = q(f"SELECT DISTINCT WAYBILL_ID w FROM DLV_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID IN ({ris})")
    wb = [x['w'] for x in wbi]
    if wb:
        sh = ids('DLV_SHIPMENT', f"SHIPMENT_ID IN (SELECT SHIPMENT_ID FROM DLV_WAYBILL WHERE WAYBILL_ID IN ({','.join(wb)}))")
        ids('DLV_WAYBILL', f"WAYBILL_ID IN ({','.join(wb)})"); ids('DLV_WAYBILL_ITEM', f"WAYBILL_ID IN ({','.join(wb)})")
    else: sh = []
    shs = ','.join(sh) or '0'
    ids('DLV_STATUS_HIST', f'SHIPMENT_REQUEST_ID IN ({rq}) OR SHIPMENT_ID IN ({shs})')
    cm = ids('INV_STOCK_COMMITMENT', f'ORDER_ITEM_ID IN ({its})')
    if cm: ids('INV_STOCK_COMMITMENT_EVENT', f"STOCK_COMMITMENT_ID IN ({','.join(cm)})")
    ids('INV_STOCK_LEDGER', f"(SHIPMENT_ID IN ({shs}) AND SHIPMENT_REQUEST_ID IN ({rq})) OR LEDGER_KEY_VAL LIKE 'WITHDRAW_RETURN:{its}:%'")
    return {t: g[t] for t in ORDER_TABLES if t in g}


def build(order_id, ptable='scl_p'):
    g = graph_of(order_id)
    amt = amount_map(order_id, g)
    nid = lambda t, i: f"(@B_{t} + p.n * {len(g[t])} + {g[t].index(str(i))})"
    sh0 = g.get('DLV_SHIPMENT', [None])[0]; rq0 = g.get('DLV_SHIPMENT_REQUEST', [None])[0]
    val = {
        'ORDER_NO': 'p.order_no', 'ORDER_REQUEST_KEY_VAL': "CONCAT('scale-o-', p.order_no)", 'ORDER_ITEM_NO': "CONCAT(p.order_no, '-01')",
        'PAYMENT_NO': "CONCAT(p.order_no, '001')", 'PAYMENT_REQUEST_KEY_VAL': "CONCAT('scale-p-', p.order_no)",
        'PG_TRANSACTION_NO': "CONCAT('scale-', p.order_no)", 'PG_APPROVAL_TRANSACTION_NO': "CONCAT('txrd_scale-', p.order_no)",
        'PG_RECEIPT_URL': "CONCAT('https://fake-pg.local/receipt/scale-', p.order_no)",
        'SHIPMENT_NO': 'p.ship_no', 'TRACKING_NO': 'p.tracking',
        'STYLE_NO': 'p.style_no', 'STYLE_NM': 'p.style_nm', 'REPRESENTATIVE_PRODUCT_NM': 'p.style_nm', 'COLOR_DISPLAY_NM': 'p.color_nm',
        'SIZE_NM': 'p.size_nm', 'PRODUCT_IMAGE_URL': 'p.image_url', 'REPRESENTATIVE_IMAGE_URL': 'p.image_url', 'RECIPIENT_NM': 'p.recipient',
        'ORDER_REQUEST_IP': "'211.36.142.8'",
        'CREATED_BY': "IF(tpl.CREATED_BY_TYPE_CD = 'MEMBER', p.MEMBER_ID, tpl.CREATED_BY)",
        'UPDATED_BY': "IF(tpl.UPDATED_BY_TYPE_CD = 'MEMBER', p.MEMBER_ID, tpl.UPDATED_BY)", 'PAYMENT_REQUEST_IP': "'211.36.142.8'",
    }
    one = lambda t: nid(t, g[t][0])
    if 'PAY_REFUND_REQUEST' in g:
        val['REFUND_REQUEST_KEY_VAL'] = f"IF(tpl.REFUND_REQUEST_KEY_VAL LIKE 'WITHDRAW:%', CONCAT('WITHDRAW:', {one('ORD_ORDER_ITEM')}, ':1'), CONCAT('CANCEL:', {one('ORD_ORDER')}, ':', {one('PAY_PAYMENT')}))"
        val['CANCEL_NO'] = "CONCAT(p.order_no, '001-C001')"
        val['CANCEL_REQUEST_KEY_VAL'] = f"CONCAT('RR:', {one('PAY_REFUND_REQUEST')}, ':1')"
        val['PG_CANCEL_TRANSACTION_NO'] = "CONCAT('txcl_', p.order_no, '001-C001')"
    if 'INV_STOCK_COMMITMENT_EVENT' in g:
        val['EVENT_KEY_VAL'] = f"CONCAT('DLV_REQ:', {one('DLV_SHIPMENT_REQUEST_ITEM')}, ':1')"
    if rq0: val['SHIPMENT_REQUEST_KEY_VAL'] = f"CONCAT('ORDER:', {nid('ORD_ORDER', g['ORD_ORDER'][0])}, ':STANDARD:NONE')"
    if sh0 and rq0:
        val[('INV_STOCK_LEDGER', 'LEDGER_KEY_VAL')] = (f"IF(tpl.LEDGER_KEY_VAL LIKE 'WITHDRAW_RETURN:%', CONCAT('WITHDRAW_RETURN:', {one('ORD_ORDER_ITEM')}, ':1:', p.STOCK_ID), "
            f"CONCAT('SALES_SHIPMENT:', {nid('DLV_SHIPMENT', sh0)}, ':', {nid('DLV_SHIPMENT_REQUEST', rq0)}, ':', p.STOCK_ID))")
    return g, clone.plan(g, ext=EXT, val=val, amt=amt)


if __name__ == '__main__':
    g, steps = build(int(sys.argv[1]))
    print({t: len(v) for t, v in g.items()})
    print(clone.run(steps, 'scl_p', g, dry=True)[:3000])


def amount_map(order_id, g):
    """템플릿 금액 값 → 새 가격 식 (정가 L, 수량 qty, 등급 할인 G, 결제 P, 부가세, 적립)"""
    r = q(f"""SELECT i.LIST_PRICE_AMT L, i.ORDER_QTY qty, o.GRADE_DISCOUNT_AMT G, o.PAYMENT_AMT P, d.POINT_ACCUMULATION_RT rt
      FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i USING(ORDER_ID) JOIN ORD_ORDER_ITEM_DETAIL d USING(ORDER_ITEM_ID) WHERE o.ORDER_ID = {order_id}""")
    assert len(r) == 1, '상품 1줄 주문만'
    L, qty, G, P = (int(float(r[0][k])) for k in ('L', 'qty', 'G', 'P'))
    rt = float(r[0]['rt'] or 0)
    assert P == L * qty - G, (L, qty, G, P)
    Ge = f"FLOOR(p.price * {qty} * {G} / {L * qty})" if G else '0'
    Pe = f"(p.price * {qty} - {Ge})"
    cls = [(L, 'p.price'), (L * qty, f'p.price * {qty}'), (P, Pe), (P // 11, f'{Pe} DIV 11'), (P - P // 11, f'{Pe} - {Pe} DIV 11')]
    if G: cls.append((G, Ge))
    R = f'({Pe} - 3000)'
    cls += [(P - 3000, R), ((P - 3000) // 11, f'{R} DIV 11'), (P - 3000 - (P - 3000) // 11, f'{R} - {R} DIV 11')]
    if rt: cls.append((int(P * rt / 100), f'FLOOR({Pe} * {rt} / 100)'))
    seen, parts = set(), []
    for v, e in cls:
        if v and v not in seen:
            seen.add(v); parts.append(f'WHEN {v} THEN {e}')
    # 그 밖의 금액 값 알림
    other = set()
    for t, ids in g.items():
        cs = [c['c'] for c in clone.table_cols(t) if c['c'].endswith('_AMT')]
        if not cs: continue
        pk = clone.pk_of(t)[0]
        for row in q(f"SELECT {','.join(cs)} FROM {t} WHERE {pk} IN ({','.join(ids)})"):
            for k, v in row.items():
                if v and int(float(v)) not in seen and int(float(v)) not in (0, 3000, 50000): other.add((t, k, v))
    if other: print('[금액 그대로]', sorted(other))
    return ' '.join(parts)
