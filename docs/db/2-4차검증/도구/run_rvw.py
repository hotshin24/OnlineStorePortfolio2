# 상품평(V90~V99)을 1차와 2차가 든 MySQL에 넣어 본다. 23번의 독립 확인.
#   ① V89까지 + 테스트 데이터  ② V90부터 하나씩: 앞에 있던 표의 칸·자료·제약이 그대로인가  ③ 여섯 표의 제약 대조 (check_real.py check_rvw)
# 1번이 준 시험 차례나 GitHub에서만 돌린다. 컨테이너 shop-s23만 쓰고 지운다. 사용: python3 run_rvw.py
import os, re, subprocess, sys, tempfile, time
import run_prm as P; from run_prm import V, VN, TS, N, HERE, ROOT, shape, cons, photo, rd

def main():
    fs = [f for f in VN.vfiles() if N.vno(f) < 100]; one = [f for f in fs if N.vno(f) < 50]; mid = [f for f in fs if 50 <= N.vno(f) < 90]; new = [f for f in fs if N.vno(f) >= 90]
    made = {t for f in new for t in re.findall(r'^CREATE TABLE (\w+)', rd(f), re.M)}
    print('커밋 ' + subprocess.run(['git', 'rev-parse', 'HEAD'], capture_output=True, text=True, cwd=ROOT).stdout.strip() + f'\n앞 {len(one) + len(mid)}개, 새 V 파일 {[os.path.basename(f) for f in new]}, 새 테이블 {sorted(made)}')
    with tempfile.TemporaryDirectory() as d:
        for f in one: os.symlink(f, os.path.join(d, os.path.basename(f)))
        rows, *_ = VN.rows_sql(TS.migration_columns(d))
    bad = 0; t0 = time.time(); m = V.start()
    def put(sql, what):
        _o, e = m.run(sql)
        if e: sys.exit(f'시험 무효: {what} 오류 {e[0]}')
    try:
        m.run('SET GLOBAL event_scheduler = OFF;', db=None)
        for f in one: put(rd(f), os.path.basename(f))
        _o, e = m.run(rows, force=True)
        if e: sys.exit(f'시험 무효: 테스트 데이터 오류 {len(e)} {e[0]}')
        put('UPDATE DLV_SHIPMENT_WAYBILL SET COURIER_RATE_ID = NULL, BASE_FREIGHT_AMT = NULL, SURCHARGE_FREIGHT_AMT = NULL, FREIGHT_BEARER_CD = NULL;', '운임 칸 비우기')
        P.clear(m, put, mid)
        for f in mid: put(rd(f), os.path.basename(f))
        s0, c0 = shape(m), cons(m); p0 = photo(m, s0); o0 = {t: P.lines(m, t, s0[t]) for t in P.GROW}; print(f'① 준비 {time.time() - t0:.0f}초, 앞에 있던 표 {len(s0)}개')
        for f in new:
            _o, e = m.run(rd(f)); print(f'② {os.path.basename(f)}: 오류 {len(e)}', *e[:3])
            if e: sys.exit('실패: V 파일이 들어가지 않음. 뒤 단계는 시험 무효')
        s1, c1 = shape(m), cons(m); old = [t for t in s0 if t in s1]; p1 = photo(m, {t: s0[t] for t in old})
        chg = [(t, c) for t in s0 for c in s0[t] if s0[t][c] != s1.get(t, {}).get(c)]; add = [(t, c) for t in old for c in s1[t] if c not in s0[t]]; diff = P.compare(p0, p1); grow = [t for t in diff if t in P.GROW]; lost = {t: len(o0[t] - P.lines(m, t, s0[t])) for t in P.GROW}; print('   옛 행 중 바뀌거나 없어진 것', lost); bad += any(lost.values())
        print(f'   자료가 달라진 표 {[(t, p0[t].split("|")[0], p1.get(t, "없음").split("|")[0]) for t in diff]}, 바뀌거나 없어진 칸 {chg[:5]}, 더해진 칸 {add[:5]}, 없어진 제약 {sorted(c0 - c1)[:5]}, 새 테이블 {len(set(s1) - set(s0))}')
        bad += bool(set(diff) - set(grow)) + bool(chg) + bool(c0 - c1) + (set(s1) - set(s0) != made)
        t = time.time(); r = subprocess.run([sys.executable, os.path.join(HERE, 'check_real.py'), new[0], '--run', f'docker exec -i -e MYSQL_PWD={m.pw} {V.NAME} mysql -uroot {V.DB}', 'check_rvw'], capture_output=True, text=True)
        print(f'③ 실제 DB 대조 {time.time() - t:.0f}초\n' + r.stdout + r.stderr[-800:]); bad += r.returncode != 0
    finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
    print(f'끝: {"모두 맞음" if not bad else f"다른 곳 {bad}"}, 모두 {time.time() - t0:.0f}초'); return bool(bad)
if __name__ == '__main__': sys.exit(main())
