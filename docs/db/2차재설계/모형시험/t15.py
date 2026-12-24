"""마감한 달의 출고·입고를 다음 달 날짜로 정정할 때 월 누계 CHECK(>= 0)가 스냅샷 저장을 막는지"""
import sqlite3,random
random.seed(15)
def run(signed):
    d=sqlite3.connect(':memory:'); ck='' if signed else ',check(i>=0 and o>=0)'
    d.execute(f'create table S(sid,dt,i int,o int,n int check(n>=0){ck})'); block=ok=eq=0; hit=set()
    for sid in range(2000):
        n=200; prev=[]
        for mon in range(3):
            start=n;i=o=0;cur=[]
            for day in range(28):
                if random.random()<.15: v=random.randint(1,3);o+=v;n-=v;cur.append(('o',v))
                if random.random()<.04: v=random.randint(5,20);i+=v;n+=v;cur.append(('i',v))
                if prev and random.random()<.004:      # 앞 달 행 하나를 이번 달 날짜의 반대 행으로 취소
                    k,v=prev.pop(random.randrange(len(prev)))
                    if k=='o': o-=v;n+=v
                    elif n>=v: i-=v;n-=v
                try:d.execute('insert into S values(?,?,?,?,?)',(sid,mon*28+day,i,o,n));ok+=1
                except sqlite3.IntegrityError: block+=1;hit.add(sid)
                eq+=start+i-o!=n
            prev=cur
    return ok,block,len(hit),eq
random.seed(15);a=run(False);random.seed(15);b=run(True)
print('지금 CHECK: 저장',a[0],'막힘',a[1],'막힌 현재고',a[2],'/ 2000')
print('부호 허용: 저장',b[0],'막힘',b[1],'등식 어긋남',b[3])
