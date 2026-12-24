# 확정 27개의 "최종 컬럼" 표를 읽어 제목의 컬럼 수, 설계 원본과의 차이(추가·삭제·이름·타입·NULL)를 센다. 28일 뒤 반영 목록의 바탕.
# 사용: python3 docs/db/2차재설계/모형시험/check_confirmed.py [--list]
import io, contextlib, os, re, sys
with contextlib.redirect_stdout(io.StringIO()):
    import check_drafts as C
OUT = {}
bad = 0
for f in ('확정설계_마케팅전시.md', '확정설계_배송.md', '확정설계_회원.md'):
    s = open(os.path.join(C.D, f), encoding='utf-8').read()
    lines = s.split('\n')
    # 표마다: 바로 앞 제목에서 테이블 이름을 찾는다
    head = ''; i = 0
    while i < len(lines):
        l = lines[i]
        if l.startswith('#') or re.match(r'\*\*\d+-', l) or re.match(r'^\*\*`', l):
            m = re.search(r'`((?:PRM|DLV|MBR)_[A-Z0-9_]+)`', l)
            if m and l.startswith('#') or (m and l.startswith('**`')): head = m.group(1); hl = l
        if l.startswith('| #') and '물리명' in l:
            j = i
            while j < len(lines) and lines[j].startswith('|'): j += 1
            rs = C.rows('\n'.join(lines[i:j]))
            OUT.setdefault((f, i + 1), (head, hl, rs)); i = j; continue
        i += 1
tot = 0
for (f, ln), (t, hl, rs) in OUT.items():
    names = [r[0] for r in rs]
    com = [x for x in names if x in C.SYS + C.PII + C.DEL]
    want = re.findall(r'(\d+)\s*$', hl)
    src = C.T.get(t)
    o = [c[0] for c in src['biz']] if src else []
    n = len(names)
    need = len(com) or (len(src['com']) if src else 6)
    full = n if com else n + need
    print(f'{t:42s} 줄 {ln:5d}  표 {n} (공통 {len(com)}) 전체 {full}  제목 {want}  원본 {len(o) + len(src["com"]) if src else "신설"}')
    tot += full
    if want and int(want[0]) != full: print('   ** 제목과 다름')
    if len(names) != len(set(names)): print('   ** 중복', [x for x in names if names.count(x) > 1])
    add = [x for x in names if x not in o and x not in com]; gone = [x for x in o if x not in names]
    if src: print('     더함/새 이름', add, '\n     빠짐/옛 이름', gone)
    old = {c[0]: c for c in src['biz']} if src else {}
    for x, ko, ty, nul, ck, kind in rs:
        sfx = next((q for q in C.SUF if x.endswith(q)), None)
        if x in com: continue
        if not sfx: print('   ** 분류어', x)
        elif ty and sfx in C.TYP and not ty.startswith(C.TYP[sfx]): print('   ** 타입', x, ty)
        if x in old and ty and old[x][3].replace(' BIN', '') != ty.replace(' AUTO_INCREMENT', '').replace(' BIN', ''): print(f'   ** 원본과 타입 다름 {x}: {old[x][3]} / {ty} ({kind})')
        if x in old and nul in 'YN' and old[x][4] != nul: print(f'   ** 원본과 NULL 다름 {x}: {old[x][4]} / {nul} ({kind})')
print('표', len(OUT), '합계', tot)
print('== 새 칸·바뀐 칸의 타입이 설계 원본의 같은 이름 칸(다른 테이블)과 다른 것')
import collections
TY = collections.defaultdict(lambda: collections.defaultdict(list))
for f in ('common', 'ntf', 'dsp', 'rvw', 'stat', 'sou'):
    for t in C.M._load(f).T: C.T.setdefault(t['t'], dict(ko=t['ko'], biz=C.M.biz_cols(t), com=[]))
for t, d in C.T.items():
    for c in d['biz']: TY[c[0]][c[3].replace(' BIN', '').replace(' AUTO_INCREMENT', '')].append(t)
seen = [(t, r) for (f, ln), (t, hl, rs) in OUT.items() for r in rs] + [(w[0], r) for w in C.WANT for r in C.rows(C.sec(w[0]))]
for t, r in seen:
    x, ty = r[0], r[2].replace(' AUTO_INCREMENT', '').replace(' BIN', '')
    if not ty or ty == '공통 규칙' or x in C.SYS + C.PII + C.DEL: continue
    o = TY.get(x)
    if o and ty not in o: print(f'  {t}.{x} {ty} / 원본 ' + ', '.join(f'{k}×{len(v)}({v[0]})' for k, v in o.items()))
