import random,itertools
random.seed(7)
# 1) 추적 이벤트: 순서대로 하나씩 vs 발생 순서로 다시 판정
RANK={'ISSUED':0,'FAILED':1,'PICKED':2,'TRANSIT':3,'DELIVERED':4,'LOST':4}
OK={'ISSUED':{'FAILED','PICKED','TRANSIT','DELIVERED','LOST'},'FAILED':{'PICKED','TRANSIT','DELIVERED'},'PICKED':{'TRANSIT','DELIVERED','LOST'},'TRANSIT':{'DELIVERED','LOST'},'DELIVERED':set(),'LOST':set()}
def fold(ev):
    s='ISSUED'
    for e in sorted(ev,key=lambda e:(e[0],RANK[e[1]],e[2])):
        if e[1]!=s and e[1] in OK[s]: s=e[1]
    return s
def naive(seq):
    s,t='ISSUED',-1
    for o,st,k in seq:
        if o<t or st==s or st not in OK[s]: continue
        s,t=st,o
    return s
def refold(seq):
    got={};s='ISSUED';flag=False
    for e in seq:
        if e[2] in got: continue
        got[e[2]]=e; n=fold(got.values())
        if s in('DELIVERED','LOST') and n!=s: flag=True
        else: s=n
    return s,flag
N=20000;bn=br=fl=sil=0
for _ in range(N):
    n=random.randint(2,6);ev=[(random.randint(1,8),random.choice(['FAILED','PICKED','TRANSIT','TRANSIT','DELIVERED','LOST']),i) for i in range(n)]
    if random.random()<.6: ev=[(1,'PICKED',0),(3,'TRANSIT',1),(5,'DELIVERED',2)]+[(random.randint(2,8),random.choice(['TRANSIT','PICKED']),3+i) for i in range(random.randint(0,2))]
    seq=ev+random.choices(ev,k=random.randint(0,4));random.shuffle(seq);want=fold(ev)
    bn+=naive(seq)!=want; s,f=refold(seq); br+= s!=want; fl+=f; sil+= s!=want and not f
print('추적: 하나씩 판정 다름',bn,'/ 다시 판정 다름',br,'(그중 표시 안 된 것',sil,') 표시',fl,'/',N)
# 2) 접수 시간 초과
def book(rule,idem,query):
    visits=0;acc=set();key=1;stuck=False
    for _ in range(4):
        r=random.random(); accepted=r<.75; heard=accepted and random.random()<.6
        if accepted and not(idem and key in acc): visits+=1
        if accepted: acc.add(key)
        if heard: break
        if rule=='new': key+=1;continue
        if query and random.random()<.8:
            if key in acc: break
            continue
        if idem: continue
        stuck=True;break
    return visits,stuck
for rule in('new','same'):
    for idem,q in itertools.product((1,0),(1,0)):
        R=[book(rule,idem,q) for _ in range(20000)]
        print('접수',rule,'중복키 지원',idem,'조회 지원',q,'두 번 이상 방문',sum(v>1 for v,_ in R),'사람 확인',sum(s for _,s in R))
# 3) 한 박스의 고객 부담 배송비
F=3000;bad=over=0;M=20000
for _ in range(M):
    n=random.randint(1,4);c=[dict(f=random.choice('CS'),st='OPEN',fee=0,b=random.randint(10,300)*1000) for _ in range(n)]
    fr=random.choice([2500,2600,3100]);each=0
    for _ in range(random.randint(n,3*n)):
        x=random.choice(c);a=random.choice(['DONE','DONE','WD','FAULT','RATE'])
        if a=='DONE' and x['st']=='OPEN':
            x['st']='DONE'
            if x['f']=='C':
                each+=F
                if not any(y['fee'] for y in c): x['fee']=F
        elif a=='WD' and x['st']=='OPEN': x['st']='WD'
        elif a=='FAULT':
            x['f']='S' if x['f']=='C' else 'C'
            if x['f']=='S': x['fee']=0
        elif a=='RATE': fr+=random.choice([-50,450])
        s=sum(y['fee'] for y in c)
        bad+= s>F or any(y['fee'] and (y['f']!='C' or y['st']!='DONE') for y in c)
        T=sum(y['b'] for y in c);al=[fr*y['b']//T for y in c];al[max(range(n),key=lambda i:c[i]['b'])]+=fr-sum(al)
        bad+= sum(al)!=fr or sum(a-y['fee'] for a,y in zip(al,c))!=fr-s
    over+= each>F
print('배송비: 규칙 위반',bad,'/ 클레임마다 받으면 중복 부과된 박스',over,'/',M)
