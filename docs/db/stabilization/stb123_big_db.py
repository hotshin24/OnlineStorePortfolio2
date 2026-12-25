#!/usr/bin/env python3
"""STB-123: 큰 DB 복사본의 행 수와 셈한 값을 V46 앞뒤로 견주고, 올리는 동안 PRD_STYLE이 잠긴 시간을 잰다. 복사본에서만 쓴다. DB에는 읽기만 한다.

  python3 stb123_big_db.py <컨테이너> before out.json                 V46 바로 앞
  python3 stb123_big_db.py <컨테이너> watch [초]                      다른 창에서 켜 두고 V46을 올린다. Ctrl+C로 끝낸다
  python3 stb123_big_db.py <컨테이너> after out.json                  V46 바로 뒤. 다르면 종료 코드 1
비밀번호는 컨테이너 안의 MYSQL_ROOT_PASSWORD를 쓰고 화면에 찍지 않는다. DB 이름이 shop이 아니면 환경 변수 DB_NAME."""
import json, os, subprocess, sys, time

C, MODE = sys.argv[1], sys.argv[2]
DB = os.environ.get('DB_NAME', 'shop')
CMD = ['docker', 'exec', '-i', C, 'sh', '-c', 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --default-character-set=utf8mb4 -N -B --unbuffered ' + DB]


def q(sql):
    r = subprocess.run(CMD, input=sql, capture_output=True, text=True)
    if r.returncode: sys.exit('조회 실패: ' + r.stderr.strip()[:500])
    return [l.split('\t') for l in r.stdout.splitlines()]


def digest(table, cols):
    row = ', '.join("IFNULL(HEX(CAST(`%s` AS BINARY)), '-')" % c for c in cols)
    return q("SELECT CONCAT(COUNT(*), ':', COALESCE(SUM(CAST(CONV(LEFT(MD5(CONCAT_WS('#', %s)), 12), 16, 10) AS UNSIGNED)), 0)) FROM `%s`;" % (row, table))[0][0]


if MODE == 'before':
    cols = {}
    for t, c in q("SELECT c.TABLE_NAME, c.COLUMN_NAME FROM information_schema.COLUMNS c JOIN information_schema.TABLES t ON t.TABLE_SCHEMA = c.TABLE_SCHEMA AND t.TABLE_NAME = c.TABLE_NAME"
                  " WHERE c.TABLE_SCHEMA = DATABASE() AND t.TABLE_TYPE = 'BASE TABLE' AND LEFT(c.TABLE_NAME, 4) IN ('PRD_', 'ORD_', 'PAY_', 'INV_') ORDER BY c.TABLE_NAME, c.ORDINAL_POSITION;"):
        cols.setdefault(t, []).append(c)
    out = {}
    for t, cs in cols.items():
        s = time.time()
        out[t] = {'cols': cs, 'value': digest(t, cs)}
        print(t, out[t]['value'], '%.1f초' % (time.time() - s), flush=True)
    json.dump(out, open(sys.argv[3], 'w'), ensure_ascii=False)
    print('표', len(out))
elif MODE == 'after':
    old, bad = json.load(open(sys.argv[3])), []
    for t, o in old.items():
        v = digest(t, o['cols'])   # 앞에 있던 칸만. 새 칸 때문에 다르다고 하지 않는다
        if v != o['value']: bad.append(t); print('다름', t, o['value'], '→', v)
    print('표 %d개 가운데 다른 것 %d개' % (len(old), len(bad)))
    sys.exit(1 if bad else 0)
elif MODE == 'watch':
    limit, start, worst, n = float(sys.argv[3]) if len(sys.argv) > 3 else 1e9, time.time(), 0.0, 0
    p = subprocess.Popen(CMD, stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, bufsize=1)
    p.stdin.write('SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED; SET SESSION lock_wait_timeout = 3600;\n')
    try:
        while time.time() - start < limit:
            s = time.time()
            p.stdin.write('SELECT STYLE_ID FROM PRD_STYLE ORDER BY STYLE_ID LIMIT 1;\n'); p.stdin.flush()   # 고객이 상품을 여는 것과 같은 읽기. ALTER가 표를 막는 동안 기다린다
            if not p.stdout.readline(): sys.exit('연결이 끊어졌습니다')
            d = time.time() - s; n += 1; worst = max(worst, d)
            if d > 0.2: print('%s PRD_STYLE 읽기가 %.2f초 기다림' % (time.strftime('%H:%M:%S'), d), flush=True)
            time.sleep(0.05)
    except KeyboardInterrupt: pass
    p.kill()
    print('읽기 %d번, 가장 오래 기다린 것 %.2f초' % (n, worst))
else: sys.exit(__doc__)
