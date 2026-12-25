# 백엔드 테스트용 테스트 데이터 SQL (구현 결정 IM-37 A). testdata/rows.py의 1차 테이블 행을 verify.py와 같은 INSERT로 만든다(시드 V12 행은 빼고).
# 출력은 Flyway SQL 콜백 afterMigrate.sql이라, 백엔드 테스트가 프로필 testdata로 위치 classpath:db/testdata를 더하면 V1~V12 뒤에 한 번 들어간다.
# 저장소 db/migration/의 V 파일에 없는 컬럼은 빼고 경고한다(V 파일을 다시 만들지 않은 동안 테스트가 멈추지 않게, 2026-12-06 V2__adm.sql).
# 테스트 데이터·시드를 고치면 다시 만든다: python3 tools/pdfgen/ddl/testdata_sql.py backend/src/test/resources/db/testdata
import os, re, sys, glob
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
sys.path.insert(0, HERE)
import seed as SEED


def migration_columns(folder=os.path.join(ROOT, 'db', 'migration')):
    """V 파일을 번호순으로 모두 읽은 뒤의 {테이블: 칸}. 뒤 파일의 ALTER로 더한 칸과 V50 이후의 새 테이블도 들어간다"""
    import gen_next
    return {t: set(x.cols) for t, x in gen_next.state(folder)[0].items()}


def seeded(data):
    """시드 V 파일이 이미 넣는 행 {(테이블, 순번)}. V50 이후의 시드 행은 next/plan.py의 SEEDED가 정한다"""
    skip = SEED.seed_rows(data)[1]
    p = os.path.join(HERE, 'next', 'plan.py')
    if os.path.exists(p):
        ns = {}; exec(open(p, encoding='utf-8').read(), ns)
        for _, t, d in data:
            f = ns.get('SEEDED', {}).get(t['t'])
            if f: skip |= {(t['t'], i) for i, (r, _a) in enumerate(d) if f(r)}
    return skip


if __name__ == '__main__':
    have = migration_columns()
    data, warn = SEED.TD.build()
    if warn: sys.exit('테스트 데이터 경고: ' + '; '.join(warn[:5]))
    skip = seeded(data)
    # 서버가 아직 없는 창고 선반 작업의 예시 행은 넣지 않는다. 앞의 시험이 쓰는 출고를 가리켜 10년 삭제 시험이 그 주문을 건너뛴다. 적재와 거절은 verify_next.py가 본다. 선반 서버를 만들 때 이 줄을 지운다
    shelf = {'SCM_ZONE', 'SCM_SET_WORK_STANDARD', 'SCM_SET_WORK', 'SCM_PICKING', 'SCM_PICKING_LINE', 'SCM_PACK_VERIFICATION', 'SCM_RELOCATION', 'SCM_RELOCATION_LINE', 'SCM_STOCKTAKE', 'SCM_STOCKTAKE_LINE', 'SCM_LOCATION_STOCK', 'SCM_STOCK_MOVEMENT'}
    out, n, dropped = ['SET NAMES utf8mb4;', 'SET FOREIGN_KEY_CHECKS = 0;'], 0, set()
    for _, t, d in data:
        if t['t'] not in have or t['t'] in shelf: continue  # 1차 DDL 밖 테이블
        tt = dict(t, cols=[c for c in t['cols'] if c[0] in have[t['t']]])
        dropped |= {f"{t['t']}.{c[0]}" for c in t['cols'] if c[0] not in have[t['t']] and not SEED.TD._gen(c)}
        for i, (row, _) in enumerate(d):
            if (t['t'], i) in skip:
                u = SEED.state_updates(tt, row)  # 시드 행 중 테스트 데이터가 상태를 바꾼 행 (IM-80 B)
                if u: out.append(u)
                continue
            out.append(SEED.insert(tt, row)); n += 1
    out.append('SET FOREIGN_KEY_CHECKS = 1;')
    head = ('-- 백엔드 테스트 데이터 (구현 결정 IM-37 A). 생성기 tools/pdfgen/ddl/testdata_sql.py 출력이라 직접 고치지 않는다.\n'
            '-- 행은 tools/pdfgen/testdata/rows.py(테스트 데이터 엑셀과 같음). 시드 V12 행은 빼고 넣는다.\n')
    if dropped: head += '-- 저장소 V 파일에 없어 뺀 컬럼: ' + ', '.join(sorted(dropped)) + '\n'
    os.makedirs(sys.argv[1], exist_ok=True)
    p = os.path.join(sys.argv[1], 'afterMigrate.sql')
    open(p, 'w', encoding='utf-8').write(head + '\n'.join(out) + '\n')
    print(f'afterMigrate.sql: {n}행 → {p}')
    if dropped: print('[경고] 저장소 V 파일에 없어 뺀 컬럼:', ', '.join(sorted(dropped)))
