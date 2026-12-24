"""장애 도구의 자체 시험. Docker, 실제 DB, 실제 모델, 결제사 없음: python3 -B test_tools.py"""
import asyncio, glob, http.client, json, os, re, signal, subprocess, sys, tempfile, threading, time, unittest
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

    def test_order_lost(s): s.assertEqual({'결제사에만 있는 결제번호'}, s.hit(dict(n9=[['k9', 100]]), []))


class Names(unittest.TestCase):
    def test_sql_names_exist(s):
        """도구에 적은 표·칸·코드 이름이 마이그레이션이나 백엔드에 있는지. DB를 켜기 전에 오타를 잡는다"""
        root = os.path.dirname(os.path.dirname(HERE)); known = set(); word = re.compile(r'[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+')
        for f in glob.glob(root + '/db/migration/*.sql') + glob.glob(root + '/backend/src/main/java/**/*.java', recursive=True): known |= set(word.findall(open(f, encoding='utf-8').read()))
        ours = {'ROOT_ID', 'RUN_COST', 'ALL_ENDED', 'CALL_COST', 'RULE_NM', 'USAGE_VERIFIED_YN', 'UTC_DT', 'MODEL_NM', 'CALL_CNT', 'MYSQL_PWD', 'AI_USERS', 'OPEN_AI', 'MODEL_DOWN', 'MODEL_ERRORS', 'GROUP_CONCAT', 'X_CSRF_T', 'CONVERT_TZ', 'PG_SILENT', 'DB_CUT', 'AI_FLOOD'}
        for f in ('checks.py', 'shop.py', 'scenarios.py', 'ai_rules.sql'): s.assertEqual(set(), set(word.findall(open(HERE + '/' + f, encoding='utf-8').read())) - known - ours, f)


class Report(unittest.TestCase):
    def test_empty_is_not_a_result(s):
        with tempfile.TemporaryDirectory() as d: old, report.RESULT = report.RESULT, d + '/none'; h = report.page(d); report.RESULT = old
        s.assertGreaterEqual(h.count('아직 재지 않음'), 12); s.assertNotIn('>통과<', h)


if __name__ == '__main__': unittest.main()
