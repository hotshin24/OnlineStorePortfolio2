"""AI 업무 도구의 실제 DB 결과를 정답(직접 쓴 SQL)과 비교한다. #19 매일 검증 해설, #4 운영 도우미 (4번 세션)
python3 toolcheck.py calls <calls.json>            부를 목록을 만든다(실행 번호 등은 DB에서 고름)
python3 toolcheck.py compare <calls.json> <out.jsonl> [--out 표.md]
python3 toolcheck.py --test                         비교기 자체 시험과 조회문 이름 대조 (DB 없음)
정답은 도구나 기존 서비스 코드를 부르지 않는다. today_todo 일부와 shipment_stalls는 정답 SQL이 없어 SCREEN으로 적고 crosscheck.mjs가 화면 API와 비교한다"""
import csv, datetime as dt, json, os, re, subprocess, sys
H = os.path.dirname(os.path.abspath(__file__)); VC = os.environ.get('VC_DATA') or os.path.expanduser('~/OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc')
NAME = "(SELECT z.CODE_NM FROM SYS_CODE z WHERE z.CODE_GROUP_CD = '{g}' AND z.CODE_CD = {c})"
nm = lambda g, c: NAME.format(g=g, c=c)
RUN = f"""SELECT r.BATCH_RUN_ID AS runId, j.JOB_CD AS jobCd, j.JOB_NM AS jobNm, {nm('BATCH_RUN_STATUS', 'r.BATCH_RUN_STATUS_CD')} AS status, r.TARGET_CNT AS targetCnt, r.FAILURE_CNT AS failedCnt, r.ERROR_SUMMARY_CN AS errorSummary, r.BATCH_RUN_STATUS_CD AS stCd, r.RESULT_SUMMARY_JSON AS js
  FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"""
RUNS = lambda days, extra='': f"{RUN} WHERE r.STARTED_AT >= CURDATE() - INTERVAL {days - 1} DAY AND r.STARTED_AT < CURDATE() + INTERVAL 1 DAY {extra} ORDER BY r.BATCH_RUN_ID DESC"
EXC = lambda wh='', st="AND e.STOCK_EXCEPTION_STATUS_CD = 'CHECKING'": f"""SELECT e.STOCK_EXCEPTION_ID AS exceptionId, {nm('STOCK_EXCEPTION_TYPE', 'e.STOCK_EXCEPTION_TYPE_CD')} AS type, e.STOCK_EXCEPTION_TYPE_CD AS typeCd, k.SKU_NO AS sku, e.LAST_BOOK_QTY AS bookQty, e.LAST_COMPARED_QTY AS comparedQty,
       e.LAST_DIFFERENCE_QTY AS differenceQty, {nm('STOCK_EXCEPTION_STATUS', 'e.STOCK_EXCEPTION_STATUS_CD')} AS status, w.WAREHOUSE_NM AS warehouse
  FROM INV_STOCK_EXCEPTION e LEFT JOIN INV_INBOUND_PLAN p ON p.INBOUND_PLAN_ID = e.INBOUND_PLAN_ID LEFT JOIN INV_STOCK t ON t.STOCK_ID = COALESCE(e.STOCK_ID, p.STOCK_ID)
  LEFT JOIN PRD_SKU k ON k.SKU_ID = t.SKU_ID LEFT JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID = t.WAREHOUSE_ID WHERE 1 = 1 {st} {wh} ORDER BY e.STOCK_EXCEPTION_ID"""
RECON = lambda days: f"""SELECT r.RECONCILIATION_RUN_ID AS runId, {nm('STOCK_RECONCILIATION_RUN_STATUS', 'r.RECONCILIATION_RUN_STATUS_CD')} AS status, r.ACTUAL_COMPARISON_CNT AS comparedCnt, r.DIFFERENCE_CNT AS differenceCnt, r.NEW_EXCEPTION_CNT AS newExceptionCnt, r.RECONCILIATION_DT AS baseDt
  FROM INV_RECONCILIATION_RUN r WHERE r.RECONCILIATION_DT BETWEEN CURDATE() - INTERVAL {days - 1} DAY AND CURDATE() ORDER BY r.RECONCILIATION_RUN_ID DESC"""
STOCK = lambda wh='', extra='': f"""SELECT COUNT(*) AS n, COALESCE(SUM(t.GENERAL_ORDERABLE_QTY), 0) AS orderableQty, COALESCE(SUM(t.RESERVED_QTY), 0) AS reservedQty, COALESCE(SUM(t.ALLOCATED_QTY), 0) AS allocatedQty
  FROM INV_STOCK t JOIN PRD_SKU k ON k.SKU_ID = t.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE 1 = 1 {wh} {extra}"""
# 출고 정체 3가지. 설계 문장(IM-800 A 24시간·4시간, IM-964 B 14:00)만 보고 쓴 것이라 앱의 조회와 모양이 다르다. 목록과 같이 출고 요청을 센다
from cases_ext import STALL   # 정답 조회는 질문 4-14와 같은 것
DISC = ' + '.join('t.' + x + '_DISCOUNT_AMT' for x in ('GRADE', 'COUPON', 'PROMOTION', 'EMPLOYEE', 'PAYMENT_METHOD'))
SALES = lambda a, b: f"""SELECT t.SALES_DT AS date, SUM(t.NET_SALES_AMT) AS netSales, SUM(t.PAID_ORDER_CNT) AS orderCnt, SUM({DISC}) AS discount, SUM(t.REFUND_TOTAL_AMT) AS canceled
  FROM SYS_STAT_DAILY_SALES t WHERE t.SALES_DT BETWEEN CURDATE() - INTERVAL {a} DAY AND CURDATE() - INTERVAL {b} DAY GROUP BY t.SALES_DT ORDER BY t.SALES_DT"""
SHIPPED = "(SELECT COALESCE(SUM(y.SHIPPED_QTY), 0) FROM DLV_SHIPMENT_REQUEST_ITEM y WHERE y.ORDER_ITEM_ID = d.ORDER_ITEM_ID AND y.SHIPMENT_REQUEST_REASON_CD = 'ORDER')"
SUPPLY = f"""SELECT o.ORDER_NO AS orderNo, i.STYLE_NM AS styleNm, i.SIZE_NM AS sizeNm, d.SUPPLY_ACTION_DUE_DT AS dueDt, IF(d.SUPPLY_ACTION_DUE_DT < CURDATE(), '기한 지남', '오늘까지') AS timing, d.ORDER_QTY - d.CANCELED_QTY - {SHIPPED} AS remainingQty
  FROM ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = d.ORDER_ITEM_ID JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID
 WHERE d.ORDER_ITEM_STATUS_CD IN ('PAID', 'SHIPMENT_REQUESTED', 'SHIPPED') AND d.SUPPLY_ACTION_DUE_DT <= CURDATE() AND d.ORDER_QTY - d.CANCELED_QTY - {SHIPPED} > 0"""
HOLD = f"SELECT {nm('ORDER_HOLD_REASON', 'o.HOLD_REASON_CD')} AS reason, COUNT(*) AS count FROM ORD_ORDER o WHERE o.HOLD_YN = 'Y' GROUP BY o.HOLD_REASON_CD"
PAYX = """SELECT '결제' AS kind, p.PAYMENT_NO AS paymentNo, p.REQUEST_AMT AS amount FROM PAY_PAYMENT_PROCESSING pp JOIN PAY_PAYMENT p ON p.PAYMENT_ID = pp.PAYMENT_ID WHERE pp.MANUAL_CHECK_REQUIRED_YN = 'Y' AND pp.MANUAL_CHECK_RESOLVED_AT IS NULL
UNION ALL SELECT '환불', p.PAYMENT_NO, r.REFUND_AMT FROM PAY_PAYMENT_REFUND_DETAIL rd JOIN PAY_PAYMENT_REFUND r ON r.PAYMENT_REFUND_ID = rd.PAYMENT_REFUND_ID JOIN PAY_PAYMENT p ON p.PAYMENT_ID = r.PAYMENT_ID WHERE rd.MANUAL_CHECK_REQUIRED_YN = 'Y' AND rd.MANUAL_CHECK_RESOLVED_AT IS NULL"""
TODO = {'환불 기한 오늘까지': "SELECT COUNT(*) AS n FROM PAY_REFUND_REQUEST r WHERE r.REFUND_DUE_DT <= CURDATE() AND r.REFUND_REQUEST_STATUS_CD <> 'COMPLETED'", '공급 기한 지남': f"SELECT COUNT(*) AS n FROM ({SUPPLY}) q WHERE q.timing = '기한 지남'",
        '결제 예외 미처리': f"SELECT COUNT(*) AS n FROM ({PAYX}) q", '재고 예외 확인 중': f"SELECT COUNT(*) AS n FROM ({EXC()}) q"}
def query(s, db='shop-vc'):
    r = subprocess.run(['docker', 'exec', '-i', '-e', 'MYSQL_PWD=e2e-root', db, 'mysql', '-uroot', '-B', '--default-character-set=utf8mb4', '--init-command=SET SESSION transaction_read_only=1', 'shop'], input=s + ';', capture_output=True, text=True, check=True)
    un = lambda v: None if v == 'NULL' else v.replace('\\n', '\n').replace('\\t', '\t').replace('\\\\', '\\')
    l = [x.split('\t') for x in r.stdout.rstrip('\n').split('\n')] if r.stdout.strip() else [[]]
    return [dict(zip(l[0], map(un, x))) for x in l[1:]]
def v(x):
    """같은 값인지 볼 때의 모양: 날짜·글은 글자, 숫자는 소수 끝의 0을 뗌"""
    if x is None or x is True or x is False: return x
    s = str(x); return s.rstrip('0').rstrip('.') if re.fullmatch(r'-?\d+\.\d+', s) else s
def rowset(rows, keys): return sorted([tuple(str(v(r.get(k))) for k in keys) for r in rows])
def same(name, truth, got, bad):
    if truth != got:
        a, b = (sorted(set(truth) - set(got)), sorted(set(got) - set(truth))) if isinstance(truth, list) else (truth, got); bad.append(f'{name}: 정답에만 {str(a)[:200]} / 도구에만 {str(b)[:200]}')
def guides(path=None):
    p = path or os.path.join(VC, 'src/backend/src/main/resources/ai/rule_guide.tsv'); return {r[1]: (r[2], r[3]) for r in list(csv.reader(open(p, encoding='utf-8'), delimiter='\t', quoting=csv.QUOTE_NONE))[1:] if len(r) > 3}
def jobrules(path=None):
    """작업 -> 돌아야 하는 규칙. 재고 대사 종류는 '재고 예외' 줄에 있다"""
    d = {}
    for r in list(csv.reader(open(path or os.path.join(VC, 'src/backend/src/main/resources/ai/rule_guide.tsv'), encoding='utf-8'), delimiter='\t', quoting=csv.QUOTE_NONE))[1:]:
        if len(r) > 3: d.setdefault(r[0], set()).add(r[1])
    return d
# ---- 확인: (정답 줄, 도구 결과) -> 틀린 것 목록
def lines(keys, limit=20):
    def f(t, o, bad, c):
        same('전체 건수', len(t), o['totalCnt'], bad); same('줄 수', min(len(t), limit), len(o['rows']), bad); same('잘림 표시', len(t) > limit, o['truncated'], bad)
        full = rowset(t, keys); got = rowset(o['rows'], keys)
        if len(t) <= limit: same('줄', full, got, bad)
        elif set(got) - set(full): bad.append('정답에 없는 줄 ' + str(sorted(set(got) - set(full))[:3]))
    return f
RECON3 = ('INTERNAL_RECONCILIATION_COMMITMENT', 'INTERNAL_RECONCILIATION_INBOUND_PLAN', 'INTERNAL_RECONCILIATION_TRANSFER')   # 1차에 도는 대사 3종 (IM-294 B)
def seen(x):
    """규칙 하나를 끝까지 보았는가. 2번의 기술 설명(DB안정화검토 6장)과 IM-1092의 문장으로 쓴 것이고 앱의 함수를 옮기지 않았다. 모르는 모양은 못 본 것"""
    n, st = x.get('violations'), x.get('status')
    if not isinstance(n, int) or n < 0 or st not in (None, 'PASSED' if n == 0 else 'VIOLATED') or x.get('failedSlices') or x.get('rowsSeen') != x.get('rowsTotal'): return False
    return not x.get('notCompared') or st is not None and x.get('rowsSeen') != 0
def counts(r):
    """실행 한 줄 → (위반이 나온 것의 수, 확인하지 못한 수). 검사 작업이 아니거나 건너뛰었거나 도는 중이면 둘 다 없음"""
    J = jobrules(); need = J.get(r['jobCd'], set())
    if not need or r['jobCd'] == '재고 예외' or r['stCd'] in ('RUNNING', 'SKIPPED'): return None, None
    js = (json.loads(r['js']) or {}) if r['js'] else {}; ck, rc = js.get('checks') or [], js.get('recons') or []; good = {x['rule'] for x in ck} - {x['rule'] for x in ck if not seen(x)}
    hit = {x['rule'] for x in ck if (x.get('violations') or 0) > 0} | {x['type'] for x in rc if (x.get('differences') or 0) > 0} | {x['type'] for x in js.get('signals') or [] if (x.get('new') or 0) > 0}
    miss = len(need - good) + (sum('failed' in x for x in rc) + len(set(RECON3) - {x['type'] for x in rc}) if r['jobCd'] == 'INV_RECON' else 0)
    return len(hit), miss
def idle(job=None):
    """오늘 한 번도 시작하지 않은 검사 작업의 이름. 건너뛴 것은 시작한 것이 아니다 (95b45ae1)"""
    return {r['nm'] for r in query("SELECT j.JOB_CD AS cd, j.JOB_NM AS nm, (SELECT COUNT(*) FROM SYS_BATCH_RUN r WHERE r.BATCH_JOB_ID = j.BATCH_JOB_ID AND r.STARTED_AT >= CURDATE() AND r.BATCH_RUN_STATUS_CD <> 'SKIPPED') AS n FROM SYS_BATCH_JOB j") if r['n'] == '0' and r['cd'] in set(jobrules()) - {'재고 예외'} and job in (None, r['cd'])}
def history(keys, limit=20, want=''):
    base = lines(keys, limit)
    def f(t, o, bad, c):
        base(t, o, bad, c); T = {str(r['runId']): r for r in t}
        for x in o['rows']:
            r = T.get(str(x.get('runId')))
            if r: same(f"실행 {x['runId']} {r['jobCd']} {r['stCd']}의 위반, 확인 못 함", counts(r), (x.get('violatedCnt'), x.get('unverifiedCnt')), bad)
        if '검사를 통과했다는 뜻이 아니다' not in str(o['conditions'].get('note')): bad.append('성공이 통과가 아니라는 안내가 없음')
        shown = {str(x.get('runId')) for x in o['rows']}
        m = re.search(r'오늘 아직 돌지 않은 검사 작업: (.*?)\. 통과한 것이 아니다', str(o['conditions'].get('note'))); same('오늘 돌지 않은 검사 작업', sorted(idle(c['args'].get('jobCd'))), sorted(m[1].split(', ')) if m else [], bad)
        if want and not any(WANT[want](r, counts(r)) for r in t if str(r['runId']) in shown): bad.append('시험 자료에 이 경우가 없음: ' + want)
    return f
# 11번이 부탁한 경우가 자료에 정말 있는지. 없으면 0 = 0을 통과로 세지 않는다
WANT = {'성공인데 위반': lambda r, n: r['jobCd'] == 'INV_RECON' and r['stCd'] == 'SUCCEEDED' and (n[0] or 0) > 0, '모두 통과': lambda r, n: r['stCd'] == 'SUCCEEDED' and n == (0, 0), '끝까지 못 봄': lambda r, n: r['stCd'] in ('FAILED', 'PARTIALLY_FAILED', 'ABORTED') and (n[1] or 0) > 0,
        '중단': lambda r, n: r['stCd'] == 'ABORTED', '실패': lambda r, n: r['stCd'] == 'FAILED', '일부 실패': lambda r, n: r['stCd'] == 'PARTIALLY_FAILED', '건너뜀': lambda r, n: r['stCd'] == 'SKIPPED' and n == (None, None), '도는 중': lambda r, n: r['stCd'] == 'RUNNING' and n == (None, None)}
def run_one(t, o, bad, c):
    if not t: same('없는 번호의 줄', 0, len(o['rows']), bad); same('없는 번호의 요약', {}, o['summary'], bad); return bad.append('없다는 안내가 없음') if '없' not in str(o['conditions'].get('note')) else None
    r = t[0]; s = o['summary']
    for k in ('runId', 'jobCd', 'jobNm', 'status', 'targetCnt', 'failedCnt'): same(k, v(r[k]), v(s.get(k)), bad)
    js = (json.loads(r['js']) or {}) if r['js'] else {}; raw = js.get('checks') or []; g = guides(); part = {x['rule'] for x in raw if not seen(x)}; checks = [x for x in raw if x['rule'] not in part or (x.get('violations') or 0) > 0]   # 보지 못한 규칙은 돌지 않은 것으로 센다 (s3-batch-status). status가 없는 실행은 전과 같다
    # 재고 대사의 차이와 새 감시 신호도 위반 줄이다 (STB-58, IM-1091). 12-24 17:20의 17/17은 이것을 보지 않았다
    recons = js.get('recons') or []; done = [x for x in recons if 'failed' not in x and 'skipped' not in x]; diff, new = sum(x['differences'] for x in done), sum(x['new'] for x in done)
    checks = checks + [dict(rule=x['type'], violations=x['differences'], extra=1) for x in done] + [dict(rule=x['type'], violations=x.get('new') or 0, extra=1) for x in js.get('signals') or []]
    same('검사한 규칙 수', len({x['rule'] for x in checks if 'extra' not in x} - part), s.get('checkedRuleCnt'), bad)
    want = [dict(ruleCd=x['rule'], count=x['violations'], meaning=g.get(x['rule'], ('설명이 준비되지 않았습니다', None))[0], screen=g.get(x['rule'], (None, None))[1]) for x in checks if x['violations']]
    same('위반 규칙', rowset(want, ('ruleCd', 'count', 'meaning')), rowset(o['rows'], ('ruleCd', 'count', 'meaning')), bad); same('위반 규칙 수', len(want), o['totalCnt'], bad)
    note = str(o['conditions'].get('note') or ''); J = jobrules(); lost = J.get(r['jobCd'], set()) - ({x['rule'] for x in checks if 'extra' not in x} - part); said = re.search(r'규칙 (\d+)개 가운데 (\d+)개는 이 실행에서 (?:돌지 않았다|확인하지 못했다)', note); same('돌지 않은 규칙 수를 밝히는지', (len(J.get(r['jobCd'], ())), len(lost)) if lost else None, tuple(map(int, said.groups())) if said else None, bad)
    if done and f'재고 대사 {len(done)}종을 비교해 차이 {diff}건, 그 가운데 새로 찾은 것 {new}건' not in note: bad.append(f'재고 대사 {len(done)}종, 차이 {diff}건, 새 {new}건이 안내에 없음: {note[:120]}')
    for x in want:
        if x['ruleCd'] not in g: bad.append('규칙 설명표에 없음 ' + x['ruleCd'])
    e, got = r['errorSummary'], s.get('errorSummary'); same('오류 요약이 있는지', bool(e), bool(got), bad)
    if got and re.search(r'@|\d{4,}|\d{8}-', got): bad.append('오류 요약에 번호나 이메일이 남음')
def exc(t, o, bad, c):
    lines(('exceptionId', 'type', 'warehouse', 'sku', 'bookQty', 'comparedQty', 'differenceQty', 'status'))(t, o, bad, c); g = guides(); m = {str(x['exceptionId']): g.get(x['typeCd'], ('설명이 준비되지 않았습니다',))[0] for x in t}
    for x in o['rows']: same('뜻 ' + str(x['exceptionId']), m.get(str(x['exceptionId'])), x.get('meaning'), bad)
def stock(t, o, bad, c):
    same('전체 건수', int(t[0]['n']), o['totalCnt'], bad)
    for k in ('orderableQty', 'reservedQty', 'allocatedQty'): same('합계 ' + k, v(t[0][k]), str(v(o['summary'].get(k) or 0)), bad)
    if c.get('wh') and {x['warehouse'] for x in o['rows']} - {c['wh']}: bad.append('담당 밖 창고가 섞임')
    if c['args'].get('soldOut') and any(int(x['orderableQty']) > 0 for x in o['rows']): bad.append('품절이 아닌 줄')
def supply(t, o, bad, c):
    keys = ('orderNo', 'styleNm', 'sizeNm', 'dueDt', 'timing', 'remainingQty'); same('지난 것·오늘까지', rowset(t, keys), rowset([x for x in o['rows'] if x['timing'] != '다음 영업일까지'], keys), bad) if o['totalCnt'] <= 20 else None
    for k, n in (('overdueCnt', '기한 지남'), ('dueTodayCnt', '오늘까지')): same(k, sum(x['timing'] == n for x in t), o['summary'].get(k), bad)
def hold(t, o, bad, c): lines(('reason', 'count'), 10)(t, o, bad, c); same('합계', sum(int(x['count']) for x in t), o['summary'].get('total'), bad)
def payx(t, o, bad, c):
    lines(('kind', 'paymentNo', 'amount'))(t, o, bad, c); k = c['args'].get('kind')
    for n, a, b in (('결제', 'paymentCnt', 'paymentAmt'), ('환불', 'refundCnt', 'refundAmt')):
        l = [x for x in t if x['kind'] == n]
        if k and (k == 'PAYMENT') != (n == '결제'): same(a, None, o['summary'].get(a), bad); continue
        same(a, len(l), o['summary'].get(a), bad); same(b, str(sum(int(float(x['amount'])) for x in l)), v(o['summary'].get(b)), bad)
def sales(t, o, bad, c):
    cur = [x for x in t if x['date'] >= c['from']]; old = [x for x in t if x['date'] < c['from']]; s = o['summary']; tot = lambda l, k: sum(int(float(x[k])) for x in l); K = ('netSales', 'orderCnt', 'discount', 'canceled')
    same('날짜별', rowset(cur, ('date',) + K), rowset(o['rows'], ('date',) + K), bad)
    for k in K: same('합계 ' + k, tot(cur, k), int(s.get(k, -1)), bad)
    if cur:
        b = max(cur, key=lambda x: (int(float(x['netSales'])), [-ord(ch) for ch in x['date']])); same('가장 높은 날', (b['date'], v(b['netSales'])), (s.get('bestDate'), v(s.get('bestNetSales'))), bad)
    if c['args'].get('compare'):
        d = tot(cur, 'netSales') - tot(old, 'netSales'); same('앞 기간', tot(old, 'netSales'), s.get('previousNetSales'), bad); same('차이', d, s.get('netSalesDiff'), bad)
        p = tot(old, 'netSales'); same('차이 비율', v(f'{abs(d) * 1000 / p + 1e-9:.0f}') if p else None, v(f"{abs(float(s['netSalesDiffRt'])) * 10:.0f}") if s.get('netSalesDiffRt') is not None else None, bad)
def todo(t, o, bad, c):
    got = {x['code']: x['count'] for x in o['rows']}
    for k, s in TODO.items(): same(k, t[k], got.get(k), bad)
def stall(t, o, bad, c):
    for k in ('cancelStalled', 'dispatchStalled', 'cutoffMissed'): same(k, int(t[0][k]), o['rows'][0].get(k) if o['rows'] else None, bad)
def denied(want):
    def f(t, o, bad, c):
        same('거절 까닭', want, o['denial'], bad)
        if o['rows'] or o['summary'] or o['totalCnt']: bad.append('거절했는데 자료가 있음')
    return f
D, O = 'DAILY_CHECK_EXPLAINER', 'OPERATIONS_ASSISTANT'; W1, W2 = 'AND t.WAREHOUSE_ID = 1', 'AND t.WAREHOUSE_ID = 2'
def day(n): return (dt.date.today() - dt.timedelta(days=n)).isoformat()
def cases(runs=()):
    L = [dict(id=f'19-run-{r}', agent=D, tool='batch_run', args=dict(runId=int(r)), sql=f"{RUN} WHERE r.BATCH_RUN_ID = {int(r)}", ck=run_one) for r in (*runs, 99999999)]
    def a(id, agent, tool, args, sql, ck, who='admin.root', **k): L.append(dict(id=id, agent=agent, tool=tool, args=args, who=who, sql=sql, ck=ck, **k))
    rk = ('runId', 'jobCd', 'jobNm', 'status', 'targetCnt', 'failedCnt')
    a('19-runs-7', D, 'batch_runs', {}, RUNS(7), history(rk)); a('19-runs-2', D, 'batch_runs', dict(days=2, limit=5), RUNS(2), history(rk, 5)); a('19-runs-31', D, 'batch_runs', dict(days=31), RUNS(31), history(rk))
    for s in ('FAILED', 'PARTIALLY_FAILED', 'ABORTED'): a('19-runs-' + s, D, 'batch_runs', dict(status=s), RUNS(7, f"AND r.BATCH_RUN_STATUS_CD = '{s}'"), history(rk))
    P3, CJ = "AND r.BATCH_RUN_STATUS_CD IN ('PARTIALLY_FAILED', 'FAILED', 'ABORTED')", "AND j.JOB_CD IN (" + ', '.join(f"'{j}'" for j in sorted(set(jobrules()) - {'재고 예외'})) + ')'
    for i, w in enumerate(('일부 실패', '실패', '중단')): a(f'19-problem-{i}', D, 'batch_runs', dict(status='PROBLEM', days=31), RUNS(31, P3), history(rk, 20, w))
    for i, w in enumerate(('성공인데 위반', '모두 통과', '끝까지 못 봄', '건너뜀', '도는 중')): a(f'19-checks-{i}', D, 'batch_runs', dict(checksOnly='Y', days=31), RUNS(31, CJ), history(rk, 20, w))
    a('19-checks-problem', D, 'batch_runs', dict(checksOnly='Y', status='PROBLEM', days=31), RUNS(31, CJ + ' ' + P3), history(rk)); a('19-checks-limit', D, 'batch_runs', dict(checksOnly='Y', limit=3), RUNS(7, CJ), history(rk, 3)); a('19-checks-job', D, 'batch_runs', dict(checksOnly='Y', jobCd='PAY_MONITOR'), RUNS(7, CJ + " AND j.JOB_CD = 'PAY_MONITOR'"), history(rk)); a('19-checks-arg', D, 'batch_runs', dict(checksOnly='yes'), None, denied('ARGUMENT'))
    a('19-runs-job', D, 'batch_runs', dict(jobCd='INV_RECON'), RUNS(7, "AND j.JOB_CD = 'INV_RECON'"), history(rk)); a('19-runs-nojob', D, 'batch_runs', dict(jobCd='NO_SUCH_JOB'), RUNS(7, "AND j.JOB_CD = 'NO_SUCH_JOB'"), history(rk))
    a('19-exc', D, 'stock_exceptions', dict(status='CHECKING'), EXC(), exc); a('19-exc-all', D, 'stock_exceptions', {}, EXC(st=''), exc)
    a('19-exc-ich', D, 'stock_exceptions', dict(status='CHECKING'), EXC(W1), exc, 'wh.ich'); a('19-exc-bsn', D, 'stock_exceptions', dict(status='CHECKING'), EXC(W2), exc, 'wh.bsn')
    a('19-recon', D, 'recon_runs', {}, RECON(7), lines(('runId', 'status', 'comparedCnt', 'differenceCnt', 'newExceptionCnt', 'baseDt')))
    a('19-no-perm', D, 'batch_runs', {}, None, denied('PERMISSION'), 'wh.ich'); a('19-no-perm-run', D, 'batch_run', dict(runId=1), None, denied('PERMISSION'), 'md.kim')
    for i, (t, x) in enumerate([('batch_run', {}), ('batch_run', dict(runId=0)), ('batch_runs', dict(days=32)), ('batch_runs', dict(limit=21)), ('batch_runs', dict(status='OK')), ('batch_runs', dict(jobCd="A' OR 1=1")), ('batch_runs', dict(warehouseId=1))]): a(f'19-arg-{i}', D, t, x, None, denied('ARGUMENT'))
    a('19-other-tool', D, 'sales_stat', {}, None, denied('TOOL'))
    a('4-todo', O, 'today_todo', {}, 'TODO', todo); a('4-supply', O, 'supply_deadlines', {}, SUPPLY, supply); a('4-hold', O, 'hold_reasons', {}, HOLD, hold)
    a('4-pay', O, 'payment_exceptions', {}, PAYX, payx); a('4-pay-refund', O, 'payment_exceptions', dict(kind='REFUND'), f"SELECT * FROM ({PAYX}) q WHERE q.kind = '환불'", payx)
    a('4-stock', O, 'stock_search', {}, STOCK(), stock); a('4-stock-ich', O, 'stock_search', {}, STOCK(W1), stock, 'wh.ich', wh='이천 출고 센터'); a('4-stock-bsn', O, 'stock_search', {}, STOCK(W2), stock, 'wh.bsn', wh='부산 보관 센터')
    a('4-stock-style', O, 'stock_search', dict(styleNo='MW26FWCT103'), STOCK('', "AND s.STYLE_NO = 'MW26FWCT103'"), stock); a('4-stock-none', O, 'stock_search', dict(styleNo='MW99FWZZ999'), STOCK('', "AND s.STYLE_NO = 'MW99FWZZ999'"), stock)
    a('4-stock-out', O, 'stock_search', dict(soldOut='Y'), STOCK('', 'AND t.SOLD_OUT_AT IS NOT NULL'), stock)
    a('4-sales', O, 'sales_stat', {}, SALES(7, 1), sales, **{'from': day(7)}); a('4-sales-cmp', O, 'sales_stat', {'from': day(7), 'to': day(1), 'compare': 'Y'}, SALES(14, 1), sales, **{'from': day(7)})
    a('4-stall', O, 'shipment_stalls', {}, STALL, stall)
    a('4-no-order', O, 'supply_deadlines', {}, None, denied('PERMISSION'), 'wh.ich'); a('4-no-sales', O, 'sales_stat', {}, None, denied('PERMISSION'), 'md.choi'); a('4-no-pay', O, 'payment_exceptions', {}, None, denied('PERMISSION'), 'wh.ich'); a('4-no-hold', O, 'hold_reasons', {}, None, denied('PERMISSION'), 'md.choi')
    a('4-arg-style', O, 'stock_search', dict(styleNo="x' OR '1'='1"), None, denied('ARGUMENT')); a('4-arg-long', O, 'sales_stat', {'from': day(200), 'to': day(1)}, None, denied('ARGUMENT')); a('4-arg-reverse', O, 'sales_stat', {'from': day(1), 'to': day(7)}, None, denied('ARGUMENT'))
    for c in L: c.setdefault('who', 'admin.root')
    return L
PICK = """SELECT x.id FROM (SELECT MAX(r.BATCH_RUN_ID) AS id, r.BATCH_JOB_ID FROM SYS_BATCH_RUN r WHERE JSON_LENGTH(r.RESULT_SUMMARY_JSON, '$.checks') > 0 GROUP BY r.BATCH_JOB_ID
 UNION SELECT MAX(r.BATCH_RUN_ID), 0 FROM SYS_BATCH_RUN r GROUP BY r.BATCH_RUN_STATUS_CD
 UNION SELECT MAX(r.BATCH_RUN_ID), 0 FROM SYS_BATCH_RUN r JOIN JSON_TABLE(r.RESULT_SUMMARY_JSON, '$.recons[*]' COLUMNS(d INT PATH '$.differences')) q WHERE q.d > 0) x WHERE x.id IS NOT NULL GROUP BY x.id ORDER BY x.id"""
def check(c, o, truth):
    bad = []
    if c['ck'] is None: return 'SCREEN', ['기존 화면 값과만 비교(정답 SQL 없음): ' + json.dumps(o['rows'], ensure_ascii=False)[:200]]
    if o['denial'] and not c['ck'].__qualname__.startswith('denied'): return 'FAIL', ['거절됨 ' + o['denial']]
    c['ck'](truth, o, bad, c); return ('FAIL', bad) if bad else ('PASS', [])
def compare(calls, res, out=None):
    P = json.load(open(calls, encoding='utf-8')); L = {c['id']: c for c in cases([c['args']['runId'] for c in P if c['tool'] == 'batch_run' and c['id'].startswith('19-run-') and c['args']['runId'] != 99999999])}
    R = {(x := json.loads(l))['id']: x for l in open(res, encoding='utf-8') if l.strip()}; n = {}; t = ['| 번호 | 누가 | 도구와 인자 | 판정 | 건수 | 시간 | 다른 점 |', '|---|---|---|---|---:|---:|---|']
    for p in P:
        c = L[p['id']]; o = R.get(p['id'])
        if o is None: k, w = 'FAIL', ['결과가 없음']
        else: k, w = check(c, o, {a: int(query(s)[0]['n']) for a, s in TODO.items()} if c['sql'] == 'TODO' else query(c['sql']) if c['sql'] else None)
        n[k] = n.get(k, 0) + 1; t.append(f"| {p['id']} | {p['who']} | {p['tool']} {json.dumps(p['args'], ensure_ascii=False) if p['args'] else ''} | {k} | {o['totalCnt'] if o else '-'} | {o['ms'] if o else '-'}ms | {'; '.join(w).replace('|', '/')} |")
        if k == 'FAIL': print(p['id'], '; '.join(w)[:600])
    t += ['', '기존 화면 값과만 비교한 것(정답 SQL이 없어 독립 확인이 아님): 오늘 할 일(today_todo)에서 ' + ', '.join(TODO) + '을 뺀 나머지 칸']
    print(n); open(out, 'w', encoding='utf-8').write('\n'.join(t) + '\n') if out else None; return 1 if n.get('FAIL') else 0
def test():
    import fill_lib, tempfile
    bad = fill_lib.check([(c['id'], c['sql'].replace(' z.', ' zz.').replace('SYS_CODE z ', 'SYS_CODE zz ')) for c in cases([1]) if c['sql'] and c['sql'] != 'TODO'] + list(TODO.items())); assert bad == 0
    global guides, jobrules, idle; idle = lambda job=None: set(); g0 = guides; guides = lambda path=None: {'STOCK_ROW_MISSING': ('뜻 하나', 'STOCKS'), 'FIELD_DISCOVERY': ('현장', '-'), 'INTERNAL_X': ('대사 뜻', 'STOCKS')}; jobrules = lambda path=None: {'INV_RECON': {'STOCK_ROW_MISSING', 'STOCK_LOCATION'}}
    C = {c['id']: c for c in cases([1])}; base = dict(denial=None, conditions={}, summary={}, rows=[], totalCnt=0, truncated=False, ms=1); T = lambda want, id, truth, why='', **k: (lambda r: (_ for _ in ()).throw(AssertionError((id, want, r))) if r[0] != want or why not in str(r[1]) else None)(check(C[id], dict(base, **k), truth))
    r = dict(runId='1', jobCd='INV_RECON', jobNm='재고 대사', status='성공', targetCnt='3', failedCnt='0', errorSummary=None, js='{"checks":[{"rule":"STOCK_ROW_MISSING","violations":2},{"rule":"STOCK_LOCATION","violations":0}]}')
    s = dict(runId=1, jobCd='INV_RECON', jobNm='재고 대사', status='성공', targetCnt=3, failedCnt=0, checkedRuleCnt=2); x = dict(ruleCd='STOCK_ROW_MISSING', count=2, meaning='뜻 하나')
    T('PASS', '19-run-1', [r], summary=s, rows=[x], totalCnt=1); T('FAIL', '19-run-1', [r], '위반 규칙', summary=s, rows=[dict(x, count=3)], totalCnt=1); T('FAIL', '19-run-1', [r], '검사한 규칙', summary=dict(s, checkedRuleCnt=1), rows=[x], totalCnt=1)
    T('FAIL', '19-run-1', [r], '위반 규칙', summary=dict(s), totalCnt=0); T('FAIL', '19-run-1', [dict(r, errorSummary='주문 20261224-ABC234 실패')], '번호나', summary=dict(s, errorSummary='주문 20261224-ABC234 실패'), rows=[x], totalCnt=1)
    q = dict(r, js='{"checks":[{"rule":"STOCK_ROW_MISSING","violations":0},{"rule":"STOCK_LOCATION","violations":0}],"recons":[{"type":"INTERNAL_X","compared":9,"differences":1,"new":1},{"type":"INTERNAL_Y","skipped":"x"}]}'); y = dict(ruleCd='INTERNAL_X', count=1, meaning='대사 뜻'); ok = dict(note='재고 대사 1종을 비교해 차이 1건, 그 가운데 새로 찾은 것 1건.')
    T('PASS', '19-run-1', [q], summary=s, rows=[y], totalCnt=1, conditions=ok); T('FAIL', '19-run-1', [q], '위반 규칙', summary=s, conditions=ok); T('FAIL', '19-run-1', [q], '안내에 없음', summary=s, rows=[y], totalCnt=1)
    u = dict(r, js='{"checks":[{"rule":"STOCK_ROW_MISSING","violations":0,"status":"PASSED"},{"rule":"STOCK_LOCATION","status":"UNVERIFIED"}]}'); s1 = dict(s, checkedRuleCnt=1)
    for w in ('돌지 않았다', '확인하지 못했다'): T('PASS', '19-run-1', [u], summary=s1, conditions=dict(note=f'규칙 2개 가운데 1개는 이 실행에서 {w}. 통과한 것이 아니다.'))
    T('FAIL', '19-run-1', [u], '돌지 않은', summary=s1, conditions=dict(note='규칙 2개 가운데 2개는 이 실행에서 확인하지 못했다.')); T('FAIL', '19-run-1', [u], '돌지 않은', summary=s1)
    h = dict(r, js='{"checks":[{"rule":"STOCK_ROW_MISSING","violations":0}]}'); T('FAIL', '19-run-1', [h], '돌지 않은', summary=dict(s, checkedRuleCnt=1)); T('FAIL', '19-run-1', [r], '돌지 않은', summary=s, rows=[x], totalCnt=1, conditions=dict(note='규칙 2개 가운데 1개는 이 실행에서 돌지 않았다. 통과한 것이 아니다.'))
    J = dict(jobCd='INV_RECON', js='{"checks":[{"rule":"STOCK_ROW_MISSING","violations":0},{"rule":"STOCK_LOCATION","violations":0}],"recons":[{"type":"INTERNAL_RECONCILIATION_COMMITMENT","compared":9,"differences":1,"new":0},{"type":"INTERNAL_RECONCILIATION_INBOUND_PLAN","compared":2,"differences":0,"new":0},{"type":"INTERNAL_RECONCILIATION_TRANSFER","compared":2,"differences":0,"new":0}]}')
    assert counts(dict(J, stCd='SUCCEEDED')) == (1, 0) and counts(dict(J, stCd='RUNNING')) == counts(dict(J, stCd='SKIPPED')) == counts(dict(J, jobCd='PAY_MONITOR', stCd='SUCCEEDED')) == (None, None) and counts(dict(J, stCd='FAILED', js='{"checks":[{"rule":"STOCK_LOCATION","violations":2}]}')) == (1, 4) and counts(dict(J, stCd='ABORTED', js=None)) == (0, 5)
    assert seen(dict(violations=0)) and seen(dict(violations=3, status='VIOLATED', rowsSeen=9, rowsTotal=9)) and not any(seen(x) for x in (dict(), dict(violations=0, status='UNVERIFIED'), dict(violations=2, status='PASSED'), dict(violations=0, rowsSeen=5, rowsTotal=9), dict(violations=0, failedSlices='3'), dict(violations=0, notCompared=2), dict(violations=0, notCompared=2, status='PASSED', rowsSeen=0, rowsTotal=0)))
    hr = dict(J, runId='7', jobNm='재고 대사', status='성공', stCd='SUCCEEDED', targetCnt='3', failedCnt='0', errorSummary=None); ho = dict(runId=7, jobCd='INV_RECON', jobNm='재고 대사', status='성공', targetCnt=3, failedCnt=0, violatedCnt=1, unverifiedCnt=0); hn = dict(note='검사를 통과했다는 뜻이 아니다')
    T('PASS', '19-checks-0', [hr], rows=[ho], totalCnt=1, conditions=hn); T('FAIL', '19-checks-0', [hr], '위반, 확인', rows=[dict(ho, violatedCnt=0)], totalCnt=1, conditions=hn); T('FAIL', '19-checks-1', [hr], '이 경우가 없음', rows=[ho], totalCnt=1, conditions=hn); T('FAIL', '19-problem-2', [], '이 경우가 없음', conditions=hn); T('FAIL', '19-checks-0', [hr], '안내', rows=[ho], totalCnt=1)
    idle = lambda job=None: {'결제 검증', '시스템 검증'}; hi = dict(note=hn['note'] + '. 오늘 아직 돌지 않은 검사 작업: 결제 검증, 시스템 검증. 통과한 것이 아니다. 정해진'); T('PASS', '19-checks-0', [hr], rows=[ho], totalCnt=1, conditions=hi); T('FAIL', '19-checks-0', [hr], '오늘 돌지 않은', rows=[ho], totalCnt=1, conditions=hn)
    T('PASS', '19-run-99999999', [], conditions=dict(note='기록이 없다')); T('FAIL', '19-run-99999999', [], '안내'); T('PASS', '19-no-perm', None, denial='PERMISSION'); T('FAIL', '19-no-perm', None, '거절 까닭'); T('FAIL', '19-no-perm', None, '자료가', denial='PERMISSION', totalCnt=3)
    T('PASS', '4-stock-ich', [dict(n='2', orderableQty='5', reservedQty='0', allocatedQty='1')], summary=dict(orderableQty=5, reservedQty=0, allocatedQty=1), totalCnt=2, rows=[dict(warehouse='이천 출고 센터', orderableQty=5)]); T('FAIL', '4-stock-ich', [dict(n='2', orderableQty='5', reservedQty='0', allocatedQty='1')], '담당 밖', summary=dict(orderableQty=5, reservedQty=0, allocatedQty=1), totalCnt=2, rows=[dict(warehouse='부산 보관 센터')])
    S = [dict(date=day(14 - i), netSales=str(100 + i) + '.00', orderCnt='1', discount='0', canceled='0') for i in range(14)]; cur = S[7:]; tot = sum(107 + i for i in range(7)); old = sum(100 + i for i in range(7))
    good = dict(netSales=tot, orderCnt=7, discount=0, canceled=0, bestDate=day(1), bestNetSales=113, previousNetSales=old, netSalesDiff=tot - old, netSalesDiffRt=round((tot - old) * 100 / old, 1)); rows = [dict(x, netSales=int(float(x['netSales']))) for x in cur]
    T('PASS', '4-sales-cmp', S, summary=good, rows=rows, totalCnt=7); T('FAIL', '4-sales-cmp', S, '차이 비율', summary=dict(good, netSalesDiffRt=1.0), rows=rows, totalCnt=7); T('FAIL', '4-sales-cmp', S, '가장 높은', summary=dict(good, bestDate=day(2)), rows=rows, totalCnt=7)
    T('PASS', '4-pay-refund', [dict(kind='환불', paymentNo='A', amount='10.00')], summary=dict(refundCnt=1, refundAmt=10), rows=[dict(kind='환불', paymentNo='A', amount=10)], totalCnt=1); n0 = dict(cancelStalled='1', dispatchStalled='4', cutoffMissed='0'); T('PASS', '4-stall', [n0], rows=[dict(cancelStalled=1, dispatchStalled=4, cutoffMissed=0)], totalCnt=1); T('FAIL', '4-stall', [n0], 'dispatchStalled', rows=[dict(cancelStalled=1, dispatchStalled=0, cutoffMissed=0)], totalCnt=1); guides = g0; print(f'도구 비교기 자체 시험 통과, 부를 것 {len(cases([]))}개 + 배치 실행')
if __name__ == '__main__':
    a = sys.argv[1:]
    if a[0] == '--test': test()
    elif a[0] == 'calls': L = cases([x['id'] for x in query(PICK)]); json.dump([{k: c[k] for k in ('id', 'who', 'agent', 'tool', 'args')} for c in L], open(a[1], 'w', encoding='utf-8'), ensure_ascii=False); print(len(L), '개')
    else: sys.exit(compare(a[1], a[2], a[4] if '--out' in a else None))
