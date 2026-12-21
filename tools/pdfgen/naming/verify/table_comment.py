import re,subprocess,os,json,sys
sys.argv=['x','/dev/null']
import os
R=os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..', '..'))
exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)),'desc_cls.py')).read().split("d=json.load(open(sys.argv[1]))")[0])
def tc(ref):
    out={}
    fs=subprocess.run(['git','-C',R,'ls-tree','--name-only',ref,'db/migration/'],capture_output=True,text=True).stdout.split()
    for f in fs:
        m=re.search(r'/V(\d+)__',f)
        if not m or int(m.group(1))>12: continue
        s=subprocess.run(['git','-C',R,'show',f'{ref}:{f}'],capture_output=True,text=True).stdout
        for mm in re.finditer(r"CREATE TABLE (\w+) \(.*?\n\)[^;]*?COMMENT='((?:[^']|'')*)'",s,re.S): out[mm.group(1)]=mm.group(2).replace("''","'")
    return out
B=tc('278b6957'); W=tc('593c1d9d')
tm={r['현재 테이블명']:r['확정 테이블명'] for r in rows if r['대상 종류']=='테이블'}
for t,a in B.items():
    b=W[tm.get(t,t)]
    if a==b: continue
    da=a.split(' | ',2); db=b.split(' | ',2)
    tag=[]
    if da[0]!=db[0]: tag.append('논리명')
    if da[1]!=db[1]: tag.append('영문')
    if da[2]!=db[2]:
        tag.append('설명:'+('이름연계' if norm(da[2],db[2]) else '기타'))
    print(t,tag, len(a),len(b))
    if 'MY' in sys.argv or tag[-1]=='설명:기타':
        import difflib
        sm=difflib.SequenceMatcher(None,da[2],db[2])
        print('   ',[(da[2][i1:i2],db[2][j1:j2]) for op,i1,i2,j1,j2 in sm.get_opcodes() if op!='equal'][:6])
print('---- 테이블 논리명 대조')
ok=0
for r in rows:
    if r['대상 종류']=='테이블' and '테이블 논리명' in r['변경 속성']:
        got=W[r['확정 테이블명']].split(' | ')[0]
        st= got==r['확정 논리명']; ok+=st
        if not st: print('X',r['확정 테이블명'],r['확정 논리명'],'|',got)
print('일치',ok)
