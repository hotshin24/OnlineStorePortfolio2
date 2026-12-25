"""날마다 마지막 커밋에서 설계의 크기를 센다: 도메인별 테이블·업무 컬럼(설계 원본 data.py)과 실제 SQL(db/migration)의 테이블·컬럼·제약.
실행: python3 tools/pdfgen/devlog/design_growth.py <작업 폴더> [<시작 MM-DD> <끝 MM-DD>] → docs/개발기록/설계크기_날짜별.tsv
세는 법: 설계 = data.py의 T(테이블)와 cols(업무 컬럼, 시스템 컬럼 6개 등은 뺌). 두 도메인에 같은 표가 있으면 한 번. SQL = CREATE TABLE 안의 칸과 CHECK·FOREIGN KEY·UNIQUE.
ALTER로 더한 칸은 따로 센다. 앞 이틀(11-21, 22)은 data.py가 없어 0이 아니라 '없음'이다."""
import sys, os, subprocess, json, re, datetime, io, tarfile, shutil
W = os.path.abspath(sys.argv[1]); os.makedirs(W, exist_ok=True)
A, B = (sys.argv[2], sys.argv[3]) if len(sys.argv) > 3 else ('11-21', '12-25')
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..', '..'))
git = lambda *a, **k: subprocess.run(['git', '-C', ROOT, *a], capture_output=True, check=True, **k).stdout
KO = dict(cols='회원', prd='상품', ord='주문', pay='결제', inv='재고', dlv='배송', common='운영기반', adm='운영기반', sys='운영기반', bat='운영기반', ntf='운영기반', stat='운영기반', aidb='운영기반',
          prm='마케팅전시', dsp='마케팅전시', rvw='마케팅전시', clm='고객지원', cs='고객지원', wms='공급정산', stl='공급정산', sou='공급정산')
KEYS = ['회원', '상품', '주문', '결제', '재고', '배송', '운영기반', '마케팅전시', '고객지원', '공급정산']
CHILD = '''
import sys, json, importlib.util, os
d = sys.argv[1]; p = os.path.join(sys.argv[2], 'tools/pdfgen', d); sys.path.insert(0, p); sys.argv = ['x']
s = importlib.util.spec_from_file_location('m', os.path.join(p, 'data.py')); m = importlib.util.module_from_spec(s); s.loader.exec_module(m)
def n(t):
    c = t['cols']; return sum(len(x[1]) for x in c) if c and isinstance(c[0], tuple) and isinstance(c[0][1], list) else len(c)
print('@@' + json.dumps({t['t']: n(t) for t in m.T}))
'''
def sql(files):
    s = '\n'.join(files); s = re.sub(r"'(?:[^'\\]|\\.|'')*'", "''", s); s = re.sub(r'--[^\n]*', '', s)
    r = dict(t=0, c=0, ck=0, fk=0, uk=0, alt=0)
    for m in re.finditer(r'CREATE TABLE\s+(\w+)\s*\((.*?)\n\)', s, re.S):
        r['t'] += 1
        for l in m[2].split('\n'):
            l = l.strip()
            if re.match(r'[A-Z][A-Z0-9_]*\s+(BIGINT|INT|TINYINT|SMALLINT|DECIMAL|VARCHAR|CHAR|TEXT|LONGTEXT|MEDIUMTEXT|DATETIME|DATE|TIME|JSON|BINARY|VARBINARY|LONGBLOB|BLOB)\b', l): r['c'] += 1
    r['ck'] = len(re.findall(r'\bCHECK\s*\(', s)); r['fk'] = len(re.findall(r'\bFOREIGN KEY\b', s)); r['uk'] = len(re.findall(r'\bUNIQUE\b', s)); r['alt'] = len(re.findall(r'\bADD COLUMN\b', s)); return r
out = [['날짜', '커밋', '설계 테이블', '설계 업무 컬럼', *[f'{k} 테이블' for k in KEYS], *[f'{k} 컬럼' for k in KEYS], 'SQL 파일', 'SQL 테이블', 'SQL 컬럼', 'CHECK', 'FK', 'UNIQUE', '뒤에 더한 컬럼(ADD COLUMN)', '읽지 못한 것']]
d = datetime.date(2026, *map(int, A.split('-'))); end = datetime.date(2026, *map(int, B.split('-'))); names = {}
while d <= end:
    c = git('log', '-1', '--format=%h', f'--before={d} 23:59:59 +0900', 'origin/main').decode().strip()
    if c:
        x = os.path.join(W, 'x'); shutil.rmtree(x, ignore_errors=True); os.makedirs(x)
        paths = [p for p in ('tools/pdfgen', 'db/migration') if git('ls-tree', c, p)]
        if paths: tarfile.open(fileobj=io.BytesIO(git('archive', c, *paths))).extractall(x)
        T, err = {}, []
        for k in KO:
            if not os.path.exists(f'{x}/tools/pdfgen/{k}/data.py'): continue
            r = subprocess.run([sys.executable, '-c', CHILD, k, x], capture_output=True, text=True, timeout=120); j = [l for l in r.stdout.split('\n') if l.startswith('@@')]
            if not j: err.append(f'{k}: {r.stderr.strip().splitlines()[-1][:80] if r.stderr.strip() else "?"}'); continue
            for t, n in json.loads(j[0][2:]).items(): T.setdefault(t, (KO[k], n))
        fs = [open(f'{x}/db/migration/{f}', encoding='utf8').read() for f in sorted(os.listdir(f'{x}/db/migration')) if f.endswith('.sql') and not f.startswith('._')] if os.path.isdir(f'{x}/db/migration') else []
        q = sql(fs); names[str(d)] = {t: v[1] for t, v in T.items()}
        out.append([f'{d:%m-%d}', c, len(T) or '없음', sum(v[1] for v in T.values()) or '없음', *[sum(v[0] == k for v in T.values()) for k in KEYS], *[sum(v[1] for v in T.values() if v[0] == k) for k in KEYS], len(fs), q['t'], q['c'], q['ck'], q['fk'], q['uk'], q['alt'], '; '.join(err)])
        print(*out[-1][:4], *out[-1][24:], flush=True)
    d += datetime.timedelta(1)
open(os.path.join(ROOT, 'docs/개발기록/설계크기_날짜별.tsv'), 'w', encoding='utf8').write('\n'.join('\t'.join(map(str, r)) for r in out) + '\n')
json.dump(names, open(os.path.join(W, 'names.json'), 'w'), ensure_ascii=False)
