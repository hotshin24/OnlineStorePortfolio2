"""#1 상품 찾기의 도구와 단추 계산을 내 정답과 견준다 (4번 세션, 격리 DB, 모델 없음). 조건을 바르게 알아듣는 모델이 있다고 보고 인자를 넣으므로
질문을 알아듣는지, 답의 글, HTTP와 상태 토큰은 여기서 보지 않는다. 정답은 finder.py·finder_flow.py 그대로이고 여기서는 모양만 옮긴다.
  python3 finder_run.py calls <파일> | grade <결과.jsonl> | --test"""
import json, sys
import finder, finder_flow
ARG = dict(CATEGORY='categories', GENDER='gender', MIN_PRICE='minPrice', MAX_PRICE='maxPrice', BELOW='priceBelow', COLOR='colors', SIZE='sizes', MATERIAL='materials', SALE='onSale'); NAME = dict(BELOW='PRICE_BELOW', SALE='ON_SALE')
KINDS = ('LIST', 'NONE', 'SORT')
def args(hard, soft=()):
    """도구가 받을 수 없는 조건이 있으면 None"""
    o = {}
    for k, v in [*hard, *soft]:
        if k not in ARG: return None
        o[ARG[k]] = v if isinstance(v, int) else 'Y' if k == 'SALE' else ','.join([v] if isinstance(v, str) else v).upper() if k == 'MATERIAL' else ','.join([v] if isinstance(v, str) else v)
    if soft: o['prefer'] = ','.join(NAME.get(k, k) for k, _ in soft)
    return o
def flows():
    """(부를 걸음, 할 수 없는 것)"""
    L, no = [], []
    for c in finder.PUBLIC + finder.hidden():
        if c['kind'] not in KINDS: no.append((c['id'], '모델의 되묻기·비교·품절 답이 필요')); continue
        if c.get('before'):
            if c['id'] != '1-22': no.append((c['id'], '앞 질문의 조건을 따로 적어야 함')); continue
            s = [dict(said=c['before'][0], args=args([x for x in c['hard'] if x[0] != 'COLOR'])), dict(said=c['q'], args=args([x for x in c['hard'] if x[0] == 'COLOR']))]
        else: s = [dict(said=c['q'], args=args(c['hard'], c.get('soft', [])))]
        if any(x['args'] is None for x in s): no.append((c['id'], '도구에 그 조건이 없음')); continue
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
    return L, no
def answer(s):
    """서버의 모양 -> 채점기의 모양. 안감뿐이라는 것은 도구가 모델에 준 안내(note)나 카드 표시(liningOnly)로 본다"""
    q = s['search']; back = {v: k for k, v in NAME.items()}
    return dict(shown=[dict(styleNo=h['styleNo'], price=h['price']) for h in s['hits']], totalCnt=q['totalCount'], relaxed=[x['kind'] for x in q['relaxed']], text='The material is only in the lining.' if any(h['liningOnly'] for h in s['hits']) else '',
                changes=[dict(kind=back.get(o['kind'], o['kind']), count=o['count']) for o in ((s.get('choices') or {}).get('options') or []) if o['op'] == 'REMOVE'], question=(s.get('choices') or {}).get('question'),
                search=dict(q, conditions=[dict(x, kind='MAX_PRICE' if x['kind'] == 'PRICE_BELOW' else x['kind']) for x in q['conditions']]))
def grade(rows, R):
    L, no = flows(); C = {c['id']: c for c in finder.PUBLIC + finder.hidden()}; F = {f['id']: f for f in finder_flow.FLOWS}; n = {}
    for x in L:
        S = R.get(x['id'], []); w = next((s['denial'] for s in S if s.get('denial')), None)
        if w or not S: k, b = 'FAIL', ['거절됨 ' + str(w)]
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
