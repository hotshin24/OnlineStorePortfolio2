# 1차 DDL 적재 검증 (구현 2단계, IM-5 A). 임시 MySQL 8.4 컨테이너 하나에서 아래 4가지를 차례로 하고 결과를 찍는다.
#   ⓪ 컨테이너를 띄우기 전에 정책 키 대조 (구현 IM-966 B, ddl/policy_check.py): 시드·뒤 차수 목록 쪽 잘못은 실패, 앱이 아직 읽지 않는 키는 경고. --static이면 ⓪과 생성기 출력 비교만 하고 끝낸다
#   ① ddl/gen.py가 만든 V1~V12와 ddl/seed.py가 만든 V13(기준 데이터 시드, IM-28 A)을 순서대로 실행 (오류 0이어야 함).
#      이어서 ddl/codes.py가 만든 공통코드 시드 V18~V25 (구현 IM-567 A).
#      저장소 db/migration/의 파일이 지금 생성기 출력과 다르면 경고(다시 만들지 않은 것)
#   ② 테스트 데이터(testdata/gen.py build())를 INSERT로 넣음. FK 순서와 상관없이 넣으려고 FOREIGN_KEY_CHECKS = 0 (오류 0).
#      시드가 이미 넣은 행은 건너뛰고, DB 행이 테스트 행과 같은지 모든 컬럼을 <=>로 대조한다 (IM-29 A)
#   ③ 고아 행 검사: DB에 걸린 FK마다 부모 없는 자식 행 수 (모두 0)
#   ④ 위반 사례: ddl/neg/neg_<접두어>.sql의 사례마다 트랜잭션 안에서 실행하고 되돌림. 모든 사례가 기대한 제약 위반으로 거부돼야 한다.
#      거부되지 않으면 "통과됨"(0행이면 대상 행이 없어 시험이 안 된 것), 다른 제약에 걸리면 "다른 제약에 걸림"으로 표시하고 종료 코드 1.
# 위반 사례 파일 형식: "-- 번호 설명 [기대 제약 이름]" 줄 다음에 SQL 문 한 개 이상(한 줄에 문 하나, ;로 끝남). 앞 사례의 결과에 기대지 않는다.
#   기대 제약 이름은 CHECK·UK·FK 이름(NOT NULL이면 컬럼 이름)이고, 실제로 걸린 제약과 다르면 실패다(다른 CHECK에 먼저 걸리면 의도한 제약을 시험하지 못한 것).
#   첫 사례 앞에 "-- 준비" 줄이 있으면 그 아래 문장을 사례마다 먼저 넣는다(모두 성공해야 함, neg_AI.sql).
#   --fill: 기대 이름이 없는 사례에 지금 걸린 제약 이름을 적는다(새 사례를 더한 뒤 한 번, 적힌 이름이 설명과 맞는지 눈으로 본다).
# 컨테이너는 db/conf/my.cnf(로컬 DB와 같은 설정)로 띄우고 끝나면 지운다. --keep이면 남긴다(이름 shop-verify, DB verify).
# 사용: python3 tools/pdfgen/ddl/verify.py [--static] [--keep] [--detail] [--fill] [--only MBR,PRD]
import os, re, sys, json, time, secrets, subprocess, tempfile
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
sys.path.insert(0, HERE)
sys.path.append(os.path.join(os.path.dirname(HERE), 'testdata'))  # testdata/gen.py는 ddl/gen.py와 이름이 겹쳐 따로 읽는다
from gen import Gen
import seed as SEED
import codes as CODES  # 공통코드 시드 V18~V25 (구현 IM-567 A)
import policy_check as PCHK  # 정책 키 대조 (구현 IM-966 B)
import importlib.util
_spec = importlib.util.spec_from_file_location('td_gen', os.path.join(os.path.dirname(HERE), 'testdata', 'gen.py'))
TD = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(TD)

NAME, DB, IMAGE = 'shop-verify', 'verify', 'mysql:8.4'
NEG = os.path.join(HERE, 'neg')
# 제약 위반으로 보는 오류: CHECK 3819, 중복 1062, FK 1452·1451, NOT NULL 1048, 기본값 없음 1364. 그 밖(문법 1064 등)은 사례 SQL 오류라 실패로 센다
CONSTRAINT_ERR = {'3819', '1062', '1452', '1451', '1048', '1364'}
ORDER = ['MBR', 'PRD', 'INV', 'ORD', 'PAY', 'DLV', 'CMM', 'ADM', 'BAT', 'SYS', 'WMS', 'AI']


PREP = {}  # {접두어: 사례마다 먼저 넣는 준비 문장}


class My:
    def __init__(self, pw): self.pw = pw

    def run(self, sql, db=DB, force=False):
        cmd = ['docker', 'exec', '-i', '-e', f'MYSQL_PWD={self.pw}', NAME, 'mysql', '-uroot', '-N', '--default-character-set=utf8mb4']
        if force: cmd.append('--force')
        if db: cmd.append(db)
        r = subprocess.run(cmd, input=sql.encode('utf-8'), capture_output=True)
        err = [l for l in r.stderr.decode('utf-8', 'replace').splitlines() if not l.startswith('mysql: [Warning]')]
        return r.stdout.decode('utf-8', 'replace'), err


def start():
    pw = secrets.token_hex(12)
    subprocess.run(['docker', 'rm', '-f', '-v', NAME], capture_output=True)
    subprocess.run(['docker', 'run', '-d', '--name', NAME, '-e', f'MYSQL_ROOT_PASSWORD={pw}', '-e', 'TZ=Asia/Seoul',
                    '-v', os.path.join(ROOT, 'db', 'conf', 'my.cnf') + ':/etc/mysql/conf.d/shop.cnf:ro', IMAGE], check=True, capture_output=True)
    m = My(pw)
    for _ in range(90):
        # 이미지가 초기화하며 잠깐 띄우는 서버는 skip_networking이 켜져 있다. 거기에 닿으면 다시 켜지며 만든 DB를 잃는다 (17번이 찾음)
        out, err = m.run('SELECT 1 FROM DUAL WHERE @@skip_networking = 0;', db=None)
        if out.strip() == '1': break
        time.sleep(2)
    else: sys.exit('컨테이너가 준비되지 않음: docker logs ' + NAME)
    _o, err = m.run(f'CREATE DATABASE {DB};', db=None)
    if err: sys.exit(f'검증 DB를 만들지 못함: {err[:2]}')
    return m


def rows_sql(tables):
    data, warn = TD.build()
    _, skip = SEED.seed_rows(data)
    out, n, match = ['SET NAMES utf8mb4;', 'SET FOREIGN_KEY_CHECKS = 0;'], 0, []
    for _, t, d in data:
        if t['t'] not in tables: continue
        for i, (row, _) in enumerate(d):
            if (t['t'], i) in skip:  # 시드 행은 V13이 넣고, 상태 칸은 덮어쓴 뒤 테스트 행과 대조 (IM-80 B)
                u = SEED.state_updates(t, row)
                if u: out.append(u)
                match.append(SEED.match_sql(t, row)); continue
            out.append(SEED.insert(t, row)); n += 1
    out.append('SET FOREIGN_KEY_CHECKS = 1;')
    return '\n'.join(out) + '\n', n, warn, match


def orphan_sql(m):
    out, _ = m.run(f"SELECT k.CONSTRAINT_NAME, k.TABLE_NAME, k.COLUMN_NAME, k.REFERENCED_TABLE_NAME, k.REFERENCED_COLUMN_NAME, k.ORDINAL_POSITION "
                   f"FROM information_schema.KEY_COLUMN_USAGE k WHERE k.TABLE_SCHEMA = '{DB}' AND k.REFERENCED_TABLE_NAME IS NOT NULL "
                   f"ORDER BY k.CONSTRAINT_NAME, k.ORDINAL_POSITION;")
    fks = {}
    for ln in out.splitlines():
        name, t, c, rt, rc, _ = ln.split('\t')
        fks.setdefault(name, [t, rt, []])[2].append((c, rc))
    q = []
    for name, (t, rt, pairs) in sorted(fks.items()):
        nn = ' AND '.join(f'c.{c} IS NOT NULL' for c, _ in pairs)
        on = ' AND '.join(f'p.{rc} = c.{c}' for c, rc in pairs)
        q.append(f"SELECT '{name}', COUNT(*) FROM {t} c WHERE {nn} AND NOT EXISTS (SELECT 1 FROM {rt} p WHERE {on});")
    return '\n'.join(q) + '\n', len(fks)


def neg_cases(pre):
    p = os.path.join(NEG, f'neg_{pre}.sql')
    if not os.path.exists(p): return []
    cases, cur, prep = [], None, None
    for ln in open(p, encoding='utf-8').read().splitlines():
        m = re.match(r'--\s*(\d+)\s+(.*?)(?:\s+\[(\w+)\])?\s*$', ln)
        if m: cur = [m.group(1), m.group(2), [], m.group(3)]; cases.append(cur); continue
        if ln.strip() == '-- 준비': prep = []; continue
        if ln.strip() and not ln.startswith('--') and prep is not None and not cur: prep.append(ln.strip()); continue
        if ln.strip() and not ln.startswith('--'):
            assert cur, f'{p}: 사례 머리 줄 전에 SQL'
            cur[2].append(ln.strip())
    PREP[pre] = prep or []
    return cases


def cname(code, msg):
    # 오류 문구에서 걸린 제약 이름을 꺼낸다
    pat = {'3819': r"Check constraint '(\w+)'", '1062': r"for key '(?:\w+\.)?(\w+)'", '1452': r'CONSTRAINT `(\w+)`',
           '1451': r'CONSTRAINT `(\w+)`', '1048': r"Column '(\w+)'", '1364': r"Field '(\w+)'"}.get(code)
    mm = re.search(pat, msg) if pat else None
    return mm.group(1) if mm else None


def fill(pre, res):
    p = os.path.join(NEG, f'neg_{pre}.sql')
    got = {no: cname(*hit) for no, desc, hit, rc, exp in res if hit and not exp and cname(*hit)}
    if not got: return 0
    out = []
    for ln in open(p, encoding='utf-8').read().split('\n'):
        m = re.match(r'--\s*(\d+)\s', ln)
        if m and m.group(1) in got and not re.search(r'\[\w+\]\s*$', ln): ln = ln.rstrip() + f' [{got[m.group(1)]}]'
        out.append(ln)
    open(p, 'w', encoding='utf-8').write('\n'.join(out))
    return len(got)


def run_neg(m, pre, cases):
    # 한 세션에서 --force로 모두 실행하고, 오류 줄 번호로 사례를 찾는다
    lines, span = ['SET NAMES utf8mb4;', 'SET FOREIGN_KEY_CHECKS = 1;'], []
    for no, desc, stmts, _ in cases:
        lines.append('START TRANSACTION;')
        p0 = len(lines) + 1
        lines += PREP.get(pre, [])
        a = len(lines) + 1
        lines += stmts
        lines.append(f"SELECT CONCAT('#CASE|{no}|', ROW_COUNT());")
        lines.append('ROLLBACK;')
        span.append((no, desc, a, len(lines), _, p0))
    out, err = m.run('\n'.join(lines) + '\n', force=True)
    errs = {}
    for e in err:
        mm = re.match(r'ERROR (\d+) \(\w+\) at line (\d+): (.*)', e)
        if mm: errs[int(mm.group(2))] = (mm.group(1), mm.group(3))
    rc = {l.split('|')[1]: l.split('|')[2] for l in out.splitlines() if l.startswith('#CASE')}
    res = []
    for no, desc, a, b, exp, p0 in span:
        bad = [errs[i] for i in range(p0, a) if i in errs]
        if bad: res.append((no, desc, ('준비', '준비 행이 거부됨: ' + bad[0][1]), None, exp)); continue
        hit = [errs[i] for i in range(a, b + 1) if i in errs]
        res.append((no, desc, hit[0] if hit else None, rc.get(no), exp))  # hit[0][0]이 CONSTRAINT_ERR 밖이면 사례 SQL 오류
    return res


def main():
    # 작업 계정의 권한 파일이 V 파일과 어긋나면 정기 작업이 권한 오류로 실패한다. DB를 띄우기 전에 본다 (STB-117)
    if subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), 'priv.py'), '--tsv', '--check']).returncode: sys.exit(1)
    keep = '--keep' in sys.argv
    detail = '--detail' in sys.argv  # 거부된 사례도 오류 번호·문구를 찍는다
    do_fill = '--fill' in sys.argv
    only = None
    if '--only' in sys.argv: only = sys.argv[sys.argv.index('--only') + 1].split(',')
    g = Gen()
    with tempfile.TemporaryDirectory() as d:
        files, counts = g.run(d)
    seed_sql, nseed, _ = SEED.build()
    files = list(files) + [(SEED.FILE, seed_sql)]
    _cg, _cc, _ = CODES.collect()
    files += list(CODES.files(_cg, _cc).items())  # V14~V17(프로시저·이벤트)은 손으로 쓴 파일이라 넣지 않는다
    files += list(CODES.ai_files(_cg).items())  # AI 공통코드 V29
    _cg = CODES.ai_collect(_cg)[3]
    tail_sql, ntail = SEED.build_tail(); files.append((SEED.TAIL_FILE, tail_sql)); nseed += ntail
    for hf in SEED.HAND_FILES:  # 손으로 쓴 V31, V37: 작업 행 때문에 넣는다(프로시저는 여기서 부르지 않음)
        hand_sql = open(os.path.join(ROOT, 'db', 'migration', hf), encoding='utf-8').read(); nseed += SEED.hand_check(hand_sql, hf); files.append((hf, hand_sql))
    # 손으로 쓴 V47은 CHECK를 더한다: 빼면 거절 사례가 옛 규칙을 시험한다 (STB-126)
    # 손으로 쓴 V48은 공통코드의 화면 수정 여부를 바꾼다: 빼면 시드 대조가 다르게 나온다 (STB-127)
    # 손으로 쓴 V46은 할인 한도 표와 칸, CHECK를 더한다 (STB-123)
    # 손으로 쓴 V44는 CHECK를 바꾼다: 빼면 거절 사례가 옛 규칙을 시험한다 (STB-109)
    for hn in ('V32__code_remote_area.sql', 'V44__inv_transfer_arrival_hold.sql', 'V45__sys_ai_run_not_started.sql', 'V47__ord_auto_purchase_confirm_due.sql', 'V48__stock_policy_edit_lock.sql', 'V46__prd_discount_limit.sql'): files.append((hn, open(os.path.join(ROOT, 'db', 'migration', hn), encoding='utf-8').read()))
    files.sort(key=lambda f: int(re.match(r'V(\d+)', f[0]).group(1)))
    differ = 0
    for name, sql in files:  # 저장소 파일이 생성기 출력과 같은지
        p = os.path.join(ROOT, 'db', 'migration', name)
        if not os.path.exists(p) or open(p, encoding='utf-8').read() != sql: differ += 1; print(f'[경고] db/migration/{name}이 지금 생성기 출력과 다름 (다시 만들지 않음)')
    tables = set(counts)
    perr, unread, head = PCHK.check(_cg)
    print(f'⓪ 정책 키 대조: {head}, 오류 {len(perr)}, 읽는 곳 없음 {len(unread)}')
    for e in perr: print('    ×', e)
    for e in unread: print('    [경고]', e)
    fail = int(bool(perr))
    if '--static' in sys.argv:
        print(f'생성기 출력과 다른 저장소 파일 {differ}개 / {len(files)}개'); sys.exit(1 if fail or differ else 0)
    m = start()
    try:
        print(f'[MySQL] {m.run("SELECT VERSION(), @@time_zone, @@character_set_server, @@lower_case_table_names;", db=None)[0].strip()}')
        # ① DDL
        for name, sql in files:
            _, err = m.run(sql)
            print(f'① {name}: ' + ('오류 ' + str(len(err)) if err else '오류 0'))
            for e in err[:5]: print('   ', e)
            fail += bool(err)
        out, _ = m.run(f"SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = '{DB}'; "
                       f"SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = '{DB}';")
        nt, nf = out.split()
        print(f'   테이블 {nt}개 (생성기 {len(tables)}), FK {nf}개')
        # ② 테스트 데이터
        sql, n, warn, match = rows_sql(tables)
        _, err = m.run(sql, force=True)
        print(f'② 테스트 데이터 {n}행: 오류 {len(err)}' + (f' (생성기 경고 {len(warn)})' if warn else ''))
        for e in err[:10]: print('   ', e)
        fail += bool(err)
        out, err = m.run('\n'.join(match))
        diff = [l for l in out.splitlines() if not l.endswith('\t1')]
        print(f'   시드 행 {len(match)}개 (V13·V30·V31·V37 {nseed}행) 중 테스트 행과 다른 행 {len(diff)}' + (f', 오류 {len(err)}' if err else ''))
        for l in diff[:10]: print('   ', l)
        fail += bool(diff or err or len(match) != nseed)
        # ③ 고아 행
        q, nfk = orphan_sql(m)
        out, err = m.run(q)
        bad = [l for l in out.splitlines() if not l.endswith('\t0')]
        print(f'③ 고아 행: FK {nfk}개 중 고아 행 있는 FK {len(bad)}' + (f', 오류 {len(err)}' if err else ''))
        for l in bad: print('   ', l)
        fail += bool(bad or err)
        # ④ 위반 사례
        tot = ok = 0
        for pre in ORDER:
            if only and pre not in only: continue
            cases = neg_cases(pre)
            if not cases: continue
            res = run_neg(m, pre, cases)
            if do_fill:
                k = fill(pre, res)
                if k: print(f'   {pre} 기대 제약 이름 {k}개를 적음 (neg_{pre}.sql)'); cases = neg_cases(pre); res = run_neg(m, pre, cases)
            good = []
            for no, desc, hit, rc, exp in res:
                got = cname(*hit) if hit and hit[0] in CONSTRAINT_ERR else None
                if got and exp and got == exp: good.append(no)
                if detail and got: print(f'    {"○" if got == exp else "×"} {no} {desc}: {hit[0]} {got}' + ('' if got == exp else f' (기대 {exp or "없음"})'))
                if got and got == exp: continue
                if got: why = f'다른 제약에 걸림 {got} (기대 {exp})' if exp else f'기대 제약 이름 없음 (걸린 제약 {got}, --fill로 적음)'
                elif hit: why = f'사례 SQL 오류 {hit[0]} {hit[1][:120]}'
                else: why = '대상 행 없음 (0행)' if rc == '0' else f'통과됨 ({rc}행)'
                if not detail or not got: print(f'    × {no} {desc}: {why}')
            tot += len(res); ok += len(good)
            print(f'④ {pre} 위반 사례 {len(good)}/{len(res)} 기대한 제약에서 거부')
        fail += (ok != tot)
        print(f'합계: 위반 사례 {ok}/{tot} 기대한 제약에서 거부, ' + ('모두 통과' if not fail else f'실패 항목 {fail}'))
    finally:
        if keep: print(f'컨테이너 {NAME} 남김 (DB {DB}). 지우기: docker rm -f -v {NAME}')
        else: subprocess.run(['docker', 'rm', '-f', '-v', NAME], capture_output=True)
    sys.exit(1 if fail else 0)


if __name__ == '__main__':
    main()
