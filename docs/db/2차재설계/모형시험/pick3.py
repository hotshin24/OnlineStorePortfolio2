import sqlite3,random,json
DDL='''create table A(id int primary key,wb int not null,ty text not null,unique(id,wb));
create table R(id integer primary key,req int not null check(req>=1),can int not null default 0,bk int not null default 0,pu int not null default 0,rb int not null default 0,
arr int not null default 0,na int not null default 0,ex int not null default 0,lost int not null default 0,dmg int not null default 0,fa text,la text,done text,cat text,crs text,exh text,exat text,exby int,st text not null default 'WAITING',
constraint R0 check(can>=0 and bk>=0 and pu>=0 and rb>=0 and arr>=0 and na>=0 and ex>=0 and lost>=0 and dmg>=0),
constraint R1 check(can+arr+na<=req),constraint R2 check(ex=0 or can+arr=req),
constraint R3 check(can+bk<=req and (st<>'COMPLETED' or can+bk=req) and (st<>'CANCELED' or bk=0) and pu<=bk),
constraint R4 check(st<>'COMPLETED' or (can+arr+na=req and can<req)),constraint R5 check((st='CANCELED')=(can=req)),constraint R6 check(st='COMPLETED' or na=0),
constraint R7 check(st<>'COMPLETED' or lost<=na),constraint R8 check(dmg<=arr+ex),
constraint R9 check((fa is null)=(arr+ex=0) and (fa is null)=(la is null) and (fa is null or fa<=la)),
constraint R10 check((st in('COMPLETED','CANCELED'))=(done is not null)),constraint R11 check((can=0)=(cat is null) and (cat is null)=(crs is null)),
constraint R12 check((exh is null)=(exat is null) and (exh is null)=(exby is null) and (exh is null or ex>=1) and (st<>'COMPLETED' or ex=0 or exh is not null)));
create table L(wb int,r int,bk int not null check(bk>=1),prev int,cnt int,meth text,cat text,cby int,lost int not null default 0,np int not null default 0,ob int not null default 0,dmg int not null default 0,
res text,la int,da int,pc int,ccat text,ccby int,ccr text,bst text not null,box text,
sh int generated always as (case when cnt<bk then bk-cnt when cnt is null then null else 0 end) virtual,ov int generated always as (case when cnt>bk then cnt-bk when cnt is null then null else 0 end) virtual,
primary key(wb,r),
constraint L1 check(cnt is null or cnt>=0),constraint L2 check((cnt is null)=(meth is null) and (cnt is null)=(cat is null) and (cnt is null)=(cby is null)),
constraint L3 check(lost>=0 and np>=0 and ob>=0 and lost+np+ob<=coalesce(case when cnt<bk then bk-cnt else 0 end,0)),
constraint L4 check(res is null or (cnt is not null and lost+np+ob=case when cnt<bk then bk-cnt else 0 end)),
constraint L5 check(dmg>=0 and dmg<=coalesce(cnt,0)),constraint L6 check(meth is null or meth<>'BOX_LOST' or cnt=0),
constraint L7 check(la is null or lost>=1),constraint L8 check(da is null or dmg>=1),constraint L9 check(la is null or da is null or la<>da),
constraint L10 check((pc is null)=(ccat is null) and (pc is null)=(ccby is null) and (pc is null)=(ccr is null) and (pc is null or (cnt is not null and pc<>cnt))),
constraint L11 check(prev is null or prev<>wb),
foreign key(prev,r) references L(wb,r),foreign key(la,wb) references A(id,wb),foreign key(da,wb) references A(id,wb));'''
class S:
    def __init__(s,req):
        s.d=sqlite3.connect(':memory:');s.d.row_factory=sqlite3.Row;s.d.execute('pragma foreign_keys=on');s.d.executescript(DDL);s.d.execute('insert into R(id,req) values(1,?)',(req,));s.w=0;s.t=0
    def R(s):return dict(s.d.execute('select * from R').fetchone())
    def L(s,w=None):
        x=[dict(r) for r in s.d.execute('select * from L order by wb')];return x if w is None else [r for r in x if r['wb']==w][0]
    def tx(s,f):
        s.d.execute('savepoint t')
        try:f();ok=True
        except(sqlite3.IntegrityError,AssertionError,IndexError):s.d.execute('rollback to t');ok=False
        s.d.execute('release t');return ok
    def one(s,q,*a):assert s.d.execute(q,a).rowcount==1
    def book(s,q,prev=None):
        def f():
            s.one("update R set bk=bk+?,rb=rb+?,st='IN_PROGRESS' where st in('WAITING','IN_PROGRESS') and req-can-bk>=?",q,q if prev else 0,q)
            if prev:assert s.L(prev)['bst'] in('FAILED','CANCELED')
            s.d.execute("insert into L(wb,r,bk,prev,bst) values(?,1,?,?,'ISSUED')",(s.w+1,q,prev))
        if s.tx(f):s.w+=1;return s.w
        return False
    def fail(s,w):
        def f():
            l=s.L(w);assert l['bst']=='ISSUED';s.one("update L set bst='FAILED' where wb=?",w);s.one('update R set bk=bk-?',l['bk'])
        return s.tx(f)
    def pick(s,w):
        def f():
            l=s.L(w);assert l['bst']=='ISSUED';s.one("update L set bst='PICKED' where wb=?",w);s.one('update R set pu=pu+?',l['bk'])
        return s.tx(f)
    def arrive(s,w,lost=False):
        def f():
            s.t+=1;s.one("update L set bst=?,box=? where wb=? and bst='PICKED'",'LOST' if lost else 'DELIVERED',None if lost else '%03d'%s.t,w)
        return s.tx(f)
    def roll(s): # 요청 상품 다시 집계 (행 잠금 뒤)
        L=[l for l in s.L() if l['cnt'] is not None];x=s.R();T=sum(l['cnt'] for l in L);m=min(T,x['req']-x['can']);b=[l['box'] for l in L if l['cnt']>0]
        s.one('update R set arr=?,ex=?,dmg=?,lost=?,fa=?,la=?',m,T-m,sum(l['dmg'] for l in L),sum(l['lost'] for l in L),min(b) if b else None,max(b) if b else None)
    def count(s,w,c,dmg=0):
        def f():
            l=s.L(w);assert l['cnt'] is None and l['bst'] in('DELIVERED','LOST');m='BOX_LOST' if l['bst']=='LOST' else 'BARCODE_SCAN'
            s.one("update L set cnt=?,dmg=?,meth=?,cat='t',cby=3 where wb=?",0 if m=='BOX_LOST' else c,dmg,m,w);s.roll()
        return s.tx(f)
    def fix(s,w,c):
        def f():
            assert s.R()['st']=='IN_PROGRESS';l=s.L(w);assert l['meth']=='BARCODE_SCAN' and l['la'] is None and l['da'] is None
            s.one("update L set pc=cnt,cnt=?,dmg=min(dmg,?),lost=0,np=0,ob=0,res=null,ccat='t',ccby=4,ccr='다시 셈' where wb=? and cnt<>?",c,c,w,c);s.roll()
        return s.tx(f)
    def resolve(s,lostfirst=True): # 모든 박스를 센 뒤 차이의 원인을 나눔: 다른 박스에 담긴 것부터
        def f():
            L=s.L();assert all(l['cnt'] is not None for l in L if l['bst']!='FAILED');ov=sum(l['ov'] or 0 for l in L)
            for l in L:
                if l['cnt'] is None:continue
                o=min(ov,l['sh']);ov-=o;r=l['sh']-o;lo=r if (l['meth']=='BOX_LOST' or lostfirst) else 0
                s.one("update L set ob=?,lost=?,np=?,res='t' where wb=?",o,lo,r-lo,l['wb'])
            s.roll()
        return s.tx(f)
    def cancel(s,q):
        def f():s.one("update R set can=can+?,cat='t',crs='CLAIM_WITHDRAWN',done=case when can+?=req then 't' else done end,st=case when can+?=req then 'CANCELED' else st end where st in('WAITING','IN_PROGRESS') and req-can-bk>=?",q,q,q,q)
        return s.tx(f)
    def excess(s):return s.tx(lambda:s.one("update R set exh='RETURN_TO_CUSTOMER',exat='t',exby=3 where ex>=1"))
    def close(s):
        def f():
            x=s.R();L=[l for l in s.L() if l['bst']!='FAILED'];assert x['st']=='IN_PROGRESS' and L and all(l['res'] for l in L);assert x['can']+sum(l['bk'] for l in L)==x['req']
            s.one("update R set na=req-can-arr,st='COMPLETED',done='t'")
        return s.tx(f)
    def check(s):
        x=s.R();L=s.L();C=[l for l in L if l['cnt'] is not None]
        assert x['bk']==sum(l['bk'] for l in L if l['bst']!='FAILED')
        assert sum(l['cnt'] for l in C)==x['arr']+x['ex'];assert x['pu']==sum(l['bk'] for l in L if l['bst'] in('PICKED','DELIVERED','LOST'));assert x['rb']==sum(l['bk'] for l in L if l['prev'])
        if x['st']=='COMPLETED':
            assert x['req']==x['can']+x['arr']+x['na'];assert x['na']==sum(l['lost']+l['np'] for l in C);assert sum(l['ob'] for l in C)==sum(l['ov'] for l in C)-x['ex']
n=ok=0
def T(name,g):
    global n,ok;n+=1;ok+=bool(g);print('OK' if g else 'XX',name)
def go(s,w,c,**k):s.pick(w);s.arrive(w);return s.count(w,c,**k)
s=S(4);w=s.book(4);go(s,w,2,dmg=1);s.resolve(False);s.d.execute("insert into A values(71,1,'PARTIAL_LOSS'),(72,1,'DAMAGE'),(73,9,'DAMAGE')")
s.d.execute('update L set lost=1,np=1');s.roll();T('한 줄에 분실 1 + 미동봉 1 + 훼손 1',s.R()['lost']==1 and s.R()['dmg']==1)
T('분실 사고와 훼손 사고를 따로 연결',s.tx(lambda:s.one('update L set la=71,da=72')));T('같은 사고를 두 칸에 넣기 거부',not s.tx(lambda:s.one('update L set la=72')));T('다른 박스의 사고 연결 거부',not s.tx(lambda:s.one('update L set da=73')))
T('사고가 연결된 줄의 수량 정정 거부',not s.fix(1,4));T('마감: 도착 2, 미도착 2',s.close() and s.R()['na']==2);s.check()
s=S(3);a=s.book(2);b=s.book(1);go(s,a,3);go(s,b,0);s.resolve();T('몰아 담기: 미도착 0, 초과 0, 다른 박스 1',s.close() and (s.R()['na'],s.R()['ex'],s.L(b)['ob'])==(0,0,1));s.check()
s=S(3);a=s.book(2);b=s.book(1);go(s,a,4);go(s,b,0);s.resolve();T('몰아 담기 + 초과 1: 처리 전 마감 거부',not s.close());s.excess();T('초과 처리 뒤 마감, 요청 = 도착 3',s.close() and (s.R()['arr'],s.R()['ex'],s.R()['na'])==(3,1,0));s.check()
s=S(2);a=s.book(2);go(s,a,1);T('잘못 센 1을 2로 정정, 이전 값 1 보존',s.fix(a,2) and s.L(a)['pc']==1 and s.R()['arr']==2);s.resolve();T('정정 뒤 마감',s.close());T('마감 뒤 정정 거부',not s.fix(a,1));s.check()
s=S(2);a=s.book(1);b=s.book(1);go(s,a,1);s.fail(b);T('첫 박스 도착 뒤 둘째 방문 실패: 남은 1을 새 반품으로 분리하고 마감',s.cancel(1) and s.resolve() and s.close() and (s.R()['can'],s.R()['arr'],s.R()['na'])==(1,1,0));s.check()
s=S(2);a=s.book(1);b=s.book(1);go(s,a,1);s.fail(b);c=s.book(1,b);go(s,c,1);s.resolve();T('같은 요청에서 재접수',s.close() and s.R()['rb']==1);s.check()
s=S(2);a=s.book(2);s.pick(a);s.arrive(a,True);s.count(a,0);s.resolve();T('박스 분실: 분실 2',s.close() and s.R()['lost']==2);s.check()
s=S(2);a=s.book(2);go(s,a,1);T('원인을 정하지 않고 마감 거부',not s.close());T('집화되지 않은 박스 세기 거부',not S(1).count(1,1))
s=S(1);a=s.book(1);s.fail(a);T('방문 실패 뒤 전부 철회',s.cancel(1) and s.R()['st']=='CANCELED');T('취소 뒤 접수 거부',not s.book(1))
T('도착한 박스에서 빠진 상품을 같은 요청에서 재접수 거부',(lambda q:(go(q,q.book(2),1),not q.book(1))[1])(S(2)))
random.seed(11);ops=done=0
for k in range(700):
    s=S(random.randint(1,5))
    for _ in range(22):
        ws=list(range(1,s.w+1));w=random.choice(ws) if ws else 1;o=random.random()
        if o<.18:s.book(random.randint(1,3),random.choice([None]+ws))
        elif o<.22:s.fail(w)
        elif o<.4:s.pick(w)
        elif o<.56:s.arrive(w,random.random()<.15)
        elif o<.74:
            c=random.randint(0,4);s.count(w,c,random.randint(0,c))
        elif o<.79:s.fix(w,random.randint(0,4))
        elif o<.83:s.cancel(1)
        elif o<.91:s.resolve(random.random()<.5)
        elif o<.95:s.excess()
        else:s.close()
        s.check();ops+=1
    done+=s.R()['st']=='COMPLETED'
print(ok,'/',n,'무작위',ops,'번, 마감',done)
# 결정 이력 기록
def J(o):return json.dumps(o,ensure_ascii=False,separators=(',',':'))
dec={'f':'ACCIDENT_DECISION/1','seq':12,'code':'APPROVED_PARTIAL','at':'2026-12-20T15:30:00.123456','claim':999999999,'approved':999999999,'reason':'가'*167}
obj={'f':'ACCIDENT_OBJECTION/1','seq':12,'at':'2026-12-22T09:00:00.123456','decisionAt':'2026-12-20T15:30:00.123456','ground':'가'*167}
print('기록 길이',len(J(dec)),len(J(obj)),'따옴표·줄바꿈만 채우면',len(J({**dec,'reason':'"'*167})))
random.seed(5);res={}
for k in range(1500):
    q=random.randint(1,6);s=S(q);prev=None
    while True:
        x=s.R();left=x['req']-x['can']-x['bk']
        if left<=0 or x['st'] in('CANCELED','COMPLETED'):break
        if random.random()<.1:s.cancel(1);continue
        w=s.book(random.randint(1,left),prev);prev=None
        if random.random()<.2:s.fail(w);prev=w;continue
        s.pick(w);s.check()
        if random.random()<.5 or True:
            s.arrive(w,random.random()<.1);c=0 if s.L(w)['bst']=='LOST' else random.randint(0,s.L(w)['bk']+1);s.count(w,c,random.randint(0,c))
            if random.random()<.15:s.fix(w,random.randint(0,3))
        s.check()
        if sum(l['bk'] for l in s.L() if l['bst']!='FAILED')+s.R()['can']>=q:break
    if s.R()['st']=='IN_PROGRESS':
        while s.R()['can']+sum(l['bk'] for l in s.L() if l['bst']!='FAILED')<q and s.cancel(1):pass
        s.resolve(random.random()<.5)
        if s.R()['ex']:s.excess()
        s.close()
    s.check();st=s.R()['st'];res[st]=res.get(st,0)+1
print('마감까지',res)
