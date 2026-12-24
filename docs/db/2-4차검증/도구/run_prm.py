# 할인·쿠폰·회원 제재(V60~V69)를 1차 자료와 배송 2차가 든 MySQL에 넣어 본다. 23번의 독립 확인.
#   ① V59까지 + 1차 테스트 데이터  ② V60 없이 V61을 넣으면 표를 만들기 전에 멈추는가  ③ V60: 회원 등급의 두 칸만 비고 나머지는 그대로인가
#   ④ V61부터 하나씩: 1차 표와 배송 표의 칸·자료·제약이 그대로인가  ⑤ 14개 테이블의 제약 대조 (check_real.py)  ⑦ 배송 4개 테이블의 제약 대조
# 1번이 준 시험 차례 안에서만 돌린다. 컨테이너 shop-s23만 쓰고 지운다. 사용: python3 run_prm.py [--static | --keep]
import os, re, subprocess, sys, tempfile, time
import run_dlv as R; from run_dlv import V, VN, TS, N, HERE, ROOT, GROW, shape, cons, photo, lines
G2 = ('GRADE_COUPON_PACK_ID', 'BIRTHDAY_COUPON_DISCOUNT_POLICY_ID')      # 쿠폰-2 A: 이 두 칸만 비운다
GROW = (*GROW, 'SYS_ADMIN_PERMISSION', 'SYS_ADMIN_ROLE_PERMISSION', 'SYS_BATCH_JOB', 'SYS_NOTIFICATION_TEMPLATE')   # 행만 늘어도 되는 표. 옛 행이 그대로인지는 행으로 견준다
rd = lambda f: open(f, encoding='utf-8').read()

def compare(p, q, ok=()):
    return [t for t in p if p[t] != q.get(t) and t not in ok]

def clear(m, put, files, skip=()):
    """테스트 자료에만 있는 값: 주문 1의 쿠폰 8801 등. 1차 서버와 데모는 쓰지 않는 칸이라 비우고 시작한다 (새 V 파일의 확인 문이 보는 칸, 등급 두 칸은 V60이 비운다)"""
    for tb, col in sorted({x for f in files for x in re.findall(r'EXISTS \(SELECT 1 FROM (\w+) WHERE (\w+) IS NOT NULL', rd(f))}):
        if col in skip: continue
        k = int(m.run(f'SELECT COUNT(*) FROM {tb} WHERE {col} IS NOT NULL;')[0])
        if not k: continue
        off = m.run(f"SELECT c.CONSTRAINT_NAME FROM information_schema.CHECK_CONSTRAINTS c JOIN information_schema.TABLE_CONSTRAINTS t USING (CONSTRAINT_SCHEMA, CONSTRAINT_NAME) WHERE t.TABLE_SCHEMA = '{V.DB}' AND t.TABLE_NAME = '{tb}' AND c.CHECK_CLAUSE LIKE '%{col}%';")[0].split()
        put(''.join(f'ALTER TABLE {tb} ALTER CHECK {x} NOT ENFORCED;' for x in off) + f'UPDATE {tb} SET {col} = NULL WHERE {col} IS NOT NULL;', f'{tb}.{col} 비우기')
        print(f'   준비: {tb}.{col} {k}행을 비움. 그 금액과 짝을 보는 제약 {off}은 이 시험에서 꺼 둠')

def main():
    fs = [f for f in VN.vfiles() if N.vno(f) < 70]; one = [f for f in fs if N.vno(f) < 50]; dlv = [f for f in fs if 50 <= N.vno(f) < 60]; new = [f for f in fs if N.vno(f) >= 60]
    names = [os.path.basename(f) for f in new]; head = subprocess.run(['git', 'rev-parse', 'HEAD'], capture_output=True, text=True, cwd=ROOT).stdout.strip()
    created = {t for f in new for t in re.findall(r'^CREATE TABLE (\w+)', rd(f), re.M)}
    print(f'커밋 {head}\n1차 {len(one)}개, 배송 {len(dlv)}개, 새 V 파일 {names}, 새 테이블 {len(created)}개')
    if not new or N.vno(new[0]) != 60: print('V60이 아직 없음 (미검증)'); return 2
    if '--static' in sys.argv: return 0
    with tempfile.TemporaryDirectory() as d:
        for f in one: os.symlink(f, os.path.join(d, os.path.basename(f)))
        rows, n, *_ = VN.rows_sql(TS.migration_columns(d))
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
        for f in dlv: put(rd(f), os.path.basename(f))
        clear(m, put, new, G2)
        # 등급의 두 칸에 값이 있어야 V60의 시험이 된다
        k = m.run(f"SELECT COUNT(*), SUM({G2[0]} IS NOT NULL), SUM({G2[1]} IS NOT NULL) FROM MBR_GRADE;")[0].split()
        print(f'① 준비 {time.time() - t0:.0f}초, 회원 등급 {k[0]}행 중 쿠폰팩 있음 {k[1]}, 생일 쿠폰 있음 {k[2]}')
        if '0' in k: sys.exit('시험 무효: 비울 값이 없음')
        s0, c0 = shape(m), cons(m); p0 = photo(m, s0)
        _o, e = m.run(rd(new[1])); ok = bool(e) and (shape(m), cons(m)) == (s0, c0)
        print(f'② V60 없이 {names[1]}: {"멈추고 아무것도 만들지 않음" if ok else "실패"} {e[:1]}')
        if not ok: sys.exit('실패: 확인 문이 막지 못함. 뒤 시험은 시험 무효')
        gs = {c: r for c, r in s0['MBR_GRADE'].items() if c not in G2}; keep = {c: r for c, r in gs.items() if not c.startswith('UPDATED_')}
        g0 = lines(m, 'MBR_GRADE', gs); h0 = lines(m, 'MBR_GRADE', keep); cnt = p0['MBR_GRADE'].split('|')[0]
        put(rd(new[0]), names[0]); s1, c1 = shape(m), cons(m); p1 = photo(m, s0)
        left = m.run(f"SELECT COUNT(*) FROM MBR_GRADE WHERE {G2[0]} IS NOT NULL OR {G2[1]} IS NOT NULL;")[0].strip()
        other = compare(p0, p1, ('MBR_GRADE',)); g1 = lines(m, 'MBR_GRADE', gs); h1 = lines(m, 'MBR_GRADE', keep); cnt1 = p1['MBR_GRADE'].split('|')[0]
        print(f'③ {names[0]}: 두 칸에 남은 값 {left}, 등급 행 수 {cnt} → {cnt1}, 등급의 다른 칸 {"그대로" if h0 == h1 else "달라짐"}(수정 기록 3칸은 {"그대로" if g0 == g1 else "바뀜"}), 다른 표 {len(s0) - 1}개 중 달라진 것 {other}, 칸 정의 {"그대로" if s0 == s1 else "바뀜"}, 제약 {"그대로" if c0 == c1 else "바뀜"}')
        bad += left != '0' or cnt != cnt1 or h0 != h1 or bool(other) or s0 != s1 or c0 != c1
        o0 = {t: lines(m, t, s1[t]) for t in GROW}
        for f in new[1:]:
            t = time.time(); _o, e = m.run(rd(f)); print(f'④ {os.path.basename(f)}: 오류 {len(e)}, {time.time() - t:.1f}초', *e[:3])
            if e: sys.exit('실패: V 파일이 들어가지 않음. 뒤 단계는 시험 무효')
        s2, c2 = shape(m), cons(m); p2 = photo(m, {t: s1[t] for t in s1 if t in s2}); diff = compare(p1, p2, GROW); chg = [(t, c) for t in s1 for c in set(s1[t]) | set(s2.get(t, {})) if s1[t].get(c) != s2.get(t, {}).get(c)]
        ck = lambda c: {x for x in c if x.split()[0] in s1}
        print(f'⑤ 앞에 있던 표 {len(s1)}개: 자료가 달라짐 {diff}, 칸 정의가 바뀜 {len(chg)} {chg[:5]}, 없어진 제약 {sorted(c1 - c2)[:6]}, 새로 생긴 제약 {len(ck(c2 - c1))}, 새 테이블 {len(set(s2) - set(s1))}')
        for t in sorted(GROW): lost = len(o0[t] - lines(m, t, s1[t])); bad += bool(lost); print(f'   {t}: {p1[t].split("|")[0]} → {p2[t].split("|")[0]}행, 옛 행 중 바뀌거나 없어진 것 {lost}')
        bad += bool(diff) + bool(chg) + bool(c1 - c2) + (set(s2) - set(s1) != created)
        with tempfile.TemporaryDirectory() as d:
            for f in new: os.symlink(f, os.path.join(d, os.path.basename(f)))
            t = time.time(); r = subprocess.run([sys.executable, os.path.join(HERE, 'check_real.py'), d, '--run', f'docker exec -i -e MYSQL_PWD={m.pw} {V.NAME} mysql -uroot {V.DB}', 'check_prm', 'check_prm2', 'check_prm3'], capture_output=True, text=True)
        print(f'⑥ 실제 DB 대조 {time.time() - t:.0f}초\n' + r.stdout + r.stderr[-800:]); bad += r.returncode != 0
        # 배송 4개 테이블도 같은 DB에서 (07:45 확인이 여기 앞에서 끊겼다)
        t = time.time(); r = subprocess.run([sys.executable, os.path.join(HERE, 'check_real.py'), dlv[0], '--run', f'docker exec -i -e MYSQL_PWD={m.pw} {V.NAME} mysql -uroot {V.DB}'], capture_output=True, text=True)
        print(f'⑦ 배송 4개 테이블 대조 {time.time() - t:.0f}초\n' + r.stdout + r.stderr[-800:]); bad += r.returncode != 0
    finally:
        if '--keep' not in sys.argv: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
    print(f'끝: {"모두 맞음" if not bad else f"다른 곳 {bad}"}, 모두 {time.time() - t0:.0f}초'); return bool(bad)
if __name__ == '__main__': sys.exit(main())
