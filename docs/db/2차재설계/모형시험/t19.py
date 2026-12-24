# 적립금·대사 보완 검토의 모형 시험 (8번, 2026-12-24). MySQL이 아니라 Python과 SQLite 모형이다. 잠금은 흉내 낸 것이다.
import sqlite3, itertools, random
fail = 0
def ok(name, cond, note=''):
    global fail; fail += (not cond); print(('통과 ' if cond else '실패 ') + name, note)

# ---------- 1. 회수 금액의 반올림과 한도
def parts(n):
    if n == 0: yield []; return
    for k in range(1, n + 1):
        for r in parts(n - k): yield [k] + r
def cum(P, Q, seq):      # 누적 방식: 누적 목표의 차이
    done = 0; out = []
    for q in seq: out.append(P*(done+q)//Q - P*done//Q); done += q
    return out
def each(P, Q, seq):     # 건별 버림 + 마지막에 남은 것
    done = 0; got = 0; out = []
    for q in seq:
        done += q; x = P - got if done == Q else P*q//Q
        out.append(x); got += x
    return out
bad = dif = neg = 0
for P in list(range(0, 60)) + [99, 100, 101, 999, 1000]:
    for Q in range(1, 7):
        for s in parts(Q):
            c = cum(P, Q, s); bad += sum(c) != P; neg += min(c) < 0
        for k in range(1, Q):                       # 일부만 반품하고 끝난 경우: 나눠 반품한 방법에 따라 합이 달라지나
            dif += len({sum(each(P, Q, s)) for s in parts(k)}) > 1
            bad += len({sum(cum(P, Q, s)) for s in parts(k)}) > 1
ok('R1 누적 방식: 모두 반품하면 합 = 준 금액, 음수 없음, 나눈 방법과 상관없음', bad == 0 and neg == 0)
ok('R2 건별 버림은 나눈 방법에 따라 거두는 합이 달라짐 (결함 재현)', dif > 0, f'{dif}가지. 예: 10원 4개 중 2개 → 한 번에 {sum(each(10,4,[2]))}, 하나씩 {sum(each(10,4,[1,1]))}')
ok('R3 분모는 주문 수량이 아니라 확정 때 남은 수량', 66*1//3 == 22 and cum(66, 2, [1]) == [33], '3개 중 1개를 확정 전에 취소해 66원이 된 뒤 1개 반품: 주문 수량이면 22, 남은 수량이면 33')
def claw(orig, ledger, sub, want): return max(0, min(want, orig - ledger - sub))
o = 1000; l = s = 0; r = []
for want, bal in ((500, 500), (1000, 200), (1000, 1000)):       # 사진 삭제, 반품(잔액 200뿐, 부족분은 환불에서), 또 다른 원인
    x = claw(o, l, s, want); t = min(x, bal); l += t; s += x - t; r.append((t, x - t))
ok('R4 원인이 달라도 회수 + 대신 뺀 금액 ≤ 준 금액', l + s == o and r == [(500, 0), (200, 300), (0, 0)], r)

# ---------- 2. 동시 회수: 읽기와 쓰기를 섞은 모든 순서
def race(lock):
    worst = 0
    for order in set(itertools.permutations(['a', 'a', 'b', 'b'])):
        got = 0; seen = {}; held = None; q = list(order); wait = []
        def step(w):
            nonlocal got, held
            if w not in seen:
                if lock and held not in (None, w): return False
                held = w; seen[w] = got; return True
            got += max(0, min(700, 1000 - seen[w])); held = None; return True
        while q or wait:
            for w in list(wait):
                if step(w): wait.remove(w)
            if q:
                w = q.pop(0)
                if w in wait or not step(w): wait.append(w)
        worst = max(worst, got)
    return worst
ok('C1 회원 행을 잡지 않으면 1,000원에서 더 거둠 (결함 재현)', race(False) == 1400, race(False))
ok('C2 회원 행을 배타로 잡은 뒤 합계를 읽으면 1,000원까지만', race(True) == 1000, race(True))

# ---------- 3. 중복 방지 키
class L:
    def __init__(s): s.k = {}
    def put(s, key, amt):
        if key in s.k:
            if s.k[key] != amt: raise ValueError('같은 키, 다른 금액')
            return False
        s.k[key] = amt; return True
a = L(); a.put('ACCRUAL:REVIEW:7:1', 500)
ok('K1 일반 적립 재시도는 막고 베스트 추가 적립은 허용', not a.put('ACCRUAL:REVIEW:7:1', 500) and a.put('ADMIN:REVIEW_BEST:7:1', 3000) and not a.put('ADMIN:REVIEW_BEST:7:1', 3000))
b = L(); seq = lambda: 1 + sum(k.startswith('ACCRUAL:PURCHASE:9:') for k in b.k)
b.put(f'ACCRUAL:PURCHASE:9:{seq()}', 100); b.put(f'ACCRUAL:PURCHASE:9:{seq()}', 66); again = b.put(f'ACCRUAL:PURCHASE:9:{seq()}', 66)
ok('K2 순번을 "지금 최대 + 1"로 매기면 재시도가 새 행이 됨 (결함 재현)', again)
c = L(); c.put('ACCRUAL:PURCHASE:9', 100); k = 'ACCRUAL:PURCHASE:9:OOS:DLV_PICK:31:N1'
ok('K3 원인을 키에 넣으면 재시도가 막히고 다른 원인은 들어감', c.put(k, 66) and not c.put(k, 66) and c.put('ACCRUAL:PURCHASE:9:CLAIM_ITEM:5:1', 33))
d = L(); d.put('CLAWBACK:1:CLAIM_ITEM:5', 33)
try: d.put('CLAWBACK:1:CLAIM_ITEM:5', 34); lost = False
except ValueError: lost = True
ok('K4 한 신청 상품이 두 번에 나눠 도착하면 신청 상품 번호만으로는 두 번째 회수가 막힘 (결함 재현)', lost)
e = L()
ok('K5 승인 수량 누계를 붙이면 두 번 모두 들어가고 재시도는 막힘', e.put('CLAWBACK:1:CLAIM_ITEM:5:1', 33) and e.put('CLAWBACK:1:CLAIM_ITEM:5:2', 34) and not e.put('CLAWBACK:1:CLAIM_ITEM:5:2', 34))

# ---------- 4. 관리자 지급 한도
rows = []       # (회원, 원장 종류, 금액, 승인)
merged = {2: 1}
root = lambda m: merged.get(m, m)
def need(m, amt, wide): return amt + sum(x[2] for x in rows if not x[3] and ((root(x[0]) == root(m)) if wide else (x[0] == m and x[1] == 'POINT_GRANT'))) > 50000
rows += [(2, 'POINT_GRANT', 40000, False), (1, 'DEPOSIT_ADJUST', 30000, False)]
ok('G1 흡수된 계정과 예치금 조정을 세지 않으면 우회됨 (결함 재현)', not need(1, 20000, False))
ok('G2 합친 계정과 관리자가 주는 모든 돈을 함께 세면 승인 대상', need(1, 20000, True))
rows.clear(); ok('G3 경계: 정확히 기준 금액은 승인 없음, 1원 넘으면 승인', not need(1, 50000, True) and need(1, 50001, True))

# ---------- 5. 반복 검출 횟수
def detect(rows, key, run, amt, scope):
    cur = [r for r in rows if r['key'] == key]
    last = cur[-1] if cur else None
    if last and last['last'] == run: return                       # 같은 실행을 다시 처리
    if last and (last['st'] == 'OPEN' or (last['how'] == 'ACCEPTED' and last['amt'] == amt)):
        last.update(last=run, cnt=last['cnt'] + 1); last['st'] == 'OPEN' and last.update(amt=amt); return
    if last and last['scope'] == scope: return                    # 해결된 그 기간·파일을 다시 돌림
    rows.append(dict(key=key, first=run, last=run, cnt=1, first_amt=amt, amt=amt, st='OPEN', how=None, scope=scope, prev=cur and id(last), no=len(cur) + 1))
R = []
for run, amt, sc in ((1, 10, 'd1'), (1, 10, 'd1'), (2, 12, 'd1')): detect(R, 'X', run, amt, sc)
ok('D1 같은 실행의 재처리는 횟수를 늘리지 않고 처음 금액이 남음', len(R) == 1 and R[0]['cnt'] == 2 and R[0]['first_amt'] == 10 and R[0]['amt'] == 12)
R[0].update(st='DONE', how='FIXED'); detect(R, 'X', 3, 12, 'd1'); one = len(R) == 1; detect(R, 'X', 4, 12, 'd2')
ok('D2 해결한 기간을 다시 돌리면 재발이 아니고, 새 기간에 나오면 새 행 (앞 행의 조치는 그대로)', one and len(R) == 2 and R[1]['no'] == 2 and R[0]['how'] == 'FIXED' and R[0]['last'] == 2)
R[1].update(st='DONE', how='ACCEPTED'); detect(R, 'X', 5, 12, 'd3'); s1 = len(R); detect(R, 'X', 6, 13, 'd4')
ok('D3 인정한 차이는 금액이 같으면 횟수만, 다르면 새 행', s1 == 2 and R[1]['cnt'] == 2 and len(R) == 3)

# ---------- 6. 소멸·파기 배치: 아무 데서나 꺼지고 다시 돌림
def db():
    c = sqlite3.connect(':memory:', isolation_level=None)
    c.executescript("CREATE TABLE a(id INTEGER PRIMARY KEY, m INT, amt INT, rem INT CHECK(rem BETWEEN 0 AND amt), exp INT, chg INT, chk INT);"
                    "CREATE TABLE d(k TEXT PRIMARY KEY, m INT, aid INT, amt INT);")
    for i in range(1, 13): c.execute('INSERT INTO a VALUES(?,?,?,?,?,?,NULL)', (i, i % 3, 100, 0 if i % 4 == 0 else 100 - i, 10 if i % 2 else 99, 1))
    for i in (4, 8, 12): c.execute("INSERT INTO d VALUES(?,?,?,?)", (f'USE:{i}', i % 3, i, -100))
    for i in range(1, 13):
        if i % 4: c.execute("INSERT INTO d VALUES(?,?,?,?)", (f'USE:{i}', i % 3, i, -i))
    return c
class Stop(Exception): pass
def expire(c, today, stop):
    n = 0
    def tick():
        nonlocal n; n += 1
        if n == stop: raise Stop
    for (m,) in c.execute('SELECT DISTINCT m FROM a WHERE rem>0 AND exp<? ORDER BY m', (today,)).fetchall():
        c.execute('BEGIN')
        try:
            for i, rem in c.execute('SELECT id,rem FROM a WHERE m=? AND rem>0 AND exp<? ORDER BY id', (m, today)).fetchall():
                c.execute('INSERT INTO d VALUES(?,?,?,?)', (f'EXPIRE:{i}', m, i, -rem)); tick()
                c.execute('UPDATE a SET rem=0,chg=? WHERE id=?', (today, i)); tick()
            tick(); c.execute('COMMIT'); tick()
        except Stop: 
            if c.in_transaction: c.execute('ROLLBACK')
            raise
def runs(f, *x):       # 중단 지점을 하나씩 옮겨 가며 끝까지
    base = db(); f(base, *x, 0); want = sorted(base.execute('SELECT id,rem FROM a')), sorted(base.execute('SELECT k,amt FROM d')); good = True; stop = 1
    while stop < 60:
        c = db()
        try: f(c, *x, stop)
        except Stop: pass
        f(c, *x, 0); f(c, *x, 0)
        good &= (sorted(c.execute('SELECT id,rem FROM a')), sorted(c.execute('SELECT k,amt FROM d'))) == want; stop += 1
    return good, base
good, c = runs(expire, 50)
ok('B1 소멸: 어디서 꺼져도 다시 돌리면 같은 결과, 두 번 돌려도 그대로', good)
per = lambda c: all(amt + (c.execute('SELECT COALESCE(SUM(amt),0) FROM d WHERE aid=?', (i,)).fetchone()[0]) == rem for i, amt, rem in c.execute('SELECT id,amt,rem FROM a').fetchall())
tot = lambda c: c.execute('SELECT (SELECT COALESCE(SUM(amt),0) FROM a)+(SELECT COALESCE(SUM(amt),0) FROM d)').fetchone()[0] == c.execute('SELECT COALESCE(SUM(rem),0) FROM a').fetchone()[0]
ok('B2 파기 전에는 건별 식과 회원 합계 식이 모두 맞음', per(c) and tot(c))
c.execute('UPDATE d SET k="USE:multi" WHERE k="USE:4"'); c.execute('DELETE FROM a WHERE id=4')    # 적립 건만 지우고 여러 건을 함께 쓴 사용 행은 남음 (12-4 A)
ok('B3 적립 건만 지우면 회원 합계 식은 틀리고 건별 식은 맞음 (합계 식의 결함 재현)', per(c) and not tot(c))
def purge(c, now, grace, stop):
    n = 0
    for i, rem, chg, chk in c.execute('SELECT id,rem,chg,chk FROM a WHERE rem=0 ORDER BY id').fetchall():
        if chg + 5 > now: continue
        good = (100 + c.execute('SELECT COALESCE(SUM(amt),0) FROM d WHERE aid=?', (i,)).fetchone()[0]) == rem
        n += 1
        if n == stop: raise Stop
        if good or now >= chg + 5 + grace:
            c.execute('BEGIN'); c.execute("INSERT INTO d VALUES(?,?,?,0)", (f'PROOF:{i}:' + ('OK' if good else 'UNRESOLVED'), 0, -i)); c.execute('DELETE FROM a WHERE id=?', (i,))
            n += 1
            if n == stop: c.execute('ROLLBACK'); raise Stop
            c.execute('COMMIT')
res = []
for stop in range(0, 12):
    c = db(); c.execute("UPDATE d SET amt=-90 WHERE k='USE:8'")      # 8번은 틀린 건
    try: purge(c, 6, 0, stop)
    except Stop: pass
    purge(c, 6, 0, 0)
    res.append((c.execute('SELECT COUNT(*) FROM a WHERE rem=0').fetchone()[0], sorted(x[0] for x in c.execute("SELECT k FROM d WHERE k LIKE 'PROOF%'"))))
ok('B4 파기: 기록과 삭제가 한 트랜잭션이라 기록 없는 삭제가 없고, 어디서 꺼져도 결과가 같음', all(x == (0, ['PROOF:12:OK', 'PROOF:4:OK', 'PROOF:8:UNRESOLVED']) for x in res))
c = db(); c.execute("UPDATE d SET amt=-90 WHERE k='USE:8'"); purge(c, 5, 0, 0); before = c.execute('SELECT COUNT(*) FROM a WHERE rem=0').fetchone()[0]; purge(c, 6, 0, 0)
ok('B5 기한 전에는 모두 남고, 기한이 되면 틀린 건도 "미해결" 기록과 함께 지워짐 (보관 5년을 넘기지 않음)', before == 3 and c.execute('SELECT COUNT(*) FROM a WHERE rem=0').fetchone()[0] == 0)
print('실패', fail)
