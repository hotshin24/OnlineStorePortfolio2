"""장애·동시성 시나리오 (구현 IM-1075). chaos.sh가 부른다: scenarios.py <이름> <작업 폴더>
한 회라도 기준에 못 미치면 FAIL이고, 값은 여러 회 가운데 가장 나쁜 것을 적는다. 기준은 docs/아키텍처고도화/계획서.md 6장과 1번의 24일 답(복구 7분)이며 여기서 바꾸지 않는다"""
import json, os, re, signal, sqlite3, statistics, subprocess, sys, threading, time, traceback, uuid
from concurrent.futures import ThreadPoolExecutor
import checks, db_proxy, shop
from shop import MODEL, PG, PUSHED, Admin, Client, Order, ask, beside, during, one, sql, tool, until
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(os.path.dirname(HERE)); RESULT = ROOT + '/docs/아키텍처고도화/시험결과_14번.jsonl'; RECORD = os.environ.get('CHAOS_RECORD') or ROOT + '/docs/아키텍처고도화/시험기록_14번.jsonl'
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


def skus(least, limit=60):
    """한도와 추가 조건이 없고 이천에 재고가 least개 이상인 SKU"""
    return [int(r[0]) for r in sql(f"""SELECT s.SKU_ID FROM INV_STOCK s JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID=s.WAREHOUSE_ID AND w.WAREHOUSE_ROLE_CD='FULFILLMENT' JOIN PRD_SKU p ON p.SKU_ID=s.SKU_ID JOIN PRD_STYLE_COLOR k ON k.STYLE_COLOR_ID=p.STYLE_COLOR_ID
      JOIN PRD_STYLE y ON y.STYLE_ID=k.STYLE_ID JOIN PRD_STYLE_SALE_DETAIL d ON d.STYLE_ID=k.STYLE_ID WHERE d.PER_ORDER_LIMIT_QTY IS NULL AND d.DAILY_LIMIT_QTY IS NULL AND d.PER_MEMBER_TOTAL_LIMIT_QTY IS NULL AND d.MIN_PURCHASE_GRADE_CD IS NULL
      AND p.PER_ORDER_LIMIT_QTY IS NULL AND y.SALE_STATUS_CD='ON_SALE' AND k.SALE_STATUS_CD='ON_SALE' AND p.SALE_STATUS_CD='ON_SALE' AND p.DISPLAY_YN='Y' AND k.DISPLAY_YN='Y' AND s.GENERAL_ORDERABLE_QTY>={least} ORDER BY s.GENERAL_ORDERABLE_QTY DESC, s.SKU_ID LIMIT {limit}""")]


def left(sku): return one(f'SELECT COALESCE(SUM(GREATEST(GENERAL_ORDERABLE_QTY,0)),0) FROM INV_STOCK WHERE SKU_ID={sku}')


def ai_on(w, **fault):
    """AI 에이전트 설정 버전을 켠다. 접수 몫이 시험 도중 바닥나지 않게 이 시험 DB의 비용 한도를 허용 범위의 끝(10달러)으로 둔다. 가짜 모델이라 돈은 나가지 않는다"""
    tool(MODEL, '/_config', QUICK | fault); tool(MODEL, '/_reset', {})


def chaos(*a): subprocess.run(['bash', HERE + '/chaos.sh', *a], check=True)


# 시각이나 만료를 앞당기는 시나리오는 두지 않는다. 그래서 결과 줄의 accelerated는 늘 False다 (13번과의 약속, 필수 칸)
# ok: True 통과, False 기준 미달, None 판정 불가(UNDECIDED). 판정 불가도 적는다: 빼면 앞의 통과가 최신으로 보인다 (13번과 정함)
WHERE = os.environ.get('CHAOS_WHERE') or '맥북 한 대'      # 어디서 쟀는지. 응답 시간은 다른 곳의 값과 견주지 않는다


def save(w, block, rounds, values, ok, model, note, raw):
    f = f'{w}/{block}_{time.strftime("%m%d_%H%M%S")}.json'; near = beside(); json.dump(dict(rounds=rounds, beside=near, raw=raw), open(f, 'w'), ensure_ascii=False, indent=1)
    if bad_values(values): print('★13번이 받지 못하는 값이 있음:', bad_values(values))      # 잰 것을 잃지 않게 적기는 한다
    row = dict(block=block, result='UNDECIDED' if ok is None else 'PASS' if ok else 'FAIL', commit=open(w + '/commit').read().strip(), at=time.strftime('%Y-%m-%d %H:%M'), env='격리 DB shop-chaos, ' + WHERE + (', 시연 사이트를 켜 둔 채' if near['demoPorts'] else ''), model=model, accelerated=False, runs=len(rounds), values=values, evidence=os.path.basename(f), note=note)
    LAST.update(verdict=row['result'], why=note, evidence=row['evidence'])
    if DEMO: print('시연 결과(결과 파일에는 적지 않음):', json.dumps(values, ensure_ascii=False)); return 2 if ok is None else 0 if ok else 1
    open(RESULT, 'a').write(json.dumps(row, ensure_ascii=False) + '\n'); print(json.dumps(row, ensure_ascii=False)); return 2 if ok is None else 0 if ok else 1


def bad_values(v):
    """13번 관제 API가 받는 모양: 30개까지, 이름은 글자로 시작하는 영문과 숫자 50자까지, 값은 숫자나 참·거짓. 어기면 그 줄 전체가 버려진다"""
    return [f'{len(v)}개'] * (len(v) > 30) + [k for k, x in v.items() if not re.fullmatch('[A-Za-z][A-Za-z0-9]{0,49}', k) or not isinstance(x, (int, float)) or x != x]


LAST = {}      # 방금 끝난 회가 남긴 판정. main이 원본 기록에 옮긴다


def void(w, block, why):
    """시험 조건이 만들어지지 않은 회. 결과 파일에는 적지 않고 원본 기록에만 남긴다. 제품에 대해 아무것도 말해 주지 않는다"""
    LAST.update(verdict='VOID', why=why); print(f'★무효({block}): {why}. 결과 파일에 적지 않음'); return 2


def record(w, block, seconds, code, pushed=None):
    """모든 회를 시험기록_14번.jsonl에 한 줄씩: 통과, 실패, 판정 불가, 무효, 중단, 시연. 회차와 까닭, 다시 돌릴 명령을 남긴다. 발표와 관제는 이 파일을 읽지 않는다"""
    old = [json.loads(x) for x in open(RECORD, encoding='utf-8') if x.strip()] if os.path.exists(RECORD) else []; c = w + '/commit'
    row = dict(no=sum(x['block'] == block for x in old) + 1, block=block, verdict=LAST.get('verdict', 'VOID'), why=LAST.get('why', '판정을 남기지 못하고 끝남' if code else ''), demo=DEMO, at=time.strftime('%Y-%m-%d %H:%M'), seconds=round(seconds), commit=open(c).read().strip() if os.path.exists(c) else '',
               rounds=ROUNDS, beside=beside(), swapOutMb10s=pushed, load1=round(os.getloadavg()[0], 1), evidence=LAST.get('evidence', ''), command=f'bash tools/resilience/chaos.sh {"demo" if DEMO else "run"} {block}')
    open(RECORD, 'a', encoding='utf-8').write(json.dumps(row, ensure_ascii=False) + '\n'); print(f"원본 기록: {block} {row['no']}회차 {row['verdict']} {row['why']}"); return row


def main(block, w):
    """어떻게 끝나든 원본 기록 한 줄을 남긴다. 중간에 멈춘 것은 제품의 실패가 아니라 무효로 적고 까닭을 남긴다"""
    def cut(*_): raise SystemExit('시간이 다 되었거나 밖에서 멈춤')
    signal.signal(signal.SIGTERM, cut); t = time.time(); LAST.clear(); code = 1; pushed = None
    try: code, pushed = during(lambda: ALL[block](w) or 0)
    except BaseException as x: LAST.setdefault('verdict', 'VOID'); LAST.setdefault('why', f'중단: {type(x).__name__} {x}'[:300]); traceback.print_exc()
    if block != 'prepare' or code: record(w, block, time.time() - t, code, pushed)
    return code


def prepare(w):
    """회원 만들기, AI 켜기. 이 뒤의 상태가 모든 시험의 출발점(기준)이 된다"""
    es = [f'chaos{i:03d}@monowave.test' for i in range(BUYERS + AI_USERS)]
    with ThreadPoolExecutor(4) as ex: list(ex.map(shop.signup, es))
    json.dump(es, open(w + '/members.json', 'w')); a = Admin()
    for v in a.must('GET', '/api/admin/ai/agent-versions'):
        if v['status'] == 'REGISTERED': a.must('POST', f"/api/admin/ai/agent-versions/{v['aiAgentVersionId']}/start", {})
    sql("UPDATE SYS_CODE SET ATTR1_VAL='10' WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD LIKE '%DAILY_COST_LIMIT'")
    # 표시·광고 점검의 자식이 모델을 부르려면 지적할 것이 있어야 한다 (5번의 restart_test.py와 같은 준비)
    style = sql('SELECT MIN(STYLE_NO) FROM PRD_STYLE WHERE FIRST_DISPLAYED_AT IS NOT NULL')[0][0]; open(w + '/ad_style', 'w').write(style); sql(f"UPDATE PRD_STYLE_CONTENT c JOIN PRD_STYLE s USING (STYLE_ID) SET c.SUMMARY_DESC='The best jacket.', c.MANUFACTURER_NM=NULL WHERE s.STYLE_NO='{style}'"); print('회원', len(es), '명, 살 수 있는 SKU', len(skus(20)), '개')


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
    return save(w, 'RACE', rounds, v, all(r['sold'] == 1 and r['soldOut'] == BUYERS - 1 and not r['bad'] for r in rounds), '없음', '50명은 컴퓨터 한 대에서 만든 요청이고 운영 규모가 아님', raw)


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
    if arm == 'slow30': return all(s == 'SUCCEEDED' and 29 <= t < 60 for s, _, t in ran)
    return all((s, why) == ('FAILED', 'TIMEOUT') and 59 <= t <= 65 for s, why, t in ran)


def waits(w, t0, t1):
    """그 사이 서버 안에서 0.25초마다 잰 값. 어디서 기다렸는지 가리는 자료"""
    xs = [x for x in (json.loads(l) for l in open(w + '/probe.jsonl') if l.endswith('}\n')) if t0 <= x['t'] <= t1]
    if len(xs) < 4: return dict(samples=len(xs))
    f = lambda k: [x[k] for x in xs]; sec = xs[-1]['t'] - xs[0]['t']
    return dict(samples=len(xs), dbActiveAvg=round(statistics.mean(f('dbActive')), 1), dbActiveMax=max(f('dbActive')), dbWaitingAvg=round(statistics.mean(f('dbWaiting')), 1), dbWaitingMax=max(f('dbWaiting')), httpMax=max(f('http')), threadsMax=max(f('threads')), appCores=round((xs[-1]['cpuMs'] - xs[0]['cpuMs']) / 1000 / sec, 2),
                machineCpuPct=round(statistics.mean(f('systemCpu')) * 100), gcMs=xs[-1]['gcMs'] - xs[0]['gcMs'], aiDbMax=max(f('aiDb')))


SAME = .2      # 장애 앞뒤의 정상 p95가 20% 넘게 다르면 그 비교는 쓰지 않는다 (12-24, 재기 전에 정함)


def compare(seq):
    """[(이름, p95, 10초에 밀려난 MB), …]에서 정상-장애-정상마다 장애 ÷ 앞뒤 정상의 평균. 앞뒤가 다르거나 셋 가운데 하나라도 메모리가 밀렸으면 usable=False"""
    out = []
    for (a, x, m1), (arm, y, m2), (b, z, m3) in zip(seq, seq[1:], seq[2:]):
        if a == b == 'normal' != arm: out.append(dict(arm=arm, before=x, during=y, after=z, ratio=round(y / ((x + z) / 2), 3), usable=abs(x - z) / min(x, z) <= SAME and max(m1, m2, m3) < PUSHED))
    return out


def steady(rounds):
    """메모리가 밀린 칸이 없는 회만. 응답 시간은 이것으로만 말한다. (쓸 회, 판정할 만큼 있는가). 두 회(시연은 한 회)는 있어야 한다. 자료가 맞는지는 모든 회로 본다"""
    ok = [r for r in rounds if all(x['swapOutMb'] < PUSHED for x in r.values())]; return ok or rounds, len(ok) >= min(2, len(rounds))


def valid_rounds(cs):
    """한 회는 비교 둘(30초 지연, 답 없음)이 모두 쓸 수 있을 때만 유효"""
    return sum(a['usable'] and b['usable'] for a, b in zip(cs[::2], cs[1::2]))


def judge_down(others, ratio, usable, valid):
    """others = p95 말고 나머지 기준을 모두 지켰는가. p95는 앞뒤 정상이 비슷했던 비교로만 말한다. 2회가 유효해야 통과이고 1회면 판정 불가 (1번과 정함)"""
    if not others or usable and ratio > 1.2: return False
    return True if valid >= 2 else None


def model_down(w, n=480, warm=40):
    """F1·F3 정상 → 30초 지연 → 정상 → 답 없음 → 정상, 2회. 장애 때는 AI 18건이 돌거나 기다리는 동안 주문하고, 정상 때는 주문만 한다. 비교는 바로 앞뒤 정상과 한다.
    AI 쪽 기대: 30초 지연은 시작한 실행이 늦게 성공. 답 없음은 시작한 실행이 60초 뒤 시간 초과(고객 안내). 자리를 못 얻은 실행은 30초를 기다리다 시간 초과.
    모든 칸은 재기 바로 앞에 몸풀기 주문 40건을 하고 그 시간은 버린다: AI가 끝나기를 기다린 뒤의 첫 요청들은 느린데, AI 칸은 AI 접수가 서버를 데워 정상 칸만 느려 보였다(25일 무효 회). 칸마다 480건으로 늘려 한 번의 멈칫이 p95를 정하지 않게 한다. 둘 다 다시 재기 전에 정했고 기준(1.2배, 20%)은 그대로다"""
    buy, ai = logins(w, 0, 8), logins(w, BUYERS, BUYERS + AI_USERS); ss = skus(20, n + warm); assert len(ss) == n + warm, f'재고 20개 이상인 SKU가 {len(ss)}개뿐'; rounds = []; raw = []; arms = [('normal', {}), ('slow30', dict(ttft_ms=30000, sigma=0)), ('normal', {}), ('silent', dict(fault=dict(hang=1))), ('normal', {})]
    ai_on(w); [ask(c) for c in ai[:6]]; orders(buy, ss, 240); until(lambda: one(OPEN_AI) == 0, 60, 'AI 실행 닫힘')       # 처음 부르는 코드의 몫을 뺀다
    for i in range(1 if DEMO else 2):
        r = []
        for name, conf in arms:
            ai_on(w, **conf); b = checks.base(); said = together(AI_USERS, lambda j: ask(ai[j])) if conf else []; time.sleep(1); heat = orders(buy, ss[n:], warm); lock = lock_ms(); t0 = time.time(); os_, mb = during(lambda: orders(buy, ss, n)); t1 = time.time(); lock = lock_ms() - lock; still = one(OPEN_AI)
            until(lambda: one(OPEN_AI) == 0, 200, 'AI 실행 닫힘'); ran = [(x[0], x[1], float(x[2])) for x in sql(f"SELECT AI_RUN_STATUS_CD, COALESCE(FAILURE_REASON_CD,''), TIMESTAMPDIFF(MICROSECOND,STARTED_AT,ENDED_AT)/1000000 FROM SYS_AI_RUN WHERE AI_RUN_ID>{b['a']} AND STARTED_AT IS NOT NULL")]
            r.append(dict(arm=name, warmOk=sum(o.ok for o in heat), ok=sum(o.ok for o in os_), n=n, p95=p95([o.ms for o in os_ if o.ok]), median=statistics.median(o.ms for o in os_), perSec=round(n / (t1 - t0), 2), aiAccepted=sum(x[0] == 202 for x in said), aiRefused=sorted({f"{x[0]} {x[1].get('code')}" for x in said if x[0] != 202}), aiOpenAtEnd=still, aiAsExpected=not conf or ai_expected(name, ran), aiSeconds=[round(x[2], 1) for x in ran],
                          load1=round(os.getloadavg()[0], 1), swapOutMb=mb, rowLockMs=lock, waits=waits(w, t0, t1), bad=checks.bad(checks.run(b, w + '/pg.db')))); raw += [dict(round=i, **o.row()) | dict(arm=name) for o in os_]; print(r[-1], flush=True)
        rounds.append(r)
    cs = [c for r in rounds for c in compare([(x['arm'], x['p95'], x['swapOutMb']) for x in r])]; good = [c for c in cs if c['usable']]; down = [x for r in rounds for x in r if x['arm'] != 'normal']; print('비교', *cs, sep='\n  ')
    v = dict(orderSuccessPct=round(min(x['ok'] / x['n'] for x in down) * 100, 2), p95Ratio=max((c['ratio'] for c in good or cs)), validRounds=valid_rounds(cs), comparisons=len(good), droppedComparisons=len(cs) - len(good), unclosedRuns=one(OPEN_AI), doubleCost=max(sum(x['bad'].get(k, 0) for k in x['bad'] if k[:6] in ('AI C10', 'AI C11', 'AI C12')) for x in down),
             aiBusyDuringOrders=min(x['aiOpenAtEnd'] for x in down), aiUnexpected=sum(not x['aiAsExpected'] for x in down), brokenRules=max(len(x['bad']) for r in rounds for x in r), load1Max=max(x['load1'] for r in rounds for x in r), swapOutMb10s=max(x['swapOutMb'] for r in rounds for x in r))
    others = v['orderSuccessPct'] == 100 and v['unclosedRuns'] == 0 and v['aiUnexpected'] == 0 and v['brokenRules'] == 0 and v['aiBusyDuringOrders'] > 0      # 주문이 끝날 때까지 AI가 막혀 있었어야 뜻이 있다
    ok = judge_down(others, v['p95Ratio'], bool(good), v['validRounds'])
    return save(w, 'MODEL_DOWN', rounds, v, ok, '가짜 모델', f'칸마다 주문 {n}건(8명, 앞에 몸풀기 {warm}건), 정상-지연-정상-무응답-정상. {v["validRounds"]}회 유효' + (', 발표용 확정 아님' if v['validRounds'] < 2 else ''), raw)


def model_stage(w):
    """발표의 차례 그대로 한 줄로: 정상 답 → 모델을 멈춤 → 그 사이 주문과 결제 → 60초 뒤 스스로 닫힘 → 되살려 다시 답. 3회. 시간을 앞당기지 않는다.
    MODEL_DOWN과 달리 속도를 견주지 않고, 멈춘 뒤에 되살렸을 때 다시 답하는지까지 이어서 본다"""
    buy, ai = logins(w, 0, 1)[0], logins(w, BUYERS, BUYERS + 1)[0]; ss = skus(5, 5 * ROUNDS); rounds = []; raw = []; assert len(ss) == 5 * ROUNDS, '재고가 있는 SKU가 모자람'
    def once(name, conf, meanwhile=None):
        ai_on(w, **conf); last = one('SELECT COALESCE(MAX(AI_RUN_ID),0) FROM SYS_AI_RUN'); code = ask(ai)[0]; time.sleep(1); os_ = meanwhile() if meanwhile else []; still = one(OPEN_AI)      # 주문이 모두 끝난 때 AI가 아직 열려 있었나
        until(lambda: one(OPEN_AI) == 0, 200, 'AI 실행 닫힘'); r = sql(f"SELECT AI_RUN_STATUS_CD, COALESCE(FAILURE_REASON_CD,''), TIMESTAMPDIFF(MICROSECOND,STARTED_AT,ENDED_AT)/1000000 FROM SYS_AI_RUN WHERE AI_RUN_ID>{last}")
        assert len(r) == 1, f'이 물음의 AI 실행이 {len(r)}건'; return dict(step=name, accepted=code == 202, status=r[0][0], reason=r[0][1], sec=round(float(r[0][2]), 1), openWhenOrdersDone=still, orders=[int(o.ok) for o in os_]), os_
    once('warm', {})      # 처음 부르는 코드의 몫을 뺀다
    for i in range(ROUNDS):
        b = checks.base(); a, _ = once('normal', {}); d, os_ = once('silent', dict(fault=dict(hang=1)), lambda: [Order(buy, x).run() for x in ss[i * 5:i * 5 + 5]]); c, _ = once('again', {})
        rounds.append(dict(steps=[a, d, c], bad=checks.bad(checks.run(b, w + '/pg.db')))); raw += [dict(round=i, **o.row()) for o in os_]; print(rounds[-1], flush=True)
    st = lambda k: [r['steps'][k] for r in rounds]; down = st(1)
    v = dict(answeredBefore=sum(x['status'] == 'SUCCEEDED' for x in st(0)), orders=sum(len(x['orders']) for x in down), ordersOk=sum(sum(x['orders']) for x in down), aiOpenWhenOrdersDone=min(x['openWhenOrdersDone'] for x in down),
             aiClosedSecMin=min(x['sec'] for x in down), aiClosedSecMax=max(x['sec'] for x in down), aiTimedOut=sum(x['status'] != 'SUCCEEDED' for x in down), answeredAfter=sum(x['status'] == 'SUCCEEDED' for x in st(2)), brokenRules=max(len(r['bad']) for r in rounds))
    ok = v['answeredBefore'] == v['answeredAfter'] == v['aiTimedOut'] == ROUNDS and v['ordersOk'] == v['orders'] and v['aiOpenWhenOrdersDone'] == 1 and 55 <= v['aiClosedSecMin'] and v['aiClosedSecMax'] <= 70 and v['brokenRules'] == 0
    return save(w, 'MODEL_STAGE', rounds, v, ok, '가짜 모델', '정상 답, 멈춤, 그 사이 주문 5건, 60초 뒤 닫힘, 되살려 다시 답을 이어서. 가짜 결제사', raw)


def lock_ms(): return int(sql("SHOW GLOBAL STATUS LIKE 'Innodb_row_lock_time'")[0][1])


# 장애: (모델을 부른 횟수, 실행의 끝, 돈이 남는가). 계획서 F1의 5초, F2, F3의 끊김
ERRORS = {'429': (2, 'FAILED', False), '529': (2, 'FAILED', False), '500': (1, 'FAILED', True), 'cut': (2, 'FAILED', True), 'slow5': (1, 'SUCCEEDED', True)}


def error_ok(r):
    n, st, paid = ERRORS[r['fault']]
    return (r['calls'], r['status'], r['cost'] > 0) == (n, st, paid) and not r['bad'] and (r['fault'] != 'slow5' or 5 <= r['sec'] < 15)


def error_values(rounds): return {k + r['fault'].capitalize(): r[k] for r in rounds for k in ('calls', 'cost')}


def model_errors(w):
    """F2 429·529는 한 번만 다시 부르고 돈이 없음, 500은 다시 부르지 않고 상한 금액을 남김. F3 답 없이 끊기면 한 번 다시 부르고 상한 금액을 남김. F1 5초 늦으면 늦게 성공"""
    ai = logins(w, BUYERS, BUYERS + len(ERRORS)); rounds = []
    for i, code in enumerate(ERRORS):
        ai_on(w, **(dict(ttft_ms=5000, sigma=0) if code == 'slow5' else dict(fault={code: 1}))); b = checks.base(); assert ask(ai[i])[0] == 202; until(lambda: one(OPEN_AI) == 0, 60, 'AI 실행 닫힘')
        st, why, cost, sec = sql(f"SELECT AI_RUN_STATUS_CD, COALESCE(FAILURE_REASON_CD,''), ACTUAL_COST_AMT, TIMESTAMPDIFF(MICROSECOND,STARTED_AT,ENDED_AT)/1000000 FROM SYS_AI_RUN WHERE AI_RUN_ID>{b['a']}")[0]
        rounds.append(dict(fault=code, calls=tool(MODEL, '/_stats')['requests'], want=ERRORS[code], status=st, reason=why, cost=float(cost), sec=round(float(sec), 1), bad=checks.bad(checks.run(b, w + '/pg.db')))); print(rounds[-1], flush=True)
    return save(w, 'MODEL_ERRORS', rounds, error_values(rounds), all(map(error_ok, rounds)), '가짜 모델', '실행 한 건씩', [])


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
    xs = [p for p in points if t0 <= p['at'][:19] <= t1]; f = lambda k: [p[k] for p in xs if p.get(k) is not None]; a, w = f('dbActive'), f('dbWaiting')      # CPU는 여기서 읽지 않는다: 25일 전의 판은 틀린 값이다 (13번이 알림). probe.jsonl의 cpuMs(누적)를 쓴다
    return dict(samples=len(xs), dbActiveMax=max(a, default=None), dbActiveAvg=round(statistics.mean(a), 2) if a else None, dbWaitingMax=max(w, default=None))


PACE, BUYEACH, PERSKU = 80, 8, 15      # 1초에 시작하는 업무 수, 몇 번에 한 번 사나, SKU 하나를 많아야 몇 번 사나


def stock_for(sec):
    """이만큼 도는 동안 품절되지 않을 만큼의 SKU. 25일에 60종으로 8명이 쉬지 않고 사다가 1분 안에 바닥나 뒤의 주문이 모두 실패했다"""
    ss = skus(20, 1000); need = sec * PACE / BUYEACH / PERSKU; assert len(ss) >= need, f'살 수 있는 SKU {len(ss)}종으로는 {sec}초를 못 돌림({need:.0f}종 필요)'; return ss


def shoppers(buy, ss):
    """8명이 1초에 80번 목록, 상세, 금액 확인을 하고 여덟 번에 한 번 산다. 돌려주는 함수(끝낼 때, 기록)를 부르면 그때까지 돈다.
    시작 시각을 정해 둔 빠르기로 돌린다: 쉬지 않고 돌리면 맥북의 CPU가 다 차서, 재려는 부담이 아니라 CPU의 밀림을 재게 된다. 서버가 못 따라오면 늦게 시작하고 초당 업무 수가 80보다 작아진다"""
    items = [x['styleNo'] for x in Client().must('GET', '/api/products?size=40')['items']]; count = iter(range(10 ** 9)); lk = threading.Lock()
    def shopping(until_, log):
        begin = time.monotonic(); turn = iter(range(10 ** 9))
        def go(c):
            while True:
                with lk: at = begin + next(turn) / PACE
                if at >= until_: return
                time.sleep(max(0, at - time.monotonic()))
                if time.monotonic() >= until_: return
                with lk: i = next(count)
                buying = i % BUYEACH == 0; t = time.perf_counter(); ok = c.call('GET', '/api/products?size=40')[0] == 200 and c.call('GET', '/api/products/' + items[i % len(items)])[0] == 200; o = Order(c, ss[i // BUYEACH % len(ss)]); o.run() if buying else o.quote()
                good = ok and (o.ok if buying else o.steps[-1][1] == 200); log.append((buying, good, (time.perf_counter() - t) * 1000))
        with ThreadPoolExecutor(8) as ex: list(ex.map(go, buy))
    return shopping


def judge5(worst, noise):
    """늘어난 p95가 5% 이하인가. 같은 조건끼리의 흔들림이 5%를 넘으면 5%를 가릴 수 없다: 흔들림을 빼고도 넘으면 미달(False), 아니면 판정 불가(None). 재기 전에 정함"""
    return False if worst - noise > 5 else None if noise > 5 else worst <= 5


def spread(xs): return round((max(xs) / min(xs) - 1) * 100, 2)


def metrics_cost(w, sec=40):
    """지표 코드(13번)를 넣기 전과 뒤의 커밋. 같은 DB에 두 판의 서버를 번갈아 띄워 같은 일반 업무를 돌린다. 앞뒤-뒤앞-앞뒤-뒤앞 순서. 서버는 먼저 `chaos.sh sides <앞> <뒤>`로 만든다. 약 12분"""
    buy = logins(w, 0, 8); ss = stock_for(8 * (sec + 15)); pairs = []
    for i in range(1 if DEMO else 4):
        r = {}
        for side in (('before', 'after'), ('after', 'before'))[i % 2]:
            chaos('stop'); os.environ['CHAOS_SIDE'] = side
            try: chaos('start')
            finally: os.environ.pop('CHAOS_SIDE')
            st = Admin().call('GET', OPS + 'system?points=0')[0]; assert (st == 200) == (side == 'after'), (side, st, '판이 바뀌지 않음')
            shopping = shoppers(buy, ss); shopping(time.monotonic() + 15, []); b = checks.base(); log = []; _, mb = during(lambda: shopping(time.monotonic() + sec, log))
            r[side] = dict(swapOutMb=mb, done=len(log), failed=sum(not g for _, g, _ in log), browseP95=p95([m for buying, g, m in log if g and not buying]), orderP95=p95([m for buying, g, m in log if g and buying]), load1=round(os.getloadavg()[0], 1), bad=checks.bad(checks.run(b, w + '/pg.db'))); print(side, r[side], flush=True)
        pairs.append(r)
    calm, enough = steady(pairs); more = {k: [round((r['after'][k] / r['before'][k] - 1) * 100, 2) for r in calm] for k in ('browseP95', 'orderP95')}
    v = dict(browseP95Pct=max(more['browseP95']), orderP95Pct=max(more['orderP95']), browseP95PctMedian=statistics.median(more['browseP95']), orderP95PctMedian=statistics.median(more['orderP95']), droppedRounds=sum(r not in calm for r in pairs) if enough else len(pairs), swapOutMb10s=max(x['swapOutMb'] for r in pairs for x in r.values()), noisePct=max(spread([r['before'][k] for r in calm]) for k in more), failed=max(x['failed'] for r in pairs for x in r.values()), brokenRules=max(len(x['bad']) for r in pairs for x in r.values()))
    v['p95Pct'] = max(v['browseP95Pct'], v['orderP95Pct']); ok = judge5(v['p95Pct'], v['noisePct']) if enough else None
    return save(w, 'METRICS_COST', pairs, v, False if v['failed'] or v['brokenRules'] else ok, '가짜 모델', '지표 코드를 넣기 전 커밋과 뒤 커밋. ' + open(w + '/sides').read().strip(), [])


def ops_burden(w, sec=40):
    """관제 화면을 0개, 1개(AI), 5개(AI 3, 시스템, 무결성) 열어 둔 동안의 일반 업무. 8명이 1초에 80번 목록, 상세, 금액 확인을 하고 여덟 번에 한 번 산다. 순서를 바꿔 3회. 13번의 코드가 든 커밋에서만"""
    a = Admin(); st, d = a.call('GET', OPS + 'system?points=0'); assert st == 200, f'관제 주소가 없음 ({st}). 13번 코드가 든 커밋에서 돌린다'
    buy = logins(w, 0, 8); ss = stock_for(9 * sec + 10); rounds = []; ai_on(w); shopping = shoppers(buy, ss)
    shopping(time.monotonic() + 10, [])                                                       # 처음 부르는 코드의 몫을 뺀다
    for i in range(ROUNDS):
        r = {}; names = list(OPEN)
        for name in names[i % 3:] + names[:i % 3]:
            b = checks.base(); stop = threading.Event(); seen = []; log = []; th = watch(a.cookies, OPEN[name], stop, seen); t0 = time.strftime('%Y-%m-%dT%H:%M:%S'); s = time.monotonic(); _, mb = during(lambda: shopping(s + sec, log)); took = time.monotonic() - s; t1 = time.strftime('%Y-%m-%dT%H:%M:%S'); stop.set(); [t.join() for t in th]
            r[name] = dict(swapOutMb=mb, done=len(log), perSec=round(len(log) / took, 2), failed=sum(not g for _, g, _ in log), browseP95=p95([m for buying, g, m in log if g and not buying]), orderP95=p95([m for buying, g, m in log if g and buying]), opsCalls=len(seen), opsErrors=sum(x[1] != 200 for x in seen),
                           bad=checks.bad(checks.run(b, w + '/pg.db'))) | pool(a.must('GET', OPS + 'system?points=180')['points'], t0, t1); print(name, r[name])
        rounds.append(r)
    calm, enough = steady(rounds); more = lambda arm, k: round(max((r[arm][k] / r['none'][k] - 1) * 100 for r in calm), 2); seen_ = lambda arm, k: [r[arm][k] for r in calm if r[arm][k] is not None]; ARMS = (('None', 'none'), ('One', 'one'), ('Many', 'many'))
    v = {f'{k}{n}': more(arm, m) for n, arm in (('One', 'one'), ('Many', 'many')) for k, m in (('browseP95Pct', 'browseP95'), ('orderP95Pct', 'orderP95'))} | {f'perSecPct{n}': round(min((r[arm]['perSec'] / r['none']['perSec'] - 1) * 100 for r in calm), 2) for n, arm in (('One', 'one'), ('Many', 'many'))}
    v |= {f'{k}{n}': worst_(seen_(arm, m)) for n, arm in ARMS for k, m, worst_ in (('dbActive', 'dbActiveMax', max), ('dbWaiting', 'dbWaitingMax', max), ('perSec', 'perSec', min), ('browseP95Ms', 'browseP95', max), ('orderP95Ms', 'orderP95', max)) if seen_(arm, m)} | dict(failed=max(x['failed'] for r in rounds for x in r.values()), opsErrors=max(x['opsErrors'] for r in rounds for x in r.values()), brokenRules=max(len(x['bad']) for r in rounds for x in r.values()))
    v |= dict(p95Pct=max(v[k] for k in ('browseP95PctOne', 'browseP95PctMany', 'orderP95PctOne', 'orderP95PctMany')), droppedRounds=sum(r not in calm for r in rounds) if enough else len(rounds), noisePct=max(spread([r['none'][k] for r in calm]) for k in ('browseP95', 'orderP95')))
    clear = judge5(v['p95Pct'], v['noisePct']) if enough else None; wrong = v['failed'] or v['opsErrors'] or v['brokenRules'] or not all(x['samples'] >= 5 for r in rounds for x in r.values())
    ok = False if wrong else clear
    return save(w, 'OPS_BURDEN', rounds, v, ok, '가짜 모델', '관제 화면 0개와 견줌. 저장 공간 탭은 main에 없어 제외. 업무는 1초 80번으로 정한 빠르기라 부담은 p95로 봄. 지표 코드 자체의 부담은 따로', [])


def unsure(b): return one(f"SELECT COUNT(*) FROM PAY_PAYMENT WHERE PAYMENT_ID>{b['p']} AND PAYMENT_STATUS_CD IN ('AUTHENTICATED','UNKNOWN') AND APPROVAL_REQUESTED_AT IS NOT NULL")


INQUIRY_EVERY = 60


def settle(a, b):
    """결과를 모르는 결제를 앱의 조회 배치로 확정한다. 답을 못 받은 채 남은 결제는 정책(2분)이 지나야 조회한다. 정기 작업을 꺼 두었으므로 실제 간격(1분, application.yml pay-approval-inquiry)대로 손으로 부른다"""
    end = time.time() + 360
    while unsure(b) and time.time() < end: a.batch('PAY_APPROVAL_INQUIRY'); time.sleep(INQUIRY_EVERY if unsure(b) else 0)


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


def judge_flood(others, ratio, quiet, enough=True):
    """AI가 없을 때의 p95끼리 20% 넘게 다르면 1.2배를 가릴 수 없다. 흔들림의 규칙은 MODEL_DOWN과 같다 (재기 전에 정함)"""
    return False if not others else None if not enough or spread(quiet) > SAME * 100 else ratio <= 1.2


def ai_flood(w, n=320, warm=40):
    """F9 AI 요청을 자리(18개)가 빌 때마다 다시 채우며 주문. AI가 없을 때와 번갈아 3회. 하루 횟수 30을 넘지 않게 한 사람이 회마다 최대 8번.
    모든 칸은 바로 앞에 몸풀기 주문을 하고 그 시간은 버린다(MODEL_DOWN과 같은 까닭: AI가 끝나기를 기다린 뒤의 첫 요청이 느려 조용한 칸만 나빠 보인다)"""
    buy, ai = logins(w, 0, 8), logins(w, BUYERS, BUYERS + AI_USERS); ss = skus(20, n + warm); orders(buy, ss, 240); rounds = []; raw = []
    for i in range(3):
        r = {}
        for name in ('quiet', 'flood')[::1 if i % 2 == 0 else -1]:
            ai_on(w, ttft_ms=1500); b = checks.base(); stop = threading.Event()
            def keep(c):
                for _ in range(8):
                    if stop.is_set(): return
                    ask(c); stop.wait(1)
            th = [threading.Thread(target=keep, args=(c,)) for c in ai] if name == 'flood' else []; [t.start() for t in th]; time.sleep(1); orders(buy, ss[n:], warm); os_, mb = during(lambda: orders(buy, ss, n)); done = one(f"SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_ID>{b['a']} AND ENDED_AT IS NOT NULL"); busy = one(OPEN_AI); stop.set(); [t.join() for t in th]; until(lambda: one(OPEN_AI) == 0, 200, 'AI 실행 닫힘')
            r[name] = dict(swapOutMb=mb, ok=sum(o.ok for o in os_), n=n, p95=p95([o.ms for o in os_ if o.ok]), aiFinished=done, aiOpenAtEnd=busy, bad=checks.bad(checks.run(b, w + '/pg.db'))); raw += [dict(arm=name, round=i, **o.row()) for o in os_]; print(name, r[name])
        rounds.append(r)
    f = [r['flood'] for r in rounds]; calm, enough = steady(rounds); v = dict(orderSuccessPct=round(min(x['ok'] / x['n'] for x in f) * 100, 2), p95Ratio=round(max(r['flood']['p95'] / r['quiet']['p95'] for r in calm), 3), droppedRounds=sum(r not in calm for r in rounds) if enough else len(rounds), swapOutMb10s=max(x['swapOutMb'] for r in rounds for x in r.values()), aiFinished=min(x['aiFinished'] for x in f), aiBusyDuringOrders=min(x['aiOpenAtEnd'] for x in f), brokenRules=max(len(x['bad']) for r in rounds for x in r.values()))
    return save(w, 'AI_FLOOD', rounds, v, judge_flood(v['orderSuccessPct'] == 100 and v['brokenRules'] == 0 and v['aiBusyDuringOrders'] > 0, v['p95Ratio'], [r['quiet']['p95'] for r in calm], enough), '가짜 모델', 'AI 18명이 자리를 계속 채움. 비교는 AI 요청이 없을 때', raw)


def ai_rows(b): return {r[0]: r[1:] for r in sql(f"SELECT AI_RUN_ID, AI_RUN_STATUS_CD, COALESCE(FAILURE_REASON_CD,''), ACTUAL_COST_AMT, COALESCE(ENDED_AT,''), COALESCE(PARENT_AI_RUN_ID,'') FROM SYS_AI_RUN WHERE AI_RUN_ID>{b['a']}")}


def after_kill(before, now, calls):
    """끄기 직전과 닫힌 뒤의 AI 기록을 견준다 (5번과 맞춘 다섯 가지). calls = 답을 못 받은 채 끊긴 호출 [(실행, 비용)]. 돌려주는 것 = 어긋난 것의 이름과 수"""
    v = {'먼저 끝난 실행이 바뀜': sum(now.get(k) != r for k, r in before.items() if r[3]), '열려 있던 실행이 서버 중단으로 닫히지 않음': sum(now[k][:2] != ['FAILED', 'SERVER_STOPPED'] for k, r in before.items() if not r[3]),
         '답을 못 받은 호출의 비용이 없음': sum(float(c) <= 0 for _, c in calls)}
    return {k: n for k, n in v.items() if n}


def kill_and_wait(w, b):
    """kill -9 → 다시 켜기 → 열린 AI 실행이 모두 닫힐 때까지. 만료 시각은 건드리지 않는다(실제 시간)"""
    before = ai_rows(b); cut = [r[0] for r in sql(f"SELECT AI_MODEL_CALL_ID FROM SYS_AI_MODEL_CALL WHERE AI_RUN_ID>{b['a']} AND MODEL_CALL_STATUS_CD='REQUESTED'")]; tools = [r[0] for r in sql(f"SELECT AI_TOOL_CALL_ID FROM SYS_AI_TOOL_CALL WHERE AI_RUN_ID>{b['a']} AND TOOL_CALL_STATUS_CD='RUNNING'")]
    t0 = time.time(); chaos('kill'); calls = one('SELECT COUNT(*) FROM SYS_AI_MODEL_CALL'); db_proxy.ctl(dict(mode='pass')); before |= {k: r for k, r in ai_rows(b).items() if not r[3]}      # 읽은 뒤 끊기기까지 열린 것
    chaos('start'); up = time.time(); until(lambda: one(OPEN_AI) == 0, 480, 'AI 실행 닫힘'); t1 = time.time()
    cost = sql(f"SELECT AI_RUN_ID, COST_AMT FROM SYS_AI_MODEL_CALL WHERE AI_MODEL_CALL_ID IN ({','.join(cut)})") if cut else []
    return dict(callsInFlight=len(cut), toolsInFlight=len(tools), openRuns=sum(not r[3] for r in before.values()), openChildren=sum(not r[3] and r[4] != '' for r in before.values()), endedBefore=sum(r[3] != '' for r in before.values()), upSec=round(up - t0, 1), closedMin=round((t1 - t0) / 60, 2), modelCalledAgain=one('SELECT COUNT(*) FROM SYS_AI_MODEL_CALL') - calls, aiWrong=after_kill(before, ai_rows(b), cost),
                toolsLeft=one(f"SELECT COUNT(*) FROM SYS_AI_TOOL_CALL WHERE AI_TOOL_CALL_ID IN ({','.join(tools)}) AND TOOL_CALL_STATUS_CD='RUNNING'") if tools else 0)


def was_cut(o):
    """그 주문이 도는 중에 서버가 꺼졌나: 앞 단계는 답을 받았고 뒤 단계는 연결이 끊김. 꺼진 뒤에 시작해 처음부터 거절된 주문은 세지 않는다"""
    return len(o.steps) > 1 and 200 <= o.steps[0][1] < 300 and any(x[1] == 0 for x in o.steps)


def restart(w):
    """F6 AI 실행(부모·자식 포함), 주문, 결제 승인이 진행 중일 때 kill -9. 결제사는 승인했지만 우리는 답을 못 받은 결제를 회마다 하나 만든다. 회마다 6~7분.
    주문은 끄는 순간까지 이어지게 600건을 준비한다: 60건은 1초 안에 끝나 끄는 순간에 도는 주문이 없었을 것이다(25일 아침에 잰 1초 72건으로 셈, 돌리기 전에 고침)"""
    ss = skus(20, 640); rounds = []; style = open(w + '/ad_style').read()
    for i in range(ROUNDS):
        buy, ai = logins(w, 0, 8), logins(w, BUYERS, BUYERS + 6); md = Admin('md.kim'); ai_on(w); b = checks.base(); assert ask(ai[5])[0] == 202; until(lambda: one(OPEN_AI) == 0, 60, '먼저 끝난 실행')
        ai_on(w, fault=dict(hang=1)); md.must('POST', '/api/admin/ai/runs', dict(agentCd='AD_LABEL_REVIEW', question='점검해 주세요', context=dict(screenCd='STYLE_DETAIL', targetNo=style)), Idempotency_Key=uuid.uuid4().hex); [ask(c) for c in ai[:4]]
        until(lambda: one(f"SELECT COUNT(*) FROM SYS_AI_MODEL_CALL m JOIN SYS_AI_RUN r ON r.AI_RUN_ID=m.AI_RUN_ID WHERE m.MODEL_CALL_STATUS_CD='REQUESTED' AND r.PARENT_AI_RUN_ID IS NOT NULL") >= 2, 20, '자식 둘 이상이 모델 호출 중')
        o = Order(logins(w, 10 + i, 11 + i)[0], ss[-1 - i]); assert o.quote() and o.create() and o.start(); tool(PG, '/_fault', dict(mode='silent_after')); t = threading.Thread(target=o.confirm); t.start(); until(lambda: o.pay_no in checks.ledger(w + '/pg.db'), 10, '결제사 승인')
        out = []; th = threading.Thread(target=lambda: out.extend(orders(buy, ss[:600], 600))); th.start(); time.sleep(1.5); k = kill_and_wait(w, b); th.join(); t.join()
        a = Admin(); settle(a, b); st = sql(f"SELECT PAYMENT_STATUS_CD, RESULT_CONFIRM_ROUTE_CD FROM PAY_PAYMENT WHERE PAYMENT_NO='{o.pay_no}'")[0]
        rounds.append(k | dict(cutOrders=sum(map(was_cut, out)), ordersBefore=sum(x.ok for x in out), silentPayment=st, bad=checks.bad(checks.run(b, w + '/pg.db')))); print(rounds[-1], flush=True)
    v = dict(kills=len(rounds), closedWithinMin=max(r['closedMin'] for r in rounds), openCommitments=worst(rounds, '확보 상태가 주문 상태와 안 맞음', '예약·할당이 확보 합계와 다른 재고 (늘어난 수)'), duplicatePayments=worst(rounds, '승인 2건인 주문', '한 주문에서 돈이 두 번 나감'),
             missingReservations=max(r['aiWrong'].get('답을 못 받은 호출의 비용이 없음', 0) for r in rounds), aiWrong=max(len(r['aiWrong']) for r in rounds), brokenRules=max(len(r['bad']) for r in rounds), modelCalledAgain=max(r['modelCalledAgain'] for r in rounds), callsInFlight=min(r['callsInFlight'] for r in rounds))
    if not v['callsInFlight'] or not all(r['openChildren'] and r['endedBefore'] and r['cutOrders'] for r in rounds): print(rounds); return void(w, 'RESTART', '끈 순간에 모델 호출, 자식 실행, 주문이 진행 중이 아니었음')
    ok = v['closedWithinMin'] <= 7 and not any(v[k] for k in ('openCommitments', 'duplicatePayments', 'missingReservations', 'aiWrong', 'brokenRules', 'modelCalledAgain')) and all(r['silentPayment'][0] == 'APPROVED' for r in rounds)
    return save(w, 'RESTART', rounds, v, ok, '가짜 모델', '실제 시간. 닫힌 시간은 서버를 끈 때부터 (기준 7분, 1번이 24일에 확정)', [])


def restart_tool(w):
    """도구가 DB를 조회하는 중에 kill -9 한 번 (5번의 부탁). 중계가 DB의 답을 1초씩 늦춰 짧은 조회를 길게 만들고, 도구 행이 RUNNING인 것을 중계를 거치지 않는 연결로 본 뒤 끈다. 약 8분"""
    c = logins(w, BUYERS, BUYERS + 1)[0]; ai_on(w, ttft_ms=3000, sigma=0, calls=2, tools=1); b = checks.base(); assert ask(c)[0] == 202
    until(lambda: one(f"SELECT COUNT(*) FROM SYS_AI_MODEL_CALL WHERE AI_RUN_ID>{b['a']} AND MODEL_CALL_STATUS_CD='REQUESTED'") == 1, 10, '첫 모델 호출'); db_proxy.ctl(dict(mode='slow', ms=1000, for_s=120))
    end = time.time() + 90
    while not one(f"SELECT COUNT(*) FROM SYS_AI_TOOL_CALL WHERE AI_RUN_ID>{b['a']} AND TOOL_CALL_STATUS_CD='RUNNING'") and time.time() < end: time.sleep(.1)
    k = kill_and_wait(w, b); r = k | dict(bad=checks.bad(checks.run(b, w + '/pg.db'))); print(r, flush=True)
    if not k['toolsInFlight']: return void(w, 'RESTART_TOOL', '끈 순간에 도구가 조회 중이 아니었음')
    v = dict(kills=1, toolsInFlight=k['toolsInFlight'], toolsLeft=k['toolsLeft'], closedWithinMin=k['closedMin'], aiWrong=len(k['aiWrong']), modelCalledAgain=k['modelCalledAgain'], brokenRules=len(r['bad']))
    return save(w, 'RESTART_TOOL', [r], v, v['closedWithinMin'] <= 7 and not any(v[x] for x in ('toolsLeft', 'aiWrong', 'modelCalledAgain', 'brokenRules')), '가짜 모델', '실제 시간, 한 번', [])


def cancel_many(w, n=100):
    """STB-113 주문 취소 n건이 같은 순간에 온다. ① 결제사가 바로 답함 ② 결제사가 취소하고도 답하지 않음(앱은 10초에 포기). 그동안 다른 고객이 사고 구경한다.
    기준(재기 전에 정함): 취소는 모두 200, ①은 5초, ②는 15초 안. 다른 고객의 업무는 ①과 ② 모두 전부 되고 요청마다 5초 안. 배치 뒤 취소 주문마다 환불 완료 1건, 결제사 취소 1번, 금액 같음, 재고가 돌아옴, 끝난 뒤 쓰는 연결 0"""
    a = Admin(); buy = logins(w, 0, BUYERS); other = logins(w, BUYERS, BUYERS + AI_USERS); ss = skus(20); rounds = []; raw = []
    for mode, limit in (('fast', 5000), ('silent', 15000)):
        b = checks.base(); mine = [o for o in orders(buy, ss, n) if o.ok]; assert len(mine) == n, f'준비한 결제 {len(mine)}건'
        if mode == 'silent': tool(PG, '/_fault', dict(op='cancel', mode='silent_after', times=n))
        beg = time.time(); side = []; lk = threading.Lock()
        def shop_on(c):
            for i in range(4):
                time.sleep(.3); st = time.perf_counter(); r = c.call('GET', '/api/products?size=40')[0]; look = ['look', r, None, round((time.perf_counter() - st) * 1000, 1)]; o = Order(c, ss[-1 - i]).run()
                with lk: side.extend([look] + o.steps)
        th = [threading.Thread(target=shop_on, args=(c,)) for c in other]; [t.start() for t in th]
        def cancel(i): c = Client(mine[i].c.token); t = time.perf_counter(); st, d = c.call('POST', f'/api/members/orders/{mine[i].no}/cancel'); return st, d.get('code'), round((time.perf_counter() - t) * 1000, 1)
        got = together(n, cancel); [t.join() for t in th]; wait = waits(w, beg, time.time()); tool(PG, '/_fault', {})
        nos = ','.join(f"'{o.no}'" for o in mine); done = f"SELECT COUNT(*) FROM ORD_ORDER o JOIN PAY_REFUND_REQUEST r ON r.ORDER_ID=o.ORDER_ID AND r.REFUND_REQUEST_STATUS_CD='COMPLETED' WHERE o.ORDER_NO IN ({nos}) AND o.ORDER_STATUS_CD='ALL_CANCELED'"
        at_once = one(done); end = time.time() + 420
        while one(done) < n and time.time() < end: a.batch('PAY_CANCEL_INQUIRY'); a.batch('PAY_REFUND_PROCESS'); time.sleep(20 if one(done) < n else 0)
        led = checks.ledger(w + '/pg.db'); db = sqlite3.connect(w + '/pg.db'); k = {o.pay_no for o in mine}; per = {x: 0 for x in k}
        for (no,) in db.execute('SELECT cancel_no FROM cancel'):
            if no[:18] in per: per[no[:18]] += 1
        db.close(); time.sleep(1); last = json.loads([l for l in open(w + '/probe.jsonl') if l.endswith('}\n')][-1])
        r = dict(mode=mode, limitMs=limit, canceled=one(f"SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_NO IN ({nos}) AND ORDER_STATUS_CD='ALL_CANCELED'"), ok=sum(x[0] == 200 for x in got), codes=sorted({str(x[:2]) for x in got if x[0] != 200}), cancelMs=max(x[2] for x in got), refundedAtOnce=at_once, refunded=one(done),
                 notOnceAtPg=sum(v != 1 for v in per.values()), moneyLeftAtPg=sum(left != 0 for x in k for _, left in led.get(x, [])), others=len(side), othersFailed=sum(not 200 <= x[1] < 300 for x in side), otherCodes=sorted({f'{x[0]} {x[1]} {x[2]}' for x in side if not 200 <= x[1] < 300}), othersMs=max(x[3] for x in side), othersP95Ms=p95([x[3] for x in side]), waits=wait, activeAtEnd=last['dbActive'], bad=checks.bad(checks.run(b, w + '/pg.db')))
        rounds.append(r); raw += [dict(mode=mode, cancel=x) for x in got] + [dict(mode=mode, other=x) for x in side]; print(r, flush=True)
    f, s = rounds; v = dict(cancels=n, cancelFailed=max(n - r['ok'] for r in rounds), cancelSlowestMs=f['cancelMs'], cancelSlowestSilentMs=s['cancelMs'], othersFailed=max(r['othersFailed'] for r in rounds), othersSlowestMs=max(r['othersMs'] for r in rounds), refundsMissing=max(r['canceled'] - r['refunded'] for r in rounds), notOnceAtPg=max(r['notOnceAtPg'] for r in rounds), moneyLeftAtPg=max(r['moneyLeftAtPg'] for r in rounds), leakedConnections=max(r['activeAtEnd'] for r in rounds), brokenRules=max(len(r['bad']) for r in rounds))
    ok = not any(v[k] for k in ('cancelFailed', 'othersFailed', 'refundsMissing', 'notOnceAtPg', 'moneyLeftAtPg', 'leakedConnections', 'brokenRules')) and v['othersSlowestMs'] < 5000 and all(r['cancelMs'] < r['limitMs'] for r in rounds)
    return save(w, 'CANCEL_MANY', rounds, v, ok, '없음', f'취소 {n}건 동시, 결제사가 바로 답할 때와 답하지 않을 때 한 번씩', raw)


ALL = dict(prepare=prepare, RACE=race, DUPLICATE=duplicate, MODEL_DOWN=model_down, MODEL_STAGE=model_stage, MODEL_ERRORS=model_errors, RESTART=restart, PG_SILENT=pg_silent, DB_CUT=db_cut, AI_FLOOD=ai_flood, OPS_BURDEN=ops_burden, RESTART_TOOL=restart_tool, METRICS_COST=metrics_cost, CANCEL_MANY=cancel_many)
if __name__ == '__main__' and sys.argv[1] == 'note': LAST.update(why=sys.argv[4]); record(sys.argv[2], sys.argv[3], 0, 1); sys.exit()      # 시나리오가 시작되기 전에 멈춘 회
if __name__ == '__main__': c = main(sys.argv[1], sys.argv[2]); sys.stdout.flush(); os._exit(c)      # 중단된 때 남은 요청 스레드를 기다리지 않는다
