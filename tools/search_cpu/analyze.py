"""결과를 README의 규칙대로 읽는다: analyze.py <결과.json>... (결과를 보기 전에 씀)"""
import json, pathlib, sys
from metrics import one, mean
here = pathlib.Path(__file__).parent
J = lambda n: json.loads((here / n).read_text(encoding='utf-8'))
tune, wish, none = J('tune.json'), J('wishes.json'), J('none.json')
docs = {d['no']: d for d in J('docs.json') if d['st'] != 'SUSPENDED'}   # READY 하나는 데모의 공개 배치가 판매 중으로 바꾸는 세트다
runs = [json.load(open(p, encoding='utf-8')) for p in sys.argv[1:]]
def fits(d, c):
    for k, v in c.items():
        if k == 'CATEGORY' and not (d['cat'] == v or d['cat'].startswith(v + '/')): return False
        if k == 'GENDER' and d['g'] != v: return False
        if k == 'BELOW' and d['price'] >= int(v): return False
        if k == 'UPTO' and d['price'] > int(v): return False
        if k not in ('CATEGORY', 'GENDER', 'BELOW', 'UPTO'): sys.exit(f'모르는 조건 {k}')
    return True
def row(run, model, w, c):
    s = run['models'][model]['scores'][run['wishes'].index(w)]
    return sorted(((x, n) for x, n in zip(s, run['docs']) if n in docs and fits(docs[n], c)), key=lambda p: (-p[0], p[1]))
lost = [(q['id'], n) for q in tune for n in q['rel'] if n not in docs or not fits(docs[n], q['cond'])]
if lost: sys.exit(f'정답이 조건에서 빠짐 {lost}')
print('## 1. 까닭')
vnni = [any('vnni' in f for f in r['flags']) for r in runs]
for r, v in zip(runs, vnni): print('-', r['cpu'], 'VNNI 있음' if v else 'VNNI 없음', {m: (x['sha'], '두 번 같음' if x['same_twice'] else '두 번 다름', x['wish_ms']) for m, x in r['models'].items()})
for m in runs[0]['models']:
    gap = {True: 0.0, False: 0.0}
    for i in range(len(runs)):
        for j in range(i):
            if runs[i]['wishes'] != runs[j]['wishes'] or runs[i]['docs'] != runs[j]['docs']: sys.exit('자료가 다름')
            g = max(abs(a - b) for x, y in zip(runs[i]['models'][m]['scores'], runs[j]['models'][m]['scores']) for a, b in zip(x, y))
            gap[vnni[i] == vnni[j]] = max(gap[vnni[i] == vnni[j]], g)
    print(f"{m}: 같은 갈래끼리 가장 큰 점수 차이 {gap[True]:.7f}, VNNI 있고 없는 기계 사이 {gap[False]:.7f}" + ('' if len(set(vnni)) == 2 else ' (못 봄: 한 갈래만 만남)'))
print('\n## 2. 근거 없음의 기준 (float, 첫 기계)')
has = [(q['id'], wish[q['id']], q['cond']) for q in tune if q['kind'] != 'NONE']
no = [(q['id'], wish[q['id']], q['cond']) for q in tune if q['kind'] == 'NONE'] + [(f'N{i + 1}', w, {}) for i, w in enumerate(none)]
def vals(items, how):
    out = []
    for i, w, c in items:
        r = row(runs[0], 'float', w, c)
        out.append((r[0][0] if r else -1.0) if how == '1등 점수' else (r[0][0] - mean([x for x, _ in r]) if r else -1.0))
    return out
def pick(v): return sorted(v, reverse=True)[len(v) - 2] if len(v) > 1 else v[0]   # 하나만 잃는 가장 높은 값
for how in ('1등 점수', '1등 - 평균'):
    h, n = vals(has, how), vals(no, how)
    cut = pick(h); kept, cutoff = sum(x >= cut for x in h), sum(x < cut for x in n)
    # 하나씩 빼고 고른 값으로 뺀 것을 재 본다
    lk = sum(h[i] >= pick(h[:i] + h[i + 1:]) for i in range(len(h)))
    print(f"{how}: 있는 질문 {min(h):.4f}~{max(h):.4f}, 없는 질문 {min(n):.4f}~{max(n):.4f}, 기준 {cut:.4f} -> 남김 {kept}/{len(h)}, 거름 {cutoff}/{len(n)}, 하나씩 빼면 남김 {lk}/{len(h)} -> {'쓴다' if kept >= 20 and cutoff >= 17 else '기준을 두지 않는다'}")
print('\n## 3. 조율용 21개 NDCG@4 (적기만 한다)')
for r in runs: print('-', r['cpu'], {m: round(mean([one(q['rel'], [n for _, n in row(r, m, wish[q['id']], q['cond'])])['NDCG@4'] for q in tune if q['kind'] != 'NONE']), 4) for m in r['models']})
