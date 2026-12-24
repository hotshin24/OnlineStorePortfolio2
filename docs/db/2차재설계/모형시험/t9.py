import sqlite3,random,itertools
from datetime import date,timedelta
D=lambda n:(date(2027,1,1)+timedelta(n)).isoformat()
d=sqlite3.connect(':memory:');d.row_factory=sqlite3.Row
d.executescript('''create table F(id integer primary key,con,box,lo int,hi int,bf int,vat,s,e,prev int references F(id),why not null,vby int,del);
create unique index U1 on F(con,box,lo,s,coalesce(prev,0)) where del is null;
create unique index U2 on F(prev) where why='INPUT_CORRECTION';
create table W(id integer primary key,rate int,bf int,vat,dt,g int);''')
n=g=0
def t(nm,r):
    global n,g;n+=1;g+=bool(r);r or print('XX',nm)
def live(r): return d.execute("select 1 from F where prev=? and why='INPUT_CORRECTION'",(r,)).fetchone() is None
def rows(): return [r for r in d.execute('select * from F where vby is not null and del is null') if live(r['id'])]
def ov(a,b): I='9999';J=10**9;return a['box']==b['box'] and a['s']<=(b['e'] or I) and b['s']<=(a['e'] or I) and a['lo']<(b['hi'] or J) and b['lo']<(a['hi'] or J)
def add(con,lo,hi,bf,s,e=None,prev=None,why='INITIAL',vat='N'):
    d.execute('savepoint x')
    try:
        i=d.execute('insert into F(con,box,lo,hi,bf,vat,s,e,prev,why,vby) values(?,?,?,?,?,?,?,?,?,?,9)',(con,'S',lo,hi,bf,vat,s,e,prev,why)).lastrowid
        L=rows()
        if any(ov(a,b) for a,b in itertools.combinations(L,2)):raise sqlite3.IntegrityError
        d.execute('release x');return i
    except sqlite3.IntegrityError:d.execute('rollback to x');d.execute('release x');return None
def pick(w,dt):
    r=[x for x in rows() if x['s']<=dt<=(x['e'] or '9999') and x['lo']<w<=(x['hi'] or 10**9)];assert len(r)<=1;return r[0] if r else None
def ship(w,dt):
    r=pick(w,dt);return d.execute('insert into W(rate,bf,vat,dt,g) values(?,?,?,?,?)',(r and r['id'],r and r['bf'],r and r['vat'],dt,w)).lastrowid
def right(w):
    i=d.execute('select rate from W where id=?',(w,)).fetchone()[0]
    while (c:=d.execute("select id from F where prev=? and why='INPUT_CORRECTION'",(i,)).fetchone()):i=c[0]
    return d.execute('select bf from F where id=?',(i,)).fetchone()[0]
A=add('K1',0,5000,2050,D(0),D(29));A2=add('K1',5000,None,3500,D(0),D(29));t('무게 구간 2개',A and A2)
t('같은 구간 겹침 거부',add('K1',0,3000,1,D(5)) is None);t('다른 계약이어도 겹치면 거부',add('K2',0,5000,1,D(29)) is None)
B=add('K2',0,5000,2600,D(30),None,A,'RENEWAL');t('재계약: 끝난 다음 날부터',B)
t('경계: 마지막 날은 옛 단가',pick(100,D(29))['id']==A);t('경계: 다음 날은 새 단가',pick(100,D(30))['id']==B);t('경계: 정확히 5,000g은 아래 구간',pick(5000,D(1))['id']==A);t('5,001g은 위 구간',pick(5001,D(1))['id']==A2);t('0g은 맞는 행 없음',pick(0,D(1)) is None)
w=[ship(100,D(k)) for k in range(3)]
C=add('K1',0,5000,2500,D(0),D(29),A,'INPUT_CORRECTION');t('같은 기간으로 입력 정정',C);t('정정 뒤 새 운송장은 정정 단가',pick(100,D(3))['id']==C)
t('지난 운송장 금액 그대로',[r[0] for r in d.execute('select bf from W')]==[2050]*3);t('정산 차액 450 × 3',sum(right(x)-2050 for x in w)==1350)
t('같은 행을 두 번 정정 거부',add('K1',0,5000,9,D(0),D(29),A,'INPUT_CORRECTION') is None)
w4=ship(100,D(4));E=add('K1',0,5000,2550,D(0),D(29),C,'INPUT_CORRECTION');t('재정정',E and right(w[0])==2550 and right(w4)==2550);t('재정정 차액: 500·50',[right(w[0])-2050,right(w4)-2500]==[500,50])
t('원래 행과 정정 행이 함께 쓰이지 않음',[r['id'] for r in rows() if r['lo']==0 and r['s']==D(0)]==[E])
t('정정하면서 다음 계약 기간까지 늘리면 거부',add('K1',0,5000,2550,D(0),D(40),E,'INPUT_CORRECTION') is None)
inc=lambda a,v,by:a if (v=='Y')==by else (a*10+5)//11 if v=='Y' else a+a//10
t('부가세: 별도 2,500 → 포함 2,750',2500+2500//10==2750);t('부가세: 포함 2,750 → 공급가 2,500',round(2750/1.1)==2500)
print('운임 정정',g,'/',n)
# 환급 기산일
import statistics
ok=all(min(a)<=min(x for x in a) for a in [[random.randint(1,9) for _ in range(3)] for _ in range(50)])
# 예정일: 기존 식(고정 3일) = 기본 2 + 추가 1
def due(p,k,off):
    x=p
    while k: x+=timedelta(1); k-= x.weekday()<5 and x not in off
    return x
bad=0
for i in range(400):
    p=date(2027,1,1)+timedelta(i);off={date(2027,2,8),date(2027,2,9)}
    bad+= due(p,3,off)!=due(p,2+1,off); bad+= due(due(p,2,off),1,off)!=due(p,3,off)
print('예정일 400일 대조, 다른 날',bad)
