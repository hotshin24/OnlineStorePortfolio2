"""칸표(9번)와 제약초안.py로 MySQL 초안 SQL을 만든다. 실행: python3 docs/db/3차재설계/17번_상품평/조립.py → 초안_V90_상품평6표.sql
db/migration에 넣는 파일이 아니다. 승인되면 이 파일은 버리고 gen_next.py가 단일 출처에서 만든다."""
import re, pathlib, glob, sys
sys.dont_write_bytecode = True
H = pathlib.Path(__file__).resolve().parent; sys.path.insert(0, str(H))
import 제약초안 as D
T = ['PRM_REVIEW', 'PRM_REVIEW_WRITER_SNAPSHOT', 'PRM_REVIEW_MODERATION', 'PRM_REVIEW_MEDIA', 'PRM_REVIEW_REPORT', 'PRM_REVIEW_HELPFUL']

def columns():
    md = (H.parent / '상품평먼저열기_칸표.md').read_text(encoding='utf-8'); r = {}
    for t in T:
        b = re.search(r'\n## `' + t + r'` (.+?) \((\d+)칸.*?\n(.*?)(?=\n## )', md, re.S); rows = [[c.strip() for c in l.strip('|').split('|')] for l in b[3].split('\n') if re.match(r'\| \d+ \|', l)]
        assert len(rows) == int(b[2]), (t, len(rows), b[2]); r[t] = (b[1], [(x[1].strip('`'), x[2], x[3], x[4] == 'N', x[5]) for x in rows])
    return r

def table(t, ko, cols):
    names = {c[0] for c in cols}; o = []; BIN = re.compile(r'(_CD|_NO|_URL|_VER)$'); by_auto = t not in D.PK
    for n, k, ty, nn, df in cols:
        bin_ = ' CHARACTER SET utf8mb4 COLLATE utf8mb4_bin' if ty.startswith('VARCHAR') and BIN.search(n) else ''
        o.append(f"{n} {ty}{bin_} {'NOT NULL' if nn else 'NULL'}" + (' AUTO_INCREMENT' if by_auto and n == cols[0][0] else '') + (f' DEFAULT {df}' if df else '') + f" COMMENT '{k}'")
    o.append(f"CONSTRAINT PK_{t} PRIMARY KEY ({D.PK.get(t, cols[0][0])})")
    ck = {}
    for c, v in D.CODES.get(t, {}).items(): ck[c] = f"{c} IN ({', '.join(repr(x) for x in v)})"
    for n, *_ in cols:
        if n.endswith('_YN'): ck[n] = f"{n} IN ('Y', 'N')"
        if n in ('CREATED_BY_TYPE_CD', 'UPDATED_BY_TYPE_CD'): ck[n] = f"{n} IN ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')"
    for (tt, c), (a, b) in D.RANGE.items():
        if tt == t: ck[c] = f'{c} BETWEEN {a} AND {b}'
    for c, a in D.MIN.get(t, {}).items(): ck[c] = f'{c} >= {a}'
    assert set(ck) <= names, set(ck) - names
    coded = {n for n, *_ in cols if n.endswith('_CD')} - set(ck); assert coded <= {'USUAL_TOP_SIZE_CD', 'USUAL_BOTTOM_SIZE_CD', 'USUAL_WAIST_SIZE_CD', 'USUAL_SHOE_SIZE_CD'}, coded
    for n, e in D.CK.get(t, {}).items(): assert n not in ck, (t, n); ck[n] = e
    o += [f'CONSTRAINT CK_{t}_{n} CHECK ({e})' for n, e in ck.items()]
    for kind, n, c in D.IX[t]:
        if not c.startswith('('): assert set(x.strip() for x in re.sub(r', \(COALESCE\((\w+), 0\)\)', r', \1', c).split(',')) <= names, (t, c)
        o.append(f"{'UNIQUE KEY UK' if kind == 'UK' else 'KEY IX'}_{t}_{n} ({c})")
    return f'CREATE TABLE {t} (\n  ' + ',\n  '.join(o) + f"\n) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='{ko}';\n"

def fk(f): return f'ALTER TABLE {f[0]} ADD CONSTRAINT FK_{f[0]}_{f[1]} FOREIGN KEY ({f[2]}) REFERENCES {f[3]} ({f[4]});'

def check_parents():
    """부모 표와 칸이 1차 V 파일에 있고 타입이 같은지, 부모 칸이 PK나 UK인지"""
    sql = '\n'.join(open(p, encoding='utf-8').read() for p in glob.glob(str(H.parents[3] / 'db/migration/V*.sql')) if '/._' not in p); cols = columns(); n = 0
    for c, _n, cc, p, pc in D.FK:
        if p in cols: continue
        b = re.search(rf'CREATE TABLE {p} \(\n(.*?)\n\) ENGINE', sql, re.S); assert b, p
        for a, x in zip(cc.split(', '), pc.split(', ')):
            ty = re.search(rf'^  {x} (\w+)', b[1], re.M)[1]; mine = next(k[2] for k in cols[c][1] if k[0] == a); assert ty == mine, (c, a, mine, ty)
        assert re.search(rf'(PRIMARY KEY|UNIQUE KEY \w+) \({re.escape(pc)}\)', b[1]), (p, pc); n += 1
    return n

if __name__ == '__main__':
    c = columns(); s = "-- 초안이다. 승인 전이라 db/migration에 넣지 않는다. MySQL에 넣어 본 적 없음 (17번 세션, 조립.py가 만듦)\nSET NAMES utf8mb4;\n\n" + '\n'.join(table(t, *c[t]) for t in T) + '\n' + '\n'.join(map(fk, D.FK)) + '\n'
    long = [x for x in re.findall(r'\b(?:PK|UK|IX|CK|FK)_\w+', s) if len(x) > 64]; assert not long, long
    names = re.findall(r'(?:CONSTRAINT|KEY) ((?:PK|UK|IX|CK|FK)_\w+)', s); assert len(names) == len(set(names)), 'dup'
    (H / '초안_V90_상품평6표.sql').write_text(s, encoding='utf-8')
    print('표', len(T), '칸', sum(len(v[1]) for v in c.values()), 'CHECK', s.count(' CHECK ('), 'UK', s.count('UNIQUE KEY'), 'IX', s.count('  KEY '), 'FK', len(D.FK), '부모 확인', check_parents())
