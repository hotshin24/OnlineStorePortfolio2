"""#1 상품 찾기의 도구와 단추 계산을 내 정답과 견준다 (4번 세션, 격리 DB, 모델 없음). 조건을 바르게 알아듣는 모델이 있다고 보고 인자를 넣으므로
질문을 알아듣는지, 답의 글, HTTP와 상태 토큰은 여기서 보지 않는다. 정답은 finder.py·finder_flow.py 그대로이고 여기서는 모양만 옮긴다.
  python3 finder_run.py calls <파일> | grade <결과.jsonl> | --test"""
import json, sys
import finder, finder_flow
ARG = dict(CATEGORY='categories', GENDER='gender', MIN_PRICE='minPrice', MAX_PRICE='maxPrice', BELOW='priceBelow', COLOR='colors', SIZE='sizes', MATERIAL='materials', SALE='onSale'); NAME = dict(BELOW='PRICE_BELOW', SALE='ON_SALE')
KINDS = ('LIST', 'NONE', 'SORT')
FIBER = 'COTTON WOOL CASHMERE SILK LINEN MOHAIR ALPACA VISCOSE POLYESTER NYLON ACRYLIC CUPRO LEATHER SUEDE DOWN ELASTANE ACETATE MODAL LAMBSFUR'.split()   # 도구가 받는 소재. 다른 소재를 말하면 모델이 어떻게 답하는지 봐야 한다 (2026-12-24 4번이 알려 7번이 넷을 더함, 8c20f53e. 캔버스처럼 그래도 없는 것은 찾지 못했다고 말하는지 실제 모델로 봄)
# 경계값과 넓은 조건. 예전 findcheck.py의 17개 가운데 새 도구에도 뜻이 있는 것을 옮김 (AI-105: 지금 살 수 있는 상품만 센다)
EDGE = [dict(id='E-' + i, kind=k, q=q, hard=h) for i, k, q, h in (
 ('max', 'LIST', 'Coats up to ₩1,690,000.', [('CATEGORY', 'OUTER/COAT'), ('MAX_PRICE', 1690000)]), ('below', 'LIST', 'Coats under ₩1,690,000.', [('CATEGORY', 'OUTER/COAT'), ('BELOW', 1690000)]),
 ('hat-max', 'LIST', 'Hats up to ₩190,000.', [('CATEGORY', 'ACC/HAT'), ('MAX_PRICE', 190000)]), ('hat-below', 'LIST', 'Hats under ₩190,000.', [('CATEGORY', 'ACC/HAT'), ('BELOW', 190000)]),
 ('range', 'LIST', 'Bags from ₩600,000 up to ₩1,200,000.', [('CATEGORY', 'BAG'), ('MIN_PRICE', 600000), ('MAX_PRICE', 1200000)]), ('color', 'LIST', 'Black coats.', [('CATEGORY', 'OUTER/COAT'), ('COLOR', 'BLACK')]),
 ('yellow', 'LIST', 'Yellow knitwear.', [('CATEGORY', 'TOP/KNIT'), ('COLOR', 'YELLOW')]), ('pink', 'LIST', 'Pink knitwear.', [('CATEGORY', 'TOP/KNIT'), ('COLOR', 'PINK')]), ('men', 'LIST', "Men's knitwear.", [('CATEGORY', 'TOP/KNIT'), ('GENDER', 'MALE')]),
 ('women', 'LIST', "Women's knitwear.", [('CATEGORY', 'TOP/KNIT'), ('GENDER', 'FEMALE')]), ('size', 'LIST', 'Shirts in size M.', [('CATEGORY', 'TOP/SHIRT'), ('SIZE', 'M')]), ('sale', 'LIST', 'Coats on sale.', [('CATEGORY', 'OUTER/COAT'), ('SALE', 1)]),
 ('none', 'NONE', 'Coats under ₩10,000.', [('CATEGORY', 'OUTER/COAT'), ('BELOW', 10000)]), *((m, 'LIST', f'Anything made with {m}.', [('MATERIAL', m)]) for m in ('elastane', 'acetate', 'modal', 'lambsfur')), ('cheap', 'SORT', 'Cheapest bags first, please.', [('CATEGORY', 'BAG')]))]
# 분류 자리에 없는 말을 쓰면 0건이 아니라 거절이어야 한다. 0건이면 '그런 상품이 없다'는 답이 된다 (AI-126, c18840a4)
DENY = {'D-gender': dict(categories='WOMEN'), 'D-typo': dict(categories='OUTER/COATS'), 'D-mixed': dict(categories='OUTER/COAT,NO_SUCH')}
QS = lambda: finder.PUBLIC + finder.hidden() + EDGE
def args(hard, soft=()):
    """도구가 받을 수 없는 조건이 있으면 None"""
    o = {}
    for k, v in [*hard, *soft]:
        if k not in ARG or k == 'MATERIAL' and v.upper() not in FIBER: return None
        o[ARG[k]] = 'Y' if k == 'SALE' else v if isinstance(v, int) else ','.join([v] if isinstance(v, str) else v).upper() if k == 'MATERIAL' else ','.join([v] if isinstance(v, str) else v)
    if soft: o['prefer'] = ','.join(NAME.get(k, k) for k, _ in soft)
    return o
def flows():
    """(부를 걸음, 할 수 없는 것)"""
    L, no = [], []
    for c in QS():
        if c['kind'] not in KINDS: no.append((c['id'], '모델의 되묻기·비교·품절 답이 필요')); continue
        if c.get('before'):
            if c['id'] != '1-22': no.append((c['id'], '앞 질문의 조건을 따로 적어야 함')); continue
            s = [dict(said=c['before'][0], args=args([x for x in c['hard'] if x[0] != 'COLOR'])), dict(said=c['q'], args=args([x for x in c['hard'] if x[0] == 'COLOR']))]
        else: s = [dict(said=c['q'], args=args(c['hard'], c.get('soft', [])))]
        if any(x['args'] is None for x in s): no.append((c['id'], '도구가 그 조건이나 소재를 받지 않음')); continue
        if c['kind'] == 'SORT': s[-1]['args']['sort'] = 'PRICE_ASC'
        L.append(dict(id=c['id'], steps=s))
    for f in finder_flow.FLOWS:
        if any(x.get('before') for x in f['steps']): no.append((f['id'], '사이에 재고와 값을 바꾸는 걸음이 있어 따로 봄')); continue
        s = []
        for x in f['steps']:
            if x.get('ask'):
                g = args(x.get('add', []), x.get('soft', []))
                if x.get('drop_first'): g['exclude'] = '$FIRST'
                if x.get('more'): g['more'] = 'Y'
                s.append(dict(said=x['ask'], args=g))
            else: s.append(dict(act=x['act'], sort=x.get('sort'), kind=x.get('kind'), value=str(x['set'][0][1]) if x.get('set') else None))
        L.append(dict(id=f['id'], steps=s))
    L += [dict(id=k, steps=[dict(said='Show me something.', args=a)]) for k, a in DENY.items()]
    return L, no
def answer(s):
    """서버의 모양 -> 채점기의 모양. 안감뿐이라는 것은 도구가 모델에 준 안내(note)나 카드 표시(liningOnly)로 본다"""
    q = s['search']; back = {v: k for k, v in NAME.items()}
    return dict(shown=[dict(styleNo=h['styleNo'], price=h['price']) for h in s['hits']], totalCnt=q['totalCount'], relaxed=[x['kind'] for x in q['relaxed']], text='The material is only in the lining.' if any(h['liningOnly'] for h in s['hits']) else '',
                changes=[dict(kind=back.get(o['kind'], o['kind']), count=o['count']) for o in ((s.get('choices') or {}).get('options') or []) if o['op'] == 'REMOVE'], question=(s.get('choices') or {}).get('question'),
                search=dict(q, conditions=[dict(x, kind='MAX_PRICE' if x['kind'] == 'PRICE_BELOW' else x['kind']) for x in q['conditions']]))
def grade(rows, R):
    L, no = flows(); C = {c['id']: c for c in QS()}; F = {f['id']: f for f in finder_flow.FLOWS}; n = {}
    for x in L:
        S = R.get(x['id'], []); w = next((s['denial'] for s in S if s.get('denial')), None)
        if x['id'] in DENY: k, b = ('PASS', []) if w == 'ARGUMENT' else ('FAIL', [f'인자가 맞지 않다고 거절해야 함: {w}'])
        elif w or not S: k, b = 'FAIL', ['거절됨 ' + str(w)]
        elif x['id'] in F: b = finder_flow.judge(F[x['id']], [answer(s) for s in S], lambda i: rows); k = 'FAIL' if b else 'PASS'
        else:
            k, b = finder.judge(dict(C[x['id']], lang='en'), finder.truth(rows, C[x['id']]), answer(S[-1]))
            if S[-1]['summary'].get('notApplied') or S[-1]['summary'].get('dropped'): k = 'FAIL'; b = b + [f"말한 조건을 넣지 않음 {S[-1]['summary'].get('notApplied')} {S[-1]['summary'].get('dropped')}"]
        n[k] = n.get(k, 0) + 1; print(k, x['id'], '; '.join(b)[:700])
    for i, w in no: print('안 봄', i, w)
    print(n, '안 봄', len(no)); return 1 if n.get('FAIL') else 0
def test():
    L, no = flows(); assert L and all(s.get('act') or s['args'] for x in L for s in x['steps'])
    s = dict(hits=[dict(styleNo='A', price=100, liningOnly=True)], summary={}, search=dict(totalCount=1, relaxed=[], conditions=[dict(kind='PRICE_BELOW', value='200', must=True)]), choices=dict(question='?', options=[dict(op='REMOVE', kind='PRICE_BELOW', count=3), dict(op='SET', kind='COLOR', count=9)]))
    a = answer(s); assert a['changes'] == [dict(kind='BELOW', count=3)] and a['search']['conditions'][0]['kind'] == 'MAX_PRICE' and 'lining' in a['text']; print(f'상품 찾기 실행 옮기기 자체 시험 통과, 부를 것 {len(L)}개, 볼 수 없는 것 {len(no)}개')
if __name__ == '__main__':
    a = sys.argv[1:]
    if a[0] == '--test': test()
    elif a[0] == 'calls': json.dump(flows()[0], open(a[1], 'w', encoding='utf-8'), ensure_ascii=False)
    else: sys.exit(grade(finder.load([]), {x['id']: x['steps'] for x in map(json.loads, open(a[1], encoding='utf-8'))}))
