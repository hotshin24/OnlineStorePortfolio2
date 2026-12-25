"""시나리오가 함께 쓰는 것: 고객·관리자 API, 시험 DB 조회. 회원 가입과 주문 본문은 5번의 http_shop.py에서 옮겼다"""
import http.client, json, os, random, subprocess, time, uuid
API, MODEL, PG = 8499, 8497, 8498
DB = 'shop-chaos'      # 이 컨테이너만 읽고 쓴다
PW = 'ChaosTest1234!'
ADDR = dict(recipientNm='테스트', recipientPhone='01012345678', postalCode='06236', roadAddr='서울 강남구 테헤란로 152', lotNumberAddr='서울 강남구 역삼동 737', deliveryPlaceCd='DOOR', entranceAccessMethodCd='FREE_ACCESS', legalDongCd='1168010100')
AGREED = {'TERMS_OF_SERVICE', 'PRIVACY_NOTICE', 'PRIVACY_USAGE_NOTICE'}
CONSENTS = [dict(item=i, agreed=i in AGREED) for i in ('TERMS_OF_SERVICE PRIVACY_NOTICE ADVERTISING_SMS ADVERTISING_EMAIL ADVERTISING_PUSH NIGHT_ADVERTISING MARKETING_PRIVACY_COLLECTION '
                                                       'BODY_INFORMATION ADVERTISING_PLATFORM_SHARE ANALYTICS_OVERSEAS_TRANSFER PRIVACY_USAGE_NOTICE REFUND_ACCOUNT_STORAGE').split()]
DOWN = (OSError, http.client.HTTPException)


def sql(q):
    r = subprocess.run(['docker', 'exec', '-i', '-e', 'MYSQL_PWD=e2e-root', DB, 'mysql', '-uroot', '--default-character-set=utf8mb4', '-N', '-B', 'shop'], input=q, capture_output=True, text=True)
    if r.returncode: raise RuntimeError(r.stderr)
    return [l.split('\t') for l in r.stdout.splitlines()]


def one(q): return int(float(sql(q)[0][0] or 0))


def tool(port, path, body=None):
    """가짜 모델과 가짜 결제사의 조종·집계"""
    c = http.client.HTTPConnection('127.0.0.1', port, timeout=5)
    try: c.request('GET' if body is None else 'POST', path, None if body is None else json.dumps(body)); return json.loads(c.getresponse().read())
    finally: c.close()


class Client:
    def __init__(s, token=None, timeout=60): s.token, s.timeout, s.cookies, s.c, s.used = token, timeout, {}, None, 0

    def call(s, m, path, body=None, **h):
        """(HTTP 상태, 본문). 연결이 안 되거나 끊기면 (0, {'code': 까닭}): 장애 시험에서는 이것도 결과다"""
        h = {'X-Sales-Channel': 'APP', 'Content-Type': 'application/json'} | {k.replace('_', '-'): v for k, v in h.items()}
        if s.token: h['Authorization'] = 'Bearer ' + s.token
        if s.cookies: h['Cookie'] = '; '.join(f'{k}={v}' for k, v in s.cookies.items())
        if s.c and time.monotonic() - s.used > 5: s.c.close(); s.c = None      # 쉬는 동안 서버가 끊은 연결(톰캣 20초)을 다시 쓰면 보내지도 못한 요청이 실패로 세어진다
        try:
            s.c = s.c or http.client.HTTPConnection('127.0.0.1', API, timeout=s.timeout)
            s.c.request(m, path, None if body is None else json.dumps(body), h); r = s.c.getresponse(); d = r.read(); s.used = time.monotonic()
        except DOWN as e:
            if s.c: s.c.close()
            s.c = None; return 0, dict(code=type(e).__name__)
        for k, v in r.getheaders():
            if k.lower() == 'set-cookie': n, x = v.split(';')[0].split('=', 1); s.cookies[n] = x
        try: return r.status, json.loads(d) if d else {}
        except ValueError: return r.status, {}

    def must(s, *a, **h):
        r = s.call(*a, **h)
        if not 200 <= r[0] < 300: raise RuntimeError(f'{a[:2]} → {r}')
        return r[1]


def signup(email):
    c = Client(); no = c.must('POST', '/api/members/identity-verifications', dict(method='MOBILE_PHONE', purpose='JOIN'))['transactionNo']; p = f'/api/members/identity-verifications/{no}/'
    c.must('POST', p + 'demo-subject', dict(subject='NEW_PERSON')); c.must('POST', p + 'complete'); c.must('POST', '/api/members/signup', dict(email=email, password=PW, nickname=None, consents=CONSENTS))


def login(email): return Client(Client().must('POST', '/api/members/login', dict(email=email, password=PW, deviceIdentifier='chaos-' + email.split('@')[0]))['accessToken'])


class Admin(Client):
    def __init__(s, login_id='admin.root'):
        super().__init__(); end = time.monotonic() + 75
        while True:      # 인증번호는 60초에 한 번만 보낸다(제품의 제한). 준비가 막 로그인했으면 그만큼 기다린다. 다른 오류는 바로 멈춘다
            st, d = s.call('POST', '/api/admin/auth/login', dict(loginId=login_id, password='Admin1234!'))
            if st == 200: break
            if (d or {}).get('code') != 'VERIFICATION_TOO_SOON' or time.monotonic() > end: raise RuntimeError(f'관리자 로그인 → {st} {d}')
            time.sleep(3)
        for _ in range(40):
            time.sleep(.3); code = s.call('GET', '/api/admin/auth/mfa/demo-code')[1].get('code')
            if code: break
        s.must('POST', '/api/admin/auth/mfa', dict(code=code))

    def call(s, m, path, body=None, **h): return super().call(m, path, body, **(h | ({'X_CSRF_Token': s.cookies['SHOP_ADMIN_CSRF']} if 'SHOP_ADMIN_CSRF' in s.cookies else {})))

    def batch(s, job, wait=60):
        """수동 실행하고 끝날 때까지 기다린다"""
        last = one('SELECT COALESCE(MAX(BATCH_RUN_ID),0) FROM SYS_BATCH_RUN'); s.must('POST', f'/api/admin/batch-jobs/{job}/runs', {})
        q = f"SELECT r.BATCH_RUN_ID, r.BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID=r.BATCH_JOB_ID WHERE j.JOB_CD='{job}' AND r.BATCH_RUN_ID>{last}"
        until(lambda: (r := sql(q)) and r[0][1] != 'RUNNING', wait, job); return sql(q)[0]


def until(f, sec, what):
    end = time.time() + sec
    while time.time() < end:
        if f(): return
        time.sleep(.5)
    raise RuntimeError(f'{sec}초 안에 되지 않음: {what}')


class Order:
    """주문 한 건. 단계마다 [이름, HTTP 상태, 오류 코드, ms]를 남긴다. 실패해도 다시 보내지 않는다"""
    def __init__(s, c, sku): s.c, s.sku, s.steps, s.key, s.pay_key, s.pg_key = c, sku, [], str(uuid.uuid4()), str(uuid.uuid4()), 'CHAOS-' + uuid.uuid4().hex; s.no = s.pay_no = s.status = None

    def step(s, name, *a, **h):
        t = time.perf_counter(); st, d = s.c.call(*a, **h); s.steps.append([name, st, None if 200 <= st < 300 else d.get('code'), round((time.perf_counter() - t) * 1000, 1)]); return d if 200 <= st < 300 else None

    def quote(s): s.q = s.step('quote', 'POST', '/api/members/orders/quote', dict(orderEntryPath='CART', items=[dict(skuId=s.sku, qty=1)])); return s.q

    def body(s): return dict(orderEntryPath='CART', items=[dict(skuId=s.sku, qty=1)], expectedPaymentAmt=s.q['paymentAmt'], appliedTermsVer=s.q['appliedTermsVer'], address=ADDR | dict(detailAddress=f'{random.randint(10, 99)}층 {s.key[:8]}호'))

    def create(s, body=None):
        d = s.step('create', 'POST', '/api/members/orders', body or s.body(), Idempotency_Key=s.key); s.no = d and d['orderNo']; return d

    def start(s):
        d = s.step('start', 'POST', f'/api/members/orders/{s.no}/payments', dict(paymentMethodCd='CARD', easyPayProviderCd=None), Idempotency_Key=s.pay_key); s.pay_no = d and d['paymentNo']; s.amount = d and d['requestAmt']; return d

    def confirm(s):
        d = s.step('confirm', 'POST', f'/api/members/payments/{s.pay_no}/confirm', dict(paymentKey=s.pg_key, amount=s.amount)); s.status = d and d.get('paymentStatusCd'); return d

    def run(s): s.quote() and s.create() and s.start() and s.confirm(); return s

    @property
    def ok(s): return s.status == 'APPROVED'

    @property
    def ms(s): return sum(x[3] for x in s.steps)

    def row(s): return dict(orderNo=s.no, paymentNo=s.pay_no, key=s.key, pgKey=s.pg_key, status=s.status, ok=s.ok, ms=round(s.ms, 1), steps=s.steps)


def ask(c): return c.call('POST', '/api/members/ai/runs', dict(agentCd='PRODUCT_FINDER', question="Show me women's coats."), Idempotency_Key=uuid.uuid4().hex)


def beside():
    """재는 동안 함께 켜져 있던 것. 사용자의 시연 사이트는 끄지 않으므로 결과를 읽을 때 조건으로 보아야 한다"""
    import re, socket, subprocess
    def out(*c):
        try: return subprocess.run(c, capture_output=True, text=True, timeout=10).stdout
        except (OSError, subprocess.TimeoutExpired): return ''
    def up(p):
        with socket.socket() as k: k.settimeout(.3); return k.connect_ex(('127.0.0.1', p)) == 0
    m = re.search(r'used = ([0-9.]+)M', out('sysctl', '-n', 'vm.swapusage'))
    return dict(containers=sorted(x for x in out('docker', 'ps', '--format', '{{.Names}}').split() if x != 'shop-chaos'), demoPorts=[p for p in (8089, 3001, 5173) if up(p)], swapMb=round(float(m[1])) if m else None)


PUSHED = 50      # 10초에 이만큼(MB) 넘게 새로 밀려나면 그 구간의 응답 시간은 쓰지 않는다 (1번과 정함, 12-25, 재기 전)


def swapped_out():
    """켜진 뒤로 디스크에 밀려난 메모리의 누적(MB). 쌓인 스왑의 크기와 달리 지금 밀리고 있는지를 말해 준다"""
    if os.path.exists('/proc/vmstat'): return int(open('/proc/vmstat').read().split('pswpout ')[1].split()[0]) * __import__('resource').getpagesize() / 1048576      # 리눅스(GitHub)
    t = subprocess.run(['vm_stat'], capture_output=True, text=True).stdout.replace('.', ''); n = lambda k: int(t.split(k)[1].split()[0]); return n('Swapouts:') * n('page size of') / 1048576


def worst_push(xs):
    """[(초, 누적 MB)]에서 10초 안에 밀려난 양의 최대"""
    return round(max((m2 - m1 for i, (t1, m1) in enumerate(xs) for t2, m2 in xs[i:] if t2 - t1 <= 10), default=0), 1)


def during(f):
    """f를 돌리는 동안 10초에 가장 많이 밀려난 양(MB)을 함께 돌려준다"""
    import threading
    look = lambda: xs.append((time.monotonic(), swapped_out())); xs = []; look(); end = threading.Event()
    def go():
        while not end.wait(2): look()
    th = threading.Thread(target=go, daemon=True); th.start()
    try: r = f()
    finally: end.set(); th.join()
    look(); return r, worst_push(xs)
