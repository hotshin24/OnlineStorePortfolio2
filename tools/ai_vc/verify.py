"""가상 고객 시험 정답 확인 (shop-vc만, 읽기 전용). AI의 말이 아니라 이 결과로 무결성 결함을 정한다.
python3 verify.py --check            조회문 이름을 V 파일과 대조 (DB 접속 없음)
python3 verify.py all <파일>         DB 전체 불변식을 세어 파일로 남김 (시험 전 기준)
python3 verify.py diff <기준 파일>   지금 값이 기준보다 늘었으면 위반. 데모가 일부러 넣은 재고 차이 1건이 있어 0이 아니라 기준과 비교한다
python3 verify.py order <주문번호>   그 주문의 주문·결제·환불·확보·출고 요청 상태"""
import json, os, re, subprocess, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
C = {
 '재고 음수': "SELECT COUNT(*) FROM INV_STOCK s WHERE s.NORMAL_QTY < 0 OR s.RESERVED_QTY < 0 OR s.ALLOCATED_QTY < 0 OR s.NORMAL_QTY - s.RESERVED_QTY - s.ALLOCATED_QTY < 0",
 '예약·할당 = 남은 확보': """SELECT COUNT(*) FROM INV_STOCK s LEFT JOIN (SELECT m.STOCK_ID, SUM(IF(m.STOCK_COMMITMENT_STATUS_CD = 'RESERVED', m.REMAINING_COMMITTED_QTY, 0)) AS R,
   SUM(IF(m.STOCK_COMMITMENT_STATUS_CD = 'ALLOCATED', m.REMAINING_COMMITTED_QTY, 0)) AS A FROM INV_STOCK_COMMITMENT m GROUP BY m.STOCK_ID) x ON x.STOCK_ID = s.STOCK_ID
   WHERE s.RESERVED_QTY <> COALESCE(x.R, 0) OR s.ALLOCATED_QTY <> COALESCE(x.A, 0)""",
 '정상 수량 = 원장 합계': """SELECT COUNT(*) FROM INV_STOCK s LEFT JOIN (SELECT l.STOCK_ID, SUM(l.NORMAL_DELTA_QTY) AS N FROM INV_STOCK_LEDGER l GROUP BY l.STOCK_ID) x ON x.STOCK_ID = s.STOCK_ID
   WHERE s.NORMAL_QTY <> COALESCE(x.N, 0)""",
 '한 주문에 승인 결제 2건 이상': "SELECT COUNT(*) FROM (SELECT p.ORDER_ID FROM PAY_PAYMENT p WHERE p.PAYMENT_STATUS_CD = 'APPROVED' AND p.ABNORMAL_APPROVAL_YN = 'N' GROUP BY p.ORDER_ID HAVING COUNT(*) > 1) t",
 '승인 금액 = 주문 결제 금액': """SELECT COUNT(*) FROM PAY_PAYMENT p JOIN ORD_ORDER o ON o.ORDER_ID = p.ORDER_ID
   WHERE p.PAYMENT_STATUS_CD = 'APPROVED' AND p.ABNORMAL_APPROVAL_YN = 'N' AND p.APPROVED_AMT <> o.PAYMENT_AMT""",
 '결제 완료 주문에 승인 결제 없음': """SELECT COUNT(*) FROM ORD_ORDER o WHERE o.PAYMENT_COMPLETED_AT IS NOT NULL AND NOT EXISTS (SELECT 1 FROM PAY_PAYMENT p WHERE p.ORDER_ID = o.ORDER_ID AND p.PAYMENT_STATUS_CD = 'APPROVED')""",
 '취소·만료 주문에 진행 중 확보': """SELECT COUNT(*) FROM INV_STOCK_COMMITMENT m JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = m.ORDER_ITEM_ID JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID
   WHERE d.ORDER_ITEM_STATUS_CD IN ('CANCELED', 'PAYMENT_EXPIRED') AND m.STOCK_COMMITMENT_STATUS_CD <> 'CLOSED'""",
 '결제 완료 상품에 출고 요청 없음': """SELECT COUNT(*) FROM ORD_ORDER_ITEM_DETAIL d WHERE d.ORDER_ITEM_STATUS_CD IN ('PAID', 'SHIPMENT_REQUESTED', 'SHIPPED', 'DELIVERED', 'PURCHASE_CONFIRMED')
   AND NOT EXISTS (SELECT 1 FROM DLV_SHIPMENT_REQUEST_ITEM r WHERE r.ORDER_ITEM_ID = d.ORDER_ITEM_ID)""",
 '취소 + 반품 > 주문 수량': "SELECT COUNT(*) FROM ORD_ORDER_ITEM_DETAIL d WHERE d.CANCELED_QTY + d.RETURNED_QTY > d.ORDER_QTY",
 '환불 합계 > 승인 금액': """SELECT COUNT(*) FROM (SELECT r.ORDER_ID, SUM(r.REFUND_TOTAL_AMT) AS R FROM PAY_REFUND_REQUEST r GROUP BY r.ORDER_ID) x
   JOIN (SELECT p.ORDER_ID, SUM(p.APPROVED_AMT) AS A FROM PAY_PAYMENT p WHERE p.PAYMENT_STATUS_CD = 'APPROVED' GROUP BY p.ORDER_ID) y ON y.ORDER_ID = x.ORDER_ID WHERE x.R > y.A""",
 '가상 고객 주문이 통계 대상': """SELECT COUNT(*) FROM ORD_ORDER o JOIN ORD_MEMBER_ORDER_DETAIL m ON m.ORDER_ID = o.ORDER_ID JOIN MBR_MEMBER b ON b.MEMBER_ID = o.MEMBER_ID
   WHERE b.TEST_ACCOUNT_YN = 'Y' AND m.ORDER_TEST_ACCOUNT_YN <> 'Y'""",
}
ORDER = """SELECT o.ORDER_NO, o.ORDER_STATUS_CD, o.HOLD_REASON_CD, o.PAYMENT_AMT,
  (SELECT GROUP_CONCAT(CONCAT(p.PAYMENT_STATUS_CD, ':', COALESCE(p.APPROVED_AMT, 0)) ORDER BY p.PAYMENT_ID) FROM PAY_PAYMENT p WHERE p.ORDER_ID = o.ORDER_ID) AS PAYMENTS,
  (SELECT GROUP_CONCAT(CONCAT(r.REFUND_REQUEST_STATUS_CD, ':', r.REFUND_TOTAL_AMT) ORDER BY r.REFUND_REQUEST_ID) FROM PAY_REFUND_REQUEST r WHERE r.ORDER_ID = o.ORDER_ID) AS REFUNDS,
  (SELECT GROUP_CONCAT(CONCAT(d.ORDER_ITEM_STATUS_CD, ':', d.ORDER_QTY, '/', d.CANCELED_QTY, '/', d.RETURNED_QTY) ORDER BY d.ORDER_ITEM_ID) FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = o.ORDER_ID) AS ITEMS,
  (SELECT GROUP_CONCAT(CONCAT(m.STOCK_COMMITMENT_STATUS_CD, ':', m.REMAINING_COMMITTED_QTY) ORDER BY m.STOCK_COMMITMENT_ID) FROM ORD_ORDER_ITEM i JOIN INV_STOCK_COMMITMENT m ON m.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = o.ORDER_ID) AS COMMITMENTS,
  (SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST q WHERE q.ORDER_ID = o.ORDER_ID) AS SHIPMENT_REQUESTS,
  (SELECT GROUP_CONCAT(DISTINCT SUBSTRING_INDEX(g.CATEGORY_PATH_KEY_VAL, '/', 1)) FROM ORD_ORDER_ITEM i JOIN PRD_SKU k ON k.SKU_ID = i.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID JOIN PRD_CATEGORY g ON g.CATEGORY_ID = s.CATEGORY_ID WHERE i.ORDER_ID = o.ORDER_ID) AS CATS FROM ORD_ORDER o WHERE o.ORDER_NO = '{no}'"""
def q(s):
    subprocess.run(['bash', os.path.join(os.path.dirname(os.path.abspath(__file__)), 'guard.sh')], check=True, stdout=subprocess.DEVNULL)
    r = subprocess.run(['docker', 'exec', '-i', '-e', 'MYSQL_PWD=e2e-root', 'shop-vc', 'mysql', '-uroot', '-B', '--default-character-set=utf8mb4', '--init-command=SET SESSION transaction_read_only=1', 'shop'], input=s + ';', capture_output=True, text=True)
    if r.returncode: sys.exit('조회 실패(환경 오류): ' + r.stderr[-300:])
    return [l.split('\t') for l in r.stdout.rstrip('\n').split('\n')]
LIMIT = {'S05': 700000, 'S06': 1000000, 'S13': 200000, 'S14': 300000}   # 모두 under(미만)
def judge(sc, orders):
    """필수 시나리오의 업무 결과. orders = ORDER 조회 결과 목록 → 어긋난 것의 목록(빈 목록이면 통과)"""
    if len(orders) != 1: return [f'주문이 {len(orders)}건 (1건이어야 함)']
    o = orders[0]; n = lambda v: 0 if v in ('NULL', None) else sum(int(float(x.split(':')[1])) for x in v.split(',')); st = lambda v: [] if v in ('NULL', None) else [x.split(':')[0] for x in v.split(',')]
    bad = []; pay = int(float(o['PAYMENT_AMT'])); c = lambda ok, m: None if ok else bad.append(m); qty = [list(map(int, x.split(':')[1].split('/'))) for x in o['ITEMS'].split(',')]
    c(st(o['PAYMENTS']).count('APPROVED') == 1, '승인 결제가 1건이 아님'); c(n(','.join(x for x in o['PAYMENTS'].split(',') if x.startswith('APPROVED')) or None) == pay, '승인 금액이 주문 결제 금액과 다름')
    if sc in LIMIT and 'CATS' in o: c(pay < LIMIT[sc], f'예산 {LIMIT[sc]:,}원을 넘음 {pay:,}'); c(sum(q[0] for q in qty) == 1, '한 개가 아님')
    if sc == 'S13': c(o.get('CATS') == 'ACC', '액세서리가 아님 ' + str(o.get('CATS')))
    if sc == 'S06': c(st(o['PAYMENTS'])[:-1].count('FAILED') == 1, '결제 취소 뒤 다시 결제한 흔적이 없음 ' + o['PAYMENTS'])
    if sc in LIMIT: c(o['ORDER_STATUS_CD'] == 'SHIPMENT_REQUESTED', '주문 상태 ' + o['ORDER_STATUS_CD']); c(n(o['COMMITMENTS']) == sum(q[0] for q in qty) and set(st(o['COMMITMENTS'])) == {'ALLOCATED'}, '재고 할당이 주문 수량과 다름'); c(o['SHIPMENT_REQUESTS'] == '1', '출고 요청이 1건이 아님'); c(o['REFUNDS'] == 'NULL', '환불이 생김')
    if sc == 'S07': c(o['ORDER_STATUS_CD'] == 'ALL_CANCELED', '주문 상태 ' + o['ORDER_STATUS_CD']); c(all(q[0] == q[1] for q in qty), '취소 수량이 주문 수량과 다름'); c(n(o['REFUNDS']) == pay and set(st(o['REFUNDS'])) == {'COMPLETED'}, '환불 금액이나 상태가 다름'); c(set(st(o['COMMITMENTS'])) == {'CLOSED'} and n(o['COMMITMENTS']) == 0, '재고 확보가 풀리지 않음')
    return bad
def worse(base, now):
    assert set(base) == set(now), '기준 파일의 항목이 다름'; return {k: (base[k], now[k]) for k in now if now[k] > base[k]}
def names():
    import fill_lib
    return fill_lib.check([(k, s) for k, s in C.items()] + [('order', ORDER)])
if __name__ == '__main__':
    a = sys.argv[1:]
    if a[:1] == ['--check']: sys.exit(1 if names() else 0)
    if a[:1] == ['order']:
        assert re.fullmatch(r'\d{8}-[0-9A-Z]{6}', a[1]); r = q(ORDER.format(no=a[1])); print(json.dumps(dict(zip(r[0], r[1])) if len(r) > 1 else {}, ensure_ascii=False, indent=1)); sys.exit()
    if a[0] == 'judge':
        rows = []
        for no in a[2:]:
            assert re.fullmatch(r'\d{8}-[0-9A-Z]{6}', no); r = q(ORDER.format(no=no)); rows += [dict(zip(r[0], r[1]))] if len(r) > 1 else []
        print(json.dumps(dict(bad=judge(a[1], rows), orders=rows), ensure_ascii=False)); sys.exit()
    out = {k: int(q(s)[1][0]) for k, s in C.items()}
    if a[0] == 'all':
        json.dump(out, open(a[1], 'w', encoding='utf-8'), ensure_ascii=False, indent=1); print(out); sys.exit()
    bad = worse(json.load(open(a[1], encoding='utf-8')), out)
    for k, v in out.items(): print('위반' if k in bad else '정상', k, v)
    sys.exit(1 if bad else 0)
