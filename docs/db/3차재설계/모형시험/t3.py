#!/usr/bin/env python3
# 3차 재설계 모형 시험 (9번 세션). SQLite와 순서 전수 나열만 쓴다. MySQL의 잠금·격리는 확인하지 못한다.
# 실행: python3 docs/db/3차재설계/모형시험/t3.py
import os, sys, re, sqlite3, itertools, random, contextlib, io
sys.dont_write_bytecode = True
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '../도구'))
import gen
R = []
def ok(n, c): R.append((n, bool(c)))
def rej(db, sql, *a):
    try:
        db.execute(sql, a); return False
    except sqlite3.IntegrityError: return True
def DB(s):
    d = sqlite3.connect(':memory:', isolation_level=None); d.execute('PRAGMA foreign_keys=ON'); d.executescript(s); return d
def orders(*seqs):  # 여러 작업의 단계를 섞는 모든 순서
    n = [i for i, s in enumerate(seqs) for _ in s]
    for p in sorted(set(itertools.permutations(n))):
        it = [iter(s) for s in seqs]; yield [next(it[i]) for i in p]

# T0. 50개 테이블을 실제로 만들어 본다 (칸 이름, 겹침, NOT NULL)
d = DB(''); n = 0
for t in gen.D:
    cs = [f"{c[1]} {re.sub('AUTO_INCREMENT', '', c[3])}{' NOT NULL' if c[4] == 'N' else ''}" for c in t['cols']]
    d.execute(f"CREATE TABLE {t['t']} ({', '.join(cs)})"); n += 1
ok(f'T0 테이블 {n}개 생성', n == 50 and not gen.ERR)

# T1. 기능성 표시: 내린 뒤 다시 올리기
d = DB("CREATE TABLE o(s,c,del,UNIQUE(s,c)); CREATE TABLE w(s,c,st,del); CREATE UNIQUE INDEX u ON w(s,c) WHERE del IS NULL AND st<>'STOPPED';")
d.execute("INSERT INTO o VALUES(1,'WATERPROOF','2026-12-01')"); ok('T1 지금 구조는 다시 올리기를 막음(결함 재현)', rej(d, "INSERT INTO o VALUES(1,'WATERPROOF',NULL)"))
d.execute("INSERT INTO w VALUES(1,'WATERPROOF','STOPPED',NULL)"); d.execute("INSERT INTO w VALUES(1,'WATERPROOF','DRAFT',NULL)")
ok('T1 새 구조는 다시 올릴 수 있고 살아 있는 것은 하나', rej(d, "INSERT INTO w VALUES(1,'WATERPROOF','DRAFT',NULL)"))

# T2. 광고 플랫폼 제공: 다시 동의해 보내도 삭제 증빙이 남는가
d = DB("CREATE TABLE o(m,v,t,shared,conf,UNIQUE(m,v,t)); CREATE TABLE w(m,v,t,sn,st,shared,conf,UNIQUE(m,v,t,sn)); CREATE UNIQUE INDEX u ON w(m,v,t) WHERE st<>'DELETED';")
d.execute("INSERT INTO o VALUES(1,1,1,'2026-01','2026-06')")
d.execute("INSERT INTO o VALUES(1,1,1,'2026-09',NULL) ON CONFLICT(m,v,t) DO UPDATE SET shared=excluded.shared, conf=NULL")
ok('T2 지금 구조는 삭제 증빙을 잃음(결함 재현)', d.execute('SELECT count(*) FROM o WHERE conf IS NOT NULL').fetchone()[0] == 0)
d.execute("INSERT INTO w VALUES(1,1,1,1,'DELETED','2026-01','2026-06')"); d.execute("INSERT INTO w VALUES(1,1,1,2,'SHARED','2026-09',NULL)")
ok('T2 새 구조는 증빙이 남고 열린 회차는 하나', d.execute("SELECT conf FROM w WHERE sn=1").fetchone()[0] == '2026-06' and rej(d, "INSERT INTO w VALUES(1,1,1,3,'SHARED','x',NULL)"))

# T3. 검색 색인: 수정(1)과 삭제(2)를 두 처리기가 나눠 잡음
def idx(guard):
    bad = tot = 0
    for o in orders([('send', 1, 'UP')], [('send', 2, 'DEL')], [('send', 1, 'UP')]):  # 1번은 잠금 만료로 두 번 보냄
        ver, doc = 0, None
        for _, v, e in o:
            if guard and v < ver: continue
            ver, doc = max(ver, v), ('있음' if e == 'UP' else None)
        tot += 1; bad += doc is not None
    return bad, tot
a, b = idx(False), idx(True); ok(f'T3 버전 비교 없으면 지운 상품이 되살아남 {a}', a[0] > 0); ok(f'T3 버전 비교가 있으면 {b}', b[0] == 0)

# T4. 편입 결과: 옛 계산이 새 계산을 덮는가. 규칙 v1 → v2, 처리기 A(근거 1), B(근거 2)
def mapp(mode):
    bad = tot = 0
    A, B = [('r', 'A'), ('w', 'A')], [('v2',), ('r', 'B'), ('w', 'B')]
    for o in orders(A, B):
        rule, seen, res, src = 'v1', {}, None, 0; valid = True
        for s in o:
            if s[0] == 'v2': rule = 'v2'
            elif s[0] == 'r': seen[s[1]] = rule
            else:
                k = {'A': 1, 'B': 2}[s[1]]
                if mode and k < src: continue
                res, src = seen[s[1]], k
        tot += 1; bad += res != 'v2'
    return bad, tot
a, b = mapp(0), mapp(1); ok(f'T4 비교 없으면 옛 규칙 결과가 남음 {a}', a[0] > 0); ok(f'T4 근거 번호를 비교하면 {b}', b[0] == 0)

# T5. 신고: 기각 뒤 리뷰가 바뀌면 다시 신고
d = DB('CREATE TABLE o(r,m,PRIMARY KEY(r,m)); CREATE TABLE w(r,m,e,t,UNIQUE(r,m,e,t));')
d.execute('INSERT INTO o VALUES(1,1)'); ok('T5 지금 구조는 다시 신고 불가(결함 재현)', rej(d, 'INSERT INTO o VALUES(1,1)'))
d.execute("INSERT INTO w VALUES(1,1,0,'BODY')"); d.execute("INSERT INTO w VALUES(1,1,1,'BODY')"); ok('T5 새 구조는 내용이 바뀌면 가능, 같으면 한 번', rej(d, "INSERT INTO w VALUES(1,1,1,'BODY')"))

# T6. 리뷰 ↔ 노출 제한 순환 FK와 상태 CHECK
d = DB("""CREATE TABLE rv(id INTEGER PRIMARY KEY, st TEXT NOT NULL, cur INT, CHECK((st IN('HIDDEN','DELETED_BY_ADMIN'))=(cur IS NOT NULL)), FOREIGN KEY(cur,id) REFERENCES md(id,rid));
CREATE TABLE md(id INTEGER PRIMARY KEY, rid INT NOT NULL REFERENCES rv(id), sn INT, reason TEXT, hid TEXT NOT NULL, tend TEXT, obj TEXT, st TEXT NOT NULL,
 UNIQUE(rid,sn), UNIQUE(id,rid), CHECK((reason='TEMP')=(tend IS NOT NULL)), CHECK(tend IS NULL OR tend<=date(hid,'+30 day')));
CREATE UNIQUE INDEX a ON md(rid) WHERE st='ACTIVE';""")
d.execute("INSERT INTO rv VALUES(1,'PUBLISHED',NULL),(2,'PUBLISHED',NULL)")
d.execute("INSERT INTO md VALUES(1,1,1,'TEMP','2026-12-01','2026-12-31','첫 이의','ACTIVE')"); d.execute("UPDATE rv SET st='HIDDEN',cur=1 WHERE id=1")
ok('T6 다른 리뷰의 제한을 가리키지 못함', rej(d, "UPDATE rv SET st='HIDDEN',cur=1 WHERE id=2"))
ok('T6 숨김인데 제한이 없으면 거부', rej(d, "UPDATE rv SET cur=NULL WHERE id=1"))
ok('T6 진행 중 제한은 하나', rej(d, "INSERT INTO md VALUES(2,1,2,'SPAM','2026-12-05',NULL,NULL,'ACTIVE')"))
ok('T6 임시조치 31일은 거부', rej(d, "INSERT INTO md VALUES(3,2,1,'TEMP','2026-12-01','2027-01-01',NULL,'ACTIVE')"))
d.execute("UPDATE rv SET st='PUBLISHED',cur=NULL WHERE id=1"); d.execute("UPDATE md SET st='RESTORED' WHERE id=1")
d.execute("INSERT INTO md VALUES(2,1,2,'SPAM','2026-12-05',NULL,'둘째 이의','ACTIVE')"); d.execute("UPDATE rv SET st='HIDDEN',cur=2 WHERE id=1")
ok('T6 두 번째 숨김 뒤에도 첫 이의가 남음', d.execute('SELECT group_concat(obj) FROM md WHERE rid=1').fetchone()[0].count('이의') == 2)

# T7. 상품 알림: 두 배치가 같은 신청을 잡음 / 옛 발송 결과가 늦게 옴
def noti(guard):
    bad = tot = 0
    for o in orders([('read', 'A'), ('send', 'A')], [('read', 'B'), ('send', 'B')]):
        st, seen, sent = 'WAIT', {}, 0
        for k, w in o:
            if k == 'read': seen[w] = st
            elif seen[w] == 'WAIT' and (not guard or st == 'WAIT'): st = 'REQ'; sent += 1
        tot += 1; bad += sent > 1
    return bad, tot
a, b = noti(0), noti(1); ok(f'T7 상태 조건이 없으면 두 번 발송 {a}', a[0] > 0); ok(f'T7 상태 조건 UPDATE면 {b}', b[0] == 0)
d = DB('CREATE TABLE q(id INT, st, send INT, sent_at)'); d.execute("INSERT INTO q VALUES(1,'WAITING',NULL,NULL)")  # 다시 신청해 비운 상태
ok('T7 옛 발송(77)의 늦은 결과는 0행', d.execute("UPDATE q SET st='SENT',sent_at='t' WHERE id=1 AND send=77").rowcount == 0)

# T8. 문의 법정 요구: 업무 구분 복합 FK
d = DB("""CREATE TABLE q(id INTEGER PRIMARY KEY, k TEXT NOT NULL, st TEXT, due TEXT, UNIQUE(id,k), CHECK(due IS NULL OR st IN('RECEIVED','IN_PROGRESS')));
CREATE TABLE l(id INTEGER PRIMARY KEY, k TEXT NOT NULL CHECK(k IN('PRIVACY_REQUEST','RIGHTS_INFRINGEMENT')), ldue TEXT NOT NULL, FOREIGN KEY(id,k) REFERENCES q(id,k));""")
d.execute("INSERT INTO q VALUES(1,'GENERAL','RECEIVED','a'),(2,'PRIVACY_REQUEST','RECEIVED','2026-12-20')")
ok('T8 일반 문의에는 붙지 못함', rej(d, "INSERT INTO l VALUES(1,'PRIVACY_REQUEST','x')") and rej(d, "INSERT INTO l VALUES(1,'GENERAL','x')"))
d.execute("INSERT INTO l VALUES(2,'PRIVACY_REQUEST','2026-12-20')"); d.execute("UPDATE q SET st='WAITING_CUSTOMER',due=NULL WHERE id=2")
ok('T8 답변 대기 중에도 법정 기한이 남음', d.execute('SELECT ldue FROM l WHERE id=2').fetchone()[0] == '2026-12-20')

# T9. 최근 본 상품 → 선호 점수: 재시도해도 두 번 더하지 않음
def pref(new):
    rnd = random.Random(9); view = app = score = 0
    for _ in range(3000):
        if rnd.random() < .6: view += 1; n = 1
        dlt = (view - app) if new else (1 if view else 0)
        if rnd.random() < .5: score += dlt; app = view if new else app   # 반영 (재시도로 같은 조회를 또 처리할 수 있음)
    score += (view - app) if new else 0
    return score == view
ok('T9 표시가 없으면 점수가 어긋남(결함 재현)', not pref(False)); ok('T9 반영한 횟수를 적으면 맞음', pref(True))

# T10. 검색 사전: 보내는 사이 고침
def dic(guard):
    bad = tot = 0
    for o in orders(['read', 'send', 'mark'], ['edit']):
        ver, sent, engine, st = 1, 0, 0, 'PENDING'
        for s in o:
            if s == 'read': sent = ver
            elif s == 'send': engine = sent
            elif s == 'edit': ver += 1; st = 'PENDING'
            elif not guard or ver == sent: st = 'APPLIED'
        tot += 1; bad += st == 'APPLIED' and engine != ver
    return bad, tot
a, b = dic(0), dic(1); ok(f'T10 버전 비교가 없으면 반영됐다고 잘못 표시 {a}', a[0] > 0); ok(f'T10 비교하면 {b}', b[0] == 0)

# T11. 섹션 아이템: 기획전 종료가 당긴 노출 종료를 MD 저장이 되돌림
def item(bump):
    bad = tot = 0
    for o in orders(['open', 'save'], ['end']):
        end, ver, seen = '12-31', 0, None
        for s in o:
            if s == 'open': seen = (end, ver)
            elif s == 'end': end = '12-24'; ver += bump
            elif seen[1] == ver: end = seen[0]; ver += 1
        tot += 1; bad += end != '12-24'
    return bad, tot
a, b = item(0), item(1); ok(f'T11 종료가 행 버전을 안 올리면 끝난 배너가 되살아남 {a}', a[0] > 0); ok(f'T11 올리면 {b}', b[0] == 0)

# T12. 앱 버전 순서 값, 권장·최소 하나씩
o = lambda v: sum(int(x) * m for x, m in zip(v.split('.'), (1000000, 1000, 1)))
rnd = random.Random(1); vs = ['.'.join(str(rnd.randint(0, 999)) for _ in range(3)) for _ in range(3000)]
ok('T12 문자 비교는 2.10.0 < 2.9.0으로 틀림', '2.10.0' < '2.9.0'); ok('T12 순서 값은 숫자 비교와 3,000개 모두 같음', sorted(vs, key=o) == sorted(vs, key=lambda v: tuple(map(int, v.split('.')))))
d = DB("CREATE TABLE a(os,ver,rec); CREATE UNIQUE INDEX u ON a(os) WHERE rec='Y';"); d.execute("INSERT INTO a VALUES('IOS','2.3.0','Y')")
ok('T12 권장 버전은 운영체제마다 하나', rej(d, "INSERT INTO a VALUES('IOS','2.4.0','Y')"))

# T13. 도움돼요 수 모아 반영: 누름·취소·제외와 배치를 무작위로 섞음
def helpful(seed):
    rnd = random.Random(seed); rows = {}; cnt = 0
    for _ in range(2000):
        m = rnd.randrange(40)
        if rnd.random() < .8:
            r = rows.setdefault(m, dict(y=False, ex=False, ap=False, dirty=True)); r['y'] = not r['y']; r['dirty'] = True
            if rnd.random() < .05: r['ex'] = not r['ex']
        else:
            for r in rows.values():
                if r['dirty'] and rnd.random() < .7:
                    w = r['y'] and not r['ex']; cnt += w - r['ap']; r['ap'] = w; r['dirty'] = False
    for r in rows.values(): w = r['y'] and not r['ex']; cnt += w - r['ap']; r['ap'] = w
    return cnt == sum(r['y'] and not r['ex'] for r in rows.values())
ok('T13 200회 모두 실제 수와 같음', all(helpful(s) for s in range(200)))

# T14. 리뷰 적립: 두 번 지급, 회수 금액
d = DB('CREATE TABLE w(k UNIQUE, amt INT, tgt INT DEFAULT 0, rev INT DEFAULT 0, CHECK(tgt BETWEEN 0 AND amt), CHECK(rev BETWEEN 0 AND tgt))')
d.execute("INSERT INTO w(k,amt) VALUES('REVIEW:1:PHOTO:1',1000)"); ok('T14 같은 적립은 한 번', rej(d, "INSERT INTO w(k,amt) VALUES('REVIEW:1:PHOTO:1',1000)"))
d.execute("UPDATE w SET tgt=500,rev=300"); ok('T14 대상보다 많이 회수하지 못함', rej(d, 'UPDATE w SET rev=600'))

# T15. 노출 대상 판정: 제외 우선, 포함 행이 없으면 모두
def seen(rows, a): return not any(i == 'X' and x in a for i, x in rows) and (not any(i == 'I' for i, _ in rows) or any(i == 'I' and x in a for i, x in rows))
ok('T15 임직원만 제외', seen([('X', 'EMP')], {'MEMBER'}) and not seen([('X', 'EMP')], {'MEMBER', 'EMP'})); ok('T15 VIP 포함 + 임직원 제외', seen([('I', 'VIP'), ('X', 'EMP')], {'VIP'}) and not seen([('I', 'VIP'), ('X', 'EMP')], {'VIP', 'EMP'}) and not seen([('I', 'VIP')], {'GOLD'}))

# T16. 스타일 원단: 컬러마다 혼용률이 다른 옷
d = DB('CREATE TABLE o(s,p,part,f,PRIMARY KEY(s,p,part,f)); CREATE TABLE w(s,c,p,part,f); CREATE UNIQUE INDEX u ON w(s,COALESCE(c,0),p,part,f);')
d.execute("INSERT INTO w VALUES(1,10,1,'SHELL',100),(1,11,1,'SHELL',200)")
ok('T16 컬러별 원단을 담고 같은 줄은 한 번(컬러 NULL도)', d.execute("INSERT INTO w VALUES(1,NULL,1,'LINING',300)") and rej(d, "INSERT INTO w VALUES(1,NULL,1,'LINING',300)"))

# T17. 리뷰 적립의 잠금 순서: FK로 잡히는 회원·정의까지 넣고 교착이 나는 순서가 있는지 모두 찾음
def dead(txs):
    todo, seen = [(0,) * len(txs)], set()
    while todo:
        p = todo.pop()
        if p in seen: continue
        seen.add(p); nxt = []
        for i, t in enumerate(txs):
            if p[i] == len(t): continue
            r, m = t[p[i]]
            held = [x for j, u in enumerate(txs) if j != i and p[j] < len(u) for x in u[:p[j]] if x[0] == r]  # 끝난 트랜잭션은 잠금을 놓음
            if all(m == x[1] == 'S' for x in held): nxt.append(p[:i] + (p[i] + 1,) + p[i + 1:])
        if not nxt and any(p[i] < len(t) for i, t in enumerate(txs)): return True
        todo += nxt
    return False
order, admin = [('회원', 'X'), ('규칙', 'X')], [('정의', 'X'), ('규칙', 'X')]
old = [('리뷰', 'X'), ('규칙', 'X'), ('회원', 'S'), ('정의', 'S')]; new = [('회원', 'X'), ('리뷰', 'X'), ('정의', 'S'), ('규칙', 'X'), ('회원', 'S'), ('정의', 'S')]
ok('T17 처음 순서는 주문 생성·관리자 저장과 각각 교착', dead([old, order]) and dead([old, admin]))
ok('T17 고친 순서는 셋을 함께 돌려도 교착 없음', not dead([new, new, order, admin]))

pay, claim = [('주문', 'X'), ('회원', 'X')], [('회원', 'X'), ('주문', 'X')]
ok('T17 결제(주문→회원)와 클레임 설계(회원→주문)는 교착', dead([pay, claim]) and not dead([pay, pay]))

# T18. 문의 파기와 노출 제한: 3년 뒤 문의 번호를 비울 수 있는가. 숨긴 리뷰를 지울 수 있는가
for nm, ck, want in (('처음 초안은 파기가 막힘(결함 재현)', "reason<>'TEMP' OR inq IS NOT NULL", True), ('고친 초안은 끝난 임시조치만 비움', "NOT(reason='TEMP' AND st='ACTIVE') OR inq IS NOT NULL", False)):
    d = DB(f"CREATE TABLE q(id INTEGER PRIMARY KEY); CREATE TABLE md(id INTEGER PRIMARY KEY, reason, st, inq INT REFERENCES q(id), CHECK({ck}));")
    d.execute("INSERT INTO q VALUES(1),(2)"); d.execute("INSERT INTO md VALUES(1,'TEMP','RESTORED',1),(2,'TEMP','ACTIVE',2)")
    ok('T18 ' + nm, rej(d, 'UPDATE md SET inq=NULL WHERE id=1') == want and rej(d, 'UPDATE md SET inq=NULL WHERE id=2'))
d = DB("""CREATE TABLE rv(id INTEGER PRIMARY KEY, st TEXT, cur INT REFERENCES md(id), CHECK((st='HIDDEN')=(cur IS NOT NULL))); CREATE TABLE md(id INTEGER PRIMARY KEY, rid INT REFERENCES rv(id));
INSERT INTO rv VALUES(1,'PUBLISHED',NULL); INSERT INTO md VALUES(1,1); UPDATE rv SET st='HIDDEN',cur=1;""")
stuck = rej(d, 'DELETE FROM md') and rej(d, 'DELETE FROM rv') and rej(d, 'UPDATE rv SET cur=NULL')
d.execute("UPDATE rv SET st='PURGING',cur=NULL"); d.execute('DELETE FROM md'); d.execute('DELETE FROM rv')
ok('T18 숨긴 리뷰는 그냥 지울 수 없고, 파기 중으로 바꾼 뒤에는 지워짐', stuck)

# T19. 주문 파기와 문의: 연결을 끊고 구조적 기록만 남김. 허용하지 않은 항목은 저장되지 않음
import json
OKEY = {'expiredDt', 'purgedDt', 'paymentFailureCd', 'salesChannelCd'}
d = DB("""CREATE TABLE o(id INTEGER PRIMARY KEY, no, nm); CREATE TABLE q(id INTEGER PRIMARY KEY, st, oid INT REFERENCES o(id));
CREATE TABLE m(id INTEGER PRIMARY KEY, qid INT REFERENCES q(id), ev, js); INSERT INTO o VALUES(1,'20261201-ABCDEF','김하늘'),(2,'20261201-XYZXYZ','이바다'); INSERT INTO q VALUES(1,'IN_PROGRESS',1),(2,'CLOSED',1);""")
ok('T19 문의를 모르면 주문 파기가 막힘(결함 재현)', rej(d, 'DELETE FROM o WHERE id=1'))
def purge(oid, js):
    if set(js) - OKEY: raise ValueError('허용하지 않은 항목')
    d.execute('BEGIN')
    for (q,) in d.execute('SELECT id FROM q WHERE oid=? ORDER BY id', (oid,)).fetchall():
        d.execute("INSERT INTO m(qid,ev,js) VALUES(?,'UNPAID_ORDER_PURGED',?)", (q, json.dumps(js)))
    d.execute('UPDATE q SET oid=NULL WHERE oid=?', (oid,)); d.execute('DELETE FROM o WHERE id=?', (oid,)); d.execute('COMMIT')
purge(1, dict(expiredDt='2026-12-01', purgedDt='2027-01-01', paymentFailureCd='PG_DECLINED', salesChannelCd='PC'))
ok('T19 진행 중이든 끝났든 같은 날 지우고 기록이 문의마다 하나', d.execute('SELECT count(*) FROM o').fetchone()[0] == 1 and d.execute('SELECT count(DISTINCT qid) FROM m').fetchone()[0] == 2)
allm = str(d.execute('SELECT js FROM m').fetchall()); ok('T19 남은 기록에 주문번호·이름이 없음', 'ABCDEF' not in allm and '김하늘' not in allm)
try: purge(2, dict(orderNo='20261201-XYZXYZ')); no = False
except ValueError: no = True
ok('T19 주문번호를 넣으면 거절하고 주문도 그대로', no and d.execute('SELECT count(*) FROM o').fetchone()[0] == 1)

# T20. 원장이 지워진 뒤의 대조: 정상·위반·미검증
def judge(rw, led, today, mark=None):  # rw (지급액, 지급 연도, 회수액, 회수 연도), led {'g': 금액, 'r': 금액}
    g, gy, r, ry = rw; need = {'g': g, **({'r': r} if r else {})}; last = max(gy, ry or gy)
    if any(led[k] != need.get(k) for k in led): return '위반'
    if set(led) == set(need): return '정상'
    if today < last + 5 or mark == 'MISMATCHED': return '위반'
    return '정상(파기 전 확인)' if mark == 'MATCHED' else '미검증'
ok('T20 기록이 없다는 이유로 정상이 되지 않음', [judge((1000, 2027, 0, None), {}, y, m) for y, m in ((2029, None), (2033, None), (2033, 'MATCHED'), (2033, 'MISMATCHED'))] == ['위반', '미검증', '정상(파기 전 확인)', '위반'])
ok('T20 한쪽만 남으면 미검증, 금액이 다르면 위반', judge((1000, 2027, 300, 2028), {'g': 1000}, 2034) == '미검증' and judge((1000, 2027, 300, 2028), {'r': 200}, 2034) == '위반')

# T21. 적립 키에 정책 번호가 있으면 정책이 바뀔 때 같은 리뷰에 두 번 적립
d = DB("CREATE TABLE l(k UNIQUE); CREATE TABLE w(rv,ty,st,k UNIQUE); CREATE UNIQUE INDEX a ON w(rv) WHERE ty IN('WRITE','PHOTO') AND st<>'REVOKED';")
d.execute("INSERT INTO l VALUES('ACCRUAL:EVENT:501:1:1')"); d.execute("INSERT INTO w VALUES(1,'WRITE','GRANTED','ACCRUAL:EVENT:501:1:1')")
ok('T21 원장 키만으로는 다른 정책의 두 번째 적립을 못 막음(결함 재현)', not rej(d, "INSERT INTO l VALUES('ACCRUAL:EVENT:502:1:1')"))
two = rej(d, "INSERT INTO w VALUES(1,'WRITE','GRANTED','ACCRUAL:EVENT:502:1:1')"); d.execute("UPDATE w SET st='REVOKED'"); d.execute("INSERT INTO w VALUES(1,'WRITE','GRANTED','ACCRUAL:EVENT:501:1:2')")
ok('T21 리뷰마다 살아 있는 작성 적립 하나로 막고, 회수 뒤 재적립은 됨', two)

# T22. 회수: 원인이 다른 두 회수의 합이 준 금액을 넘지 않고, 같은 원인은 한 번
def claw(events, by_cause, cap):
    grant, keys, out, n = 1000, set(), 0, 0
    for cause, want in events:
        n += 1; k = f'CLAWBACK:77:{cause}' if by_cause else f'CLAWBACK:77:{n}'
        if k in keys: continue
        amt = min(want, grant - out) if cap else want
        if amt > 0: keys.add(k); out += amt
    return out
ev = [('PHOTO_REMOVED:1', 500), ('CLAIM_ITEM:9', 1000), ('CLAIM_ITEM:9', 1000)]  # 사진 삭제 → 반품 → 반품을 다시 처리
ok('T22 순번 키는 같은 반품을 두 번 거두고, 원인 키만으로도 준 금액을 넘음(결함 재현)', claw(ev, 0, 0) == 2500 and claw(ev, 1, 0) == 1500)
ok('T22 원인 키 + 남은 금액까지만 거두면 어떤 순서든 1,000원', all(claw(p, 1, 1) == 1000 for p in itertools.permutations(ev)))

for n, c in R: print('통과' if c else '실패', n)
print(f'{sum(c for _, c in R)}/{len(R)}'); sys.exit(any(not c for _, c in R))
