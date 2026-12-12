# 기준 데이터 시드 Flyway 파일 (구현 결정 IM-27 B, IM-28 A, IM-29 A). V1~V12(DDL 생성기 ddl/gen.py) 다음 V13__seed.sql을 만든다 (배치를 V3에 IM-72 A, 시스템 2개를 V4에 IM-116 A·IM-118 A 더해 번호가 밀림).
# 시드 행은 테스트 데이터(testdata/rows.py)의 같은 행을 그대로 쓴다(IM-29 A): 회원 등급 5행(C-163 A), 창고 2행(WC-11 A, WC-12 A),
# 관리 분류 88행(prd/data.py CATEGORY_SEED, 사례 3행 89~91은 테스트 데이터에만, PC-221 A), 배치 작업 45행(IM-73 A, 처음 모양 IM-80 B), 관리자 역할 7·권한 1·역할별 권한 2행(IM-120 A). 공통코드는 공통코드 DDL 대응 보류가 풀릴 때(IM-27 B).
# ddl/verify.py는 V1~V13을 넣고, 시드가 넣은 행은 테스트 데이터 INSERT에서 건너뛰며 DB 행이 테스트 행과 같은지 대조한다.
# 정식 배포 전까지는 다시 만들어 덮어쓴다(IM-4 A): python3 tools/pdfgen/ddl/seed.py db/migration
import os, sys, json
HERE = os.path.dirname(os.path.abspath(__file__))
import importlib.util
_spec = importlib.util.spec_from_file_location('td_gen_seed', os.path.join(os.path.dirname(HERE), 'testdata', 'gen.py'))
TD = importlib.util.module_from_spec(_spec)
sys.path.append(os.path.join(os.path.dirname(HERE), 'testdata'))
_spec.loader.exec_module(TD)
_pspec = importlib.util.spec_from_file_location('prd_data_seed2', os.path.join(os.path.dirname(HERE), 'prd', 'data.py'))
_pd = importlib.util.module_from_spec(_pspec); _pspec.loader.exec_module(_pd)

FILE = 'V13__seed.sql'  # 배치를 V3(IM-72 A), 시스템 2개를 V4(IM-116 A·IM-118 A)에 더해 V12는 역방향 FK
# (테이블, 앞에서 몇 행) — None이면 전부. FK 순서대로(관리 분류는 대분류 → 중분류 → 소분류 순이라 상위 경로 자기 FK가 먼저 채워짐)
SEED = [('MBR_GRADE', None, '회원 등급 (C-163 A)'), ('SCM_WAREHOUSE', None, '창고 (WC-11 A, WC-12 A)'),
        ('PRD_CATEGORY', len(_pd.CATEGORY_SEED), '관리 분류 대·중·소 (PC-87~PC-92, PC-221 A)'),
        ('SYS_BATCH_JOB', None, '배치 작업 (BT-12 A, 구현 IM-73 A·IM-74 A·IM-94 A)'),
        ('SYS_ADMIN_ROLE', None, '관리자 역할 7개 (AD-12 A, 구현 IM-120 A)'),
        ('SYS_ADMIN_PERMISSION', lambda r: (r['MENU_CD'], r['PERMISSION_ACTION_CD']) in SEED_PERMISSIONS, '관리자 권한: 이번 관리자 API가 쓰는 것만 (구현 IM-119 A·IM-120 A)'),
        ('SYS_ADMIN_ROLE_PERMISSION', lambda r: r['PERMISSION_ID'] in _seed_perm_ids() and r['ROLE_ID'] in _seed_role_ids(), '역할별 권한: 시드 권한만 (구현 IM-120 A)'),
        ('SYS_NOTIFICATION_TEMPLATE', lambda r: r['NOTIFICATION_TEMPLATE_ID'] in SEED_TEMPLATES, '알림 템플릿: 이번 범위 종류의 사용 중인 행 (구현 IM-228 A)')]
# 시드 알림 템플릿 (구현 IM-228 A): 청약 수신 확인·계약 서면·공급 곤란 × 알림톡·LMS·이메일, 최종 실패 관리자 알림, 인증번호 문자·이메일(IM-233 A), 배치 감시 알림(IM-252 A). 끝난 버전(2·3)과 그 밖 종류는 테스트 데이터에만
SEED_TEMPLATES = {1, 4, 5, 6, 7, 10, 11, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26}  # 10: 배치 감시 알림 (구현 IM-252 A), 7·22~26: 배송·결제 고객 안내 (구현 IM-262 A)
# 시드 권한 (메뉴, 동작): 관리자 작업 API(출고 작업·피킹 결품·배송 완료 입력·되돌림)가 요구하는 것 (구현 IM-119 A). 나머지 권한 행은 테스트 데이터에만([확인 필요: 화면 설계])
SEED_PERMISSIONS = {('SHIPMENT', 'WRITE'), ('PRD_PRICE_CHANGE', 'APPROVE'), ('PRD_PRICE_CHANGE', 'WRITE'),  # 가격 권한: 구현 IM-149 재확인 A
                    ('PRD_STYLE', 'READ'), ('PRD_STYLE', 'WRITE'), ('PRD_STYLE', 'APPROVE'),  # 스타일 관리 권한: 구현 IM-180 A
                    ('ADMIN_USER', 'READ'), ('ADMIN_USER', 'WRITE'),  # 관리자 계정 권한: 구현 IM-203 A
                    *((m, a) for m in ('SYS_STAT_SALES', 'SYS_STAT_PRODUCT', 'SYS_STAT_MEMBER') for a in ('READ', 'EXPORT')),  # 통계 권한: 구현 IM-220 A
                    ('SYS_NOTIFICATION', 'READ'), ('SYS_NOTIFICATION', 'WRITE'),  # 알림 발송 권한: 구현 IM-232 A·IM-234 A
                    ('SYS_BATCH', 'READ'),  # 배치 감시·매일 검증 알림 받는 사람: 구현 IM-254 A
                    ('STOCK_ADJUST', 'WRITE'),  # 세트 풀기·되묶기: 구현 IM-281 A, 창고 이동 처리: 구현 IM-290 A
                    ('STOCK', 'READ'),  # 창고 이동 조회: 구현 IM-290 A
                    ('STOCK_ADJUST', 'APPROVE')}  # 실사 조정·관리자 정정 승인: 구현 IM-304 A
_ids = {}
def _seed_perm_ids():
    return _ids.get('perm', set())
def _seed_role_ids():
    return _ids.get('role', set())
# 시드는 처음 모양으로 넣고, 테스트 데이터가 운영 중에 바뀐 상태로 둔 칸은 시드 뒤 UPDATE로 덮어쓴다 (구현 IM-80 B).
# 키: 테이블, 값: {컬럼: 처음 값}. 수정 행위자 3칸은 NULL(수정 전, 규칙 1).
STATE = {'SYS_BATCH_JOB': {'USE_YN': 'Y', 'USE_STATUS_CHANGED_AT': None, 'STOP_REASON_CN': None, 'RESPONSIBLE_ADMIN_USER_ID': None,
                           'LAST_ALERTED_AT': None, 'LAST_ALERT_REASON_CD': None, 'LOCK_EXPIRES_AT': None, 'LOCK_OWNER_INSTANCE_NM': None,
                           'CURRENT_BATCH_RUN_ID': None},
         'SYS_NOTIFICATION_TEMPLATE': {'WRITTEN_BY_ADMIN_USER_ID': None, 'APPROVED_BY_ADMIN_USER_ID': None},  # 시드에 관리자 행이 없어 비우고, 테스트 데이터가 시드 뒤 채움 (IM-228 A, IM-30 A와 같은 이유)
         'SCM_WAREHOUSE': {'LOCATION_STOCK_STARTED_AT': None}}  # 선반 재고 시작(2차, 창고 WC-188 A)은 처음에 비우고 테스트 데이터가 시드 뒤 채움 (IM-80 B와 같은 방식)
UPD = ('UPDATED_BY_TYPE_CD', 'UPDATED_BY', 'UPDATED_AT')


def seed_row(tn, row):
    """시드에 넣는 처음 모양의 행 (STATE가 없는 테이블은 테스트 행 그대로)"""
    if tn not in STATE: return row
    r = dict(row, **STATE[tn])
    for u in UPD: r[u] = None  # 수정 전에는 NULL (규칙 1)
    return r


def state_updates(t, row):
    """테스트 행이 처음 모양과 다른 칸을 시드 뒤 덮어쓰는 UPDATE (없으면 None)"""
    tn = t['t']
    if tn not in STATE: return None
    first = seed_row(tn, row)
    cs = [c for c in t['cols'] if c[0] in tuple(STATE[tn]) + UPD and row.get(c[0]) != first.get(c[0])]
    if not cs: return None
    pk = t['cols'][0]
    return f"UPDATE {tn} SET {', '.join(f'{c[0]} = {lit(row.get(c[0]), c[2])}' for c in cs)} WHERE {pk[0]} = {lit(row[pk[0]], pk[2])};"


def lit(v, typ):
    if v is None: return 'NULL'
    if isinstance(v, bool): v = 'Y' if v else 'N'
    if isinstance(v, (int, float)): return str(v)
    if isinstance(v, (dict, list)): v = json.dumps(v, ensure_ascii=False)
    s = str(v).replace('\\', '\\\\').replace("'", "''")
    if typ.startswith('BINARY'): return f"UNHEX(SHA2('{s}', 256))"  # 테스트 데이터의 해시 칸은 원문 글자라 SHA-256으로 32바이트를 만든다
    return f"'{s}'"


def insert_cols(t, row):
    # 생성 컬럼은 빼고, 엑셀 빈칸 = NULL (기본값 있는 NULL 허용 컬럼도 NULL을 명시)
    return [c for c in t['cols'] if not TD._gen(c) and (c[0] in row or (c[3] == 'Y' and c[4]))]


def insert(t, row):
    cs = insert_cols(t, row)
    return f"INSERT INTO {t['t']} ({', '.join(c[0] for c in cs)}) VALUES ({', '.join(lit(row.get(c[0]), c[2]) for c in cs)});"


def seed_rows(data):
    """[(테이블 정의, 행 목록, 설명)]과 시드 행 키 집합 {(테이블, 순번)}"""
    by = {t['t']: (t, d) for _, t, d in data}
    out, keys = [], set()
    for tn, n, desc in SEED:
        t, d = by[tn]
        if n is None: idx = list(range(len(d)))
        elif callable(n): idx = [i for i, (r, _) in enumerate(d) if n(r)]
        else: idx = list(range(n))
        rows = [seed_row(tn, d[i][0]) for i in idx]
        if tn == 'SYS_ADMIN_ROLE': _ids['role'] = {r['ROLE_ID'] for r in rows}
        if tn == 'SYS_ADMIN_PERMISSION': _ids['perm'] = {r['PERMISSION_ID'] for r in rows}
        out.append((t, rows, desc)); keys |= {(tn, i) for i in idx}
    return out, keys


def match_sql(t, row):
    """DB 행이 테스트 행과 같은지: 모든 넣은 컬럼을 <=>로 비교해 1행이면 같다"""
    cs = insert_cols(t, row)
    v = lambda c: f"CAST({lit(row.get(c[0]), c[2])} AS JSON)" if c[2].startswith('JSON') and row.get(c[0]) is not None else lit(row.get(c[0]), c[2])
    cond = ' AND '.join(f"{c[0]} <=> {v(c)}" for c in cs)  # JSON 컬럼은 문자열과 같지 않으므로 JSON으로 바꿔 비교
    return f"SELECT '{t['t']}', {lit(row.get(cs[0][0]), cs[0][2])}, COUNT(*) FROM {t['t']} WHERE {cond};"


def build():
    data, warn = TD.build()
    seeds, _ = seed_rows(data)
    out = ['-- 기준 데이터 시드 (구현 결정 IM-27 B, IM-28 A, IM-29 A). 생성기 tools/pdfgen/ddl/seed.py 출력이라 직접 고치지 않는다.',
           '-- 행은 테스트 데이터(tools/pdfgen/testdata/rows.py)와 같다. 정식 배포 전까지 다시 만들어 덮어쓴다(IM-4 A).', 'SET NAMES utf8mb4;', '']
    n = 0
    for t, rows, desc in seeds:
        out.append(f'-- {t["t"]} {len(rows)}행: {desc}')
        out += [insert(t, r) for r in rows]; out.append(''); n += len(rows)
    return '\n'.join(out), n, warn


if __name__ == '__main__':
    sql, n, warn = build()
    if warn: sys.exit('테스트 데이터 경고: ' + '; '.join(warn[:5]))
    p = os.path.join(sys.argv[1], FILE)
    open(p, 'w', encoding='utf-8').write(sql)
    print(f'{FILE}: {n}행 → {p}')
