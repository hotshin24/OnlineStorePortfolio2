"""2~4차 재설계 대상 사이의 의존 관계 (문서 검증용, DB는 쓰지 않는다).
읽는 것: 설계 원본 tools/pdfgen/*/data.py, 2차 확정·초안 md, 3차 도구/설계/*.txt, 4차 도구/spec.py. 고치지 않는다.
쓰는 법: python3 docs/db/통합검토_2~4차/도구/deps.py [--md]   (--md면 붙임 표를 마크다운으로)
FK와 '값 참조'(FK 없이 번호만 적는 칸)를 제약 칸 글에서 읽는다. 초안의 글을 읽은 것이라 답에 따라 바뀐다."""
import os,re,sys,glob,io,contextlib,importlib.util
from collections import defaultdict,Counter
H=os.path.dirname(os.path.abspath(__file__)); DB=os.path.dirname(os.path.dirname(H)); R=os.path.dirname(os.path.dirname(DB))
sys.path[:0]=[R+'/tools/pdfgen/ddl',R+'/tools/pdfgen/util',DB+'/4차재설계/도구',DB+'/2차재설계/모형시험']
import model as M, phase_plan as P, spec
MODS=['cols','prd','ord','pay','inv','dlv','common','adm','sys','bat','ntf','stat','prm','dsp','rvw','clm','cs','wms','stl','sou','aidb']
base={}
for f in MODS:
    for t in M._load(f).T: base[t['t']]=dict(ko=t['ko'],cols={c[0]:(c[6] or '') for c in M.biz_cols(t)},idx=' '.join(map(str,t.get('idx') or [])))
def fk(s): return re.findall(r'FK → `(\w+)`',s)
with contextlib.redirect_stdout(io.StringIO()): import check_drafts as C
two={x[0]:set(x[3] or []) for x in C.WANT}; text2=defaultdict(str)
for t in two: text2[t]=C.sec(t)
CONF=set()
for f in glob.glob(DB+'/2차재설계/확정설계_*.md'):
    for p in re.split(r'\n## ',open(f,encoding='utf-8').read())[1:]:
        h=p.split('\n')[0]
        for t in re.findall(r'`((?:PRM|DLV|MBR|SCM|PAY|INV|ORD)_\w+)`',h): CONF.add(t); text2[t]+=p
for t,ph in P.PLAN.items():
    if ph=='2차' and t not in two: CONF.add(t)
D={}   # 표 → (차수, 한글, {(부모, 칸)}, {(값 참조 칸)})
for t in sorted(CONF|set(two)):
    e=set(); b=base.get(t,dict(ko='(신설)',cols={}))
    for c,k in b['cols'].items():
        if c not in two.get(t,()): e|={(x,c) for x in fk(k)}
    for r in C.rows(text2[t]): e|={(x,r[0]) for x in re.findall(r'`(\w+)`',' '.join(re.findall(r'FK → `\w+`',r[4])))}
    D[t]=('2차',b['ko'],e)
ALL=defaultdict(set)
for t,b in base.items():
    for c,k in b['cols'].items():
        for x in fk(k): ALL[c].add(x)
for f in sorted(glob.glob(DB+'/3차재설계/도구/설계/*.txt')):
    t=None
    for l in open(f,encoding='utf-8'):
        l=l.rstrip('\n')
        if l.startswith('@'): a=l[1:].split('|'); t=a[0].strip(); D[t]=('3차',a[1].strip(),set())
        elif t and l[:1]=='=':
            c=re.match(r'=(\w+)',l)[1]; own=base.get(t,{}).get('cols',{}).get(c)
            for x in (fk(own) if own is not None else (ALL[c] if len(ALL[c])==1 else [])): D[t][2].add((x,c))
            for x in fk(l): D[t][2].add((x,c))
        elif t and l[:1]=='+':
            c=re.match(r'\+(\w+)',l)[1]
            for x in fk(l): D[t][2].add((x,c))
for t,s in spec.S.items():
    b=base.get(t,dict(ko='',cols={})); e={(x,c) for c,k in b['cols'].items() if c not in s['drop'] for x in fk(k)}
    for a in s['add']: e|={(x,a[0]) for x in fk(a[5])}
    D[t]=('4차',b['ko'],e)
def ph(t): return D[t][0] if t in D else P.PLAN.get(t,'1차')
n=Counter(v[0] for v in D.values()); print('재설계 대상 표(제안 뒤)',dict(n),'합',len(D))
E=[(t,c,x) for t,v in D.items() for x,c in v[2]]
print('FK 선',len(E)); m=Counter((ph(t),ph(x)) for t,c,x in E); print('차수(자식→부모)',dict(sorted(m.items())))
unk={x for _,_,x in E if x not in base and x not in D}; print('설계 어디에도 없는 부모:',sorted(unk) or '없음')
ORD=['1차','2차','3차','4차']
late=[e for e in E if ORD.index(ph(e[2]))>ORD.index(ph(e[0]))]
cross=[e for e in E if ph(e[2])!=ph(e[0]) and ph(e[2])!='1차' and e not in late]
print('앞 차수 표가 뒤 차수 표를 가리킴',len(late)); print('뒤 차수 표가 앞 차수(2·3차) 표를 가리킴',len(cross))
# 1차 표가 2~4차 표를 가리키는 칸
one=[(t,c,x) for t,b in base.items() if t not in D and P.PLAN.get(t,'1차')=='1차' for c,k in b['cols'].items() for x in fk(k) if ph(x)!='1차']
print('1차 표의 칸이 2~4차 표를 가리킴(FK 제약은 그 차수)',len(one))
# 순환(자기 참조 제외)
G=defaultdict(set)
for t,c,x in E:
    if t!=x: G[t].add(x)
for t,b in base.items():
    if t not in D:
        for c,k in b['cols'].items():
            for x in fk(k):
                if x!=t: G[t].add(x)
sys.setrecursionlimit(9999); I={};L={};S=[];on=set();cy=[]
def go(v):
    I[v]=L[v]=len(I); S.append(v); on.add(v)
    for w in sorted(G[v]):
        if w not in I: go(w); L[v]=min(L[v],L[w])
        elif w in on: L[v]=min(L[v],I[w])
    if L[v]==I[v]:
        k=[]
        while True:
            w=S.pop(); on.discard(w); k.append(w)
            if w==v: break
        if len(k)>1: cy.append(k)
for v in sorted(list(G)):
    if v not in I: go(v)
print('순환 묶음',len(cy)); 
for k in cy: print('  ',len(k),sorted(k))
par=Counter(x for t,c,x in E if x!=t); print('많이 가리켜지는 부모',par.most_common(16))
gone=[t for t in base if P.PLAN.get(t) and t not in D]; print('계획표에 있는데 재설계 뒤 없어지는 표',gone)
if '--md' in sys.argv:
    def tb(h,L):
        print(f'\n### {h} ({len(L)}개)\n\n| 자식 표 | 차수 | 칸 | 부모 표 | 차수 |\n|---|---|---|---|---|')
        for t,c,x in sorted(L,key=lambda e:(ph(e[0]),e[0],e[1])): print(f'| `{t}` | {ph(t)} | `{c}` | `{x}` | {ph(x)} |')
    tb('앞 차수 표가 뒤 차수 표를 가리킴',late); tb('뒤 차수 표가 2·3차 표를 가리킴',cross); tb('1차 표의 칸이 2~4차 표를 가리킴',one)
if '--parent' in sys.argv:
    for p in sys.argv[sys.argv.index('--parent')+1:]:
        L=[(ph(t),t,c) for t,c,x in E if x==p]+[('1차',t,c) for t,b in base.items() if t not in D and not P.PLAN.get(t) for c,k in b['cols'].items() if p in fk(k)]
        print(f'\n[{p}] 가리키는 칸 {len(L)}개'); 
        for q in ORD: print('  ',q,', '.join(f'{t}.{c}' for a,t,c in sorted(L) if a==q) or '-')
