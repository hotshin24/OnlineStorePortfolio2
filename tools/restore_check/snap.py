#!/usr/bin/env python3
"""복원과 마이그레이션 확인: DB 하나의 모습을 파일로 남기고(snap) 두 파일을 견준다(diff). 읽기만 한다.

  MYSQL_PWD=… python3 snap.py snap <컨테이너> <DB> <나올 파일.json> [--user root]
  python3 snap.py diff <앞.json> <뒤.json>              모두 같아야 통과
  python3 snap.py diff <앞.json> <뒤.json> --redo       한 번에 올린 것과 끊었다 다시 올린 것. 올린 시각만 다른 것은 받아들임
  python3 snap.py diff <V41.json> <V44.json> --v42-44   바뀌어야 할 것이 모두, 그것만 바뀌었는지

재는 것: 표마다 행 수, 숫자 칸마다 합, 모든 칸으로 만든 행 지문의 합(순서와 상관없음), 칸·색인·제약·FK·파티션, 프로시저, 이벤트, 트리거, 뷰, 권한, Flyway 기록.
CHECKSUM TABLE을 쓰지 않는다(표를 다시 쓰면 값이 달라질 수 있고, 어느 행이 다른지 알 수 없다).
끝날 때의 값: 0 통과, 1 다름, 2 확인하지 못함.
"""
import json, os, subprocess, sys, time

LIST_MAX = 20000           # 이보다 작은 표는 행마다 지문을 남겨 어느 행이 다른지 보여 준다
HIST = 'flyway_schema_history'
NUM = {'tinyint', 'smallint', 'mediumint', 'int', 'bigint', 'decimal', 'float', 'double'}
STAMP = {'datetime', 'timestamp'}
# V42~V44가 바꾸는 것 (파일을 읽고 적음)
EXPECT = {
    'routine:PROCEDURE PRD_SALES_CALC', 'routine:PROCEDURE PRD_SALES_AGGREGATE_RUN',
    'constraint:SYS_NOTIFICATION_TEMPLATE.CK_SYS_NOTIFICATION_TEMPLATE_NOTIFICATION_TYPE_CD',
    'constraint:SYS_NOTIFICATION_SEND.CK_SYS_NOTIFICATION_SEND_NOTIFICATION_TYPE_CD',
    'constraint:INV_STOCK_LEDGER.CK_INV_STOCK_LEDGER_DIRECTION',
    'constraint:INV_INBOUND_PLAN.CK_INV_INBOUND_PLAN_COMMITTED_QTY',
    'constraint:INV_INBOUND_PLAN.CK_INV_INBOUND_PLAN_TRANSFER_COMMITTED'}
STAMPED = {'SYS_CODE', 'SYS_NOTIFICATION_TEMPLATE'}     # V43이 올린 시각을 적는 표

META = {
    'table': "SELECT JSON_ARRAY(TABLE_NAME, JSON_ARRAY(TABLE_TYPE, ENGINE, TABLE_COLLATION, CREATE_OPTIONS, TABLE_COMMENT)) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()",
    'column': "SELECT JSON_ARRAY(CONCAT(TABLE_NAME, '.', COLUMN_NAME), JSON_ARRAY(ORDINAL_POSITION, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA, COLLATION_NAME, GENERATION_EXPRESSION, COLUMN_COMMENT)) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()",
    'index': "SELECT JSON_ARRAY(CONCAT(TABLE_NAME, '.', INDEX_NAME, '#', SEQ_IN_INDEX), JSON_ARRAY(NON_UNIQUE, COLUMN_NAME, EXPRESSION, COLLATION, SUB_PART, INDEX_TYPE, IS_VISIBLE)) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE()",
    'constraint': "SELECT JSON_ARRAY(CONCAT(t.TABLE_NAME, '.', t.CONSTRAINT_NAME), JSON_ARRAY(t.CONSTRAINT_TYPE, t.ENFORCED, c.CHECK_CLAUSE)) FROM information_schema.TABLE_CONSTRAINTS t LEFT JOIN information_schema.CHECK_CONSTRAINTS c ON c.CONSTRAINT_SCHEMA = t.CONSTRAINT_SCHEMA AND c.CONSTRAINT_NAME = t.CONSTRAINT_NAME AND t.CONSTRAINT_TYPE = 'CHECK' WHERE t.TABLE_SCHEMA = DATABASE()",
    'key': "SELECT JSON_ARRAY(CONCAT(TABLE_NAME, '.', CONSTRAINT_NAME, '#', ORDINAL_POSITION), JSON_ARRAY(COLUMN_NAME, REFERENCED_TABLE_NAME, REFERENCED_COLUMN_NAME)) FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA = DATABASE()",
    'fkrule': "SELECT JSON_ARRAY(CONCAT(TABLE_NAME, '.', CONSTRAINT_NAME), JSON_ARRAY(UPDATE_RULE, DELETE_RULE)) FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE()",
    'partition': "SELECT JSON_ARRAY(CONCAT(TABLE_NAME, '.', PARTITION_NAME), JSON_ARRAY(PARTITION_METHOD, PARTITION_EXPRESSION, PARTITION_DESCRIPTION)) FROM information_schema.PARTITIONS WHERE TABLE_SCHEMA = DATABASE() AND PARTITION_NAME IS NOT NULL",
    'routine': "SELECT JSON_ARRAY(CONCAT(ROUTINE_TYPE, ' ', ROUTINE_NAME), JSON_ARRAY(MD5(ROUTINE_DEFINITION), DTD_IDENTIFIER, SQL_MODE, SECURITY_TYPE, SQL_DATA_ACCESS, DEFINER)) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = DATABASE()",
    'param': "SELECT JSON_ARRAY(CONCAT(SPECIFIC_NAME, '#', ORDINAL_POSITION), JSON_ARRAY(PARAMETER_MODE, PARAMETER_NAME, DTD_IDENTIFIER)) FROM information_schema.PARAMETERS WHERE SPECIFIC_SCHEMA = DATABASE()",
    'event': "SELECT JSON_ARRAY(EVENT_NAME, JSON_ARRAY(MD5(EVENT_DEFINITION), EVENT_TYPE, INTERVAL_VALUE, INTERVAL_FIELD, TIME(STARTS), STATUS, ON_COMPLETION, SQL_MODE, DEFINER, TIME_ZONE)) FROM information_schema.EVENTS WHERE EVENT_SCHEMA = DATABASE()",
    'trigger': "SELECT JSON_ARRAY(TRIGGER_NAME, JSON_ARRAY(EVENT_OBJECT_TABLE, ACTION_TIMING, EVENT_MANIPULATION, MD5(ACTION_STATEMENT))) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA = DATABASE()",
    'view': "SELECT JSON_ARRAY(TABLE_NAME, JSON_ARRAY(SECURITY_TYPE, IS_UPDATABLE)) FROM information_schema.VIEWS WHERE TABLE_SCHEMA = DATABASE()",
    'grant': "SELECT JSON_ARRAY(CONCAT(GRANTEE, ' ', TABLE_NAME, ' ', PRIVILEGE_TYPE), IS_GRANTABLE) FROM information_schema.TABLE_PRIVILEGES WHERE TABLE_SCHEMA = DATABASE() UNION ALL SELECT JSON_ARRAY(CONCAT(GRANTEE, ' * ', PRIVILEGE_TYPE), IS_GRANTABLE) FROM information_schema.SCHEMA_PRIVILEGES WHERE TABLE_SCHEMA = DATABASE()",
}
NOTE = {
    'auto_increment': "SELECT JSON_ARRAY(TABLE_NAME, AUTO_INCREMENT) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND AUTO_INCREMENT IS NOT NULL",
    'server': "SELECT JSON_ARRAY('server', JSON_ARRAY(VERSION(), @@event_scheduler, @@sql_mode, @@time_zone, NOW()))",
    'open_trx': "SELECT JSON_ARRAY('count', COUNT(*)) FROM information_schema.INNODB_TRX WHERE trx_mysql_thread_id <> CONNECTION_ID()",
}


class Db:
    def __init__(self, container, db, user):
        self.cmd = ['docker', 'exec', '-i', '-e', 'MYSQL_PWD', container, 'mysql', '-u' + user, '--default-character-set=utf8mb4',
                    '--batch', '--raw', '--skip-column-names', '--unbuffered', db]

    def run(self, queries, progress=False):
        """(이름, SQL) 목록을 연결 하나로 차례로 읽는다. 하나라도 실패하면 멈춘다"""
        script = "SET SESSION information_schema_stats_expiry = 0; SET SESSION TRANSACTION READ ONLY; SET SESSION max_execution_time = 0;\n"
        for name, sql in queries:
            script += "SELECT '@@%s';\n%s;\n" % (name, sql)
        script += "SELECT '@@END';\n"
        p = subprocess.Popen(self.cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        import threading
        err = []
        threading.Thread(target=lambda: (p.stdin.write(script.encode()), p.stdin.close()), daemon=True).start()
        t = threading.Thread(target=lambda: err.append(p.stderr.read()), daemon=True)
        t.start()
        out, cur, start = {}, None, time.time()
        for raw in p.stdout:
            line = raw.decode().rstrip('\n')
            if line.startswith('@@'):
                if progress and cur and time.time() - start > 5:
                    print('  %s %.0f초' % (cur, time.time() - start), file=sys.stderr, flush=True)
                cur, start = line[2:], time.time()
                out[cur] = []
            else:
                out[cur].append(json.loads(line))
        p.wait()
        t.join()
        if p.returncode or 'END' not in out:
            sys.stderr.write('읽지 못함: %s\n' % (b''.join(err).decode()[:800]))
            sys.exit(2)
        return out


def enc(col, typ):
    c = '`%s`' % col
    if typ == 'json':
        return 'HEX(CAST(%s AS CHAR))' % c
    if typ in NUM or typ in STAMP or typ in ('date', 'time', 'year'):
        return 'CAST(%s AS CHAR)' % c
    return 'HEX(%s)' % c


def snap(container, db, path, user):
    d = Db(container, db, user)
    raw = d.run(list(META.items()) + list(NOTE.items()))
    out = {'db': db, 'meta': {}, 'note': {}, 'data': {}}
    for k in META:
        out['meta'][k] = {r[0]: r[1] for r in raw[k]}
        if len(out['meta'][k]) != len(raw[k]):
            sys.stderr.write('이름이 겹침: %s\n' % k)
            sys.exit(2)
    for k in NOTE:
        out['note'][k] = {r[0]: r[1] for r in raw[k]}
    cols, pk = {}, {}
    for name, v in out['meta']['column'].items():
        t, c = name.split('.', 1)
        cols.setdefault(t, []).append((v[0], c, v[1].split('(')[0].split(' ')[0]))
    for name, v in out['meta']['key'].items():
        t, rest = name.split('.', 1)
        if rest.startswith('PRIMARY#'):
            pk.setdefault(t, []).append((int(rest.split('#')[1]), v[0]))
    tables = sorted(t for t, v in out['meta']['table'].items() if v[0] == 'BASE TABLE' and t != HIST)
    big, small = [], []
    for t in tables:
        cs = sorted(cols[t])
        parts = ["COALESCE(%s, '~')" % enc(c, ty) for _, c, ty in cs]
        loose = ["IF(`%s` IS NULL, '~', 't')" % c if ty in STAMP else e for (_, c, ty), e in zip(cs, parts)]
        full, part = "MD5(CONCAT_WS('|', %s))" % ', '.join(parts), "MD5(CONCAT_WS('|', %s))" % ', '.join(loose)
        half = "CAST(CONV(SUBSTRING(%s, %d, 15), 16, 10) AS UNSIGNED)"
        nums = [c for _, c, ty in cs if ty in NUM]
        sel = ['COUNT(*)'] + ['CAST(SUM(%s) AS CHAR)' % (half % (h, i)) for h in ('h', 'p') for i in (1, 16)]
        sel += ['CAST(SUM(n%d) AS CHAR)' % i for i in range(len(nums))]
        inner = ', '.join(['%s h' % full, '%s p' % part] + ['`%s` n%d' % (c, i) for i, c in enumerate(nums)])
        big.append((t, 'SELECT JSON_ARRAY(%s) FROM (SELECT /*+ NO_MERGE() */ %s FROM `%s`) x' % (', '.join(sel), inner, t)))
        out['data'][t] = {'nums': nums}
        keys = [c for _, c in sorted(pk.get(t, []))]
        if keys:
            ty = {c: y for _, c, y in cs}
            small.append((t, "SELECT JSON_ARRAY(CONCAT_WS(',', %s), %s, %s) FROM `%s`" % (
                ', '.join('CAST(`%s` AS CHAR)' % c if ty[c] in NUM or ty[c] in STAMP or ty[c] == 'date' else enc(c, ty[c]) for c in keys), full, part, t)))
    res = d.run(big, progress=True)
    for t in tables:
        r = res[t][0]
        x = out['data'][t]
        x.update(rows=r[0], hash=r[1:3], hash_no_time=r[3:5], sums=dict(zip(x.pop('nums'), r[5:])))
    lists = d.run([(t, q) for t, q in small if out['data'][t]['rows'] <= LIST_MAX])
    for t, _ in small:
        if t in lists:
            out['data'][t]['list'] = {r[0]: r[1:] for r in lists[t]}
            if len(lists[t]) != out['data'][t]['rows']:
                sys.stderr.write('재는 동안 %s의 행 수가 바뀌었다. 서버와 이벤트를 멈추고 다시 잰다\n' % t)
                sys.exit(2)
    out['flyway'] = []
    if HIST in out['meta']['table']:
        out['flyway'] = d.run([('f', 'SELECT JSON_ARRAY(version, script, checksum, success) FROM %s ORDER BY installed_rank' % HIST)])['f']
    out['note']['taken'] = time.strftime('%F %T')
    with open(path, 'w') as f:
        json.dump(out, f, ensure_ascii=False)
    last = [f for f in out['flyway'] if f[0]]
    print('%s: 표 %d, 행 %d, 제약 %d, 프로시저 %d, 이벤트 %d, Flyway 마지막 %s, 열린 거래 %s, 이벤트 스케줄러 %s' % (
        db, len(tables), sum(x['rows'] for x in out['data'].values()), len(out['meta']['constraint']), len(out['meta']['routine']),
        len(out['meta']['event']), last[-1][0] if last else '없음', out['note']['open_trx']['count'], out['note']['server']['server'][1]))


def rows_diff(a, b):
    """(더해진 행, 없어진 행, 바뀐 행, 시각만 바뀐 행). 큰 표는 None"""
    if 'list' not in a or 'list' not in b:
        return None
    x, y = a['list'], b['list']
    changed = [k for k in x if k in y and x[k][0] != y[k][0]]
    stamp = [k for k in changed if x[k][1] == y[k][1]]
    return sorted(set(y) - set(x)), sorted(set(x) - set(y)), [k for k in changed if k not in stamp], stamp


def diff(pa, pb, mode):
    a, b = (json.load(open(p)) for p in (pa, pb))
    bad, info, seen = [], [], set()

    def report(key, text):
        seen.add(key)
        ok = mode == '--v42-44' and key in EXPECT
        (info if ok else bad).append(('바뀌어야 할 것: ' if ok else '') + text)

    for kind in META:
        x, y = a['meta'][kind], b['meta'][kind]
        x, y = ({k: v for k, v in m.items() if not k.startswith(HIST)} for m in (x, y))
        for k in sorted(set(x) | set(y)):
            if x.get(k) != y.get(k):
                what = '앞에만 있음' if k not in y else '뒤에만 있음' if k not in x else '다름'
                if kind == 'grant' and mode == '--v42-44':
                    info.append('권한 %s: %s' % (what, k))
                    continue
                cut = '' if what != '다름' else ': ' + ' / '.join('%s → %s' % (str(p)[:120], str(q)[:120]) for p, q in zip(x[k], y[k]) if p != q)
                report('%s:%s' % (kind, k), '%s %s %s%s' % (kind, k, what, cut))
    for t in sorted(set(a['data']) & set(b['data'])):
        x, y = a['data'][t], b['data'][t]
        if (x['rows'], x['hash'], x['sums']) == (y['rows'], y['hash'], y['sums']):
            continue
        sums = ['%s %s → %s' % (c, x['sums'][c], y['sums'].get(c)) for c in x['sums'] if x['sums'][c] != y['sums'].get(c)]
        r = rows_diff(x, y)
        text = '자료 %s: 행 %d → %d' % (t, x['rows'], y['rows'])
        if r:
            text += ', 더해짐 %d%s, 없어짐 %d%s, 값이 바뀜 %d%s, 시각만 바뀜 %d' % (
                len(r[0]), r[0][:15] or '', len(r[1]), r[1][:15] or '', len(r[2]), r[2][:15] or '', len(r[3]))
        if sums:
            text += ', 합이 다름: ' + ', '.join(sums[:6])
        if mode == '--redo' and t in STAMPED and x['rows'] == y['rows'] and x['hash_no_time'] == y['hash_no_time'] and not sums:
            info.append(text + ' (올린 시각만 다름)')
        elif mode == '--v42-44' and t == 'SYS_CODE' and r and r[0] == ['104653', '104654', '104655'] and not (r[1] or r[2] or r[3]):
            info.append('바뀌어야 할 것: ' + text)
            seen.add('V43 코드')
        elif mode == '--v42-44' and t == 'SYS_NOTIFICATION_TEMPLATE' and r and len(r[0]) == 12 and not r[1] and len(r[2]) <= 3 and not r[3]:
            info.append('바뀌어야 할 것: ' + text + ' (값이 바뀐 행은 끝낸 유출 통지 문구여야 한다. 눈으로 볼 것)')
            seen.add('V43 문구')
        else:
            bad.append(text)
    fa, fb = ([tuple(f) for f in s['flyway']] for s in (a, b))
    if mode == '--v42-44':
        bad += ['바뀌어야 하는데 그대로임: ' + k for k in sorted((EXPECT | {'V43 코드', 'V43 문구'}) - seen)]
        new = [f for f in fb if f not in fa]
        if [f[0] for f in new if f[0]] != ['42', '43', '44'] or [f for f in fa if f not in fb]:
            bad.append('Flyway 기록: 42, 43, 44만 더해져야 하는데 %s' % [f[0] for f in new])
    elif [f for f in fa if f[0]] != [f for f in fb if f[0]]:
        bad.append('Flyway 기록이 다름: %s' % [f for f in set(fa) ^ set(fb)][:6])
    bad += ['Flyway 실패 기록: %s' % (f,) for f in fb if not f[3]]
    for k in ('auto_increment',):
        x, y = a['note'][k], b['note'][k]
        n = [t for t in x if x[t] != y.get(t)]
        if n:
            info.append('다음 번호만 다른 표(판정에 넣지 않음): ' + ', '.join('%s %s→%s' % (t, x[t], y.get(t)) for t in n[:8]))
    if a['note']['server']['server'][:4] != b['note']['server']['server'][:4]:
        info.append('서버 설정이 다름(판정에 넣지 않음): %s / %s' % (a['note']['server']['server'], b['note']['server']['server']))
    grants = [s for s in info if s.startswith('권한 ')]
    if len(grants) > 12:   # 되살린 DB에는 표마다의 권한이 없어 모두 새로 생긴다. 로그 표와 재고 원장만 보여 주고 나머지는 수만
        logs = ('INV_STOCK_LEDGER', 'SYS_PII_ACCESS_LOG', 'SYS_ADMIN_ACTION_LOG', 'SYS_DATA_CHANGE_LOG')
        show = [g for g in grants if any(' ' + t in g for t in logs)]
        info = [s for s in info if s not in grants] + show + ['권한 그 밖에 %d개' % (len(grants) - len(show))]
    for s in info:
        print('  참고 ' + s)
    for s in bad:
        print('  다름 ' + s)
    print('표 %d개, 행 %d → %d. %s' % (len(b['data']), sum(x['rows'] for x in a['data'].values()), sum(x['rows'] for x in b['data'].values()),
                                   '통과' if not bad else '통과하지 못함 (%d건)' % len(bad)))
    return 1 if bad else 0


if __name__ == '__main__':
    v = sys.argv[1:]
    if len(v) >= 4 and v[0] == 'snap' and os.environ.get('MYSQL_PWD'):
        snap(v[1], v[2], v[3], v[v.index('--user') + 1] if '--user' in v else 'root')
    elif len(v) in (3, 4) and v[0] == 'diff' and (len(v) == 3 or v[3] in ('--redo', '--v42-44')):
        sys.exit(diff(v[1], v[2], v[3] if len(v) == 4 else ''))
    else:
        print(__doc__)
        sys.exit(2)
