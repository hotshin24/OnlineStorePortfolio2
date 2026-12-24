# 1차 정의서·ERD ↔ 실제 DDL(db/migration) 대조. DB와 PDF 출력 없이 파일만 읽는다.
#   ① 설계 원본(각 data.py + sql_*.py)으로 다시 만든 DDL = 저장소 V 파일
#   ② 정의서 엑셀(검토용, 1차) = V 파일: 테이블, 칸의 이름·순서·타입·대소문자 구분(BIN)·NULL·기본값·논리명·설명, PK·UK·FK
#   ③ 정의서의 CHECK·인덱스 문장 = 설계 원본의 문장 (①이 그 문장과 SQL을 잇는다), 문장에 적힌 UK·IX 이름이 V 파일에 있음
#   ④ ERD(mmd, drawio)의 테이블 이름·논리명·FK 선 = V 파일
#   ⑤ 정의서가 인용한 결정 번호가 docs/개발기록/결정연결.tsv에 있음
#   ⑥ --pdf를 주면 정의서 PDF의 글자를 읽어(만들지 않음) 엑셀의 칸 이름과 낱말이 있는지
# V 파일에 없는 테이블(2~4차)은 견줄 DDL이 없다고 따로 센다.
# 사용: python3 tools/pdfgen/ddl/doc_check.py [--ref HEAD] [--out 결과.tsv] [--pdf]     다른 것이 있으면 종료 코드 1
import argparse, html, io, os, re, subprocess, sys, tempfile, unicodedata, zipfile
from collections import Counter, defaultdict
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.abspath(os.path.join(HERE, '..', '..', '..'))
sys.path.insert(0, HERE)
nfc = lambda s: unicodedata.normalize('NFC', s)
COMMON = {'CREATED_BY_TYPE_CD', 'CREATED_BY', 'CREATED_AT', 'UPDATED_BY_TYPE_CD', 'UPDATED_BY', 'UPDATED_AT', 'DELETED_BY_TYPE_CD', 'DELETED_BY', 'DELETED_AT',
          'PII_RETENTION_REASON_CD', 'PII_RETENTION_BASE_DT', 'PII_RETENTION_END_DT', 'PII_PURGED_AT'}
squash = lambda s: re.sub(r'\s+', '', re.sub(r'<br\s*/?>|\*\*|`|</?[a-z]+>', '', html.unescape(s or '')))
# 정의서에만 붙는 표시: '값 목록은 아래 행', 'n차부터 사용'. DDL에만 붙는 표시: '[확정 날짜]'
plain = lambda s: squash(re.sub(r'값 목록은 아래 행[^.]*\.?|\([1-4]차부터 사용[^)]*\)|\[확정[^\]]*\]', '', s or '').replace('\\\\', '\\')).rstrip('.')
DDL_FILE = re.compile(r'db/migration/V\d+__.*\.sql$')


class Repo:
    def __init__(self, ref):
        self.ref = ref
        out = subprocess.run(['git', 'ls-tree', '-r', '--name-only', '-z', ref], cwd=ROOT, capture_output=True, check=True).stdout.decode()
        self.paths = {nfc(p): p for p in out.split('\0') if p}

    def read(self, path):
        return subprocess.run(['git', 'cat-file', 'blob', f'{self.ref}:{self.paths[path]}'], cwd=ROOT, capture_output=True, check=True).stdout


def parse_ddl(sqls):
    T, order = {}, []
    for s in sqls:
        cur = None
        for ln in s.split('\n'):
            m = re.match(r'CREATE TABLE (\w+) \(', ln)
            if m:
                cur = T[m.group(1)] = dict(cols=[], pk=[], uk={}, ix={}, ck={}, fk={}, comment=''); order.append(m.group(1)); continue
            m = re.match(r'(-- )?ALTER TABLE (\w+) ADD CONSTRAINT (\w+) FOREIGN KEY \(([^)]*)\) REFERENCES (\w+)', ln)
            if m and not m.group(1) and m.group(2) in T:
                T[m.group(2)]['fk'][m.group(3)] = ([c.strip() for c in m.group(4).split(',')], m.group(5)); continue
            if cur is None: continue
            m = re.match(r"\) ENGINE.*?COMMENT='((?:[^']|'')*)'", ln)
            if m: cur['comment'] = m.group(1).replace("''", "'"); cur = None; continue
            if re.match(r'\)', ln): cur = None; continue
            m = re.match(r'\s+CONSTRAINT \w+ PRIMARY KEY \(([^)]*)\)', ln)
            if m: cur['pk'] = [c.strip() for c in m.group(1).split(',')]; continue
            m = re.match(r'\s+CONSTRAINT (\w+) CHECK (.*?),?$', ln)
            if m: cur['ck'][m.group(1)] = m.group(2); continue
            m = re.match(r'\s+CONSTRAINT (\w+) FOREIGN KEY \(([^)]*)\) REFERENCES (\w+)', ln)
            if m: cur['fk'][m.group(1)] = ([c.strip() for c in m.group(2).split(',')], m.group(3)); continue
            m = re.match(r'\s+(UNIQUE KEY|KEY) (\w+) \((.*)\),?$', ln)
            if m: cur['uk' if m.group(1) == 'UNIQUE KEY' else 'ix'][m.group(2)] = m.group(3); continue
            m = re.match(r"  ([A-Z][A-Z0-9_]*) ([A-Z]+(?:\([\d, ]+\))?)(.*?)(?: COMMENT '((?:[^']|'')*)')?,?$", ln)
            if m:
                rest = m.group(3); d = re.search(r" DEFAULT ('(?:[^']|'')*'|\S+)", rest)
                cur['cols'].append(dict(n=m.group(1), type=m.group(2).replace(' ', ''), bin='utf8mb4_bin' in rest, gen='GENERATED ALWAYS' in rest,
                                        null='N' if re.search(r'(?<!IS )NOT NULL', rest) else 'Y', dflt=d.group(1).strip("'") if d else '',
                                        comment=(m.group(4) or '').replace("''", "'")))
    return T, order


def sheets(blob):
    z = zipfile.ZipFile(io.BytesIO(blob))
    names = [html.unescape(n) for n in re.findall(r'<sheet name="([^"]*)"', z.read('xl/workbook.xml').decode())]
    for i, n in enumerate(names, 1):
        rows = []
        for r in re.findall(r'<row .*?</row>', z.read(f'xl/worksheets/sheet{i}.xml').decode(), re.S):
            d = {}
            for ref, body in re.findall(r'<c r="([A-Z]+)\d+"[^>]*?(?:/>|>(.*?)</c>)', r, re.S):
                d[ref] = html.unescape(re.sub(r'<[^>]+>', '', body))
            rows.append(d)
        yield n, rows


def doc_tables(blob):
    """정의서 엑셀 → {테이블: dict(logical, cols, xrows)}. 첫 줄 'n. 이름', 머리 줄은 'No'로 시작"""
    out = {}
    for name, rows in sheets(blob):
        m = re.match(r'\d+\. ?([A-Z][A-Z0-9_]+)', (rows[0].get('A') or '') if rows else '')
        if not m: continue
        t = dict(logical='', cols=[], x=[]); head = None
        for r in rows[1:]:
            a = r.get('A', '')
            if a == '논리명' and not head: t['logical'] = next((v for k, v in sorted(r.items()) if k != 'A' and v), '')
            if a == 'No' and '물리명' in r.values(): head = {v: k for k, v in r.items() if v}; continue
            if head and re.fullmatch(r'\d+-\d+', a):
                g = lambda h: (r.get(head[h], '') if h in head else '')
                if re.fullmatch(r'[A-Z][A-Z0-9_]*', g('물리명').strip()): t['cols'].append({h: g(h) for h in head} | {'has_desc': '설명' in head})
            m2 = re.fullmatch(r'\d+-X\d+', a)
            if m2: t['x'].append(r.get('B', ''))
        out[m.group(1)] = t
    return out


def pdf_words(repo, p, dt, T, tool, doc, add, stat):
    pdf = p[:-5] + '.pdf'
    if pdf not in repo.paths: add(doc, '짝이 되는 PDF 없음', '', '', pdf, ''); return
    d = os.path.dirname(tool); a, b = os.path.join(d, 'a.pdf'), os.path.join(d, 'a.txt')
    open(a, 'wb').write(repo.read(pdf)); subprocess.run([tool, a, b], check=True, capture_output=True)
    flat = nfc(re.sub(r'\s+', '', open(b, encoding='utf-8').read()))
    for tn, t in dt.items():
        for c in t['cols'] if tn in T else []:
            if c['물리명'] not in flat: add(doc, 'PDF에 없는 칸 이름', tn, c['물리명'], '', '')
            for w in re.findall(r'[가-힣A-Za-z0-9_]{2,}', nfc(re.sub(r'<[^>]+>|\*\*|`', '', (c.get('논리명') or '') + ' ' + (c.get('설명') or '')))):
                stat[doc]['_PDF에서 찾은 낱말' if w in flat else '_줄이 바뀌며 끊긴 낱말'] += 1


def main():
    ap = argparse.ArgumentParser(); ap.add_argument('--ref', default='HEAD'); ap.add_argument('--out'); ap.add_argument('--pdf', action='store_true'); A = ap.parse_args()
    repo = Repo(A.ref); diffs, stat = [], defaultdict(Counter)
    def add(doc, kind, table, col, doc_v, ddl_v): diffs.append((doc, kind, table, col, str(doc_v)[:300], str(ddl_v)[:300])); stat[doc][kind] += 1
    vs = sorted((p for p in repo.paths if DDL_FILE.match(p)), key=lambda p: int(re.search(r'V(\d+)', p).group(1)))
    text = {os.path.basename(p): repo.read(p).decode() for p in vs}
    T, order = parse_ddl(text.values())
    print(f'V 파일 {len(vs)}개, 테이블 {len(T)}개, 칸 {sum(len(t["cols"]) for t in T.values())}개, FK {sum(len(t["fk"]) for t in T.values())}개')

    # ① 설계 원본 → DDL (작업 폴더의 설계 원본을 쓴다)
    from gen import Gen, clean
    g = Gen(); src_rows = defaultdict(list)
    with tempfile.TemporaryDirectory() as d:
        files, _ = g.run(d)
        for f in sorted(os.listdir(d)):
            made = open(os.path.join(d, f), encoding='utf-8').read()
            if text.get(f) != made: add('설계 원본', 'V 파일과 다름', f, '', '생성기 출력', '저장소 파일' if f in text else '저장소에 없음')
            stat['설계 원본']['_같은지 본 파일'] += 1
    for pre in g.need:
        for k, s in g.need[pre]['ROWS'].items():
            src_rows[k[0]].append(squash(clean(s)))
            if g.side[pre].get(('x',)) is None and k not in g.side[pre]['ROWS']: add('설계 원본', 'SQL로 옮기지 않은 문장', k[0], k[1], clean(s), '')
            elif g.side[pre]['ROWS'].get(k) is None: add('설계 원본', 'SQL로 옮기지 않은 문장', k[0], k[1], clean(s), '')

    # ②③ 정의서 엑셀
    seen_full, later, cited = set(), Counter(), {}
    link = next((p for p in repo.paths if p.endswith('개발기록/결정연결.tsv')), None)
    ids = {l.split('\t')[0] for l in repo.read(link).decode().split('\n')} if link else set()
    tool = None
    if A.pdf:
        tool = os.path.join(tempfile.mkdtemp(), 'pdf2txt'); subprocess.run(['swiftc', '-O', os.path.join(ROOT, 'tools/pdfgen/util/pdf2txt.swift'), '-o', tool], check=True, capture_output=True)
    for p in sorted(repo.paths):
        if not re.search(r'_컬럼정의서_(검토용|1차)\.xlsx$', p): continue
        doc = os.path.basename(p)[:-5]; dt = doc_tables(repo.read(p)); full = p.endswith('검토용.xlsx')
        for tn, t in dt.items():
            for c in t['cols'] if tn in T else []:
                for a in re.findall(r'\b(?:PC|OC|PYC|DC|IC|SY|AD|BT|NT|CM|WC|CL|ST|PM|MY|C|AI|IM)-\d+(?!-)\b', c.get('설명', '') + ' '.join(t['x'])): cited.setdefault(a, (doc, tn, c['물리명']))
        if tool: pdf_words(repo, p, dt, T, tool, doc, add, stat)
        for tn, t in dt.items():
            if tn not in T:
                if full: later[doc] += 1
                else: add(doc, 'V 파일에 없는 테이블', tn, '', '1차 정의서에 있음', '없음')
                continue
            stat[doc]['_테이블'] += 1
            if full: seen_full.add(tn)
            else: seen_full.add('1차:' + tn)
            D = T[tn]; dc = {c['n']: c for c in D['cols']}
            cols = [c for c in t['cols'] if '1차' in c.get('차수', '1차') or c['물리명'] in dc]
            names = [c['물리명'].strip() for c in cols]
            for n in dc.keys() - set(names): add(doc, '정의서에 없는 칸', tn, n, '없음', dc[n]['type'])
            for c in cols:
                n = c['물리명'].strip()
                if n not in dc: add(doc, 'V 파일에 없는 칸', tn, n, c.get('타입'), '없음'); continue
                d = dc[n]; stat[doc]['_칸'] += 1
                ty = c.get('타입', ''); b = bool(re.search(r'\bBIN\b', ty)); ty = re.sub(r'\s*\bBIN\b.*', '', ty).replace(' ', '').strip()
                if ty != d['type']: add(doc, '타입', tn, n, c.get('타입'), d['type'])
                if b != d['bin']: add(doc, '대소문자 구분(BIN)', tn, n, 'BIN' if b else '없음', 'utf8mb4_bin' if d['bin'] else '없음')
                if (c.get('NULL') or '')[:1] != d['null'] and not (d['gen'] and not c.get('NULL')): add(doc, 'NULL', tn, n, c.get('NULL'), d['null'])
                dv = (c.get('기본값') or '').strip().strip("'").strip('-')
                if not d['gen'] and dv != d['dflt']: add(doc, '기본값', tn, n, dv or '(없음)', d['dflt'] or '(없음)')
                parts = [x.strip() for x in d['comment'].split(' | ', 2)] + ['', '']
                if squash(c.get('논리명')) != squash(f'{parts[0]} ({parts[1]})'): add(doc, '논리명', tn, n, c.get('논리명'), f'{parts[0]} ({parts[1]})')
                if c['has_desc']:
                    a, z = plain(c.get('설명')), plain(parts[2]); stat[doc]['_설명'] += 1
                    if '(정의서참조)' in z:
                        z = z.split('(정의서참조)')[0]; ok = a.startswith(z.rstrip('.…'))
                    else: ok = a == z or a.startswith(z) and bool(z)
                    if not ok: add(doc, '공통 컬럼 설명 (DDL은 공통 문장)' if n in COMMON else '설명', tn, n, c.get('설명'), parts[2])
                lim = c.get('제약', '')
                if bool(re.search(r'\bPK\d?\b', lim)) != (n in D['pk']): add(doc, 'PK', tn, n, lim, D['pk'])
                single = {v for v in D['uk'].values()}
                if re.search(r'(^|, )UK($|,)', lim) and not any(n in v for v in single): add(doc, 'UK', tn, n, lim, 'UK 없음')
                for par in re.findall(r'FK → (\w+)', lim):
                    fk = [x for x in D['fk'].values() if n in x[0]]
                    if par in T and not any(x[1] == par for x in fk): add(doc, 'FK', tn, n, 'FK → ' + par, fk or 'FK 없음')
                if not re.search(r'FK', lim):
                    for x in D['fk'].values():
                        if x[0] == [n]: add(doc, 'FK', tn, n, lim or '(없음)', 'FK → ' + x[1])
            both = [n for n in names if n in dc]
            if both != [n for n in dc if n in set(both)]: add(doc, '칸 순서', tn, '', '', next(f'{a} / {b}' for a, b in zip(both, [n for n in dc if n in set(both)]) if a != b))
            ko = [x.strip() for x in D['comment'].split(' | ')]
            if t['logical'] and len(ko) > 1 and squash(t['logical']) != squash(f'{ko[0]} ({ko[1]})'): add(doc, '테이블 논리명', tn, '', t['logical'], f'{ko[0]} ({ko[1]})')
            if full:
                have = src_rows[tn]; xs = [squash(x) for x in t['x']]
                for raw, x in zip(t['x'], xs):
                    stat[doc]['_CHECK·인덱스 문장'] += 1
                    if not any(x == h or x.endswith(h) or h.endswith(x) or h in x for h in have): add(doc, '설계 원본에 없는 CHECK·인덱스 문장', tn, '', raw, '')
                    for nm in re.findall(r'\b((?:UK|IX)_[A-Z0-9_]+)\b', raw):
                        if nm not in D['uk'] and nm not in D['ix'] and not re.search(r'원래 이름 `?' + nm, raw) and not re.search(r'1차 DDL에는 넣지 않는다|제약은 4차', raw): add(doc, 'V 파일에 없는 UK·IX 이름', tn, '', nm, '')
                for h in have:
                    if not any(h == x or x.endswith(h) or h in x or h.endswith(x) for x in xs): add(doc, '정의서에 없는 CHECK·인덱스 문장', tn, '', '', h)
                mapped = {v[1] for pre in g.side for k, vs2 in g.side[pre]['ROWS'].items() if k[0] == tn and vs2 for v in vs2 if v[0] in ('UK', 'IX')}
                words = ' '.join(t['x']); lims = {c['물리명']: c.get('제약', '') for c in t['cols']}
                for nm, cs in list(D['uk'].items()) + list(D['ix'].items()):
                    stat[doc]['_UK·IX'] += 1
                    f = re.match(r'\w+', cs.lstrip('(')); key = f.group(0) if f else ''
                    cells = lims.get(key, '')
                    if nm in words: continue
                    if nm in mapped: stat[doc]['_이름 없이 문장으로 적힌 UK·IX'] += 1; continue
                    if not re.search(r'\b(UK|IX|PK|FK)\b', cells): add(doc, '정의서에 없는 UK·IX', tn, key, cells or '(없음)', f'{nm} ({cs})')
    stat['결정 번호']['_인용한 결정'] = len(cited)
    for a, (doc, tn, n) in sorted(cited.items()):
        if a not in ids: add(doc, '결정연결에 없는 결정 번호', tn, n, a, '')
    for tn in order:
        if tn not in seen_full: add('정의서 전체', '검토용 정의서에 없는 테이블', tn, '', '없음', '있음')
        if '1차:' + tn not in seen_full: add('정의서 전체', '1차 정의서에 없는 테이블', tn, '', '없음', '있음')

    # ④ ERD
    koname = {t: v['comment'].split(' | ')[0] for t, v in T.items()}
    pairs = {(p, c) for c, v in T.items() for _, p in v['fk'].values()}
    fkcol = defaultdict(set)
    for c, v in T.items():
        for cs, p in v['fk'].values(): fkcol[(p, c)].add(tuple(cs))
    nullable = {(t, c['n']): c['null'] == 'Y' for t, v in T.items() for c in v['cols']}
    drawn = {'mmd': set(), 'drawio': set()}; boxes = {'mmd': set(), 'drawio': set()}
    def edge(doc, kind, par, chi, label, opt):
        if par not in T or chi not in T: stat[doc]['_견줄 DDL 없는 선'] += 1; return
        stat[doc]['_선'] += 1; drawn[kind].add((par, chi))
        cols = re.findall(r'\b[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+\b', label)
        if '미정' in label: add(doc, 'FK 미정으로 그린 선', chi, ','.join(cols), label, sorted(x for cs in fkcol[(par, chi)] for x in cs) or 'FK 없음 (값 참조)'); return
        have = {x for cs in fkcol[(par, chi)] for x in cs}
        if '값 참조' in label:   # FK를 두지 않기로 정한 선. DB에 FK가 있으면 틀린 것이다
            for c in cols:
                if c in have: add(doc, '값 참조로 그렸는데 FK가 있는 선', chi, c, label, sorted(have))
            return
        for c in cols or ['']:
            if c and c not in have: add(doc, 'FK가 없는 선', chi, c, f'{par} → {chi}', sorted(have) or 'FK 없음')
        if opt is not None and cols and all(c in have for c in cols):   # 복합 FK는 한 칸이라도 NULL이면 선택
            real = {any(nullable[(chi, x)] for x in cs) for cs in fkcol[(par, chi)] if set(cs) & set(cols)}
            if opt not in real: add(doc, '선의 필수·선택', chi, ','.join(cols), '선택' if opt else '필수', '필수' if opt else '선택')
    def box(doc, kind, tn, label):
        if tn not in T: return
        boxes[kind].add(tn); stat[doc]['_상자'] += 1
        if re.search(r'도메인|묶음', label):   # 다른 도메인의 상자는 논리명 대신 소속을 적는다
            if '후보' in label: add(doc, '만든 테이블에 이름 후보 표시', tn, '', label, 'V 파일에 있음')
            return
        if label and squash(label) != squash(koname[tn]) and squash(koname[tn]).find(squash(label)) != 0: add(doc, '상자의 논리명', tn, '', label, koname[tn])
    for p in sorted(repo.paths):
        if p.startswith('docs/mmd/') and p.endswith('.mmd'):
            doc = os.path.basename(p); cur = None
            for ln in repo.read(p).decode().split('\n'):
                m = re.match(r'\s+(\w+)\["(\w+) ?(.*?)"\] \{', ln)
                if m: cur = m.group(1); box(doc, 'mmd', m.group(2), m.group(3)); seen = []; continue
                if cur and re.match(r'\s+\}', ln):
                    if seen and cur in T:
                        for c in T[cur]['cols']:
                            if c['n'] not in seen and c['n'] not in COMMON: add(doc, 'ERD에 없는 칸', cur, c['n'], '', c['type'])
                    cur = None; continue
                m = re.match(r'\s+([A-Z]+(?:\([\d,]+\))?) (\w+)\b(.*)', ln) if cur else None
                if m and cur in T:
                    dc = {c['n']: c for c in T[cur]['cols']}; seen.append(m.group(2))
                    if m.group(2) not in dc: add(doc, 'V 파일에 없는 칸', cur, m.group(2), m.group(1), ''); continue
                    d = dc[m.group(2)]; stat[doc]['_칸'] += 1
                    if (re.search(r'DECIMAL\(\d+,\d+\)', m.group(3)) or [m.group(1)])[0] != d['type']: add(doc, '타입', cur, m.group(2), m.group(1), d['type'])
                    if ('NULL 허용' in m.group(3)) != (d['null'] == 'Y'): add(doc, 'NULL', cur, m.group(2), m.group(3).strip(), d['null'])
                m = re.match(r'\s+(\w+) (\|\||\|o|o\{|\}o|\}\|)(--|\.\.)(\S+) (\w+) : "(.*?)"', ln)
                if m and not cur: edge(doc, 'mmd', m.group(1), m.group(5), m.group(6), None if m.group(3) == '..' else m.group(2) == '|o')
        if p.endswith('전체_ERD.drawio'):
            doc = os.path.basename(p)
            for page, body in re.findall(r'<diagram id="[^"]*" name="([^"]*)">(.*?)</diagram>', repo.read(p).decode(), re.S):
                ids = {}
                for i, v in re.findall(r'<mxCell id="([^"]*)" value="([^"]*)"[^>]*vertex="1"', body):
                    h = html.unescape(html.unescape(v)); m = re.search(r'<b>(\w+)</b>(?:<br>)?(?:<span[^>]*>(.*?)</span>)?', h)
                    if m and re.fullmatch(r'[A-Z][A-Z0-9_]+', m.group(1)): ids[i] = m.group(1); box(doc + ' ' + page, 'drawio', m.group(1), re.sub(r'<[^>]+>.*', '', m.group(2) or ''))
                for v, st, s, t in re.findall(r'<mxCell id="[^"]*" value="([^"]*)" style="([^"]*)"[^>]*edge="1"[^>]*source="([^"]*)" target="([^"]*)"', body):
                    if s in ids and t in ids: edge(doc + ' ' + page, 'drawio', ids[t], ids[s], html.unescape(v), None)
    for kind in drawn:
        miss = pairs - drawn[kind]
        for par, chi in sorted(miss):
            why = '관리자 FK' if par == 'SYS_ADMIN_USER' else '자기 참조' if par == chi else ''
            if why: stat[f'ERD {kind}']['_일부러 그리지 않은 ' + why] += 1
            else: add(f'ERD {kind}', '그리지 않은 FK', chi, ','.join(sorted(','.join(x) for x in fkcol[(par, chi)])), '', f'→ {par}')
        for tn in order:
            if tn not in boxes[kind]: add(f'ERD {kind}', '상자가 없는 테이블', tn, '', '', koname[tn])

    print('\n문서별 본 것과 다른 것')
    for doc in sorted(stat):
        s = stat[doc]; print(f'  {doc}: ' + ', '.join(f'{k[1:]} {v}' for k, v in s.items() if k[0] == '_') + ' | ' + (', '.join(f'{k} {v}' for k, v in s.items() if k[0] != '_') or '다른 것 없음'))
    print('  2~4차라 견줄 DDL이 없는 테이블: ' + ', '.join(f'{k.split("_")[0]} {v}' for k, v in later.items()) + f' (모두 {sum(later.values())})')
    if A.out:
        with open(A.out, 'w', encoding='utf-8') as f:
            f.write('문서\t갈래\t테이블\t칸\t문서의 값\tV 파일의 값\n')
            for r in diffs: f.write('\t'.join(re.sub(r'\s+', ' ', x) for x in r) + '\n')
    print(f'\n다른 것 {len(diffs)}개')
    return 1 if diffs else 0


if __name__ == '__main__':
    sys.exit(main())
