# 시험 D-3: check_diff.py가 만든 행을 실제 MySQL에 하나씩 넣어, 23번의 판정·SQLite 모형·MySQL이 같은지 본다.
# 1번이 준 시험 차례 안에서만 돌린다. 시험용 새 DB에만 쓴다. 행은 모두 되돌린다(ROLLBACK).
# 사용: python3 check_real.py <V 파일> --sql <폴더>                       SQL만 만든다 (DB 없음)
#       python3 check_real.py <V 파일> --run "<mysql 명령>"               예: "docker exec -i shop-s23 mysql -uroot -p... shop"
# FK 확인은 끈다. 여기서 보는 것은 CHECK와 생성 칸뿐이다. FK와 UK는 다른 시험(M-5, M-6)이 본다.
import os, re, shlex, sqlite3, subprocess, sys
V = sys.argv[1]; MODE, ARG = sys.argv[2], sys.argv[3]; SETS = sys.argv[4:] or ['check_diff']   # 견줄 묶음: check_prm check_prm2 check_prm3도 됨
sys.argv = [sys.argv[0], V]                                   # check_diff가 같은 파일을 읽게 한다
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); sys.dont_write_bytecode = True
import glob, importlib
TABLES = []
for x in SETS: importlib.import_module(x); import check_diff as C; TABLES += C.TABLES
SRC = ''.join(open(f, encoding='utf-8').read() for f in (sorted(glob.glob(V + '/V*.sql')) if os.path.isdir(V) else [V]))
q = lambda v: 'NULL' if v is None else str(v) if isinstance(v, (int, float)) else "'" + v.replace("'", "''") + "'"

def required(t, have):
    """시험이 정하지 않는 필수 칸과 채울 값. 'ROW'는 행 번호(유일하게)"""
    body = re.search(r'CREATE TABLE ' + t + r' \((.*?)\n\) ENGINE', SRC, re.S).group(1); out = {}
    for c, ty, rest in re.findall(r"^  ([A-Z]\w+) ([A-Z]+(?:\([\d,]+\))?)(.*?) COMMENT '", body, re.M):
        if c in have or 'AUTO_INCREMENT' in rest or 'GENERATED' in rest or 'NOT NULL' not in rest or 'DEFAULT' in rest: continue
        m = re.search(r"CHECK \(" + c + r" IN \('([^']+)'", body)
        out[c] = 'ADMIN' if c.endswith('BY_TYPE_CD') else m.group(1) if m else 'ROW' if ty in ('BIGINT', 'INT') else C.T1 if ty.startswith('DATETIME') else C.D1 if ty == 'DATE' else 1 if ty.startswith('DECIMAL') else '1'
    return out

def main():
    cks = C.load(); bad = 0
    for t, rule, dom, bases in TABLES:
        name = {c: c for c in dom}
        if 'REJECT_REASON' in dom: name['REJECT_REASON'] = next(x for x in ('COMPENSATION_REJECTION_REASON_CN', 'COMPENSATION_REJECT_REASON_DESC') if x in SRC)
        extra = required(t, set(name.values())); data = list(bases) + list(C.rows(dom, bases))
        head = f"INSERT INTO {t} ({', '.join([name[c] for c in dom] + list(extra))}) VALUES "
        L = ['SET FOREIGN_KEY_CHECKS = 0; SET NAMES utf8mb4; SET @n = 0;']                    # 행마다 되돌려 UK와 섞이지 않게 한다. 1줄 = 1행이라 오류의 줄 번호가 행 번호다
        for i, r in enumerate(data, 1): L.append(head + '(' + ', '.join([q(r[c]) for c in dom] + [str(i) if v == 'ROW' else q(v) for v in extra.values()]) + '); SET @n = @n + GREATEST(ROW_COUNT(), 0); ROLLBACK;')
        L[1:] = ['START TRANSACTION; ' + x for x in L[1:]]; L += ["SELECT CONCAT('ROWS=', @n);"]
        if MODE == '--sql':
            os.makedirs(ARG, exist_ok=True); open(os.path.join(ARG, t + '.sql'), 'w', encoding='utf-8').write('\n'.join(L) + '\n')
            print(t, '행', len(data), '| 채운 필수 칸', extra); continue
        p = subprocess.run(shlex.split(ARG) + ['--force', '--default-character-set=utf8mb4', '-N'], input='\n'.join(L) + '\n', capture_output=True, text=True)
        err = {}
        for m in re.finditer(r'ERROR (\d+) \(\w+\) at line (\d+): (.*)', p.stderr): err[int(m[2]) - 1] = (int(m[1]), m[3])
        got = re.search(r'ROWS=(\d+)', p.stdout)
        if not got: print(t, '시험 무효: MySQL의 답이 없음', p.stderr[-300:]); bad += 1; continue
        diff, other, names = [], [], {}
        for i, r in enumerate(data, 1):
            mine = C.judge(rule, r); e = err.get(i)
            if e and e[0] != 3819: other.append((i, e)); continue                                    # CHECK가 아닌 오류에 걸리면 그 행은 시험 무효
            if e: k = re.search(r"'(\w+)'", e[1])[1]; names[k] = names.get(k, 0) + 1
            if bool(mine) != bool(e): diff.append((i, mine, e))
        ok = len(data) - len(err); mis = int(got[1]) != ok
        never = [k for k in cks[t] if k not in names and not k.endswith('BY_TYPE_CD')]
        print(f'{t}: 행 {len(data):,}, 들어감 {ok:,}(DB가 셈 {got[1]}), 거절 {len(err):,} | 판정이 다름 {len(diff)}, 시험 무효 {len(other)} | 한 번이라도 걸린 CHECK {len(names)}, 이름이 나오지 않은 것 {never}')
        for x in diff[:5] + other[:5]: print('   ', x)
        bad += len(diff) + len(other) + mis
    print('결과:', 'SQL만 만듦' if MODE == '--sql' else '모두 같음' if not bad else '다른 곳이 있음'); return bool(bad)
if __name__ == '__main__': sys.exit(main())
