# 확정설계 글의 칸 표와 V 파일의 CREATE TABLE을 견준다: 칸 이름, 순서와 상관없는 빠짐·더함, 타입, NULL (23번, DB 없음)
# 사용: python3 cols_diff.py <V 파일 폴더> <확정설계.md> [...]
import os, re, sys
ddl = {}
for x in sorted(os.listdir(sys.argv[1])):
    if x.endswith('.sql') and x[0] == 'V':
        for t, b in re.findall(r'CREATE TABLE (\w+) \((.*?)\n\) ENGINE', open(os.path.join(sys.argv[1], x), encoding='utf-8').read(), re.S):
            ddl[t] = {c: (ty.replace(' ', ''), 'N' if 'NOT NULL' in r else 'Y') for c, ty, r in re.findall(r"^  ([A-Z]\w+) ([A-Z]+(?:\([\d, ]+\))?)(.*?) COMMENT '", b, re.M)}
COMMON = re.compile(r'^(CREATED|UPDATED|DELETED)_|^PII_')
doc = {}
for p in sys.argv[2:]:
    t = None
    for l in open(p, encoding='utf-8'):
        m = re.match(r'^## .*?`([A-Z]\w+)`', l)
        if m: t = m[1]
        elif l.startswith('## '): t = None
        c = [x.strip() for x in l.strip().strip('|').split(' | ')] if l.startswith('| ') else []
        if t and len(c) >= 5 and c[0].isdigit():
            k = next((i for i, x in enumerate(c) if re.fullmatch(r'`[A-Z][A-Z0-9_]+`', x)), None)
            if k is None: continue
            ty = next((x for x in c[k + 1:] if re.match(r'(BIGINT|INT|VARCHAR|CHAR|DECIMAL|DATE|DATETIME|JSON|VARBINARY|BINARY|TEXT)\b', x)), ''); rest = c[c.index(ty) + 1:] if ty else []
            doc.setdefault(t, {})[c[k].strip('`')] = (re.sub(r'\s*AUTO_INCREMENT.*| .*', '', ty), rest[0] if rest and rest[0] in 'YN' else '')
tot = 0
for t, d in doc.items():
    if t not in ddl: print(f'{t}: V 파일에 없음 (글의 칸 {len(d)})'); continue
    q = {c: v for c, v in ddl[t].items() if not COMMON.match(c)}; d = {c: v for c, v in d.items() if not COMMON.match(c)}
    a, b = [c for c in d if c not in q], [c for c in q if c not in d]; ty = [(c, d[c], q[c]) for c in d if c in q and ((d[c][0] and d[c][0] != q[c][0]) or (d[c][1] and d[c][1] != q[c][1]))]
    tot += bool(a or b or ty); print(f'{t}: 글 {len(d)}, DDL {len(q)}' + (f' | 글에만 {a}' if a else '') + (f' | DDL에만 {b}' if b else '') + (f' | 타입·NULL 다름 {ty}' if ty else ''))
print('다른 표', tot, '/', len(doc))
