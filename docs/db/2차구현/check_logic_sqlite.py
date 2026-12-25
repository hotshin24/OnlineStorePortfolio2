# V61~V64의 CHECK·UNIQUE·같은 묶음 안의 FK를 SQLite에 옮겨 예시 행과 위반 사례를 미리 돌려 본다 (MySQL 시험을 대신하지 않는다. 문법·타입·정렬은 MySQL에서만 확인된다)
# 사용: python3 docs/db/2차구현/check_logic_sqlite.py
import sys, os, re, glob, sqlite3, calendar
R = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..')); sys.path[:0] = [R + '/tools/pdfgen/ddl', R + '/tools/pdfgen/testdata', R + '/tools/pdfgen/util']
import seed as SEED
sql = ''.join(open(f, encoding='utf-8').read() for n in range(61, 65) for f in glob.glob(f'{R}/db/migration/V{n}__*.sql'))
db = sqlite3.connect(':memory:', isolation_level=None); db.execute('PRAGMA foreign_keys = ON')
db.create_function('REGEXP', 2, lambda p, s: None if s is None or p is None else int(bool(re.search(p, s))))
db.create_function('REGEXP_LIKE', 3, lambda s, p, m: None if s is None else int(bool(re.search(p, s))))
db.create_function('DAYOFMONTH', 1, lambda s: s and int(s[8:10])); db.create_function('LAST_DAY', 1, lambda s: s and s[:8] + str(calendar.monthrange(int(s[:4]), int(s[5:7]))[1]))
db.create_function('NOW', 1, lambda n: '2026-12-25 00:00:00')
tabs = {}
for name, body in re.findall(r'^CREATE TABLE (\w+) \((.*?)\n\) ENGINE', sql, re.S | re.M):
    out, uq = [], []
    for l in body.strip('\n').split('\n'):
        l = re.sub(r"\s+COMMENT '(?:[^']|'')*'", '', l.strip()).rstrip(',')
        if l.startswith('--') or not l: continue
        if l.startswith('PRIMARY KEY'): out.append(l); continue
        if l.startswith('UNIQUE'): m = re.match(r'UNIQUE (?:KEY|INDEX) (\w+) \((.*)\)$', l); uq.append((m.group(1), m.group(2))); continue
        if re.match(r'(KEY|INDEX) ', l): continue
        if l.startswith('CONSTRAINT') and 'FOREIGN KEY' in l: tabs.setdefault('_fk', []).append((name, l)); continue
        if l.startswith('CONSTRAINT'): out.append(l); continue
        l = re.sub(r' CHARACTER SET \w+| COLLATE \w+| AUTO_INCREMENT', '', l); l = re.sub(r'CURRENT_TIMESTAMP\(6\)', "'2026-12-25 00:00:00'", l); l = re.sub(r'^(\w+) BIGINT(?=.*)', r'\1 INTEGER', l)
        out.append(l)
    tabs[name] = (out, uq)
fks = tabs.pop('_fk', []) + [(t, 'CONSTRAINT ' + c) for t, c in re.findall(r'ALTER TABLE (\w+)\s+ADD CONSTRAINT (\w+ FOREIGN KEY[^;]*?);', sql, re.S)]
nfk = 0
for name, (out, uq) in tabs.items():
    pk = [l for l in out if l.startswith('PRIMARY KEY')]; o = [l for l in out if l not in pk]
    m = pk and re.match(r'PRIMARY KEY \((\w+)\)$', pk[0])
    if m: o = [l + ' PRIMARY KEY' if l.startswith(m.group(1) + ' INTEGER') else l for l in o]
    else: o += pk
    cols = [l for l in o if not l.startswith(('CONSTRAINT', 'PRIMARY'))]; rest = [l for l in o if l not in cols]
    for t, f in fks:
        p = re.search(r'REFERENCES (\w+)', f).group(1)
        if t == name and p in tabs: rest.append(' '.join(f.split())); nfk += 1
    db.execute(f"CREATE TABLE {name} ({', '.join(cols + rest)})")
    for n, c in uq: db.execute(f'CREATE UNIQUE INDEX {n} ON {name} ({c})')
print('테이블', len(tabs), '묶음 안 FK', nfk)
data, _w = SEED.TD.build(); bad = n = 0; db.execute('PRAGMA foreign_keys = OFF')
for _d, t, rows in data:
    if t['t'] not in tabs: continue
    for row, _a in rows:
        q = SEED.insert(t, row); n += 1
        q = re.sub(r"UNHEX\(SHA2\('([^']*)', 256\)\)", r"'\1'", q)
        try: db.execute(q.rstrip(';'))
        except Exception as e: bad += 1; print('  예시 행 거부', t['t'], e)
orphan = db.execute('PRAGMA foreign_key_check').fetchall()
print('예시 행', n, '거부', bad, '부모 없는 행', len(orphan), orphan[:5]); db.execute('PRAGMA foreign_keys = ON')
IDX = {n: (t, c) for t, (_o, uq) in tabs.items() for n, c in uq}
ok = skip = 0; wrong = []
for f in ('P2PRM', 'P2MBR'):
    for no, d, x, body in re.findall(r'^-- (\d+) (.*) \[(\w+)\]\n((?:(?!--).*\n)+)', open(f'{R}/tools/pdfgen/ddl/next/neg_{f}.sql', encoding='utf-8').read(), re.M):
        if not any(re.search(rf'(UPDATE|INTO) {t} ', body) for t in tabs): skip += 1; continue
        db.execute('BEGIN'); err = None
        try:
            for q in body.strip().split('\n'): db.execute(q.rstrip(';'))
        except Exception as e: err = str(e)
        db.execute('ROLLBACK')
        if err and (err.endswith(': ' + x) or x.startswith('FK_') and 'FOREIGN KEY' in err or x in IDX and ('UNIQUE' in err) and (x in err or all(f'{IDX[x][0]}.{c.strip()}' in err for c in IDX[x][1].split(',')))): ok += 1
        elif x.startswith('FK_') and err is None and not any(x in l and re.search(r'REFERENCES (\w+)', l).group(1) in tabs for _t, l in fks): skip += 1
        else: wrong.append((f, no, d, x, err))
print('위반 사례: 기대한 제약에서 거부', ok, '여기서 볼 수 없음', skip, '다름', len(wrong))
for w in wrong: print('  ', *w)
