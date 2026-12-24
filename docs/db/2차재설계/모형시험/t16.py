"""결제 2차: ① 원장 중복 방지 키 ② 5분 집계를 하루로 묶을 때의 평균과 실패율"""
import sqlite3,random
random.seed(16)
# ① 적립 확정·복원을 하는 작업이 커밋 뒤 응답을 잃고 다시 실행됨
def ledger(key):
    d=sqlite3.connect(':memory:');d.execute('create table L(k text %s,amt int)'%('unique' if key else ''))
    want=0
    for i in range(20000):
        a=random.randint(100,5000);want+=a
        for _ in range(2 if random.random()<.01 else 1):
            try:d.execute('insert into L values(?,?)',(f'ACCRUAL:PURCHASE:{i}',a))
            except sqlite3.IntegrityError:pass
    got=d.execute('select sum(amt) from L').fetchone()[0];return got-want
random.seed(16);a=ledger(False);random.seed(16);b=ledger(True)
print('원장 다시 실행: 키 없음 더 준 적립금',a,'원 / 키 있음',b,'원')
# ② 하루 288구간. 새벽은 호출이 적고 느린 호출이 섞임. 고객 카드 거절은 PG 잘못이 아님
rows=[]
for s in range(288):
    n=random.randint(1,4) if s<84 else random.randint(80,200)
    slow=.5 if s<84 else .02
    e=[random.randint(4000,9000) if random.random()<slow else random.randint(200,600) for _ in range(n)]
    dec=sum(random.random()<.12 for _ in range(n)); err=sum(random.random()<.005 for _ in range(n))
    if s==200: err=n//3
    rows.append((n,sum(e),sum(e)/n,dec,err))
T=sum(r[0] for r in rows);real=sum(r[1] for r in rows)/T;avgavg=sum(r[2] for r in rows)/288
print('하루 평균 응답: 실제 %.0f, 5분 평균의 평균 %.0f 밀리초'%(real,avgavg))
al=lambda f:[i for i,r in enumerate(rows) if r[0]>=20 and f(r)/r[0]>.15]
A=al(lambda r:r[3]+r[4]);B=al(lambda r:r[4])
print('15% 넘는 구간: 거절 포함',len(A),'/ PG 오류만',len(B),B,'(실제 장애 구간 200)')
