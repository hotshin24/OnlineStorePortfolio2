# 배송 2차(V50~)를 1차 자료가 든 MySQL에 넣어 본다. 23번의 독립 확인 (시험 M-1·M-2의 배송 몫, D-3).
#   ① V49까지 + 1차 테스트 데이터  ② 새 FK가 걸릴 1차 칸에 부모 없는 값이 있는지  ③ 앞 사진  ④ V50부터 하나씩(시간을 잼)
#   ⑤ 뒤 사진과 비교: 칸 정의, 행 수, 숫자 칸 합계, 모든 칸의 검산 합  ⑥ check_real.py (사고·회수 4개 테이블 41,111행)
# 1번이 준 시험 차례 안에서만 돌린다. 이 스크립트가 만든 컨테이너 shop-s23만 쓰고 지운다. 바깥에 포트를 열지 않는다.
# 사용: python3 run_dlv.py --static   (DB 없이 준비 상태만)   |   python3 run_dlv.py [--keep]
import os, re, subprocess, sys, tempfile, time
sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.abspath(os.path.join(HERE, '../../../..'))
sys.path.insert(0, os.path.join(ROOT, 'tools/pdfgen/ddl'))
import verify as V, verify_next as VN, testdata_sql as TS, gen_next as N
V.NAME, V.DB = 'shop-s23', 'verify'
FIRST = 50                                                    # 이 번호부터 2차
# 바뀌어도 되는 것: 공통코드 행이 늘어남. 그 밖의 1차 표는 한 행도 달라지면 안 된다
GROW = {'SYS_CODE', 'SYS_CODE_GROUP', 'SYS_CODE_GROUP_COLUMN'}

def shape(m):
    """{테이블: {칸: (타입, NULL, 기본값, 식)}}. 제약과 인덱스는 따로 센다"""
    o, _ = m.run(f"SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COALESCE(COLUMN_DEFAULT, '~'), GENERATION_EXPRESSION FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = '{V.DB}' ORDER BY TABLE_NAME, ORDINAL_POSITION;")
    d = {}
    for l in o.splitlines():
        t, c, *r = l.split('\t'); d.setdefault(t, {})[c] = tuple(r)
    return d

def cons(m):
    o, _ = m.run(f"SELECT CONCAT(TABLE_NAME, ' ', CONSTRAINT_TYPE, ' ', CONSTRAINT_NAME) FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA = '{V.DB}';")
    return set(o.splitlines())

def photo(m, tables):
    """표마다 행 수, 숫자 칸 합계, 모든 칸을 이은 글의 CRC32 합. 행 순서와 상관없다"""
    q = []
    for t, cols in tables.items():
        num = [c for c, r in cols.items() if re.match(r'(int|bigint|decimal|smallint|tinyint)', r[0])]
        txt = ', '.join(f"COALESCE({'HEX(' + c + ')' if re.match(r'(var)?binary|.*blob', r[0]) else 'CAST(' + c + ' AS CHAR)'}, '~')" for c, r in cols.items())
        s = ", '|', ".join(["COUNT(*)", f"COALESCE(SUM(CAST(CRC32(CONCAT_WS('|', {txt})) AS UNSIGNED)), 0)"] + [f"'{c}=', COALESCE(SUM({c}), 0)" for c in num])
        q.append(f"SELECT '{t}', CONCAT({s}) FROM {t};")
    o, e = m.run('\n'.join(q))
    if e: sys.exit('사진을 찍지 못함: ' + e[0])
    return dict(l.split('\t', 1) for l in o.splitlines())

def lines(m, t, cols):
    """한 행 = 한 줄. 늘어도 되는 표에서 옛 행이 하나도 안 바뀌었는지 보려고 쓴다"""
    txt = ', '.join(f"COALESCE(CAST({c} AS CHAR), '~')" for c in cols)
    return set(m.run(f"SELECT MD5(CONCAT_WS('|', {txt})) FROM {t};")[0].splitlines())

def main():
    fs = VN.vfiles(); old = [f for f in fs if N.vno(f) < FIRST]; new = [f for f in fs if FIRST <= N.vno(f) < 60]
    with tempfile.TemporaryDirectory() as d:
        for f in old: os.symlink(f, os.path.join(d, os.path.basename(f)))
        have = TS.migration_columns(d)
    rows, n, _w, _m, lost = VN.rows_sql(have)
    created = set(); fks = []
    for f in new:
        s = open(f, encoding='utf-8').read(); created |= set(re.findall(r'^CREATE TABLE (\w+)', s, re.M))
        fks += [(t, [c.strip() for c in cs.split(',')], p) for t, cs, p in re.findall(r'ALTER TABLE (\w+) ADD CONSTRAINT \w+ FOREIGN KEY \(([^)]+)\) REFERENCES (\w+)', s) if t in have]
    head = subprocess.run(['git', 'rev-parse', 'HEAD'], capture_output=True, text=True, cwd=ROOT).stdout.strip()
    print(f'커밋 {head}\n1차 V 파일 {len(old)}개, 테이블 {len(have)}개, 테스트 행 {n}개 / 2차 {[os.path.basename(f) for f in new]}, 새 테이블 {len(created)}개, 1차 표에 거는 FK {len(fks)}개')
    if '--static' in sys.argv: return 0
    bad = 0; t0 = time.time(); m = V.start()
    try:
        _o, e = m.run('SET GLOBAL event_scheduler = OFF;', db=None)
        if e: sys.exit(f'시험 무효: 정기 작업을 끄지 못함 {e[0]}')
        for f in old:
            _o, e = m.run(open(f, encoding='utf-8').read())
            if e: sys.exit(f'시험 무효: 1차 {os.path.basename(f)} 오류 {e[0]}')
        _o, e = m.run(rows, force=True)
        if e: sys.exit(f'시험 무효: 테스트 데이터 오류 {len(e)} {e[0]}')
        print(f'① 1차 준비 {time.time() - t0:.0f}초')
        # 문: 부모 없는 값이 있으면 V50이 표를 만들기 전에 멈춰야 한다 (V50의 NEXT_FK_PRECHECK). 문이 없으면 반만 들어가므로 해 보지 않는다
        gate = open(new[0], encoding='utf-8').read(); gate = gate[:gate.index('CREATE TABLE ')]
        if 'SIGNAL' in gate or 'PREPARE' in gate or 'CALL ' in gate:
            b = (shape(m), cons(m)); _o, e = m.run(open(new[0], encoding='utf-8').read()); a = (shape(m), cons(m))
            print(f'② 문: 값을 둔 채 넣음 → 오류 {e[:1]}, 만들어진 표 {len(set(a[0]) - set(b[0]))}개, 제약 변화 {len(a[1] ^ b[1])}')
            if not e or a != b: bad += 1; sys.exit('실패: 문이 막지 못함. 뒤 시험은 시험 무효')
        else: print('② 문: V50 앞에 확인하는 문장이 아직 없음 (미검증)')
        for t, cs, p in fks:
            k = int(m.run(f"SELECT COUNT(*) FROM {t} WHERE {' AND '.join(c + ' IS NOT NULL' for c in cs)};")[0])
            if k:
                print(f'② [주의] {t}.{",".join(cs)}: 부모 표 {p}가 없던 때의 값 {k}행. 그대로 두면 새 FK가 걸리지 않는다. 이 시험 DB에서만 비우고 계속한다')
                both = cs + (['BASE_FREIGHT_AMT', 'SURCHARGE_FREIGHT_AMT', 'FREIGHT_BEARER_CD'] if cs == ['COURIER_RATE_ID'] else [])   # 운임 4칸은 함께 비워야 한다 (1차 CHECK)
                _o, e = m.run(f"UPDATE {t} SET {', '.join(c + ' = NULL' for c in both)};")
                if e: sys.exit(f'시험 무효: 값을 비우지 못함 {e[0]}')
        for t, cs, p in fks if 'SIGNAL' in gate else []:       # 여섯 칸을 하나씩: 한 행에만 값을 넣고 문 부분만 돌린다
            c = cs[0]; off = []                                 # 다른 CHECK가 막으면 그 CHECK만 잠시 끄고(시험 DB에서만) 값을 넣은 뒤 되돌린다
            for _ in range(6):
                _o, e = m.run(f'UPDATE {t} SET {c} = 1 LIMIT 1;'); k = e and re.search(r"constraint '(\w+)' is violated", e[0])
                if not k: break
                off.append(k[1]); m.run(f'ALTER TABLE {t} ALTER CHECK {k[1]} NOT ENFORCED;')
            if e or m.run(f'SELECT COUNT(*) FROM {t} WHERE {c} IS NOT NULL;')[0].strip() != '1': sys.exit(f'시험 무효: {t}.{c}에 값을 넣지 못함 {e[:1]}')
            _o, e = m.run(gate); hit = bool(e) and f'{t}.{c} ' in e[0]; bad += not hit
            print(f'② 문 {t}.{c}: {"멈춤" if hit else "실패 " + str(e[:1])}')
            _o, e = m.run(f'UPDATE {t} SET {c} = NULL;' + ''.join(f'ALTER TABLE {t} ALTER CHECK {x} ENFORCED;' for x in off))
            if e: sys.exit(f'시험 무효: 되돌리지 못함 {e[0]}')
        if 'SIGNAL' in gate:
            _o, e = m.run(gate); print('② 문: 여섯 칸이 비면', '통과' if not e else f'실패 {e[0]}'); bad += bool(e)
        s0, c0 = shape(m), cons(m); p0 = photo(m, s0); g0 = {t: lines(m, t, s0[t]) for t in GROW}
        for f in new:
            t = time.time(); _o, e = m.run(open(f, encoding='utf-8').read()); print(f'④ {os.path.basename(f)}: 오류 {len(e)}, {time.time() - t:.1f}초', *e[:3])
            if e: sys.exit('실패: V 파일이 들어가지 않음. 뒤 단계는 시험 무효')
        s1, c1 = shape(m), cons(m); p1 = photo(m, {t: s0[t] for t in s0 if t in s1})
        gone = set(s0) - set(s1); chg = [(t, c) for t in s0 if t in s1 for c in set(s0[t]) | set(s1[t]) if s0[t].get(c) != s1[t].get(c)]
        diff = [t for t in p1 if p0[t] != p1[t] and t not in GROW]; same = sum(p0[t] == p1[t] for t in p1)
        print(f'⑤ 1차 테이블 {len(s0)}개: 없어짐 {len(gone)}, 칸 정의가 바뀜 {len(chg)} {chg[:5]}, 자료가 그대로 {same}, 늘어도 되는 표 {sorted(t for t in p1 if p0[t] != p1[t] and t in GROW)}, 달라지면 안 되는데 달라짐 {diff}')
        for t in diff[:5]: print('    전', p0[t][:200], '\n    뒤', p1[t][:200])
        for t in sorted(GROW):
            lost_n = len(g0[t] - lines(m, t, s0[t])); bad += bool(lost_n)
            print(f'   {t}: {p0[t].split("|")[0]} → {p1[t].split("|")[0]}행, 옛 행 중 바뀌거나 없어진 것 {lost_n}')
        add = set(s1) - set(s0); print(f'   새 테이블 {len(add)}개 (파일에서 셈 {len(created)}), 없어진 제약 {len(c0 - c1)} {sorted(c0 - c1)[:5]}, 1차 표에 생긴 제약 {len([x for x in c1 - c0 if x.split()[0] in s0])}')
        bad += bool(gone) + bool(chg) + bool(diff) + (add != created) + bool(c0 - c1)
        if add != created: sys.exit('실패: 새 테이블이 다 만들어지지 않음. 제약 대조는 시험 무효')
        t = time.time(); v50 = next(f for f in new if 'dlv_phase2.sql' in f and 'code' not in f)
        r = subprocess.run([sys.executable, os.path.join(HERE, 'check_real.py'), v50, '--run', f'docker exec -i -e MYSQL_PWD={m.pw} {V.NAME} mysql -uroot {V.DB}'], capture_output=True, text=True)
        print(f'⑥ 실제 DB 대조 {time.time() - t:.0f}초\n' + r.stdout + r.stderr[-800:]); bad += r.returncode != 0
    finally:
        if '--keep' in sys.argv: print(f'컨테이너 {V.NAME} 남김')
        else: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
    print(f'끝: {"모두 맞음" if not bad else f"다른 곳 {bad}"}, 모두 {time.time() - t0:.0f}초'); return bool(bad)
if __name__ == '__main__': sys.exit(main())
