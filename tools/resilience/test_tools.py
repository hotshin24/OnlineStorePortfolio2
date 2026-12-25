"""장애 도구의 자체 시험. Docker, 실제 DB, 실제 모델, 결제사 없음: python3 -B test_tools.py"""
import ast, asyncio, contextlib, glob, io, http.client, json, os, re, signal, socket, subprocess, sys, tempfile, threading, time, unittest, unittest.mock
import checks, db_proxy, fake_model, fake_pg, report, scenarios, shop
from concurrent.futures import ThreadPoolExecutor
HERE = os.path.dirname(os.path.abspath(__file__))


def post(port, path, body, timeout=3):
    c = http.client.HTTPConnection('127.0.0.1', port, timeout=timeout)
    try: c.request('POST', path, json.dumps(body), {'Content-Type': 'application/json'}); r = c.getresponse(); return r.status, json.loads(r.read())
    finally: c.close()


class Pg(unittest.TestCase):
    def setUp(s):
        s.dir = tempfile.TemporaryDirectory(); s.f = s.dir.name + '/pg.db'; s.h = fake_pg.serve(s.f, 0); s.p = s.h.server_address[1]; threading.Thread(target=s.h.serve_forever, daemon=True).start()

    def tearDown(s): s.h.shutdown(); s.h.server_close(); s.h.ledger.db.close(); s.dir.cleanup()

    def test_silent_after_is_recorded(s):
        post(s.p, '/_fault', dict(mode='silent_after'))
        with s.assertRaises(TimeoutError): post(s.p, '/confirm', dict(paymentKey='k', orderId='o', amount=100), .5)
        s.assertEqual(200, post(s.p, '/inquire', dict(orderId='o'))[0]); s.assertEqual(200, post(s.p, '/confirm', dict(paymentKey='k2', orderId='o2', amount=1))[0])

    def test_silent_before_is_not_recorded(s):
        post(s.p, '/_fault', dict(mode='silent_before'))
        with s.assertRaises(TimeoutError): post(s.p, '/confirm', dict(paymentKey='k', orderId='o', amount=100), .5)
        s.assertEqual(404, post(s.p, '/inquire', dict(paymentKey='k'))[0])

    def test_cancel_once_and_never_over(s):
        post(s.p, '/confirm', dict(paymentKey='k', orderId='o', amount=100)); c = dict(paymentKey='k', cancelNo='c1', amount=60)
        with ThreadPoolExecutor(20) as ex: s.assertEqual({200}, {r[0] for r in ex.map(lambda _: post(s.p, '/cancel', c), range(20))})
        s.assertEqual(40, post(s.p, '/inquire', dict(paymentKey='k'))[1]['balance']); s.assertEqual(400, post(s.p, '/cancel', dict(paymentKey='k', cancelNo='c2', amount=41))[0])

    def test_survives_kill(s):
        f = s.dir.name + '/kill.db'; port = s.h.server_address[1] + 1; run = lambda: subprocess.Popen([sys.executable, '-B', HERE + '/fake_pg.py', f, str(port)])
        def up():
            for _ in range(50):
                try: return post(port, '/inquire', dict(paymentKey='k'))[0]
                except OSError: time.sleep(.1)
            s.fail('켜지지 않음')
        a = run(); up(); post(port, '/confirm', dict(paymentKey='k', orderId='o', amount=7)); a.send_signal(signal.SIGKILL); a.wait()
        b = run()
        try: s.assertEqual(200, up())
        finally: b.kill(); b.wait()


class Proxy(unittest.TestCase):
    def go(s, body):
        async def main():
            async def echo(r, w):
                while b := await r.read(100): w.write(b); await w.drain()
                w.close()
            db = await asyncio.start_server(echo, '127.0.0.1', 0); p = await db_proxy.Proxy(0, db.sockets[0].getsockname()[1]).start(); port = p.server.sockets[0].getsockname()[1]
            try: await body(p, lambda: asyncio.open_connection('127.0.0.1', port))
            finally: p.set('cut'); p.server.close(); db.close()
        asyncio.run(main())

    @staticmethod
    async def ask(c, t=1): c[1].write(b'x'); return await asyncio.wait_for(c[0].read(1), t)

    def test_cut_then_back(s):
        async def b(p, conn):
            c = await conn(); s.assertEqual(b'x', await s.ask(c)); p.set('cut', .3)
            with s.assertRaises((ConnectionError, AssertionError)): s.assertEqual(b'x', await s.ask(c))
            await asyncio.sleep(.4); s.assertEqual(b'x', await s.ask(await conn())); s.assertEqual(1, p.stats['cut'])
        s.go(b)

    def test_hang_keeps_connection_and_data(s):
        async def b(p, conn):
            c = await conn(); await s.ask(c); p.set('hang', .5)
            with s.assertRaises(TimeoutError): await s.ask(c, .2)
            s.assertEqual(b'x', await asyncio.wait_for(c[0].read(1), 1))
        s.go(b)

    def test_slow(s):
        async def b(p, conn):
            c = await conn(); await s.ask(c); p.set('slow', ms=200); t = time.perf_counter(); await s.ask(c); s.assertGreaterEqual(time.perf_counter() - t, .19)
        s.go(b)

    def test_refuses_other_db(s):
        for port in ('3306', '3320', '3332'):
            r = subprocess.run([sys.executable, '-B', HERE + '/db_proxy.py', '33999', port], capture_output=True, text=True, timeout=10); s.assertNotEqual(0, r.returncode); s.assertIn('넣지 않는다', r.stderr)


class Model(unittest.TestCase):
    def test_request_numbers_never_repeat(s):
        h = fake_model.serve(0); threading.Thread(target=h.serve_forever, daemon=True).start(); p = h.server_address[1]; post(p, '/_config', dict(ttft_ms=1, out=1)); ids = []
        for _ in range(3): post(p, '/_reset', {}); ids.append(post(p, '/v1/messages', dict(messages=[]))[1]['id'])
        h.shutdown(); h.server_close(); s.assertEqual(3, len(set(ids)))

    def test_cut_gives_no_answer(s):
        h = fake_model.serve(0); threading.Thread(target=h.serve_forever, daemon=True).start(); p = h.server_address[1]; post(p, '/_config', dict(fault=dict(cut=1)))
        try:
            with s.assertRaises((http.client.RemoteDisconnected, ConnectionError)): post(p, '/v1/messages', dict(messages=[]))
        finally: h.shutdown(); h.server_close()

    def test_answer_shape(s): s.assertEqual({'text', 'tables', 'links', 'checkPoints', 'drafts', 'products', 'sources'}, set(json.loads(fake_model.ANSWER)))


class Checks(unittest.TestCase):
    """결제사 장부와 우리 기록이 어긋난 경우를 하나씩 만들어 그 규칙만 잡는지"""
    P = ['n1', '10', 'APPROVED', 'k1', 'N']

    def hit(s, led, pays): return {k for k, v in checks.compare_pg(led, pays).items() if v}

    def test_same(s): s.assertEqual(set(), s.hit(dict(n1=[['k1', 100]]), [s.P]))

    def test_unknown_to_us(s): s.assertEqual({'결제사는 승인했는데 우리는 승인 아님'}, s.hit(dict(n1=[['k1', 100]]), [['n1', '10', 'UNKNOWN', 'k1', 'N']]))

    def test_unknown_to_pg(s): s.assertEqual({'우리는 승인인데 결제사에 없음'}, s.hit({}, [s.P]))

    def test_paid_twice(s): s.assertEqual({'한 주문에서 돈이 두 번 나감'}, s.hit(dict(n1=[['k1', 100]], n2=[['k2', 100]]), [s.P, ['n2', '10', 'APPROVED', 'k2', 'Y']]))

    def test_second_was_canceled(s): s.assertEqual(set(), s.hit(dict(n1=[['k1', 100]], n2=[['k2', 0]]), [s.P, ['n2', '10', 'APPROVED', 'k2', 'Y']]))

    def test_earlier_payments_are_known(s):
        led = dict(n1=[['k1', 100]], n2=[['k2', 100]]); pays = [['demo', 1, 'APPROVED', 'x', 'N'], ['n1', 2, 'APPROVED', 'k1', 'N'], ['n2', 3, 'APPROVED', 'k2', 'N']]
        s.assertFalse(any(checks.compare_pg(led, pays, {'n2'}).values())); s.assertEqual(1, checks.compare_pg(led | dict(n9=[['k9', 1]]), pays, {'n2'})['결제사에만 있는 결제번호']); s.assertEqual(1, checks.compare_pg(dict(n1=led['n1']), pays, {'n2'})['우리는 승인인데 결제사에 없음'])

    def test_order_lost(s): s.assertEqual({'결제사에만 있는 결제번호'}, s.hit(dict(n9=[['k9', 100]]), []))


class Names(unittest.TestCase):
    def test_sql_names_exist(s):
        """도구에 적은 표·칸·코드 이름이 마이그레이션이나 백엔드에 있는지. DB를 켜기 전에 오타를 잡는다"""
        root = os.path.dirname(os.path.dirname(HERE)); known = set(); word = re.compile(r'[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+')
        for f in glob.glob(root + '/db/migration/*.sql') + glob.glob(root + '/backend/src/main/java/**/*.java', recursive=True): known |= set(word.findall(open(f, encoding='utf-8').read()))
        ours = {'ROOT_ID', 'RUN_COST', 'ALL_ENDED', 'CALL_COST', 'RULE_NM', 'USAGE_VERIFIED_YN', 'UTC_DT', 'MODEL_NM', 'CALL_CNT', 'MYSQL_PWD', 'AI_USERS', 'OPEN_AI', 'CANCEL_MANY', 'MODEL_DOWN', 'MODEL_ERRORS', 'GROUP_CONCAT', 'X_CSRF_T', 'CHAOS_DEMO', 'CHAOS_WHERE', 'CONVERT_TZ', 'PG_SILENT', 'DB_CUT', 'AI_FLOOD', 'OPS_BURDEN', 'RESTART_TOOL', 'METRICS_COST', 'CHAOS_SIDE', 'INQUIRY_EVERY', 'CHAOS_RECORD', 'AI_TOOL_CALL_ID', 'AI_MODEL_CALL_ID'}
        for f in ('checks.py', 'shop.py', 'scenarios.py', 'ai_rules.sql'): s.assertEqual(set(), set(word.findall(open(HERE + '/' + f, encoding='utf-8').read())) - known - ours, f)


class Shop(unittest.TestCase):
    """주문 한 건의 흐름을 흉내 낸 서버로 본다. 재고 1개를 서버가 잠금으로 지킬 때와 지키지 않을 때를 도구가 구별하는지"""
    def serve(s, safe):
        from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
        st = dict(stock=1); lk = threading.Lock()
        class A(BaseHTTPRequestHandler):
            protocol_version = 'HTTP/1.1'
            def log_message(self, *a): pass
            def do_POST(self):
                self.rfile.read(int(self.headers.get('Content-Length') or 0)); p = self.path; code, o = 200, dict(paymentAmt=1, appliedTermsVer='v', paymentNo='p', requestAmt=1, paymentStatusCd='APPROVED', orderNo='o')
                if p.endswith('/orders'):
                    if safe:
                        with lk: ok = st['stock'] > 0; st['stock'] -= ok
                    else: ok = st['stock'] > 0; time.sleep(.2); st['stock'] -= ok
                    if not ok: code, o = 409, dict(code='OUT_OF_STOCK')
                b = json.dumps(o).encode(); self.send_response(code); self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)
        ThreadingHTTPServer.request_queue_size = 128; h = ThreadingHTTPServer(('127.0.0.1', 0), A); h.daemon_threads = True; threading.Thread(target=h.serve_forever, daemon=True).start(); return h

    def sold(s, safe):
        h = s.serve(safe); old, shop.API = shop.API, h.server_address[1]
        try:
            os_ = [shop.Order(shop.Client('t'), 1) for _ in range(50)]; [o.quote() for o in os_]; scenarios.together(50, lambda i: os_[i].create()); [o.start() and o.confirm() for o in os_ if o.no]; return sum(o.ok for o in os_)
        finally: shop.API = old; h.shutdown(); h.server_close()

    def test_one_left(s): s.assertEqual(1, s.sold(True))

    def test_catches_oversell(s): s.assertGreater(s.sold(False), 1)

    def test_server_down_is_a_result(s):
        old, shop.API = shop.API, 1
        try: o = shop.Order(shop.Client(), 1).run(); s.assertFalse(o.ok); s.assertEqual([['quote', 0]], [x[:2] for x in o.steps])
        finally: shop.API = old

    def test_idle_connection_is_reopened(s):
        """서버가 쉬는 연결을 끊은 뒤의 첫 요청이 실패로 세어지지 않아야 한다"""
        h = s.serve(True); h.RequestHandlerClass.timeout = .5; old, shop.API = shop.API, h.server_address[1]
        try: c = shop.Client('t'); s.assertEqual(200, c.call('POST', '/x', {})[0]); time.sleep(.8); c.used -= 10; s.assertEqual(200, c.call('POST', '/x', {})[0])
        finally: shop.API = old; h.shutdown(); h.server_close()

    def test_orders_all_done(s):
        h = s.serve(True); old, shop.API = shop.API, h.server_address[1]
        try: s.assertEqual(40, len(scenarios.orders([shop.Client('t') for _ in range(8)], [1, 2], 40)))
        finally: shop.API = old; h.shutdown(); h.server_close()


class Judge(unittest.TestCase):
    def test_compare(s):
        c = scenarios.compare([('normal', 100, 0), ('slow30', 130, 0), ('normal', 100, 49), ('silent', 100, 0), ('normal', 200, 0)]); s.assertEqual([('slow30', 1.3, True), ('silent', .667, False)], [(x['arm'], x['ratio'], x['usable']) for x in c])

    def test_compare_drops_memory_pressure(s):
        for i in range(3):
            q = [['normal', 100, 0], ['slow30', 130, 0], ['normal', 100, 0]]; q[i][2] = 50; s.assertFalse(scenarios.compare(q)[0]['usable'], i)

    def test_steady(s):
        r = lambda *m: {str(i): dict(swapOutMb=x) for i, x in enumerate(m)}; a, b, c = r(0, 3), r(0, 50), r(49, 0)
        s.assertEqual([([a, c], True), ([a], False), ([b, b], False), ([a], True)], [scenarios.steady(x) for x in ([a, b, c], [a, b], [b, b], [a])]); s.assertIsNone(scenarios.judge_flood(True, 1.0, [100, 100], False)); s.assertFalse(scenarios.judge_flood(False, 1.0, [100, 100], False))

    def test_worst_push(s):
        s.assertEqual([0, 0, 30, 60], [shop.worst_push(x) for x in ([], [(0, 5)], [(0, 0), (8, 30), (20, 40)], [(0, 0), (11, 100 - 60), (12, 100)])]); r, mb = shop.during(lambda: 7); s.assertEqual(7, r); s.assertGreaterEqual(mb, 0)

    def test_result_row(s):
        """13번 관제 API가 읽는 칸. 하나라도 없으면 그 줄이 버려진다"""
        with tempfile.TemporaryDirectory() as d, unittest.mock.patch.multiple(scenarios, RESULT=d + '/r.jsonl', DEMO=False), contextlib.redirect_stdout(io.StringIO()):
            open(d + '/commit', 'w').write('abcdef12'); [scenarios.save(d, 'RACE', [{}], dict(x=1), ok, '없음', '', []) for ok in (True, False, None)]; rs = [json.loads(x) for x in open(d + '/r.jsonl')]; r = rs[0]
        s.assertEqual({'block', 'result', 'commit', 'at', 'env', 'model', 'accelerated', 'runs', 'values', 'evidence', 'note'}, set(r)); s.assertIs(False, r['accelerated']); s.assertEqual(['PASS', 'FAIL', 'UNDECIDED'], [x['result'] for x in rs])

    def test_inquiry_runs_at_the_real_interval(s):
        """앱의 실제 간격이 바뀌면 여기서 알게 된다"""
        s.assertIn(f'pay-approval-inquiry: PT{scenarios.INQUIRY_EVERY // 60}M', open(HERE + '/../../backend/src/main/resources/application.yml', encoding='utf-8').read())

    def test_valid_rounds(s):
        t, f = dict(usable=True), dict(usable=False); s.assertEqual([2, 1, 0], [scenarios.valid_rounds(x) for x in ([t, t, t, t], [t, t, f, t], [t, f, f, t])])

    def test_error_ok(s):
        g = dict(fault='cut', calls=2, status='FAILED', cost=.1, sec=1, bad={}); f = scenarios.error_ok; s.assertTrue(f(g)); s.assertFalse(f(g | dict(calls=3))); s.assertFalse(f(g | dict(cost=0))); s.assertFalse(f(g | dict(bad={'x': 1})))
        q = dict(fault='slow5', calls=1, status='SUCCEEDED', cost=.1, sec=5.2, bad={}); s.assertTrue(f(q)); s.assertFalse(f(q | dict(sec=.9)))

    def test_one_valid_round_is_not_a_pass(s): s.assertEqual([True, None, False, None, False], [scenarios.judge_down(*x) for x in ((True, 1.1, True, 2), (True, 1.1, True, 1), (True, 1.3, True, 1), (True, 1.3, False, 0), (False, 1.0, True, 2))])

    def test_judge_flood(s): s.assertEqual([True, False, None, False], [scenarios.judge_flood(*x) for x in ((True, 1.1, [100, 110]), (True, 1.3, [100, 110]), (True, 1.3, [100, 150]), (False, 1.0, [100, 150]))])

    def test_judge5(s): s.assertEqual([True, False, None, None, False], [scenarios.judge5(*x) for x in ((4, 3), (9, 3), (4, 8), (9, 8), (30, 8))]); s.assertEqual(25, scenarios.spread([100, 125, 110]))

    def test_values_fit_the_ops_api(s):
        """값 이름에 밑줄 하나만 있어도 13번 쪽에서 그 줄 전체가 버려진다. 시험을 돌리기 전에 안다"""
        f = scenarios.bad_values; s.assertEqual([], f(dict(a=1, b=1.5, c=True))); s.assertEqual(['31개'], f({f'k{i}': 1 for i in range(31)})); s.assertEqual(['a_b', 'c', 'd'], f(dict(a_b=1, c=None, d=float('nan'))))
        s.assertEqual([], f(scenarios.error_values([dict(fault=k, calls=1, cost=0.) for k in scenarios.ERRORS]))); n = 0
        for x in ast.walk(ast.parse(open(scenarios.__file__, encoding='utf-8').read())):
            if isinstance(x, (ast.Assign, ast.AugAssign)) and getattr(x.targets[0] if isinstance(x, ast.Assign) else x.target, 'id', '') == 'v':
                ks = [k.arg for c in ast.walk(x.value) if isinstance(c, ast.Call) and getattr(c.func, 'id', '') == 'dict' for k in c.keywords if k.arg]; n += len(ks); s.assertEqual([], f(dict.fromkeys(ks, 1)), ks)
        s.assertGreater(n, 40)

    def test_every_round_is_recorded(s):
        """통과, 실패, 판정 불가, 무효, 중단이 모두 회차와 까닭과 함께 남는다. 결과 파일에는 앞의 셋만"""
        def boom(w): raise AssertionError('8499가 답하지 않음')
        out = lambda ok: lambda w: scenarios.save(w, 'RACE', [{}], dict(x=1), ok, '없음', '', [])
        with tempfile.TemporaryDirectory() as d, unittest.mock.patch.multiple(scenarios, RESULT=d + '/r.jsonl', RECORD=d + '/all.jsonl', DEMO=False), contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            open(d + '/commit', 'w').write('abcdef12'); old = signal.getsignal(signal.SIGTERM); codes = []
            for f in (out(True), out(False), out(None), lambda w: scenarios.void(w, 'RACE', '끈 순간에 도는 것이 없음'), boom):
                with unittest.mock.patch.dict(scenarios.ALL, RACE=f): codes.append(scenarios.main('RACE', d))
            signal.signal(signal.SIGTERM, old); a = [json.loads(x) for x in open(d + '/all.jsonl')]; n = len(open(d + '/r.jsonl').readlines())
        s.assertEqual([0, 1, 2, 2, 1], codes); s.assertEqual(['PASS', 'FAIL', 'UNDECIDED', 'VOID', 'VOID'], [x['verdict'] for x in a]); s.assertEqual([1, 2, 3, 4, 5], [x['no'] for x in a]); s.assertEqual(3, n)
        s.assertIn('끈 순간', a[3]['why']); s.assertIn('AssertionError 8499', a[4]['why']); s.assertTrue(all(x['commit'] and x['command'] for x in a))

    def test_stopped_from_outside_is_recorded(s):
        with tempfile.TemporaryDirectory() as d:
            code = "import sys,time;sys.path.insert(0,sys.argv[1]);import scenarios as x;x.ALL['RACE']=lambda w:(print('go',flush=True),time.sleep(30));x.main('RACE',sys.argv[2])"
            p = subprocess.Popen([sys.executable, '-B', '-c', code, HERE, d], env=os.environ | dict(CHAOS_RECORD=d + '/all.jsonl'), stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True); p.stdout.readline(); p.terminate(); p.communicate(timeout=20); r = json.loads(open(d + '/all.jsonl').read())
        s.assertEqual('VOID', r['verdict']); s.assertIn('밖에서 멈춤', r['why'])

    def test_after_kill(s):
        done, open_ = ['SUCCEEDED', '', '0.01', '2026-12-24 21:00:00', ''], ['RUNNING', '', '0', '', '']; closed = ['FAILED', 'SERVER_STOPPED', '0.05', '2026-12-24 21:06:00', '']; f = scenarios.after_kill
        s.assertEqual({}, f({'1': done, '2': open_}, {'1': done, '2': closed}, [('2', '0.05')])); s.assertEqual({'먼저 끝난 실행이 바뀜': 1}, f({'1': done}, {'1': closed}, []))
        s.assertEqual({'열려 있던 실행이 서버 중단으로 닫히지 않음': 1}, f({'2': open_}, {'2': done}, [])); s.assertEqual({'답을 못 받은 호출의 비용이 없음': 1}, f({}, {}, [('2', '0')]))

    def test_waits_reads_only_the_window(s):
        with tempfile.TemporaryDirectory() as d:
            open(d + '/probe.jsonl', 'w').write(''.join(json.dumps(dict(t=t, dbActive=t, dbWaiting=0, http=1, threads=9, cpuMs=t * 1000, systemCpu=.5, gcMs=0, aiRuns=0, aiCalls=0, aiDb=0)) + '\n' for t in range(10)) + '{"t":5,"dbAc'); r = scenarios.waits(d, 2, 6)
        s.assertEqual((5, 6, 1.0, 50), (r['samples'], r['dbActiveMax'], r['appCores'], r['machineCpuPct']))


class Pace(unittest.TestCase):
    """정한 빠르기로 돌고, 산 SKU가 고르게 퍼져 한 SKU를 정한 수보다 많이 사지 않는지"""
    def test_even_and_paced(s):
        bought = []
        class C:
            def must(self, *a): return dict(items=[dict(styleNo='S')])
            def call(self, *a, **k): return 200, {}
        class O:
            ok = True; steps = [('quote', 200, None, 1)]
            def __init__(self, c, sku): self.sku = sku
            def run(self): bought.append(self.sku)
            def quote(self): pass
        with unittest.mock.patch.multiple(scenarios, Client=C, Order=O, PACE=200):
            go = scenarios.shoppers([C()] * 8, list(range(10))); log = []; go(time.monotonic() + 1, log); go(time.monotonic() + .5, log)
        s.assertTrue(270 <= len(log) <= 300, len(log)); n = [bought.count(x) for x in range(10)]; s.assertLessEqual(max(n) - min(n), 1)

    def test_stops_before_running_out(s):
        with unittest.mock.patch.object(scenarios, 'skus', lambda least, limit=60: list(range(100))):
            scenarios.stock_for(100)
            with s.assertRaises(AssertionError): scenarios.stock_for(440)


class Screen(unittest.TestCase):
    def test_context_is_what_the_admin_screen_sends(s):
        """서버는 화면이 보내는 값만 받는다. 화면 코드의 (도우미, 화면 이름) 짝과 같아야 한다 (25일에 옛 이름을 보내 거절됨)"""
        ours = set(re.findall(r"screenCd='(\w+)'", open(HERE + '/scenarios.py', encoding='utf-8').read())); sent = set()
        for f in glob.glob(HERE + '/../../frontend/admin/src/**/*.tsx', recursive=True): sent |= set(re.findall(r'screenCd: "(\w+)"', open(f, encoding='utf-8').read()))
        s.assertTrue(ours); s.assertLessEqual(ours, sent)


class Cut(unittest.TestCase):
    def test_only_orders_in_flight_count(s):
        O = lambda *codes: type('O', (), dict(steps=[('x', c, None, 1) for c in codes]))()
        s.assertEqual([False, True, True, False, False], [scenarios.was_cut(o) for o in (O(200, 201, 201, 200), O(200, 0), O(200, 201, 201, 0), O(0), O(200, 409))])


class AdminLogin(unittest.TestCase):
    def test_waits_only_for_the_resend_limit(s):
        soon, bad, ok = (429, dict(code='VERIFICATION_TOO_SOON')), (423, dict(code='ADMIN_LOCKED')), (200, {}); seen = []
        def go(answers):
            seen.clear(); a = iter(answers)
            with unittest.mock.patch.object(shop.Client, '__init__', lambda self: setattr(self, 'cookies', {})), unittest.mock.patch.object(shop.Client, 'call', lambda self, m, p, b=None, **h: (seen.append(p), next(a) if p.endswith('/login') else (200, dict(code='1')))[1]), unittest.mock.patch.object(shop.time, 'sleep', lambda n: None): shop.Admin()
        go([soon, soon, ok]); s.assertEqual(3, sum(p.endswith('/login') for p in seen))
        with s.assertRaises(RuntimeError): go([bad])


class Beside(unittest.TestCase):
    """사용자의 시연 사이트를 켜 둔 채 재므로, 결과에 그 조건이 남아야 한다"""
    def test_condition_is_kept_with_the_result(s):
        for near, said in ((dict(containers=['shop-view'], demoPorts=[8089], swapMb=1), True), (dict(containers=[], demoPorts=[], swapMb=None), False)):
            with tempfile.TemporaryDirectory() as d, unittest.mock.patch.multiple(scenarios, RESULT=d + '/r', DEMO=False, beside=lambda: near), contextlib.redirect_stdout(io.StringIO()):
                open(d + '/commit', 'w').write('abcdef12'); scenarios.save(d, 'RACE', [{}], dict(x=1), True, '없음', '', []); r = json.loads(open(d + '/r').read())
                s.assertEqual(said, '시연 사이트를 켜 둔 채' in r['env']); s.assertEqual(near, json.load(open(d + '/' + r['evidence']))['beside'])

    def test_never_counts_our_own_database(s): s.assertNotIn('shop-chaos', scenarios.beside()['containers'])


class Environment(unittest.TestCase):
    """main의 FakeVendorGuard(STB-48): 환경 이름이 없거나 업체 설정이 비면 서버가 뜨지 않는다. 배정 시간에 알게 되지 않도록 미리 본다"""
    def test_server_will_be_allowed_to_start(s):
        read = lambda f: open(HERE + '/../../' + f, encoding='utf-8').read(); keys = re.findall(r'VENDORS\.put\("([\w.-]+)"', read('backend/src/main/java/com/shop/common/env/FakeVendorGuard.java')); s.assertEqual(5, len(keys))
        s.assertRegex(open(HERE + '/chaos.sh', encoding='utf-8').read(), r'(?m)^export SHOP_ENVIRONMENT=test ')
        path, have = [], {}
        for l in read('backend/src/main/resources/application.yml').split('\n'):
            m = re.match(r'( *)([\w.-]+):\s*([^#]*)', l)
            if m: d = len(m[1]) // 2; path = path[:d] + [m[2]]; have['.'.join(path)] = m[3].strip()
        s.assertEqual('${SHOP_ENVIRONMENT:}', have['shop.environment']); s.assertEqual([], [k for k in keys if not have.get(k)])


class Deadlock(unittest.TestCase):
    """5번이 잰 교착 전후 자료를 옮기는 그림과 결과 한 줄"""
    def test_numbers_come_from_the_table(s):
        import deadlock; rows = deadlock.load(); v = deadlock.values(rows); s.assertEqual((5767, 0, 5767, 0, 0, 12000), tuple(v[k] for k in ('deadlocksBefore', 'deadlocksAfter', 'errors500Before', 'errors500After', 'brokenRules', 'sameMemberOrders')))
        r = deadlock.line(rows); s.assertEqual('PASS', r['result']); s.assertEqual('통과', Contract('test_three_readers_agree').ops(r)); s.assertIn('5,767', deadlock.outcomes(rows)); s.assertIn('39.1', deadlock.speed(rows))

    def test_bad_table_is_not_drawn(s):
        import deadlock, copy; rows = deadlock.load(); bad = copy.deepcopy(rows); [x for x in bad if x['판'] == deadlock.NEW][0]['교착'] = 1; s.assertEqual('FAIL', deadlock.line(bad)['result'])
        s.assertEqual('UNDECIDED', deadlock.line([dict(x, 교착=0) for x in rows])['result'])
        with tempfile.TemporaryDirectory() as d:
            open(d + '/t', 'w', encoding='utf-8').write(open(deadlock.TSV, encoding='utf-8').read().replace('\t584\t', '\t585\t', 1))
            with s.assertRaises(AssertionError): deadlock.load(d + '/t')

    def test_sides_share_the_tables(s):
        """앞뒤 두 판을 같은 DB로 견주려면: 더하기만 했고 표를 바꾸지 않은 마이그레이션만"""
        sh = open(HERE + '/chaos.sh', encoding='utf-8').read(); f = sh[sh.index('same_tables() {'):]; f = f[:f.index('db/migration); }') + 16]
        def ask(name, body):
            with tempfile.TemporaryDirectory() as d:
                g = lambda *a: subprocess.run(['git', '-C', d, '-c', 'user.name=t', '-c', 'user.email=t@t', *a], check=True, capture_output=True); g('init', '-q'); os.makedirs(d + '/db/migration'); w = lambda n, b: open(f'{d}/db/migration/{n}', 'w').write(b); w('V1.sql', 'CREATE TABLE A (X INT);\n'); g('add', '.'); g('commit', '-qm', '1'); w(name, body); g('add', '.'); g('commit', '-qm', '2')
                return subprocess.run(['bash', '-c', f'set -Eeuo pipefail; ROOT="{d}"; {f}\nif same_tables HEAD~1; then echo yes; else echo no; fi'], capture_output=True, text=True).stdout.strip()
        s.assertEqual('yes', ask('V2.sql', 'DROP PROCEDURE P;\n    CREATE TEMPORARY TABLE T (X INT);\nUPDATE A SET X = 1;\n')); s.assertEqual('no', ask('V2.sql', 'ALTER TABLE A ADD Y INT;\n' + '-- x\n' * 60000)); s.assertEqual('no', ask('V1.sql', 'CREATE TABLE A (X BIGINT);\n'))


class Contract(unittest.TestCase):
    """같은 결과 줄을 13번 관제 API와 4번 발표 도구가 같은 뜻으로 읽는지. 13번의 규칙은 Java 원본에서 꺼내고, 4번의 것은 그 코드를 부른다"""
    JAVA = open(HERE + '/../../backend/src/main/java/com/shop/ops/TestResultService.java', encoding='utf-8').read()

    def ops(s, r):
        """13번이 그 줄을 어떻게 읽나: 버림 / 통과 / 통과 아님. 규칙이 바뀌면 아래 문장을 못 찾아 실패한다"""
        for x in ('block.matches("[A-Z][A-Z0-9_]{1,49}")', 'commit.matches("[0-9a-f]{8,40}")', 'matches("[A-Za-z][A-Za-z0-9]{0,49}")', 'MAX_TEXT = 200, MAX_VALUES = 30', 'n.path("accelerated").isBoolean()', '"PASS".equals(result)'): s.assertIn(x, s.JAVA, '13번의 규칙이 바뀜. 이 시험과 scenarios.py를 함께 고칠 것')
        names = re.findall(r'"([A-Z]+)"', re.search(r'List\.of\(("PASS"[^)]*)\)\.contains', s.JAVA)[1]); txt = all(isinstance(r.get(k), str) and 0 < len(r[k].strip()) <= 200 for k in ('commit', 'at', 'env', 'model', 'block'))
        good = txt and r['result'] in names and re.fullmatch('[A-Z][A-Z0-9_]{1,49}', r['block']) and re.fullmatch('[0-9a-f]{8,40}', r['commit']) and isinstance(r['runs'], int) and r['runs'] >= 1 and isinstance(r.get('accelerated'), bool) and not scenarios.bad_values(r['values'])
        return '버림' if not good else '통과' if r['result'] == 'PASS' else '통과 아님'

    def line(s, block, ok, **v):
        with tempfile.TemporaryDirectory() as d, unittest.mock.patch.multiple(scenarios, RESULT=d + '/r', DEMO=False), contextlib.redirect_stdout(io.StringIO()): open(d + '/commit', 'w').write('abcdef12'); scenarios.save(d, block, [{}], v, ok, '가짜 모델', '', []); return json.loads(open(d + '/r').read())

    def test_three_readers_agree(s):
        sys.path.insert(0, HERE + '/../ai_vc'); import talk
        V = dict(RACE=dict(buyers=50, sold=1, stockNegative=0, duplicateOrders=0, duplicatePayments=0), MODEL_DOWN=dict(orderSuccessPct=100., p95Ratio=1.1, unclosedRuns=0, doubleCost=0), RESTART=dict(kills=3, closedWithinMin=6.2, openCommitments=0, duplicatePayments=0, missingReservations=0))
        for b, v in V.items():
            p = s.line(b, True, **v); s.assertEqual('통과', s.ops(p), b); s.assertEqual([], talk.check(p), b)
            f = s.line(b, False, **v); s.assertEqual('통과 아님', s.ops(f)); s.assertTrue(talk.check(f))
            u = s.line(b, None, **v); s.assertNotEqual('통과', s.ops(u)); s.assertTrue(talk.check(u))
            if '"UNDECIDED"' in s.JAVA: s.assertEqual('통과 아님', s.ops(u))
        for k in ('commit', 'accelerated'): bare = s.line('RACE', True, **V['RACE']); del bare[k]; s.assertEqual('버림', s.ops(bare)); s.assertTrue(talk.check(bare))

    def test_record_file_is_read_by_nobody(s):
        """무효와 중단이 든 원본 기록은 발표나 관제에 나오지 않는다"""
        name = os.path.basename(scenarios.RECORD); s.assertNotIn(name, s.JAVA); s.assertNotRegex(name, '^시험결과_1[34]번'); s.assertIn("시험결과_1[34]번.jsonl", open(HERE + '/../ai_vc/talk.py', encoding='utf-8').read())


class Safety(unittest.TestCase):
    """준비가 중간에 실패해도 shop-chaos만 정리하고 차례를 놓는지. docker 자리에 부른 말을 적기만 하는 가짜를 둔다"""
    def go(s, *args, busy=False, run='exit 1', memory=0, **env):
        with tempfile.TemporaryDirectory() as d:
            src = open('/Volumes/Extreme SSD/fastcampus/stability_session1/tools/turn.sh', encoding='utf-8').read(); real = '/Volumes/Extreme SSD/fastcampus/stability_session1/turn'; s.assertIn(real, src)
            open(d + '/turn.sh', 'w').write(src.replace(real, d + '/turn')); os.mkdir(d + '/bin'); log = d + '/docker.log'; ok = d + '/mem_ok.sh'; open(ok, 'w').write(f'exit {memory}')
            open(d + '/bin/docker', 'w').write(f'#!/bin/bash\necho "$*" >> {log}\ncase "$1" in inspect) exit 1;; run) {run};; stats) echo "1MiB / 7GiB";; esac\n'); os.chmod(d + '/bin/docker', 0o755)
            if busy: subprocess.run(['bash', d + '/turn.sh', 'take', '2번', '5', '시험'], check=True, capture_output=True)
            r = subprocess.run(['bash', HERE + '/chaos.sh', *args], env=os.environ | dict(PATH=d + '/bin:' + os.environ['PATH'], CHAOS_TURN_SH=d + '/turn.sh', CHAOS_DATA=d + '/run', CHAOS_MEM_OK=ok, CHAOS_NO_BUILD='1', CHAOS_RECORD=d + '/record.jsonl') | env, capture_output=True, text=True, timeout=60)
            calls = open(log).read().splitlines() if os.path.exists(log) else []; owner = open(d + '/turn/owner').read() if os.path.exists(d + '/turn/owner') else None; return r, calls, owner

    def test_memory_pressure_does_not_take_the_turn(s):
        r, calls, owner = s.go('round', '15', '시험', 'demo', 'RACE', memory=1); s.assertNotEqual(0, r.returncode); s.assertIn('자원이 모자람', r.stdout + r.stderr); s.assertEqual([], calls); s.assertIsNone(owner)

    def test_used_port_does_not_take_the_turn(s):
        h = socket.socket(); h.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); h.bind(('127.0.0.1', 8497)); h.listen()
        try: r, calls, owner = s.go('round', '15', '시험', 'demo', 'RACE')
        finally: h.close()
        s.assertNotEqual(0, r.returncode); s.assertIn('8497', r.stdout + r.stderr); s.assertEqual([], calls); s.assertIsNone(owner)

    def test_failed_up_cleans_and_releases(s):
        r, calls, owner = s.go('round', '15', '시험', 'demo', 'RACE'); s.assertNotEqual(0, r.returncode, r.stdout); s.assertIsNone(owner); s.assertTrue(any(c.startswith('run ') for c in calls), (calls, r.stderr)); s.assertEqual('rm -fv shop-chaos', calls[-1])
        for c in calls:
            s.assertTrue('shop-chaos' in c or c.startswith('stats ') or c == 'ps --format {{.Names}}', c)      # 뒤의 둘은 읽기만 한다
            s.assertNotRegex(c, 'shop-(mysql|scale)|perf5|prune|volume')

    def test_time_limit(s):
        t = time.time(); r, calls, owner = s.go('round', '15', '시험', 'demo', 'RACE', run='sleep 40', CHAOS_LIMIT_S='3'); s.assertEqual(124, r.returncode, r.stderr); s.assertLess(time.time() - t, 30); s.assertIsNone(owner); s.assertEqual('rm -fv shop-chaos', calls[-1])

    def test_not_my_turn_touches_nothing(s):
        for a in (('round', '15', '시험', 'demo', 'RACE'), ('up',), ('run', 'RACE')): r, calls, owner = s.go(*a, busy=True); s.assertNotEqual(0, r.returncode); s.assertEqual([], calls); s.assertIn('2번', owner)


class Expect(unittest.TestCase):
    def test_ai(s):
        f = scenarios.ai_expected
        s.assertTrue(f('slow30', [('SUCCEEDED', '', 30.4)])); s.assertFalse(f('slow30', [('FAILED', 'TIMEOUT', 30)])); s.assertTrue(f('silent', [('FAILED', 'TIMEOUT', 60.1)])); s.assertFalse(f('silent', [('SUCCEEDED', '', 1)])); s.assertFalse(f('slow30', []))


class Ops(unittest.TestCase):
    def test_pool(s):
        ps = [dict(at=f'2026-12-25T00:00:{x:02d}.123', dbActive=a, dbWaiting=q) for x, a, q in ((0, 9, 9), (5, 2, 0), (10, 4, None), (20, 9, 9))]; r = scenarios.pool(ps, '2026-12-25T00:00:05', '2026-12-25T00:00:10')
        s.assertEqual((2, 4, 3, 0), (r['samples'], r['dbActiveMax'], r['dbActiveAvg'], r['dbWaitingMax'])); s.assertIsNone(scenarios.pool([], '', '')['dbActiveMax'])

    def test_screens_ask_at_the_agreed_pace(s):
        from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
        class A(BaseHTTPRequestHandler):
            protocol_version = 'HTTP/1.1'
            def log_message(self, *a): pass
            def do_GET(self): self.send_response(200 if self.headers.get('Cookie') == 'SHOP_ADMIN_SESSION=x' else 401); self.send_header('Content-Length', '0'); self.end_headers()
        h = ThreadingHTTPServer(('127.0.0.1', 0), A); h.daemon_threads = True; threading.Thread(target=h.serve_forever, daemon=True).start(); old, shop.API = shop.API, h.server_address[1]; stop, seen = threading.Event(), []
        try: th = scenarios.watch(dict(SHOP_ADMIN_SESSION='x'), scenarios.OPEN['many'], stop, seen); time.sleep(5.5); stop.set(); [t.join() for t in th]
        finally: shop.API = old; h.shutdown(); h.server_close()
        n = lambda p: sum(x[0] == p for x in seen); s.assertEqual((9, 2, 1, 1), (n('ai'), n('system?points=0'), n('system?points=180'), n('integrity'))); s.assertEqual({200}, {x[1] for x in seen})


class Report(unittest.TestCase):
    def test_empty_is_not_a_result(s):
        with tempfile.TemporaryDirectory() as d, unittest.mock.patch.object(report, 'RESULT', d + '/none'):
            json.dump(dict(rounds=[[dict(arm='normal', p95=9999)]]), open(d + '/MODEL_DOWN_1224_210143.json', 'w')); h = report.page(d); ps = json.load(open(d + '/pictures.json'))['pictures']      # 결과 줄이 없는 파일(무효, 시연)은 그리지 않는다
        s.assertGreaterEqual(h.count('미검증'), 20); s.assertNotIn('검증 완료', h); s.assertNotIn('9,999', h); s.assertEqual({('미검증', 0)}, {(p['status'], len(p['bars'])) for p in ps}); s.assertEqual(len(ps), len({p['id'] for p in ps}))

    def test_picture_data(s):
        """결과 줄이 가리키는 파일만 그리고, 앞당긴 줄은 쓰지 않고, 판정을 그대로 단다"""
        row = lambda b, res, f, fast=False, **v: json.dumps(dict(block=b, result=res, commit='abcdef12', at='2026-12-25 10:00', env='e', model='가짜 모델', accelerated=fast, runs=2, values=v, evidence=f, note=''))
        with tempfile.TemporaryDirectory() as d, unittest.mock.patch.object(report, 'RESULT', d + '/r'):
            for n, x in (('A', 100), ('B', 777)): json.dump(dict(rounds=[[dict(arm='normal', p95=x), dict(arm='slow30', p95=x + 10.)]]), open(f'{d}/MODEL_DOWN_{n}.json', 'w'))
            open(d + '/r', 'w').write('\n'.join([row('CANCEL_MANY', 'MODEL_DOWN', 'UNDECIDED', 'MODEL_DOWN_A.json'), row('MODEL_DOWN', 'PASS', 'MODEL_DOWN_B.json', True), row('RACE', 'PASS', 'no.json'), row('DEADLOCK', 'FAIL', 'x', deadlocksBefore=9, deadlocksAfter=1)]))
            json.dump(dict(at='a', commit='c', runs=1, rows=[dict(modelMs=500, together=n, mode='virtual', perSecond=v, peakPlatformThreads=30, memoryPeakKb=2048, swapOutMb=m) for n, v, m in ((6, 1., 0), (6, 1., 0), (6, 99., 50), (30, 5., 0), (30, 5., 60))]), open(d + '/THREADS_1.json', 'w')); h = report.page(d); p = {x['id']: x for x in json.load(open(d + '/pictures.json'))['pictures']}
        s.assertEqual(('판정 불가', [100, 110.]), (p['modelDown']['status'], [b['value'] for b in p['modelDown']['bars']])); s.assertEqual(('검증 완료', []), (p['race']['status'], p['race']['bars'])); s.assertIn('원본 파일이 없어', p['race']['note'])
        s.assertEqual(('기준 미달', ['before', 'after']), (p['deadlock']['status'], [b['series'] for b in p['deadlock']['bars']])); s.assertEqual(('측정함', 2.0), (p['threadsMemory']['status'], p['threadsMemory']['bars'][0]['value'])); s.assertEqual('미검증', p['restart']['status']); s.assertNotIn('777', h)
        s.assertEqual([1.0], [b['value'] for b in p['threadsPerSec']['bars']])      # 메모리가 밀린 회를 빼고, 한 회만 남은 조건은 그리지 않음


if __name__ == '__main__':      # 묶음끼리 서로 기대지 않아 함께 돌린다. 하나라도 실패하면 1
    names = [n for n, c in list(globals().items()) if isinstance(c, type) and issubclass(c, unittest.TestCase)]; ps = [(n, subprocess.Popen([sys.executable, '-B', '-W', 'ignore', '-m', 'unittest', 'test_tools.' + n], cwd=HERE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)) for n in names]; total = bad = 0
    for n, x in ps:
        out = x.communicate()[0]; m = re.search(r'Ran (\d+) test', out); total += int(m[1]) if m else 0; ok = x.returncode == 0 and m and int(m[1]) > 0; bad += not ok; print('통과' if ok else '실패', n, m and m[1]); ok or print(out)
    print(f'{total}개, 실패한 묶음 {bad}개'); sys.exit(bad > 0)
