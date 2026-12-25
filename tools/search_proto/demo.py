import re,json,sys
def rows(path,table):
    out=[]
    for l in open(path,encoding='utf-8'):
        m=re.match(r"INSERT INTO "+table+r" \(([^)]*)\) VALUES \((.*)\);\s*$",l)
        if not m: continue
        v=[];s=m[2];i=0;cur='';q=False;dep=0
        while i<len(s):
            c=s[i]
            if q:
                if c=="'" and s[i+1:i+2]=="'": cur+="'"; i+=1
                elif c=="\\" : cur+=s[i+1]; i+=1
                elif c=="'": q=False
                else: cur+=c
            elif c=="'": q=True
            elif c=='(' : dep+=1; cur+=c
            elif c==')' : dep-=1; cur+=c
            elif c==',' and dep==0: v.append(cur.strip()); cur=''
            else: cur+=c
            i+=1
        v.append(cur.strip()); out.append(dict(zip([x.strip() for x in m[1].split(',')],v)))
    return out
if __name__=='__main__':
    d='db/demo/demo.sql'; seed='db/migration/V13__seed.sql'
    cat={r['CATEGORY_ID']:r for p in (seed,d) for r in rows(p,'PRD_CATEGORY')}
    col={r['COLOR_ID']:r for r in rows(d,'PRD_COLOR')}
    by={(r['LARGE_CATEGORY_CD'],r.get('MIDDLE_CATEGORY_CD','NULL'),r.get('SMALL_CATEGORY_CD','NULL')):r for r in cat.values()}
    sc={}
    for r in rows(d,'PRD_STYLE_COLOR'): sc.setdefault(r['STYLE_ID'],[]).append(r)
    P=[]
    for r in rows(d,'PRD_STYLE'):
        c=cat[r['CATEGORY_ID']]; L,M,S=c['LARGE_CATEGORY_CD'],c.get('MIDDLE_CATEGORY_CD','NULL'),c.get('SMALL_CATEGORY_CD','NULL')
        cs=[x for x in ((L,'-','-'),(L,M,'-'),(L,M,S),(L,'NONE','NONE'),(L,M,'NONE'),(L,'',''),(L,M,''),(L,'NULL','NULL'),(L,M,'NULL')) if x in by]
        P.append(dict(id=int(r['STYLE_ID']),no=r['STYLE_NO'],nm=r['STYLE_NM'],g=r['TARGET_GENDER_CD'],price=int(r['CURRENT_SALE_PRICE_AMT']),status=r['SALE_STATUS_CD'],shown=r['PC_EXPOSURE_YN'],
          cats=[[by[x]['CATEGORY_NM'],by[x]['CATEGORY_ENGLISH_NM']] for x in dict.fromkeys(cs)],cols=[[x['COLOR_DISPLAY_NM'],col[x['COLOR_ID']]['COLOR_NM'],col[x['COLOR_ID']]['COLOR_ENGLISH_NM'],col[x['COLOR_ID']]['COLOR_FAMILY_CD']] for x in sc.get(r['STYLE_ID'],[])]))
    json.dump(P,open(sys.argv[1],'w'),ensure_ascii=False,indent=0); print(len(P),P[0],P[60])
    import collections; print(collections.Counter(w for p in P for w in re.findall(r"[A-Za-z'-]+",p['nm'])).most_common(400)); print(sorted({tuple(c) for p in P for c in p['cats']})); print(sorted({(c[0],c[3]) for p in P for c in p['cols']}))
