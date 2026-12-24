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

RANGE = {'2': (50, 89), '3': (90, 129), '4': (130, 169)}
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
            for folder, name in u['tables']:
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
        for name, t in self.tables.items():
            if t['dom'].startswith('next:'): self.side[t['dom']]['TABLE'] = self.nside.get(self.folder[name], {}).get('TABLE', {})
            sql, fks, _ = self.table(t); self.sql[name] = sql
            parse_create(strip_comments(sql), self.want)
            for f in fks:
                nmx, cols, ref, refcols, _x = f
                if ref in self.tables: self.wfk[nmx] = (name, cols, ref, refcols or ', '.join(self.pkcols(self.tables[ref])))
                else: self.wfk[nmx] = (name, cols, ref, None)   # 부모가 아직 plan에 없음


def diff(now, want):
    """{(종류, 이름): ALTER 동작 줄 목록}. 종류 col, col설명, ck, key, 설명, 막음"""
    out = {}
    cut = lambda l: re.sub(r" COMMENT '(?:[^'\\]|''|\\.)*'$", '', l)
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
            elif a[n] != l: out[kind, n] = [f'{drop} {n}', f'ADD {l}']
    if now.pk != want.pk: out['막음', 'PRIMARY KEY'] = ['PK가 다름']
    if now.comment != want.comment: out['설명', '(테이블 설명)'] = [f"COMMENT='{want.comment}'"]
    return out


def build(g, units, folder):
    """파일마다 SQL을 만든다 → [(파일 이름, SQL)], 문제 목록"""
    bad, files = [], []
    names = [u['file'] for u in units]
    now, fks = state(folder, skip=set(names))
    nums = [vno(n) for n in names]
    if nums != sorted(set(nums)): bad.append('plan.py의 번호가 순서대로가 아니거나 겹침')
    # 손으로 쓴 파일이 뒤 번호에 있으면 모양이 어긋날 수 있어, 파일마다 그 앞까지의 모양에서 다시 시작한다
    g.desired(); used = set()
    phase = {n: '1' for n in g.p1}
    made = {}
    for u in units:
        no = vno(u['file']); ph = next((p for p, (a, b) in RANGE.items() if a <= no <= b), None)
        if ph is None: bad.append(f"{u['file']}: 번호가 2~4차 범위(V50~V169) 밖")
        if not str(u.get('basis', '')).strip(): bad.append(f"{u['file']}: 승인한 결정 번호(basis)가 없음")
        now, fks = state(folder, upto=no, skip=set(names))
        for f, s in files: parse_create(strip_comments(s), now); parse_alter(strip_comments(s), now, f); fks.update({n: (t, c, p, pc) for t, n, c, p, pc in FK_RE.findall(strip_comments(s))})
        body = []
        for _f, t in u['tables']:
            if t in now: bad.append(f"{u['file']}: 이미 만든 테이블 {t}"); continue
            body.append(g.sql[t])
        here = set(now) | {t for _f, t in u['tables']}
        for t in dict.fromkeys(x[0] for x in u.get('changes', [])):
            if t not in now: bad.append(f"{u['file']}: 고칠 테이블이 앞 파일에 없음 {t}"); continue
            pick = {n for tt, n in u['changes'] if tt == t}; d = diff(now[t], g.want[t]); acts = []
            for (k, n), ls in d.items():
                if '*' not in pick and n not in pick: continue
                used.add((t, n))
                if k == '막음': bad.append(f"{u['file']}: {t}.{n}: {ls[0]}"); continue
                acts += [(0 if l.startswith('DROP') else 1 if 'COLUMN' in l else 2, l) for l in ls]
            for n in pick - {'*'} - {n for _k, n in d}: bad.append(f"{u['file']}: 바뀐 것이 없는데 changes에 있음 {t}.{n}")
            if acts: body.append(f'ALTER TABLE {t}\n  ' + ',\n  '.join(l for _o, l in sorted(acts, key=lambda x: x[0])) + ';\n')
        fk = []
        for n, (c, cols, p, pc) in g.wfk.items():
            if n in fks or c not in here or p not in here: continue
            if c in g.p1 and p in g.p1: continue   # 1차끼리의 FK 차이는 아래에서 알린다
            fk.append(f'ALTER TABLE {c} ADD CONSTRAINT {n} FOREIGN KEY ({cols}) REFERENCES {p} ({pc});\n')
        head = (f"-- {u['file']}: {ph}차 테이블 {len(u['tables'])}개" + (f", 앞 테이블 {len({x[0] for x in u.get('changes', [])})}개 고침" if u.get('changes') else '')
                + f"\n-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.\n-- 근거: {u.get('basis', '')}\n\nSET NAMES utf8mb4;\n\n")
        files.append((u['file'], head + '\n'.join(body) + ('\n-- FK (자식과 부모가 이 파일에서 모두 갖춰진 것)\n' + ''.join(fk) if fk else '')))
        made.update({t: u['file'] for _f, t in u['tables']})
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
    print(f'파일 {len(files)}개, 새 테이블 {sum(len(u["tables"]) for u in units)}개, 문제 {len(bad)}개, 부모를 기다리는 FK {len(wait)}개')
    for x in bad[:60]: print('  ✗', x)
    if len(bad) > 60: print(f'  … {len(bad) - 60}개 더')
    if bad: sys.exit(1)
    if a.out:
        for f, s in files:
            p = os.path.join(a.out, f)
            if os.path.exists(p) and open(p, encoding='utf-8').read() != s and f not in a.rewrite:
                sys.exit(f'{f}: 이미 있는 파일과 내용이 다름. 합친 파일이면 새 번호의 파일로 더하고, 아직 합치지 않은 자기 파일이면 --rewrite {f}')
        for f, s in files: open(os.path.join(a.out, f), 'w', encoding='utf-8').write(s); print('씀', f)
