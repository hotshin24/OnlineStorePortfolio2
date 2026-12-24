import sqlite3
from datetime import date,timedelta
def y1(s):
    if s is None:return None
    d=date.fromisoformat(s[:10])
    try:return d.replace(year=d.year+1).isoformat()
    except ValueError:return d.replace(year=d.year+1,day=28).isoformat()
def ad(s,n): return None if s is None else (date.fromisoformat(s[:10])+timedelta(n)).isoformat()
db=sqlite3.connect(':memory:');db.create_function('Y1',1,y1,deterministic=True);db.create_function('AD',2,ad,deterministic=True)
db.executescript('''create table A(id integer primary key, wb int not null, ty text not null, st text not null default 'RECEIVED', stc text not null, 
det text not null, cno text, cat text, fu text, ndl text, nat text, bdt text, exp text, camt int, clat text, prf text, due text,
srq text, sdue text, ssb text, dat text, dcd text, aamt int, rej text, ramt int, rat text, obj text, crs text, inq int, rv int not null default 0,
constraint C01 check(ty not in('PARTIAL_LOSS','DAMAGE') or (ndl is not null and bdt is not null)),
constraint C02 check(ndl is null or (bdt is not null and ndl=AD(bdt,14))),
constraint C03 check((cno is null)=(cat is null) and (st not in('COURIER_ACCEPTED','COMPENSATION_CLAIMED','COMPENSATION_DECIDED') or cno is not null)),
constraint C04 check(st not in('COURIER_NOTIFIED','COURIER_ACCEPTED','COMPENSATION_CLAIMED','COMPENSATION_DECIDED') or nat is not null),
constraint C05 check(st<>'CLOSED' or fu is null),
constraint C06 check((bdt is null)=(exp is null) and (bdt is null or exp=Y1(bdt))),
constraint C07 check(ty<>'TOTAL_LOSS' or bdt is not null),
constraint C08 check((prf is null)=(due is null) and (prf is null or due=AD(prf,30))),
constraint C09 check(srq is not null or (sdue is null and ssb is null)),
constraint C10 check((clat is null or (camt is not null and camt>=1)) and (st not in('COMPENSATION_CLAIMED','COMPENSATION_DECIDED') or clat is not null)),
constraint C11 check((dat is null)=(dcd is null) and (dat is null)=(aamt is null) and (st<>'COMPENSATION_DECIDED' or dat is not null) and (dat is null or clat is not null)),
constraint C12 check(case when dcd is null then 1 when camt is null then 0 when dcd='APPROVED_FULL' then aamt=camt when dcd='APPROVED_PARTIAL' then aamt>0 and aamt<camt when dcd='REJECTED' then aamt=0 and rej is not null else 0 end),
constraint C13 check((ramt is null)=(rat is null) and (ramt is null or (aamt is not null and ramt between 0 and aamt))),
constraint C14 check(obj is null or dat is not null),
constraint C15 check((st='CLOSED')=(crs is not null)),
constraint C16 check(case crs when 'SETTLEMENT_CONFIRMED' then ramt is not null and aamt is not null and ramt=aamt and aamt>0 when 'REJECTION_ACCEPTED' then dcd is not null and dcd='REJECTED' when 'LIABILITY_EXPIRED' then exp is not null else 1 end));
create unique index U1 on A(wb,ty,(case when st<>'CLOSED' then 1 end));
create table H(id integer primary key,acc int,rv int,bf text,af text,at text,unique(acc,rv));''')
n=ok=0
def t(name,exp,*q):
    global n,ok;n+=1;db.execute('savepoint s');r='통과'
    try:
        for x in q:
            c=db.execute(x)
            if x.startswith('update') and c.rowcount==0: r='0행';break
    except sqlite3.IntegrityError as e: r='거부 '+str(e).split(':')[-1].strip()
    db.execute('rollback to s');db.execute('release s');good=r.startswith(exp);ok+=good;print('OK' if good else 'XX',name,'→',r)
def ins(i=1,wb=5,ty='DAMAGE',**k):
    d=dict(id=i,wb=wb,ty=ty,stc="'2026-12-05 10:00'",det="'2026-12-05 09:00'")
    if ty in('PARTIAL_LOSS','DAMAGE'): d.update(ndl="'2026-12-17'",bdt="'2026-12-03'",exp="'2027-12-03'")
    d['ty']=f"'{ty}'";d.update(k);return f"insert into A({','.join(d)}) values({','.join(map(str,d.values()))})"
G=" where id=1 and st<>'CLOSED'"
def up(s,g=G):return 'update A set '+s+',rv=rv+1'+g
nt=up("st='COURIER_NOTIFIED',nat='2026-12-05 11:00',stc='2026-12-05 11:00'")
ac=up("st='COURIER_ACCEPTED',cno='C1',cat='2026-12-06',stc='2026-12-06'")
cl=up("st='COMPENSATION_CLAIMED',camt=100000,clat='2026-12-07',prf='2026-12-07',due='2027-01-06',stc='2026-12-07'")
de=up("st='COMPENSATION_DECIDED',dat='2026-12-20',dcd='APPROVED_PARTIAL',aamt=80000,stc='2026-12-20'")
rj=up("st='COMPENSATION_DECIDED',dat='2026-12-20',dcd='REJECTED',aamt=0,rej='포장 불량',stc='2026-12-20'")
rc=up("ramt=80000,rat='2026-12-27'");cz=up("st='CLOSED',crs='SETTLEMENT_CONFIRMED',fu=null,stc='2026-12-27 14:00'")
base=[ins(),nt,ac,cl,de]
t('정상 흐름: 접수→통지→접수 확인→청구→일부 승인→수령→종결','통과',*base,rc,cz)
t('나눠 받기 50,000 → 80,000 → 종결','통과',*base,up("ramt=50000,rat='2026-12-25'"),rc,cz)
t('일부만 받고 대사 완료 종결','거부',*base,up("ramt=50000,rat='2026-12-25'"),cz)
t('거절 → 이의 제기 → 일부 승인으로 다시 결정','통과',ins(),nt,ac,cl,rj,up("obj='2026-12-22'"),up("dat='2027-01-05',dcd='APPROVED_PARTIAL',aamt=80000,rej=null"))
t('결정 전에 이의 제기','거부',ins(),nt,ac,cl,up("obj='2026-12-22'"))
t('거절 수용 종결','통과',ins(),nt,ac,cl,rj,up("st='CLOSED',crs='REJECTION_ACCEPTED',stc='2026-12-28'"))
t('승인받고 거절 수용으로 종결','거부',*base,up("st='CLOSED',crs='REJECTION_ACCEPTED'"))
t('종결 뒤 담당자·메모 같은 일반 수정','0행',*base,rc,cz,up("fu='2027-01-01'"))
t('종결 뒤 받은 금액 고치기','0행',*base,rc,cz,up("ramt=70000"))
t('종결 뒤 다시 열기','0행',*base,rc,cz,up("st='RECEIVED',crs=null"))
t('종결 뒤 문의 파기로 문의 칸만 비움','통과',*base,rc,cz,"update A set inq=null,rv=rv+1 where id=1")
t('통지 일시 없이 통지 상태','거부',ins(),up("st='COURIER_NOTIFIED'"))
t('접수 번호 없이 접수 확인','거부',ins(),nt,up("st='COURIER_ACCEPTED'"))
t('통지 기한이 수령일 + 13일','거부',ins(ndl="'2026-12-16'"))
t('훼손인데 기산 일자 없음','거부',ins(bdt='null',exp='null'))
t('받지 못한 연착 (기한 미산정)','통과',ins(ty='DELAY'))
t('연착 → 전부 멸실, 인도 예정일로 기산','통과',ins(ty='DELAY'),up("ty='TOTAL_LOSS',bdt='2026-12-05',exp='2027-12-05'"))
t('연착 → 전부 멸실, 기산 일자 비움','거부',ins(ty='DELAY'),up("ty='TOTAL_LOSS'"))
t('연착 도착으로 손해 없음 종결','통과',ins(ty='DELAY'),up("st='CLOSED',crs='NO_LOSS'"))
t('기한 미산정인데 책임 기간 경과로 종결','거부',ins(ty='DELAY'),up("st='CLOSED',crs='LIABILITY_EXPIRED'"))
t('윤년 2028-02-29 기산 → 2029-02-28 소멸','통과',ins(ty='TOTAL_LOSS',bdt="'2028-02-29'",exp="'2029-02-28'"))
t('서류 제출 + 30일이 아닌 배상 기한','거부',ins(prf="'2026-12-07'",due="'2027-01-07'"))
t('같은 박스에 열린 훼손 사고 두 번','거부',ins(),ins(2))
t('같은 박스에 훼손과 일부 멸실','통과',ins(),ins(2,ty='PARTIAL_LOSS'))
t('종결한 뒤 같은 유형 새 사고','통과',ins(),up("st='CLOSED',crs='DUPLICATE_CASE'"),ins(2))
t('종결인데 사유 없음','거부',ins(),up("st='CLOSED'"))
t('승인액보다 많이 받음','거부',*base,up("ramt=90000,rat='2026-12-27'"))
t('보완 요청 없이 보완 제출','거부',ins(),up("ssb='2026-12-10'"))
print(ok,'/',n)
# 종결 일시 = 상태 변경 일시 불변 확인
db.execute(ins())
for q in(nt,ac,cl,de,rc,cz):db.execute(q)
a=db.execute('select stc from A').fetchone()[0]
for q in(up("fu='2027-01-01'"),up("ramt=1"),"update A set inq=null,rv=rv+1 where id=1"):db.execute(q)
print('종결 시각 유지',a,db.execute('select stc,rv from A').fetchone())
