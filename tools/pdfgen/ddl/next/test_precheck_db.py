"""이미 값이 든 DB에 V50을 넣으면 아무것도 만들지 않고 멈추는지 (Docker 차례, 약 30초). 표를 일부 만든 뒤 멈추면 MySQL은 되돌리지 못한다 (23번이 짚음).
칸마다 하나씩 값을 넣어 보고(FK 검사는 끔), 모두 비우면 끝까지 들어가는지도 본다. 사용: python3 tools/pdfgen/ddl/next/test_precheck_db.py"""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE); sys.path.insert(0, os.path.dirname(HERE))
import verify as V, verify_next as VN
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '×', n, '' if ok else f'→ {str(more)[:400]}', flush=True)
fs = VN.vfiles(); v50 = next(f for f in fs if '/V50__' in f); sql = open(v50, encoding='utf-8').read()
cols = re.findall(r'IF EXISTS \(SELECT 1 FROM (\w+) WHERE (\w+) IS NOT NULL\)', sql)
m = V.start()
try:
    er = [(os.path.basename(f), x) for f in fs if VN.N.vno(f) < 50 for x in m.run(open(f, encoding='utf-8').read())[1][:2]]; say('V49까지 오류 0', not er, er)
    # 테스트 데이터는 2차 표의 행도 담고 있으므로 1차 표에 있는 칸만 추려 넣는다 (verify_next의 방식)
    have = {}
    for l in m.run("SELECT TABLE_NAME, COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE();")[0].splitlines(): t, c = l.split('\t'); have.setdefault(t, set()).add(c)
    _o, e = m.run(VN.rows_sql(have)[0]); say('테스트 데이터 오류 0', not e, e[:2])
    # 칸 하나씩만 보려고, 다른 칸도 함께 채우라는 CHECK는 이 시험 DB에서만 끈다
    ck = m.run("SELECT CONCAT('ALTER TABLE ', TABLE_NAME, ' ALTER CHECK ', CONSTRAINT_NAME, ' NOT ENFORCED;') FROM information_schema.TABLE_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_TYPE = 'CHECK' AND TABLE_NAME IN ("
               + ', '.join(f"'{t}'" for t in {t for t, _c in cols}) + ');')[0]
    _o, e = m.run(ck); say('시험 준비', not e, e[:2])
    m.run('SET FOREIGN_KEY_CHECKS = 0;' + ''.join(f'UPDATE {t} SET {c} = NULL WHERE {c} IS NOT NULL;' for t, c in cols))
    shape = "SELECT COUNT(*), SUM(CRC32(CONCAT(TABLE_NAME, COLUMN_NAME, COLUMN_TYPE))) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE();"; s0 = m.run(shape)[0]
    print('   보는 칸', len(cols))
    for t, c in cols:
        _o, e = m.run(f'SET FOREIGN_KEY_CHECKS = 0; UPDATE {t} SET {c} = 999999 LIMIT 1;'); n = m.run(f'SELECT COUNT(*) FROM {t} WHERE {c} IS NOT NULL;')[0].strip()
        if e or n != '1': print(f'- {t}.{c}: 다른 규칙 때문에 값 하나만 넣을 수 없어 넘어감', e[:1]); m.run(f'SET FOREIGN_KEY_CHECKS = 0; UPDATE {t} SET {c} = NULL;'); continue
        _o, e = m.run(sql); say(f'{t}.{c}에 값이 있으면 까닭을 말하고 멈추고, 표는 하나도 바뀌지 않음', any(f'{t}.{c} has rows' in x for x in e) and m.run(shape)[0] == s0, (e, m.run(shape)[0], s0))
        m.run(f'SET FOREIGN_KEY_CHECKS = 0; UPDATE {t} SET {c} = NULL;')
    _o, e = m.run(sql); say('모두 비우면 끝까지 들어감', not e, e)
finally: os.system(f'docker rm -fv {V.NAME} >/dev/null 2>&1')
print('실패', fail); sys.exit(1 if fail else 0)
