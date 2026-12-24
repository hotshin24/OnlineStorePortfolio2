"""파일 이름 → 갈래 시험 (Docker 없이): python3 -B tools/ops_storage/test_collect.py"""
from collect import kind, size

CASES = {'#innodb_redo/#ib_redo77_tmp': 'redo', '#innodb_temp/temp_1.ibt': 'temp', 'ibtmp1': 'temp', 'undo_001': 'undo', 'binlog.000002': 'binlog', 'binlog.index': 'binlog', 'shop/ORD_ORDER.ibd': 'tables',
         'shop/SYS_PII_ACCESS_LOG#p#p202612.ibd': 'tables', 'mysql.ibd': 'system', 'mysql/general_log.CSV': 'system', 'sys/sys_config.ibd': 'system', 'ibdata1': 'system', '#ib_16384_0.dblwr': 'system', 'ca.pem': 'system', '이상한 파일': 'system'}
for name, want in CASES.items(): assert kind(name) == want, (name, kind(name))
assert size('41.74GB (6%)') == 41_740_000_000 and size('0B') == 0
print(f'{len(CASES)}개 통과')
