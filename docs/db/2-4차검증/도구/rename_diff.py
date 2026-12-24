# 이름만 바꾼 V 파일이 정말 이름만 바꿨는지 본다 (23번, DB 없음): 옛 판에 확정 이름 표를 대면 새 판과 같아야 한다.
# 사용: python3 rename_diff.py <옛 V 폴더> <새 V 폴더> <확정이름.md>      폴더에서 CREATE TABLE이 있는 파일과 SYS_CODE 행을 읽는다
import glob, re, sys
A, B, M = sys.argv[1:4]
md = open(M, encoding='utf-8').read(); tick = lambda l: re.findall(r'`(\w+)`', l)
T = {}; COL = {}; G = {}
for l in md.splitlines():
    k = tick(l)
    if not l.startswith('|') or not k: continue
    if len(k) == 2 and all(x.startswith('DLV_') or x.startswith('PRM_') for x in k): T[k[0]] = k[1]
    elif len(k) == 3 and re.match(r'(DLV|PRM|MBR)_', k[0]): COL.setdefault(k[0], {})[k[1]] = k[2]
    elif len(k) == 2 and re.match(r'\| \d+ ', l): G[k[0]] = k[1]
def ddl(d):
    s = ''.join(open(f, encoding='utf-8').read() for f in sorted(glob.glob(d + '/V*.sql'))); out = {}
    for t, body in re.findall(r'^CREATE TABLE (\w+) \((.*?)\n\) ENGINE', s, re.S | re.M):
        out[t] = [(c, re.sub(r" COMMENT '.*", '', r).rstrip(',')) for c, r in re.findall(r'^  ([A-Z]\w+) (.*)$', body, re.M) if c not in ('PRIMARY', 'KEY', 'UNIQUE', 'CONSTRAINT')]
    cks = {t: sorted(re.findall(r'CHECK \((.*)\),?$', body, re.M)) for t, body in re.findall(r'^CREATE TABLE (\w+) \((.*?)\n\) ENGINE', s, re.S | re.M)}
    for t, k, e in re.findall(r'^ALTER TABLE (\w+)\s+DROP CHECK (\w+),\s*ADD CONSTRAINT \2 CHECK \((.*)\)', s, re.M):
        old = re.search(r'CONSTRAINT ' + k + r' CHECK \((.*)\),?$', s, re.M)[1]; cks[t].remove(old); cks[t] = sorted(cks[t] + [e])
    code = sorted(re.findall(r"^INSERT INTO SYS_CODE \(.*$|^\((?:\d+), .*$", s, re.M)); return out, cks, code
(oa, ka, ca), (ob, kb, cb) = ddl(A), ddl(B); bad = 0; n = 0
def ren(t, x):
    for a, b in COL.get(T.get(t, t), {}).items(): x = re.sub(r'\b' + a + r'\b', b, x)
    return x
for t in oa:
    u = T.get(t, t); exp = [(ren(t, c), ren(t, r)) for c, r in oa[t]]; got = ob.get(u); n += sum(a[0] != b[0] for a, b in zip(oa[t], exp))
    if exp != got: bad += 1; print('칸이 다름', u, [x for x in zip(exp, got or []) if x[0] != x[1]][:4])
    e = sorted(ren(t, x) for x in ka[t]); g = kb.get(u, [])
    if e != g: bad += 1; print('CHECK가 다름', u, '옛 판에만', [x[:160] for x in e if x not in g][:3], '새 판에만', [x[:160] for x in g if x not in e][:3])
if set(T.get(t, t) for t in oa) != set(ob): bad += 1; print('테이블이 다름', set(T.get(t, t) for t in oa) ^ set(ob))
def val(l):                                                    # 그룹 이름을 새 이름으로 바꾼 값 행
    for a, b in G.items(): l = l.replace(f"'{a}'", f"'{b}'")
    m = re.search(r"'(DLV_\w+)', '(\w+)'", l)               # 쓰는 컬럼 행: 테이블과 칸 이름도 바꾼다
    return l.replace(m[0], f"'{T.get(m[1], m[1])}', '{ren(m[1], m[2])}'") if m else l
x, y = sorted(map(val, ca)), sorted(cb); only = [l[:140] for l in x if l not in y], [l[:140] for l in y if l not in x]
print(f'테이블 {len(oa)}, 이름이 바뀐 테이블 {len(T)}, 이름이 바뀐 칸 {n} (표에 적힌 칸 {sum(map(len, COL.values()))}), 공통코드 행 {len(ca)} → {len(cb)}, 다른 행 {len(only[0])}·{len(only[1])}')
for l in only[0][:4] + only[1][:4]: print('   ', l)
print('결과:', '이름만 바뀜' if not bad and not only[0] and not only[1] else '확인할 곳 있음')
