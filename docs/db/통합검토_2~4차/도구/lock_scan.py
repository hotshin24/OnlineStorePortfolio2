"""1차 코드의 잠금 문장 전수 (코드 검토용, DB는 쓰지 않는다).
쓰는 법: git archive origin/main backend/src/main db/migration | tar x -C <폴더>; python3 lock_scan.py <폴더>
백엔드 매퍼의 UPDATE·DELETE·FOR UPDATE/SHARE 문마다 WHERE에 나온 컬럼과, 그 테이블에서 그 컬럼으로 시작하는 인덱스를 짝짓는다.
짝이 없으면 '확인 필요'로 낸다. 실제 실행 계획이 아니므로 EXPLAIN으로 확정해야 한다."""
import re,sys,glob,os,html
R=sys.argv[1]; idx={}
for f in sorted(glob.glob(R+'/db/migration/V*.sql')):
    s=open(f,encoding='utf-8').read()
    for m in re.finditer(r'CREATE TABLE (\w+) \((.*?)\n\)',s,re.S):
        t=m[1]; L=idx.setdefault(t,[])
        for line in m[2].split('\n'):
            k=re.search(r'(?:PRIMARY KEY|UNIQUE KEY \w+|KEY \w+|CONSTRAINT \w+ UNIQUE(?: KEY)?)\s*\((.*)\)',line)
            if k and 'FOREIGN' not in line: L.append(k[1])
    for m in re.finditer(r'(?:CREATE (?:UNIQUE )?INDEX \w+ ON (\w+)|ALTER TABLE (\w+) ADD (?:UNIQUE )?(?:KEY|INDEX) \w+)\s*\((.*?)\);',s): idx.setdefault(m[1] or m[2],[]).append(m[3])
def lead(t): return {re.sub(r'\W.*','',x.strip().strip('(')) for x in idx.get(t,[])}
tot=0; bad=[]; kinds={}
for f in sorted(glob.glob(R+'/backend/src/main/resources/mapper/**/*.xml',recursive=True)):
    s=re.sub(r'<!--.*?-->','',open(f,encoding='utf-8').read(),flags=re.S)
    frag=dict(re.findall(r'<sql id="(\w+)">(.*?)</sql>',s,re.S))
    for m in re.finditer(r'<(select|update|delete|insert) id="(\w+)"[^>]*>(.*?)</\1>',s,re.S):
        b=re.sub(r'<include refid="(\w+)"\s*/?>',lambda k:frag.get(k[1],''),m[3]); b=re.sub(r'<selectKey.*?</selectKey>','',b,flags=re.S); b=html.unescape(re.sub(r'<[^>]+>',' ',b))
        up=re.search(r'\b(UPDATE|DELETE)\b',b.strip()[:12]); lk=re.search(r'FOR (UPDATE|SHARE)',b)
        if not(up or lk): continue
        tot+=1; k=(up and up[1]) or 'FOR '+lk[1]; kinds[k]=kinds.get(k,0)+1
        t=(re.search(r'^\s*UPDATE\s+(\w+)',b) or re.search(r'\bFROM\s+(\w+)',b))
        t=t[1] if t else '?'; w=b.split('WHERE',1)[1] if 'WHERE' in b else ''
        cols=set(re.findall(r'(?:\w+\.)?([A-Z][A-Z0-9_]+)\s*(?:=|IN\b|<|>|BETWEEN)',w))
        if not (cols & lead(t)): bad.append((os.path.basename(f),m[2],k,t,' '.join(w.split())[:150]))
print('잠금 문장',tot,kinds); print('맨 앞 컬럼이 맞는 인덱스를 못 찾은 문장',len(bad))
for b in bad: print(' | '.join(b))
