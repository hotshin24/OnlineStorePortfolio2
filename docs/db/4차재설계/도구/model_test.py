# 4차 재설계 초안의 모형 시험 (SQLite 메모리 DB와 파이썬 계산). 지금 설계에서 문제가 나는지(전), 초안에서 막히는지(후)를 본다.
# MySQL에서 확인한 것이 아니다. 잠금 대기·교착은 이 시험으로 확인할 수 없다.
import sqlite3, sys
from decimal import Decimal as D, ROUND_DOWN, ROUND_HALF_UP
R = []
def ok(name, cond, detail=''): R.append((name, bool(cond), detail))
def db(sql):
    c = sqlite3.connect(':memory:', isolation_level=None); c.execute('PRAGMA foreign_keys=ON'); c.executescript(sql); return c
def tryx(c, sql, a=()):
    try: return c.execute(sql, a).rowcount
    except sqlite3.IntegrityError as e: return 'ERR ' + str(e)

# M1 앞 달 정정이 이번 달 순액으로 (WC-425, IC-601)
c = db('CREATE TABLE a(q INT CHECK(q>=0)); CREATE TABLE b(q INT)')
ok('M1 전: 이번 달 입고 5, 앞 달 정정 -20이면 월 입고 -15가 저장되지 않음', str(tryx(c, 'INSERT INTO a VALUES(5-20)')).startswith('ERR'))
ok('M1 후: 저장되고 월초 100 - 15 = 월말 85로 검산됨', tryx(c, 'INSERT INTO b VALUES(5-20)') == 1 and 100 + c.execute('SELECT q FROM b').fetchone()[0] == 85)

# M2 나눠 도착한 입고 원가 (WC-407)
c = db('CREATE TABLE a(plan INT UNIQUE, qty INT, rate INT); CREATE TABLE b(line INT UNIQUE, plan INT, qty INT, rate INT)')
c.execute('INSERT INTO a VALUES(1,140,1380)')
ok('M2 전: 같은 입고 예정의 11월 도착 100장은 새 원가 행을 넣지 못함', str(tryx(c, 'INSERT INTO a VALUES(1,100,1420)')).startswith('ERR'))
c.execute('INSERT INTO b VALUES(11,1,140,1380)'); c.execute('INSERT INTO b VALUES(12,1,100,1420)')
real = c.execute('SELECT SUM(qty*rate*38) FROM b').fetchone()[0]
ok('M2 후: 도착마다 환율이 달라도 합계가 맞음 (USD 38 × 140 × 1,380 + 38 × 100 × 1,420)', real == 38*140*1380 + 38*100*1420, f'{real:,}원, 첫 환율로만 계산하면 {38*240*1380:,}원')

# M3 관세율이 다른 두 상품 (WC-409)
va, vb, ra, rb = 10_000_000, 10_000_000, D('0.13'), D('0.00')
duty = va*ra + vb*rb; prop = duty * va / (va+vb)
ok('M3 전: 과세가격 비율로 나누면 관세 0%인 상품에도 관세가 붙음', duty - prop > 0, f'0% 상품에 {int(duty-prop):,}원')
ok('M3 후: 상품별 관세를 그대로 쓰면 13% 상품만 부담', va*ra == duty)

# M4 수수료율이 바뀐 뒤 반품 (WC-420)
sale, r1, r2 = 1_000_000, D('0.05'), D('0.07')
ok('M4 전: 5%로 준 판매를 7%로 회수', sale*r2 - sale*r1 == 20_000, '제휴처에게서 20,000원을 더 뺌')
ok('M4 후: 판매 때 율로 회수하면 0', sale*r1 - sale*r1 == 0)

# M5 국내 협력사 부가세 (WC-408)
led, vat = 9_120_000, 912_000
c = db("CREATE TABLE p(cur TEXT, ty TEXT, pay INT, led INT, vat INT, CHECK(cur<>'KRW' OR ty NOT IN ('BALANCE','MONTHLY') OR pay IS NULL OR pay=led+COALESCE(vat,0)))")
ins = 'INSERT INTO p VALUES(?,?,?,?,?)'
ok('M5 후: 부가세를 빠뜨린 월 정산은 저장되지 않음', str(tryx(c, ins, ('KRW', 'MONTHLY', led, led, vat))).startswith('ERR'))
ok('M5 후: 공급가액 + 부가세 10,032,000원은 저장됨', tryx(c, ins, ('KRW', 'MONTHLY', led+vat, led, vat)) == 1)
ok('M5 후: 외화 잔금, 원화 선급, 지연 이자도 저장됨', all(tryx(c, ins, x) == 1 for x in (('USD', 'BALANCE', 29400000, 28980000, None), ('KRW', 'PREPAYMENT', 3000000, 0, None), ('KRW', 'LATE_INTEREST', 41000, 0, None))))

# M6 실사 중 선반을 피킹에서 빼기 (WC-403)
c = db('CREATE TABLE s(id INT, q INT, r INT, cnt INT); INSERT INTO s VALUES(1,10,0,NULL)')
pick = 'UPDATE s SET r=r+3 WHERE id=1 AND cnt IS NULL AND q-r>=3'; start = 'UPDATE s SET cnt=77 WHERE id=1 AND cnt IS NULL AND r=0'
ok('M6 후: 실사가 먼저면 피킹 지시는 0행', c.execute(start).rowcount == 1 and c.execute(pick).rowcount == 0)
c.execute('UPDATE s SET cnt=NULL'); ok('M6 후: 피킹이 먼저면 실사 시작은 0행 (피킹이 끝난 뒤 다시)', c.execute(pick).rowcount == 1 and c.execute(start).rowcount == 0)

# M7 같은 회수 상자 두 번 입고 (WC-402)
ddl = "CREATE TABLE r(id INTEGER PRIMARY KEY, w INT, st TEXT, orig INT); "
c = db(ddl); c.execute("INSERT INTO r(w,st) VALUES(5,'WAITING')")
ok('M7 전: 같은 운송장으로 입고 작업 두 건이 생김', tryx(c, "INSERT INTO r(w,st) VALUES(5,'WAITING')") == 1)
c = db(ddl + "CREATE UNIQUE INDEX u ON r((CASE WHEN orig IS NULL AND st<>'CANCELED' THEN w END))"); c.execute("INSERT INTO r(w,st) VALUES(5,'WAITING')")
ok('M7 후: 두 번째는 막힘', str(tryx(c, "INSERT INTO r(w,st) VALUES(5,'WAITING')")).startswith('ERR'))
c.execute("UPDATE r SET st='CANCELED'"); ok('M7 후: 취소한 뒤에는 다시 만들 수 있음', tryx(c, "INSERT INTO r(w,st) VALUES(5,'WAITING')") == 1)
ok('M7 후: 정정 작업(원래 작업 있음)은 같은 운송장이어도 됨', tryx(c, "INSERT INTO r(w,st,orig) VALUES(5,'WAITING',1)") == 1)

# M16 나눠 온 국내 납품의 매입 확정과 선급 상계 (WC-407)
c = db('CREATE TABLE l(k TEXT UNIQUE, amt INT)')
c.execute("INSERT INTO l VALUES('CONFIRM:INBOUND:31',140)")
ok('M16 전: 같은 입고 예정의 두 번째 도착분 대금을 넣지 못함', str(tryx(c, "INSERT INTO l VALUES('CONFIRM:INBOUND:31',100)")).startswith('ERR'))
ok('M16 후: 도착 줄마다 넣고, 같은 도착을 다시 보내면 막힘', tryx(c, "INSERT INTO l VALUES('CONFIRM:RECEIPT:11',140)") == 1 and tryx(c, "INSERT INTO l VALUES('CONFIRM:RECEIPT:12',100)") == 1 and str(tryx(c, "INSERT INTO l VALUES('CONFIRM:RECEIPT:12',100)")).startswith('ERR'))
c.execute("INSERT INTO l VALUES('OFFSET:5:7',-30)")
ok('M16 전: 같은 선급을 같은 발주 줄에 두 번째로 상계하지 못함', str(tryx(c, "INSERT INTO l VALUES('OFFSET:5:7',-20)")).startswith('ERR'))
ok('M16 후: 지급 건마다 나눠 상계', tryx(c, "INSERT INTO l VALUES('OFFSET:5:101:7',-30)") == 1 and tryx(c, "INSERT INTO l VALUES('OFFSET:5:102:7',-20)") == 1)

# M8 같은 지급을 두 번 송금 (WC-422)
c = db("CREATE TABLE b(id INTEGER PRIMARY KEY, dir TEXT, st TEXT, t TEXT, r INT); CREATE UNIQUE INDEX u ON b((CASE WHEN dir='WITHDRAWAL' AND st='MATCHED' THEN t||':'||r END))")
c.execute("INSERT INTO b(dir,st,t,r) VALUES('WITHDRAWAL','MATCHED','SCM_SUPPLIER_PAYMENT',9)")
ok('M8 후: 두 번째 출금은 같은 지급에 맞출 수 없어 차이로 남음', str(tryx(c, "INSERT INTO b(dir,st,t,r) VALUES('WITHDRAWAL','MATCHED','SCM_SUPPLIER_PAYMENT',9)")).startswith('ERR') and tryx(c, "INSERT INTO b(dir,st) VALUES('WITHDRAWAL','UNMATCHED')") == 1)
ok('M8 후: 입금은 한 사고에 여러 번 맞춰도 됨 (배상 나눠 받기)', tryx(c, "INSERT INTO b(dir,st,t,r) VALUES('DEPOSIT','MATCHED','ACC',1)") == 1 and tryx(c, "INSERT INTO b(dir,st,t,r) VALUES('DEPOSIT','MATCHED','ACC',1)") == 1)

# M9 취소가 더 많은 날의 PG 지급 (WC-419)
chk = 'CHECK(e+co=a-x-f+ci-h), CHECK(e>=0 AND (e=0 OR co=0)), CHECK(ci<=0), CHECK(co<=0), CHECK(h>=0)'
c = db(f'CREATE TABLE p(a INT,x INT,f INT,ci INT,h INT,e INT,co INT,{chk})')
ok('M9 후: 승인 10만·취소 30만·수수료 -5,000이면 받을 돈 0, 넘길 돈 -195,000', tryx(c, 'INSERT INTO p VALUES(100000,300000,-5000,0,0,0,-195000)') == 1)
ok('M9 후: 다음 지급일에 이월을 뺀 금액만 받음', tryx(c, 'INSERT INTO p VALUES(500000,0,15000,-195000,0,290000,0)') == 1)
ok('M9 후: 이월을 빠뜨린 받을 돈은 저장되지 않음', str(tryx(c, 'INSERT INTO p VALUES(500000,0,15000,-195000,0,485000,0)')).startswith('ERR'))

# M10 조정 원장 매각 정정 (WC-405)
c = db("CREATE TABLE a(id INT, ty TEXT, amt INT, orig INT, CHECK(ty<>'BULK_SALE' OR amt<0), CHECK((ty='LOSS_RECOVERY')=(orig IS NOT NULL)))")
c.execute("INSERT INTO a VALUES(1,'BULK_SALE',-1000000,NULL)")
ok('M10 전: 매각 되돌리기 +1,000,000은 저장되지 않음', str(tryx(c, "INSERT INTO a VALUES(2,'BULK_SALE',1000000,1)")).startswith('ERR'))
c = db("CREATE TABLE a(id INT, ty TEXT, amt INT, orig INT, cy TEXT, CHECK(ty<>'BULK_SALE' OR (cy='N' AND amt<0) OR (cy='Y' AND amt>0)), CHECK((ty='LOSS_RECOVERY' OR cy='Y')=(orig IS NOT NULL))); CREATE UNIQUE INDEX u ON a((CASE WHEN cy='Y' THEN orig END))")
c.execute("INSERT INTO a VALUES(1,'BULK_SALE',-1000000,NULL,'N')")
ok('M10 후: 정정 행이 저장되고 합계 0', tryx(c, "INSERT INTO a VALUES(2,'BULK_SALE',1000000,1,'Y')") == 1 and c.execute('SELECT SUM(amt) FROM a').fetchone()[0] == 0)
ok('M10 후: 같은 행을 두 번 되돌리지 못함', str(tryx(c, "INSERT INTO a VALUES(3,'BULK_SALE',1000000,1,'Y')")).startswith('ERR'))
ok('M10 후: 원래 행 없는 정정은 저장되지 않음', str(tryx(c, "INSERT INTO a VALUES(4,'CHARGEBACK',-5000,NULL,'Y')")).startswith('ERR'))

# M11 보관 기간이 짧은 부모 (WC-426)
c = db('CREATE TABLE po(id INTEGER PRIMARY KEY); CREATE TABLE led(id INT, po INT REFERENCES po(id)); INSERT INTO po VALUES(1); INSERT INTO led VALUES(1,1)')
ok('M11 전: 5년 지난 발주를 10년 두는 매입 원장이 막음', str(tryx(c, 'DELETE FROM po WHERE id=1')).startswith('ERR'))

# M12 이동평균 끝전 (WC-410): 3m를 1,000원에 받아 1m씩 세 번 씀
avg = D('333.3333'); won = lambda x: int(x.quantize(D(1), ROUND_HALF_UP))
ok('M12 전: 평균 단가로만 빼면 수량 0인데 금액이 남음', 1000 - 3*won(avg) == 1, '1원이 남고 자재를 받을 때마다 쌓임')
amt, qty = 1000, 3
for _ in range(3):
    out = amt if qty == 1 else won(avg); amt -= out; qty -= 1
ok('M12 후: 마지막 사용이 남은 금액을 모두 가져가 0', (qty, amt) == (0, 0))

# M13 엔화 100단위 (WC-413)
ok('M13 전: 고시 920.5(100엔)를 그대로 곱하면 100배', D(100000)*D('920.5') == 100*(D(100000)*D('9.205')), '10만 엔이 92,050,000원이 됨 (바른 값 920,500원)')

# M14 도착 줄 합계와 취소·정정 행 (창고 원장 부호)
c = db("CREATE TABLE l(id INT, q INT, rev INT UNIQUE, CHECK((rev IS NULL AND q>=0) OR (rev IS NOT NULL AND q<=0)))")
c.execute('INSERT INTO l VALUES(1,120,NULL)'); c.execute('INSERT INTO l VALUES(2,-120,1)'); c.execute('INSERT INTO l VALUES(3,115,NULL)')
ok('M14 지금 설계 확인: 입고 줄 취소와 다시 넣기 합계 115, 두 번 취소는 막힘', c.execute('SELECT SUM(q) FROM l').fetchone()[0] == 115 and str(tryx(c, 'INSERT INTO l VALUES(4,-120,1)')).startswith('ERR'))

# M15 부대비 같은 인보이스 (WC-414)
c = db("CREATE TABLE h(id INTEGER PRIMARY KEY, v INT, no TEXT, ty TEXT, st TEXT); CREATE UNIQUE INDEX u ON h((CASE WHEN st<>'CANCELED' THEN v||':'||no||':'||ty END))")
c.execute("INSERT INTO h(v,no,ty,st) VALUES(1,'INV-1','FREIGHT','RECEIVED')")
ok('M15 후: 같은 인보이스는 한 번만, 취소하면 다시 넣을 수 있음', str(tryx(c, "INSERT INTO h(v,no,ty,st) VALUES(1,'INV-1','FREIGHT','RECEIVED')")).startswith('ERR') and c.execute("UPDATE h SET st='CANCELED'").rowcount == 1 and tryx(c, "INSERT INTO h(v,no,ty,st) VALUES(1,'INV-1','FREIGHT','RECEIVED')") == 1)

for n, o, d in R: print('통과' if o else '실패', '|', n, ('| ' + d) if d else '')
print(f'{sum(o for _, o, _ in R)}/{len(R)}'); sys.exit(0 if all(o for _, o, _ in R) else 1)
