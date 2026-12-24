"""사은품 월말 스냅샷: 전월말 + 월 수불 = 월말 CHECK가 원장과 맞는지, 틀린 행을 막는지"""
import sqlite3,random
random.seed(9)
d=sqlite3.connect(':memory:')
d.execute('''create table S(m int primary key,on_ int,od int,n int,d int,ini int,pin int,rn int,rd int,o int,tr int,sc int,vr int,an int,ad int,
check(on_+ini+pin+rn-o-tr+an=n),check(od+rd+tr-sc-vr+ad=d),check(n>=0 and d>=0))''')
ok=bad=0
for _ in range(500):
    d.execute('delete from S');n=q=0
    for m in range(12):
        on,od=n,q;k=dict.fromkeys(['ini','pin','rn','rd','o','tr','sc','vr','an','ad'],0)
        for _ in range(random.randint(0,30)):
            e=random.choice(list(k)[1:] if m or k['ini'] else list(k));v=random.randint(1,40)
            if e in('o','tr') and n<v or e in('sc','vr') and q<v: continue
            if e in('an','ad') and random.random()<.5:
                if (n if e=='an' else q)<v: continue
                v=-v
            k[e]+=v
            n+={'ini':v,'pin':v,'rn':v,'o':-v,'tr':-v,'an':v}.get(e,0);q+={'rd':v,'tr':v,'sc':-v,'vr':-v,'ad':v}.get(e,0)
        d.execute('insert into S values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)',(m,on,od,n,q,*k.values()));ok+=1
    r=random.randrange(12)
    try:d.execute('update S set pin=pin+1 where m=?',(r,))
    except sqlite3.IntegrityError:bad+=1
print('월말 스냅샷 저장',ok,'/ 6000, 틀린 수정 거부',bad,'/ 500')
