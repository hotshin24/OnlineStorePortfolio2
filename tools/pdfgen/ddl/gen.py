# 1차 DDL 생성기 (구현 결정 IM-4 A, IM-8 A, IM-10~IM-15): 9개 단일 출처 → Flyway SQL (db/migration/V{n}__{도메인}.sql + 마지막 역방향 FK 파일)
# 자동으로 만드는 것: 컬럼(타입, NULL, 기본값, utf8mb4_bin, COMMENT), PK·AUTO_INCREMENT, 공통 컬럼, 단순 FK(`FK → T`),
#   컬럼 칸의 정형 CHECK(값 목록, Y/N, 범위), 단일 컬럼 UK·IX, 생성 컬럼 식(설명의 백틱 식), 월 RANGE COLUMNS 파티션.
# 문장으로 된 CHECK·인덱스 행과 정형이 아닌 컬럼 표시는 도메인별 대응 파일 ddl/sql_<접두어>.py에서 읽는다(IM-10 A).
#   키는 (테이블, 'ck' | 'ix', 문장 해시 10자)라 정의서 문장이 바뀌면 키가 맞지 않아 멈춘다.
#   DB 제약이 아닌 행(앱 검사, 매일 검증, 설명)은 SQL 주석과 백엔드 구현 목록으로 남긴다(IM-11 A).
# 사용: python3 tools/pdfgen/ddl/gen.py <출력 폴더> [--stub]
#   --stub: 대응 파일에 없는 키를 None으로 더하고(기존 값은 그대로), 정의서에서 사라진 키를 알린다.
import os, re, sys, hashlib, datetime, pprint
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'util'))
from model import load_all, ACTOR_TYPES, LATER, TAIL
from mysql import binary_collation, short_name, COMMENT_COL, COMMENT_TABLE, NAME_OVERRIDE

DDL = os.path.dirname(os.path.abspath(__file__))
# V 파일 이름: 도메인 통합(DG-4 A) 뒤 테이블 접두어를 따른다. 대응 파일 키(sql_CMM.py 등)는 원본 모듈 이름 그대로
FILE_NAME = {'CMM': 'sys_code', 'ADM': 'sys_admin', 'BAT': 'sys_batch', 'SYS': 'sys_system', 'WMS': 'scm_warehouse'}
H = lambda s: hashlib.sha1(s.encode('utf-8')).hexdigest()[:10]
KINDS_DB = ('CK', 'UK', 'IX', 'FK', 'PK')
KINDS_NODB = ('APP', 'BATCH', 'NOTE', 'AUTO')  # AUTO = 다른 행·컬럼 칸에서 이미 만듦


def split_top(s):
    out, depth, tick, buf = [], 0, False, ''
    for ch in s:
        if ch == '`': tick = not tick
        if not tick:
            if ch == '(': depth += 1
            elif ch == ')': depth -= 1
            elif ch == ',' and depth == 0:
                out.append(buf.strip()); buf = ''; continue
        buf += ch
    if buf.strip(): out.append(buf.strip())
    return out


def clean(s):
    s = re.sub(r'\*\*', '', str(s)).replace('`', '').replace('\n', ' ')
    return re.sub(r'\s+', ' ', s).strip()


def comment(ko, en, desc, limit):
    full = f'{ko} | {en} | {clean(desc)}' if desc else f'{ko} | {en}'
    if len(full) > limit:  # MY-13 A: 첫 문장 + (정의서 참조)
        first = re.split(r'(?<=[.)])\s', clean(desc), 1)[0]
        full = f'{ko} | {en} | {first} (정의서 참조)'
        if len(full) > limit: full = full[:limit - 10] + ' (정의서 참조)'
    return "'" + full.replace('\\', '\\\\').replace("'", "''") + "'"


LONG = []
def nm(full, tn):
    # 정의서에 이름이 없는 자동 제약 이름: MY-6 A 약어로 줄이고, 그래도 넘으면 앞부분 + 해시 6자 (정의서에 없는 이름이라 약어 사전은 고치지 않는다)
    try: s = short_name(full, tn)
    except AssertionError:
        s = full[:57] + '_' + H(full)[:6]; LONG.append((full, s))
    return NAME_OVERRIDE.get(s, s)  # 명명규칙 승인 이름 (util/mysql.py)


def q(v): return "'" + v.replace("'", "''") + "'"


RANGE = {'>= 0': '{c} >= 0', '>= 1': '{c} >= 1', '> 0': '{c} > 0', '1 이상': '{c} >= 1', '0 이상': '{c} >= 0',
         '0~100': '{c} BETWEEN 0 AND 100', '0~99': '{c} BETWEEN 0 AND 99', '1~99': '{c} BETWEEN 1 AND 99',
         '1~999': '{c} BETWEEN 1 AND 999', '100~230': '{c} BETWEEN 100 AND 230', '0~1': '{c} BETWEEN 0 AND 1',
         '−128~128': '{c} BETWEEN -128 AND 128', '> 0, 10원 단위': '{c} > 0 AND MOD({c}, 10) = 0',
         '>= 0, 10원 단위': '{c} >= 0 AND MOD({c}, 10) = 0', 'YYYYMM': "{c} REGEXP '^[0-9]{{4}}(0[1-9]|1[0-2])$'",
         '숫자 5자리': "{c} REGEXP '^[0-9]{{5}}$'", 'PC/MOBILE_WEB/APP': "{c} IN ('PC', 'MOBILE_WEB', 'APP')"}


def gen_expr(c):
    d = str(c[7])
    m = re.search(r'`GENERATED ALWAYS AS \((.*?)\) (VIRTUAL|STORED)`', d, re.S)
    if m: return m.group(1)
    m = re.match(r'\s*`([^`]+)`', d) or re.search(r'식: `([^`]+)`', d)
    return m.group(1) if m else None


class Gen:
    def __init__(self):
        self.doms = load_all()
        self.tables = {t['t']: t for _, _, _, ts in self.doms for t in ts}
        self.order = {t['t']: i for i, (_, _, _, ts) in enumerate(self.doms) for t in ts}
        self.side = {}
        pres = [pre for pre, _, _, _ in self.doms]
        pres += sorted({t['dom'] for t in self.tables.values()} - set(pres))  # EXTRA의 따로 대응 파일 (클레임 CLM, 2026-12-20)
        for pre in pres:
            p = os.path.join(DDL, f'sql_{pre}.py')
            ns = {}
            if os.path.exists(p): exec(open(p, encoding='utf-8').read(), ns)
            self.side[pre] = {k: ns.get(k, {}) for k in ('ROWS', 'COL', 'GEN', 'TABLE')}
        self.need = {pre: {'ROWS': {}, 'COL': {}, 'GEN': {}} for pre in pres}
        self.todo, self.unknown, self.nodb, self.later, self.p2fk = [], [], [], [], []

    def look(self, pre, sect, key, text):
        self.need[pre][sect][key] = text
        v = self.side[pre][sect].get(key)
        if v is None: self.todo.append((pre, sect, key, text))
        return v

    def pkcols(self, t):
        r = []
        for c in t['biz']:
            for x in split_top(str(c[6])):
                if x == 'PK' or x.startswith('PK (') or re.fullmatch(r'PK\d', x):
                    m = re.search(r'(\d+)번째', x) or re.fullmatch(r'PK(\d)', x); r.append((int(m.group(1)) if m else 0, c[0]))
        out = [n for _, n in sorted(r, key=lambda x: x[0])]  # 번호 없는 PK 컬럼은 정의서 순서 (통계 (SALES_DT, SALES_CHANNEL_CD), IM-213 A 때 이름순 정렬을 고침)
        first = t['biz'][0][0]  # 대리 PK + 파티션 키 복합 PK는 AUTO_INCREMENT 대리 PK가 앞 (MySQL 1075, 시스템 접속 기록 IM-118 A)
        if 'AUTO_INCREMENT' in str(t.get('pk', '')) and len(out) > 1 and first in out and all(k == 0 for k, _ in r):
            out = [first] + [n for n in out if n != first]
        return out

    def table(self, t):
        pre, tn = t['dom'], t['t']
        codes = {}
        for k, v in (t.get('_codes') or getattr(next(m for p, _, m, _ in self.doms if p == pre), 'CODES', {}) or {}).items():  # 다른 단일 출처에서 붙인 테이블은 그 모듈 CODES (IM-213 A)
            for kk in k.split(' / '): codes.setdefault(kk.strip(), v)
        idxtxt = ' '.join(str(x) for x in (t.get('idx') or []))
        in_idx = lambda n: re.search(r'(?<![A-Z0-9_])' + n + r'(?![A-Z0-9_])', idxtxt)
        lines, cks, keys, fks, notes = [], [], [], [], []
        pk = self.pkcols(t)
        auto_inc = len(pk) >= 1 and 'AUTO_INCREMENT' in str(t.get('pk', '')) and 'FK' not in str(t['biz'][0][6]) \
            and t['biz'][0][0] == pk[0] and t['biz'][0][3] == 'BIGINT'
        allc = [(c, 'b') for c in t['biz']] + [(c, 's') for c in t['sys']]
        for c, kind in allc:
            name, ko, en, typ, null, dflt, cons, desc = c[:8]
            parts = split_top(str(cons))
            col = f'  {name} {typ}'
            if binary_collation(name, typ, tn): col += ' CHARACTER SET utf8mb4 COLLATE utf8mb4_bin'
            g = next((p for p in parts if p.startswith('생성 컬럼')), None)
            if g:
                # 대응 파일 GEN에 키가 있으면 그 식이 먼저다(설명의 식에 따옴표 없는 코드 값이 든 경우, 재고 RUN_OUTCOME_CD)
                ex = None if (tn, name) in self.side[pre]['GEN'] else gen_expr(c)
                if ex is None: ex = self.look(pre, 'GEN', (tn, name), str(desc)[:300])
                col += f" GENERATED ALWAYS AS ({ex or 'NULL /* TODO */'}) {'STORED' if 'STORED' in g else 'VIRTUAL'}"
                col += ' NOT NULL' if null == 'N' else ''
            else:
                col += ' NOT NULL' if null == 'N' else ' NULL'
                if dflt: col += f' DEFAULT {dflt}'
                if auto_inc and name == pk[0]: col += ' AUTO_INCREMENT'
            col += ' COMMENT ' + comment(ko, en, desc, COMMENT_COL)
            lines.append(col)
            for p in parts:
                if p in ('PK', '') or p.startswith(('PK (', '생성 컬럼', 'CK (테이블 수준)', 'FK 없음', '복합 FK', '복합 UK', '파티션 키', 'WMS 정의서', '창고 정의서', '함수 UK', '값 참조')): continue
                if re.fullmatch(r'UK\d+|PK\d|UK \(.*\)|IX \(함수 인덱스\)|FK 예정 .*|FK → `\w+` \(복합 \d\)', p, re.S): continue  # 인덱스·제약 행이 만든다
                if p in ('UK', 'IX') and in_idx(name): continue  # 인덱스 행이 이 컬럼을 다루면 그 행의 대응을 쓴다
                if p == 'UK': keys.append(('UK', nm(f'UK_{tn}_{name}', tn), name)); continue
                if re.fullmatch(r'IX \((FK[^)]*|FK 없음[^)]*)\)', p) and in_idx(name): continue
                if p == 'IX' or re.fullmatch(r'IX \((FK[^)]*|FK 없음[^)]*)\)', p): keys.append(('IX', nm(f'IX_{tn}_{name}', tn), name)); continue
                m = re.fullmatch(r'FK → `(\w+)`(?: \((?:후보[^()]*|PK 이름[^()]*|관리자[^()]*|자기 참조)\))?', p)
                if m: fks.append((nm(f'FK_{tn}_{name}', tn), name, m.group(1), None, None)); continue
                if p.startswith('FK →') and '복합 FK' in p: continue
                m = re.fullmatch(r'FK → `(\w+)` \(`(\w+)`\)', p)
                if m: fks.append((nm(f'FK_{tn}_{name}', tn), name, m.group(1), m.group(2), None)); continue
                if p == 'CK':
                    v = self.look(pre, 'COL', (tn, name, p), str(desc)[:300])
                    if v: self.apply(v, tn, cks, keys, fks, notes)
                    continue
                m = re.fullmatch(r'CK \((.+)\)', p, re.S)
                if m:
                    k = m.group(1); ck = nm(f'CK_{tn}_{name}', tn)
                    if k == 'Y/N': cks.append((ck, f"{name} IN ('Y', 'N')"))
                    elif k == '행위자 유형 6개': cks.append((ck, f"{name} IN ({', '.join(q(x) for x in ACTOR_TYPES)})"))
                    elif k == '값 목록' and name in codes:
                        cks.append((ck, f"{name} IN ({', '.join(q(v[0]) for v in codes[name])})"))
                    elif k in RANGE: cks.append((ck, RANGE[k].format(c=name)))
                    else:
                        v = self.look(pre, 'COL', (tn, name, p), str(desc)[:300])
                        if v: self.apply(v, tn, cks, keys, fks, notes)
                    continue
                self.unknown.append((tn, name, p))
        if pk: lines.append(f"  CONSTRAINT {short_name('PK_' + tn, tn) if len('PK_' + tn) > 64 else 'PK_' + tn} PRIMARY KEY ({', '.join(pk)})")
        for kind, rows in (('ck', t.get('check') or []), ('ix', t.get('idx') or [])):
            for r in rows:
                v = self.look(pre, 'ROWS', (tn, kind, H(str(r))), str(r))
                if v: self.apply(v, tn, cks, keys, fks, notes)
        # 같은 이름·같은 컬럼의 인덱스는 한 번만
        seen, ks = set(), []
        for k in keys:
            sig = (k[0] == 'IX', re.sub(r'\s', '', k[2]))
            if k[1] in seen or sig in seen or (('IX' == k[0]) and (False, sig[1]) in seen): continue
            seen |= {k[1], sig}; ks.append(k)
        merged = {}
        for ck, ex in cks: merged[ck] = f'({merged[ck]}) AND ({ex})' if ck in merged and merged[ck] != ex else ex  # 같은 이름은 AND로 합침
        for ck, ex in merged.items(): lines.append(f'  CONSTRAINT {ck} CHECK ({ex})')
        # MySQL 8.4: 함수 인덱스 CASE 결과가 DEFAULT CURRENT_TIMESTAMP 시각 컬럼이면 INSERT에서 그 컬럼을 빼면 오류 3751.
        # 그 컬럼을 `+ INTERVAL 0 SECOND`로 감싼다. 조회도 같은 식을 써야 인덱스를 탄다 (구현 결정 IM-15 A).
        tsdef = [c[0] for c, _ in allc if str(c[5]).startswith('CURRENT_TIMESTAMP')]
        for i, (kind, n, colsx) in enumerate(ks):
            if 'CASE' not in colsx: continue
            nx = colsx
            for cn in tsdef: nx = re.sub(r'\b(THEN|ELSE)\s+' + cn + r'\b(?!\s*\+)', r'\1 ' + cn + ' + INTERVAL 0 SECOND', nx)
            if nx != colsx:
                ks[i] = (kind, n, nx)
                notes.append(('APP', f'{n}: 시각 컬럼을 + INTERVAL 0 SECOND로 감쌈(MySQL 8.4 기본값 INSERT 오류 3751 회피). 조회도 같은 식을 써야 인덱스를 탐 (IM-15 A)'))
        for kind, n, colsx in ks:
            body = colsx if colsx.startswith('(') and kind != 'IX' and kind != 'UK' else colsx
            lines.append(f"  {'UNIQUE KEY' if kind == 'UK' else 'KEY'} {n} ({body})")
        opts = f"ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci"
        to = self.side[pre]['TABLE'].get(tn, {})
        if to.get('auto_increment'): opts += f" AUTO_INCREMENT={to['auto_increment']}"
        opts += ' COMMENT=' + comment(t['ko'], t['en'], t.get('desc', ''), COMMENT_TABLE)
        part = self.partition(t)
        sql = f'CREATE TABLE {tn} (\n' + ',\n'.join(lines) + f'\n) {opts}' + (f'\n{part}' if part else '') + ';\n'
        n_cols = len(allc)
        assert n_cols == len(t['biz']) + len(t['sys'])
        for kind, txt in notes: self.nodb.append((pre, tn, kind, txt))
        if notes: sql += ''.join(f'-- [{kind}] {clean(txt)[:400]}\n' for kind, txt in notes)
        return sql, fks, n_cols

    def apply(self, v, tn, cks, keys, fks, notes):
        for x in v:
            k = x[0]
            if k == 'CK': cks.append((x[1], x[2]))
            elif k in ('UK', 'IX'): keys.append((k, x[1], x[2]))
            elif k == 'FK': fks.append((x[1], x[2], x[3], x[4], x[5] if len(x) > 5 else None))
            elif k in KINDS_NODB:
                if k != 'AUTO': notes.append((k, x[1]))
            else: raise ValueError((tn, x))

    def partition(self, t):
        pt = str(t.get('part', ''))
        if pt.startswith('없음') or not pt.strip() or 'RANGE COLUMNS' not in pt: return ''
        key = re.search(r'`([A-Z][A-Z0-9_]+)`', pt.split('RANGE COLUMNS', 1)[1]) or re.search(r'`([A-Z][A-Z0-9_]+_(?:AT|DT))`', pt)
        key = key.group(1)
        if key not in self.pkcols(t):  # 시스템 정의서는 키를 RANGE COLUMNS 앞에 적음 (`ACCESSED_AT` 월 `RANGE COLUMNS` 파티션)
            key = next((k for k in re.findall(r'`([A-Z][A-Z0-9_]+)`', pt) if k in self.pkcols(t)), key)
        assert key in self.pkcols(t), (t['t'], '파티션 키가 PK에 없음', key)
        today = datetime.date.today().replace(day=1)
        ps = []
        for i in range(0, 5):  # 이번 달부터 3개월 앞까지 + 다음 달 경계 (C-237 A: Event Scheduler가 이후를 더함)
            y, mth = divmod(today.month - 1 + i, 12); d = datetime.date(today.year + y, mth + 1, 1)
            y2, m2 = divmod(d.month, 12); nxt = datetime.date(d.year + y2, m2 + 1, 1)
            ps.append(f"  PARTITION p{d:%Y%m} VALUES LESS THAN ('{nxt:%Y-%m-%d}')")
        ps.append('  PARTITION pmax VALUES LESS THAN (MAXVALUE)')
        return f'PARTITION BY RANGE COLUMNS ({key}) (\n' + ',\n'.join(ps) + '\n)'

    def fk_sql(self, tn, f):
        name, cols, ref, refcols, extra = f
        if refcols is None:
            rt = self.tables.get(ref)
            refcols = ', '.join(self.pkcols(rt)) if rt else '?'
        return f'ALTER TABLE {tn} ADD CONSTRAINT {name} FOREIGN KEY ({cols}) REFERENCES {ref} ({refcols});\n'

    def run(self, out, stub=False):
        os.makedirs(out, exist_ok=True)
        files, cross, counts = [], [], {}
        tails, tail_name = [], {p: f for p, _d, f in TAIL}
        for i, (pre, folder, m, ts) in enumerate(self.doms, 1):
            body, fkl = [], []
            for t in ts:
                sql, fks, n = self.table(t); counts[t['t']] = n
                body.append(sql)
                for f in fks:
                    ref = f[2]
                    # 도메인 통합(DG-4 A) 뒤 관리자·공통코드도 SYS_ 이름이라, 이번에 만드는 테이블이 아닌 SYS_ 부모만 나중 파일로 (IM-8 A)
                    if ref not in self.tables:
                        (self.later if ref.startswith(LATER) else self.p2fk).append((t['t'], f)); continue
                    (fkl if self.order[ref] <= self.order[t['t']] else cross).append(self.fk_sql(t['t'], f))
            if pre in tail_name:  # 기존 V 파일 뒤에 따로 두는 도메인 (AI)
                fname = tail_name[pre]
                tails.append((fname, f'-- {fname}: {pre} 테이블 {len(ts)}개 (tools/pdfgen/ddl/gen.py가 {folder} 단일 출처에서 생성, 손으로 고치지 않는다)\n'
                              f'-- 근거: {m.DDL_BASIS}\n\n' + '\n'.join(body) + '\n-- FK\n' + ''.join(fkl)))
                continue
            fname = f'V{i}__{FILE_NAME.get(pre, pre.lower())}.sql'
            head = (f'-- {fname}: {pre} 1차 테이블 {len(ts)}개 (tools/pdfgen/ddl/gen.py가 {folder} 단일 출처에서 생성, 손으로 고치지 않는다)\n'
                    f'-- 구현 결정 IM-4 A·IM-8 A·IM-10~IM-15. 정식 배포 전까지 다시 생성해 덮어쓴다.\n\n')
            files.append((fname, head + '\n'.join(body) + ('\n-- FK (같은 도메인·앞 도메인 부모)\n' + ''.join(fkl) if fkl else '')))
        n = len(files) + 1
        tail = f'-- V{n}__cross_fk.sql: 뒤 도메인을 가리키는 FK (IM-4 A)\n\n' + ''.join(cross)
        tail += '\n-- SYS 설계 뒤 별도 파일로 걸 FK (IM-8 A, IM-12 A)\n' + ''.join(f'-- {tn}.{f[1]} → {f[2]}\n' for tn, f in self.later)
        tail += '\n-- 부모가 1차 범위 밖(2차·미설계 도메인)이라 FK 제약을 걸지 않는 컬럼 (1차-6 A)\n' + ''.join(f'-- {tn}.{f[1]} → {f[2]}\n' for tn, f in self.p2fk)
        files.append((f'V{n}__cross_fk.sql', tail)); files += tails
        for name, s in files: open(os.path.join(out, name), 'w', encoding='utf-8').write(s)
        if stub: self.write_stub()
        return files, counts

    def write_stub(self):
        for pre in self.need:
            p = os.path.join(DDL, f'sql_{pre}.py'); cur = self.side[pre]
            out = [f'# {pre} DDL 대응 파일 (구현 결정 IM-10 A, IM-11 A). ddl/gen.py --stub이 키를 더하고, 값은 손으로 적는다.',
                   "# 값: [('CK', 이름, 식) | ('UK'|'IX', 이름, '컬럼, 컬럼' 또는 '(식)') | ('FK', 이름, '컬럼', 부모 테이블, '부모 컬럼')",
                   "#      | ('APP'|'BATCH'|'NOTE', 설명) | ('AUTO', 설명)] 의 목록. None = 아직 안 옮김. APP 앱 검사, BATCH 매일 검증, NOTE 설명, AUTO 다른 칸에서 만듦.",
                   '# 키 해시는 정의서 문장 sha1 앞 10자라, 문장이 바뀌면 새 키가 생기고 옛 키는 --stub 출력에 "사라진 키"로 나온다.']
            for sect in ('ROWS', 'COL', 'GEN'):
                out.append(f'{sect} = {{')
                keys = list(self.need[pre][sect])
                for k in keys:
                    txt = clean(self.need[pre][sect][k])
                    for j in range(0, len(txt), 120): out.append('    # ' + txt[j:j + 120])
                    out.append(f'    {k!r}: {pprint.pformat(cur[sect].get(k), width=200)},')
                gone = [k for k in cur[sect] if k not in self.need[pre][sect]]
                for k in gone:
                    out.append(f'    # 사라진 키 (정의서 문장이 바뀜, 값을 새 키로 옮긴 뒤 지운다)')
                    out.append(f'    {k!r}: {pprint.pformat(cur[sect][k], width=200)},')
                    print(f'[사라진 키] {pre} {sect} {k}')
                out.append('}')
            out.append(f"TABLE = {pprint.pformat(cur['TABLE'], width=200)}")
            open(p, 'w', encoding='utf-8').write('\n'.join(out) + '\n')


if __name__ == '__main__':
    g = Gen()
    files, counts = g.run(sys.argv[1], '--stub' in sys.argv)
    from collections import Counter
    print('파일', [f for f, _ in files])
    print('테이블', len(counts), '컬럼', sum(counts.values()))
    print('아직 안 옮긴 대응 항목', len(g.todo), dict(Counter((p, s) for p, s, _, _ in g.todo)))
    print('알 수 없는 컬럼 표시', len(g.unknown)); [print('  ', x) for x in g.unknown[:40]]
    print('긴 자동 이름(해시로 줄임)', len(LONG))
    print('SYS 나중 FK', len(g.later), '1차 밖 부모 FK', len(g.p2fk))
