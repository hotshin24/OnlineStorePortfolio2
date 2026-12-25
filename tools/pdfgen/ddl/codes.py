# 공통코드 시드 Flyway 파일 V18~V25 (구현 결정 IM-566 A·IM-567 A, 공통코드 CM-9 A·CM-11 A·CM-13 A·CM-24 B). 도메인별 파일 하나씩, SYS 소유 그룹을 먼저 넣는다.
# 도메인 공통코드 생성기(<도메인>/cmm.py)를 회원부터 차례로 돌려 그 메모리 자료(그룹, 값, 번호)를 읽고, 1차 DDL(db/migration V1~V12)의 컬럼·CHECK 값 목록과 맞춘다.
#   그룹 포함: 1차 테이블 컬럼이 쓰는 그룹 + 컬럼이 없는 1차 그룹(NOCOL) + 정책 그룹 8개 + 참조 그룹
#   값 포함: 1차 CHECK에 있는 값 전부(DB가 이미 받는 값이라 CHECK 대조 CM-14 A가 맞으려면 있어야 한다) / CHECK가 없으면 1차 값
#   정책값: 1차에 쓰는 값만(값이 [미정]이거나 기능이 1차가 아니면 그 차수 파일에서). 허용 범위·수정 금지는 util/policy_range.py
# 사용: python3 tools/pdfgen/ddl/codes.py db/migration
import os, sys, re, glob, io, json, runpy, tempfile, contextlib
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); ROOT = os.path.dirname(os.path.dirname(R))
sys.path.insert(0, os.path.join(R, 'util'))
import policy_range as PR
from shared_groups import SHARED_SYS
import code_names as CN  # 그룹 한글 이름 고정 (공통 명명 정책 2026-12-21)
sys.path.insert(0, HERE)
import check_values as CV  # CHECK 식에서 코드 값 읽기 (긍정·부정 조건 구분)
CHAIN = ['prd', 'dlv', 'ord', 'pay', 'inv', 'wms', 'common', 'adm', 'sys', 'bat', 'ntf', 'clm', 'prm', 'dsp', 'rvw', 'cs', 'stat', 'stl', 'sou']


def generators(work, upto='sou'):
    """도메인 생성기를 차례로 돌려 {폴더: 전역 변수}를 돌려준다"""
    G = {}
    path = lambda d: os.path.join(work, d, 'code_ids_%s.json' % {'common': 'cmm'}.get(d, d))
    def run(d, *args):
        os.makedirs(os.path.join(work, d), exist_ok=True)
        keep, mods, argv = list(sys.path), set(sys.modules), sys.argv
        sys.argv = [os.path.join(R, d, 'cmm.py'), *args]; sys.path.insert(0, os.path.join(R, d))
        try:
            with contextlib.redirect_stdout(io.StringIO()): G[d] = runpy.run_path(sys.argv[0])
        finally:
            sys.path[:] = keep; sys.argv = argv
            for m in set(sys.modules) - mods:
                if 'pdfgen' in (getattr(sys.modules[m], '__file__', None) or ''): del sys.modules[m]
    M = os.path.join(work, 'cmm', 'code_ids.json')
    run('cmm', os.path.join(work, 'cmm', 'cmm.html'))
    run('prd', os.path.join(work, 'prd', 'cmm.html'), M)
    run('dlv', os.path.join(work, 'dlv', 'cmm.html'), M, path('prd'))
    run('ord', os.path.join(work, 'ord'), M, path('prd'), path('dlv'))
    run('dlv', os.path.join(work, 'dlv', 'cmm.html'), M, path('prd'), path('ord'))
    base = [M, path('prd'), path('dlv'), path('ord')]
    for d in CHAIN[3:]:
        a = base if d != 'ntf' else [x for x in base if x != path('sys')] + [path('sys')]
        run(d, os.path.join(work, d), *a); base.append(path(d))
        if d == upto: break
    return G


# ---- 1차 DDL 읽기 ----
def ddl_tables(sql=None):
    """sql: 2~4차 도구(gen_next.py)가 주는 CREATE TABLE 글. 없으면 1차 파일 V1~V12"""
    out = {}
    for src in ([sql] if sql is not None else [open(f, encoding='utf-8').read() for n in range(1, 13) for f in glob.glob(os.path.join(ROOT, 'db', 'migration', f'V{n}__*.sql'))]):
        if True:
            for m in re.finditer(r'CREATE TABLE (\w+) \((.*?)\n\) ENGINE', src, re.S):
                cols = re.findall(r'^  ([A-Z][A-Z0-9_]*) (?!KEY|\()[A-Z]', m.group(2), re.M)
                ck = {c: re.findall(r"'([^']*)'", v) for c, v in re.findall(r'CHECK \((\w+) IN \(([^()]*)\)\)', m.group(2))}
                # 이름 있는 CHECK마다 식을 해석한다 (ddl/check_values.py, 2026-12-21 보완: NOT IN·<> 값은 근거가 아니다).
                #   anyv  : 시드에 넣을 값의 근거. 긍정 조건 `c IN`·`c =`의 값만 (조건부 IN, CASE WHEN 안 포함)
                #   full  : 한 CHECK가 통과시키는 NULL 아닌 값의 상한이 값 목록이면 그 집합 (전체 그룹 열거 판정, 아래 collect)
                #   gdom  : 값만 내는 생성 컬럼(예 출고 요청 상품 대상 유형)이 가질 수 있는 값. CHECK의 NOT IN·<>·ELSE 갈래를 그 안에서 계산한다
                gdom = {g.group(1): CV.generated_domain(g.group(2)) for g in re.finditer(r'^  (\w+) [^\n]*? GENERATED ALWAYS AS \((.*?)\) (?:VIRTUAL|STORED)', m.group(2), re.M)}
                anyv, percon = {}, {}
                for l in m.group(2).split('\n'):
                    if not (l.startswith('  CONSTRAINT ') and ' CHECK (' in l): continue
                    body = CV.check_body(l)
                    for c in CV.columns(body):
                        ev, al = CV.analyze(body, c, gdom.get(c))
                        anyv.setdefault(c, []).extend(x for x in ev if x not in anyv[c])
                        if al is not None: percon.setdefault(c, []).append(set(al))
                for c, v in ck.items(): anyv.setdefault(c, []).extend(x for x in v if x not in anyv.get(c, []))
                out[m.group(1)] = ([c for c in cols if c not in ('CONSTRAINT', 'PRIMARY', 'UNIQUE', 'KEY', 'INDEX')], ck, anyv, percon)
    return out


DOM = {'MBR': 'cmm', 'PRD': 'prd', 'DLV': 'dlv', 'ORD': 'ord', 'PAY': 'pay', 'INV': 'inv', 'SCM': 'wms', 'CLM': 'clm'}
OWN = {'cmm': 'MBR', 'prd': 'PRD', 'dlv': 'DLV', 'ord': 'ORD', 'pay': 'PAY', 'inv': 'INV', 'wms': 'SCM', 'common': 'SYS', 'adm': 'SYS', 'sys': 'SYS', 'bat': 'SYS', 'ntf': 'SYS', 'stat': 'SYS', 'clm': 'CLM',
       'prm': 'PRM', 'dsp': 'PRM', 'rvw': 'PRM', 'cs': 'CLM', 'stl': 'SCM', 'sou': 'SCM'}  # 2~4차 (gen_next.py)
FOLDER = {}  # 2~4차 도구가 채우는 {테이블: 단일 출처 폴더}. 비어 있으면 1차 규칙 그대로
LATER_DOMS = ('prm', 'dsp', 'rvw', 'cs', 'stl', 'sou')
def dom_of(t):
    if t in FOLDER: return FOLDER[t]
    if not t.startswith('SYS_'): return DOM[t[:3]]
    if t.startswith('SYS_CODE'): return 'common'
    if t.startswith('SYS_ADMIN_') and t != 'SYS_ADMIN_ACTION_LOG': return 'adm'
    return 'bat' if t.startswith('SYS_BATCH') else 'ntf' if t.startswith('SYS_NOTIFICATION') else 'stat' if t.startswith('SYS_STAT_') else 'sys'
# 생성기 자료로 그룹이 정해지지 않는 컬럼 (재사용 그룹, 다른 이름)
COL_GROUP = {'BEFORE_CLOSING_STATUS_CD': 'SETTLEMENT_CLOSING_STATUS',  # 다시 열기의 열기 전 상태 (WC-460 A)
             
 'CONDITION_PAYMENT_METHOD_CD': 'PAYMENT_METHOD', 'CONDITION_CARD_COMPANY_CD': 'CARD_COMPANY', 'CONDITION_EASY_PAY_PROVIDER_CD': 'EASY_PAY_PROVIDER', 'LAST_FAILURE_REASON_CD': 'PAYMENT_FAILURE_REASON',
 'SALES_CHANNEL_CD': 'SALES_CHANNEL', 'JOIN_CHANNEL_CD': 'SALES_CHANNEL', 'MALL_DISPLAY_CHANNEL_CD': 'SALES_CHANNEL', 'OS_CD': 'OPERATING_SYSTEM',
 'FIT_CD': 'FIT', 'STYLE_MOOD_CD': 'STYLE_MOOD', 'SECONDARY_STYLE_MOOD_CD': 'STYLE_MOOD', 'DEFAULT_STYLE_MOOD_CD': 'STYLE_MOOD',
 'VIRTUAL_ACCOUNT_BANK_CD': 'BANK', 'TRANSFER_BANK_CD': 'BANK', 'REFUND_BANK_CD': 'BANK', 'SIDO_CD': 'SIDO', 'MIN_PURCHASE_GRADE_CD': 'MEMBER_GRADE', 'ORDER_GRADE_CD': 'MEMBER_GRADE',
 'ORDER_MEMBER_TYPE_CD': 'MEMBER_TYPE', 'USUAL_TOP_SIZE_CD': 'TOP_SIZE', 'USUAL_BOTTOM_SIZE_CD': 'BOTTOM_SIZE', 'USUAL_WAIST_SIZE_CD': 'WAIST_SIZE', 'USUAL_SHOE_SIZE_CD': 'SHOE_SIZE',
 'PII_RETENTION_REASON_CD': 'PII_RETENTION_REASON', 'REQUEST_CHANNEL_CD': 'REQUEST_CHANNEL', 'TARGET_TABLE_NM': 'STATUS_HIST_TARGET'}
# 값이 행마다 다른 그룹에 있는 컬럼: SKU 사이즈는 스타일의 사이즈 체계(TOP_SIZE·BOTTOM_SIZE·WAIST_SIZE·SHOE_SIZE·FREE_SIZE) 그룹의 값이라
# 사용 컬럼 행(컬럼마다 그룹 하나, CM-13 A)을 두지 않는다. 저장 때 앱이 그 체계 그룹으로 확인한다 (상품 결정 3 B, 구현 IM-566 A)
# 상태 이력과 컬럼 이름만 같은 두 로그: 데이터 변경 로그의 대상은 DATA_CHANGE_TARGET의 ATTR1(SY-5 A, SY-6 A), 관리자 작업 로그는 작업한 테이블 아무거나(SY-7 A)라
# STATUS_HIST_TARGET의 사용 컬럼이 아니다 (2026-12-17 1차 통합 점검에서 매일 검증 UNKNOWN_CODE_VALUE 거짓 위반으로 찾음)
SKIP_COLS = {('MBR_DELIVERY_ADDRESS', 'SIGUNGU_CD'),  # 시군구는 법정동 코드 앞 5자리 생성 컬럼, 값 목록이 외부 표준(C-228 B)이라 시드 없음 (주문 칸과 같음, C-311 A)
             ('MBR_TAG', 'TAG_CD'),  # 태그는 관리자가 표에 만든다. 같은 이름을 공통코드에 한 벌 더 두지 않는다 (C-401 A 반영 해석, 2026-12-25)
             ('PRD_SKU', 'SIZE_CD'), ('SYS_DATA_CHANGE_LOG', 'TARGET_TABLE_NM'), ('SYS_ADMIN_ACTION_LOG', 'TARGET_TABLE_NM'), ('SYS_EVIDENCE_RETENTION_EXTENSION', 'TARGET_TABLE_NM'),
             ('SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE', 'TARGET_TABLE_NM')}   # 정산 차이가 가리키는 표. 상태 이력 대상의 값 목록이 아니다
# 컬럼이 없는 1차 그룹 (JSON 안의 값, 앱 판단, 공통코드 자체 참조)
NOCOL = {'CARE_SYMBOL', 'MEASUREMENT_PART', 'FIBER', 'SALE_SUSPENSION_REASON', 'TOP_SIZE', 'BOTTOM_SIZE', 'WAIST_SIZE', 'SHOE_SIZE', 'FREE_SIZE', 'POLICY_UNIT', 'ATTR_VALUE_TYPE',
         'DATA_CHANGE_TARGET', 'DATA_CHANGE_RECORD_MODE', 'OWNER_DOMAIN', 'PREFERENCE_DIMENSION'} - {'PREFERENCE_DIMENSION'}
POLICY = ['MEMBER_POLICY', 'PRODUCT_POLICY', 'ORDER_POLICY', 'PAYMENT_POLICY', 'DELIVERY_POLICY', 'STOCK_POLICY', 'ADMIN_POLICY', 'SYSTEM_POLICY', 'BATCH_POLICY', 'NOTIFICATION_POLICY', 'STAT_POLICY', 'AI_POLICY']
POLICY_ATTR = [('정책값', 'TEXT', None), ('단위', 'CODE', 'POLICY_UNIT'), ('값 형식', 'CODE', 'ATTR_VALUE_TYPE'), ('허용 최소', 'TEXT', None), ('허용 최대', 'TEXT', None)]


def clean(s):
    """문서용 표시(백틱, 확정 표시, 관련 정보)를 뺀 설명"""
    s = str(s or '').split('\x1e')[0]
    s = re.sub(r'\s*\[확정 [^\]]*\]', '', s).replace('`', '').replace('<wbr>', '').strip()
    return s
def cut(s, n):
    s = clean(s)
    return s if len(s) <= n else s[:n - 8].rstrip() + '(정의서 참조)'[:8]


def collect(work=None, sql=None, later=()):
    """(그룹 목록, 컬럼 목록). 그룹: dict(gid, gc, ko, en, own, attrs[(이름, 형식, 참조)], desc, vals[dict(id, cd, ko, en, desc, attr[5], edit, use)])"""
    tmp = None
    if work is None: tmp = tempfile.TemporaryDirectory(); work = tmp.name
    G = generators(work)
    ids, src = {}, {}          # ids[그룹][값] = CODE_ID, src[그룹] = dict(ko, en, vals, dom, phase)
    def put(gc, d, gid, ko, en, vals, phase='1차'):
        assert gc not in src, gc
        src[gc] = dict(d=d, gid=gid, ko=ko, en=en, phase=phase, vals=[(v[0], v[1], v[2], v[3] if len(v) > 3 else '', (list(v[4]) if len(v) > 4 and isinstance(v[4], (list, tuple)) else []), v) for v in vals])
    for d, g in G.items():
        if d in LATER_DOMS and d not in later: continue  # 클레임은 2026-12-20 차수-20으로 1차
        if d == 'ord':
            cs = g['CODES']; lab = {c[0]: (c[1], c[2]) for t in g['T'] for _, cc in t['cols'] for c in cc}
            for col, gc in g['NAME'].items():
                x = g['GROUPS'][gc]; ko, en = lab.get(col, (gc, gc))
                put(gc, 'ord', x['gid'], CN.ko(gc, re.sub(r'\s*코드$', '', ko)), re.sub(r'\s*Code$', '', en), cs[col])
                ids[gc] = dict(g['COLMAP'][col])
            continue
        CID = {}
        for k, i in g['CODEID'].items():
            if isinstance(k, tuple): CID.setdefault(k[0], {})[k[1]] = i
        rows = list(g.get('G', [])) + (list(g.get('PAY_LATE_GROUPS', [])) if d == 'pay' else [])
        for x in rows:
            if x[0] in src: continue
            if d == 'cmm': gc, ko, en, vals, ph = x[0], x[1], x[2], x[6], '1차'
            elif d == 'prd': gc, ko, en, vals, ph = x[0], x[1], x[2], x[6], '1차'
            else: gc, ko, en, vals, ph = x[0], x[2], x[3], x[7], x[6]
            put(gc, d, g['GID'][gc], ko, en, vals, ph); ids[gc] = CID.get(gc, {})
            if d in ('cmm', 'prd'): src[gc]['attrs'] = list(x[5]) if x[5] else []
    s = G['sys']
    src['DATA_CHANGE_TARGET'] = dict(d='sys', gid=s['GID']['DATA_CHANGE_TARGET'], ko='데이터 변경 로그 대상 항목', en='Data Change Log Target', phase='1차', dct=s['DCT'], vals=[])
    ids['DATA_CHANGE_TARGET'] = {k[1]: i for k, i in s['CODEID'].items() if k[0] == 'DATA_CHANGE_TARGET'}
    # 회원 보유 사유 그룹에 다른 도메인이 더한 값, 접수 경로 EMAIL
    for d in ('ord', 'pay', 'dlv', 'adm'):
        for v in G[d]['CODES'].get('PII_RETENTION_REASON_CD', []):
            if v[0] not in ids['PII_RETENTION_REASON']:
                ids['PII_RETENTION_REASON'][v[0]] = G[d]['COLMAP']['PII_RETENTION_REASON_CD'][v[0]]
                src['PII_RETENTION_REASON']['vals'].append((v[0], v[1], v[2], v[3], [], v))

    # ---- 컬럼 → 그룹 ----
    byid = {i: gc for gc, m in ids.items() for i in m.values()}
    T = ddl_tables(sql); cols = []
    for t, (cs, ck, anyv, percon) in T.items():
        g = G[dom_of(t)]
        for c in cs:
            if c.endswith('_YN') or not (c.endswith('_CD') or c in COL_GROUP) or (t, c) in SKIP_COLS: continue
            gc = 'ACTOR_TYPE' if c.endswith('_BY_TYPE_CD') else COL_GROUP.get(c)
            if not gc:
                cm = g.get('COLMAP_T', {}).get((t, c)) or g.get('COLMAP', {}).get(c)  # COLMAP_T: 이름은 같고 값 목록이 다른 칸 (테이블, 칸)
                cand = {byid[i] for i in cm.values() if i in byid} if cm else {x[0] for x in g.get('G', []) if isinstance(x, tuple) and any(isinstance(y, str) and f'`{t}.{c}`' in y for y in x)}
                if len(cand) == 1: gc = cand.pop()
            if not gc:
                assert c not in ck, f'{t}.{c}: CHECK 값 목록이 있는데 그룹을 모름'
                continue
            assert gc in src, (t, c, gc)
            full = c in ck or any(set(ids[gc]) and set(ids[gc]) <= x for x in percon.get(c, []))
            cols.append((t, c, gc, 'Y' if full else 'N', anyv.get(c)))
    # 다른 도메인이 공유 그룹에 더한 값 (번호는 더한 도메인 블록): 예 결제가 더한 서명 검증 대기 PENDING
    for t, c, gc, yn, vs in cols:
        g = G[dom_of(t)]
        for v in (g.get('CODES', {}).get(c, []) if vs else []):
            if v[0] in vs and v[0] not in ids[gc]:
                ids[gc][v[0]] = g['COLMAP'][c][v[0]]; src[gc]['vals'].append((v[0], v[1], v[2], v[3] if len(v) > 3 else '', [], v))
    use = {c[2] for c in cols} | NOCOL
    allow = {}
    for t, c, gc, yn, vs in cols:
        if vs: allow.setdefault(gc, set()).update(vs)
    for gc, vs in allow.items():
        miss = vs - set(ids[gc]); assert not miss, f'{gc}: CHECK에 있고 공통코드에 없는 값 {sorted(miss)}'

    loose = {c[2] for c in cols if c[3] == 'N'}  # CHECK 없는 컬럼도 쓰는 그룹 (예: 회원 개인정보 보유 사유)
    # ---- 추가 속성 ----
    fmt = {}
    for d in ('dlv', 'pay', 'inv', 'wms'):
        for col, fs in G[d].get('ATTR_FMT', {}).items():
            for gc, m in ids.items():
                if col in G[d]['COLMAP'] and set(G[d]['COLMAP'][col].values()) & set(m.values()): fmt[gc] = fs
    NM = {'SHIPMENT_REQUEST_REASON': ['내부 목표 영업일 수'], 'DELIVERY_SERVICE_TYPE': ['주문 마감 시각', '약정 일수', '보상 방식'], 'NON_ORDER_SHIPMENT_TYPE': ['정산 전기 계정'],
          'PAYMENT_FAILURE_REASON': ['쓰는 결제 상태', '사유 묶음'], 'PAYMENT_MANUAL_CHECK_REASON': [None, '사유 묶음'], 'STOCK_LEDGER_REASON': ['회계 구분', '가마감 입력 가능'],
          'REMOTE_AREA': ['도서산간 추가 배송비'], 'PICKUP_REASON': ['내부 목표 영업일 수'], 'STOCK_EXCEPTION_TYPE': ['대상'], 'WAREHOUSE_LOCATION_USAGE': ['재고 대사 버킷'], 'PERMISSION_ACTION': ['개인정보 권한'], 'ORDER_ITEM_STATUS_CHANGE_REASON': ['업무 발생 일시 출처'],
          'NOTIFICATION_TYPE': ['광고성', '채널 순서', '수신 설정 주제', '우선순위', '보관 개월'], 'DATA_CHANGE_TARGET': ['테이블', '컬럼', '기록 방식', '차수']}
    FIX = {'PERMISSION_ACTION': [('YN', None)], 'ORDER_ITEM_STATUS_CHANGE_REASON': [('TEXT', None)], 'NOTIFICATION_TYPE': [('YN', None), ('TEXT', None), ('TEXT', None), ('INTEGER', None), ('TEXT', None)],
           'DATA_CHANGE_TARGET': [('TEXT', None), ('TEXT', None), ('CODE', 'DATA_CHANGE_RECORD_MODE'), ('TEXT', None)]}
    PROV = {'SALES_SHIPMENT', 'RESHIP_SHIPMENT', 'NON_ORDER_SHIPMENT', 'RETURN_INBOUND', 'DIRECT_RETURN_INBOUND', 'RETURN_INSPECTION', 'COURIER_RETURN_INBOUND', 'COURIER_RETURN_INSPECTION', 'STOCKTAKE_ADJUSTMENT', 'CONSUMER_WITHDRAWAL_RETURN'}  # 가마감 입력 가능 Y 10개 (IC-277 A, IC-544 A)
    def attr(gc, v):
        cd, desc, av = v[0], str(v[3]), v[4]
        a = [None] * 5
        if av: 
            for i, x in enumerate(av[:5]): a[i] = clean(x) or None
            return a
        def m(p): 
            z = re.search(p, desc); return z.group(1).strip() if z else None
        if gc == 'STOCK_LEDGER_REASON':
            x = m(r'`ATTR1` ([^(\[,.]+)'); a[0] = None if not x or x.startswith('해당 없음') else x; a[1] = 'Y' if cd in PROV else 'N'
        elif gc == 'PAYMENT_FAILURE_REASON': a[0], a[1] = m(r'`ATTR1` (\w+)'), m(r'`ATTR2` (\w+)')
        elif gc.endswith('MANUAL_CHECK_REASON'): a[1] = m(r'`ATTR2`(?: =)? `?(\w+)')
        elif gc in ('WAREHOUSE_LOCATION_USAGE', 'PERMISSION_ACTION', 'SHIPMENT_REQUEST_REASON', 'PICKUP_REASON', 'REMOTE_AREA'): a[0] = m(r'`ATTR1` = `?(\w+)')
        elif gc == 'STOCK_EXCEPTION_TYPE': a[0] = m(r'대상 ([가-힣·]+(?: [가-힣]+)*)')
        elif gc == 'ORDER_ITEM_STATUS_CHANGE_REASON': a[0] = m(r'OC-350 A\): (.+?) \(OC-284 C\)')
        elif gc == 'NOTIFICATION_TYPE':
            a[0] = m(r'광고성 (\w)'); ch = m(r'대체 순서 ([A-Z_ →]+)') or m(r'채널 ([A-Z_, ]+)'); a[1] = ','.join(re.findall(r'[A-Z_]+', ch or '')) or None
            a[2] = m(r'수신 설정 주제 `(\w+)`'); a[3] = m(r'우선순위 (\d+)'); k = m(r'보관 (\d+)개월'); a[4] = k or ('PURGE' if '정보 파기 때' in desc else None)
        return a

    # ---- 그룹·값 ----
    out = []
    pv = {('cmm'): {}, }
    for gc, x in src.items():
        if gc in POLICY or gc not in use: continue
        d = x['d']; m = ids[gc]
        at = [(n, *FIX[gc][i]) for i, n in enumerate(NM[gc])] if gc in FIX else []
        if not at and gc in fmt:
            for n, ty, *r in fmt[gc]: at += [None] * (n - len(at)); at[n - 1] = ((NM[gc] if gc in NM else [None, '사유 묶음'])[n - 1], ty, r[0] if r else None)
        if not at and d == 'cmm' and x.get('attrs'):
            for i, n in enumerate(x['attrs']):
                f = G['cmm']['ATTR_FMT'][gc][i]; at.append((clean(n), 'CODE', f[5:]) if f.startswith('CODE:') else (clean(n), f, None))
        if not at and d == 'prd' and x.get('attrs'): at = [(clean(n), 'TEXT', None) for n in x['attrs']]
        vals = []
        if gc == 'DATA_CHANGE_TARGET':
            for r in x['dct']:
                cd, t, c = r[0], r[1], r[2]
                ph = next(z for z in r if isinstance(z, str) and re.fullmatch(r'\d차', z)); mode = next(z for z in r if z in ('VALUE', 'FACT'))
                if ph != '1차': continue
                nm = [z for z in r[3:] if isinstance(z, str) and z not in (mode, ph)]
                vals.append(dict(id=m[cd], cd=cd, ko=nm[0], en=nm[1], desc=nm[2] if len(nm) > 2 else '', attr=[t, c, mode, ph, None], edit='N'))
        else:
            cp = G[d].get('CODE_PHASE', {}) if isinstance(G[d].get('CODE_PHASE'), dict) else {}
            colnames = {c[1] for c in cols if c[2] == gc}
            for v in x['vals']:
                if v[0] not in m: continue
                if gc in allow and (v[0] in allow[gc] or gc not in loose):
                    if v[0] not in allow[gc]: continue
                else:
                    ph = next((p for (c, k), p in cp.items() if k == v[0] and c in colnames), '1차')
                    if d == 'cmm' and colnames:
                        from_order = G['cmm']['PHASE_VAL']
                        ph = next((p for (t, c, k), p in from_order.items() if k == v[0] and c in colnames), ph)
                    if not str(ph).startswith('1차') and not str(ph).startswith('FK'): continue
                a = attr(gc, v)
                vals.append(dict(id=m[v[0]], cd=v[0], ko=short(clean(v[1])), en=clean(v[2]), desc=cut(v[3], 500), attr=a, edit='N' if gc == 'PII_RETENTION_REASON' else 'Y'))
            for z in allow.get(gc, ()): assert any(v['cd'] == z for v in vals), (gc, z)
        own = 'SYS' if gc in SHARED_SYS or (d == 'cmm' and gc in (G['cmm']['CMM_OWNED'] | G['cmm']['CMM_SHARED'])) else OWN[d]
        out.append(dict(gid=x['gid'], gc=gc, ko=clean(x['ko']), en=clean(x['en']), own=own, attrs=(at + [None] * 5)[:5], vals=vals, desc=''))
    for p in policies(G): 
        rows = [r for r in p['vals'] if r['seed']]
        out.append(dict(gid=p['gid'], gc=p['gc'], ko=p['ko'], en=p['en'], own=p['own'], attrs=POLICY_ATTR, desc='배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)',
                        vals=[dict(id=r['id'], cd=r['cd'], ko=r['ko'], en=r['en'], desc=cut(r['desc'], 500), attr=[r['val'] or None, r['unit'] or None, r['type'], r['min'] or None, r['max'] or None], edit=r['edit']) for r in rows]))
    have = {g['gc'] for g in out}
    for g in out:
        for a in list(g['attrs']):
            # 참조 그룹이 뒤 차수면 그 칸의 뜻·형식·값은 그 차수 파일에서 채운다 (CM-24 B). 예: 비주문 출고 유형의 정산 전기 계정(4차)
            if a and a[2] and a[2] not in have: g['attrs'][g['attrs'].index(a)] = None; print('뒤 차수 참조라 비움:', g['gc'], a[0], a[2])
    cols = [(t, c, gc, yn) for t, c, gc, yn, _ in cols]
    check(out)
    if tmp: tmp.cleanup()
    return out, cols, G


# 회원 정책값은 원본에 차수 칸이 없다. 1차 기능이 읽는 값과 1차 삭제 배치가 쓰는 값
MBR_PH = {'PAYMENT_PIN_LOCK_COUNT': '2차', 'EMPLOYEE_REVERIFICATION_CYCLE': '2차', 'UNSUBSCRIBE_LINK_VALID_PERIOD': '2차', 'RETURN_ABUSE_RATE': '2차',
          'DORMANT_AFTER_NO_LOGIN': '2차', 'DORMANT_ADVANCE_NOTICE': '2차', 'ANALYTICS_DATA_DELETION_MAX_ATTEMPT': '2차',
          'RECENTLY_VIEWED_DISPLAY_LIMIT': '3차', 'RECENTLY_VIEWED_RETENTION': '3차', 'RESTOCK_SENT_RETENTION': '3차', 'RESTOCK_REQUEST_VALID_PERIOD': '3차', 'RESTOCK_REQUEST_MAX_COUNT': '3차', 'RESTOCK_SEND_MULTIPLIER': '3차',
          'PREFERENCE_PERIOD': '3차', 'PREFERENCE_HALF_LIFE': '3차', 'PREFERENCE_HALF_SCORE_ORDER_COUNT': '3차', 'PREFERENCE_SELECTED_SCORE': '3차', 'PREFERENCE_RULE_VER': '3차', 'MEMBER_TAG_RELEASED_RETENTION': '3차', 'MEMBER_TAG_RULE_MAX_PERIOD': '3차', 'WISH_PRICE_DROP_SEND_YN': '3차'}  # C-404 B, C-401 A
MBR_P1 = ({k for g, k in PR.RANGE if g == 'MEMBER_POLICY'} | {'REFRESH_TOKEN_FAMILY_RETENTION_PERIOD'}) - set(MBR_PH)   # 2차 값도 허용 범위를 가질 수 있다 (CM-58 A)
def policies(G):
    """1차 정책 그룹 11개의 모든 정책값 (정책값 목록 PDF common/policy_list.py도 읽는다)"""
    out = []
    def row(gc, i, cd, ko, en, val, unit, ty, mn, mx, desc, basis, uses, ph):
        a, b = PR.rng(gc, cd)
        return dict(id=i, cd=cd, ko=clean(ko), en=clean(en), val=clean(val) if val != '[미정]' else '', unit=unit or '', type=ty, min=a or mn or '', max=b or mx or '', desc=clean(desc), basis=clean(basis), uses=uses, phase=ph,
                    edit=PR.edit_yn(gc, cd), seed=ph == '1차' and val not in ('', '[미정]'))
    c = G['cmm']; x = next(x for x in c['G'] if x[0] == 'MEMBER_POLICY')
    _mb = (MBR_P1 | set(MBR_PH)) - {k for g, k in PR.NS127 if g == 'MEMBER_POLICY'}; assert {v[0] for v in x[6]} == _mb, {v[0] for v in x[6]} ^ _mb
    out.append(dict(gid=c['GID']['MEMBER_POLICY'], gc='MEMBER_POLICY', ko=x[1], en=x[2], own='MBR', vals=[row('MEMBER_POLICY', c['CODEID'][('MEMBER_POLICY', v[0])], v[0], v[1], v[2], *v[4], v[3], '', [], '1차' if v[0] in MBR_P1 else MBR_PH[v[0]]) for v in x[6]]))
    c = G['prd']; x = next(x for x in c['G'] if x[0] == 'PRODUCT_POLICY')
    out.append(dict(gid=c['GID']['PRODUCT_POLICY'], gc='PRODUCT_POLICY', ko=x[1], en=x[2], own='PRD', vals=[row('PRODUCT_POLICY', c['CODEID'][('PRODUCT_POLICY', v[0])], v[0], v[1], v[2], *v[4], v[3], '', [], '1차') for v in x[6]]))
    c = G['common']
    for gc, ko, en, own, rows in c['PG_']:
        out.append(dict(gid=c['GID'][gc], gc=gc, ko=ko, en=en, own=own, vals=[row(gc, c['CODEID'][(gc, r[0])], r[0], r[1], r[2], r[3], r[5], r[6], r[7], r[8], r[11], r[10], r[9], c['pphase'](r)) for r in rows]))
    tt = lambda u, v: 'TIME' if u == 'TIME_OF_DAY' else 'INTEGER'
    for d, gc, ko, en in (('adm', 'ADMIN_POLICY', '관리자 정책 기준값', 'Administrator Policy Threshold'), ('bat', 'BATCH_POLICY', '배치 정책 기준값', 'Batch Policy Threshold'),
                          ('ntf', 'NOTIFICATION_POLICY', '알림 정책 기준값', 'Notification Policy Threshold'), ('stat', 'STAT_POLICY', '통계 정책 기준값', 'Statistics Policy Threshold')):
        g = G[d]; gid = g['GID'].get(gc) if 'GID' in g and gc in g['GID'] else g['PGID']
        cid = lambda k: g['CODEID'].get((gc, k)) or g['CODEID'][k]
        ph3 = {'NIGHT_AD_START_TIME': '3차', 'NIGHT_AD_END_TIME': '3차'}   # UTM 조회 기간은 구현 IM-757 A로 1차 (가입 유입 경로 조회, 주문 UTM은 2차 그대로)
        out.append(dict(gid=gid, gc=gc, ko=ko, en=en, own='SYS', vals=[row(gc, cid(r[0]), r[0], r[1], r[2], r[3], r[4], tt(r[4], r[3]), '', '', r[6], r[5], [], ph3.get(r[0], '1차')) for r in g['POLICY']]))
    g = G['sys']
    out.append(dict(gid=g['GID']['SYSTEM_POLICY'], gc='SYSTEM_POLICY', ko='시스템 정책 기준값', en='System Policy Threshold', own='SYS',
                    vals=[row('SYSTEM_POLICY', g['CODEID'][('SYSTEM_POLICY', r[0])], r[0], r[1], r[2], r[3], r[5], r[6], '', '', r[9], r[8], [r[7]], r[10]) for r in g['POLICY']]))
    import policy_ns127 as N2   # 여러 도메인에 더한 2차 기준값 (NS-127 A)
    for gc, cd, ko, en, val, unit, desc, basis, use in N2.ALL:
        g = next((x for x in out if x['gc'] == gc), None)
        if g is None: continue   # 프로모션·클레임의 정책값 목록은 아직 이 함수가 읽지 않는다. V 파일은 common/sysvals_p2.py가 만든다
        g['vals'].append(row(gc, N2.ID[(gc, cd)], cd, ko, en, val, unit, 'INTEGER', '', '', desc + '.' + PR.note(gc, cd), basis, [use], '2차'))
    return out


def ok(ty, v):
    if v is None: return True
    return {'TEXT': True, 'CODE': True, 'INTEGER': bool(re.fullmatch(r'-?\d+', v)), 'DECIMAL': bool(re.fullmatch(r'-?\d+(\.\d+)?', v)), 'YN': v in ('Y', 'N'),
            'DATE': bool(re.fullmatch(r'\d{4}-\d\d-\d\d', v)), 'TIME': bool(re.fullmatch(r'([01]\d|2[0-3]):[0-5]\d', v))}[ty]
def short(s, n=50):
    """이름이 칸보다 길면 끝의 괄호 설명을 뺀다 (한글 이름 50자, CM-4 A). 전체 이름은 설명·정의서에 있다"""
    while len(s) > n and re.search(r'\s*\([^()]*\)$', s): s = re.sub(r'\s*\([^()]*\)$', '', s)
    return s
def check(groups):
    """형식·길이·중복·범위 검사 (공통코드 CM-8 A: 시드 생성기도 검사한다)"""
    by = {g['gc']: {v['cd'] for v in g['vals']} for g in groups}; seen = set()
    assert len({g['gid'] for g in groups}) == len(groups)
    for g in groups:
        assert len(g['ko']) <= 50 and len(g['en']) <= 100, (g['gc'], g['ko'], g['en'])
        assert g['vals'], g['gc'] + ': 값 없음'
        for v in g['vals']:
            assert v['id'] not in seen, (g['gc'], v); seen.add(v['id'])
            assert len(v['cd']) <= 50 and len(v['ko']) <= 50 and len(v['en']) <= 100 and len(v['desc']) <= 500, (g['gc'], v['cd'], len(v['ko']), len(v['en']), len(v['desc']))
            for i, x in enumerate(v['attr']):
                a = g['attrs'][i]
                if x is None: continue
                assert a, (g['gc'], v['cd'], i, x); assert len(x) <= 200
                if a[1] == 'CODE': assert x in by[a[2]], (g['gc'], v['cd'], x, a[2])
                else: assert ok(a[1], x), (g['gc'], v['cd'], x, a[1])
            if g['gc'] in POLICY:
                val, _u, ty, mn, mx = v['attr']
                assert all(ok(ty, z) for z in (val, mn, mx)), (g['gc'], v)
                if mn is not None:
                    k = (lambda z: z) if ty in ('TIME', 'DATE') else float
                    assert k(mn) <= k(val) <= k(mx or val), (g['gc'], v)


FILES = [('SYS', 'sys'), ('MBR', 'mbr'), ('PRD', 'prd'), ('ORD', 'ord'), ('PAY', 'pay'), ('DLV', 'dlv'), ('INV', 'inv'), ('SCM', 'scm'), ('CLM', 'clm')]
FIRST_V = 18
# 클레임은 1차로 당겨(2026-12-20 차수-20) 뒤 번호 V26이 이미 있어 V27. 뒤 도메인 그룹을 쓰는 앞 도메인 컬럼은 그대로 SCM 파일(V25)에 모은다
VER = {'CLM': 27}
LATE_AT = 'SCM'
def ver_of(n, own): return VER.get(own, FIRST_V + n)
def q(v): return 'NULL' if v is None else str(v) if isinstance(v, int) else "'" + str(v).replace('\\', '\\\\').replace("'", "''") + "'"
def files(groups, cols):
    gid = {g['gc']: g for g in groups}; out = {}
    for n, (own, nm) in enumerate(FILES):
        ver = f'V{ver_of(n, own)}'; fn = f'{ver}__code_{nm}.sql'; by = f"'SYSTEM', 'FLYWAY:{ver}'"
        gs = sorted((g for g in groups if g['own'] == own), key=lambda g: g['gid'])
        o = [f'-- {fn}: {own} 소유 공통코드 그룹 {len(gs)}개, 값 {sum(len(g["vals"]) for g in gs)}개 (구현 결정 IM-567 A, 공통코드 CM-11 A). 생성기 tools/pdfgen/ddl/codes.py 출력이라 직접 고치지 않는다.',
             '-- 정식 배포 전까지 다시 만들어 덮어쓴다(IM-4 A). 번호는 도메인 공통코드 생성기가 매긴 그대로다(CM-9 A).', 'SET NAMES utf8mb4;', '']
        if gs:
            o.append('INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ' + ', '.join(f'ATTR{i}_NM, ATTR{i}_TYPE_CD, ATTR{i}_REF_GROUP_CD' for i in range(1, 6)) + ', CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES')
            o.append(',\n'.join('(' + ', '.join([str(g['gid']), q(g['gc']), q(g['ko']), q(g['en']), q(own)] + [q(z) for a in g['attrs'] for z in (a or (None, None, None))] + [q(g['desc'] or None), by]) + ')' for g in gs) + ';')
            o.append('')
            for g in gs:
                o.append(f'-- {g["gc"]} {g["ko"]}')
                o.append('INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES')
                o.append(',\n'.join('(' + ', '.join([str(v['id']), str(g['gid']), q(g['gc']), q(v['cd']), q(v['ko']), q(v['en']), q(v['desc'] or None), str(k * 10), q(v['edit'])] + [q(z) for z in v['attr']] + [by]) + ')' for k, v in enumerate(g['vals'], 1)) + ';')
            o.append('')
        cs = [c for c in cols if c[0][:3] == own]
        out[fn] = (o, by, cs)
    # 사용 컬럼 행은 그룹이 모두 들어간 뒤: 자기 도메인 테이블의 행을 그 도메인 파일에. 다른 도메인이 소유한 그룹을 가리키면 그 파일이 먼저여야 하므로 마지막 파일에 모은다
    order = {own: i for i, (own, _) in enumerate(FILES)}; late = []
    for i, (own, nm) in enumerate(FILES):
        fn = f'V{ver_of(i, own)}__code_{nm}.sql'; o, by, cs = out[fn]
        now = [c for c in cs if order[gid[c[2]]['own']] <= i]; late += [c for c in cs if order[gid[c[2]]['own']] > i]
        if own == LATE_AT: now += late
        if now:
            o.append('-- 그룹을 쓰는 업무 컬럼 (CM-13 A, CHECK 적용 여부 CM-14 A)' + (' · 뒤 도메인 그룹을 쓰는 앞 도메인 컬럼 포함' if own == LATE_AT and late else ''))
            o.append('INSERT INTO SYS_CODE_GROUP_COLUMN (CODE_GROUP_ID, TABLE_NM, COLUMN_NM, CHECK_CONSTRAINT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES')
            o.append(',\n'.join(f"({gid[c[2]]['gid']}, {q(c[0])}, {q(c[1])}, {q(c[3])}, {by})" for c in now) + ';')
        if own == LATE_AT:
            o += ['', '-- 관리자 화면에서 더하는 값·그룹의 번호 시작 (CM-10 A, CM-32 A)', 'ALTER TABLE SYS_CODE_GROUP AUTO_INCREMENT = 9001;', 'ALTER TABLE SYS_CODE AUTO_INCREMENT = 900001;']
        out[fn] = '\n'.join(o) + '\n'
    return out


# ---- AI 공통코드 V29 (2026-12-24). 기존 V18~V25·V27을 바꾸지 않도록 따로 만든다. 그룹·값·번호의 원본은 aidb/data.py
AI_FILE = 'V29__code_ai.sql'
def policies_ai():
    """정책값 목록 PDF용 (policies()와 같은 모양)"""
    import importlib.util as u
    sp = u.spec_from_file_location('aidb_policy', os.path.join(R, 'aidb', 'data.py')); m = u.module_from_spec(sp); sp.loader.exec_module(m); out = []
    for k, ko, en, val, unit, ty, basis, desc in m.POLICY:
        a, b = PR.rng('AI_POLICY', k)
        out.append(dict(id=m.CODEID[('AI_POLICY', k)], cd=k, ko=ko, en=en, val=val, unit=unit, type=ty, min=str(a), max=str(b), desc=desc + '.', basis=basis, uses=['SYS_AI_RUN'], phase='1차', edit=PR.edit_yn('AI_POLICY', k), seed=True))
    return dict(gid=m.GID['AI_POLICY'], gc='AI_POLICY', ko='AI 정책 기준값', en='AI Policy Threshold', own='SYS', vals=out)
def ai_collect(groups):
    """(새 그룹, 다른 그룹에 더하는 값, 사용 컬럼). groups는 collect()의 그룹 목록"""
    import importlib.util as u
    sp = u.spec_from_file_location('aidb_codes', os.path.join(R, 'aidb', 'data.py')); m = u.module_from_spec(sp); sp.loader.exec_module(m)
    have = {g['gc']: g for g in groups}
    used = {v['id'] for g in groups for v in g['vals']}
    assert not (set(m.G) | {'AI_POLICY'}) & set(have) and not set(m.GID.values()) & {g['gid'] for g in groups} and not set(m.CODEID.values()) & used
    row = lambda g, v, attr=None, edit='Y': dict(id=m.CODEID[(g, v[0])], cd=v[0], ko=v[1], en=v[2], desc=cut(v[3], 500), attr=attr or [None] * 5, edit=edit)
    new = [dict(gid=m.GID[g], gc=g, ko=m.GROUP_NM[g][0], en=m.GROUP_NM[g][1], own='SYS', attrs=[None] * 5, desc='', vals=[row(g, v) for v in m.G[g]]) for g in m.G]
    pol = [row('AI_POLICY', (k, ko, en, f'{desc} ({basis}).' + PR.note('AI_POLICY', k)), [val, unit, ty] + [None if x == '' else str(x) for x in PR.rng('AI_POLICY', k)], PR.edit_yn('AI_POLICY', k))
           for k, ko, en, val, unit, ty, basis, desc in m.POLICY]
    new.append(dict(gid=m.GID['AI_POLICY'], gc='AI_POLICY', ko='AI 정책 기준값', en='AI Policy Threshold', own='SYS', attrs=POLICY_ATTR, desc='AI 실행 접수와 파기의 판단 기준값 (AI-80 A, AI-83 A)', vals=pol))
    add = []
    for g, vs in m.ADDED.items():
        assert not {v[0] for v in vs} & {v['cd'] for v in have[g]['vals']}
        add.append((have[g], len(have[g]['vals']), [row(g, v, edit='N' if g == 'PII_RETENTION_REASON' else 'Y') for v in vs]))
    allg = {**have, **{g['gc']: g for g in new}}
    merged = [dict(g, vals=g['vals'] + next((a[2] for a in add if a[0] is g), [])) for g in groups] + new
    check(merged)  # 형식·길이·번호 중복·범위 (USD를 더한 단위 그룹 기준)
    cols = []
    for t in m.T:
        cs = [c for _g, cc in t['cols'] for c in cc]
        for c in cs:
            g = m.GROUP_OF_TABLE.get((t['t'], c[0])) or m.GROUP_OF.get(c[0]) or m.REUSE.get(c[0])
            if not g: continue
            vs = {v[0] for v in m.CODES_BY_TABLE.get((t['t'], c[0]), m.CODES.get(c[0], []))}
            cols.append((t['t'], c[0], g, 'Y' if vs == {v['cd'] for v in allg[g]['vals']} else 'N'))
        if t['pii']: cols.append((t['t'], 'PII_RETENTION_REASON_CD', 'PII_RETENTION_REASON', 'N'))
        cols += [(t['t'], c, 'ACTOR_TYPE', 'Y') for c in ('CREATED_BY_TYPE_CD', 'UPDATED_BY_TYPE_CD')]
    return new, add, cols, merged
def ai_files(groups):
    new, add, cols, merged = ai_collect(groups); by = "'SYSTEM', 'FLYWAY:V29'"; gid = {g['gc']: g['gid'] for g in merged}
    VC = 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES'
    vr = lambda g, k, v: '(' + ', '.join([str(v['id']), str(g['gid']), q(g['gc']), q(v['cd']), q(v['ko']), q(v['en']), q(v['desc'] or None), str(k * 10), q(v['edit'])] + [q(z) for z in v['attr']] + [by]) + ')'
    o = [f'-- {AI_FILE}: AI 공통코드 그룹 {len(new)}개, 값 {sum(len(g["vals"]) for g in new)}개, 기존 그룹에 더하는 값 {sum(len(a[2]) for a in add)}개. 생성기 tools/pdfgen/ddl/codes.py 출력이라 직접 고치지 않는다.',
         '-- 근거: AI 결정 AI-75~AI-91, 원본 tools/pdfgen/aidb/data.py. 기존 V18~V25·V27은 바꾸지 않는다.', 'SET NAMES utf8mb4;', '', '-- 기존 그룹에 더하는 값']
    for g, n, vs in add: o += [VC, ',\n'.join(vr(g, n + k, v) for k, v in enumerate(vs, 1)) + ';']
    o += ['', 'INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ' + ', '.join(f'ATTR{i}_NM, ATTR{i}_TYPE_CD, ATTR{i}_REF_GROUP_CD' for i in range(1, 6)) + ', CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES',
          ',\n'.join('(' + ', '.join([str(g['gid']), q(g['gc']), q(g['ko']), q(g['en']), q('SYS')] + [q(z) for a in g['attrs'] for z in (a or (None, None, None))] + [q(g['desc'] or None), by]) + ')' for g in new) + ';', '']
    for g in new: o += [f'-- {g["gc"]} {g["ko"]}', VC, ',\n'.join(vr(g, k, v) for k, v in enumerate(g['vals'], 1)) + ';']
    o += ['', '-- 그룹을 쓰는 업무 컬럼 (CM-13 A). CHECK가 그룹의 값 전부와 같으면 Y. 실행 수준은 자동 실행을 DB가 막으므로 N (AI-4 B)',
          'INSERT INTO SYS_CODE_GROUP_COLUMN (CODE_GROUP_ID, TABLE_NM, COLUMN_NM, CHECK_CONSTRAINT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES',
          ',\n'.join(f"({gid[c[2]]}, {q(c[0])}, {q(c[1])}, {q(c[3])}, {by})" for c in cols) + ';']
    return {AI_FILE: '\n'.join(o) + '\n'}


if __name__ == '__main__':
    groups, cols, _ = collect()
    for fn, s in ai_files(groups).items(): open(os.path.join(sys.argv[1], fn), 'w', encoding='utf-8').write(s)
    for fn, s in files(groups, cols).items():
        open(os.path.join(sys.argv[1], fn), 'w', encoding='utf-8').write(s)
    print(f'그룹 {len(groups)}, 값 {sum(len(g["vals"]) for g in groups)}, 사용 컬럼 {len(cols)} (CHECK {sum(c[3] == "Y" for c in cols)})')
    for own, _ in FILES: print(' ', own, sum(g['own'] == own for g in groups), sum(len(g['vals']) for g in groups if g['own'] == own))
