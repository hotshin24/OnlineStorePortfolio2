"""MigrationTest의 개수를 V 파일에서 다시 센다 (2번). 합칠 때마다 같은 줄이 부딪히므로 HEAD 쪽을 두고 숫자만 고친다. 센 값이 맞는지는 GitHub의 MigrationTest가 본다.
사용: python3 tools/pdfgen/ddl/next/counts.py [--fix]"""
import glob, os, re, sys
ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), *['..'] * 4))
T = os.path.join(ROOT, 'backend/src/test/java/com/shop/common/MigrationTest.java')
fs = [f for f in glob.glob(os.path.join(ROOT, 'db/migration/V*.sql')) if not os.path.basename(f).startswith('._')]
n = {}; sql = {f: open(f, encoding='utf-8').read() for f in fs}
for q in sql.values():
    for t, b in re.findall(r'^INSERT INTO (\w+) [^;]*?VALUES\s*(.*?);[ \t]*\n', q, re.S | re.M): n[t] = n.get(t, 0) + max(1, len(re.findall(r'(?m)^\(', b)))
allq = '\n'.join(sql.values())
sys.path.insert(0, os.path.join(ROOT, 'tools', 'pdfgen', 'ddl')); import gen_next as N
want = [(r'(assertThat\(fks\)\.isEqualTo\()\d+', len(N.state(os.path.join(ROOT, 'db', 'migration'))[1])),
        (r'(applied\(\)\)\.hasSize\()\d+', len(fs)), (r'(assertThat\(tables\)\.isEqualTo\()\d+', len(re.findall(r'(?m)^CREATE TABLE ', allq))),
        *[(rf'(COUNT\(\*\) FROM {t}(?: WHERE USE_YN[^;]*?)?", Integer\.class\)\)\.isEqualTo\()\d+', n[t]) for t in
          ('SYS_CODE_GROUP', 'SYS_CODE', 'SYS_CODE_GROUP_COLUMN', 'SYS_BATCH_JOB', 'SYS_ADMIN_ROLE', 'SYS_ADMIN_PERMISSION', 'SYS_ADMIN_ROLE_PERMISSION', 'SYS_NOTIFICATION_TEMPLATE')]]
s = open(T, encoding='utf-8').read(); fix = '--fix' in sys.argv; bad = 0
if fix: s = re.sub(r'<<<<<<< [^\n]*\n(.*?)=======\n.*?>>>>>>> [^\n]*\n', r'\1', s, flags=re.S)
for p, v in want:
    m = re.findall(p.replace(r'\d+', r'(\d+)'), s); assert len(m) == 1, (p, m)
    if int(m[0][1]) != v: bad += 1; print('다름', p[:60], m[0][1], '→', v)
    if fix: s = re.sub(p, lambda k: k[1] + str(v), s)
if fix: open(T, 'w', encoding='utf-8').write(s)
print('파일', len(fs), '다른 것', bad); sys.exit(0 if fix or not bad else 1)
