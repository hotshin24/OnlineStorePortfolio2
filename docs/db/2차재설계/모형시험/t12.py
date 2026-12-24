import random
from datetime import timedelta
random.seed(5)
class DB: pass
def sched(txs,rnd):
    own={};wait={};live={i:g for i,g in enumerate(txs)};dead=0
    pend={i:None for i in live};steps=0
    while live and steps<500:
        steps+=1
        run=[i for i in live if pend[i] is None or own.get(pend[i],i)==i]
        if not run:
            v=random.choice(list(live)); dead+=1; live[v].close(); del live[v]
            for k in[k for k,o in own.items() if o==v]: del own[k]
            continue
        i=rnd.choice(run)
        if pend[i] is not None: own[pend[i]]=i; pend[i]=None
        try: pend[i]=next(live[i])
        except StopIteration:
            del live[i]
            for k in[k for k,o in own.items() if o==i]: del own[k]
    return dead
LIM=2000
def world(good,seed):
    rnd=random.Random(seed)
    R={1:dict(r=0,u=0,m=0,into=None,back=0),2:dict(r=0,u=0,m=0,into=None,back=0)}
    M={1:'ACTIVE',2:'ACTIVE'}
    O={n:dict(mem=m,lim=m,a=a,s='WAIT') for n,(m,a) in enumerate([(1,500),(1,700),(2,600),(2,400)])}
    for o in O.values(): R[o['lim']]['r']+=o['a']
    def lims(o):
        """옛 행과 남는 행을 ID 순으로 잠그고 다시 확인"""
        while True:
            x=O[o]['lim'];t=R[x]['into']; ks=sorted({x,t}-{None})
            for k in ks: yield('L',k)
            if R[x]['into']==t: return
    def pay(o,times=1):
        if good:
            yield('O',o)
            if O[o]['s']!='WAIT': return
            yield from lims(o)
        else:
            if O[o]['s']!='WAIT': return
            yield('L',O[o]['lim'])
        a=O[o]['a'];x=R[O[o]['lim']];x['r']-=a;x['u']+=a;O[o]['s']='PAID'
    def expire(o):
        if good:
            yield('O',o)
            if O[o]['s']!='WAIT': return
            yield from lims(o)
        else:
            if O[o]['s']!='WAIT': return
            yield('L',O[o]['lim'])
        a=O[o]['a'];x=R[O[o]['lim']];x['r']-=a;O[o]['s']='EXP'
        if x['into']: R[x['into']]['m']-=a
    def refund(o):
        if good:
            yield('O',o)
            if O[o]['s']!='PAID': return
            yield from lims(o)
        else:
            if O[o]['s']!='PAID': return
            yield('L',O[o]['lim'])
        a=O[o]['a'];x=R[O[o]['lim']];x['u']-=a;x['back']+=a;O[o]['s']='REF'
        if x['into']: R[x['into']]['m']-=a
    def order(m,a,n):
        yield('M',m)
        if M[m]!='ACTIVE': return
        yield('L',m)
        x=R[m]
        if x['into'] or LIM-x['r']-x['u']-x['m']<a: return
        x['r']+=a;O[n]=dict(mem=m,lim=m,a=a,s='WAIT')
    def merge(s,t):
        if good:
            for k in sorted((s,t)): yield('M',k)
            if M[s]!='ACTIVE' or M[t]!='ACTIVE': return
            for k in sorted((s,t)): yield('L',k)
            v=sum(R[s][k] for k in'rum')
        else:
            v=sum(R[s][k] for k in'rum'); yield('M',s)
            if M[s]!='ACTIVE' or M[t]!='ACTIVE': return
            yield('L',t)
        R[t]['m']+=v;R[s]['into']=t;M[s]='MERGED'
    T=[merge(*rnd.choice([(1,2),(2,1)])),order(rnd.choice([1,2]),rnd.choice([300,900]),10),order(rnd.choice([1,2]),900,11)]
    o=rnd.randrange(4);T+=[pay(o),pay(o),expire(o)]; o=rnd.randrange(4);T+=[pay(o),refund(o),refund(o)]
    if rnd.random()<.2:T.append(merge(*rnd.choice([(1,2),(2,1)])))
    rnd.shuffle(T);d=sched(T,rnd)
    bad=0
    for k,x in R.items():
        if x['into'] is None:
            end=lambda i:R[i]['into'] or i
            live=sum(o['a'] for o in O.values() if o['s'] in('WAIT','PAID') and end(o['lim'])==k)
            bad|= x['r']+x['u']+x['m']!=live or x['r']+x['u']>LIM or min(x['r'],x['u'],x['m'])<0
    return bad,d
for g in(0,1):
    r=[world(g,s) for s in range(20000)];print('한도 동시 실행','규칙' if g else '잠금 없이 먼저 읽기','어긋남',sum(b for b,_ in r),'교착',sum(d for _,d in r))
# 제재: 승인 우회
def need_single(L,new,now): return new>30
def need_sum(L,new,now):
    s=now-90; return sum(max(0,min(e,now)-max(b,s)) for b,e in L)+new>30
for nm,f in(('한 건만 봄',need_single),('90일 합계',need_sum)):
    worst=0;by=0
    for _ in range(5000):
        L=[];now=100
        while now<190:
            d=random.choice([7,14,30,45])
            if not f(L,d,now): L.append((now,now+d));now+=d
            else: now+=1
        for t in range(100,191):
            tot=sum(max(0,min(e,t)-max(b,t-90)) for b,e in L);worst=max(worst,tot);
        by+=sum(e-b for b,e in L if b<190)>60
    print('제재 승인',nm,'승인 없이 90일 안에 걸린 최대 일수',worst)
# 제재 교체: 빈틈·겹침
bad=0
for _ in range(20000):
    t=0;L=[]
    for _ in range(random.randint(1,5)):
        s=t if not L else random.randint(L[-1][0]+1,L[-1][1]);e=s+random.randint(2,40)
        if L: L[-1]=(L[-1][0],s)
        L.append((s,e))
    for x in range(L[0][0],L[-1][1]): bad+= sum(b<=x<e for b,e in L)!=1
print('제재 교체 빈틈·겹침',bad)
