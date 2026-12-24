import random,itertools,sqlite3
from datetime import date,timedelta
random.seed(3)
# 1. 원래 클레임 + 후속 클레임: 수량과 금액
bad=0;late=foll=0
for _ in range(20000):
    q=random.randint(1,6);amt=random.randint(1000,300000);boxes=[];left=q
    while left: b=random.randint(1,left);boxes.append([b,random.choice(['now','late','fail'])]);left-=b
    arr=sum(random.randint(0,b) if s=='now' else 0 for b,s in boxes)
    ret=0;paid=0
    def refund(n):
        global bad
        nonlocal_ret=ret+n
        a=amt-paid if nonlocal_ret==q else amt*n//q   # 마지막 회차는 남은 금액
        return a
    if arr: paid+=refund(arr);ret+=arr
    transit=sum(b for b,s in boxes if s=='late');fail=sum(b for b,s in boxes if s=='fail');open_=0
    miss=q-ret  # 원래 클레임의 미도착(거절) = 다시 신청 가능한 최대
    # 고객이 빠진 것을 바로 새로 신청: 오는 중인 수량은 빼고, 후속 합계 상한
    want=random.randint(0,q);ok=min(want,miss-transit);foll+=ok
    la=random.randint(0,transit);late+=la     # 늦은 박스가 도착해 센 수량
    for n in (la,ok):
        if n: 
            if ret+n>q: bad+=1
            paid+=refund(n);ret+=n
    if ret>q or paid>amt or (ret==q and paid!=amt): bad+=1
print('후속 클레임 20000건: 늦은 도착',late,'후속 신청',foll,'초과 환불·수량',bad)
# 2. 두 박스를 동시에 셈: 모든 실행 순서 (READ COMMITTED: 남의 커밋만 보임)
def run(lock):
    wrong=0;tot=0
    st=(['lock'] if lock else [])+['count','sum','write','commit']
    for order in set(itertools.permutations([0]*len(st)+[1]*len(st))):
        pc=[0,0];com={};own=[{},{}];s=[0,0];R=0;holder=None;pend=[None,None];okk=True;q=list(order);Rw=None
        # 잠금 대기: 못 나아가면 그 차례를 뒤로 미룸
        guard=0
        while q and guard<200:
            guard+=1;t=q.pop(0);op=st[pc[t]]
            if op=='lock' and holder not in(None,t): q.append(t);continue
            if op=='write' and Rw not in(None,t): q.append(t);continue
            if op=='lock':holder=t
            elif op=='count':own[t]={t:t+1}
            elif op=='sum':s[t]=sum({**com,**own[t]}.values())
            elif op=='write':Rw=t;pend[t]=s[t]
            else:
                com.update(own[t]);R=pend[t];Rw=None
                if holder==t:holder=None
            pc[t]+=1
        tot+=1;wrong+=R!=3
    return wrong,tot
from functools import lru_cache
def orders(n):
    for c in itertools.combinations(range(2*n),n): yield [0 if i in c else 1 for i in range(2*n)]
itertools_perm=itertools.permutations
itertools.permutations=lambda l:(tuple(o) for o in orders(len(l)//2))
print('동시 수량 확인 — 요청 상품을 먼저 잠그지 않으면 (틀림, 전체)',run(False),'먼저 잠그면',run(True))
# 3. 운임표 겹침: 기간 × 무게 구간. 식과 하나씩 세기 대조
def ov(a,b): 
    I=10**9
    return a[0]<=(b[1] or I) and b[0]<=(a[1] or I) and a[2]<(b[3] or I) and b[2]<(a[3] or I)
def brute(a,b): return any(a[0]<=d<=(a[1] or 99) and b[0]<=d<=(b[1] or 99) and a[2]<w<=(a[3] or 99) and b[2]<w<=(b[3] or 99) for d in range(1,8) for w in range(1,8))
R=[(s,e,l,h) for s in range(1,5) for e in [None]+list(range(s,6)) for l in range(0,4) for h in [None]+list(range(l+1,6))]
print('운임표 겹침',len(R)**2,'쌍, 다른 결과',sum(ov(a,b)!=brute(a,b) for a in R for b in R))
# 4. CHECK
d=sqlite3.connect(':memory:');d.executescript('''create table RATE(ty,area,lo int,hi int,bf int,sf int,rf int,s,e,rb int,vb int,vat,vrv int,rv int,del,
check(e is null or e>=s),check(lo>=0 and (hi is null or hi>lo)),check(bf>=0 and sf>=0),check(area<>'NONE' or sf=0),check((ty='SHIP')=(rf is not null)),check(rf is null or rf>=0),
check((vb is null)=(vat is null) and (vb is null)=(vrv is null) and (vb is null or vb<>rb) and (vrv is null or vrv=rv)));
create unique index U on RATE(ty,area,lo,s) where del is null;
create table AREA(pc,dong,area,s,e,dy,py,why,da int,pa int,ga,src,chk,rb int,vb int,vat,vrv int,rv int,del,
check(pc glob '[0-9][0-9][0-9][0-9][0-9]'),check(dong is null or (length(dong)=10 and dong not glob '*[^0-9]*')),check(area<>'NONE' or dong is not null),check(e is null or e>=s),
check((dy='N' or py='N')=(why is not null)),check(da between 0 and 30 and pa between 0 and 30),check((dy='Y' or da=0) and (py='Y' or pa=0)),check(ga='N' or dy='Y'),
check((vb is null)=(vat is null) and (vb is null)=(vrv is null) and (vb is null or vb<>rb) and (vrv is null or vrv=rv)));
create unique index V on AREA(pc,coalesce(dong,''),s) where del is null;''')
n=g=0
def t(nm,exp,tb,base,**k):
    global n,g
    v={**base,**k};n+=1
    try:d.execute(f"insert into {tb}({','.join(v)}) values({','.join('?'*len(v))})",list(v.values()));r=True
    except sqlite3.IntegrityError:r=False
    g+=r==exp
    if r!=exp:print('XX',nm)
B=dict(ty='SHIP',area='NONE',lo=0,hi=5000,bf=2500,sf=0,rf=2500,s='2027-01-01',e=None,rb=7,rv=0)
t('정상',1,'RATE',B);t('같은 구간·시작일',0,'RATE',B);t('다음 무게 구간',1,'RATE',B,lo=5000,hi=None);t('일반 지역 할증',0,'RATE',B,s='2027-02-01',sf=100);t('회수에 반송 운임',0,'RATE',B,ty='PICKUP');t('회수',1,'RATE',B,ty='PICKUP',rf=None)
t('무게 상한 ≤ 하한',0,'RATE',B,s='2027-03-01',lo=5,hi=5);t('본인 확인',0,'RATE',B,s='2027-04-01',vb=7,vat='t',vrv=0);t('확인 뒤 수정',0,'RATE',B,s='2027-05-01',vb=9,vat='t',vrv=0,rv=1);t('다른 사람 확인',1,'RATE',B,s='2027-06-01',vb=9,vat='t',vrv=0);t('종료 < 시작',0,'RATE',B,s='2027-07-01',e='2027-06-30')
A=dict(pc='40200',dong=None,area='ISLAND_MOUNTAIN',s='2027-01-01',e=None,dy='Y',py='N',why='FERRY_ONLY',da=3,pa=0,ga='N',src='ASSUMPTION',rb=7,rv=0)
t('울릉도 회수 불가',1,'AREA',A);t('이유 없는 회수 불가',0,'AREA',A,s='2027-02-01',why=None);t('우편번호 전체를 일반으로',0,'AREA',A,s='2027-03-01',area='NONE');t('법정동만 일반(예외)',1,'AREA',A,dong='4794025021',area='NONE',py='Y',why=None,da=0);t('같은 우편번호·시작일',0,'AREA',A);t('배송 불가인데 도착 보장',0,'AREA',A,s='2027-04-01',dy='N',da=0,ga='Y');t('4자리 우편번호',0,'AREA',A,pc='4020');t('회수 불가인데 회수 추가 일수',0,'AREA',A,s='2027-05-01',pa=2);t('확인자 = 등록자',0,'AREA',A,s='2027-06-01',vb=7,vat='t',vrv=0)
print('기준표 CHECK',g,'/',n)
