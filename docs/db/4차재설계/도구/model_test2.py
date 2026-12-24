# 보완 검토와 이행 계획의 모형 시험 (SQLite와 파이썬). MySQL에서 확인한 것이 아니다.
import sys
from model_test_util import db, tryx
R = []
def ok(n, c, d=''): R.append((n, bool(c), d))
err = lambda x: str(x).startswith('ERR')

# B1 면제 배송비 키: 환불액이 0원이면 환불 요청이 없다 (WC-431)
def refund(item, waived):          # 1차 RefundRequestService.createWithdrawal과 같은 계산
    d = min(waived, item); return (item - d) or None, d
ok('B1 확인: 39,000원 반품은 36,000원 환불', refund(39000, 3000) == (36000, 3000))
ok('B1 결함: 2,500원 상품이면 환불 요청이 없는데 배송비 2,500원은 뺐음', refund(2500, 3000) == (None, 2500))
c = db('CREATE TABLE l(k TEXT UNIQUE, amt INT)')
ok('B1 후: 키를 주문 번호로 두면 환불 요청이 없어도 한 번만 들어감', tryx(c, "INSERT INTO l VALUES('DELIVERY_FEE:WAIVED:7',2500)") == 1 and err(tryx(c, "INSERT INTO l VALUES('DELIVERY_FEE:WAIVED:7',2500)")))

# B2 주문마다 돈의 식: 받은 돈 - 돌려준 돈 = 매출 원장 합계
rows = [('RECOGNITION', 39000), ('RECOGNITION', 29000), ('RETURN', -39000), ('DELIVERY_FEE', 3000)]
ok('B2 후: 68,000 - 36,000 = 상품 29,000 + 배송비 3,000', 68000 - 36000 == sum(a for _, a in rows))
ok('B2 전: 배송비 줄이 없으면 3,000원 차이', 68000 - 36000 - sum(a for e, a in rows if e != 'DELIVERY_FEE') == 3000)

# B3 월 잔액의 이월: 이번 달 월초가 앞 달 월말과 다르면 저장되지 않음
ddl = '''CREATE TABLE m(ty TEXT, ym TEXT, pym TEXT, o INT, d INT, c INT, UNIQUE(ty,ym), UNIQUE(ty,ym,c), CHECK(c=o+d),
 FOREIGN KEY(ty,pym,o) REFERENCES m(ty,ym,c))'''
c = db(ddl); c.execute("INSERT INTO m VALUES('DEP','202801',NULL,300,-20,280)")
ok('B3 전: 이달 증감만 보면 월초를 250으로 잘못 넣어도 식이 맞음 (250 + 10 = 260)', 250 + 10 == 260)
ok('B3 후: 앞 달 월말 280과 다른 월초는 저장되지 않음', err(tryx(c, "INSERT INTO m VALUES('DEP','202802','202801',250,10,260)")))
ok('B3 후: 맞는 월초는 저장됨', tryx(c, "INSERT INTO m VALUES('DEP','202802','202801',280,10,290)") == 1)
ok('B3 후: 다음 달이 생긴 뒤 앞 달 월말을 고치면 막힘', err(tryx(c, "UPDATE m SET d=-30,c=270 WHERE ym='202801'")))
ok('B3 남는 구멍: 앞 달 번호를 비우면 이월 검사를 피함 (첫 달만 비우는지 매일 검증이 봐야 함)', tryx(c, "INSERT INTO m VALUES('DEP','202803',NULL,999,0,999)") == 1)

# B4 원장이 지워진 뒤에도 잔액을 설명
ledger = [('202801', 300), ('202801', -20), ('202802', 10)]
kept = [x for x in ledger if x[0] != '202801']
ok('B4: 1월 원장을 지우면 전체 합계(10)와 월말(290)은 달라짐', sum(a for _, a in kept) != 290)
ok('B4 후: 지우기 전에 남긴 1월 월말 280 + 남은 원장 10 = 290', 280 + sum(a for _, a in kept) == 290)

# B5 불일치: 다시 찾음과 재발 (WC-424, PYC-234)
ddl = "CREATE TABLE x(id INTEGER PRIMARY KEY, k TEXT, st TEXT, how TEXT, amt INT, cnt INT, sn INT, prev INT UNIQUE); CREATE UNIQUE INDEX u ON x((CASE WHEN st IN ('OPEN','IN_PROGRESS') THEN k END))"
def detect(c, k, amt):
    r = c.execute("SELECT id,st,how,amt,sn FROM x WHERE k=? ORDER BY sn DESC LIMIT 1", (k,)).fetchone()
    if r is None: c.execute("INSERT INTO x(k,st,amt,cnt,sn) VALUES(?,'OPEN',?,1,1)", (k, amt)); return 'NEW'
    if r[1] in ('OPEN', 'IN_PROGRESS'): c.execute('UPDATE x SET amt=?,cnt=cnt+1 WHERE id=?', (amt, r[0])); return 'SEEN'
    if r[2] == 'ACCEPTED' and r[3] == amt: c.execute('UPDATE x SET cnt=cnt+1 WHERE id=?', (r[0],)); return 'ACCEPTED'
    c.execute("INSERT INTO x(k,st,amt,cnt,sn,prev) VALUES(?,'OPEN',?,1,?,?)", (k, amt, r[4]+1, r[0])); return 'RECUR'
c = db(ddl); got = [detect(c, 'A', 20000), detect(c, 'A', 20000)]
c.execute("UPDATE x SET st='RESOLVED',how='OUR_RECORD_FIXED'"); got += [detect(c, 'A', 20000), detect(c, 'A', 20000)]
ok('B5 후: 처음, 다시 찾음, 해결 뒤 재발, 다시 찾음', got == ['NEW', 'SEEN', 'RECUR', 'SEEN'] and c.execute('SELECT COUNT(*) FROM x').fetchone()[0] == 2, str(got))
c.execute("UPDATE x SET st='RESOLVED',how='ACCEPTED' WHERE sn=2")
ok('B5 후: 인정한 차이는 금액이 같으면 다시 열지 않고, 달라지면 재발', [detect(c, 'A', 20000), detect(c, 'A', 25000)] == ['ACCEPTED', 'RECUR'])
ok('B5 후: 열린 같은 불일치 두 줄은 저장되지 않음', err(tryx(c, "INSERT INTO x(k,st,amt,cnt,sn) VALUES('A','OPEN',1,1,9)")))

# B6 은행이 돌려보낸 송금 뒤 다시 보냄 (WC-432, WC-422)
c = db("CREATE TABLE b(id INTEGER PRIMARY KEY, dir TEXT, st TEXT, t TEXT); CREATE UNIQUE INDEX u ON b((CASE WHEN dir='W' AND st='MATCHED' THEN t END))")
c.execute("INSERT INTO b(dir,st,t) VALUES('W','MATCHED','SP:9')")
ok('B6 결함: 반송된 첫 출금이 맞음으로 남으면 정상 재송금이 차이로 나옴', err(tryx(c, "INSERT INTO b(dir,st,t) VALUES('W','MATCHED','SP:9')")))
c.execute("UPDATE b SET st='RETURNED' WHERE id=1"); c.execute("INSERT INTO b(dir,st,t) VALUES('D','RETURNED','SP:9')")
ok('B6 후: 반송으로 묶으면 재송금이 맞춰지고, 세 번째 송금은 막힘', tryx(c, "INSERT INTO b(dir,st,t) VALUES('W','MATCHED','SP:9')") == 1 and err(tryx(c, "INSERT INTO b(dir,st,t) VALUES('W','MATCHED','SP:9')")))
import re
P = {'RT': r'^RT[0-9]{4}-[0-9]{4,}(-[2-9])?$', 'SP': r'^SP[0-9]{4}-[0-9]{4,}(-[2-9])?$'}
ok('B6 후: 앞 글자를 표마다 검사하면 다른 종류의 번호가 들어가지 못함', re.match(P['SP'], 'SP2701-0012-2') and not re.match(P['RT'], 'SP2701-0012'))

# B7 음수의 두 종류 (WC-425, IC-551)
c = db('CREATE TABLE s(o INT, d INT, c INT, oa INT, da INT, ca INT, CHECK(c=o+d), CHECK(ca=oa+da), CHECK(c>=0), CHECK(ca>=0), CHECK(c>0 OR ca=0))')
ok('B7 후: 월 변화 -15는 저장, 월말 85', tryx(c, 'INSERT INTO s VALUES(100,-15,85,1000000,-150000,850000)') == 1)
ok('B7 후: 월말 재고 -5는 저장되지 않음', err(tryx(c, 'INSERT INTO s VALUES(10,-15,-5,100000,-150000,-50000)')))
ok('B7 후: 수량은 남는데 금액만 음수가 되는 정정도 막힘 (100장 × 1,000원에서 10장 × 20,000원을 뺌)', err(tryx(c, 'INSERT INTO s VALUES(100,-10,90,100000,-200000,-100000)')))

# B8 이행 재실행: 같은 키라 두 번 들어가지 않고, 중간에 끊겨도 이어짐
c = db('CREATE TABLE l(k TEXT UNIQUE, amt INT)'); src = [(f'RECOGNIZE:{i}', 1000+i) for i in range(100)]
def load(upto):
    n = 0
    for k, a in src[:upto]: n += c.execute('INSERT OR IGNORE INTO l VALUES(?,?)', (k, a)).rowcount
    return n
ok('B8 후: 60건에서 끊긴 뒤 다시 돌리면 40건만 더해지고 합계가 맞음', load(60) == 60 and load(100) == 40 and load(100) == 0 and c.execute('SELECT SUM(amt) FROM l').fetchone()[0] == sum(a for _, a in src))
c.execute("UPDATE l SET amt=1 WHERE k='RECOGNIZE:5'")
diff = [k for k, a in src if c.execute('SELECT amt FROM l WHERE k=?', (k,)).fetchone()[0] != a]
ok('B8 후: 건수가 같아도 금액이 다르면 키별 비교로 찾음', diff == ['RECOGNIZE:5'])

for n, o, d in R: print('통과' if o else '실패', '|', n, ('| ' + d) if d else '')
print(f'{sum(o for _, o, _ in R)}/{len(R)}'); sys.exit(0 if all(o for _, o, _ in R) else 1)
