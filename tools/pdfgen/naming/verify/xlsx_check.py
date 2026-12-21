import os
exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)),"xl.py")).read())
import os,unicodedata,re,glob,collections,sys
import os
R=os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..', '..')); SUF=sys.argv[1]
ddl=''.join(open(f).read() for f in glob.glob(R+'/db/migration/V*__*.sql') if int(re.search(r'/V(\d+)__',f).group(1))<=12)
cols={};tl={}
for m in re.finditer(r"CREATE TABLE (\w+) \((.*?)\n\)[^;]*?COMMENT='([^|]*) \|",ddl,re.S):
    tl[m.group(1)]=m.group(3).strip()
    for l in m.group(2).split('\n'):
        mm=re.match(r"\s+([A-Z][A-Z0-9_]+) .*COMMENT '([^|']*) \|",l)
        if mm and not l.strip().startswith('CONSTRAINT'): cols[(m.group(1),mm.group(1))]=mm.group(2).strip()
seen=set(); bad=[]; files=0; tbad=[]
for dp,dn,fn in os.walk(R+'/docs/pdf'):
    for x in fn:
        nx=unicodedata.normalize('NFC',x)
        if x.startswith('._') or not nx.endswith(SUF): continue
        files+=1
        for sn,rows in sheets(os.path.join(dp,x)).items():
            p=sn.split(' ',1)
            if len(p)<2: continue
            if p[1] not in tl:
                c=[k for k in tl if k.startswith(p[1])]
                if len(c)!=1: continue
                p[1]=c[0]
            t=p[1]
            for r in rows:
                if r.get('A')=='논리명' and not (r.get('C','')+' (').startswith(tl[t]+' ('): tbad.append((t,tl[t],r.get('C')[:40]))
                vals=list(r.values())
                for i,v in enumerate(vals):
                    if (t,v) in cols and i+1<len(vals):
                        seen.add((t,v)); lg=vals[i+1]
                        if not (lg==cols[(t,v)] or lg.startswith(cols[(t,v)]+' (')): bad.append((t,v,cols[(t,v)],lg[:50]))
print(sorted(set(tl)-{k[0] for k in seen}));print(SUF,'files',files,'tables',len({k[0] for k in seen}),'cols',len(seen),'mismatch',len(bad),'table logical mismatch',len(tbad))
for b in (bad+tbad)[:10]: print(b)
