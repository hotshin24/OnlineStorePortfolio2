"""PolicyKeyCoverageTest와 같은 대조를 자바 없이 해 본다 (2번). 시드의 정책 키 = 앱 PolicyKey ∪ 프로시저가 읽는 키 ∪ 나중에 쓰는 키 목록.
사용: python3 tools/pdfgen/ddl/next/policy_keys.py"""
import glob, os, re, sys
R = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), *['..'] * 4))
rd = lambda p: open(os.path.join(R, p), encoding='utf-8').read()
q = '\n'.join(open(f, encoding='utf-8').read() for f in glob.glob(R + '/db/migration/V*.sql') if not os.path.basename(f).startswith('._'))
seed = {'.'.join(x) for x in re.findall(r"(?m)^\(\d+, \d+, '([A-Z_]+_POLICY)', '([A-Z0-9_]+)',", q)}
proc = {'.'.join(x) for x in re.findall(r"CALL SYS_POLICY_(?:TEXT|INT)\('([A-Z_]+)', '([A-Z0-9_]+)'", q)}
app = {'.'.join(x) for x in re.findall(r'\("([A-Z_]+)", "([A-Z0-9_]+)"', rd('backend/src/main/java/com/shop/common/code/PolicyKey.java'))}
later = {'.'.join(l.split('\t')[:2]) for n in ('later', 'next') for l in rd(f'tools/pdfgen/util/policy_keys_{n}.tsv').splitlines() if l.strip() and l[0] != '#'}
P = lambda s: {k for k in s if k.split('.')[0].endswith('_POLICY')}
app, proc = P(app), P(proc); read = app | proc; bad = 0
for n, s in (('아무도 읽지 않는 키', seed - read - later), ('읽지만 시드에 없는 키', read - seed), ('나중 목록에 있지만 시드에 없는 키', later - seed), ('이미 읽는데 나중 목록에 남은 키', later & read)):
    if s: bad += 1; print(n, sorted(s))
print('시드', len(seed), '앱', len(app), '프로시저', len(proc), '나중', len(later), '문제', bad); sys.exit(bad > 0)
