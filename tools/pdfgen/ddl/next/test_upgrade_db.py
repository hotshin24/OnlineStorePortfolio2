"""자료가 든 DB에 뒤 V 파일을 얹는다 (GitHub, 약 2분). 17번 세션. START 앞까지 만들고 시험 자료를 넣은 다음 START부터 END까지 넣는다.
START 앞의 표에 넣을 수 없는 행(새 칸, 새 표, 새 값)은 뒤에 다시 넣는다. 얹은 뒤 행이 줄지 않았는지, 고아가 없는지, 자료를 마저 넣을 수 있는지 본다.
사용: python3 tools/pdfgen/ddl/next/test_upgrade_db.py"""
import os, re, subprocess, sys, time
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import testdata_sql as TS, verify as V, verify_next as VN
START, END = 105, 129; fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:900]}', flush=True)
no = lambda f: int(os.path.basename(f)[1:].split('__')[0]); m = V.start(); load = lambda f: m.run(open(f, encoding='utf-8').read())[1]
def counts():
    ts = m.run("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE';")[0].split()
    return dict(l.split() for l in m.run(' UNION ALL '.join(f"SELECT '{t}', COUNT(*) FROM {t}" for t in ts) + ';')[0].strip().split('\n'))
try:
    fs = sorted(VN.vfiles(), key=no); er = [(os.path.basename(f), e) for f in fs if no(f) < START for e in load(f)[:2]]; say(f'V{START - 1}까지 오류 0', not er, er)
    sql, n, _w, _m, _l = VN.rows_sql(TS.migration_columns(VN.MIG)); e = m.run(sql, force=True)[1]; print(f'  먼저 넣은 자료: {n}문 가운데 {len(e)}문은 뒤 파일의 칸이나 값이라 아직 못 넣음', flush=True)
    a = counts(); up = [f for f in fs if START <= no(f) <= END]
    for f in up:
        t = time.time(); e = load(f); say(f'{os.path.basename(f)} ({time.time() - t:.1f}초)', not e, e)
    b = counts(); down = {t: (a[t], b.get(t)) for t in a if int(b.get(t, 0)) < int(a[t])}; say(f'앞 표의 행이 줄지 않음 (표 {len(a)} → {len(b)}개)', not down, down)
    e = [x for x in m.run(sql, force=True)[1] if '1062' not in x and not re.search(r'1146.*verify\.SCM_', x)]; say('남은 자료를 마저 넣음 (이미 있는 행과 아직 만들지 않은 4차 표 말고 오류 0)', not e, e[:4])
finally: subprocess.run(['docker', 'rm', '-f', '-v', V.NAME], capture_output=True)
print('실패', fail); sys.exit(1 if fail else 0)
