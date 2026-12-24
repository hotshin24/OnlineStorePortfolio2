# 구현 결정(IM)과 DB 전환 결정(MY)의 기록을 대화 원문과 견준다 (2026-12-25, 10번 세션).
# 차례: extract.py → compare.py → twoway.py. 저장소 밖의 작업 폴더에서 돌린다(대화에서 뽑은 msgs.jsonl은 저장소에 올리지 않는다).
#   mkdir -p <폴더> && cd <폴더> && python3 <저장소>/tools/pdfgen/devlog/conversation/extract.py  (다음 둘도 같은 폴더에서)
# 결과: res.json(선택지 표의 칸, 추천과 이유, 예시, 바로 뒤 답), two.json(기록에만·대화에만 있는 문장). 둘 다 비고 답이 같으면 "같음"이다.
# 시험: 기록을 일부러 망가뜨린 100개(고른 안, 추천, 단점, 선택지, 이유 문장) 가운데 98개를 잡음. 못 잡은 2개는 "이유가 없다"고 적은 줄이라 실제 차이가 아님.
import json,re,collections,unicodedata,sys,bisect
import os
W=os.path.abspath(os.path.join(os.path.dirname(__file__),'../../../..'))+'/'
N=lambda s:''.join(c for c in unicodedata.normalize('NFKC',re.sub(r'<br */?>',' ',s)) if c.isalnum())
def load(p):
    R=collections.OrderedDict()
    for blk in open(W+p,encoding='utf-8').read().split('@@')[1:]:
        L=blk.split('\n'); d={'opts':[]}; k=None; b=[]
        def fl():
            if k is None: return
            t='\n'.join(b).strip('\n')
            if k.startswith('opt'): d['opts'].append((k[4:].strip(),*t.split('\n')))
            else: d[k]=t
        for l in L[1:]:
            if l.startswith('#'):
                fl(); a,_,v=l[1:].partition(' ')
                k='opt '+v if a=='opt' else a; b=[] if a=='opt' or not v else [v]
            else: b.append(l)
        fl(); R[L[0].strip()]=d
    return R
Q=load('tools/pdfgen/impl/decision.txt'); Q.update(load('tools/pdfgen/dbms/decision.txt'))
M=[json.loads(l) for l in open('msgs.jsonl',encoding='utf-8')]; M.sort(key=lambda m:m[0])
A=[(i,m) for i,m in enumerate(M) if m[2]=='a']
def tables(t):
    out=[];cur=[];pos=0
    for l in t.split('\n'):
        s=l.strip()
        if s.startswith('|'): cur.append((pos,[N(x) for x in re.split(r'(?<!\\)\|',s.strip('|'))]))
        elif cur: out.append(cur);cur=[]
        pos+=len(l)+1
    if cur: out.append(cur)
    return out
T={}; idx=collections.defaultdict(set)
for i,m in A:
    T[i]=tables(m[3])
    for ti,tb in enumerate(T[i]):
        for p,c in tb:
            for x in c[1:3]:
                if len(x)>5: idx[x].add((i,ti))
LET=re.compile(r'[A-Fa-f]')
res={}
for no,d in Q.items():
    o=d['opts']; c=collections.Counter()
    for x in o:
        for h in idx.get(N(x[1]),()): c[h]+=1
    if not c: res[no]=dict(st='질문 표를 못 찾음'); continue
    top=max(c.values()); best=None
    for (i,ti),v in sorted(c.items(),reverse=True):   # 같은 표가 여러 번이면 마지막(다시 낸 것)
        if v<top: continue
        tb=[(p,x) for p,x in T[i][ti]]
        rows=[x for p,x in tb if re.fullmatch(r'[A-F](안|추천)?',x[0].upper())]
        if not rows: rows=[x for p,x in tb if x[0][:1].upper() in 'ABCDEF' and x[0]][:len(o)]
        diff=[]
        if len(rows)!=len(o): diff.append(f'선택지 수 {len(rows)}→{len(o)}')
        for x in o:
            r=next((r for r in rows if r[0][:1].upper()==x[0][:1]),None)
            if r is None: diff.append(x[0]+' 없음'); continue
            for n,(a,b) in enumerate(zip(r[1:],[N(y) for y in x[1:]])):
                if a!=b: diff.append(x[0]+['방식','장점','단점'][n] if n<3 else '?')
            if len(r)-1>len(x)-1: diff.append(x[0]+' 칸 더 있음')
        cand=(len(diff),-i,i,ti,tb[0][0],tb[-1][0],diff)
        if best is None or cand<best: best=cand
    _,_,i,ti,p0,p1,diff=best; t=M[i][3]
    # 추천 이유: 표 뒤 다음 제목까지
    seg=t[p1:].split('\n',1)[-1]; seg=re.split(r'\n(?:#{1,4} |---|\*\*(?:\d+[.\s]|질문|IM-|그룹|답))|\n(?=\|)',seg)[0]
    s=N(seg); m=re.match(r'.*?추천(?:은|안)?(?:[은는])?([A-F])(?:안|입니다)?',s); rec=m[1] if m else ''
    rs=N(d.get('reason','')); full=N(t)
    if re.search('기록 주|추천 이유 없음|이유 없이|이유를 따로|따로 적지|이유 문장',d.get('reason','')) and rs not in full:
        rest=s[m.end():] if m else s
        rest=re.sub('^(그룹.답.*|답.*|네답.*|모두.*)','',rest)
        rs='' ; m=None if len(rest)<16 else m
        if m: diff.append('이유가 없다고 적었으나 대화에 글이 있음')
        s=''
        m=None
    if rs and rs not in full: diff.append('추천 이유 다름')
    elif rs:
        body=s[m.end():] if m else s
        body=re.sub(r'^(이유|입니다|이유는)','',body)
        extra=[x for x in re.split(r'\n\s*\n',seg) if N(x) and N(x) not in rs and rs not in N(x)]
        extra=[x for x in extra if not re.match(r'\W*(답|그룹|네 |모두|어느|A, ?B|A나|한 글자|번호|결정하|고르|골라|선택|이 (그룹|질문)|추천|[A-F]\b)',x.strip())]
        lead=[x for x in re.split(r'\n\s*\n',seg) if rs in N(x)]
        if extra: diff.append('추천 이유 옆에 글 더 있음 %d자'%sum(len(N(x)) for x in extra))
        elif lead and len(re.sub(r'^.*?추천(은|안)?[은는]?[A-F](안|입니다)?(이유[는은]?)?','',N(lead[0])))>len(rs)+12: diff.append('추천 이유가 줄었을 수 있음')
    elif not rs and m and len(s)>m.end()+15: diff.append('추천 이유가 기록에 없음')
    if d.get('rec') and rec and d['rec'].strip()[:1]!=rec: diff.append(f'추천 {rec}→{d["rec"]}')
    if not rec:   # 추천이 표 안이나 다른 자리에 있는 것
        z=t[max(0,p0-200):p1+1500]; w=re.search(r'([A-F])\W{0,3}\(?추천\)|추천\W{0,6}(?:안)?\W{0,4}([A-F])(?![A-Za-z])|([A-F])안?(?:을|를)? ?추천',z); rec=next((g for g in w.groups() if g),'') if w else ''
    if d.get('rec','').strip() and not rec: diff.append('추천 글자를 대화에서 못 찾음')
    elif rec and d.get('rec','').strip()[:1] not in ('',rec) and not any(q.startswith('추천 ') and '→' in q for q in diff): diff.append(f'추천 {rec}→{d["rec"]}')
    ex=N(re.sub(r'^\W*(설명·)?예시?\W*','',re.sub(r'\((질문|대화|원문)[^)]*(없음|않음)[^)]*\)|\(기록 주[^)]*\)','',d.get('ex','')))); pre=t[max(0,p0-1500):p0]; noex='없' in d.get('ex','')[:40] and not ex
    if ex and ex not in full: diff.append('예시 다름')
    if noex and re.search(r'예시?\W{0,4}:',re.split(r'\n(?=\|)|\n#',pre)[-1]): diff.append('예시가 없다고 적었으나 대화에 있음')
    res[no]=dict(st='찾음',i=i,p=p0,diff=diff,sess=M[i][1],at=M[i][0])
by=collections.defaultdict(list)
for no,r in res.items():
    if r['st']=='찾음': by[r['i']].append((r['p'],no))
# 그 메시지에 있는 선택지 표의 수 = 질문 수
def letters(s):
    s=re.sub(r'<[^>]+>|\[[^\]]*\]',' ',s).strip(); s=s.split('\n')[0] if len(s)>60 else s
    if len(s)>200: return []
    x=re.findall(r'(?<![A-Za-z])[A-Fa-f](?![A-Za-z])',s); return [y.upper() for y in x]
for i,v in by.items():
    v.sort(); qs=[tb[0][0] for tb in T[i] if sum(bool(re.fullmatch(r'[A-F](안|추천)?',x[0].upper())) for p,x in tb)>=2]
    sess=M[i][1]; ans=[]; L=[]
    for j in range(i+1,min(i+1500,len(M))):
        m=M[j]
        if m[1]!=sess: continue
        if m[2]=='a':
            if j in by and not ({x[1] for x in by[j]}&{x[1] for x in v}): break
            continue
        if m[3].startswith(('This session is being','<local-command','<command-','Caveat')): continue
        ans.append(m[3]); l=letters(m[3])
        if len(l) in (len(qs),len(v)) and l: L=l; break
        if len(ans)>8: break
    if not L: L=next((letters(a) for a in ans if letters(a)),[])
    else: ans=[ans[-1]]
    for p,no in v:
        k=qs.index(p) if p in qs else -1; r=res[no]; ch=(Q[no].get('choice') or '')[:1]
        r['ans']=' / '.join(a[:60].replace('\n',' ') for a in ans[-1:])
        k2=[x[1] for x in v].index(no); a0=(ans or [''])[-1]
        if len(L)==len(qs) and k>=0: r['a']='같음' if L[k]==ch else f'답 {L[k]}, 기록 {ch}'
        elif len(L)==len(v): r['a']='같음' if L[k2]==ch else f'답 {L[k2]}, 기록 {ch}'
        elif re.search(r'추천(안|대로|으로)',a0[:80]) and not L and ch==(Q[no].get('rec') or '')[:1]: r['a']='같음'
        else: r['a']=f'답 수 {len(L)}, 질문 수 {len(qs)}'
json.dump(res,open('res.json','w'),ensure_ascii=False)
if __name__=='__main__':
    c=collections.Counter(); 
    for no,r in res.items(): c[(r['st'],'칸 같음' if not r.get('diff') else '칸 다름',('답 '+r['a'].split(' ')[0]) if 'a' in r else '')]+=1
    for k,v in c.most_common(): print(v,k)
    dd=collections.Counter(re.sub(r'\d+','n',x) for r in res.values() for x in r.get('diff',[])); print(dd.most_common(30))
    print([n for n,r in res.items() if r['st']!='찾음'][:80])
