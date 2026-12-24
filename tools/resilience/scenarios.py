"""장애·동시성 시나리오 (구현 IM-1075). chaos.sh가 부른다: scenarios.py <이름> <작업 폴더>
한 회라도 기준에 못 미치면 FAIL이고, 값은 여러 회 가운데 가장 나쁜 것을 적는다. 기준은 docs/아키텍처고도화/계획서.md 6장과 1번의 24일 답(복구 7분)이며 여기서 바꾸지 않는다"""
import json, os, statistics, subprocess, sys, threading, time, uuid
from concurrent.futures import ThreadPoolExecutor
import checks, db_proxy, shop
from shop import MODEL, PG, Admin, Client, Order, ask, one, sql, tool, until
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(os.path.dirname(HERE)); RESULT = ROOT + '/docs/아키텍처고도화/시험결과_14번.jsonl'
DEMO = os.environ.get('CHAOS_DEMO') == '1'; ROUNDS = 1 if DEMO else 3      # 시연은 한 번만 보이고 시험결과 파일에 적지 않는다
BUYERS, AI_USERS = 50, 18           # 실시간 AI 자리 6 + 대기 12 = 18을 모두 채운다
QUICK = dict(ttft_ms=300, sigma=.2, tok_per_s=1000, out=50, calls=1)
OPEN_AI = 'SELECT COUNT(*) FROM SYS_AI_RUN WHERE ENDED_AT IS NULL'


def emails(w): return json.load(open(w + '/members.json'))


def logins(w, a, b):
    with ThreadPoolExecutor(8) as ex: return list(ex.map(shop.login, emails(w)[a:b]))


def together(n, f):
    """n개를 같은 순간에 시작한다"""
    bar = threading.Barrier(n)
    def g(i): bar.wait(); return f(i)
    with ThreadPoolExecutor(n) as ex: return list(ex.map(g, range(n)))


def p95(xs): xs = sorted(xs); return xs[min(len(xs) - 1, int(len(xs) * .95))] if xs else None


def skus(least):
    """한도와 추가 조건이 없고 이천에 재고가 least개 이상인 SKU"""
    return [int(r[0]) for r in sql(f"""SELECT s.SKU_ID FROM INV_STOCK s JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID=s.WAREHOUSE_ID AND w.WAREHOUSE_ROLE_CD='FULFILLMENT' JOIN PRD_SKU p ON p.SKU_ID=s.SKU_ID JOIN PRD_STYLE_COLOR k ON k.STYLE_COLOR_ID=p.STYLE_COLOR_ID
      JOIN PRD_STYLE y ON y.STYLE_ID=k.STYLE_ID JOIN PRD_STYLE_SALE_DETAIL d ON d.STYLE_ID=k.STYLE_ID WHERE d.PER_ORDER_LIMIT_QTY IS NULL AND d.DAILY_LIMIT_QTY IS NULL AND d.PER_MEMBER_TOTAL_LIMIT_QTY IS NULL AND d.MIN_PURCHASE_GRADE_CD IS NULL
      AND p.PER_ORDER_LIMIT_QTY IS NULL AND y.SALE_STATUS_CD='ON_SALE' AND k.SALE_STATUS_CD='ON_SALE' AND p.SALE_STATUS_CD='ON_SALE' AND p.DISPLAY_YN='Y' AND k.DISPLAY_YN='Y' AND s.GENERAL_ORDERABLE_QTY>={least} ORDER BY s.GENERAL_ORDERABLE_QTY DESC, s.SKU_ID LIMIT 60""")]


def left(sku): return one(f'SELECT COALESCE(SUM(GREATEST(GENERAL_ORDERABLE_QTY,0)),0) FROM INV_STOCK WHERE SKU_ID={sku}')


def ai_on(w, **fault):
    """AI 에이전트 설정 버전을 켠다. 접수 몫이 시험 도중 바닥나지 않게 이 시험 DB의 비용 한도를 허용 범위의 끝(10달러)으로 둔다. 가짜 모델이라 돈은 나가지 않는다"""
    tool(MODEL, '/_config', QUICK | fault); tool(MODEL, '/_reset', {})


def chaos(*a): subprocess.run(['bash', HERE + '/chaos.sh', *a], check=True)


def save(w, block, rounds, values, ok, model, note, raw):
    f = f'{w}/{block}_{time.strftime("%m%d_%H%M%S")}.json'; json.dump(dict(rounds=rounds, raw=raw), open(f, 'w'), ensure_ascii=False, indent=1)
    row = dict(block=block, result='PASS' if ok else 'FAIL', commit=open(w + '/commit').read().strip(), at=time.strftime('%Y-%m-%d %H:%M'), env='격리 DB shop-chaos, 맥북 한 대', model=model, runs=len(rounds), values=values, evidence=os.path.basename(f), note=note)
    if DEMO: print('시연 결과(기록하지 않음):', json.dumps(values, ensure_ascii=False)); return 0 if ok else 1
    open(RESULT, 'a').write(json.dumps(row, ensure_ascii=False) + '\n'); print(json.dumps(row, ensure_ascii=False)); return 0 if ok else 1


def prepare(w):
    """회원 만들기, AI 켜기. 이 뒤의 상태가 모든 시험의 출발점(기준)이 된다"""
    es = [f'chaos{i:03d}@monowave.test' for i in range(BUYERS + AI_USERS)]
    with ThreadPoolExecutor(4) as ex: list(ex.map(shop.signup, es))
    json.dump(es, open(w + '/members.json', 'w')); a = Admin()
    for v in a.must('GET', '/api/admin/ai/agent-versions'):
        if v['status'] == 'REGISTERED': a.must('POST', f"/api/admin/ai/agent-versions/{v['aiAgentVersionId']}/start", {})
    sql("UPDATE SYS_CODE SET ATTR1_VAL='10' WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD LIKE '%DAILY_COST_LIMIT'"); print('회원', len(es), '명, 살 수 있는 SKU', len(skus(20)), '개')


def race(w):
    """F8 마지막 재고 1개를 50명이 함께 산다. 3회, 회마다 다른 SKU. 재고 1은 실제 주문으로 맞춘다(DB를 고치지 않는다)"""
    cs = logins(w, 0, BUYERS); rounds = []; raw = []
    pick = [int(r[0]) for r in sql(f"SELECT SKU_ID FROM INV_STOCK WHERE SKU_ID IN ({','.join(map(str, skus(1) + low()))}) GROUP BY SKU_ID HAVING SUM(GREATEST(GENERAL_ORDERABLE_QTY,0)) BETWEEN 1 AND 6 ORDER BY SUM(GENERAL_ORDERABLE_QTY), SKU_ID LIMIT {ROUNDS}")]
    assert len(pick) == ROUNDS, '재고가 적은 SKU가 모자람'
    for sku in pick:
        i = 0
        while left(sku) > 1: assert Order(cs[i], sku).run().ok, '재고를 1로 맞추는 주문 실패'; i += 1
        assert left(sku) == 1; b = checks.base(); os_ = [Order(c, sku) for c in cs]
        with ThreadPoolExecutor(10) as ex: assert all(ex.map(Order.quote, os_)), '금액 확인 실패'
        together(BUYERS, lambda j: os_[j].create()); [o.start() and o.confirm() for o in os_ if o.no]; r = checks.run(b, w + '/pg.db')
        code = [o.steps[1][2] or 'OK' for o in os_]; ms = [o.steps[1][3] for o in os_]
        rounds.append(dict(sku=sku, buyers=BUYERS, sold=sum(o.ok for o in os_), soldOut=code.count('OUT_OF_STOCK'), other=len(code) - code.count('OUT_OF_STOCK') - code.count('OK'), stockLeft=left(sku), slowestMs=max(ms), bad=checks.bad(r))); raw += [o.row() for o in os_]; print(rounds[-1])
    v = dict(buyers=BUYERS, sold=max((r['sold'] for r in rounds), key=lambda n: abs(n - 1)), soldOut=min(r['soldOut'] for r in rounds), otherErrors=max(r['other'] for r in rounds), stockNegative=worst(rounds, '재고보다 많이 잡힘'),
             duplicateOrders=worst(rounds, '같은 요청 키의 주문 2건'), duplicatePayments=worst(rounds, '승인 2건인 주문', '한 주문에서 돈이 두 번 나감'), slowestMs=max(r['slowestMs'] for r in rounds))
    return save(w, 'RACE', rounds, v, all(r['sold'] == 1 and r['soldOut'] == BUYERS - 1 and not r['bad'] for r in rounds), '없음', '50명은 맥북 한 대에서 만든 요청이고 운영 규모가 아님', raw)


def low(): return [int(r[0]) for r in sql("SELECT SKU_ID FROM INV_STOCK GROUP BY SKU_ID HAVING SUM(GREATEST(GENERAL_ORDERABLE_QTY,0)) BETWEEN 1 AND 6")]


def worst(rounds, *names): return max(sum(r['bad'].get(n, 0) for n in names) for r in rounds)


def duplicate(w):
    """F7 같은 요청을 20개씩 동시에: 주문, 결제 시작, 승인, 웹훅, AI"""
    n = 20; c = logins(w, 0, 3); ai_on(w); a = Admin(); rounds = []; ss = skus(20)
    for i in range(3):
        b = checks.base(); before = tool(MODEL, '/_stats')['requests']; me = lambda: Client(c[i].token); o = Order(me(), ss[i]); assert o.quote(); body = o.body()
        def twin(): t = Order(me(), o.sku); t.q, t.key, t.pay_key, t.pg_key = o.q, o.key, o.pay_key, o.pg_key; t.no, t.pay_no, t.amount = o.no, o.pay_no, getattr(o, 'amount', None); return t
        got = {}
        for name, f in (('create', lambda t: t.create(body)), ('start', Order.start), ('confirm', Order.confirm)):
            ts = [twin() for _ in range(n)]; together(n, lambda j: f(ts[j])); got[name] = sorted({str(t.steps[-1][1]) + ' ' + (t.steps[-1][2] or '') for t in ts}); w1 = next((t for t in ts if t.steps[-1][1] in (200, 201)), None); assert w1, (name, got)
            o.no, o.pay_no, o.amount = w1.no, w1.pay_no, getattr(w1, 'amount', None)
        hook = dict(eventType='PAYMENT_STATUS_CHANGED', createdAt=time.strftime('%Y-%m-%dT%H:%M:%S.000000'), data=dict(paymentKey=o.pg_key, orderId=o.pay_no, status='DONE')); pg = sql(f"SELECT PG_CD FROM PAY_PAYMENT WHERE PAYMENT_NO='{o.pay_no}'")[0][0]
        got['webhook'] = sorted({str(x[0]) for x in together(n, lambda j: Client().call('POST', '/api/pg/webhooks/' + pg, hook))}); a.batch('PAY_WEBHOOK_PROCESS')
        key = uuid.uuid4().hex; q = dict(agentCd='PRODUCT_FINDER', question="Show me women's coats."); got['ai'] = sorted({str(x[0]) for x in together(n, lambda j: me().call('POST', '/api/members/ai/runs', q, Idempotency_Key=key))}); until(lambda: one(OPEN_AI) == 0, 60, 'AI 실행 끝')
        made = dict(orders=one(f"SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID>{b['o']}"), payments=one(f"SELECT COUNT(*) FROM PAY_PAYMENT WHERE PAYMENT_ID>{b['p']}"), pgApprovals=len(checks.ledger(w + '/pg.db').get(o.pay_no, [])),
                    webhooks=one(f"SELECT COUNT(*) FROM PAY_PG_WEBHOOK_INBOX WHERE PAYMENT_NO='{o.pay_no}'"), aiRuns=one(f"SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_ID>{b['a']}"), modelCalls=tool(MODEL, '/_stats')['requests'] - before)
        rounds.append(dict(together=n, answers=got, made=made, bad=checks.bad(checks.run(b, w + '/pg.db')))); print(rounds[-1])
    v = {k: max(r['made'][k] for r in rounds) for k in rounds[0]['made']} | dict(together=n, brokenRules=max(len(r['bad']) for r in rounds))
    return save(w, 'DUPLICATE', rounds, v, all(set(r['made'].values()) == {1} and not r['bad'] for r in rounds), '가짜 모델', '같은 요청 20개를 동시에 3회', [])


def orders(cs, ss, n):
    """cs명이 나눠 n건을 산다"""
    out = []; lk = threading.Lock(); no = iter(range(n))
    def go(c):
        while True:
            with lk: i = next(no, None)
            if i is None: return
            o = Order(c, ss[i % len(ss)]).run()
            with lk: out.append(o)
    with ThreadPoolExecutor(len(cs)) as ex: list(ex.map(go, cs))
    return out


def ai_expected(arm, ran):
    """시작한 실행 [(상태, 사유, 초)]이 그 장애에서 나와야 하는 모습인가"""
    if not ran: return False
    if arm == 'normal': return all(s == 'SUCCEEDED' for s, _, _ in ran)
    if arm == 'slow30': return all(s == 'SUCCEEDED' and 29 <= t < 60 for s, _, t in ran)
    return all((s, why) == ('FAILED', 'TIMEOUT') and 59 <= t <= 65 for s, why, t in ran)


def model_down(w, n=80):
    """F1·F3 AI 18건이 돌거나 기다리는 동안 주문~결제. 정상 모델, 30초 늦음, 답 없음을 번갈아 3회. 비교는 같은 회의 정상 모델과 한다.
    AI 쪽 기대: 정상은 모두 성공. 30초 늦음은 시작한 실행이 30초 뒤 늦게 성공. 답 없음은 시작한 실행이 60초 뒤 시간 초과(고객 안내). 자리를 못 얻은 실행은 30초를 기다리다 시간 초과"""
    buy, ai = logins(w, 0, 8), logins(w, BUYERS, BUYERS + AI_USERS); ss = skus(20); rounds = []; raw = []; arms = [('normal', {}), ('slow30', dict(ttft_ms=30000, sigma=0)), ('silent', dict(fault=dict(hang=1)))]
    orders(buy, ss, 40)                                                                       # 처음 부르는 코드의 몫을 뺀다
    for i in range(ROUNDS):
        r = {}
        for name, conf in arms[i % 3:] + arms[:i % 3]:                                         # 순서를 회마다 바꾼다
            ai_on(w, **conf); b = checks.base(); said = together(AI_USERS, lambda j: ask(ai[j])); asked = [x[0] for x in said]; time.sleep(1); busy = one(OPEN_AI); os_ = orders(buy, ss, n); still = one(OPEN_AI)
            until(lambda: one(OPEN_AI) == 0, 200, 'AI 실행 닫힘'); ends = dict(sql(f"SELECT CONCAT(AI_RUN_STATUS_CD,' ',COALESCE(FAILURE_REASON_CD,'')), COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_ID>{b['a']} GROUP BY 1"))
            ran = [(x[0], x[1], float(x[2])) for x in sql(f"SELECT AI_RUN_STATUS_CD, COALESCE(FAILURE_REASON_CD,''), TIMESTAMPDIFF(MICROSECOND,STARTED_AT,ENDED_AT)/1000000 FROM SYS_AI_RUN WHERE AI_RUN_ID>{b['a']} AND STARTED_AT IS NOT NULL")]
            r[name] = dict(ok=sum(o.ok for o in os_), n=n, aiAsExpected=ai_expected(name, ran), aiSeconds=[round(x[2], 1) for x in ran], p95=p95([o.ms for o in os_ if o.ok]), median=statistics.median(o.ms for o in os_), aiAccepted=asked.count(202), aiRefused=sorted({f"{x[0]} {x[1].get('code')}" for x in said if x[0] != 202}), load1=round(os.getloadavg()[0], 1), aiOpenAtStart=busy, aiOpenAtEnd=still, aiEnds=ends, bad=checks.bad(checks.run(b, w + '/pg.db'))); raw += [dict(arm=name, round=i, **o.row()) for o in os_]; print(name, r[name])
        rounds.append(r)
    down = [r[a] for r in rounds for a in ('slow30', 'silent')]; ratio = max(r[a]['p95'] / r['normal']['p95'] for r in rounds for a in ('slow30', 'silent'))
    v = dict(orderSuccessPct=round(min(x['ok'] / x['n'] for x in down) * 100, 2), p95Ratio=round(ratio, 3), unclosedRuns=one(OPEN_AI), doubleCost=max(sum(x['bad'].get(k, 0) for k in x['bad'] if k[:6] in ('AI C10', 'AI C11', 'AI C12')) for x in down),
             aiBusyDuringOrders=min(x['aiOpenAtEnd'] for x in down), aiUnexpected=sum(not x['aiAsExpected'] for r in rounds for x in r.values()), brokenRules=max(len(x['bad']) for r in rounds for x in r.values()))
    ok = v['orderSuccessPct'] == 100 and v['p95Ratio'] <= 1.2 and v['unclosedRuns'] == 0 and v['aiUnexpected'] == 0 and v['brokenRules'] == 0 and v['aiBusyDuringOrders'] > 0      # 주문이 끝날 때까지 AI가 막혀 있었어야 뜻이 있다
    return save(w, 'MODEL_DOWN', rounds, v, ok, '가짜 모델', f'회마다 주문 {n}건 (8명), 정상·30초 지연·무응답', raw)


def model_errors(w):
    """F2 429·529는 한 번만 다시 부르고 돈이 없음, 500은 다시 부르지 않고 상한 금액을 남김"""
    ai = logins(w, BUYERS, BUYERS + 3); rounds = []
    for code, calls in (('429', 2), ('529', 2), ('500', 1)):
        ai_on(w, fault={code: 1}); b = checks.base(); assert ask(ai[0])[0] == 202; until(lambda: one(OPEN_AI) == 0, 60, 'AI 실행 닫힘')
        st, why, cost = sql(f"SELECT AI_RUN_STATUS_CD, FAILURE_REASON_CD, ACTUAL_COST_AMT FROM SYS_AI_RUN WHERE AI_RUN_ID>{b['a']}")[0]
        rounds.append(dict(fault=code, calls=tool(MODEL, '/_stats')['requests'], want=calls, status=st, reason=why, cost=float(cost), bad=checks.bad(checks.run(b, w + '/pg.db')))); print(rounds[-1])
    ok = all(r['calls'] == r['want'] and r['status'] == 'FAILED' and (r['cost'] > 0) == (r['fault'] == '500') and not r['bad'] for r in rounds)
    return save(w, 'MODEL_ERRORS', rounds, {'calls' + r['fault']: r['calls'] for r in rounds} | {'cost' + r['fault']: r['cost'] for r in rounds}, ok, '가짜 모델', '실행 한 건씩', [])


OPS = '/api/admin/ops/'      # 13번 관제 화면이 부르는 주소와 간격(초). 13번이 24일에 정함
SCREENS = dict(ai=[('ai', 2)], system=[('system?points=0', 5), ('system?points=180', 30)], integrity=[('integrity', 30)])
OPEN = dict(none=[], one=['ai'], many=['ai', 'ai', 'ai', 'system', 'integrity'])


def watch(cookies, names, stop, seen):
    """관제 화면을 연 것과 같은 요청을 보낸다. 화면마다 연결 하나, 앞의 답이 늦으면 겹쳐 보내지 않는다"""
    def screen(calls):
        c = Client(); c.cookies = dict(cookies); due = [[0, p, every] for p, every in calls]; t0 = time.monotonic()
        while not stop.is_set():
            for d in due:
                if time.monotonic() - t0 >= d[0]: st, _ = c.call('GET', OPS + d[1]); seen.append((d[1], st)); d[0] = max(d[0] + d[2], time.monotonic() - t0)
            stop.wait(.05)
    th = [threading.Thread(target=screen, args=(SCREENS[n],)) for n in names]; [t.start() for t in th]; return th


def pool(points, t0, t1):
    """서버가 5초마다 스스로 잰 이력에서 그 사이의 DB 연결. 재지 못한 칸(null)은 빼고, 하나도 없으면 None"""
    xs = [p for p in points if t0 <= p['at'][:19] <= t1]; f = lambda k: [p[k] for p in xs if p.get(k) is not None]; a, w, c = f('dbActive'), f('dbWaiting'), f('processCpuPct')
    return dict(samples=len(xs), dbActiveMax=max(a, default=None), dbActiveAvg=round(statistics.mean(a), 2) if a else None, dbWaitingMax=max(w, default=None), cpuAvgPct=round(statistics.mean(c), 1) if c else None)


def ops_burden(w, sec=40):
    """관제 화면을 0개, 1개(AI), 5개(AI 3, 시스템, 무결성) 열어 둔 동안의 일반 업무. 8명이 쉬지 않고 목록, 상세, 금액 확인을 하고 네 번에 한 번 산다. 순서를 바꿔 3회. 13번의 코드가 든 커밋에서만"""
    a = Admin(); st, d = a.call('GET', OPS + 'system?points=0'); assert st == 200, f'관제 주소가 없음 ({st}). 13번 코드가 든 커밋에서 돌린다'
    buy = logins(w, 0, 8); ss = skus(20); items = [x['styleNo'] for x in Client().must('GET', '/api/products?size=40')['items']]; count = iter(range(10 ** 9)); lk = threading.Lock(); rounds = []; ai_on(w)
    def shopping(until_, log):
        def go(c):
            while time.monotonic() < until_:
                with lk: i = next(count)
                t = time.perf_counter(); ok = c.call('GET', '/api/products?size=40')[0] == 200 and c.call('GET', '/api/products/' + items[i % len(items)])[0] == 200; o = Order(c, ss[i % len(ss)]); o.run() if i % 4 == 0 else o.quote(); good = ok and (o.ok if i % 4 == 0 else o.steps[-1][1] == 200); log.append((i % 4 == 0, good, (time.perf_counter() - t) * 1000))
        with ThreadPoolExecutor(8) as ex: list(ex.map(go, buy))
    shopping(time.monotonic() + 10, [])                                                       # 처음 부르는 코드의 몫을 뺀다
    for i in range(ROUNDS):
        r = {}; names = list(OPEN)
        for name in names[i % 3:] + names[:i % 3]:
            b = checks.base(); stop = threading.Event(); seen = []; log = []; th = watch(a.cookies, OPEN[name], stop, seen); t0 = time.strftime('%Y-%m-%dT%H:%M:%S'); s = time.monotonic(); shopping(s + sec, log); took = time.monotonic() - s; t1 = time.strftime('%Y-%m-%dT%H:%M:%S'); stop.set(); [t.join() for t in th]
            r[name] = dict(done=len(log), perSec=round(len(log) / took, 2), failed=sum(not g for _, g, _ in log), browseP95=p95([m for buying, g, m in log if g and not buying]), orderP95=p95([m for buying, g, m in log if g and buying]), opsCalls=len(seen), opsErrors=sum(x[1] != 200 for x in seen),
                           bad=checks.bad(checks.run(b, w + '/pg.db'))) | pool(a.must('GET', OPS + 'system?points=180')['points'], t0, t1); print(name, r[name])
        rounds.append(r)
    more = lambda arm, k: round(max((r[arm][k] / r['none'][k] - 1) * 100 for r in rounds), 2); top = lambda arm, k: max((r[arm][k] for r in rounds if r[arm][k] is not None), default=-1)
    v = {f'{k}{n}': more(arm, m) for n, arm in (('One', 'one'), ('Many', 'many')) for k, m in (('browseP95Pct', 'browseP95'), ('orderP95Pct', 'orderP95'))} | {f'perSecPct{n}': round(min((r[arm]['perSec'] / r['none']['perSec'] - 1) * 100 for r in rounds), 2) for n, arm in (('One', 'one'), ('Many', 'many'))}
    v |= {f'{k}{n}': top(arm, m) for n, arm in (('None', 'none'), ('One', 'one'), ('Many', 'many')) for k, m in (('dbActive', 'dbActiveMax'), ('dbWaiting', 'dbWaitingMax'))} | dict(failed=max(x['failed'] for r in rounds for x in r.values()), opsErrors=max(x['opsErrors'] for r in rounds for x in r.values()), brokenRules=max(len(x['bad']) for r in rounds for x in r.values()))
    ok = all(v[k] <= 5 for k in ('browseP95PctOne', 'browseP95PctMany', 'orderP95PctOne', 'orderP95PctMany')) and not (v['failed'] or v['opsErrors'] or v['brokenRules']) and all(x['samples'] >= 5 for r in rounds for x in r.values())
    return save(w, 'OPS_BURDEN', rounds, v, ok, '가짜 모델', '관제 화면 0개와 견줌. 지표 코드 자체의 부담(넣기 전 커밋과의 비교)은 따로', [])


def unsure(b): return one(f"SELECT COUNT(*) FROM PAY_PAYMENT WHERE PAYMENT_ID>{b['p']} AND PAYMENT_STATUS_CD IN ('AUTHENTICATED','UNKNOWN') AND APPROVAL_REQUESTED_AT IS NOT NULL")


def settle(a, b):
    """결과를 모르는 결제를 앱의 조회 배치로 확정한다. 답을 못 받은 채 남은 결제는 정책(2분)이 지나야 조회한다"""
    end = time.time() + 300
    while unsure(b) and time.time() < end: a.batch('PAY_APPROVAL_INQUIRY'); time.sleep(5 if unsure(b) else 0)


def pg_silent(w):
    """F4 결제사가 승인한 뒤 답하지 않음 / 요청이 닿지 않음. 조회 배치가 결제사와 같게 확정하는지"""
    a = Admin(); cs = logins(w, 0, 6); ss = skus(20); rounds = []
    for i in range(3):
        b = checks.base(); r = {}
        for j, (mode, want) in enumerate((('silent_after', 'APPROVED'), ('silent_before', 'FAILED'))):
            o = Order(cs[i * 2 + j], ss[i * 2 + j]); assert o.quote() and o.create() and o.start(); tool(PG, '/_fault', dict(mode=mode)); o.confirm(); seen = o.steps[-1][1:]
            r[mode] = dict(no=o.pay_no, want=want, customerSaw=seen)
        settle(a, b)
        for x in r.values(): x['end'] = sql(f"SELECT PAYMENT_STATUS_CD, COALESCE(RESULT_CONFIRM_ROUTE_CD,'') FROM PAY_PAYMENT WHERE PAYMENT_NO='{x['no']}'")[0]
        rounds.append(dict(cases=r, unresolved=unsure(b), bad=checks.bad(checks.run(b, w + '/pg.db')))); print(rounds[-1])
    v = dict(unresolved=max(r['unresolved'] for r in rounds), wrongResult=max(sum(x['end'][0] != x['want'] for x in r['cases'].values()) for r in rounds), duplicatePayments=worst(rounds, '승인 2건인 주문', '한 주문에서 돈이 두 번 나감'), brokenRules=max(len(r['bad']) for r in rounds))
    return save(w, 'PG_SILENT', rounds, v, not any(v.values()), '없음', '승인 뒤 무응답과 승인 전 무응답을 회마다 1건씩', [])


def db_cut(w):
    """F5 주문이 이어지는 중에 DB 연결을 5초 끊음 / 5초 멈춤 / 답을 100ms씩 늦춤. 실패는 나도 되지만 자료가 어긋나면 안 된다"""
    a = Admin(); buy = logins(w, 0, 8); ss = skus(20); rounds = []; raw = []
    for mode, conf in (('cut', dict(for_s=5)), ('hang', dict(for_s=5)), ('slow', dict(for_s=10, ms=100))):
        b = checks.base(); out = []; th = threading.Thread(target=lambda: out.extend(orders(buy, ss, 160))); th.start(); time.sleep(1); db_proxy.ctl(dict(mode=mode, **conf)); t = time.time(); time.sleep(conf['for_s'])
        c = Client(buy[0].token); until(lambda: Order(c, ss[0]).quote(), 60, '다시 이어짐'); back = time.time() - t - conf['for_s']; th.join(); settle(a, b)
        rounds.append(dict(fault=mode, orders=len(out), failed=sum(not o.ok for o in out), recoverSec=round(back, 1), slowestMs=max(o.ms for o in out), unresolved=unsure(b), codes=sorted({f'{x[1]} {x[2]}' for o in out for x in o.steps if x[2]}), bad=checks.bad(checks.run(b, w + '/pg.db')))); raw += [dict(fault=mode, **o.row()) for o in out]; print(rounds[-1])
    v = dict(recoverSec=max(r['recoverSec'] for r in rounds), failedDuring=max(r['failed'] for r in rounds), slowestMs=max(r['slowestMs'] for r in rounds), unresolved=max(r['unresolved'] for r in rounds), duplicatePayments=worst(rounds, '승인 2건인 주문', '한 주문에서 돈이 두 번 나감'), brokenRules=max(len(r['bad']) for r in rounds))
    return save(w, 'DB_CUT', rounds, v, not (v['unresolved'] or v['duplicatePayments'] or v['brokenRules']) and v['failedDuring'] < 160, '없음', '끊김 5초, 멈춤 5초, 100ms 지연 10초를 한 번씩', raw)


def ai_flood(w, n=80):
    """F9 AI 요청을 자리(18개)가 빌 때마다 다시 채우며 주문. AI가 없을 때와 번갈아 3회. 하루 횟수 30을 넘지 않게 한 사람이 회마다 최대 8번"""
    buy, ai = logins(w, 0, 8), logins(w, BUYERS, BUYERS + AI_USERS); ss = skus(20); orders(buy, ss, 40); rounds = []; raw = []
    for i in range(3):
        r = {}
        for name in ('quiet', 'flood')[::1 if i % 2 == 0 else -1]:
            ai_on(w, ttft_ms=1500); b = checks.base(); stop = threading.Event()
            def keep(c):
                for _ in range(8):
                    if stop.is_set(): return
                    ask(c); stop.wait(1)
            th = [threading.Thread(target=keep, args=(c,)) for c in ai] if name == 'flood' else []; [t.start() for t in th]; time.sleep(1); os_ = orders(buy, ss, n); done = one(f"SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_ID>{b['a']} AND ENDED_AT IS NOT NULL"); busy = one(OPEN_AI); stop.set(); [t.join() for t in th]; until(lambda: one(OPEN_AI) == 0, 200, 'AI 실행 닫힘')
            r[name] = dict(ok=sum(o.ok for o in os_), n=n, p95=p95([o.ms for o in os_ if o.ok]), aiFinished=done, aiOpenAtEnd=busy, bad=checks.bad(checks.run(b, w + '/pg.db'))); raw += [dict(arm=name, round=i, **o.row()) for o in os_]; print(name, r[name])
        rounds.append(r)
    f = [r['flood'] for r in rounds]; v = dict(orderSuccessPct=round(min(x['ok'] / x['n'] for x in f) * 100, 2), p95Ratio=round(max(r['flood']['p95'] / r['quiet']['p95'] for r in rounds), 3), aiFinished=min(x['aiFinished'] for x in f), aiBusyDuringOrders=min(x['aiOpenAtEnd'] for x in f), brokenRules=max(len(x['bad']) for r in rounds for x in r.values()))
    return save(w, 'AI_FLOOD', rounds, v, v['orderSuccessPct'] == 100 and v['p95Ratio'] <= 1.2 and v['brokenRules'] == 0 and v['aiBusyDuringOrders'] > 0, '가짜 모델', 'AI 18명이 자리를 계속 채움. 비교는 AI 요청이 없을 때', raw)


def restart(w):
    """F6 AI 실행, 주문, 결제 승인이 진행 중일 때 kill -9. 결제사는 승인했지만 우리는 답을 못 받은 결제를 회마다 하나 만든다"""
    ss = skus(20); rounds = []
    for i in range(ROUNDS):
        buy, ai = logins(w, 0, 8), logins(w, BUYERS, BUYERS + 6); ai_on(w, fault=dict(hang=1)); b = checks.base(); [ask(c) for c in ai]; until(lambda: one("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD='REQUESTED'") >= 6, 20, '모델 호출 중')
        o = Order(logins(w, 10 + i, 11 + i)[0], ss[-1 - i]); assert o.quote() and o.create() and o.start(); tool(PG, '/_fault', dict(mode='silent_after')); t = threading.Thread(target=o.confirm); t.start(); until(lambda: o.pay_no in checks.ledger(w + '/pg.db'), 10, '결제사 승인')
        out = []; th = threading.Thread(target=lambda: out.extend(orders(buy, ss, 60))); th.start(); time.sleep(1.5); moment = dict(openAi=one(OPEN_AI), waitingPay=one(f"SELECT COUNT(*) FROM PAY_PAYMENT WHERE PAYMENT_ID>{b['p']} AND PAYMENT_STATUS_CD='AUTHENTICATED'"), openOrders=one(f"SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID>{b['o']} AND ORDER_STATUS_CD='PAYMENT_PENDING'"))
        killed = time.time(); chaos('kill'); th.join(); t.join(); cut = sum(any(s[1] == 0 for s in x.steps) for x in out); calls = one('SELECT COUNT(*) FROM SYS_AI_MODEL_CALL'); chaos('start'); up = time.time(); until(lambda: one(OPEN_AI) == 0, 480, 'AI 실행 닫힘'); closed = time.time(); again = one('SELECT COUNT(*) FROM SYS_AI_MODEL_CALL') - calls
        a = Admin(); settle(a, b)
        st = sql(f"SELECT PAYMENT_STATUS_CD, RESULT_CONFIRM_ROUTE_CD FROM PAY_PAYMENT WHERE PAYMENT_NO='{o.pay_no}'")[0]; r = checks.run(b, w + '/pg.db')
        rounds.append(dict(atKill=moment, cutOrders=cut, upSec=round(up - killed, 1), closedMin=round((closed - killed) / 60, 2), modelCalledAgain=again, silentPayment=st, missingCost=one(f"SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_ID>{b['a']} AND FAILURE_REASON_CD='SERVER_STOPPED' AND STARTED_AT IS NOT NULL AND ACTUAL_COST_AMT=0"), bad=checks.bad(r))); print(rounds[-1])
    v = dict(kills=len(rounds), closedWithinMin=max(r['closedMin'] for r in rounds), openCommitments=worst(rounds, '확보 상태가 주문 상태와 안 맞음', '예약·할당이 확보 합계와 다른 재고 (늘어난 수)'), duplicatePayments=worst(rounds, '승인 2건인 주문', '한 주문에서 돈이 두 번 나감'),
             missingReservations=max(r['missingCost'] for r in rounds), brokenRules=max(len(r['bad']) for r in rounds), modelCalledAgain=max(r['modelCalledAgain'] for r in rounds))
    ok = v['closedWithinMin'] <= 7 and not any(v[k] for k in ('openCommitments', 'duplicatePayments', 'missingReservations', 'brokenRules', 'modelCalledAgain')) and all(r['silentPayment'][0] == 'APPROVED' and r['atKill']['openAi'] > 0 for r in rounds)
    return save(w, 'RESTART', rounds, v, ok, '가짜 모델', '닫힌 시간은 서버를 끈 때부터 (기준 7분, 1번이 24일에 확정)', [])


ALL = dict(prepare=prepare, RACE=race, DUPLICATE=duplicate, MODEL_DOWN=model_down, MODEL_ERRORS=model_errors, RESTART=restart, PG_SILENT=pg_silent, DB_CUT=db_cut, AI_FLOOD=ai_flood, OPS_BURDEN=ops_burden)
if __name__ == '__main__': sys.exit(ALL[sys.argv[1]](sys.argv[2]))
