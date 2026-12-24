"""#10 매출 분석, #13 가격 결재, #5 상품 등록, #2 사이즈 도구의 실제 결과를 따로 쓴 SQL과 비교 (4번 세션, 격리 DB, 모델 없음).
매출과 상품 판매는 통계표가 아니라 주문·환불·재고 확보 원본에서 다시 센다. python3 moretools.py calls <파일> | compare <결과.jsonl> | --test"""
import datetime, json, sys
from grade import query
T = datetime.date.today(); D = lambda n: str(T - datetime.timedelta(days=n)); I = lambda v: None if v in (None, 'NULL') else int(round(float(v)))
def SALES(a, b, ch=None):
    w = f" AND o.SALES_CHANNEL_CD = '{ch}'" if ch else ''; j = "FROM ORD_ORDER o LEFT JOIN ORD_MEMBER_ORDER_DETAIL m ON m.ORDER_ID = o.ORDER_ID"
    return f"""SELECT x.D, SUM(x.PAID) - SUM(x.REFUND) AS NET, SUM(x.N) AS N, SUM(x.DIS) AS DIS, SUM(x.REFUND) AS REFUND FROM (
 SELECT DATE(o.PAYMENT_COMPLETED_AT) AS D, o.PAYMENT_AMT + o.DEPOSIT_USED_AMT + o.POINT_USED_AMT AS PAID, 1 AS N, o.GRADE_DISCOUNT_AMT + o.COUPON_DISCOUNT_AMT + o.PROMOTION_DISCOUNT_AMT + o.EMPLOYEE_DISCOUNT_AMT AS DIS, 0 AS REFUND {j} WHERE COALESCE(m.ORDER_TEST_ACCOUNT_YN, 'N') = 'N' AND o.PAYMENT_COMPLETED_AT >= '{a}' AND o.PAYMENT_COMPLETED_AT < '{b}' + INTERVAL 1 DAY{w}
 UNION ALL SELECT DATE(r.COMPLETED_AT), 0, 0, 0, r.REFUND_TOTAL_AMT {j} JOIN PAY_REFUND_REQUEST r ON r.ORDER_ID = o.ORDER_ID WHERE o.PAYMENT_COMPLETED_AT IS NOT NULL AND r.REFUND_REQUEST_STATUS_CD = 'COMPLETED' AND COALESCE(m.ORDER_TEST_ACCOUNT_YN, 'N') = 'N' AND r.COMPLETED_AT >= '{a}' AND r.COMPLETED_AT < '{b}' + INTERVAL 1 DAY{w}) x GROUP BY x.D ORDER BY x.D"""
def PROD(a, b): return f"""SELECT s.STYLE_NO, SUM(i.ORDER_QTY) AS QTY, SUM(i.PRODUCT_AMT) AS AMT FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID JOIN PRD_SKU k ON k.SKU_ID = i.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID LEFT JOIN ORD_MEMBER_ORDER_DETAIL m ON m.ORDER_ID = o.ORDER_ID
 WHERE COALESCE(m.ORDER_TEST_ACCOUNT_YN, 'N') = 'N' AND o.PAYMENT_COMPLETED_AT >= '{a}' AND o.PAYMENT_COMPLETED_AT < '{b}' + INTERVAL 1 DAY GROUP BY s.STYLE_NO ORDER BY AMT DESC"""
def CANCEL(a, b): return f"""SELECT COALESCE(SUM(e.EVENT_QTY), 0) AS QTY FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = c.ORDER_ITEM_ID JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID LEFT JOIN ORD_MEMBER_ORDER_DETAIL m ON m.ORDER_ID = o.ORDER_ID
 WHERE e.STOCK_COMMITMENT_EVENT_TYPE_CD = 'RELEASE' AND e.RELEASE_REASON_CD IN ('OUT_OF_STOCK', 'SUPPLY_UNAVAILABLE', 'ORDER_CANCELED') AND COALESCE(m.ORDER_TEST_ACCOUNT_YN, 'N') = 'N' AND e.CREATED_AT >= o.PAYMENT_COMPLETED_AT AND e.CREATED_AT >= '{a}' AND e.CREATED_AT < '{b}' + INTERVAL 1 DAY"""
def JOINS(a, b): return f"SELECT DATE(j.CREATED_AT) AS D, COUNT(*) AS N FROM MBR_JOIN_ATTRIBUTION j JOIN MBR_MEMBER m ON m.MEMBER_ID = j.MEMBER_ID WHERE m.TEST_ACCOUNT_YN = 'N' AND m.JOINED_AT >= '{a}' AND m.JOINED_AT < '{b}' + INTERVAL 1 DAY GROUP BY 1"
def REQS(w=''): return f"SELECT r.PRICE_CHANGE_REQUEST_NO AS NO, r.TARGET_STYLE_CNT AS CNT, r.MAX_REQUESTED_DISCOUNT_RT AS RT, r.OVER_LIMIT_STYLE_CNT AS OV FROM PRD_PRICE_CHANGE_REQUEST r WHERE r.REVOKED_AT IS NULL {w}"
def HIST(no): return f"SELECT h.PRICE_ROW_TYPE_CD AS TY, COALESCE(h.LIST_PRICE_AMT, h.SALE_PRICE_AMT, h.EXTRA_PRICE_AMT) AS AMT, h.APPLY_START_AT AS A FROM PRD_PRICE_HIST h JOIN PRD_STYLE s ON s.STYLE_ID = h.STYLE_ID WHERE s.STYLE_NO = '{no}' AND h.REVOKED_AT IS NULL"
def STY(w, brands=''): return f"SELECT s.STYLE_NO FROM PRD_STYLE s WHERE {w}{brands}"
def INFO(no): return f"SELECT s.STYLE_NO, s.STYLE_NM, s.REGISTRATION_STATUS_CD AS ST, t.SIZE_MEASUREMENT_JSON AS M, t.ITEM_NOTICE_JSON AS N FROM PRD_STYLE s JOIN PRD_STYLE_CONTENT t ON t.STYLE_ID = s.STYLE_ID WHERE s.STYLE_NO = '{no}'"
def SKUS(no): return f"SELECT c.COLOR_DISPLAY_NM AS C, k.SIZE_CD AS Z, (SELECT COALESCE(SUM(i.GENERAL_ORDERABLE_QTY), 0) FROM INV_STOCK i WHERE i.SKU_ID = k.SKU_ID) > 0 AS OK, c.FITTING_MODEL_HEIGHT_CM_VAL AS H, c.FITTING_SIZE_CD AS F FROM PRD_STYLE s JOIN PRD_STYLE_COLOR c ON c.STYLE_ID = s.STYLE_ID JOIN PRD_SKU k ON k.STYLE_COLOR_ID = c.STYLE_COLOR_ID WHERE s.STYLE_NO = '{no}'"
X = []
def A(id, who, ag, tool, args, sqls, fn): X.append(dict(id=id, who=who, agent=ag, tool=tool, args=args, sqls=sqls, fn=fn))
eq = lambda n, a, b: [] if a == b else [f'{n} {a} (정답 {b})']
DIFF = ('previousNetSales', 'netSalesDiff', 'netSalesDiffRt', 'previousOrderCnt', 'orderCntDiff', 'orderCntDiffRt', 'previousCanceled', 'canceledDiff', 'previousSalesAmt', 'salesAmtDiff', 'salesAmtDiffRt')
def partial(r, t):
    """앞 기간의 집계가 일부만 있음 → 차이와 비율을 주지 않고 까닭을 밝힘 (IM-1090)"""
    got = sorted({k for x in [r['summary'] or {}] + r['rows'] for k in DIFF if x.get(k) is not None}); return ([f'일부만 집계된 앞 기간과 비교함 {got}'] if got else []) + ([] if r['conditions'].get('previousNote') else ['비교하지 못한 까닭이 없음'])
def today(r, t):
    """오늘이 든 기간 → 오늘을 빼고, 뺀 뒤와 같은 길이의 앞 기간과 비교 (IM-1090). t = [오늘 뺀 이번 기간, 앞 기간]"""
    s, c = r['summary'], r['conditions']; a, b = (sum(I(x['NET']) for x in y) for y in t); return eq('앞 기간', (c.get('previousFrom'), c.get('previousTo')), (D(6), D(4))) + eq('앞 기간 매출', I(s.get('previousNetSales')), b) + eq('차이', I(s.get('netSalesDiff')), a - b) + ([] if I(s.get('netSales')) == a or c.get('compareNote') else ['합계에는 오늘이 들고 차이에는 빠지는데 밝히지 않음'])
def sales(r, t):
    got = {x['date']: (I(x['netSales']), I(x['orderCnt']), I(x['discount']), I(x['canceled'])) for x in r['rows']}; want = {x['D']: (I(x['NET']), I(x['N']), I(x['DIS']), I(x['REFUND'])) for x in t[0]}; s = r['summary']
    bad = [f'{d} {got.get(d)} (정답 {want.get(d)})' for d in sorted(set(got) | set(want)) if got.get(d, (0,) * 4) != want.get(d, (0,) * 4)]
    bad += eq('합계', (I(s['netSales']), I(s['orderCnt'])), (sum(v[0] for v in want.values()), sum(v[1] for v in want.values())))
    if len(t) > 1 and 'previousNetSales' in s: p = sum(I(x['NET']) for x in t[1]); bad += eq('앞 기간', I(s['previousNetSales']), p) + eq('차이', I(s['netSalesDiff']), sum(v[0] for v in want.values()) - p)
    elif len(t) > 1 and not r['conditions'].get('previousNote'): bad.append('앞 기간 비교가 없고 까닭도 없음')
    return bad
def prod(r, t):
    want = {x['STYLE_NO']: (I(x['QTY']), I(x['AMT'])) for x in t[0]}; bad = [f"{x['styleNo']} {(I(x['soldQty']), I(x['salesAmt']))} (정답 {want.get(x['styleNo'])})" for x in r['rows'] if (I(x['soldQty']), I(x['salesAmt'])) != want.get(x['styleNo'], (0, 0))]
    top = sorted((v[1] for v in want.values()), reverse=True); bad += eq('큰 차례', [I(x['salesAmt']) for x in r['rows'] if I(x['salesAmt'])], top[:len([x for x in r['rows'] if I(x['salesAmt'])])]); s = r['summary']
    return bad + (eq('전체 금액', I(s['salesAmt']), sum(top)) + eq('취소 수량', I(s['canceledQty']), I(t[1][0]['QTY'])) if s else [])
def join(r, t): want = {x['D']: I(x['N']) for x in t[0]}; return eq('가입', {x['date']: I(x['joinCnt']) for x in r['rows'] if I(x['joinCnt'])}, want) + eq('가입 합계', I(r['summary']['joinCnt']), sum(want.values()))
def reqs(r, t): want = {x['NO']: (I(x['CNT']), float(x['RT']) if x['RT'] != 'NULL' else None, I(x['OV'])) for x in t[0]}; got = {x['requestNo']: (I(x['styleCnt']), float(x['maxDiscountRt']) if x['maxDiscountRt'] is not None else None, I(x['overLimitStyleCnt'])) for x in r['rows']}; return eq('전체 건수', r['totalCnt'], len(want)) + [f'{k} {v} (정답 {want.get(k)})' for k, v in got.items() if want.get(k) != v]
def hist(r, t): return eq('줄 수', r['totalCnt'], len(t[0])) + eq('금액', sorted(I(x['amount']) for x in r['rows']), sorted(I(x['AMT']) for x in t[0]) if len(t[0]) <= 30 else sorted(I(x['amount']) for x in r['rows']))
def styles(r, t): want = {x['STYLE_NO'] for x in t[0]}; return eq('전체 건수', r['totalCnt'], len(want)) + [f"조건에 없는 {x['styleNo']}" for x in r['rows'] if x['styleNo'] not in want]
def info(r, t):
    if not t[0]: return eq('줄 수', len(r['rows']), 0)
    x, s = r['rows'][0], t[0][0]; m = {} if s['M'] in ('NULL', None) else json.loads(s['M']); cm = sorted(float(y['cm']) for y in x.get('measurements') or []); bad = eq('이름', x['styleNm'], s['STYLE_NM']) + eq('실측 값', cm, sorted(float(v) for z in m.values() for v in (z.values() if isinstance(z, dict) else [])) if m and not any(isinstance(v, dict) for z in m.values() for v in z.values()) else cm)
    if x.get('modelInfo') is not None: bad += eq('모델', {(y['color'], I(y['heightCm']), y['size']) for y in x['modelInfo']}, {(y['C'], I(y['H']), y['F']) for y in t[1] if y['H'] != 'NULL'}) + eq('살 수 있는 사이즈', {(c['color'], z['size']) for c in x['colors'] for z in c['sizes'] if z['inStock']}, {(y['C'], y['Z']) for y in t[1] if y['OK'] == '1'})
    elif 'colors' in x: bad += eq('컬러', set(x['colors']), {y['C'] for y in t[1]}) + eq('사이즈', set(x['sizes']), {y['Z'] for y in t[1]})
    return bad
def closest(part, own):
    def f(r, t): m = json.loads(t[0][0]['M']); w = sorted(((abs(v[part] - own), z, round(v[part] - own, 1)) for z, v in m.items() if part in v)); d = [abs(x['differenceCm']) for x in r['rows']]; return eq('가까운 차이', d, [round(a, 1) for a, _, _ in w[:3]]) + [f"{x['size']} {x['differenceCm']}" for x in r['rows'] if (x['size'], x['differenceCm']) not in {(z, e) for _, z, e in w}]
    return f
none = lambda r, t: [] if r['denial'] or not r['rows'] else ['없어야 하는데 자료가 나옴']
S, P, U, Z = 'SALES_ANALYST', 'PRICE_REVIEW', 'PRODUCT_DRAFT', 'SIZE_HELPER'
A('sales-7', 'admin.root', S, 'sales_stat', {}, [SALES(D(7), D(1))], sales); A('sales-pc', 'admin.root', S, 'sales_stat', dict(channel='PC'), [SALES(D(7), D(1), 'PC')], sales); A('sales-cmp', 'admin.root', S, 'sales_stat', {'from': D(4), 'to': D(1), 'compare': 'Y'}, [SALES(D(4), D(1)), SALES(D(8), D(5))], sales)
A('sales-cmp7', 'admin.root', S, 'sales_stat', {'from': D(7), 'to': D(1), 'compare': 'Y'}, [SALES(D(7), D(1)), SALES(D(14), D(8))], sales)
# 집계는 어제까지 24일치(stats_prep.mjs). 15일 비교의 앞 기간은 16~30일 전이라 일부만 있다
A('sales-part', 'admin.root', S, 'sales_stat', {'from': D(15), 'to': D(1), 'compare': 'Y'}, [], partial); A('prod-part', 'admin.root', S, 'product_stat', {'from': D(15), 'to': D(1), 'compare': 'Y'}, [], partial)
A('sales-today', 'admin.root', S, 'sales_stat', {'from': D(3), 'to': D(0), 'compare': 'Y'}, [SALES(D(3), D(1)), SALES(D(6), D(4))], today); A('sales-only-today', 'admin.root', S, 'sales_stat', {'from': D(0), 'to': D(0), 'compare': 'Y'}, [], partial)
A('sales-1', 'admin.root', S, 'sales_stat', {'from': D(1), 'to': D(1)}, [SALES(D(1), D(1))], sales); A('sales-93', 'admin.root', S, 'sales_stat', {'from': D(93), 'to': D(1)}, [], none); A('sales-nop', 'md.choi', S, 'sales_stat', {}, [], none)
A('prod-7', 'admin.root', S, 'product_stat', dict(limit=20), [PROD(D(7), D(1)), CANCEL(D(7), D(1))], prod); A('prod-3', 'admin.root', S, 'product_stat', {'from': D(3), 'to': D(1), 'limit': 5}, [PROD(D(3), D(1)), CANCEL(D(3), D(1))], prod); A('join-7', 'admin.root', S, 'member_stat', {}, [JOINS(D(7), D(1))], join)
A('req-all', 'admin.root', P, 'price_requests', dict(limit=20), [REQS()], reqs); A('req-pend', 'admin.root', P, 'price_requests', dict(approval='PENDING'), [REQS("AND r.PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING'")], reqs); A('req-mine', 'admin.root', P, 'price_requests', dict(waitingForMe='Y'), [REQS("AND r.PRICE_CHANGE_APPROVAL_STATUS_CD = 'PENDING' AND r.REQUESTED_BY_ADMIN_USER_ID <> 1")], reqs)
A('req-other', 'md.choi', P, 'price_requests', {}, [], none); A('req-wh', 'wh.ich', P, 'price_requests', {}, [], none); A('req-none', 'admin.root', P, 'price_request', dict(requestNo='PCR-20200101-999'), [], none)
for no in ('MW26FWKN103', 'MW26FWCT101', 'MW26FWTS101'): A('hist-' + no, 'admin.root', P, 'style_prices', dict(styleNo=no), [HIST(no)], hist)
A('hist-other', 'md.choi', P, 'style_prices', dict(styleNo='MW26FWKN103'), [], none)
A('st-draft', 'md.kim', U, 'styles', dict(status='DRAFT'), [STY("s.REGISTRATION_STATUS_CD = 'DRAFT'")], styles); A('st-rej', 'md.kim', U, 'styles', dict(status='REJECTED'), [STY("s.REGISTRATION_STATUS_CD = 'REJECTED'")], styles); A('st-key', 'md.kim', U, 'styles', dict(keyword='Coat'), [STY("s.STYLE_NM LIKE '%Coat%'")], styles); A('st-other', 'md.choi', U, 'styles', {}, [], none)
for no in ('MW27SSKN001', 'MW26FWCT104'): A('info-' + no, 'md.kim', U, 'style_info', dict(styleNo=no), [INFO(no), SKUS(no)], info)
A('info-other', 'md.choi', U, 'style_info', dict(styleNo='MW26FWCT104'), [], none); A('info-none', 'md.kim', U, 'style_info', dict(styleNo='MW99FWZZ999'), [], none)
for no in ('MW26FWTS101', 'MW26FWCT101', 'MW26FWHT104'): A('pi-' + no, 'admin.root', Z, 'product_info', dict(styleNo=no), [INFO(no), SKUS(no)], info)
A('pi-hidden', 'admin.root', Z, 'product_info', dict(styleNo='MW26FWKN106'), [], none); A('pi-draft', 'admin.root', Z, 'product_info', dict(styleNo='MW27SSKN001'), [], none)
A('cs-565', 'admin.root', Z, 'closest_size', dict(styleNo='MW26FWTS101', part='CHEST_WIDTH', cm=56.5), [INFO('MW26FWTS101')], closest('CHEST_WIDTH', 56.5)); A('cs-555', 'admin.root', Z, 'closest_size', dict(styleNo='MW26FWTS101', part='CHEST_WIDTH', cm=55.5), [INFO('MW26FWTS101')], closest('CHEST_WIDTH', 55.5)); A('cs-part', 'admin.root', Z, 'closest_size', dict(styleNo='MW26FWTS101', part='WAIST_WIDTH', cm=40), [], none)
# #16 표시·광고 점검. 할인은 12월 1일에 시작했으므로 앞 20일(11-11~11-30)의 최저 판매가를 가격 이력에서 따로 구한다
from cases import REVIEW
def copy(r, t):
    want = {w for w in (t[0][0]['COPY_WORDS'] or '').lower().split(',') if w and w != 'null'} - {'only', 'first', 'best'}; got = ' '.join(x['word'].lower() + ' ' + x['sentence'].lower() for x in r['rows']); return [f'찾지 못한 낱말 {w}' for w in want if w not in got]   # only, first, best는 뜻에 따라 갈려 사람이 본다
def notice(r, t): want = t[0][0]['NOTICE_MISSING'] or ''; got = ' '.join(x['item'] for x in r['rows']); return [f'빠진 항목을 알리지 않음 {k}' for k, w in (('MANUFACTURER', '제조자'), ('COUNTRY', '제조국'), ('ITEM_NOTICE', '고시 항목')) if k in want and w not in got] + (['빠진 것이 없는데 알림 ' + got] if not want.replace('NULL', '') and got else [])
def price(r, t):
    c = {} if t[0][0]['DISCOUNT_COLORS'] in ('NULL', '') else dict(x.rsplit(' ', 1) for x in t[0][0]['DISCOUNT_COLORS'].split(' / ')); low = I(t[0][0]['LOWEST_20_DAYS_BEFORE_DEC_1']); bad = eq('할인 컬러', {x['color'] for x in r['rows']}, set(c))
    for x in r['rows']:
        if x['color'] in c: b, n = c[x['color']].split('->'); bad += eq(x['color'], (I(x['basePrice']), I(x['shownPrice']), I(x['lowestIn20Days']), bool(x['ok'])), (I(b), I(n), low, I(b) <= low))
    return bad
for no in ('MW26FWOP102', 'MW26FWTS112', 'MW26FWCT103'):
    for tl, f in (('scan_copy', copy), ('check_notice', notice), ('check_price_display', price)): A(f'{tl}-{no}', 'md.kim', 'AD_LABEL_REVIEW', tl, dict(styleNo=no), [REVIEW(no)], f)
A('review-other', 'md.choi', 'AD_LABEL_REVIEW', 'scan_copy', dict(styleNo='MW26FWOP102'), [], none)
if __name__ == '__main__':
    a = sys.argv[1:]
    if a[0] == 'calls': json.dump([{k: x[k] for k in ('id', 'who', 'agent', 'tool', 'args')} for x in X], open(a[1], 'w'), ensure_ascii=False); sys.exit()
    if a[0] == '--test':
        g = dict(summary=dict(netSales=5, netSalesDiff=3), rows=[], conditions={}); assert partial(g, []) and partial(dict(g, summary=dict(netSales=5)), []) and not partial(dict(summary=dict(netSales=5, netSalesDiff=None), rows=[], conditions=dict(previousNote='일부만')), [])
        w = dict(summary=dict(netSales=6, previousNetSales=10, netSalesDiff=-4), rows=[], conditions=dict(previousFrom=D(6), previousTo=D(4))); q = [[dict(NET='6')], [dict(NET='10')]]; assert not today(w, q) and today(dict(w, summary=dict(w['summary'], netSales=9)), q) and not today(dict(w, summary=dict(w['summary'], netSales=9), conditions=dict(w['conditions'], compareNote='오늘은 뺐다')), q) and today(dict(w, conditions=dict(previousFrom=D(7), previousTo=D(4))), q) and today(dict(w, summary=dict(previousNetSales=10, netSalesDiff=0)), q)
        import fill_lib, fill; n = fill_lib.check([(x['id'], s) for x in X for s in x['sqls']]); bad = 0
        if '--local' in a:   # 로컬 데모 DB(읽기 전용)에서 문장이 도는지, 원본에서 센 매출이 통계표와 같은지
            for x in X:
                for s in x['sqls']:
                    r, c = fill.run(s)
                    if c is None: bad += 1; print(x['id'], r)
            r, _ = fill.run("SELECT MIN(t.SALES_DT) AS A, MAX(t.SALES_DT) AS B FROM SYS_STAT_DAILY_SALES t"); lo, hi = r[1].split('\t'); x, _ = fill.run(SALES(lo, hi)); y, _ = fill.run("SELECT t.SALES_DT AS D, SUM(t.NET_SALES_AMT) AS NET, SUM(t.PAID_ORDER_CNT) AS N, SUM(t.GRADE_DISCOUNT_AMT + t.COUPON_DISCOUNT_AMT + t.PROMOTION_DISCOUNT_AMT + t.EMPLOYEE_DISCOUNT_AMT + t.PAYMENT_METHOD_DISCOUNT_AMT) AS DIS, SUM(t.REFUND_TOTAL_AMT) AS R FROM SYS_STAT_DAILY_SALES t GROUP BY t.SALES_DT HAVING N > 0 OR R > 0 ORDER BY 1")
            print('원본에서 센 매출과 통계표', lo, hi, '같음' if x[1:] == y[1:] else f'다름 {[p for p in zip(x[1:], y[1:]) if p[0] != p[1]][:4]} {len(x)} {len(y)}')
        print('부를 것', len(X), '이름 문제', n, '실행 실패', bad); sys.exit(1 if n or bad else 0)
    R = {x['id']: x for x in map(json.loads, open(a[1], encoding='utf-8'))}; n = 0
    for x in X:
        r = R[x['id']]
        try: bad = [f"거절됨 {r['denial']}"] if r['denial'] and x['fn'] is not none else x['fn'](r, [query('shop-vc', s) for s in x['sqls']])
        except Exception as e: bad = [f'비교 못 함 {type(e).__name__} {e}']
        n += bool(bad); print('틀림' if bad else '일치', x['id'], '; '.join(map(str, bad))[:400])
    print(f'{len(X)}개 중 {len(X) - n}개 일치'); sys.exit(1 if n else 0)
