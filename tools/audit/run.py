"""저장소의 기계 검사를 모두 돌려 커밋이 붙은 결과 파일로 낸다 (설계·아키텍처 검토 에이전트, 14번 2026-12-25). 약속은 docs/AI서비스검토/14_검토에이전트_설계.md 4장.
사용: python3 -B tools/audit/run.py [나올 폴더=docs/검토기록]   DB와 네트워크를 쓰지 않는다. 검사를 새로 짜지 않고 tools/pdfgen의 것을 그대로 부른다.

나오는 것: runs.jsonl에 실행 한 줄을 더함(앞선 줄이 이력이다), findings-, tables-, locks-, usages-<커밋 8자>.jsonl (뒤의 둘은 code_index.py). **locks는 확인하지 않은 후보라 공개 저장소에 올리지 않는다(12-25 사용자 지시).** 표마다의 수만 tables에 있다. usages는 2MB가 넘어 올리지 않는다. 둘 다 .gitignore에 있고 도구를 돌리면 생긴다
- 셀 수 있는 것만 본다. **결과에 없다고 안전한 것이 아니다.** 검사마다 말하지 못하는 것(cannotSay)을 함께 적고, 견줄 것이 없던 항목은 NOT_CHECKED, 돌지 못한 검사는 ERROR로 남긴다. 둘 다 맞음으로 세지 않는다.
- MATCH는 검사와 표마다 한 줄로 모은다. count = 그 검사가 본 칸이나 문장 가운데 발견이 하나도 없던 것의 수. 다른 줄의 count는 1이다. 결과별 count의 합이 실행 줄의 counts다.
- designStatus: CONFIRMED main의 DDL이 된 설계 / UNKNOWN 아직 가르지 못함(2~4차 초안과 확정의 목록이 오면 바꾼다). foundBy는 늘 RULE이다. AI의 의견은 여기에 넣지 않는다.
- 커밋하지 않은 변경이 있으면 멈춘다. 어느 커밋을 봤는지 적을 수 없다. id에는 값·줄·커밋이 없어 같은 발견이 재검증 때 이어진다."""
import collections, contextlib, hashlib, importlib, io, json, os, platform, re, subprocess, sys, tempfile, time, traceback
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(os.path.dirname(HERE)); GEN = ROOT + '/tools/pdfgen'
for p in ('testdata', 'util', 'ddl'): sys.path.insert(0, f'{GEN}/{p}')
OUT = ROOT + '/docs/검토기록'
DOMAIN = dict(MBR='회원', PRD='상품', ORD='주문', PAY='결제', INV='재고', DLV='배송', CLM='고객 지원', PRM='마케팅·전시', SCM='공급·정산', SYS='운영 기반')
WATCHED = ('tools/pdfgen', 'tools/audit', 'db/migration', 'backend/src/main', 'docs')
git = lambda *a: subprocess.run(['git', '-c', 'core.quotepath=off', *a], cwd=ROOT, capture_output=True, text=True, check=True).stdout


def finding(check, item, table='', column='', result='MISMATCH', evidence=(), note='', status='CONFIRMED', sides=('DOC', 'FILE'), who=None):
    """who: 표가 없을 때 무엇에 대한 발견인지(정책 키 등). id에 들어간다"""
    return dict(id='|'.join((check, table, column or who or '', item, ','.join(sides))), area=None, check=check, item=item, sides=[x.split(':')[0] for x in sides], target=dict(domain=table.split('_')[0], table=table, column=column), evidence=[dict(side=sides[-1].split(':')[0], **e) if 'side' not in e else e for e in evidence if e],
                designStatus=status, result=result, count=1, foundBy='RULE', severity=None, impact=None, options=[], note=note[:500])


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

    def columns(s):
        """검사가 보는 대상: 표마다 칸 이름들과 표 자신('')"""
        d = collections.defaultdict(set); [d[t].add(c) for t, c in s.at]; return d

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
    said = o.getvalue(); out = []
    for doc, kind, table, col, a, b in rows:
        if kind == 'SQL로 옮기지 않은 문장': continue      # constraints가 센다. 같은 것을 두 번 세지 않는다
        known = kind.startswith('공통 컬럼 설명'); src = 'tools/pdfgen' if doc == '설계 원본' else paths.get(doc.split(' ')[0]) or paths.get(doc.replace('ERD ', '전체_ERD.'))
        side = 'DESIGN' if doc == '설계 원본' else 'ERD' if 'ERD' in doc or '.mmd' in doc else 'DOC'
        out.append(finding('documents', kind, table, col, 'KNOWN' if known else 'MISMATCH', [dict(side=side, path=src or doc, line=None, value=a), L.ddl(table, col, b)], '공통 칸의 설명은 생성기가 한 문장으로 적는다 (IM-14 A)' if known else '', sides=(f'{side}:{doc}', 'FILE'), who=a[:60]))
    for dom, k in re.findall(r'([가-힣]+) (\d+)', re.search(r'없는 테이블: (.*?) \(모두', said).group(1)): out.append(finding('documents', '견줄 DDL이 없는 2~4차 테이블', result='NOT_CHECKED', note=f'{dom} {k}개', status='UNKNOWN', who=dom))
    return L.columns(), out


def policies(L):
    """공통코드 시드의 정책값과 앱·프로시저가 읽는 키"""
    import codes, policy_check
    err, unread, head = policy_check.check(codes.collect()[0]); err = [e for e in err if not e.startswith('AI_POLICY.')]      # AI 정책은 V29에 따로 있어 이 모음에 없다
    out = [finding('policies', '정책값과 코드', evidence=[dict(path='backend/src/main/java/com/shop/common/code/PolicyKey.java', line=None, value='')], note=e, sides=('DESIGN', 'CODE'), who=e.split(':')[0]) for e in err + unread]
    return {'': set(range(int(re.search(r'시드 정책값 (\d+)', head).group(1))))}, out + [finding('policies', 'AI 정책값', result='NOT_CHECKED', sides=('DESIGN', 'CODE'), who='AI_POLICY', note='이 검사가 읽는 시드 모음에 AI_POLICY가 없다. verify.py가 따로 견준다')]


def mysql_rules(L):
    """MySQL에서 만들 수 없는 설계: 64자 넘는 이름, Oracle 타입, 파티션과 FK, 자동 증가 칸의 CHECK, FK 칸의 인덱스"""
    import mysql
    with contextlib.redirect_stderr(io.StringIO()) as e, contextlib.redirect_stdout(io.StringIO()) as o: n = mysql.check_all()
    ls = [x.strip() for x in (e.getvalue() + o.getvalue()).split('\n') if x.strip() and '경고' not in x]
    if n and not ls: raise RuntimeError(f'경고 {n}개의 내용을 읽지 못함')
    def one(x): m = re.search(r'\b([A-Z]+_[A-Z0-9_]+)(?:\.([A-Z0-9_]+))?', x); t, c = (m.group(1), m.group(2) or '') if m else ('', ''); return finding('mysql', re.sub(r'.*?: ', '', x, count=1).split('`')[0].strip()[:40] or 'MySQL에서 만들 수 있나', t, c, evidence=[L.ddl(t, c)], note=x, sides=('DESIGN', 'MYSQL'), who=x[:60])
    return L.columns(), [one(x) for x in ls]


def constraints(L):
    """정의서의 규칙 문장이 무엇이 되었나. DB가 막지 못해 앱·배치에 맡긴 것은 구현됐는지 이 검사가 알 수 없다"""
    for m in ('gen', 'model'): sys.modules.pop(m, None)
    G = importlib.import_module('gen'); g = G.Gen(); seen, out = collections.defaultdict(set), []
    with tempfile.TemporaryDirectory() as d, contextlib.redirect_stdout(io.StringIO()): g.run(d)
    for pre in g.need:
        for sect, kv in g.need[pre].items():
            for k, text in kv.items():
                to = g.side[pre][sect].get(k); s = re.sub(r'\s+', ' ', G.clean(text)); t = k[0]; seen[t].add(str(k[-1]))
                if to is None: out.append(finding('constraints', 'SQL로 옮기지 않은 규칙 문장', t, str(k[-1]), evidence=[L.ddl(t)], note=s, sides=('DESIGN', 'FILE'))); continue
                for x in to:
                    if isinstance(x, tuple) and x[0] in ('APP', 'BATCH'): out.append(finding('constraints', '앱이 막아야 하는 규칙' if x[0] == 'APP' else '매일 검증이 찾아야 하는 규칙', t, str(k[-1]), 'NOT_CHECKED', [L.ddl(t)], re.sub(r'\s+', ' ', G.clean(x[1])), sides=('DESIGN', 'CODE')))
    return seen, out


CHECKS = [('documents', 'SCHEMA_MATCH', '설계 원본·정의서·ERD와 DDL', documents, '문서끼리 같은지만 본다. 설계가 알맞은지, PDF가 다시 만들어졌는지는 보지 않는다'),
          ('policies', 'POLICY_MATCH', '정책값과 코드', policies, '키, 단위, 허용 범위만 본다. 값이 업무에 맞는지, 정책 문장끼리 부딪히는지는 보지 않는다'),
          ('mysql', 'INTEGRITY', 'MySQL에서 만들 수 있는 설계인가', mysql_rules, '실제로 만들어 보지는 않는다. 그것은 DB 시험이 한다'),
          ('constraints', 'INTEGRITY', '규칙 문장이 DB 제약이 되었나', constraints, '앱과 매일 검증에 맡긴 규칙이 정말 구현됐는지 모른다. 잠금 순서와 교착도 보지 않는다')]


def known():
    """사람이 "알고 둔 차이"로 정한 것: id, 까닭, 정한 사람, 날짜. 커밋으로만 바뀐다"""
    rows = [l.rstrip('\n').split('\t') for l in open(HERE + '/known.tsv', encoding='utf-8') if l.strip() and not l.startswith('#')]
    for r in rows: assert len(r) == 4 and all(r), f'known.tsv의 칸이 비었음: {r}'
    return {r[0]: r[1:] for r in rows}


def run(checks=CHECKS):
    """seen = {표: 본 대상들}. 발견이 붙은 대상을 뺀 나머지의 수가 MATCH다"""
    L = Lines(); know = known(); done, found = [], []
    for key, area, label, f, cannot in checks:
        t = time.time(); row = dict(check=key, area=area, label=label, status='DONE', cannotSay=cannot)
        try:
            seen, fs = f(L); hit = {(x['target']['table'], x['target']['column']) for x in fs}
            for tb, cs in sorted(seen.items()):
                n = len(cs) - sum((tb, c) in hit for c in cs) if tb else max(0, len(cs) - sum(x['result'] == 'MISMATCH' for x in fs))
                if n: fs.append(finding(key, '맞음', tb, result='MATCH', sides=('ALL',)) | dict(count=n))
        except Exception as x: fs = [finding(key, '검사가 돌지 못함', result='ERROR', note=f'{type(x).__name__}: {x}', sides=('TOOL',))]; row['status'] = 'ERROR'; traceback.print_exc()
        ids = collections.Counter()
        for x in fs:
            x['area'] = area; ids[x['id']] += 1
            if ids[x['id']] > 1: x['id'] += f"|{ids[x['id']]}"
            if x['id'] in know and x['result'] == 'MISMATCH': x['result'] = 'KNOWN'; x['note'] = f"{know[x['id']][0]} ({know[x['id']][1]}, {know[x['id']][2]})"
        done.append(row | dict(counts=count(fs), seconds=round(time.time() - t, 1))); found += fs
    return done, found


def count(fs): return {r: sum(x['count'] for x in fs if x['result'] == r) for r in ('MATCH', 'MISMATCH', 'KNOWN', 'NOT_CHECKED', 'ERROR')}


def tables(L):
    """설계 원본에 있는 표 모두. DDL이 없는 2~4차 표와 발견이 없는 표도 넣는다"""
    import phase_plan; made = L.columns(); src = open(GEN + '/util/mysql.py', encoding='utf-8').read(); out = {}
    for d in re.findall(r"\('[^']+', '(\w+)'\)", src[src.index('def check_all'):]):
        sys.path.insert(0, f'{GEN}/{d}'); sys.modules.pop('data', None)
        try:
            import mysql
            for t in importlib.import_module('data').T:
                n = t['t']; w = n in made; out.setdefault(n, dict(table=n, label=t.get('ko') or t.get('nm') or '', domain=n.split('_')[0], domainNm=DOMAIN.get(n.split('_')[0], ''), phase=1 if n not in phase_plan.PLAN else int(phase_plan.PLAN[n][0]), columnCnt=len(made[n]) - 1 if w else None, hasDdl=w, designStatus='CONFIRMED' if w else 'UNKNOWN'))
        finally: sys.path.pop(0); sys.modules.pop('data', None)
    assert not set(made) - set(out), f'설계 원본에 없는 표: {sorted(set(made) - set(out))}'
    return [out[k] for k in sorted(out)]


def version():
    """검사 코드가 바뀌면 달라진다. 결과가 달라진 까닭이 설계인지 검사인지 가른다"""
    h = hashlib.sha256()
    for f in sorted(git('ls-files', 'tools/audit', 'tools/pdfgen/ddl', 'tools/pdfgen/util').split()):
        if f.endswith(('.py', 'known.tsv')): h.update(open(f'{ROOT}/{f}', 'rb').read())
    return h.hexdigest()[:8]


def write(out, trigger='COMMIT', where=None):
    beg = time.strftime('%Y-%m-%dT%H:%M:%S%z'); checks, found = run(); L = Lines(); ts = tables(L); c = git('rev-parse', 'HEAD').strip(); os.makedirs(out, exist_ok=True)
    import code_index; used = code_index.usages(L.columns()); seq, pairs, lost = code_index.locks(L.columns()); n_tx = collections.Counter(o['table'] for x in seq for o in x['order']); n_pair = collections.Counter(t for x in pairs for t in x['tables']); [t.update(lockTransactions=n_tx[t['table']], lockCandidates=n_pair[t['table']]) for t in ts]; line = lambda x: json.dumps(x, ensure_ascii=False, separators=(',', ':')) + '\n'; body = {n: ''.join(map(line, xs)) for n, xs in ((f'findings-{c[:8]}.jsonl', found), (f'tables-{c[:8]}.jsonl', ts), (f'locks-{c[:8]}.jsonl', [dict(kind='TRANSACTION', **x) for x in seq] + [dict(kind='OPPOSITE_ORDER', result='CANDIDATE', **x) for x in pairs]), (f'usages-{c[:8]}.jsonl', used))}
    for n, b in body.items(): open(f'{out}/{n}', 'w', encoding='utf-8').write(b)
    sha = {n: 'sha256:' + hashlib.sha256(b.encode()).hexdigest() for n, b in body.items()}; f = out + '/runs.jsonl'; old = [json.loads(l) for l in open(f, encoding='utf-8')] if os.path.exists(f) else []; v = max(int(re.search(r'\d+', x).group()) for x in os.listdir(ROOT + '/db/migration'))
    row = dict(runId=f"{c[:8]}-{1 + sum(x['commit'] == c for x in old)}", commit=c, committedAt=git('log', '-1', '--format=%cI').strip(), startedAt=beg, endedAt=time.strftime('%Y-%m-%dT%H:%M:%S%z'), checkVersion=version(), trigger=trigger, environment=where or f'{platform.system()} {platform.machine()}, DB 없이 저장소 파일만',
               scope=dict(tables=sum(t['hasDdl'] for t in ts), tablesWithoutDdl=sum(not t['hasDdl'] for t in ts), phases=sorted({t['phase'] for t in ts if t['hasDdl']}), migration=str(v), note='DDL이 없는 2~4차 표는 견주지 못함'), checks=checks, counts=count(found), status='ERROR' if any(x['status'] == 'ERROR' for x in checks) else 'DONE',
               findingsFile=list(body)[0], findingsHash=sha[list(body)[0]], tablesFile=list(body)[1], tablesHash=sha[list(body)[1]], locksFile=list(body)[2], locksHash=sha[list(body)[2]], usagesFile=list(body)[3], usagesHash=sha[list(body)[3]], blind=code_index.BLIND, locks=dict(transactions=len(seq), oppositeOrder=len(pairs), withoutCommonFirst=sum(not (x['commonFirst'] or x['commonFirstMaybe']) for x in pairs), skipped=lost), notice='셀 수 있는 것만 본 결과다. 여기에 없다고 안전하다는 뜻이 아니다.')
    open(f, 'a', encoding='utf-8').write(line(row)); return row


if __name__ == '__main__':
    dirty = [l for l in git('status', '--porcelain', '--', *WATCHED).split('\n') if l and 'docs/검토기록/' not in l]
    if dirty: sys.exit('커밋하지 않은 변경이 있어 기준 커밋을 적을 수 없음:\n' + '\n'.join(dirty[:10]))
    row = write(sys.argv[1] if len(sys.argv) > 1 else OUT, where=os.environ.get('AUDIT_WHERE'))
    for c in row['checks']: print(c['check'], c['status'], c['counts'], c['seconds'], '초')
    print('모두', row['counts'], row['environment']); sys.exit(2 if row['status'] == 'ERROR' else 1 if row['counts']['MISMATCH'] else 0)
