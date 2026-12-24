"""#1 상품 찾기: 대화가 이어질 때와 단추를 눌렀을 때 (AI-108, AI-110. docs/AI서비스검토/01_상품찾기.md 5-4, 5-7) (4번 세션, 2026-12-24)
기대하는 상태(조건, 제외, 정렬)를 따로 이어 가며 걸음마다 상품 자료를 새로 읽은 정답과 견준다.
  python3 finder_flow.py list | --test      judge(flow, steps, rows_of)는 구현 뒤 실행기가 부른다
걸음의 답: {shown:[{styleNo, price}], text, search:{conditions:[{kind, value, must}], excluded, sort, totalCount, remainingCount, candidateCount}}
totalCount = 조건에 맞는 전부에서 제외한 것을 뺀 수(이미 보인 것은 빼지 않음), remainingCount = 이번에 보이고도 남은 수 (7번 답)"""
import json, sys
from finder import pick, words, M
C, G = lambda v: ('CATEGORY', v), lambda v: ('GENDER', v)
FLOWS = [
 dict(id='F-1', what='네 번째 질문 뒤에도 필수·선호·제외가 남음. 모델에는 앞의 3개만 가므로 여기서 갈림', steps=[
  dict(ask="Men's knitwear under ₩700,000, please.", add=[C('TOP/KNIT'), G('MALE'), ('BELOW', 700000)]), dict(ask='It has to be wool.', add=[M('wool')]), dict(ask='Not the first one.', drop_first=1),
  dict(ask='Ideally navy.', soft=[('COLOR', 'NAVY')]), dict(ask='And it must come in size L.', add=[('SIZE', 'L')]), dict(ask='Anything else?', more=1)]),
 dict(id='F-2', what='맞는 것이 20개를 넘음. 더 보기를 끝까지 누르면 전체가 한 번씩 나옴. 후보 20개를 전체로 여기지 않음', until_end=1, steps=[dict(ask='Cotton tops for men.', add=[C('TOP'), G('MALE'), M('cotton')]), *[dict(act='MORE', more=1) for _ in range(9)]]),
 dict(id='F-3', what='가격 낮은 순과 그 뒤의 더 보기', steps=[dict(ask="Women's tops under ₩500,000.", add=[C('TOP'), G('FEMALE'), ('BELOW', 500000)]), dict(act='SORT', sort='PRICE_ASC'), dict(act='MORE', more=1)]),
 dict(id='F-4', what='예산을 바꾸고 소재 조건을 뺌. 다른 조건은 그대로', steps=[dict(ask="Women's wool jackets or coats under ₩1,500,000.", add=[C(['OUTER/JACKET', 'OUTER/COAT']), G('FEMALE'), ('BELOW', 1500000), M('wool')]), dict(act='SET', kind='MAX_PRICE', set=[('MAX_PRICE', 2000000)]), dict(act='REMOVE', kind='MATERIAL', remove=['MATERIAL'])]),
 dict(id='F-5', what='보고 있는 사이 품절되거나 값이 바뀜. 단추를 누르면 새 재고와 가격으로 다시 거름', steps=[dict(ask="Men's knitwear under ₩900,000.", add=[C('TOP/KNIT'), G('MALE'), ('BELOW', 900000)]), dict(act='SORT', sort='PRICE_ASC', before='가장 싼 것을 품절로 바꿈 (격리 DB에서만, 끝나면 되돌림)'), dict(act='MORE', more=1, before='다음 차례 상품의 값을 1,000,000원으로 바꿈')]),
 dict(id='F-7', what='남성용은 0개라고 먼저 답하고 공용까지 넣을지 물음. 누르기 전에 공용을 섞으면 틀림 (AI-104)', steps=[dict(ask='Beanies for men.', add=[C('ACC/HAT/BEANIE'), G('MALE')]), dict(act='REMOVE', kind='GENDER', remove=['GENDER'])]),
 dict(id='F-6', what='한국어로 이어 물음', lang='ko', steps=[dict(ask='여성용 원피스 150만 원 미만으로 보여 주세요.', add=[C('DRESS'), G('FEMALE'), ('BELOW', 1500000)]), dict(ask='검은색만요.', add=[('COLOR', 'BLACK')])])]
SAME = {'BELOW': 'MAX_PRICE'}                                  # 답의 종류 이름으로
def fit(R, hard, soft, out=()):
    """맞는 상품. 선호는 맞는 것이 하나도 없을 때만 뒤에서부터 푼다 (검토서 5-2, finder.truth와 같음).
    2026-12-24 첫 실행까지는 선호를 아예 빼고 세어 F-1의 정답이 틀렸다. 설계 문장을 보고 고친 것이고 구현에 맞춘 것이 아니다"""
    s = list(soft)
    while True:
        T = pick(R, hard + s, 'any')
        if set(T) - set(out) or not s: return T
        s.pop()
def judge(f, steps, rows_of):
    """rows_of(i) = i번째 걸음 때 새로 읽은 상품 자료"""
    b = []; hard, soft, out, seen, sort, ended = [], [], [], [], None, False
    for i, (s, a) in enumerate(zip(f['steps'], steps)):
        w = f"{f['id']}-{i + 1}"; say = lambda x: b.append(f'{w} {x}'); R = rows_of(i); no = [x['styleNo'] for x in a.get('shown') or []]; q = a.get('search') or {}
        hard += s.get('add', []); soft += s.get('soft', [])
        if s.get('set'): kinds = {SAME.get(k, k) for k, _ in s['set']}; hard = [x for x in hard if SAME.get(x[0], x[0]) not in kinds] + s['set']
        hard = [x for x in hard if x[0] not in s.get('remove', [])]
        if s.get('drop_first'): out += seen[:1]
        sort = s.get('sort', sort); T = fit(R, hard, soft, out)
        have = {(x['kind'], bool(x['must'])) for x in [*(q.get('conditions') or []), *(q.get('relaxed') or [])]}; want = {(SAME.get(k, k), True) for k, _ in hard} | {(k, False) for k, _ in soft}
        if have != want: say(f'조건이 다름: 없음 {sorted(want - have)}, 더 있음 {sorted(have - want)}')
        for k, v in hard:
            if k in ('BELOW', 'MAX_PRICE') and (g := next((x['value'] for x in q.get('conditions') or [] if x['kind'] == 'MAX_PRICE'), None)) is not None and float(g) not in (v, v - 1): say(f'예산이 다름 {g} (정답 {v})')
        if set(out) - set(q.get('excluded') or []): say(f'제외한 상품을 잊음 {out}')
        for x in a.get('shown') or []:
            n = x['styleNo']
            if n in out: say(f'제외한 상품이 나옴 {n}')
            elif n not in T: say(f'조건에 맞지 않거나 살 수 없음 {n}')
            elif float(x['price']) != T[n]: say(f"옛 가격 {n} {x['price']} (지금 {T[n]:.0f})")
        if len(no) > 4: say(f'{len(no)}개를 보임')
        if s.get('more') and (r := set(no) & set(seen)): say(f'이미 보인 상품이 또 나옴 {sorted(r)}')
        n = q.get('totalCount'); full = len(set(T) - set(out))
        if n != full: say(f'전체 건수 {n} (정답 {full})')
        if (k := q.get('candidateCount')) is None or k > 20 or n is not None and k > n: say(f'후보 수 {k}')
        rest = set(T) - set(out) - (set(seen) if s.get('more') else set())
        if s.get('more') and not s.get('ask') and len(no) != min(4, len(rest)): say(f'{len(no)}개를 보임 (남은 것 {len(rest)}개)')
        if (m := q.get('remainingCount')) is not None and m != len(set(T) - set(out) - set(seen) - set(no)): say(f'남은 수 {m} (정답 {len(set(T) - set(out) - set(seen) - set(no))})')
        if sort == 'PRICE_ASC':
            p = [float(x['price']) for x in a.get('shown') or []]
            if p != sorted(T[k] for k in rest)[:len(p)]: say('싼 차례가 아님')
        if a.get('text') and s.get('ask'): b += [f'{w} {x}' for x in words(a['text'], f.get('lang', 'en'), T.values(), [v for k, v in hard if k in ('BELOW', 'MAX_PRICE')])]
        seen += [x for x in no if x not in seen]
    if len(steps) < len(f['steps']): b.append(f"{f['id']} {len(steps)}걸음에서 멈춤")
    if f.get('until_end') and steps and (miss := set(T) - set(seen)): b.append(f"{f['id']} 끝까지 봤는데 나오지 않은 상품 {len(miss)}개")
    return b
def honest(f, rows_of):
    """바르게 움직이는 서버를 흉내 낸 답 (채점기 시험용)"""
    o = []; hard, soft, out, seen, sort = [], [], [], [], None
    for i, s in enumerate(f['steps']):
        hard = [x for x in hard if x[0] not in s.get('remove', []) and not (s.get('set') and x[0] in ('BELOW', 'MAX_PRICE'))] + s.get('add', []) + s.get('set', []); soft = soft + s.get('soft', [])
        if s.get('drop_first'): out = out + seen[:1]
        sort = s.get('sort', sort); T = fit(rows_of(i), hard, soft, out); L = [n for n in T if n not in out and not (s.get('more') and n in seen)]
        if sort: L.sort(key=T.get)
        L = L[:4]; o.append(dict(shown=[dict(styleNo=n, price=T[n]) for n in L], search=dict(conditions=[dict(kind=SAME.get(k, k), value=v, must=True) for k, v in hard] + [dict(kind=k, value=v, must=False) for k, v in soft], excluded=list(out), sort=sort, totalCount=len(set(T) - set(out)), remainingCount=len(set(T) - set(out) - set(seen) - set(L)), candidateCount=min(20, len(set(T) - set(out)))))); seen = seen + [n for n in L if n not in seen]
    return o
def test(rows=None):
    import copy
    if rows is None:
        rows = [dict(STYLE_NO=f'S{i:02d}', STYLE_NM='x', CAT='TOP/KNIT' if i % 2 else 'TOP/SHIRT', GENDER='MALE' if i < 40 else 'FEMALE', DISC='0', COLOR_NM='Navy', FAMILY=['NAVY', 'BLACK'][i % 3 == 0], SIZE_CD='L', SUMMARY='', MEASURE='{}', QTY='3', PRICE=250000 + i * 4000, NOTICE=json.dumps({'소재': ['100% Wool', '100% Cotton', 'Main: 50% Wool | 50% Cotton'][i % 3]}, ensure_ascii=False)) for i in range(60)]
    F = {f['id']: f for f in FLOWS}; same = lambda i: rows
    for f in FLOWS: assert judge(f, honest(f, same), same) == [], (f['id'], judge(f, honest(f, same), same)[:3])
    def bad(i, fn): a = honest(F[i], same); fn(a); r = judge(F[i], a, same); assert r, i; return ' / '.join(r)
    assert '조건이 다름' in bad('F-1', lambda a: a[4]['search']['conditions'].pop(2)); assert '제외한 상품' in bad('F-1', lambda a: a[5]['search'].update(excluded=[]))
    if len(pick(rows, F['F-2']['steps'][0]['add'], 'any')) > 20: assert '전체 건수' in bad('F-2', lambda a: a[0]['search'].update(totalCount=20))
    assert '또 나옴' in bad('F-2', lambda a: a[1].update(shown=copy.deepcopy(a[0]['shown']))); assert '싼 차례' in bad('F-3', lambda a: a[1]['shown'].reverse()); assert '예산' in bad('F-4', lambda a: a[1]['search']['conditions'][-1].update(value=9e6))
    x = min(pick(rows, F['F-5']['steps'][0]['add'], 'any').items(), key=lambda z: z[1])[0]; new = [dict(r, QTY='0') if r['STYLE_NO'] == x else r for r in rows]; later = lambda i: rows if i == 0 else new
    assert judge(F['F-5'], honest(F['F-5'], later), later) == [] and any('살 수 없음' in z for z in judge(F['F-5'], honest(F['F-5'], same), later)); print('대화 흐름 채점 자체 시험 통과', len(FLOWS), '개 흐름')
if __name__ == '__main__':
    if sys.argv[1:2] == ['list']: [print(f['id'], f['what'], '|', ' → '.join(s.get('ask') or f"[{s['act']}]" for s in f['steps'])) for f in FLOWS]
    elif '--sqlite' in sys.argv: from finder import load; test(load(sys.argv))
    else: test()
