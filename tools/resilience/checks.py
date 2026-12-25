"""시험 뒤의 자료 검사 (구현 IM-1074). 시험 앞의 번호(base)보다 뒤에 생긴 행만 본다. 결제사 장부(fake_pg)와 우리 DB를 맞춘다.
주문·결제·재고 규칙은 5번의 integrity.py에서, AI 규칙은 5번의 ai_db_checks.sql에서 옮겼다. 결과 = {규칙: 어긴 건수}. 모두 0이어야 한다"""
import os, sqlite3, shop
HERE = os.path.dirname(os.path.abspath(__file__))
IDS = dict(o=('ORD_ORDER', 'ORDER_ID'), p=('PAY_PAYMENT', 'PAYMENT_ID'), n=('SYS_NOTIFICATION_SEND', 'NOTIFICATION_SEND_ID'), r=('DLV_SHIPMENT_REQUEST', 'SHIPMENT_REQUEST_ID'), k=('INV_STOCK_COMMITMENT', 'STOCK_COMMITMENT_ID'), a=('SYS_AI_RUN', 'AI_RUN_ID'))
PAID = "o.ORDER_ID>{o} AND o.PAYMENT_COMPLETED_AT IS NOT NULL"
RULES = {
    '같은 요청 키의 주문 2건': "SELECT ORDER_REQUEST_KEY_VAL FROM ORD_ORDER WHERE ORDER_ID>{o} GROUP BY MEMBER_ID, ORDER_REQUEST_KEY_VAL HAVING COUNT(*)>1",
    '승인 2건인 주문': "SELECT ORDER_ID FROM PAY_PAYMENT WHERE PAYMENT_ID>{p} AND PAYMENT_STATUS_CD='APPROVED' AND ABNORMAL_APPROVAL_YN='N' GROUP BY ORDER_ID HAVING COUNT(*)>1",
    '승인인데 주문이 결제 완료 아님': "SELECT o.ORDER_ID FROM PAY_PAYMENT p JOIN ORD_ORDER o ON o.ORDER_ID=p.ORDER_ID WHERE p.PAYMENT_ID>{p} AND p.PAYMENT_STATUS_CD='APPROVED' AND p.ABNORMAL_APPROVAL_YN='N' AND o.PAYMENT_COMPLETED_AT IS NULL",
    '승인 없이 결제 완료인 주문': "SELECT o.ORDER_ID FROM ORD_ORDER o WHERE " + PAID + " AND NOT EXISTS (SELECT 1 FROM PAY_PAYMENT p WHERE p.ORDER_ID=o.ORDER_ID AND p.PAYMENT_STATUS_CD='APPROVED')",
    '승인 금액이 요청과 다름': "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE PAYMENT_ID>{p} AND PAYMENT_STATUS_CD='APPROVED' AND APPROVED_AMT<>REQUEST_AMT",
    '결제 완료 주문의 알림이 종류마다 1건이 아님': "SELECT o.ORDER_ID FROM ORD_ORDER o LEFT JOIN SYS_NOTIFICATION_SEND n ON n.NOTIFICATION_SEND_ID>{n} AND n.SEND_KEY_VAL IN (CONCAT('ORD_ORDER_RECEIPT:',o.ORDER_ID),CONCAT('ORD_CONTRACT_DOCUMENT:',o.ORDER_ID)) WHERE " + PAID + " GROUP BY o.ORDER_ID HAVING COUNT(DISTINCT n.NOTIFICATION_TYPE_CD)<>2 OR COUNT(n.NOTIFICATION_SEND_ID)<>2",
    '결제 완료 주문의 출고 요청이 1건이 아님': "SELECT o.ORDER_ID FROM ORD_ORDER o LEFT JOIN DLV_SHIPMENT_REQUEST r ON r.ORDER_ID=o.ORDER_ID WHERE " + PAID + " GROUP BY o.ORDER_ID HAVING COUNT(r.SHIPMENT_REQUEST_ID)<>1",
    '결제 안 된 주문의 출고 요청': "SELECT r.SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST r JOIN ORD_ORDER o ON o.ORDER_ID=r.ORDER_ID WHERE r.SHIPMENT_REQUEST_ID>{r} AND o.PAYMENT_COMPLETED_AT IS NULL",
    '재고 확보가 주문 상품마다 1건이 아님': "SELECT i.ORDER_ITEM_ID FROM ORD_ORDER_ITEM i LEFT JOIN INV_STOCK_COMMITMENT k ON k.ORDER_ITEM_ID=i.ORDER_ITEM_ID WHERE i.ORDER_ID>{o} GROUP BY i.ORDER_ITEM_ID,i.ORDER_QTY HAVING COUNT(k.STOCK_COMMITMENT_ID)<>1 OR SUM(k.COMMITTED_QTY)<>i.ORDER_QTY",
    '확보 상태가 주문 상태와 안 맞음': "SELECT k.STOCK_COMMITMENT_ID FROM INV_STOCK_COMMITMENT k JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID=k.ORDER_ITEM_ID JOIN ORD_ORDER o ON o.ORDER_ID=i.ORDER_ID WHERE k.STOCK_COMMITMENT_ID>{k} AND k.STOCK_COMMITMENT_STATUS_CD<>IF(o.ORDER_STATUS_CD='ALL_CANCELED','CLOSED',IF(o.PAYMENT_COMPLETED_AT IS NOT NULL,'ALLOCATED',IF(o.ORDER_STATUS_CD='PAYMENT_PENDING','RESERVED','CLOSED')))",
    '상태 이력이 끊김': "SELECT i.ORDER_ITEM_ID FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID=i.ORDER_ITEM_ID LEFT JOIN ORD_ORDER_ITEM_STATUS_HIST h ON h.ORDER_ITEM_ID=i.ORDER_ITEM_ID WHERE i.ORDER_ID>{o} GROUP BY i.ORDER_ITEM_ID,d.ROW_VER HAVING COUNT(h.ORDER_ITEM_STATUS_HIST_ID)<>d.ROW_VER+1",
    '재고보다 많이 잡힘': "SELECT STOCK_ID FROM INV_STOCK WHERE NORMAL_QTY<0 OR NORMAL_QTY<RESERVED_QTY+ALLOCATED_QTY",
}
# 데모 자료에 일부러 넣은 차이(재고 예외 사례)가 있어 0이 아니라 "시험 앞과 같음"으로 본다
DRIFT = """SELECT COUNT(*) FROM (SELECT s.STOCK_ID FROM INV_STOCK s LEFT JOIN INV_STOCK_COMMITMENT k ON k.STOCK_ID=s.STOCK_ID GROUP BY s.STOCK_ID,s.RESERVED_QTY,s.ALLOCATED_QTY
 HAVING s.RESERVED_QTY<>COALESCE(SUM(IF(k.STOCK_COMMITMENT_STATUS_CD='RESERVED',k.REMAINING_COMMITTED_QTY,0)),0) OR s.ALLOCATED_QTY<>COALESCE(SUM(IF(k.STOCK_COMMITMENT_STATUS_CD='ALLOCATED',k.REMAINING_COMMITTED_QTY,0)),0)) z"""


def base(): return {x: shop.one(f'SELECT COALESCE(MAX({c}),0) FROM {t}') for x, (t, c) in IDS.items()} | dict(drift=shop.one(DRIFT))


def ai_rules():
    """5번 파일(perf_session5/ai_2026-12-24/ai_db_checks.sql의 사본)에서 규칙 문장만. C18(27일까지의 캐시 규칙)은 뺀다"""
    q = open(HERE + '/ai_rules.sql', encoding='utf-8').read(); i = q.index("SELECT 'C01"); xs = q[i:q.index(';\n', q.index("'C19"))].split('\nUNION ALL SELECT '); xs = xs[:1] + [x for x in xs[1:] if not x.startswith("'C18")]
    assert len(xs) == 18, len(xs); return '\nUNION ALL SELECT '.join(xs)


def ledger(path):
    """장부의 결제번호 → [결제 키, 취소하고 남은 금액]들"""
    db = sqlite3.connect(f'file:{path}?mode=ro', uri=True); out = {}
    for no, key, left in db.execute('SELECT a.order_id, a.payment_key, a.amount-COALESCE((SELECT SUM(c.amount) FROM cancel c WHERE c.payment_key=a.payment_key),0) FROM approval a'): out.setdefault(no, []).append([key, left])
    db.close(); return out


def compare_pg(led, pays, new=None):
    """pays = [결제번호, 주문 ID, 상태, 결제 키, 이상 승인], 우리의 결제 전부. new = 이번 구간에 생긴 결제번호(없으면 전부). 우리와 결제사가 서로 아는 것이 같은가.
    장부는 되돌린 때부터의 전부라 우리 쪽도 전부와 견준다. 이번 구간의 것만 주면 앞 구간의 정상 결제가 "결제사에만 있는 결제번호"가 된다(25일에 겪음). 가짜 결제사를 거치지 않은 데모 결제가 있어 "결제사에 없음"만 이번 것으로 본다"""
    v = {'결제사는 승인했는데 우리는 승인 아님': 0, '우리는 승인인데 결제사에 없음': 0, '한 주문에서 돈이 두 번 나감': 0, '결제사에만 있는 결제번호': 0}; mine = {p[0]: p for p in pays}; paid = {}
    for no, xs in led.items():
        if no not in mine: v['결제사에만 있는 결제번호'] += 1; continue
        for key, left in xs:
            if left <= 0: continue
            paid[mine[no][1]] = paid.get(mine[no][1], 0) + 1
            if mine[no][2] != 'APPROVED' or mine[no][3] != key: v['결제사는 승인했는데 우리는 승인 아님'] += 1
    v['한 주문에서 돈이 두 번 나감'] = sum(n > 1 for n in paid.values())
    v['우리는 승인인데 결제사에 없음'] = sum(p[2] == 'APPROVED' and p[3] not in [k for k, _ in led.get(p[0], [])] for p in pays if new is None or p[0] in new); return v


def run(b, pg_file):
    out = {k: len(shop.sql(q.format(**b))) for k, q in RULES.items()}
    out['예약·할당이 확보 합계와 다른 재고 (늘어난 수)'] = max(0, shop.one(DRIFT) - b['drift'])
    pays = shop.sql("SELECT PAYMENT_NO,ORDER_ID,PAYMENT_STATUS_CD,COALESCE(PG_TRANSACTION_NO,''),ABNORMAL_APPROVAL_YN,PAYMENT_ID FROM PAY_PAYMENT"); out |= compare_pg(ledger(pg_file), pays, {p[0] for p in pays if int(p[5]) > int(b['p'])})
    return out | {'AI ' + n: int(v) for n, v in shop.sql(ai_rules())}


def bad(r): return {k: v for k, v in r.items() if v}
