"""저장소의 기계 검사를 모두 돌려 커밋이 붙은 결과 파일 하나로 낸다 (설계·아키텍처 검토 에이전트, 검토-3 A·검토-4 수정 B, 14번 2026-12-25).
사용: python3 -B tools/audit/run.py [출력.json]   DB와 네트워크를 쓰지 않는다. 검사를 새로 짜지 않고 tools/pdfgen의 것을 그대로 부른다.

- 셀 수 있는 것만 본다. **결과에 없다고 안전한 것이 아니다.** 검사마다 말하지 못하는 것(cannotSay)을 함께 적고, 견줄 것이 없던 항목은 NOT_CHECKED, 돌지 못한 검사는 ERROR로 남긴다. 둘 다 맞음으로 세지 않는다.
- result: MISMATCH 다름 / KNOWN 알고 둔 차이(known.tsv나 검사가 스스로 가르는 것) / NOT_CHECKED / ERROR. 맞은 것은 줄로 적지 않고 검사마다 본 개수(examined)로만 적는다.
- designStatus: CONFIRMED main의 DDL이 된 설계 / UNKNOWN 아직 가르지 못함(2~4차 초안과 확정의 목록이 오면 바꾼다). foundBy는 늘 RULE이다. AI의 의견은 여기에 넣지 않는다.
- 커밋하지 않은 변경이 있으면 멈춘다. 어느 커밋을 봤는지 적을 수 없다. id는 같은 발견이면 커밋이 바뀌어도 같아 재검증 때 이어진다."""
import contextlib, hashlib, importlib, io, json, os, re, subprocess, sys, tempfile, time, traceback
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(os.path.dirname(HERE)); GEN = ROOT + '/tools/pdfgen'
for p in ('testdata', 'util', 'ddl'): sys.path.insert(0, f'{GEN}/{p}')
OUT = ROOT + '/docs/설계검토/기계검사.json'
WATCHED = ('tools/pdfgen', 'tools/audit', 'db/migration', 'backend/src/main', 'docs')
git = lambda *a: subprocess.run(['git', '-c', 'core.quotepath=off', *a], cwd=ROOT, capture_output=True, text=True, check=True).stdout


def finding(check, item, table='', column='', result='MISMATCH', evidence=(), note='', status='CONFIRMED'):
    key = '|'.join((check, item, table, column, '' if table else note)); return dict(id=f'{check}:{hashlib.sha1(key.encode()).hexdigest()[:12]}', check=check, item=item, table=table, column=column, designStatus=status, result=result, foundBy='RULE', evidence=[e for e in evidence if e], note=note[:500])


class Lines:
    """표나 칸이 V 파일의 몇째 줄에 있나. 찾지 못하면 줄을 비운다 (지어내지 않는다)"""
    def __init__(s):
        s.at = {}
        for f in sorted(os.listdir(ROOT + '/db/migration'), key=lambda f: int(re.search(r'\d+', f).group())):
            cur = None
            for i, l in enumerate(open(f'{ROOT}/db/migration/{f}', encoding='utf-8'), 1):
                if m := re.match(r'CREATE TABLE (\w+) \(', l): cur = m.group(1); s.at[cur, ''] = (f, i)
                elif l.startswith(')'): cur = None
                elif cur and (m := re.match(r'  ([A-Z][A-Z0-9_]*) [A-Z]', l)): s.at.setdefault((cur, m.group(1)), (f, i))

    def ddl(s, table, column='', value=''):
        w = s.at.get((table, column)) or s.at.get((table, '')); return dict(path='db/migration/' + w[0], line=w[1], value=str(value)[:300]) if w else None


def documents(L):
    """설계 원본, 정의서 엑셀, ERD와 V 파일"""
    dc = importlib.import_module('doc_check'); paths = {}
    for p in git('ls-files', 'docs').split('\n'): paths.setdefault(dc.nfc(os.path.splitext(os.path.basename(p))[0] if p.endswith('.xlsx') else os.path.basename(p)), dc.nfc(p))
    with tempfile.NamedTemporaryFile('r', suffix='.tsv', encoding='utf-8') as t:
        keep, sys.argv = sys.argv, ['doc_check', '--out', t.name]
        with contextlib.redirect_stdout(io.StringIO()) as o:
            try: dc.main()
            finally: sys.argv = keep
        rows = [l.rstrip('\n').split('\t') for l in open(t.name, encoding='utf-8')][1:]
    said = o.getvalue(); n = sum(int(x) for x in re.findall(r'(?:테이블|칸|설명|문장|UK·IX|선|상자|파일) (\d+)', said.split('문서별')[1])); out = []
    for doc, kind, table, col, a, b in rows:
        if kind == 'SQL로 옮기지 않은 문장': continue      # constraints가 센다. 같은 것을 두 번 세지 않는다
        known = kind.startswith('공통 컬럼 설명'); src = 'tools/pdfgen' if doc == '설계 원본' else paths.get(doc.split(' ')[0]) or paths.get(doc.replace('ERD ', '전체_ERD.'))
        out.append(finding('documents', f'{doc}: {kind}', table, col, 'KNOWN' if known else 'MISMATCH', [dict(path=src or doc, line=None, value=a), L.ddl(table, col, b)], '공통 칸의 설명은 생성기가 한 문장으로 적는다 (IM-14 A)' if known else ''))
    for dom, k in re.findall(r'([가-힣]+) (\d+)', re.search(r'없는 테이블: (.*?) \(모두', said).group(1)): out.append(finding('documents', '견줄 DDL이 없는 2~4차 테이블', result='NOT_CHECKED', note=f'{dom} {k}개', status='UNKNOWN'))
    return n, out


def policies(L):
    """공통코드 시드의 정책값과 앱·프로시저가 읽는 키"""
    import codes, policy_check
    err, unread, head = policy_check.check(codes.collect()[0]); err = [e for e in err if not e.startswith('AI_POLICY.')]      # AI 정책은 V29에 따로 있어 이 모음에 없다
    out = [finding('policies', '정책값과 코드', evidence=[dict(path='backend/src/main/java/com/shop/common/code/PolicyKey.java', line=None, value='')], note=e) for e in err + unread]
    return int(re.search(r'시드 정책값 (\d+)', head).group(1)), out + [finding('policies', 'AI 정책값', result='NOT_CHECKED', note='이 검사가 읽는 시드 모음에 AI_POLICY가 없다. verify.py가 따로 견준다')]


def mysql_rules(L):
    """MySQL에서 만들 수 없는 설계: 64자 넘는 이름, Oracle 타입, 파티션과 FK, 자동 증가 칸의 CHECK, FK 칸의 인덱스"""
    import mysql
    with contextlib.redirect_stderr(io.StringIO()) as e, contextlib.redirect_stdout(io.StringIO()) as o: n = mysql.check_all()
    ls = [x.strip() for x in (e.getvalue() + o.getvalue()).split('\n') if x.strip() and '경고' not in x]
    if n and not ls: raise RuntimeError(f'경고 {n}개의 내용을 읽지 못함')
    def one(x): m = re.search(r'\b([A-Z]+_[A-Z0-9_]+)(?:\.([A-Z0-9_]+))?', x); t, c = (m.group(1), m.group(2) or '') if m else ('', ''); return finding('mysql', 'MySQL에서 만들 수 있나', t, c, evidence=[L.ddl(t, c)], note=x)
    return len(L.at), [one(x) for x in ls]


def constraints(L):
    """정의서의 규칙 문장이 무엇이 되었나. DB가 막지 못해 앱·배치에 맡긴 것은 구현됐는지 이 검사가 알 수 없다"""
    for m in ('gen', 'model'): sys.modules.pop(m, None)
    G = importlib.import_module('gen'); g = G.Gen(); n, out = 0, []
    with tempfile.TemporaryDirectory() as d, contextlib.redirect_stdout(io.StringIO()): g.run(d)
    for pre in g.need:
        for sect, kv in g.need[pre].items():
            for k, text in kv.items():
                n += 1; to = g.side[pre][sect].get(k); s = re.sub(r'\s+', ' ', G.clean(text)); t = k[0]
                if to is None: out.append(finding('constraints', 'SQL로 옮기지 않은 규칙 문장', t, str(k[-1]), evidence=[L.ddl(t)], note=s)); continue
                for x in to:
                    if isinstance(x, tuple) and x[0] in ('APP', 'BATCH'): out.append(finding('constraints', '앱이 막아야 하는 규칙' if x[0] == 'APP' else '매일 검증이 찾아야 하는 규칙', t, hashlib.sha1(x[1].encode()).hexdigest()[:8], 'NOT_CHECKED', [L.ddl(t)], re.sub(r'\s+', ' ', G.clean(x[1]))))
    return n, out


CHECKS = [('documents', '설계 원본·정의서·ERD와 DDL', documents, '문서끼리 같은지만 본다. 설계가 알맞은지, PDF가 다시 만들어졌는지는 보지 않는다'),
          ('policies', '정책값과 코드', policies, '키, 단위, 허용 범위만 본다. 값이 업무에 맞는지, 정책 문장끼리 부딪히는지는 보지 않는다'),
          ('mysql', 'MySQL에서 만들 수 있는 설계인가', mysql_rules, '실제로 만들어 보지는 않는다. 그것은 DB 시험이 한다'),
          ('constraints', '규칙 문장이 DB 제약이 되었나', constraints, '앱과 매일 검증에 맡긴 규칙이 정말 구현됐는지 모른다. 잠금 순서와 교착도 보지 않는다')]


def known():
    """사람이 "알고 둔 차이"로 정한 것: id, 까닭, 정한 사람, 날짜. 커밋으로만 바뀐다"""
    rows = [l.rstrip('\n').split('\t') for l in open(HERE + '/known.tsv', encoding='utf-8') if l.strip() and not l.startswith('#')]
    for r in rows: assert len(r) == 4 and all(r), f'known.tsv의 칸이 비었음: {r}'
    return {r[0]: r[1:] for r in rows}


def run(checks=CHECKS):
    L = Lines(); know = known(); done, found = [], []
    for key, label, f, cannot in checks:
        t = time.time(); row = dict(check=key, label=label, status='DONE', examined=0, cannotSay=cannot)
        try: row['examined'], fs = f(L)
        except Exception as x: fs = [finding(key, '검사가 돌지 못함', result='ERROR', note=f'{type(x).__name__}: {x}')]; row['status'] = 'ERROR'; traceback.print_exc()
        ids = {}
        for x in fs:
            ids[x['id']] = ids.get(x['id'], 0) + 1
            if ids[x['id']] > 1: x['id'] += f"-{ids[x['id']]}"
            if x['id'] in know and x['result'] == 'MISMATCH': x['result'] = 'KNOWN'; x['note'] = f"{know[x['id']][0]} ({know[x['id']][1]}, {know[x['id']][2]})"
        row |= {r: sum(x['result'] == r for x in fs) for r in ('MISMATCH', 'KNOWN', 'NOT_CHECKED')}; row['seconds'] = round(time.time() - t, 1); done.append(row); found += fs
    return done, found


if __name__ == '__main__':
    dirty = [l for l in git('status', '--porcelain', '--', *WATCHED).split('\n') if l and '설계검토/기계검사.json' not in l]
    if dirty: sys.exit('커밋하지 않은 변경이 있어 기준 커밋을 적을 수 없음:\n' + '\n'.join(dirty[:10]))
    checks, found = run(); out = sys.argv[1] if len(sys.argv) > 1 else OUT; os.makedirs(os.path.dirname(out), exist_ok=True)
    doc = dict(format=1, commit=git('rev-parse', 'HEAD').strip(), committedAt=git('log', '-1', '--format=%cI').strip(), ranAt=time.strftime('%Y-%m-%dT%H:%M:%S%z'), notice='셀 수 있는 것만 본 결과다. 여기에 없다고 안전하다는 뜻이 아니다.', checks=checks, findings=found)
    json.dump(doc, open(out, 'w', encoding='utf-8'), ensure_ascii=False, indent=1); [print(c['check'], c['status'], '본 것', c['examined'], '다름', c['MISMATCH'], '알고 둔 것', c['KNOWN'], '확인 못 함', c['NOT_CHECKED'], c['seconds'], '초') for c in checks]
    sys.exit(2 if any(c['status'] == 'ERROR' for c in checks) else 1 if any(c['MISMATCH'] for c in checks) else 0)
