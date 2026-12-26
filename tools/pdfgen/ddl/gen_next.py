"""2~4차 DDL 생성기 (2번 세션, 2026-12-25). 1차 생성기 gen.py와 V1~V49는 고치지 않고 새 V 파일만 만든다.

방법: 저장소의 V 파일을 번호 순서로 읽어 "지금 DB의 모양"을 만들고, 단일 출처(data.py)가 말하는 모양과 견준다.
  - 새 테이블은 CREATE TABLE, 이미 있는 테이블의 다른 점은 ALTER TABLE로 새 파일에 넣는다. 그래서 1차 파일은 한 글자도 바뀌지 않는다.
  - 2~4차 때문에 data.py의 1차 테이블을 고쳐도(값 추가, 칸 추가) 같은 방식으로 ALTER가 된다. 어느 파일이 맡을지는 next/plan.py의 changes에 적고, 적지 않은 차이가 있으면 멈춘다.
  - FK는 자식과 부모가 모두 생기는 첫 파일에 저절로 들어간다. 1차 표가 뒤 차수의 부모를 기다리던 FK도 그렇다.
  - 칸을 지우거나 이름을 바꾸는 것은 만들지 않는다. 데이터가 없어지므로 손으로 쓴 파일과 사용자 승인이 필요하다.
대응 파일: next/sql_<폴더>.py (형식은 sql_*.py와 같음). 1차 테이블의 바뀐 문장도 여기에 적는다. 없으면 ddl/sql_*.py를 본다.

사용 (저장소 루트에서)
  python3 tools/pdfgen/ddl/gen_next.py --check                   견주기만 한다. 배정하지 않은 차이나 옮기지 않은 문장이 있으면 종료 코드 1
  python3 tools/pdfgen/ddl/gen_next.py --out db/migration        plan.py의 파일을 만든다. 이미 있는 파일은 내용이 같아야 하고, 다르면 멈춘다
  python3 tools/pdfgen/ddl/gen_next.py --out db/migration --rewrite V50__x.sql   아직 합치지 않은 자기 파일만 다시 쓴다
  python3 tools/pdfgen/ddl/gen_next.py --stub                    next/sql_*.py에 빠진 키를 None으로 더한다
"""
import argparse, glob, os, pprint, re, sys

HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
sys.path.insert(0, HERE)
import gen as G, model as M

RANGE = [('2', 50, 89), ('3', 90, 129), ('4', 130, 169), ('2', 200, 249), ('3', 270, 309), ('4', 310, 329), ('2', 330, 349)]   # 뒤에 덧댄 자리도 한 줄씩. 누구 번호인지는 next/README.md
# 1차 때부터 있던 표시 (제약이 아니라 설명)
KNOWN = {('SYS_STATUS_HIST', 'TARGET_TABLE_NM'), ('SYS_DATA_CHANGE_LOG', 'CHANGED_COLUMN_JSON'), ('SYS_ADMIN_ACTION_LOG', 'ACTION_TYPE_CD')}
FK_RE = re.compile(r'ALTER TABLE (\w+) ADD CONSTRAINT (\w+) FOREIGN KEY \(([^)]*)\) REFERENCES (\w+) \(([^)]*)\)')


def vno(f): return int(re.match(r'V(\d+)__', os.path.basename(f)).group(1))


def strip_comments(sql):
    """-- 주석 줄을 뺀다 (문자열 안의 --는 V 파일에서 줄 처음에 오지 않는다)"""
    return '\n'.join(l for l in sql.split('\n') if not l.lstrip().startswith('--'))


class Shape:
    """테이블 하나의 모양. 칸·CHECK·인덱스는 {이름: 정의 줄}"""
    def __init__(self): self.cols, self.cks, self.keys, self.pk, self.comment = {}, {}, {}, None, None

    def line(self, l):
        l = l.strip()
        m = re.match(r'CONSTRAINT (\w+) (PRIMARY KEY|CHECK) ', l)
        if m and m.group(2) == 'CHECK': self.cks[m.group(1)] = l; return
        if m: self.pk = l; return
        m = re.match(r'(?:UNIQUE KEY|KEY) (\w+) ', l)
        if m: self.keys[m.group(1)] = l; return
        m = re.match(r'([A-Z][A-Z0-9_]*) ', l); assert m, l[:80]
        self.cols[m.group(1)] = l


def parse_create(sql, into):
    """gen.py 모양의 CREATE TABLE 문. 줄마다 정의 하나, 마지막 줄 ') ENGINE='"""
    for m in re.finditer(r'^CREATE TABLE (\w+) \(\n(.*?)\n\) (ENGINE=[^\n]*)', sql, re.S | re.M):
        s = Shape()
        for l in m.group(2).split('\n'): s.line(l[:-1] if l.endswith(',') else l)
        c = re.search(r" COMMENT='((?:[^'\\]|''|\\.)*)'", m.group(3)); s.comment = c.group(1) if c else ''
        assert m.group(1) not in into, ('두 번 만드는 테이블', m.group(1)); into[m.group(1)] = s


def parse_alter(sql, tabs, name):
    """이 도구가 쓴 ALTER TABLE (줄마다 동작 하나). 손으로 쓴 파일의 다른 ALTER는 알아듣지 못하면 멈춘다"""
    for m in re.finditer(r'^ALTER TABLE (\w+)(?: |\n)(.*?);$', sql, re.S | re.M):
        t, body = m.groups()
        if re.match(r'\s*(?:ADD CONSTRAINT \w+ FOREIGN KEY|AUTO_INCREMENT)', body): continue
        assert t in tabs, (name, '없는 테이블을 고침', t); s = tabs[t]
        for l in body.strip('\n').split('\n'):
            l = l.strip(); l = l[:-1] if l.endswith(',') else l
            a = re.match(r'(ADD COLUMN|MODIFY COLUMN) (.*?)(?: (AFTER \w+|FIRST))?$', l)
            if a:
                n = a.group(2).split(' ', 1)[0]
                if a.group(1) == 'ADD COLUMN':
                    assert n not in s.cols, (name, t, n); it = list(s.cols.items()); p = a.group(3)
                    i = 0 if p == 'FIRST' else ([k for k, _ in it].index(p.split()[1]) + 1 if p else len(it))
                    s.cols = dict(it[:i] + [(n, a.group(2))] + it[i:])
                else: assert n in s.cols; s.cols[n] = a.group(2)
                continue
            a = re.match(r'DROP COLUMN (\w+)$', l)
            if a: del s.cols[a.group(1)]; continue
            a = re.match(r'DROP CHECK (\w+)$', l)
            if a: del s.cks[a.group(1)]; continue
            a = re.match(r'DROP (?:KEY|INDEX) (\w+)$', l)
            if a: del s.keys[a.group(1)]; continue
            a = re.match(r"COMMENT='(.*)'$", l)
            if a: s.comment = a.group(1); continue
            a = re.match(r'ADD (CONSTRAINT \w+ CHECK .*|(?:UNIQUE KEY|KEY) .*)$', l)
            assert a, (name, '알아듣지 못한 ALTER', t, l[:100]); s.line(a.group(1))


def state(folder, upto=None, skip=()):
    """V 파일을 번호 순서로 읽은 모양: {테이블: Shape}, {FK 이름: (자식, 칸, 부모, 부모 칸)}"""
    tabs, fks = {}, {}
    for f in sorted((f for f in glob.glob(os.path.join(folder, 'V*__*.sql')) if not os.path.basename(f).startswith('._')), key=vno):
        if upto is not None and vno(f) >= upto or os.path.basename(f) in skip: continue
        sql = strip_comments(open(f, encoding='utf-8').read())
        parse_create(sql, tabs); parse_alter(sql, tabs, os.path.basename(f))
        for t, n, c, p, pc in FK_RE.findall(sql):
            assert n not in fks, ('FK 이름이 겹침', n); fks[n] = (t, c, p, pc)
    return tabs, fks


class Next(G.Gen):
    def __init__(self, units):
        super().__init__()
        self.p1 = list(self.tables)
        self.folder = {}; self.mods = {}
        side = {}
        for f in sorted(glob.glob(os.path.join(HERE, 'next', 'sql_*.py'))):
            if os.path.basename(f).startswith('._'): continue
            ns = {}; exec(open(f, encoding='utf-8').read(), ns)
            side[os.path.basename(f)[4:-3]] = {k: ns.get(k, {}) for k in ('ROWS', 'COL', 'GEN', 'TABLE')}
        self.nside = side
        dom2folder = {p: d for p, d, _, _ in self.doms}; dom2folder['CLM'] = 'clm'
        # 새 테이블: 접두어 자리에 '폴더 이름'을 써서 1차 대응 파일과 섞이지 않게 한다
        for u in units:
            for folder, name in u.get('tables', []):
                assert name not in self.tables, ('이미 있는 테이블', name)
                self.tables[name] = t = self.load_table(folder, name); self.order[name] = 10 ** 6 + len(self.order)
                self.folder[name] = folder
                self.side.setdefault(t['dom'], {k: {} for k in ('ROWS', 'COL', 'GEN', 'TABLE')}); self.need.setdefault(t['dom'], {k: {} for k in ('ROWS', 'COL', 'GEN')})
        for name in self.p1: self.folder[name] = dom2folder[self.tables[name]['dom']]
        self.missing = {}

    def load_table(self, folder, name):
        m = self.mods.setdefault(folder, M._load(folder)); by = {t['t']: t for t in m.T}
        assert name in by, (folder, '단일 출처에 없는 테이블', name)
        t = dict(by[name]); cs = M.biz_cols(t); pii = M.PII
        if folder == 'cols':
            o = self.mods.setdefault('cols/order', M._load('cols', 'order.py')); names = [n for g, ns in o.COL_GROUPS[name] for n in ns]; cb = {c[0]: c for c in cs}
            assert sorted(names) == sorted(cb), (name, set(names) ^ set(cb)); cs = [cb[n] for n in names]
            pii = [c[:6] + ('',) + c[7:] if c[0] == 'PII_RETENTION_REASON_CD' else c for c in pii]
        if t.get('pii_nn'): pii = [c[:4] + ('N',) + c[5:6] + ('',) + c[7:] if c[0] != 'PII_PURGED_AT' else c for c in pii]
        t['biz'] = cs; t['dom'] = 'next:' + folder
        t['sys'] = (pii if t.get('pii') else []) + M.SYS + (M.DEL if t.get('ldel') else [])
        t['_codes'] = {**(getattr(m, 'CODES', {}) or {}), **{c: v for (tn, c), v in getattr(m, 'CODES_BY_TABLE', {}).items() if tn == name}}
        return t

    def look(self, pre, sect, key, text):
        """next/sql_<폴더>.py가 먼저, 없으면 1차 대응 파일"""
        folder = self.folder[key[0]]; self.need[pre][sect][key] = text
        v = self.nside.get(folder, {}).get(sect, {}).get(key)
        if v is None: v = self.side[pre][sect].get(key)
        if v is None and not (key[0] in self.p1 and key in self.side[pre][sect]): self.missing.setdefault(folder, {}).setdefault(sect, {})[key] = text
        return v   # 1차 대응 파일에 None으로 적힌 것은 1차 때부터 알고 미룬 문장이다 (창고 구역 FK)

    def desired(self):
        self.want, self.sql, self.wfk, self.notes_of = {}, {}, {}, {}
        keep = {n for x in state(getattr(self, 'vdir', 'db/migration'), upto=50)[0].values() for n in x.cks}
        for name, t in self.tables.items():
            if t['dom'].startswith('next:'): self.side[t['dom']]['TABLE'] = self.nside.get(self.folder[name], {}).get('TABLE', {})
            sql, fks, _ = self.table(t); sql = strict_end(strict_space(name, sql, keep), keep); self.sql[name] = sql
            parse_create(strip_comments(sql), self.want)
            for f in fks:
                nmx, cols, ref, refcols, _x = f
                if ref in self.tables: self.wfk[nmx] = (name, cols, ref, refcols or ', '.join(self.pkcols(self.tables[ref])))
                else: self.wfk[nmx] = (name, cols, ref, None)   # 부모가 아직 plan에 없음


# 돈의 갈래를 정하는 값 목록. utf8mb4_bin은 뒤 빈칸을 무시하고 견주어 'DEBIT '도 목록을 지난다. LIKE는 빈칸도 견준다
MONEY = re.compile(r'(?:SCM_SETTLEMENT_\w+|SCM_SUPPLIER_PAYMENT|SCM_PURCHASE_LEDGER|CLM_POST_SALE_REFUND_DETAIL)$')


def strict_space(name, sql, keep):
    if not MONEY.match(name): return sql
    return re.sub(r"CONSTRAINT (CK_\w+) CHECK \((\w+) IN (\('[^()]*'\))\)(?=,?$)",
                  lambda m: m[0] if m[1] in keep or m[2] in ('CREATED_BY_TYPE_CD', 'UPDATED_BY_TYPE_CD') else f"CONSTRAINT {m[1]} CHECK ({m[2]} IN {m[3]} AND {m[2]} NOT LIKE '% ')", sql, flags=re.M)


def strict_end(sql, keep):
    """정규식 끝의 $는 맨 끝 줄바꿈 앞도 끝으로 본다('V1'+줄바꿈이 통과). next에서 새로 만드는 검사는 글자의 진짜 끝(\\z)으로 바꾼다. keep = 1차 파일이 만든 검사(STB-137)"""
    out = []
    for l in sql.split('\n'):
        m = re.match(r'\s*CONSTRAINT (CK_\w+) CHECK', l)
        out.append(re.sub(r"(?<!')\$'", lambda _: "\\\\z'", l) if m and m[1] not in keep else l)
    return '\n'.join(out)


def diff(now, want):
    """{(종류, 이름): ALTER 동작 줄 목록}. 종류 col, col설명, ck, key, 설명, 막음"""
    out = {}
    cut = lambda l: re.sub(r" COMMENT '(?:[^'\\]|''|\\.)*'$", '', l)
    # 값 목록의 순서만 다른 것은 같은 검사다. 큰 표를 다시 만들지 않는다
    norm = lambda x: re.sub(r"\(('[^()]*')\)", lambda m: str(sorted(m[1].split(', '))), x)
    same = lambda x, y: x == y or norm(x) == norm(y)
    prev = None
    for n, l in want.cols.items():
        if n not in now.cols: out['col', n] = [f"ADD COLUMN {l} {'AFTER ' + prev if prev else 'FIRST'}"]
        elif now.cols[n] != l: out['col' if cut(now.cols[n]) != cut(l) else 'col설명', n] = [f'MODIFY COLUMN {l}']
        prev = n
    for n in now.cols:
        if n not in want.cols: out['막음', n] = ['칸이 단일 출처에 없음 (지우기·이름 바꾸기는 손으로)']
    for kind, a, b, drop in (('ck', now.cks, want.cks, 'DROP CHECK'), ('key', now.keys, want.keys, 'DROP KEY')):
        for n in a:
            if n not in b: out[kind, n] = [f'{drop} {n}']
        for n, l in b.items():
            if n not in a: out[kind, n] = [f'ADD {l}']
            elif not same(a[n], l): out[kind, n] = [f'{drop} {n}', f'ADD {l}']
    if now.pk != want.pk: out['막음', 'PRIMARY KEY'] = ['PK가 다름']
    if now.comment != want.comment: out['설명', '(테이블 설명)'] = [f"COMMENT='{want.comment}'"]
    return out


# ---- 공통코드 ----
CODE_T = {'SYS_CODE_GROUP': 1, 'SYS_CODE': 0, 'SYS_CODE_GROUP_COLUMN': (1, 2)}   # 행을 가리키는 칸 자리


def code_rows(sqls):
    """V 파일의 공통코드 INSERT → {그룹 코드: 번호}, {코드 번호: (그룹, 값, 한글 이름)}, {(테이블, 칸)}, {그룹: 가장 큰 정렬}"""
    grp, code, col, top = {}, {}, set(), {}
    for sql in sqls:
        for m in re.finditer(r'INSERT INTO (SYS_CODE_GROUP|SYS_CODE|SYS_CODE_GROUP_COLUMN) \([^)]*\) VALUES\s*\n(.*?);[ \t]*(?:\n|$)', sql, re.S):
            for l in m.group(2).split('\n'):
                if not l.startswith('('): continue
                v = [a.replace("''", "'") if a or b == '' and o.startswith("'") else (None if b == 'NULL' else b) for o, a, b in ((x.group(0), x.group(1) or '', x.group(2) or '') for x in re.finditer(r"'((?:[^']|'')*)'|(NULL|\d+)", l))]
                if m.group(1) == 'SYS_CODE_GROUP': grp[v[1]] = int(v[0])
                elif m.group(1) == 'SYS_CODE': code[int(v[0])] = (v[2], v[3], v[4]); top[v[2]] = max(top.get(v[2], 0), int(v[7]))
                else: col.add((v[1], v[2]))
    return grp, code, col, top


def shape_sql(tabs):
    return '\n'.join(f'CREATE TABLE {t} (\n' + ',\n'.join('  ' + l for l in [*s.cols.values(), *([s.pk] if s.pk else []), *s.cks.values(), *s.keys.values()]) + '\n) ENGINE=InnoDB;' for t, s in tabs.items())


def codes_sql(g, tabs, sqls, fname, bad):
    """지금 테이블 모양이 쓰는 공통코드 가운데 아직 없는 그룹·값·사용 칸만 INSERT"""
    import codes as C
    C.FOLDER.clear(); C.FOLDER.update({t: {'cols': 'cmm'}.get(g.folder[t], g.folder[t]) for t in tabs if t in g.folder and t not in g.p1})
    base = {t: s for t, s in tabs.items() if not t.startswith('SYS_AI_')}   # AI 공통코드는 V29가 따로 만든다
    groups, cols, _G = C.collect(sql=shape_sql(base), later=sorted(set(C.FOLDER.values()) & set(C.LATER_DOMS)))
    grp, code, col, top = code_rows(sqls); q = C.q; by = f"'SYSTEM', 'FLYWAY:{fname.split('__')[0]}'"
    gid = {x['gc']: x['gid'] for x in groups}; new = [x for x in groups if x['gc'] not in grp]; o = []; nv = 0
    for x in groups:
        if x['gc'] in grp and grp[x['gc']] != x['gid']: bad.append(f"{fname}: 그룹 번호가 바뀜 {x['gc']} {grp[x['gc']]} → {x['gid']}")
        for v in x['vals']:
            if v['id'] in code and code[v['id']] != (x['gc'], v['cd'], v['ko']): bad.append(f"{fname}: 이미 넣은 코드가 다름 {v['id']} {code[v['id']]} → {(x['gc'], v['cd'], v['ko'])}. 이름을 고치는 것은 손으로 쓴 파일로")
    dup = {x['gid'] for x in new} & set(grp.values())
    if dup: bad.append(f'{fname}: 이미 쓴 그룹 번호 {sorted(dup)}')
    if new:
        o.append('INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ' + ', '.join(f'ATTR{i}_NM, ATTR{i}_TYPE_CD, ATTR{i}_REF_GROUP_CD' for i in range(1, 6)) + ', CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES')
        o.append(',\n'.join('(' + ', '.join([str(x['gid']), q(x['gc']), q(x['ko']), q(x['en']), q(x['own'])] + [q(z) for a in x['attrs'] for z in (a or (None, None, None))] + [q(x['desc'] or None), by]) + ')' for x in new) + ';\n')
    for x in groups:
        add = [v for v in x['vals'] if v['id'] not in code]
        if not add: continue
        nv += len(add); s0 = top.get(x['gc'], 0) // 10
        o.append(f"-- {x['gc']} {x['ko']}" + ('' if x in new else ' (있던 그룹에 더함)'))
        o.append('INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES')
        o.append(',\n'.join('(' + ', '.join([str(v['id']), str(x['gid']), q(x['gc']), q(v['cd']), q(v['ko']), q(v['en']), q(v['desc'] or None), str((s0 + k) * 10), q(v['edit'])] + [q(z) for z in v['attr']] + [by]) + ')' for k, v in enumerate(add, 1)) + ';\n')
    nc = [c for c in cols if (c[0], c[1]) not in col]
    if nc:
        o.append('-- 그룹을 쓰는 업무 컬럼 (CM-13 A, CM-14 A)\nINSERT INTO SYS_CODE_GROUP_COLUMN (CODE_GROUP_ID, TABLE_NM, COLUMN_NM, CHECK_CONSTRAINT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES')
        o.append(',\n'.join(f"({gid[c[2]]}, {q(c[0])}, {q(c[1])}, {q(c[3])}, {by})" for c in nc) + ';\n')
    return '\n'.join(o), (len(new), nv, len(nc))


def build(g, units, folder):
    """파일마다 SQL을 만든다 → [(파일 이름, SQL)], 문제 목록"""
    bad, files = [], []
    # merged: next에 합친 파일. 다시 만들지 않고 폴더의 파일을 그대로 읽는다. 뒤에 원본이 바뀌면 새 번호 파일의 changes가 그 차이를 만든다
    names = [u['file'] for u in units if not u.get('merged')]
    for u in units:
        if u.get('merged') and not os.path.exists(os.path.join(folder, u['file'])): bad.append(f"{u['file']}: merged인데 폴더에 파일이 없음")
    now, fks = state(folder, skip=set(names))
    nums = [vno(u['file']) for u in units]
    if nums != sorted(set(nums)): bad.append('plan.py의 번호가 순서대로가 아니거나 겹침')
    # 손으로 쓴 파일이 뒤 번호에 있으면 모양이 어긋날 수 있어, 파일마다 그 앞까지의 모양에서 다시 시작한다
    g.vdir = folder; g.desired(); used = set()
    phase = {n: '1' for n in g.p1}
    made = {}
    for u in units:
        no = vno(u['file']); ph = next((p for p, a, b in RANGE if a <= no <= b), None)
        if ph is None: bad.append(f"{u['file']}: 번호가 2~4차 범위(V50~V169, V180~V229) 밖")
        if not str(u.get('basis', '')).strip(): bad.append(f"{u['file']}: 승인한 결정 번호(basis)가 없음")
        if u.get('merged'): continue
        now, fks = state(folder, upto=no, skip=set(names))
        for f, s in files: parse_create(strip_comments(s), now); parse_alter(strip_comments(s), now, f); fks.update({n: (t, c, p, pc) for t, n, c, p, pc in FK_RE.findall(strip_comments(s))})
        if u.get('codes'):   # later: 그 표의 코드는 뒤의 코드 파일이 넣는다
            sqls = [strip_comments(open(f, encoding='utf-8').read()) for f in sorted(glob.glob(os.path.join(folder, 'V*__*.sql')), key=vno) if not os.path.basename(f).startswith('._') and vno(f) < no and os.path.basename(f) not in names]
            txt, cnt = codes_sql(g, {t: x for t, x in now.items() if t not in u.get('later', [])}, sqls + [strip_comments(s) for _f, s in files], u['file'], bad)
            files.append((u['file'], f"-- {u['file']}: 공통코드 그룹 {cnt[0]}개, 값 {cnt[1]}개, 사용 칸 {cnt[2]}개. 앞 번호까지 만든 테이블이 쓰는 것 가운데 아직 없는 것\n-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.\n-- 근거: {u.get('basis', '')}\n\nSET NAMES utf8mb4;\n\n" + txt))
            if not any(cnt): bad.append(f"{u['file']}: 넣을 공통코드가 없음")
            continue
        body = []
        for _f, t in u.get('tables', []):
            if t in now: bad.append(f"{u['file']}: 이미 만든 테이블 {t}"); continue
            body.append(g.sql[t])
        here = set(now) | {t for _f, t in u.get('tables', [])}
        for t in dict.fromkeys(x[0] for x in u.get('changes', [])):
            if t not in now: bad.append(f"{u['file']}: 고칠 테이블이 앞 파일에 없음 {t}"); continue
            pick = {n for tt, n in u['changes'] if tt == t}; d = diff(now[t], g.want[t]); acts = []
            for (k, n), ls in d.items():
                if '*' not in pick and n not in pick: continue
                used.add((t, n))
                if k == '막음' and (t, n) in u.get('drops', []): ls = [f'DROP COLUMN {n}']
                elif k == '막음': bad.append(f"{u['file']}: {t}.{n}: {ls[0]}"); continue
                acts += [(0 if re.match('DROP (?:CHECK|KEY)', l) else 1 if 'COLUMN' in l else 2, l) for l in ls]
            for n in {x for x in pick if not x.startswith('FK_')} - {'*'} - {n for _k, n in d}: bad.append(f"{u['file']}: 바뀐 것이 없는데 changes에 있음 {t}.{n}")
            fill = u.get('fill', {}).get(t)   # 새 칸을 더한 뒤 검사를 걸기 전에, 이미 있는 행을 채우는 SQL
            alter = lambda ls: f'ALTER TABLE {t}\n  ' + ',\n  '.join(ls) + ';\n'
            acts.sort(key=lambda x: x[0])
            if fill:
                a, b = [l for o_, l in acts if o_ < 2], [l for o_, l in acts if o_ == 2]
                if not a or not b: bad.append(f"{u['file']}: fill을 쓸 칸이나 검사가 없음 {t}")
                body += [alter(a), f'-- 이미 있는 행\n{fill};\n', alter(b)]
            elif acts: body.append(alter(l for _o, l in acts))
        fk, pre = [], []
        new_here = {t for _f, t in u.get('tables', [])}
        added = {(m[1], c) for b in body for m in [re.match(r'ALTER TABLE (\w+)\n', b)] if m for c in re.findall(r'ADD COLUMN (\w+) ', b)}   # 이 파일이 막 더한 칸은 비어 있다. 아직 없는 칸을 미리 검사하면 멈춘다(1054)
        for n, (c, cols, p, pc) in g.wfk.items():
            if n in fks or c not in here or p not in here: continue
            if c in g.p1 and p in g.p1 and (c, n) not in u.get('changes', []): continue   # changes에 FK 이름을 적은 것만 건다. 1차끼리의 FK 차이는 아래에서 알린다
            if c in now and c not in new_here and any(x.strip() not in now[c].cols and (c, x.strip()) not in added for x in cols.split(',')): continue   # 칸을 뒤 파일이 더한다. FK도 그 파일이 건다
            od = next((x['on_delete'][n] for x in units if n in x.get('on_delete', {})), None)   # 기본은 막음(RESTRICT). 다르게 하는 것만 plan.py에 적는다
            fk.append(f'ALTER TABLE {c} ADD CONSTRAINT {n} FOREIGN KEY ({cols}) REFERENCES {p} ({pc})' + (f' ON DELETE {od}' if od else '') + ';\n')
            if c not in new_here and p in new_here and not any((c, x.strip()) in added for x in cols.split(',')): pre.append((c, cols, p))   # 이미 있는 표의 칸이 이제 막 만드는 빈 표를 가리킨다
        head = (f"-- {u['file']}: {ph}차 테이블 {len(u.get('tables', []))}개" + (f", 앞 테이블 {len({x[0] for x in u.get('changes', [])})}개 고침" if u.get('changes') else '')
                + f"\n-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.\n-- 근거: {u.get('basis', '')}\n\nSET NAMES utf8mb4;\n\n")
        stop = u.get('stop', [])   # [(있으면 멈출 행을 찾는 SELECT, 영어 까닭)]
        if pre or stop:   # DDL은 되돌려지지 않으므로 아무것도 만들기 전에 본다. 값이 하나라도 있으면 FK가 걸리지 않는다(1452)
            head += ('-- 뒤 차수를 기다리던 칸에 값이 들어 있으면 아무것도 만들지 않고 멈춘다\nDROP PROCEDURE IF EXISTS NEXT_FK_PRECHECK;\nDELIMITER $$\nCREATE PROCEDURE NEXT_FK_PRECHECK()\nBEGIN\n'
                     + ''.join(f"  IF EXISTS (SELECT 1 FROM {c} WHERE {' AND '.join(x.strip() + ' IS NOT NULL' for x in cols.split(','))}) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '{c}.{cols} has rows before {p} exists'; END IF;\n" for c, cols, p in pre)
                     + ''.join(f"  IF EXISTS ({q}) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '{w}'; END IF;\n" for q, w in stop)
                     + 'END$$\nDELIMITER ;\nCALL NEXT_FK_PRECHECK();\nDROP PROCEDURE NEXT_FK_PRECHECK;\n\n')
        files.append((u['file'], head + '\n'.join(body) + ('\n-- FK (자식과 부모가 이 파일에서 모두 갖춰진 것)\n' + ''.join(fk) if fk else '')))
        made.update({t: u['file'] for _f, t in u.get('tables', [])})
    # 모두 적용한 뒤에도 남는 차이 = 배정하지 않은 것
    now, fks = state(folder, skip=set(names))
    for f, s in files:
        parse_create(strip_comments(s), now); parse_alter(strip_comments(s), now, f); fks.update({n: (t, c, p, pc) for t, n, c, p, pc in FK_RE.findall(strip_comments(s))})
    for t in g.want:
        if t not in now: bad.append(f'만들지 않은 테이블 {t}'); continue
        for (k, n), ls in diff(now[t], g.want[t]).items(): bad.append(f'배정하지 않은 차이 [{k}] {t}.{n}: {ls[-1][:110]}')
    for n, (c, cols, p, pc) in g.wfk.items():
        if n not in fks and p in now and c in now: bad.append(f'없는 FK {c}.{n} → {p}')
        elif n in fks and fks[n] != (c, cols, p, pc): bad.append(f'다른 FK {n}: {fks[n]} / {(c, cols, p, pc)}')
    wait = sorted(f'{c}.{cols} → {p}' for n, (c, cols, p, pc) in g.wfk.items() if n not in fks and p not in now)
    return files, bad, wait


def write_stub(g):
    for folder, sects in g.missing.items():
        p = os.path.join(HERE, 'next', f'sql_{folder}.py'); cur = g.nside.get(folder, {k: {} for k in ('ROWS', 'COL', 'GEN', 'TABLE')})
        out = [f'# {folder} 2~4차 DDL 대응 파일. ddl/gen_next.py --stub이 키를 더하고, 값은 손으로 적는다. 형식은 ddl/sql_*.py와 같다.']
        for sect in ('ROWS', 'COL', 'GEN'):
            out.append(f'{sect} = {{')
            for k in list(dict.fromkeys([*cur[sect], *sects.get(sect, {})])):
                txt = G.clean(next((g.need[pre][sect][k] for pre in g.need if k in g.need[pre][sect]), '(이 문장이 단일 출처에 없음. 바뀐 문장이면 값을 새 키로 옮기고 지운다)'))
                out += ['    # ' + txt[j:j + 120] for j in range(0, len(txt), 120)] + [f'    {k!r}: {pprint.pformat(cur[sect].get(k), width=200)},']
            out.append('}')
        out.append(f"TABLE = {pprint.pformat(cur['TABLE'], width=200)}")
        open(p, 'w', encoding='utf-8').write('\n'.join(out) + '\n'); print('씀', os.path.relpath(p, ROOT), {s: len(v) for s, v in sects.items()})


if __name__ == '__main__':
    ap = argparse.ArgumentParser(); ap.add_argument('--check', action='store_true'); ap.add_argument('--stub', action='store_true'); ap.add_argument('--out'); ap.add_argument('--rewrite', action='append', default=[])
    ap.add_argument('--plan', default=os.path.join(HERE, 'next', 'plan.py')); ap.add_argument('--migration', default=os.path.join(ROOT, 'db', 'migration'))
    a = ap.parse_args(); ns = {}; exec(open(a.plan, encoding='utf-8').read(), ns); units = ns['UNITS']
    g = Next(units); files, bad, wait = build(g, units, a.migration)
    if a.stub: write_stub(g)
    for folder, sects in g.missing.items():
        for s, ks in sects.items(): bad += [f'옮기지 않은 문장 next/sql_{folder}.py {s} {k}: {G.clean(x)[:100]}' for k, x in ks.items()]
    bad += [f'알 수 없는 칸 표시 {x}' for x in g.unknown if x[:2] not in KNOWN]
    print(f'파일 {len(files)}개, 새 테이블 {sum(len(u.get("tables", [])) for u in units)}개, 문제 {len(bad)}개, 부모를 기다리는 FK {len(wait)}개')
    for x in bad[:60]: print('  ✗', x)
    if len(bad) > 60: print(f'  … {len(bad) - 60}개 더')
    if bad: sys.exit(1)
    if a.out:
        for f, s in files:
            p = os.path.join(a.out, f)
            if os.path.exists(p) and open(p, encoding='utf-8').read() != s and f not in a.rewrite:
                sys.exit(f'{f}: 이미 있는 파일과 내용이 다름. 합친 파일이면 새 번호의 파일로 더하고, 아직 합치지 않은 자기 파일이면 --rewrite {f}')
        for f, s in files: open(os.path.join(a.out, f), 'w', encoding='utf-8').write(s); print('씀', f)
