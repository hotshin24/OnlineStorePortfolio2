import json,re,csv,collections,sys
import os
R=os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..', '..'))
D=json.load(open(R+'/docs/db/naming/approved_changes.json')); rows=D['approved']+D['linked']
mp={}
for r in rows:
    for a,b in (('현재 테이블명','확정 테이블명'),('현재 컬럼명','확정 컬럼명'),('현재 제약 이름','확정 제약 이름'),('현재 참조 문자열','확정 참조 문자열')):
        if r.get(a) and r.get(b) and r[a]!=r[b]: mp.setdefault(r[a],set()).add(r[b])
    if r.get('현재 코드값') and r.get('확정 코드값'):
        o=r['현재 코드값'].split('.',1)[-1]
        if o!=r['확정 코드값']: mp.setdefault(o,set()).add(r['확정 코드값'])
        g=r['현재 코드값'].split('.',1)[0]
sup=list(csv.DictReader(open(R+'/docs/db/naming/supplement_changes.tsv',encoding='utf-8-sig'),delimiter='\t'))
def norm(a,b):
    ta=re.split(r'([A-Z][A-Z0-9_]{2,})',a); tb=re.split(r'([A-Z][A-Z0-9_]{2,})',b)
    if len(ta)!=len(tb): return False
    return all(p==q or (p in mp and q in mp[p]) for p,q in zip(ta,tb))
def src(text): return text.replace('`','')
d=json.load(open(sys.argv[1]))['결과']
cls=collections.defaultdict(list)
for k in ('컬럼 설명 변경','테이블 COMMENT'):
  for x in d[k]:
    a,b=x['기준'],x['실제']
    if k=='테이블 COMMENT':
        a=a.split(' | ',2)[-1]; b=b.split(' | ',2)[-1]
        if a==b: cls['T:논리명만']+=[x]; continue
    if norm(a,b): cls[k+':승인 이름 연계']+=[x]; continue
    a2=a
    for s in sup:
        o=src(s['기존 문구']); n=src(s['확정 문구'])
        if o and o in a2: a2=a2.replace(o,n)
    if a2==b or norm(a2,b): cls[k+':보완 TEXT 행']+=[x]; continue
    cls[k+':기타']+=[x]
for k,v in cls.items(): print(k,len(v))
json.dump(cls,open(os.path.join(os.path.dirname(sys.argv[1]),'desc_classes.json'),'w'),ensure_ascii=False,indent=1)
