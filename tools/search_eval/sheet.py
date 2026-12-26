"""데모 상품 148개를 정답을 매기기 좋게 한 줄씩. 검색은 부르지 않는다"""
import re, json, os
S=open(os.path.join(os.path.dirname(os.path.abspath(__file__)),'../../db/demo/demo.sql'),encoding='utf-8').read()
def vals(t):
    out=[];i=0
    while i<len(t):
        if t[i]=="'":
            j=i+1;b=''
            while True:
                if t[j]=='\\': b+={'n':'\n','t':'\t'}.get(t[j+1],t[j+1]); j+=2
                elif t[j]=="'" and t[j+1:j+2]=="'": b+="'"; j+=2
                elif t[j]=="'": break
                else: b+=t[j]; j+=1
            out.append(b); i=j+1
        elif t[i] in ', ': i+=1
        else:
            j=i
            while j<len(t) and t[j]!=',': j+=1
            v=t[i:j].strip(); out.append(None if v=='NULL' else v); i=j
    return out
def rows(tb):
    for m in re.finditer(r'^INSERT INTO %s \(([^)]*)\) VALUES \((.*)\);$'%tb,S,flags=re.M):
        k=m[1].split(', '); v=vals(m[2]); assert len(k)==len(v),(tb,len(k),len(v)); yield dict(zip(k,v))
CAT={r['CATEGORY_ID']:r for r in rows('PRD_CATEGORY')}
def products():
    c={r['STYLE_ID']:r for r in rows('PRD_STYLE_CONTENT')}; col={}
    for r in rows('PRD_STYLE_COLOR'): col.setdefault(r['STYLE_ID'],[]).append(r)
    for r in rows('PRD_STYLE'): yield r,c[r['STYLE_ID']],col.get(r['STYLE_ID'],[])
if __name__=='__main__':
    print(len(CAT),list(CAT.items())[:1],file=__import__('sys').stderr); x=next(iter(products())); print(x[2][:1],file=__import__('sys').stderr)
    for s,c,k in products():
        n=json.loads(c['ITEM_NOTICE_JSON'] or '{}'); st=json.loads(c['STORY_JSON'] or '{}'); kp=' / '.join(p['text'] for p in st.get('keyPoints',[])) if isinstance(st,dict) else ''
        sea=''.join(a for a,b in (('춘추','SPRING_FALL_WEARING_YN'),('하','SUMMER_WEARING_YN'),('동','WINTER_WEARING_YN')) if c[b]=='Y')
        print('|'.join(str(z) for z in (s['STYLE_NO'][6:],s['TARGET_GENDER_CD'][0],s['STYLE_NM'],int(float(s['CURRENT_SALE_PRICE_AMT']))//1000,c['FIT_CD'],sea,(n.get('소재')or '')[:70],(c['SUMMARY_DESC'] or '')[:330])))
