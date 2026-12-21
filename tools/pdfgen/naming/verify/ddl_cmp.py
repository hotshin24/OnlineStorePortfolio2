"""보조 검사: 278b6957 V1~V12에 승인 지도를 적용한 기대 DDL과 작업 폴더 DDL을 줄 단위로 비교 (읽기만 함)."""
import re, json, subprocess, collections, os, sys
import os
R = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..', '..')); BASE = '278b6957'
OUT = sys.argv[1]
D = json.load(open(os.path.join(R, 'docs/db/naming/approved_changes.json')))
ROWS = D['approved'] + D['linked']


def vlist(ref):
    if ref == 'W':
        d = os.path.join(R, 'db/migration'); fs = [f for f in os.listdir(d) if re.match(r'V\d+__.*\.sql$', f) and not f.startswith('._')]
        return [(f, open(os.path.join(d, f), encoding='utf-8').read()) for f in sorted(fs, key=lambda f: int(re.match(r'V(\d+)', f).group(1))) if int(re.match(r'V(\d+)', f).group(1)) <= 12]
    fs = subprocess.run(['git', '-C', R, 'ls-tree', '--name-only', ref, 'db/migration/'], capture_output=True, text=True).stdout.split()
    fs = [f for f in fs if re.search(r'/V(\d+)__', f) and int(re.search(r'/V(\d+)__', f).group(1)) <= 12]
    fs.sort(key=lambda f: int(re.search(r'/V(\d+)__', f).group(1)))
    return [(f.split('/')[-1], subprocess.run(['git', '-C', R, 'show', f'{ref}:{f}'], capture_output=True, text=True).stdout) for f in fs]


def parse(files):
    T = collections.OrderedDict(); CON = {}  # CON: (scope key) -> dict
    for fn, s in files:
        for m in re.finditer(r'CREATE TABLE (\w+) \((.*?)\n\)([^;]*);', s, re.S):
            t = m.group(1); cols = collections.OrderedDict(); T[t] = {'file': fn, 'cols': cols, 'opt': m.group(3).strip()}
            for line in m.group(2).split('\n'):
                line = line.strip().rstrip(',')
                if not line: continue
                mc = re.match(r'CONSTRAINT (\w+) (PRIMARY KEY|UNIQUE|FOREIGN KEY|CHECK)\s*(.*)', line)
                if mc: CON[(t, mc.group(1))] = {'t': t, 'name': mc.group(1), 'kind': mc.group(2), 'body': mc.group(3), 'where': 'inline'}; continue
                mp = re.match(r'PRIMARY KEY\s*(.*)', line)
                if mp: CON[(t, 'PRIMARY')] = {'t': t, 'name': 'PRIMARY', 'kind': 'PRIMARY KEY', 'body': mp.group(1), 'where': 'inline'}; continue
                mi = re.match(r'(UNIQUE INDEX|INDEX|UNIQUE KEY|KEY) (\w+) (.*)', line)
                if mi: CON[(t, mi.group(2))] = {'t': t, 'name': mi.group(2), 'kind': mi.group(1), 'body': mi.group(3), 'where': 'inline'}; continue
                mcol = re.match(r'(\w+) (.*)', line)
                cols[mcol.group(1)] = mcol.group(2)
        for m in re.finditer(r'ALTER TABLE (\w+) ADD CONSTRAINT (\w+) (FOREIGN KEY|UNIQUE|CHECK)\s*([^;]*);', s):
            CON[(m.group(1), m.group(2))] = {'t': m.group(1), 'name': m.group(2), 'kind': m.group(3), 'body': m.group(4), 'where': fn}
        for m in re.finditer(r'CREATE (UNIQUE )?INDEX (\w+) ON (\w+) ([^;]*);', s):
            CON[(m.group(3), m.group(2))] = {'t': m.group(3), 'name': m.group(2), 'kind': (m.group(1) or '') + 'INDEX', 'body': m.group(4), 'where': fn}
    return T, CON


TB, CB = parse(vlist(BASE)); TW, CW = parse(vlist('W'))

tmap = {r['현재 테이블명']: r['확정 테이블명'] for r in ROWS if r['대상 종류'] == '테이블'}
cmap = collections.defaultdict(dict); lmap = {}; tymap = {}
for r in ROWS:
    if r['대상 종류'] in ('컬럼', '공통 컬럼'):
        k = (r['현재 테이블명'], r['현재 컬럼명'])
        if r['현재 컬럼명'] != r['확정 컬럼명']: cmap[k[0]][k[1]] = r['확정 컬럼명']
        if '논리명' in r['변경 속성']: lmap[k] = r['확정 논리명']
        if '길이' in r['변경 속성']: tymap[k] = r['확정 타입']
nmap = {(r['현재 테이블명'], r['현재 제약 이름']): r['확정 제약 이름'] for r in ROWS if r['대상 종류'] in ('제약', '인덱스')}
expr_ok = {(r['현재 테이블명'], r['현재 제약 이름']): r for r in ROWS if r['대상 종류'] in ('제약', '인덱스')}
# 코드값 이름 변경: (그룹 코드(기준), 옛) -> 새
crn = {}
for r in ROWS:
    if r['대상 종류'] in ('공통코드 값', '정책 키') and ('코드값' in r['변경 속성'] or '정책 키' in r['변경 속성']):
        g, o = r['현재 코드값'].split('.', 1); crn[(g, o)] = r['확정 코드값']


def sub_words(text, mp):
    if not mp: return text
    pat = re.compile(r'\b(' + '|'.join(sorted(map(re.escape, mp), key=len, reverse=True)) + r')\b')
    return pat.sub(lambda m: mp[m.group(1)], text)


def split_comment(rest):
    i = rest.find(" COMMENT '")
    return (rest, None) if i < 0 else (rest[:i], rest[i + 10:].rstrip("'"))


rep = collections.defaultdict(list); stat = collections.Counter()
# ---- 테이블·컬럼
expT = {tmap.get(t, t): t for t in TB}
if set(expT) != set(TW): rep['테이블 집합'].append({'기대에만': sorted(set(expT) - set(TW)), '실제에만': sorted(set(TW) - set(expT))})
for ft, bt in expT.items():
    if ft not in TW: continue
    b, w = TB[bt], TW[ft]
    stat['테이블명 변경'] += bt != ft
    if sub_words(b['opt'], {}) != w['opt']:
        o1 = re.sub(r"COMMENT='[^']*(?:''[^']*)*'", '', b['opt']); o2 = re.sub(r"COMMENT='[^']*(?:''[^']*)*'", '', w['opt'])
        if o1 != o2: rep['테이블 옵션(엔진·문자셋·파티션)'].append({'테이블': ft, '기준': o1[:300], '실제': o2[:300]})
        c1 = re.search(r"COMMENT='((?:[^']|'')*)'", b['opt']); c2 = re.search(r"COMMENT='((?:[^']|'')*)'", w['opt'])
        if c1 and c2 and c1.group(1) != c2.group(1):
            rep['테이블 COMMENT'].append({'테이블': ft, '기준': c1.group(1)[:200], '실제': c2.group(1)[:200]})
    cm = cmap.get(bt, {})
    exp_cols = [cm.get(c, c) for c in b['cols']]
    if exp_cols != list(w['cols']): rep['컬럼 집합·순서'].append({'테이블': ft, '기대': exp_cols, '실제': list(w['cols'])})
    for bc, brest in b['cols'].items():
        fc = cm.get(bc, bc)
        if fc not in w['cols']: continue
        stat['컬럼 물리명 변경'] += bc != fc
        bp, bcm = split_comment(brest); wp, wcm = split_comment(w['cols'][fc])
        # 앞부분: 타입·문자셋·정렬·생성식·NULL·기본값·AUTO_INCREMENT
        ep = sub_words(bp, cm)  # 생성식 안 같은 테이블 컬럼
        if (bt, bc) in tymap:
            ep = re.sub(r'^VARCHAR\(\d+\)', tymap[(bt, bc)], ep); stat['길이 변경'] += 1
        if ep != wp: rep['컬럼 정의(타입·NULL·기본값·정렬·생성식)'].append({'컬럼': f'{ft}.{fc}', '기대': ep, '실제': wp})
        if 'utf8mb4_bin' in bp: stat['bin 컬럼 기준'] += 1
        if 'utf8mb4_bin' in wp: stat['bin 컬럼 실제'] += 1
        bl, be, bd = (bcm.replace("''", "'").split(' | ', 2) + ['', ''])[:3]
        wl, we, wd = (wcm.replace("''", "'").split(' | ', 2) + ['', ''])[:3]
        el = lmap.get((bt, bc), bl)
        if wl != el: rep['컬럼 논리명 불일치'].append({'컬럼': f'{ft}.{fc}', '기대': el, '실제': wl, '기준': bl})
        if wl != bl: stat['컬럼 논리명 변경(실제)'] += 1
        if (bt, bc) in lmap: stat['컬럼 논리명 변경(승인)'] += 1
        if be != we: rep['컬럼 영문 논리명 변경'].append({'컬럼': f'{ft}.{fc}', '기준': be, '실제': we})
        if bd != wd: rep['컬럼 설명 변경'].append({'컬럼': f'{ft}.{fc}', '기준': bd, '실제': wd})

# ---- 제약·인덱스
gcol = {}  # 기준 사용 컬럼 -> 그룹 코드
base_seed = subprocess.run(['git', '-C', R, 'show', f'{BASE}:db/migration/V18__code_sys.sql'], capture_output=True, text=True).stdout


def ref_parts(body):
    m = re.match(r'(\([^)]*\)) REFERENCES (\w+) (\([^)]*\))(.*)', body)
    return m.groups() if m else None


expC = {}
for (t, n), x in CB.items():
    ft = tmap.get(t, t); fn = nmap.get((t, n), n)
    body = x['body']
    rp = ref_parts(body) if x['kind'] == 'FOREIGN KEY' else None
    if rp:
        own, rt, rcols, tail = rp
        body = sub_words(own, cmap.get(t, {})) + ' REFERENCES ' + tmap.get(rt, rt) + ' ' + sub_words(rcols, cmap.get(rt, {})) + tail
    else:
        body = sub_words(body, cmap.get(t, {}))
    expC[(ft, fn)] = dict(x, t=ft, name=fn, body=body, bkey=(t, n))
if set(expC) != set(CW):
    rep['제약·인덱스 집합'].append({'기대에만': sorted(map(list, set(expC) - set(CW))), '실제에만': sorted(map(list, set(CW) - set(expC)))})
lit = re.compile(r"'((?:[^']|'')*)'")
for k, e in expC.items():
    w = CW.get(k)
    if not w: continue
    stat['제약·인덱스 이름 변경'] += e['bkey'][1] != k[1]
    if e['kind'] != w['kind']: rep['제약 종류'].append({'이름': k, '기대': e['kind'], '실제': w['kind']})
    if e['where'] != w['where']: rep['제약 위치(파일)'].append({'이름': k, '기대': e['where'], '실제': w['where']})
    if e['body'] == w['body']: continue
    el, wl = lit.findall(e['body']), lit.findall(w['body'])
    skel_e, skel_w = lit.sub("''", e['body']), lit.sub("''", w['body'])
    if skel_e == skel_w and len(el) == len(wl):
        pairs = [(a, b) for a, b in zip(el, wl) if a != b]
        known = all(any(o == a and n == b for (g, o), n in crn.items()) for a, b in pairs)
        stat['식 차이: 코드값만 바뀜'] += 1
        rep['식: 코드값 변경' + ('(승인 코드값 이름과 일치)' if known else '(승인에 없는 값 변경)')].append({'이름': k, '바뀐 값': pairs, '승인 행 식 변경 표시': bool(expr_ok.get(e['bkey']) and '제약 식' in expr_ok[e['bkey']]['변경 속성'])})
    else:
        rep['식: 구조 차이'].append({'이름': k, '기대': e['body'], '실제': w['body']})
# 아직 바꾸지 않은 옛 코드값이 식에 남았는지: 기대식(이름만 바꿈)에 남아 있는 옛 코드값 중 실제 식에도 그대로 있는 것
old_vals = collections.defaultdict(set)
for (g, o), n in crn.items(): old_vals[o].add((g, n))
left = []
for k, w in CW.items():
    for v in lit.findall(w['body']):
        if v in old_vals and v not in {n for (g, o), n in crn.items()}:
            left.append({'이름': k, '값': v, '승인된 바뀜': sorted(old_vals[v])})
rep['식에 남은 옛 코드값(검토)'] = left
# 이름 길이·유일성 (MySQL: CHECK·FK 이름은 스키마 범위, 인덱스·UNIQUE 이름은 테이블 범위)
sch = collections.Counter(n for (t, n), x in CW.items() if x['kind'] in ('CHECK', 'FOREIGN KEY'))
tab = collections.Counter((t, n) for (t, n), x in CW.items() if x['kind'] not in ('CHECK', 'FOREIGN KEY'))
rep['64자 초과'] = [k for k in CW if len(k[1]) > 64]
rep['스키마 범위 이름 중복(CHECK·FK)'] = [n for n, c in sch.items() if c > 1]
rep['테이블 범위 이름 중복(인덱스·UNIQUE)'] = [k for k, c in tab.items() if c > 1]
stat['FK 수 기준'] = sum(1 for x in CB.values() if x['kind'] == 'FOREIGN KEY'); stat['FK 수 실제'] = sum(1 for x in CW.values() if x['kind'] == 'FOREIGN KEY')
stat['제약·인덱스 수 기준'] = len(CB); stat['제약·인덱스 수 실제'] = len(CW)
stat['테이블 기준'] = len(TB); stat['테이블 실제'] = len(TW)
stat['컬럼 기준'] = sum(len(x['cols']) for x in TB.values()); stat['컬럼 실제'] = sum(len(x['cols']) for x in TW.values())
json.dump({'집계': stat, '결과': rep}, open(OUT, 'w'), ensure_ascii=False, indent=1, default=list)
print(json.dumps(stat, ensure_ascii=False, indent=1))
for k, v in rep.items(): print(k, len(v))
