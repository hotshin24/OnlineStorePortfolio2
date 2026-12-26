"""검색 품질의 셈 (STB-131, 4번). 결과 파일을 정답과 견준다. 검색을 부르지 않고 외부 라이브러리도 쓰지 않는다
  python3 metrics.py test
  python3 metrics.py score <정답.json> <이름=결과.json> [...] [--quiet]     결과.json: {"U01": ["MW26FWJK102", ...20개까지], ...}
P@4: 앞 4개 가운데 맞는 것(1점 이상). R@20: 맞는 것 가운데 앞 20개에 든 것. MRR: 첫 맞는 것의 차례의 역수. NDCG: 2점은 3, 1점은 1로 셈(2^점수-1).
맞는 것이 4개나 20개보다 적거나 많으면 닿을 수 있는 최댓값이 1이 아니다. 그래서 P@4와 R@20은 옆에 최댓값도 적는다. NONE 질문은 넣지 않는다(차례만으로는 "없음"을 말할 수 없다)"""
import json, math, random, sys
def dcg(g): return sum((2**x-1)/math.log2(i+2) for i,x in enumerate(g))
def one(rel, got):
    if len(set(got))!=len(got): raise ValueError('같은 상품이 두 번')
    g=[rel.get(x,0) for x in got[:20]]; n=len(rel); best=sorted(rel.values(),reverse=True)
    return {'P@4':sum(x>0 for x in g[:4])/4,'R@20':sum(x>0 for x in g)/n,'MRR':next((1/(i+1) for i,x in enumerate(g) if x),0.0),'NDCG@4':dcg(g[:4])/dcg(best[:4]),'NDCG@20':dcg(g)/dcg(best[:20]),
            'P@4 최댓값':min(n,4)/4,'R@20 최댓값':min(n,20)/n}
KEYS=['P@4','R@20','MRR','NDCG@4','NDCG@20','P@4 최댓값','R@20 최댓값']
def mean(v): return sum(v)/len(v) if v else float('nan')
def diff(a, b, n=10000, seed=131):
    """같은 질문끼리의 차이 b-a의 평균과 95% 범위 (질문을 다시 뽑음)"""
    d=[y-x for x,y in zip(a,b)]; r=random.Random(seed); m=sorted(mean([r.choice(d) for _ in d]) for _ in range(n)); return mean(d),m[int(n*.025)],m[int(n*.975)-1]
def score(gold, runs, quiet=False):
    Q=[q for q in gold if q['kind']!='NONE']; S={}
    for name,run in runs.items():
        miss=[q['id'] for q in Q if q['id'] not in run]
        if miss: raise ValueError(f'{name}: 결과가 없는 질문 {len(miss)}개')   # 빠진 질문을 0점이나 건너뜀으로 숨기지 않는다
        S[name]={q['id']:one(q['rel'],run[q['id']]) for q in Q}
    f=lambda ids,s:' | '.join(f"{mean([s[i][k] for i in ids]):.3f}" for k in KEYS)
    out=['| 방법 | 묶음 | 질문 | '+' | '.join(KEYS)+' |','|---|---|--:|'+'--:|'*len(KEYS)]
    for name,s in S.items():
        for g,ids in [('모두',[q['id'] for q in Q])]+[(v,[q['id'] for q in Q if q[k]==v]) for k in ('lang','kind') for v in sorted({q[k] for q in Q})]: out.append(f'| {name} | {g} | {len(ids)} | {f(ids,s)} |')
    base,*rest=list(S)
    for n in rest:
        for k in KEYS[:5]: m,lo,hi=diff([S[base][q['id']][k] for q in Q],[S[n][q['id']][k] for q in Q]); out.append(f"{n} - {base} {k}: {m:+.3f} (95% {lo:+.3f} ~ {hi:+.3f}){'' if lo>0 or hi<0 else ' 가를 수 없음'}")
        w=[q['id'] for q in Q if S[n][q['id']]['NDCG@4']<S[base][q['id']]['NDCG@4']-1e-9]; out.append(f"{n}에서 나빠진 질문 {len(w)}개"+('' if quiet else ': '+', '.join(w)))
    return '\n'.join(out),S
def test():
    ok=lambda a,b,w: (_ for _ in ()).throw(AssertionError(f'{w}: {a} (바라는 값 {b})')) if abs(a-b)>1e-6 else None
    # 손으로 셈: 정답 A=2, B=1, C=1. 결과 x, A, y, B, C
    r=one({'A':2,'B':1,'C':1},['x','A','y','B','C'])
    ok(r['P@4'],2/4,'앞 4개에 A, B'); ok(r['R@20'],3/3,'셋 다 듦'); ok(r['MRR'],1/2,'둘째')
    # DCG@4 = 3/log2(3) + 1/log2(5) = 1.892789 + 0.430677 = 2.323466, 최댓값 = 3 + 1/log2(3) + 1/2 = 4.130930
    ok(r['NDCG@4'],2.323466/4.130930,'NDCG@4'); ok(r['NDCG@20'],(2.323466+0.386853)/4.130930,'NDCG@20: 다섯째 C 1/log2(6)=0.386853')
    r=one({'A':2},['A']); ok(r['P@4'],.25,'하나뿐이면 1/4'); ok(r['P@4 최댓값'],.25,'최댓값도 1/4'); ok(r['NDCG@4'],1,'완벽')
    r=one({'A':2},['x','y']); ok(sum(r[k] for k in KEYS[:5]),0,'못 찾음'); r=one({str(i):1 for i in range(40)},[str(i) for i in range(20)]); ok(r['R@20'],.5,'정답 40개면 최댓값 0.5')
    ok(one({'A':1,'B':2},['A','B'])['NDCG@4'],(1+3/1.5849625)/(3+1/1.5849625),'차례가 바뀌면 1보다 작음')
    try: one({'A':1},['A','A']); raise SystemExit('같은 상품 두 번을 받음')
    except ValueError: pass
    m,lo,hi=diff([0,0,0,0],[1,1,1,1]); ok(m+lo+hi,3,'늘 1만큼 나음')
    try: score([dict(id='q',kind='USE',lang='ko',rel={'A':1})],{'a':{}}); raise SystemExit('빠진 질문을 넘김')
    except ValueError: pass
    print('셈 자체 시험 통과')
if __name__=='__main__':
    a=[x for x in sys.argv[1:] if x!='--quiet']
    if a[:1]==['test']: test()
    elif a[:1]==['score']:
        J=lambda p:json.load(open(p,encoding='utf-8')); print(score(J(a[1]),{x.split('=',1)[0]:J(x.split('=',1)[1]) for x in a[2:]},'--quiet' in sys.argv)[0])
    else: sys.exit(__doc__)
