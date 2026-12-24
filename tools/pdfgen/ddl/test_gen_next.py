"""gen_next.py 시험 (DB 없음, 임시 폴더만 씀). V 파일을 일부러 옛 모양으로 되돌려 놓고, 도구가 만든 새 파일이 지금 단일 출처의 모양으로 정확히 데려오는지 본다.
사용: python3 tools/pdfgen/ddl/test_gen_next.py"""
import glob, os, re, shutil, sys, tempfile
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gen_next as N
MIG = os.path.join(N.ROOT, 'db', 'migration'); fail = 0
_ns = {}; exec(open(os.path.join(N.HERE, 'next', 'plan.py'), encoding='utf-8').read(), _ns)
PLANNED = [tuple(c) for u in _ns['UNITS'] for c in u.get('changes', [])]
# 시험은 1차 파일(V49까지)만 읽는다. next에 이미 있는 V50 이후와 같은 번호·표를 예로 쓰기 때문이다
_d = tempfile.mkdtemp()
for _f in glob.glob(os.path.join(MIG, 'V*__*.sql')):
    if not os.path.basename(_f).startswith('._') and N.vno(_f) < 50: shutil.copy(_f, _d)
MIG = _d


def say(name, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '✗', name, more if not ok else '')


def run(edit, units):
    d = tempfile.mkdtemp()
    for f in glob.glob(os.path.join(MIG, 'V*__*.sql')):
        if not os.path.basename(f).startswith('._'): shutil.copy(f, d)
    if edit:
        fn, a, b = edit; p = glob.glob(os.path.join(d, fn))[0]; s = open(p, encoding='utf-8').read()
        s2 = re.sub(a, b, s, count=1, flags=re.S | re.M); assert s2 != s, ('바꿀 곳을 찾지 못함', a); open(p, 'w', encoding='utf-8').write(s2)
    fs, bad, wait = N.build(N.Next(units), units, d); shutil.rmtree(d)
    # 1차 표를 고치기로 plan.py에 적은 것은 V49까지의 파일에 없는 것이 맞다
    return fs, [b for b in bad if not any(t + '.' in b and n in ('*', re.search(r'\.(\w+)', b[b.index(t):])[1]) for t, n in PLANNED)], wait


U = lambda ch, tb=(): [{'file': 'V50__t.sql', 'basis': '시험', 'tables': list(tb), 'changes': ch}]
fs, bad, wait = run(None, [])
say('지금 V 파일과 단일 출처의 차이가 없다', not bad, bad[:5]); say('뒤 차수의 부모를 기다리는 FK가 있다', len(wait) > 0); print('   기다리는 FK', len(wait))

CASES = [  # 이름, (파일, 옛 모양으로 바꿀 식), changes, 만들어질 줄에 있어야 할 것
    ('칸이 늘어남', ('V9__*.sql', r"^  SALES_CHANNEL_CD [^\n]*\n", ''), [('ORD_ORDER', 'SALES_CHANNEL_CD')], ['ADD COLUMN SALES_CHANNEL_CD', ' AFTER ']),
    ('CHECK 값이 늘어남', ('V11__*.sql', r"(CONSTRAINT CK_DLV_SHIPMENT_REQUEST_SHIPMENT_REQUEST_REASON_CD CHECK \(SHIPMENT_REQUEST_REASON_CD IN \([^)]*), '[A-Z_]+'\)", r'\1)'),
     [('DLV_SHIPMENT_REQUEST', 'CK_DLV_SHIPMENT_REQUEST_SHIPMENT_REQUEST_REASON_CD')], ['DROP CHECK CK_DLV_SHIPMENT_REQUEST_SHIPMENT_REQUEST_REASON_CD', 'ADD CONSTRAINT']),
    ('인덱스가 늘어남', ('V8__*.sql', r"^  UNIQUE KEY UK_INV_STOCK_SKU_WAREHOUSE [^\n]*\n", ''), [('INV_STOCK', 'UK_INV_STOCK_SKU_WAREHOUSE')], ['ADD UNIQUE KEY UK_INV_STOCK_SKU_WAREHOUSE']),
    ('칸의 길이가 바뀜', ('V9__*.sql', r"^  ORDER_NO VARCHAR\(\d+\)", '  ORDER_NO VARCHAR(5)'), [('ORD_ORDER', 'ORDER_NO')], ['MODIFY COLUMN ORDER_NO VARCHAR(']),
    ('테이블 설명이 바뀜', ('V8__*.sql', r"(\) ENGINE=[^\n]*COMMENT=')", r'\1옛 '), None, ["COMMENT='"]),
]
for name, edit, ch, need in CASES:
    _f, bad, _w = run(edit, [])
    left = [x for x in bad if x.startswith('배정하지 않은 차이')]
    say(f'{name}: 배정하지 않으면 멈춘다', len(bad) == 1 and len(left) == 1, bad[:4])
    if ch is None:
        t = re.search(r'\] (\w+)\.', left[0]).group(1); ch = [(t, '*')]
    fs, bad, _w = run(edit, U(ch))
    say(f'{name}: 새 파일이 지금 모양으로 데려온다', not bad and all(x in fs[0][1] for x in need), (bad[:4], fs[0][1][-400:]))
_f, bad, _w = run(('V8__*.sql', r"^  SKU_ID BIGINT NOT NULL", "  OLD_COL INT NULL,\n  SKU_ID BIGINT NOT NULL"), U([('INV_STOCK', '*')]))
say('칸을 지우는 일은 만들지 않고 멈춘다', any('손으로' in x for x in bad), bad)
_f, bad, _w = run(None, [{'file': 'V50__t.sql', 'basis': '', 'tables': [], 'changes': []}])
say('승인 결정이 없으면 멈춘다', any('basis' in x for x in bad), bad)
_f, bad, _w = run(None, [{'file': 'V49__t.sql', 'basis': '시험', 'tables': []}])
say('1차 번호를 쓰면 멈춘다', any('범위' in x for x in bad), bad)

# 뒤 차수의 부모를 만들면 1차 표가 기다리던 FK가 함께 걸린다 (CHECK 문장은 옮기지 않은 채 FK만 본다)
u = U([], [('cols', 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT')])
fs, bad, w2 = N.build(N.Next(u), u, MIG); sql = fs[0][1]
say('새 테이블을 만들고, 1차 표가 기다리던 FK 2개를 함께 건다', 'CREATE TABLE MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT' in sql
    and len(re.findall(r'^ALTER TABLE ORD_MEMBER_ORDER_DETAIL ADD CONSTRAINT|^ALTER TABLE ORD_ORDER_ITEM_DETAIL ADD CONSTRAINT', sql, re.M)) == 2 and len(w2) == len(wait) - 2, (bad[:4], sql[-500:]))
say('기다리던 칸에 값이 있는지 만들기 전에 본다', sql.index('CALL NEXT_FK_PRECHECK') < sql.index('CREATE TABLE') and sql.count('IF EXISTS (SELECT 1 FROM ORD_') == 2 and all(len(m) <= 128 for m in re.findall(r"MESSAGE_TEXT = '([^']*)'", sql)), sql[:900])

# 공통코드: 없는 것만 넣고, 넣은 것을 다시 넣지 않는다
u = [{'file': 'V50__a.sql', 'basis': '시험', 'tables': [('dlv', 'DLV_PICKUP_REQUEST')]}, {'file': 'V51__b.sql', 'basis': '시험', 'codes': True}, {'file': 'V52__c.sql', 'basis': '시험', 'codes': True}]
fs, bad, _w = N.build(N.Next(u), u, MIG); s = fs[1][1]
grp, code, col, _t = N.code_rows([s])
say('새 테이블이 쓰는 그룹·값·사용 칸을 넣는다', 'PICKUP_REASON' in grp and ('DLV_PICKUP_REQUEST', 'PICKUP_REASON_CD') in col and len(code) > 0, (grp, col))
say('있던 코드 번호를 다시 넣지 않는다', not set(code) & set(N.code_rows([open(f, encoding='utf-8').read() for f in glob.glob(os.path.join(MIG, 'V*__code_*.sql'))])[1]))
say('한 번 넣으면 다음 파일에는 넣을 것이 없다', any('V52__c.sql: 넣을 공통코드가 없음' in x for x in bad), bad[:5])
print('실패', fail); sys.exit(1 if fail else 0)
