"""자료가 든 DB에 뒤 V 파일을 얹는다 (GitHub, 약 2분). 17번 세션. START 앞까지 만들고 시험 자료를 넣은 다음 START부터 끝까지 넣는다.
START 앞의 표에 넣을 수 없는 행(새 칸, 새 표, 새 값)은 뒤에 다시 넣는다. 얹은 뒤 행이 줄지 않았는지, 자료를 마저 넣을 수 있는지, 얹기 전 백업으로 되돌아가는지 본다.
사용: python3 tools/pdfgen/ddl/next/test_upgrade_db.py"""
import os, re, subprocess, sys, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
START, END, SKIP = int(os.environ.get('UP_START', 270)), int(os.environ.get('UP_END', 999)), (); fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:900]}', flush=True)
no = lambda f: int(os.path.basename(f)[1:].split('__')[0]); m = V.start(); load = lambda f: m.run(open(f, encoding='utf-8').read())[1]
def counts():
    ts = m.run("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE';")[0].split()
    return dict(l.split() for l in m.run(' UNION ALL '.join(f"SELECT '{t}', COUNT(*) FROM {t}" for t in ts) + ';')[0].strip().split('\n'))
try:
    fs = sorted(VN.vfiles(), key=no); er = [(os.path.basename(f), e) for f in fs if no(f) < START for e in load(f)[:2]]; say(f'V{START - 1}까지 오류 0', not er, er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; print(f'  먼저 넣은 자료: {n}문 가운데 {len(e)}문은 뒤 파일의 칸이나 값이라 아직 못 넣음', flush=True)
    m.run('DELETE FROM PRM_DISPLAY_EXCEPTION WHERE DISPLAY_CATEGORY_ID IS NOT NULL; SET FOREIGN_KEY_CHECKS = 0; DELETE FROM SCM_PURCHASE_ORDER_LINE WHERE FABRIC_ID IS NOT NULL; SET FOREIGN_KEY_CHECKS = 1;')   # V290 전에는 메뉴 번호가, V296 전에는 원단 번호가 든 행이 있을 수 없다. 있으면 V290이 멈춘다 (예시 자료는 마지막 판의 모양)
    BIG = 1_000_000   # 접속 기록은 가장 빨리 느는 표라 값 규칙을 바꾸는 시간을 잰다
    e = m.run(f"SET SESSION cte_max_recursion_depth = {BIG + 1}; INSERT INTO SYS_PII_ACCESS_LOG (ACCESSED_AT, ADMIN_USER_ID, ACCESS_IP, ACCESS_TYPE_CD, SCREEN_FUNCTION_CD, ACCESS_REASON_CD, SUBJECT_TYPE_CD, SUBJECT_REF_VAL, RESULT_CD, CREATED_BY_TYPE_CD, CREATED_BY) "
              f"WITH RECURSIVE k (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM k WHERE n < {BIG}) SELECT TIMESTAMP '2026-12-01 00:00:00' + INTERVAL n SECOND, 7, '10.0.0.1', 'VIEW', 'MBR_MEMBER', 'CUSTOMER_INQUIRY', 'MEMBER', n % 1000 + 1, 'SUCCESS', 'ADMIN', '7' FROM k;")[1]; say(f'접속 기록 {BIG:,}행 준비', not e, e)
    a = counts(); up = [f for f in fs if START <= no(f) <= END and no(f) not in SKIP]
    dump = subprocess.run(['docker', 'exec', '-e', f'MYSQL_PWD={m.pw}', V.NAME, 'mysqldump', '-uroot', '--single-transaction', '--routines', '--events', '--triggers', '--hex-blob', V.DB], capture_output=True); say(f'얹기 전 백업 {len(dump.stdout):,}바이트', dump.returncode == 0, dump.stderr)
    for f in up:
        t = time.time(); e = load(f); say(f'{os.path.basename(f)} ({time.time() - t:.1f}초)', not e, e)
    b = counts(); down = {t: (a[t], b.get(t)) for t in a if int(b.get(t, 0)) < int(a[t])}; say(f'앞 표의 행이 줄지 않음 (표 {len(a)} → {len(b)}개)', not down, down)
    e = [x for x in m.run(sql, force=True)[1] if '1062' not in x and not re.search(r'1146.*verify\.SCM_', x)]; say('남은 자료를 마저 넣음 (이미 있는 행과 아직 만들지 않은 4차 표 말고 오류 0)', not e, e[:4])
    # 되돌리는 방법: 얹기 전 백업에서 되살린다. DDL은 되돌려지지 않고, 새 규칙을 지우는 파일은 새로 든 자료를 버리게 되므로 만들지 않는다. 얹은 뒤에 쓴 자료는 잃는다
    e = m.run(f'DROP DATABASE {V.DB}; CREATE DATABASE {V.DB};', db='mysql')[1]; r = subprocess.run(['docker', 'exec', '-i', '-e', f'MYSQL_PWD={m.pw}', V.NAME, 'mysql', '-uroot', V.DB], input=dump.stdout, capture_output=True); c = counts()
    say(f'백업에서 되살리면 얹기 전과 같음 (표 {len(c)}개, 행 {sum(map(int, c.values())):,}개)', not e and r.returncode == 0 and c == a, (e, r.stderr[:300], {t: (a.get(t), c.get(t)) for t in set(a) | set(c) if a.get(t) != c.get(t)}))
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('실패', fail); sys.exit(1 if fail else 0)
