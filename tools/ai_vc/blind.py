"""#1 상품 찾기의 추천 품질: "AI가 고른 4개"와 "같은 조건의 신상품 4개"를 이름을 가리고 사용자가 고름 (AI-112 B, 4번 세션)
질문 10개는 조건에 맞는 상품이 8개 이상인 것만이다(4개 이하면 양쪽이 같아 견줄 수 없음). 내용은 저장소 밖, 해시는 finder_hidden.sha256.
  python3 blind.py check [--sqlite 파일]     질문마다 맞는 상품이 8개 이상인지 (질문은 보이지 않음)
  python3 blind.py make <AI답.jsonl> <폴더> [--images 주소앞]   고르는 쪽 sheet.html과 답지 key.json. AI 답 한 줄: {id, model, shown:[품번 4개까지]}
  python3 blind.py score <폴더> <고른것.txt>  고른 것: 한 줄에 "Q-1 왼쪽|오른쪽|비슷함". 7개 이상이면 기준에 맞음
답지는 고른 뒤에만 연다. 고르는 동안 어느 쪽이 AI인지 화면, 파일 이름, 순서로 알 수 없어야 한다. 까닭 글은 AI 쪽에만 있으므로 보이지 않는다."""
import hashlib, html, json, os, random, sys
import finder
Q = os.path.join(os.path.dirname(finder.HIDDEN), 'quality.json')
def questions():
    want = next(l.split()[0] for l in open(finder.SHA, encoding='utf-8') if 'quality.json' in l); assert hashlib.sha256(open(Q, 'rb').read()).hexdigest() == want, '질문 파일이 기록한 해시와 다름'
    c = json.load(open(Q, encoding='utf-8')); [x.update(hard=[tuple(y) for y in x['hard']]) for x in c]; return c
def newest(rows, hard):
    T = finder.pick(rows, hard, 'any'); at = {r['STYLE_NO']: (str(r['SHOWN_AT']), int(r['STYLE_ID'])) for r in rows}; return sorted(T, key=at.get, reverse=True), T
def make(rows, qs, ans, seed, img=''):
    """(화면 HTML, 답지). AI가 조건을 어긴 상품을 골랐으면 견주지 않고 그대로 진 것으로 적는다"""
    R = random.Random(seed); nm = {r['STYLE_NO']: r['STYLE_NM'] for r in rows}; key, o = {}, ['<!doctype html><meta charset="utf-8"><title>추천 비교</title><style>body{font:15px sans-serif;max-width:1100px;margin:24px auto}.r{display:grid;grid-template-columns:1fr 1fr;gap:32px}.s{border:1px solid #ccc;padding:12px;display:grid;grid-template-columns:1fr 1fr;gap:12px}img{width:100%;aspect-ratio:1;object-fit:cover;background:#eee}h2{margin-top:48px}</style><h1>어느 쪽 추천이 질문에 더 맞나요?</h1><p>한쪽은 AI가, 한쪽은 신상품 순서로 고른 것입니다. 질문마다 왼쪽, 오른쪽, 비슷함 가운데 하나를 적어 주세요.</p>']
    order = qs[:]; R.shuffle(order)
    for c in order:
        new, T = newest(rows, c['hard']); a = ans.get(c['id']); ai = (a or {}).get('shown') or []; bad = [n for n in ai if n not in T]; k = dict(model=(a or {}).get('model'), ai=ai, new=new[:4])
        if not ai or bad or len(ai) > 4: key[c['id']] = {**k, 'void': '답이 없음' if not ai else '조건에 맞지 않는 상품 ' + ', '.join(bad) if bad else '4개를 넘음'}; continue
        if set(ai) == set(new[:4]): key[c['id']] = {**k, 'void': '양쪽이 같음'}; continue
        n = min(len(ai), 4); L, X = (ai, new[:n]) if R.random() < .5 else (new[:n], ai); key[c['id']] = {**k, 'ai_side': '왼쪽' if L is ai else '오른쪽'}
        card = lambda s: f'<div><img src="{html.escape(img)}{s}.jpg" alt=""><b>{html.escape(nm[s])}</b><br>₩{T[s]:,.0f}</div>'
        o.append(f"<h2>{c['id']}. {html.escape(c['q'])}</h2><div class=r>" + ''.join(f'<div><h3>{w}</h3><div class=s>' + ''.join(map(card, sorted(z, key=lambda s: R.random()))) + '</div></div>' for w, z in (('왼쪽', L), ('오른쪽', X))) + '</div>')
    return '\n'.join(o), key
def score(key, picks):
    win = [i for i, k in key.items() if k.get('ai_side') and picks.get(i) == k['ai_side']]; tie = [i for i in key if picks.get(i) == '비슷함']; void = {i: k['void'] for i, k in key.items() if k.get('void')}; miss = [i for i, k in key.items() if k.get('ai_side') and i not in picks]
    return dict(total=len(key), win=len(win), tie=len(tie), lose=len(key) - len(win) - len(tie) - len(void) - len(miss), void=void, missing=miss, ok=len(win) >= 7 and len(key) == 10 and not miss)
def test():
    B = dict(CAT='TOP', GENDER='MALE', DISC='0', FAMILY='BLACK', SIZE_CD='M', SUMMARY='', MEASURE='{}', QTY='3', NOTICE='{}', COLOR_NM='B'); rows = [{**B, 'STYLE_NO': f'S{i}', 'STYLE_NM': f'<n{i}>', 'STYLE_ID': i, 'SHOWN_AT': f'2026-11-{i + 1:02d}', 'PRICE': 100 + i} for i in range(9)]
    qs = [dict(id=f'Q-{i}', q=f'q{i}', hard=[('CATEGORY', 'TOP')]) for i in range(1, 11)]; ans = {f'Q-{i}': dict(shown=['S0', 'S1', 'S2', 'S3'], model='m-secret') for i in range(1, 11)}
    h, k = make(rows, qs, ans, 7); assert all(x['new'] == ['S8', 'S7', 'S6', 'S5'] for x in k.values()) and {x['ai_side'] for x in k.values()} == {'왼쪽', '오른쪽'} and 'm-secret' not in h and '<n0>' not in h
    p = {i: x['ai_side'] for i, x in k.items()}; assert score(k, p)['ok']; q = list(p); [p.pop(i) for i in q[:1]]; assert not score(k, p)['ok']; flip = {'왼쪽': '오른쪽', '오른쪽': '왼쪽'}; p = {i: x['ai_side'] if n < 6 else flip[x['ai_side']] for n, (i, x) in enumerate(k.items())}; assert (score(k, p)['win'], score(k, p)['lose'], score(k, p)['ok']) == (6, 4, False)
    ans['Q-1'] = dict(shown=['S0', 'NOPE']); ans['Q-2'] = dict(shown=['S5', 'S6', 'S7', 'S8']); h, k = make(rows, qs, ans, 7); assert k['Q-1']['void'].startswith('조건') and k['Q-2']['void'] == '양쪽이 같음' and '>Q-1.' not in h; print('추천 비교 자체 시험 통과')
def main(a):
    if '--test' in a: return test()
    if a[0] == 'score': r = score(json.load(open(a[1] + '/key.json', encoding='utf-8')), dict(l.split() for l in open(a[2], encoding='utf-8') if l.strip())); print(json.dumps(r, ensure_ascii=False, indent=1)); return 0 if r['ok'] else 1
    rows = finder.load(a); qs = questions()
    if a[0] == 'check': n = {c['id']: len(newest(rows, c['hard'])[0]) for c in qs}; print(n); return 1 if min(n.values()) < 8 else 0
    os.makedirs(a[2], exist_ok=True); assert not os.path.exists(a[2] + '/key.json'), '이미 만든 것이 있음(다시 섞지 않음)'
    h, k = make(rows, qs, {x['id']: x for x in map(json.loads, open(a[1], encoding='utf-8'))}, random.SystemRandom().random(), a[a.index('--images') + 1] if '--images' in a else '')
    open(a[2] + '/sheet.html', 'w', encoding='utf-8').write(h); json.dump(k, open(a[2] + '/key.json', 'w', encoding='utf-8'), ensure_ascii=False, indent=1); os.chmod(a[2] + '/key.json', 0o600); print('만듦. 답지는 고른 뒤에 연다')
if __name__ == '__main__': sys.exit(main(sys.argv[1:]))
