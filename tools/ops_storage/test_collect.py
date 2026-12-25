"""파일 이름 → 갈래 시험 (Docker 없이): python3 -B tools/ops_storage/test_collect.py"""
import os, tempfile
from collect import backups, health, kind, size

CASES = {'#innodb_redo/#ib_redo77_tmp': 'redo', '#innodb_temp/temp_1.ibt': 'temp', 'ibtmp1': 'temp', 'undo_001': 'undo', 'binlog.000002': 'binlog', 'binlog.index': 'binlog', 'shop/ORD_ORDER.ibd': 'tables',
         'shop/SYS_PII_ACCESS_LOG#p#p202612.ibd': 'tables', 'mysql.ibd': 'system', 'mysql/general_log.CSV': 'system', 'sys/sys_config.ibd': 'system', 'ibdata1': 'system', '#ib_16384_0.dblwr': 'system', 'ca.pem': 'system', '이상한 파일': 'system'}
for name, want in CASES.items(): assert kind(name) == want, (name, kind(name))
assert size('41.74GB (6%)') == 41_740_000_000 and size('0B') == 0
with tempfile.TemporaryDirectory() as t:   # 읽기가 막힌 폴더: 그 폴더만 확인할 수 없음이고 옆 폴더의 복사본은 남는다
    for d in ('open', 'shut'): os.mkdir(f'{t}/{d}'); open(f'{t}/{d}/shop-mysql_20261225_0101.sql.gz', 'w').close()
    os.chmod(f'{t}/shut', 0)
    try: b = backups([f'{t}/shut', f'{t}/open', f'{t}/none'])
    finally: os.chmod(f'{t}/shut', 0o700)
    assert [(p['name'], p['available']) for p in b['places']] == [('shut', False), ('open', True), ('none', False)] and [c['db'] for c in b['copies']] == ['shop-mysql'], b
def run(at, ext, before): return dict(health=health(dict(collectedAt=at, disks=[dict(code='EXTERNAL', available=ext)], docker=[], files=None, backup=dict(places=[])), before))
a = run('09', True, {}); b = run('10', False, a); c = run('11', False, b); e = run('12', True, c); n = run('09', False, {})   # 됨 → 안 됨 → 계속 안 됨 → 다시 됨, 처음부터 안 됨
assert [(x['health'][0]['lastOkAt'], x['health'][0]['failedSince']) for x in (a, b, c, e, n)] == [('09', None), ('09', '10'), ('09', '10'), ('12', None), (None, '09')]
import sessions as ss, tempfile as tf, os as o_
assert [ss.number(x) for x in ('s1', 's4-p2', 's5_run', 's8_2차재설계', 's30', 'ops', 'site', 's', 'xs1')] == [1, 4, 5, 8, 30, None, None, None, None]
with tf.TemporaryDirectory() as t:
    for n in ('s1', 's4-p2', 's4-wt', 'ops', 's9'): o_.mkdir(f'{t}/{n}')
    o_.symlink(f'{t}/s1', f'{t}/s7'); open(f'{t}/s1/a', 'wb').write(b'x' * 100_000)
    got = ss.measure(t, lambda p: None if p.endswith('s9') else 10)
    assert got == [dict(session=1, bytes=10), dict(session=4, bytes=20), dict(session=9, bytes=None)], got
    assert ss.du(f'{t}/s1') >= 100_000 and ss.du(f'{t}/none') is None
    T = '2026-12-25T%s:05:00+09:00'; a = ss.sessions(t, None, T % '10', lambda p: 1); calls = []
    assert ss.sessions(t, a, T % '17', lambda p: calls.append(p)) is a and not calls          # 8시간이 안 됐으면 재지 않고 잰 때도 그대로
    assert ss.sessions(t, a, T % '18', lambda p: 2)['measuredAt'] == T % '18'
    assert ss.sessions(f'{t}/none', a, T % '20', lambda p: 2) is a
print(f'{len(CASES)}개 통과')
