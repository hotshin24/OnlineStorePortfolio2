# 4차 첫 줄(협력사 → 발주 → 입고·검수 → 재고) 11개 표를 data.py 정의에서 고친다. sou/phase4.py와 wms/phase4.py가 쓴다.
# 사용자 승인: WC-435 조건부 A, WC-406 A, WC-415 A, WC-427 A (2026-12-25 08:18, docs/db/2-4차구현/01_승인묶음.md).
import re
def by(T): return {t['t']: t for t in T}
def cols(t): return [c for g in t['cols'] for c in g[1]]
def rename(t, mp):
    """칸 이름과 그 이름이 든 CHECK·인덱스 문장, 설명을 함께 바꾼다."""
    names = {c[0] for c in cols(t)}; assert set(mp) <= names, (t['t'], set(mp) - names); assert not set(mp.values()) & names, t['t']
    sub = lambda s: re.sub(r'(?<![A-Z0-9])(' + '|'.join(sorted(map(re.escape, mp), key=len, reverse=True)) + r')(?![A-Z0-9_])', lambda m: mp[m[1]], str(s))
    t['cols'] = [(g, [tuple([mp.get(c[0], c[0])] + list(c[1:-1]) + [sub(c[-1])]) for c in cs]) for g, cs in t['cols']]
    for k in ('check', 'idx'): t[k] = [sub(s) for s in t[k]]
def edit(t, name, **kw):
    """한 칸의 typ, null, dflt, cons, desc를 바꾼다. add는 설명 끝에 덧붙인다."""
    K = ('p', 'ko', 'en', 'typ', 'null', 'dflt', 'cons', 'desc'); hit = 0; out = []
    for g, cs in t['cols']:
        r = []
        for c in cs:
            if c[0] == name:
                d = dict(zip(K, c)); add = kw.get('add', ''); d.update({k: v for k, v in kw.items() if k != 'add'}); d['desc'] = (d['desc'] + ' ' + add).strip(); c = tuple(d[k] for k in K); hit += 1
            r.append(c)
        out.append((g, r))
    assert hit == 1, (t['t'], name, hit); t['cols'] = out
def take(t, names):
    """칸을 떼어 돌려준다."""
    got = {c[0]: c for c in cols(t) if c[0] in names}; assert set(got) == set(names), (t['t'], set(names) ^ set(got))
    t['cols'] = [(g, r) for g, r in ((g, [c for c in cs if c[0] not in got]) for g, cs in t['cols']) if r]; return [got[n] for n in names]
def swap(t, kind, start, new):
    """start로 시작하는 CHECK·인덱스 문장 하나를 new로 바꾼다. new가 None이면 뺀다."""
    i = [k for k, s in enumerate(t[kind]) if s.startswith(start)]; assert len(i) == 1, (t['t'], start, i)
    t[kind] = t[kind][:i[0]] + ([] if new is None else [new]) + t[kind][i[0] + 1:]
def fixidx(t):
    """인덱스 이름을 바뀐 칸 이름에 맞춘 뒤 64자를 넘는지는 util/mysql.py 검사가 본다."""
    return [s for s in t['idx'] if len(re.search(r'`(\w+)`', s)[1]) > 64]
def count(t): return len(cols(t)) + 6 + (4 if t['pii'] else 0) + (3 if t['ldel'] else 0)
