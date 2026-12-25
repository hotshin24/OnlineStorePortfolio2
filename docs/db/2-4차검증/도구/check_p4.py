#!/usr/bin/env python3
"""4차 표의 확정 문서와 DDL을 대조한다 (23번). DB를 쓰지 않는다.
사용: check_p4.py <문서.md,...> <V파일.sql,...>
① 칸 이름·타입·NULL·기본값 ② 문서의 CHECK가 DDL에 모두 있는가 ③ 빈칸(NULL) 때문에 판정이 '알 수 없음'이 되어 통과하는 CHECK (작은 값으로 모두 넣어 봄)"""
import re, sys, sqlite3, itertools
docs = {}
for f in sys.argv[1].split(','):
    cur = None
    for l in open(f):
        m = re.match(r'### `(\w+)`', l)
        if m: cur = docs.setdefault(m[1], dict(cols={}, ck=[], mode='')); continue
        if l.startswith('## '): cur = None
        if cur is None: continue
        if l.startswith('CHECK'): cur['mode'] = 'ck'
        elif l.startswith('키와'): cur['mode'] = ''
        m = re.match(r'\| `(\w+)` \| ([^|]*) \| ([^|]*) \| (\w) \| ([^|]*) \|', l)
        if m: cur['cols'][m[1]] = (m[3].strip(), m[4], m[5].strip().strip("'"))
        m = re.match(r'- `(.+?)`(?: \(.*)?$', l.strip())
        if m and cur['mode'] == 'ck': cur['ck'].append(m[1])
ddl = {}
COMMON = {'CREATED_BY_TYPE_CD','CREATED_BY','CREATED_AT','UPDATED_BY_TYPE_CD','UPDATED_BY','UPDATED_AT','DELETED_BY_TYPE_CD','DELETED_BY','DELETED_AT'}
for f in sys.argv[2].split(','):
    for t, body in re.findall(r'CREATE TABLE (\w+) \((.*?)\n\) ', open(f).read(), re.S):
        cols, cks = {}, {}
        for l in body.split('\n'):
            l = re.sub(r" COMMENT '(?:[^']|'')*'", '', l).strip().rstrip(',')
            m = re.match(r'CONSTRAINT (\w+) CHECK \((.*)\)$', l)
            if m: cks[m[1]] = m[2]; continue
            m = re.match(r'([A-Z]\w+) ((?:VARCHAR|CHAR|DECIMAL|VARBINARY|BINARY|BIGINT|INT|DATETIME|DATE|JSON|TEXT)\S*(?:,\d+\))?)(.*)$', l)
            if m and m[1] not in ('PRIMARY','UNIQUE','KEY','CONSTRAINT'):
                gen = re.search(r'GENERATED ALWAYS AS \((.*)\)', m[3])
                d = re.search(r"DEFAULT ('[^']*'|\S+)", m[3])
                cols[m[1]] = (m[2], 'N' if 'NOT NULL' in m[3] or 'AUTO_INC' in m[3] else 'Y', d[1].strip("'") if d else '', gen[1] if gen else None)
        ddl[t] = (cols, cks)
norm = lambda s: re.sub(r'[\s`()]', '', s).upper().replace('<>', '!=')
n = 0
for t, d in docs.items():
    if t not in ddl: print('X 표 없음', t); continue
    cols, cks = ddl[t]; own = {c: v for c, v in cols.items() if c not in COMMON}
    bad = [f'{c} 문서에만' for c in d['cols'] if c not in own] + [f'{c} DDL에만' for c in own if c not in d['cols']]
    for c, (ty, nl, df) in d['cols'].items():
        if c in own:
            o = own[c]
            if norm(ty) != norm(o[0]): bad.append(f'{c} 타입 {ty} ≠ {o[0]}')
            if nl != o[1] and not o[3]: bad.append(f'{c} NULL {nl} ≠ {o[1]}')
            if df != o[2]: bad.append(f'{c} 기본값 {df!r} ≠ {o[2]!r}')
    if list(d['cols']) != list(own): bad.append('칸 순서가 다름')
    have = ''.join(norm(x) + ';' for x in cks.values())
    miss = [c for c in d['ck'] if norm(c) not in have]
    print(f'{t}: 문서 {len(d["cols"])}칸, DDL {len(own)}칸, CHECK {len(cks)}개, 다른 것 {len(bad)}', *['\n   ' + b for b in bad], *['\n   문서의 CHECK 글과 다름: ' + m for m in miss]); n += len(bad)
print('칸에서 다른 것', n)
print('\n빈칸 때문에 알 수 없음이 되는 CHECK')
con = sqlite3.connect(':memory:')
con.create_function('REGEXP', 2, lambda p, v: None if v is None else int(re.search(p, str(v)) is not None))
for t, (cols, cks) in ddl.items():
    vals = {}
    for e in cks.values():
        for c, lst in re.findall(r"(\w+) (?:NOT )?IN \(([^)]*)\)", e): vals.setdefault(c, set()).update(re.findall(r"'([^']*)'", lst))
        for c, v in re.findall(r"(\w+) (?:=|<>|!=) '([^']*)'", e): vals.setdefault(c, set()).add(v)
    for k, e in cks.items():
        used = [c for c in cols if re.search(rf'\b{c}\b', e)]
        nul = [c for c in used if cols[c][1] == 'Y']
        if not nul: continue
        dom = {}
        for c in used:
            v = sorted(vals.get(c, []))[:9] or ([1, 2, 3] if re.match('BIGINT|INT|DEC', cols[c][0]) else ['2026-01-01', '2026-01-02'] if cols[c][0].startswith('DAT') else ['a', ' '])
            dom[c] = ([None] if c in nul else []) + v
        q = e.replace('IS TRUE', '').replace('<=>', ' IS ')
        try: cur = con.execute('SELECT 1 WHERE 0')
        except Exception: pass
        size = 1
        for c in used: size *= len(dom[c])
        if size > 300000:
            for c in used: dom[c] = dom[c][:4]
        found = {}
        try:
            con.execute('DROP TABLE IF EXISTS x'); con.execute('CREATE TABLE x(' + ','.join(used) + ')')
            con.executemany('INSERT INTO x VALUES(' + ','.join('?' * len(used)) + ')', itertools.islice(itertools.product(*[dom[c] for c in used]), 300000))
            for r in con.execute(f'SELECT * FROM x WHERE ({q}) IS NULL'):
                key = tuple(c for c, v in zip(used, r) if v is None)
                found.setdefault(key, r)
        except sqlite3.OperationalError as ex: print(f'  ? {t} {k}: 옮기지 못함 {ex} | {e[:200]}'); continue
        small = [k2 for k2 in found if not any(set(o) < set(k2) for o in found)]
        if small and not (len(used) == 1): print(f'  {t}.{k}\n     {e[:420]}\n     빈칸 {small[:4]} 예 {dict(zip(used, found[small[0]]))}')
