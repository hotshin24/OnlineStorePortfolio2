"""새 테이블이 읽는 정책값이 V 파일에 들어 있는지 (8번이 찾은 빈틈: codes 파일은 정책값을 다루지 않아, 2차 정책값이 빠져도 알려 주지 않았다). 정책값이 없으면 SYS_POLICY_INT가 오류를 낸다.
사용: python3 tools/pdfgen/ddl/next/policy_check.py    값이 정해졌는데 빠졌으면 종료 코드 1. 값이 [미정]이면 알리기만 한다"""
import glob, importlib.util, os, re, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); D = os.path.dirname(HERE); R = os.path.dirname(D); sys.path.insert(0, D)
import codes as C
MIG = os.path.join(os.path.dirname(os.path.dirname(R)), 'db', 'migration')
ns = {}; exec(open(os.path.join(HERE, 'plan.py'), encoding='utf-8').read(), ns)
new = {t for u in ns['UNITS'] for _f, t in u.get('tables', [])}; folders = {f for u in ns['UNITS'] for f, _t in u.get('tables', [])}
sql = '\n'.join(open(f, encoding='utf-8').read() for f in glob.glob(os.path.join(MIG, 'V*.sql')) if not os.path.basename(f).startswith('._'))
have = set(re.findall(r"^\((\d+), \d+, '\w+', '(\w+)'", sql, re.M)); bad = 0
def see(gc, i, cd, val, why):
    global bad
    if any(int(x) == i and y == cd for x, y in have): return
    if val: bad += 1
    print('✗ 빠진 정책값' if val else '- 값 미정', gc, cd, i, repr(val), why)
GS = C.policies(C.generators(tempfile.mkdtemp()))
if '--sql' in sys.argv:   # --sql <V 번호> <그룹> <키> ...: 원본에서 INSERT 행을 만든다
    ver, gc, *keys = sys.argv[sys.argv.index('--sql') + 1:]; g = next(x for x in GS if x['gc'] == gc); q = lambda x: 'NULL' if x in (None, '') else "'" + str(x).replace("'", "''") + "'"; rows = []
    for n, v in enumerate(g['vals'], 1):
        if v['cd'] in keys: rows.append('(' + ', '.join([str(v['id']), str(g['gid']), q(gc), q(v['cd']), q(v['ko']), q(v['en']), q(f"{v['desc']} ({v['basis']})." if v['desc'] else v['basis']), str(n * 10), q(v['edit']), q(v['val']), q(v['unit']), q(v['type']), q(v['min']), q(v['max']), "'SYSTEM'", q('FLYWAY:' + ver)]) + ')')
    assert len(rows) == len(keys), keys
    print('INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(rows) + ';'); sys.exit()
for g in GS:
    for v in g['vals']:
        t = {x.split('.')[0] for x in v['uses']} & new
        if t: see(g['gc'], v['id'], v['cd'], v['val'], ', '.join(sorted(t)))
print('새 테이블', len(new), '빠짐', bad)
for f in sorted(folders):   # 도메인이 정책 그룹을 따로 가진 경우: 그 도메인의 POLICY가 V 파일에 이름으로라도 있는지
    s = importlib.util.spec_from_file_location('pol_' + f, os.path.join(R, f, 'data.py')); m = importlib.util.module_from_spec(s); sys.path.insert(0, os.path.join(R, f)); s.loader.exec_module(m); sys.path.pop(0)
    for r in getattr(m, 'POLICY', None) or []:
        if isinstance(r, (list, tuple)) and f"'{r[0]}'" not in sql: print('- 확인', f, r[0], (m.__name__, *map(str, r[1:4])))
# 상태 이력 대상과 데이터 변경 대상: 원본(sys/data.py)에 새 테이블이 있는데 V 파일에 없으면 빠진 것 (8번이 찾은 빈틈, V57)
p = os.path.join(R, 'sys'); sys.path.insert(0, p); s = importlib.util.spec_from_file_location('sys_src', os.path.join(p, 'data.py')); m = importlib.util.module_from_spec(s); s.loader.exec_module(m); sys.path.remove(p)
tg = {v[1] for k, vs in vars(m).items() if k.startswith('LATE_VALS') for v in vs if v[0] == 'STATUS_HIST_TARGET'} | {v[0] for v in m.CODES['TARGET_TABLE_NM']}
gone = [('상태 이력 대상', t) for t in sorted(tg & new) if f"'STATUS_HIST_TARGET', '{t}'" not in sql]
dct = set(re.findall(r"'DATA_CHANGE_TARGET', 'DCT_\d+'.*?, '([A-Z_0-9]+)', '([A-Z_0-9]+)', '(?:FACT|VALUE)'", sql))
gone += [('데이터 변경 대상', f'{x[0]}.{x[1]}') for x in m.DATA_CHANGE_TARGET if x[0] in new and (x[0], x[1]) not in dct]
for k, x in gone: print('✗ 빠진', k, x)
sys.exit(1 if bad or gone else 0)
