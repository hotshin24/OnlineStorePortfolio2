"""MigrationTest의 개수를 V 파일에서 다시 센다 (2번). 합칠 때마다 같은 줄이 부딪히므로 HEAD 쪽을 두고 숫자만 고친다. 센 값이 맞는지는 GitHub의 MigrationTest가 본다.
사용: python3 tools/pdfgen/ddl/next/counts.py [--fix]"""
import glob, os, re, sys
ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), *['..'] * 4))
T = os.path.join(ROOT, 'backend/src/test/java/com/shop/common/MigrationTest.java')
fs = [f for f in glob.glob(os.path.join(ROOT, 'db/migration/V*.sql')) if not os.path.basename(f).startswith('._')]
num = [re.match(r'V(\d+)__', os.path.basename(f))[1] for f in fs]; dup = sorted({x for x in num if num.count(x) > 1}, key=int)
if dup: sys.exit('같은 번호의 V 파일이 둘 이상: ' + ', '.join('V' + x for x in dup) + '. Flyway가 시작하지 못한다. 하나를 새 번호로 옮긴다')
n = {}; sql = {f: open(f, encoding='utf-8').read() for f in fs}
for q in sql.values():
    for t, b in re.findall(r'^INSERT INTO (\w+) [^;]*?VALUES\s*(.*?);[ \t]*\n', q, re.S | re.M): n[t] = n.get(t, 0) + max(1, len(re.findall(r'(?m)^\(', b)))
allq = '\n'.join(sql.values())
# 메뉴의 권한을 통째로 주는 INSERT … SELECT (V313): 그 메뉴의 권한 행 수만큼
for menu in re.findall(r"INSERT INTO SYS_ADMIN_ROLE_PERMISSION [^;]*?SELECT \d+, ADMIN_PERMISSION_ID[^;]*?FROM SYS_ADMIN_PERMISSION WHERE MENU_CD = '(\w+)';", allq):
    n['SYS_ADMIN_ROLE_PERMISSION'] += len(re.findall(rf"\(\d+, '{menu}', '", allq))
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
# 앱 배치의 수: 코드의 @BatchJob("…")를 세어 BatchAdminTest의 숫자 두 곳을 맞춘다
B = os.path.join(ROOT, 'backend/src/test/java/com/shop/batch/admin/BatchAdminTest.java'); jobs = 0
for d, _, names in os.walk(os.path.join(ROOT, 'backend/src/main/java')):
    for x in names:
        if not x.endswith('.java') or x.startswith('._'): continue
        q = open(os.path.join(d, x), encoding='utf-8').read()
        if '@ConditionalOnProperty' in q: continue   # 설정으로 켤 때만 만들어지는 배치(정산의 RevenueBatch)는 기본 서버에 없다
        jobs += len(re.findall(r'(?m)^(?! *(?:\*|//)).*@BatchJob\(', q))
s = open(B, encoding='utf-8').read()
if fix: s = re.sub(r'<<<<<<< [^\n]*\n(.*?)=======\n.*?>>>>>>> [^\n]*\n', r'\1', s, flags=re.S)
for p in (r'(jobs\.codes\(\)\)\.hasSize\()(\d+)', r'(앱 배치 )(\d+)'):
    m = re.search(p, s); assert m, p
    if int(m[2]) != jobs: bad += 1; print('다름 앱 배치', m[2], '→', jobs)
    if fix: s = re.sub(p, lambda k: k[1] + str(jobs), s, count=1)
if fix: open(B, 'w', encoding='utf-8').write(s)
print('파일', len(fs), '앱 배치', jobs, '다른 것', bad); sys.exit(0 if fix or not bad else 1)
