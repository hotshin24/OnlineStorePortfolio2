# 구현 결정(IM)과 DB 전환 결정(MY)의 기록을 대화 원문과 견준다 (2026-12-25, 10번 세션).
# 차례: extract.py → compare.py → twoway.py. 저장소 밖의 작업 폴더에서 돌린다(대화에서 뽑은 msgs.jsonl은 저장소에 올리지 않는다).
#   mkdir -p <폴더> && cd <폴더> && python3 <저장소>/tools/pdfgen/devlog/conversation/extract.py  (다음 둘도 같은 폴더에서)
# 결과: res.json(선택지 표의 칸, 추천과 이유, 예시, 바로 뒤 답), two.json(기록에만·대화에만 있는 문장). 둘 다 비고 답이 같으면 "같음"이다.
# 시험: 기록을 일부러 망가뜨린 100개(고른 안, 추천, 단점, 선택지, 이유 문장) 가운데 98개를 잡음. 못 잡은 2개는 "이유가 없다"고 적은 줄이라 실제 차이가 아님.
import json,re,collections
import compare as C
N=C.N; r=json.load(open('res.json')); out={}
LAB=r'^(질문IM\d+)?(무엇을정하나(요)?|예시?|설명예시|추천이유|이유|장점|단점|방식)'
CLOSE=re.compile(r'^\W*(답(을|은|해)|그룹 ?\d|네 가지|모두|어느 안|A, ?B|A나|한 글자|고르|골라|결정(하|해)|아래|다음 그룹|이 (그룹|질문)|`?a, |답 주시면|(두|세|여섯) 질문(에|\s모두)|추천대로면|A/B/C 중|받으면 그룹|결정은 IM|결정 번호는|기록 뒤 바로|태그 트리에서 바꿀)')
def lines(s):
    o=[]
    for l in re.split(r'\n|<br */?>|(?<=[.다요]) (?=\S)',s):
        l=re.sub(r'^\s*(?:[-*·]|\d+\.|#+|[①-⑳])\s*','',l.strip()); n=re.sub(LAB,'',N(l))
        if len(n)>7: o.append((n,l))
    return o
ALLP=collections.defaultdict(list)
for k,x in r.items():
    if x['st']=='찾음': ALLP[x['i']].append((x['p'],k))
for k,x in r.items():
    if x['st']!='찾음': continue
    d=C.Q[k]; t=C.M[x['i']][3]; full=N(t); f=[]
    rec='\n'.join([d.get('title',''),d.get('what',''),d.get('ex',''),d.get('reason',''),d.get('rec','')]+[c for o in d['opts'] for c in o])
    # 앞: 기록 → 대화 (선택지, 예시, 이유)
    near=''.join(N(m[3]) for m in C.M[max(0,x['i']-60):x['i']+40] if m[1]==x['sess'])
    for nm in ('ex','reason'):
        for n,l in lines(d.get(nm,'')):
            if n not in full and n not in near and not re.search('기록 주|없음|만 표시|지움|원문은|않음|않고|질문에|질문 때',l): f.append(('기록에만',nm,l))
    for o in d['opts']:
        for c in o[1:]:
            for n,l in lines(c):
                if n not in full: f.append(('기록에만','선택지',l))
    # 뒤: 대화의 그 질문 구간 → 기록
    ps=sorted(ALLP[x['i']]); a=x['p']
    heads=[m.start() for m in re.finditer(r'\n(?=#{1,4} |\*\*(?:Q?\d+[.\s)]|질문|IM-|Q\d|MY-|\d+-\d))',t) if m.start()<a]
    prevs=[p for p,_ in ps if p<a]
    st=max([h for h in heads] or [max(0,a-1500)]); st=max(st,(max(prevs)+1) if prevs else 0)
    en=re.search(r'\n(?:#{1,4} |---|\*\*(?:Q?\d+[.\s)]|질문|IM-|Q\d|MY-|그룹|답))',t[a:]); en=a+en.start() if en else len(t)
    R=N(rec)
    al=N('\n'.join(str(v) for q in C.Q.values() for v in ()))
    grp=''.join(N(C.Q[q].get('what','')+C.Q[q].get('title','')) for _,q in ps)
    for n,l in lines(re.sub(r'(?m)^\|[\s:|-]+\|$','',re.sub(r'\|','\n',t[st:en]))):
        n2=re.sub(r'^추천(은|안)?[은는]?[A-F](안|입니다)?(이유[는은]?)?','',n)
        if len(n2)>7 and n2 not in R and n2 not in grp and not CLOSE.match(l) and not re.match(r'\W*(#|IM-\d|MY-\d|전제-\d|질문 ?\d|Q\d|그룹 ?\d|\d+[.)] )',l) and not (len(l)<45 and not re.search(r'[.다요]$',l) and not l.startswith('|') and l.count('`')==0 and N(l)[:4] in N(d.get('title',''))): f.append(('대화에만','',l))
    out[k]=f
json.dump(out,open('two.json','w'),ensure_ascii=False)
ok=[k for k,f in out.items() if not f]; print('양쪽 모두 같음',len(ok),'차이',len(out)-len(ok))
print(collections.Counter(z[0]+z[1] for f in out.values() for z in f))
S=[k for k in r if r[k]['st']=='찾음' and not r[k]['diff'] and out[k]]; print('앞 검사 통과했는데 차이',len(S))
for k in S[:40]: print(k,[(a+b,l[:110]) for a,b,l in out[k][:3]])
