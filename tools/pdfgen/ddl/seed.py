# 기준 데이터 시드 Flyway 파일 (구현 결정 IM-27 B, IM-28 A, IM-29 A). V1~V12(DDL 생성기 ddl/gen.py) 다음 V13__seed.sql을 만든다 (배치를 V3에 IM-72 A, 시스템 2개를 V4에 IM-116 A·IM-118 A 더해 번호가 밀림).
# 시드 행은 테스트 데이터(testdata/rows.py)의 같은 행을 그대로 쓴다(IM-29 A): 회원 등급 5행(C-163 A), 창고 2행(WC-11 A, WC-12 A),
# 관리 분류 88행(prd/data.py CATEGORY_SEED, 사례 3행 89~91은 테스트 데이터에만, PC-221 A), 배치 작업 45행(IM-73 A, 처음 모양 IM-80 B), 관리자 역할 7·권한 1·역할별 권한 2행(IM-120 A). 공통코드는 공통코드 DDL 대응 보류가 풀릴 때(IM-27 B).
# ddl/verify.py는 V1~V13을 넣고, 시드가 넣은 행은 테스트 데이터 INSERT에서 건너뛰며 DB 행이 테스트 행과 같은지 대조한다.
# 정식 배포 전까지는 다시 만들어 덮어쓴다(IM-4 A): python3 tools/pdfgen/ddl/seed.py db/migration
import os, re, sys, json
HERE = os.path.dirname(os.path.abspath(__file__))
import importlib.util
_spec = importlib.util.spec_from_file_location('td_gen_seed', os.path.join(os.path.dirname(HERE), 'testdata', 'gen.py'))
TD = importlib.util.module_from_spec(_spec)
sys.path.append(os.path.join(os.path.dirname(HERE), 'testdata'))
_spec.loader.exec_module(TD)
_pspec = importlib.util.spec_from_file_location('prd_data_seed2', os.path.join(os.path.dirname(HERE), 'prd', 'data.py'))
_pd = importlib.util.module_from_spec(_pspec); _pspec.loader.exec_module(_pd)

TAIL_FILE = 'V30__seed_ai.sql'  # V13을 만든 뒤에 더한 행. 기존 V13을 바꾸지 않게 따로 둔다 (2026-12-24 AI)
HAND_JOB = {'SYS_AI_RETENTION_PURGE': 'V31__sys_ai_batch_events.sql', 'SYS_STORAGE_DAILY_RECORD': 'V37__sys_storage_daily_record.sql'}  # 손으로 쓴 파일이 넣는 작업 행. 아래 행의 INSERT 문장이 그대로 있어야 한다 (hand_check)
HAND_FILES = list(HAND_JOB.values())
HAND_SEED = {'SYS_BATCH_JOB': lambda r: r['JOB_CD'] in HAND_JOB}
TAIL_SEED = {'SYS_ADMIN_PERMISSION': lambda r: r['MENU_CD'] == 'SYS_AI',
             'SYS_ADMIN_ROLE_PERMISSION': lambda r: r['ADMIN_PERMISSION_ID'] == 66}
FILE = 'V13__seed.sql'  # 배치를 V3(IM-72 A), 시스템 2개를 V4(IM-116 A·IM-118 A)에 더해 V12는 역방향 FK
# (테이블, 앞에서 몇 행) — None이면 전부. FK 순서대로(관리 분류는 대분류 → 중분류 → 소분류 순이라 상위 경로 자기 FK가 먼저 채워짐)
SEED = [('MBR_GRADE', None, '회원 등급 (C-163 A)'), ('SCM_WAREHOUSE', None, '창고 (WC-11 A, WC-12 A)'),
        ('PRD_CATEGORY', len(_pd.CATEGORY_SEED), '관리 분류 대·중·소 (PC-87~PC-92, PC-221 A)'),
        ('PRD_COLOR', lambda r: r['COLOR_CD'] == 'NONE', '가상 컬러 NONE 1행: 컬러가 없는 상품용, 처음부터 승인 상태 (상품 결정 47 A, PC-263 A, STB-36)'),
        ('SYS_BATCH_JOB', None, '배치 작업 (BT-12 A, 구현 IM-73 A·IM-74 A·IM-94 A)'),
        ('SYS_ADMIN_ROLE', None, '관리자 역할 8개 (AD-12 A, AD-41 A, 구현 IM-120 A·IM-313 A)'),
        ('SYS_ADMIN_PERMISSION', None, '관리자 권한: 1차 메뉴 22개의 권한 54행 + 늦은 권한 4행(재고 조정 승인, 상품 마스터 승인 PC-354 A, 알림 템플릿 승인 NT-58 A, 주문 쓰기 AD-50 A) + 늦은 메뉴 PG 설정 2행(AD-54 A) (AD-38 A·AD-45 A, 구현 IM-313 A·IM-314 A·IM-387 A)'),
        ('SYS_ADMIN_ROLE_PERMISSION', None, '역할별 권한: 1차 전부 (AD-40 B·AD-45 A, 구현 IM-313 A)'),
        ('SYS_EXTERNAL_VENDOR', lambda r: r['EXTERNAL_VENDOR_ID'] != 72, '외부 업체 6행: 1차가 쓰는 업체, 데모 이름 (구현 IM-546 A). 알림 템플릿·운송장 FK보다 먼저'),
        ('INV_STOCK_GRADE_STANDARD', lambda r: r['STANDARD_GRADE_CD'] == 'NONE', '재고 등급 기준: 등급 없음 1행, 안전 재고 0·리오더 감시 안 함 (재고 IC-309 A·IC-312 A, 구현 IM-621 A). 새 현재고 행의 기본값'),
        ('SYS_BUSINESS_CALENDAR', None, '영업일 달력 2024-01-01 ~ 2027-12-31 (구현 IM-545 A, 시스템 SY-21 A·SY-32 A)'),
        ('SYS_NOTIFICATION_TEMPLATE', lambda r: r['NOTIFICATION_TEMPLATE_ID'] in SEED_TEMPLATES, '알림 템플릿: 이번 범위 종류의 사용 중인 행 (구현 IM-228 A)')]
# 시드 알림 템플릿 (구현 IM-228 A): 청약 수신 확인·계약 서면·공급 곤란 × 알림톡·LMS·이메일, 최종 실패 관리자 알림, 인증번호 문자·이메일(IM-233 A), 배치 감시 알림(IM-252 A). 끝난 버전(2·3)과 그 밖 종류는 테스트 데이터에만
SEED_TEMPLATES = {1, 4, 5, 6, 7, 9, 10, 11, 12, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40}  # 38~40: 개인정보 유출 통지 (알림 NT-31 A, 구현 IM-899 A), 9·37: 배송 지연 안내 (알림 NT-70 A, 구현 IM-870 A), 36: 재판매 의심 보류 알림 (알림 NT-69, 구현 IM-853 C), 34·35: 출고 취소 안내 (알림 NT-65 A, 구현 IM-824 B), 33: 공급 기한 감시 (알림 NT-64 A, 구현 IM-603 A), 12·31·32: 광고 수신 처리 결과 통지 (알림 NT-63 A, 구현 IM-534 A), 29·30: 환불 완료 안내 (알림 NT-60 A, 구현 IM-408 A), 28: 비밀번호 재설정 링크 (구현 IM-373 B), 10: 배치 감시 알림 (구현 IM-252 A), 7·22~26: 배송·결제 고객 안내 (구현 IM-262 A), 27: 결제 감시 (구현 IM-332 A)
# 시드 권한은 2026-12-13 구현 IM-313 A로 1차 전부를 넣는다(AD-45 A). 그전 이번 API가 쓰는 것만 고르던 SEED_PERMISSIONS는 없앴다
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
         # 새 현재고 행 기본값 (구현 IM-621 A): 시드는 0·감시 안 함, 테스트 데이터는 시드 뒤 2·3으로 덮어씀
         'INV_STOCK_GRADE_STANDARD': {'DEFAULT_SAFETY_STOCK_QTY': 0, 'DEFAULT_REORDER_POINT_QTY': None, 'STORAGE_DEFAULT_SAFETY_STOCK_QTY': 0,
                                      'STORAGE_DEFAULT_REORDER_POINT_QTY': None, 'DEFAULTS_APPLIED_AT': None, 'DEFAULTS_APPLIED_STOCK_CNT': None,
                                      'CREATED_BY_TYPE_CD': 'SYSTEM', 'CREATED_BY': 'FLYWAY'},
         'SCM_WAREHOUSE': {'LOCATION_STOCK_STARTED_AT': None}}  # 선반 재고 시작(2차, 창고 WC-188 A)은 처음에 비우고 테스트 데이터가 시드 뒤 채움 (IM-80 B와 같은 방식)
# 이미 적용된 시드(V13)는 고치지 않고 뒤 V 파일이 바꾼 칸: {테이블: (키 칸, {키: {칸: 시드에 있던 값}})}. 원본과 테스트 행은 바뀐 값을 가진다
OLD = {'SYS_BATCH_JOB': ('JOB_CD', {'MBR_SOCIAL_TOKEN_REVOKE': {'ONCE_PER_BASE_DATE_YN': 'Y'}})}   # V35에서 N으로 (1시간마다 도는 작업)
UPD = ('UPDATED_BY_TYPE_CD', 'UPDATED_BY', 'UPDATED_AT')


def seed_row(tn, row):
    """시드에 넣는 처음 모양의 행 (STATE가 없는 테이블은 테스트 행 그대로)"""
    if tn not in STATE: return row
    r = dict(row, **STATE[tn], **(OLD[tn][1].get(row.get(OLD[tn][0]), {}) if tn in OLD else {}))
    for u in UPD: r[u] = None  # 수정 전에는 NULL (규칙 1)
    return r


def state_updates(t, row):
    """테스트 행이 처음 모양과 다른 칸을 시드 뒤 덮어쓰는 UPDATE (없으면 None)"""
    tn = t['t']
    if tn not in STATE: return None
    first = seed_row(tn, row)
    cs = [c for c in t['cols'] if (c[0] in tuple(STATE[tn]) + UPD or tn in OLD and c[0] in OLD[tn][1].get(row.get(OLD[tn][0]), {})) and row.get(c[0]) != first.get(c[0])]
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
        if tn == 'SYS_ADMIN_ROLE': _ids['role'] = {r['ADMIN_ROLE_ID'] for r in rows}
        if tn == 'SYS_ADMIN_PERMISSION': _ids['perm'] = {r['ADMIN_PERMISSION_ID'] for r in rows}
        out.append((t, rows, desc)); keys |= {(tn, i) for i in idx}
    return out, keys


def match_sql(t, row):
    """DB 행이 테스트 행과 같은지: 모든 넣은 컬럼을 <=>로 비교해 1행이면 같다"""
    cs = insert_cols(t, row)
    v = lambda c: f"CAST({lit(row.get(c[0]), c[2])} AS JSON)" if c[2].startswith('JSON') and row.get(c[0]) is not None else lit(row.get(c[0]), c[2])
    cond = ' AND '.join(f"{c[0]} <=> {v(c)}" for c in cs)  # JSON 컬럼은 문자열과 같지 않으므로 JSON으로 바꿔 비교
    return f"SELECT '{t['t']}', {lit(row.get(cs[0][0]), cs[0][2])}, COUNT(*) FROM {t['t']} WHERE {cond};"


def hand_check(sql, file):
    """손으로 쓴 file에 그 파일이 맡은 HAND_SEED 행의 INSERT가 그대로 있는지(값이 NULL인 칸은 빼고 적어도 됨) 보고 행 수를 돌려준다"""
    n = 0
    for t, rows, _d in seed_rows(TD.build()[0])[0]:
        for r in rows:
            if t['t'] in HAND_SEED and HAND_JOB.get(r['JOB_CD']) == file: assert any(re.sub(r'\s+', ' ', x) in re.sub(r'\s+', ' ', sql) for x in (insert(t, r), insert(dict(t, cols=[c for c in t['cols'] if r.get(c[0]) is not None]), r))), '작업 행이 rows.py와 다름:\n' + insert(t, r); n += 1
    return n


def build_tail():
    """V30: TAIL_SEED에 걸린 행만"""
    seeds, _ = seed_rows(TD.build()[0])
    out, n = ['-- 기준 데이터 시드 추가 (AI, 2026-12-24): 메뉴 권한은 최고 관리자에게만 (구현 IM-1004 A). 생성기 tools/pdfgen/ddl/seed.py 출력이라 직접 고치지 않는다.',
              '-- 보관 정리 작업 행은 프로시저·이벤트와 함께 V31에 있다.', 'SET NAMES utf8mb4;', ''], 0
    for t, rows, _d in seeds:
        rs = [r for r in rows if t['t'] in TAIL_SEED and TAIL_SEED[t['t']](r)]
        if rs: out += [f'-- {t["t"]} {len(rs)}행'] + [insert(t, r) for r in rs] + ['']; n += len(rs)
    return '\n'.join(out), n


def build():
    data, warn = TD.build()
    seeds, _ = seed_rows(data)
    seeds = [(t, [r for r in rows if not any(t['t'] in S and S[t['t']](r) for S in (TAIL_SEED, HAND_SEED))], d) for t, rows, d in seeds]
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
    sql, n = build_tail(); p = os.path.join(sys.argv[1], TAIL_FILE); open(p, 'w', encoding='utf-8').write(sql); print(f'{TAIL_FILE}: {n}행 → {p}')
