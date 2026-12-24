import random,itertools
random.seed(11)
# (가) 접수: 두 담당자 + 시간 초과 + 서버 중단 + 재시작
def run(link,lock,seed):
    r=random.Random(seed); cur=None; books={}; acc=set(); visits=0; n=0
    def start(order_seen):
        nonlocal cur,n
        if link and lock and cur and books[cur] in('ASK','OK'): return None
        if link and not lock and order_seen and books.get(order_seen) in('ASK','OK'): return None
        n+=1; books[n]='ASK'; cur=n; return n
    def send(k):
        nonlocal visits
        if k in acc: return True            # 같은 키
        if r.random()<.8: acc.add(k); visits+=1
        return r.random()<.5 and k in acc   # 응답을 들었나
    seen=cur
    a=start(seen); b=start(seen if not lock else cur)
    for k in(a,b):
        if k and r.random()<.85:            # 15%는 저장 뒤 부르기 전에 중단
            if send(k): books[k]='OK'
    for _ in range(3):                      # 재시작 뒤 복구
        if link:
            k=cur
            if k and books[k]=='ASK':
                if k in acc: books[k]='OK'
                elif send(k): books[k]='OK'
        else:
            if not any(v=='OK' for v in books.values()):
                n+=1; books[n]='ASK'
                if send(n): books[n]='OK'
    return visits
for nm,l,k in(('연결 없음',0,0),('연결만 있고 잠금 없음',1,0),('연결 + 요청 행 잠금',1,1)):
    print('접수',nm,'두 번 이상 방문',sum(run(l,k,s)>1 for s in range(20000)),'/ 20000')
# (나) 접수 결과 → 요청 상태
def booking(ws):
    v=[w for w in ws if w!='CANCEL']
    if not v: return 'CANCELED'
    if any(w=='OPEN' for w in v): return 'OPEN'
    s=set(v); return {'ARRIVED':'DELIVERED','LOST':'LOST','FAILED':'FAILED'}[s.pop()] if len(s)==1 else 'MIXED'
def request(ws,b,items_canceled):
    if items_canceled: return 'CANCELED'
    if b=='CANCELED': return 'WAITING'
    if b=='OPEN': return 'BOOKED'
    if b=='FAILED': return 'FAILED'
    return 'CHECKING'
bad=0;c={}
for n in range(1,4):
    for ws in itertools.product(('ARRIVED','LOST','FAILED','CANCEL','OPEN'),repeat=n):
        b=booking(ws);q=request(ws,b,all(w=='CANCEL' for w in ws) and False);c[(b,q)]=c.get((b,q),0)+1
        if 'OPEN' in ws and q!='BOOKED': bad+=1
        if q=='CHECKING' and not({'ARRIVED','LOST'}&set(ws)): bad+=1
        if 'ARRIVED' in ws and 'OPEN' not in ws and q!='CHECKING': bad+=1
print('상태 조합',sum(c.values()),'모순',bad,c)
# (다) 동시 환불의 배송비
def orders(lock):
    st=['A1','A2','B1','B2'];res=[]
    for p in set(itertools.permutations(st)):
        if p.index('A1')>p.index('A2') or p.index('B1')>p.index('B2'): continue
        if lock and not(p[:2] in(('A1','A2'),('B1','B2'))): continue
        fee={};see={}
        for s in p:
            if s[1]=='1': see[s[0]]=sum(fee.values())
            else: fee[s[0]]=3000 if see[s[0]]==0 else 0
        res.append(sum(fee.values()))
    return res
print('동시 환불 잠금 없음',sum(x!=3000 for x in orders(0)),'/',len(orders(0)),' 잠금',sum(x!=3000 for x in orders(1)),'/',len(orders(1)))
# (라) 다시 판정과 뒤따르는 처리
RK=dict(ISSUED=0,FAILED=1,PICKED=2,TRANSIT=3,DELIVERED=4,LOST=5)
OK=dict(ISSUED='FAILED PICKED TRANSIT DELIVERED LOST',FAILED='PICKED TRANSIT DELIVERED',PICKED='TRANSIT DELIVERED LOST',TRANSIT='DELIVERED LOST',DELIVERED='',LOST='')
def fold(ev):
    s='ISSUED'
    by={}
    for e in ev: by.setdefault(e['o'],[]).append(e)
    for o in sorted(by):
        g=by[o]; useseq=all(e['q'] is not None for e in g)
        for e in sorted(g,key=lambda e:((e['q'],) if useseq else ())+(RK[e['s']],e['k'])):
            if e['s'] in OK[s].split(): s=e['s']
    return s
N=20000;dup=wrong=rej=flag=0
for _ in range(N):
    ev=[dict(o=random.randint(1,6),s=random.choice(list(RK)[1:]),k=f'k{i}',q=random.choice([None,i])) for i in range(random.randint(2,6))]
    seq=ev+random.choices(ev,k=3)+[dict(o=random.choice([-5,99]),s='DELIVERED',k='bad',q=None)]; random.shuffle(seq)
    got={};s='ISSUED';eff=[];keys=set();fl=False
    for e in seq:
        if not 0<e['o']<=6: rej+=1; continue
        if e['k'] in got: continue
        got[e['k']]=e;n=fold(got.values())
        if s in('DELIVERED','LOST') and n!=s: fl=True;continue
        if n!=s:
            s=n
            if s in('DELIVERED','LOST'):
                key=('EFFECT',s)
                dup+= key in keys; keys.add(key)
    if s!=fold(ev) and not fl: wrong+=1
    flag+=fl; dup+= len(keys)>1
print('다시 판정: 뒤따르는 처리 중복',dup,'표시 없이 틀림',wrong,'이상한 시각 거절',rej,'관리자 확인',flag,'/',N)
# (마) 임직원 한도: 병합
bad=old=0
for _ in range(20000):
    L=2000000
    R=[dict(l=L,r=0,u=0,m=0,into=None) for _ in range(3)];O=[]
    def end(i):
        while R[i]['into'] is not None:i=R[i]['into']
        return i
    def order(i,a):
        x=R[i]
        if x['into'] is None and x['l']-x['r']-x['u']-x['m']>=a: x['r']+=a;O.append([i,a,'R'])
    def step():
        t=random.random();i=random.randrange(3)
        if t<.55: order(i,random.randint(1,9)*100000)
        elif t<.75 and O:
            o=random.choice(O)
            if o[2]=='R':
                o[2]='U' if random.random()<.8 else 'X';R[o[0]]['r']-=o[1]
                if o[2]=='U': R[o[0]]['u']+=o[1]
                if o[2]=='X' and end(o[0])!=o[0]: R[end(o[0])]['m']-=o[1]
        elif t<.9 and O:
            o=random.choice(O)
            if o[2]=='U':
                o[2]='X';R[o[0]]['u']-=o[1]
                if end(o[0])!=o[0]:R[end(o[0])]['m']-=o[1]
        else:
            j=random.randrange(3)
            if i!=j and R[i]['into'] is None and R[j]['into'] is None:
                s=R[i]['r']+R[i]['u']+R[i]['m']
                globals()['old']+= s+R[j]['r']+R[j]['u']+R[j]['m']>L
                R[j]['m']+=s;R[i]['into']=j
    for _ in range(25): step()
    for i,x in enumerate(R):
        if x['into'] is None:
            live=sum(o[1] for o in O if o[2]!='X' and end(o[0])==i)
            bad+= x['r']+x['u']+x['m']!=live or x['r']+x['u']>x['l'] or min(x['r'],x['u'],x['m'])<0
print('임직원 한도 어긋남',bad,'/ 지금 CHECK면 실패할 병합',old)
