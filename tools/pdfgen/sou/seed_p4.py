"""V132 4차 핵심 11개 표, V135 원가·협력사 대금 6개 표의 기준 행. 값은 단일 출처(sou·sys·adm data.py)와 관리자 정책명세 AD-34 A·AD-35 A에서. 17번 세션
사용: python3 tools/pdfgen/sou/seed_p4.py db/migration   (V132와 V135를 함께 쓴다)"""
import importlib.util, json, os, re, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
def load(d):
    s = importlib.util.spec_from_file_location('seed4_' + d, os.path.join(R, d, 'data.py')); m = importlib.util.module_from_spec(s)
    sys.path.insert(0, os.path.join(R, d)); s.loader.exec_module(m); sys.path.pop(0); return m
W = tempfile.mkdtemp(); C.generators(W)
def ids(n):
    for d, _s, fs in os.walk(W):
        if n in fs: return json.load(open(os.path.join(d, n), encoding='utf-8'))['groups']
JB = next(j for j in load('bat').JOBS if j[0] == 'SCM_SOURCING_DAILY_CHECK')
SO, SY = ids('code_ids_sou.json'), ids('code_ids_sys.json'); D, Y = load('sou'), load('sys')
q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace("'", "''").replace('`', '') + "'"
VER = 'V132'
row = lambda *a: '(' + ', '.join(map(q, a)) + f", 'SYSTEM', 'FLYWAY:{VER}')"
CC = 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
o = ['-- V132__scm_core_seed.sql: 4차 핵심 11개 표의 정책값 1개, 상태 이력 대상 4개, 데이터 변경 대상 9개, 역할 2개, 메뉴 3개의 권한 8개',
 '-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: WC-261 A(통지 기한 10일, 하도급법 9조 2항), SY-66 A~SY-68 A(시스템 값), AD-34 A·AD-35 A(역할·메뉴). 사용자 승인 2026-12-25 08:18.',
 '-- 넣지 않은 것: 나머지 정책값 11개(11개 표가 쓰지 않거나 [미정]), 창고 책임자 역할(실사·처분을 열 때).', '', 'SET NAMES utf8mb4;', '']
P = {p[0]: p for p in D.POLICY}['INSPECTION_NOTICE_DUE_DAYS']; G = SO['SOURCING_POLICY']
o += ['-- SOURCING_POLICY 정책값. 법정 상한이 10일이라 줄일 수만 있다',
 'INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + row(G['gid'], 'SOURCING_POLICY', '생산·소싱 정책 기준값', 'Sourcing Policy Threshold', 'SCM', '정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT', '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)') + ';',
 CC + row(G['codes'][P[0]], G['gid'], 'SOURCING_POLICY', P[0], P[1], P[2], f'{P[6].replace(" [예]", "")} ({P[5]}).', 20, 'Y', P[3], P[4], 'INTEGER', '1', '10') + ';', '']
S = SY['STATUS_HIST_TARGET']; V = {v[0]: v for v in Y.CODES['TARGET_TABLE_NM']}; H = ('SCM_SUPPLIER', 'SCM_PURCHASE_ORDER', 'SCM_RECEIPT', 'SCM_RECEIPT_INSPECTION')
o += ['-- STATUS_HIST_TARGET 상태 이력 대상', CC + ',\n'.join(row(S['codes'][h], S['gid'], 'STATUS_HIST_TARGET', h, V[h][1], V[h][2], V[h][3], 400 + 10 * n, 'N', None, None, None, None, None) for n, h in enumerate(H, 1)) + ';', '']
T = SY['DATA_CHANGE_TARGET']; dct = lambda tt: [(n, x) for n, x in enumerate(Y.DATA_CHANGE_TARGET, 1) if x[0] in tt]; K = [z for z in dct(('SCM_SUPPLIER',)) if z[1][1] != 'CONTACT_JSON_ENC']; assert len(K) == 9
o += ['-- DATA_CHANGE_TARGET 협력사 거래 조건 9칸 (SY-67 A)', CC + ',\n'.join(row(T['codes'][f'DCT_{n:04d}'], T['gid'], 'DATA_CHANGE_TARGET', f'DCT_{n:04d}', x[2], x[3], x[5], n * 10, 'N', x[0], x[1], x[4], '4차', None) for n, x in K) + ';', '']
o += ['-- 역할 (AD-34 A). 번호는 권한과 같은 4차 자리 140부터', 'INSERT INTO SYS_ADMIN_ROLE (ADMIN_ROLE_ID, ROLE_CD, ROLE_NM, ROLE_DESC, USE_YN, USE_STATUS_CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + ',\n'.join(row(*r) for r in ((140, 'PRODUCTION', '생산 담당', '협력사와 발주를 등록하고 고침. 결재는 못 함', 'Y', '2026-12-25 09:00:00'), (141, 'PRODUCTION_APPROVER', '생산 결재자', '발주와 발주 변경을 결재함. 자기가 쓴 것은 결재하지 못함', 'Y', '2026-12-25 09:00:00'))) + ';', '']
PM = [(140, 'SCM_SUPPLIER', 'READ', '협력사', 280, 'N'), (141, 'SCM_SUPPLIER', 'WRITE', '협력사', 280, 'N'), (142, 'SCM_SUPPLIER', 'PII_UNMASK', '협력사', 280, 'N'), (143, 'SCM_PURCHASE_ORDER', 'READ', '발주', 290, 'N'),
      (144, 'SCM_PURCHASE_ORDER', 'WRITE', '발주', 290, 'N'), (145, 'SCM_PURCHASE_ORDER', 'APPROVE', '발주', 290, 'N'), (146, 'SCM_WAREHOUSE_WORK', 'READ', '창고 작업', 300, 'N'), (147, 'SCM_WAREHOUSE_WORK', 'WRITE', '창고 작업', 300, 'N')]
RO = [(1, range(140, 148)), (140, (140, 141, 142, 143, 144)), (141, (143, 145)), (5, (146, 147))]
o += ['-- 메뉴와 권한 (AD-34 A, AD-35 A)', 'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(i, m, a, n, s, 'Y', z) for i, m, a, n, s, z in PM) + ';',
 '-- 1 최고 관리자 전부 / 140 생산 담당 / 141 생산 결재자 / 5 물류', 'INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(r, i) for r, ii in RO for i in ii) + ';', '']
open(os.path.join(sys.argv[1], 'V132__scm_core_seed.sql'), 'w', encoding='utf-8').write('\n'.join(o))
VER = 'V135'
P = {p[0]: p for p in D.POLICY}['SUBCONTRACT_PAYMENT_DUE_DAYS']
o = ['-- V135__scm_cost_payment_seed.sql: 원가·협력사 대금 6개 표의 정책값 1개, 상태 이력 대상, 역할 2개, 메뉴 1개의 권한 3개',
 '-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: WC-244 A·WC-263 A(지급 기한 60일, 하도급법 13조 1항), SY-62 A~SY-68 A(시스템 값), AD-32 A·AD-34 A(재무 역할), WC-268 A(요청 ≠ 승인). 사용자 승인 2026-12-25 08:26, 09:44.',
 '-- 넣지 않은 것: 지연 이자율([미정]), 정산 메뉴(정산을 열 때).', '', 'SET NAMES utf8mb4;', '',
 '-- SOURCING_POLICY 정책값. 법정 상한이 60일이라 줄일 수만 있다', CC + row(G['codes'][P[0]], G['gid'], 'SOURCING_POLICY', P[0], P[1], P[2], f'{P[6].replace(" [예]", "")} ({P[5]}).', 10, 'Y', P[3], P[4], 'INTEGER', '1', '60') + ';', '']
H2 = [h for h in ('SCM_SUPPLIER_PAYMENT', 'SCM_DISPOSAL_WORK', 'SCM_VENDOR_RETURN') if h in S['codes']]  # 업체 반품 값의 번호는 2번이 정한다
if len(H2) < 3: print('[남음] STATUS_HIST_TARGET SCM_VENDOR_RETURN 번호를 기다림')
o += ['-- STATUS_HIST_TARGET 상태 이력 대상', CC + ',\n'.join(row(S['codes'][h], S['gid'], 'STATUS_HIST_TARGET', h, V[h][1], V[h][2], V[h][3], 440 + 10 * n, 'N', None, None, None, None, None) for n, h in enumerate(H2, 1)) + ';', '',
 '-- 역할 (AD-32 A)', 'INSERT INTO SYS_ADMIN_ROLE (ADMIN_ROLE_ID, ROLE_CD, ROLE_NM, ROLE_DESC, USE_YN, USE_STATUS_CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + ',\n'.join(row(*r) for r in ((142, 'FINANCE', '재무 담당', '협력사 지급을 만들고 요청함. 승인과 완료 확인은 못 함', 'Y', '2026-12-25 09:00:00'), (143, 'FINANCE_APPROVER', '재무 승인자', '협력사 지급을 승인하고 은행에서 나간 것을 확인함. 자기가 요청한 것은 못 함', 'Y', '2026-12-25 09:00:00'))) + ';', '',
 '-- 메뉴와 권한 (AD-34 A)', 'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + ',\n'.join(row(i, 'SCM_SUPPLIER_PAYMENT', a, '매입·지급', 310, 'Y', 'N') for i, a in ((148, 'READ'), (149, 'WRITE'), (150, 'APPROVE'))) + ';',
 '-- 1 최고 관리자 전부 / 142 재무 담당: 협력사 조회, 지급 조회·등록 / 143 재무 승인자: 지급 조회·승인 / 140 생산 담당: 지급 조회', 'INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + ',\n'.join(row(r, i) for r, ii in ((1, (148, 149, 150)), (142, (140, 148, 149)), (143, (148, 150)), (140, (148,))) for i in ii) + ';', '']
open(os.path.join(sys.argv[1], 'V135__scm_cost_payment_seed.sql'), 'w', encoding='utf-8').write('\n'.join(o))
VER = 'V138'; K = dct(('SCM_PRODUCTION_PLAN', 'SCM_SEASON_PLAN')); assert len(K) == 3
o = ['-- V138__scm_production_import_seed.sql: 해외 조달·생산 관리 11개 표의 상태 이력 대상 2개, 데이터 변경 대상 3개, 메뉴 2개의 권한 4개',
 '-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: SY-67 A(상태 이력), WC-415 A(최초·변경 계획 보존), AD-34 A(생산·소싱 메뉴 5개: 납기·검품·견본·로트 SCM_PRODUCTION_QUALITY, 선적·원가 SCM_IMPORT_COST). 사용자 승인 2026-12-25 09:47.',
 '-- 생산 계획·목표 원가·시즌 계획은 AD-34 A의 메뉴 5개에 따로 없어 발주 메뉴(SCM_PURCHASE_ORDER)의 권한을 쓴다.', '', 'SET NAMES utf8mb4;', '',
 '-- STATUS_HIST_TARGET 상태 이력 대상', CC + ',\n'.join(row(S['codes'][h], S['gid'], 'STATUS_HIST_TARGET', h, V[h][1], V[h][2], V[h][3], 470 + 10 * n, 'N', None, None, None, None, None) for n, h in enumerate(('SCM_PRODUCTION_PLAN', 'SCM_COLOR_SWATCH'), 1)) + ';', '',
 '-- DATA_CHANGE_TARGET 생산 계획·시즌 예산 3칸', CC + ',\n'.join(row(T['codes'][f'DCT_{n:04d}'], T['gid'], 'DATA_CHANGE_TARGET', f'DCT_{n:04d}', x[2], x[3], x[5], n * 10, 'N', x[0], x[1], x[4], '4차', None) for n, x in K) + ';', '',
 '-- 메뉴와 권한', 'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + ',\n'.join(row(i, m, a, n, s, 'Y', 'N') for i, m, a, n, s in ((151, 'SCM_PRODUCTION_QUALITY', 'READ', '납기·검품·견본·로트', 320), (152, 'SCM_PRODUCTION_QUALITY', 'WRITE', '납기·검품·견본·로트', 320), (153, 'SCM_IMPORT_COST', 'READ', '선적·원가', 330), (154, 'SCM_IMPORT_COST', 'WRITE', '선적·원가', 330))) + ';',
 '-- 1 최고 관리자 전부 / 140 생산 담당 조회·등록 / 142 재무 담당 선적·원가 조회', 'INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + ',\n'.join(row(r, i) for r, ii in ((1, (151, 152, 153, 154)), (140, (151, 152, 153, 154)), (142, (153,))) for i in ii) + ';', '']
open(os.path.join(sys.argv[1], 'V138__scm_production_import_seed.sql'), 'w', encoding='utf-8').write('\n'.join(o))
VER = 'V141'; K = dct(('SCM_SUPPLY_ITEM',)); assert len(K) == 2
o = ['-- V141__scm_supply_seed.sql: 운영자재 품목의 데이터 변경 대상 2개', '-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: 창고 WC-123 A, WC-126 A. 부자재 등록은 발주 메뉴, 운영자재는 재고 메뉴의 권한을 쓴다(새 권한 없음).', '', 'SET NAMES utf8mb4;', '',
 CC + ',\n'.join(row(T['codes'][f'DCT_{n:04d}'], T['gid'], 'DATA_CHANGE_TARGET', f'DCT_{n:04d}', x[2], x[3], x[5], n * 10, 'N', x[0], x[1], x[4], '4차', None) for n, x in K) + ';', '']
open(os.path.join(sys.argv[1], 'V141__scm_supply_seed.sql'), 'w', encoding='utf-8').write('\n'.join(o))
VER = 'V142'; P = {p[0]: p for p in D.POLICY}['SUPPLIER_CONTACT_RETENTION']
o = ['-- V142__scm_sourcing_check_seed.sql: 발주·입고 매일 검증 작업 행과 협력사 연락처 보관 기간', '-- tools/pdfgen/sou/seed_p4.py가 만든다. 손으로 고치지 않는다.',
 '-- 이 작업의 서버 코드(19번)와 함께 합친다. 코드 없이 행만 있거나 행 없이 코드만 있으면 배치 시험이 실패한다.', '-- 근거: WC-256 A(매일 검증), WC-257 A(연락처 보관 12개월).', '', 'SET NAMES utf8mb4;', '',
 CC + row(G['codes'][P[0]], G['gid'], 'SOURCING_POLICY', P[0], P[1], P[2], f'{P[6]} ({P[5]}). 지우는 기간이라 화면에서 고치지 않는다.', 120, 'N', P[3], P[4], 'INTEGER', '1', '60') + ';', '',
 'INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + row(100, JB[0], JB[1], f'{JB[1]} ({JB[-1]})', JB[2], JB[3], 'Y', JB[6], JB[7], JB[4], JB[5], JB[8], JB[9], 'N') + ';', '']
open(os.path.join(sys.argv[1], 'V142__scm_sourcing_check_seed.sql'), 'w', encoding='utf-8').write('\n'.join(o)); 
VER = 'V151'; K = dct(('SCM_VENDOR_RETURN',)); assert len(K) == 3
o = ['-- V151__scm_vendor_return_deduction_notice_seed.sql: 업체 반품 감액 서면 3칸의 데이터 변경 대상', '-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: 사용자 승인 2026-12-25 11:01 "감액 서면 증빙의 접근권한, 변경 이력, 보존 정책을 포함하라". 보존은 업체 반품 행과 같이(WC-257 A, WC-264 A).', '', 'SET NAMES utf8mb4;', '',
 CC + ',\n'.join(row(T['codes'][f'DCT_{n:04d}'], T['gid'], 'DATA_CHANGE_TARGET', f'DCT_{n:04d}', x[2], x[3], x[5], n * 10, 'N', x[0], x[1], x[4], '4차', None) for n, x in K) + ';', '']
open(os.path.join(sys.argv[1], 'V151__scm_vendor_return_deduction_notice_seed.sql'), 'w', encoding='utf-8').write('\n'.join(o)); 
VER = 'V152'; K = dct(('SCM_LANDED_COST_CHARGE',)); assert len(K) == 2
o = ['-- V152__scm_landed_cost_charge_history_seed.sql: 부대비 청구의 증빙 번호와 줄 번호를 데이터 변경 대상에 더함', '-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: 사용자 승인 2026-12-25 11:18 부대비줄번호 A, 조건 "중복 방지 및 변경 이력을 검증하라". 중복은 V136의 유일 키가 막는다.', '', 'SET NAMES utf8mb4;', '',
 CC + ',\n'.join(row(T['codes'][f'DCT_{n:04d}'], T['gid'], 'DATA_CHANGE_TARGET', f'DCT_{n:04d}', x[2], x[3], x[5], n * 10, 'N', x[0], x[1], x[4], '4차', None) for n, x in K) + ';', '']
open(os.path.join(sys.argv[1], 'V152__scm_landed_cost_charge_history_seed.sql'), 'w', encoding='utf-8').write('\n'.join(o))
VER = 'V155'; PP = {p[0]: p for p in D.POLICY}
pol = lambda k, n, e, ty, lo, hi: row(G['codes'][k], G['gid'], 'SOURCING_POLICY', k, PP[k][1], PP[k][2], f'{PP[k][6]} ({PP[k][5]}).', n, e, PP[k][3], PP[k][4], ty, lo, hi)
o = ['-- V155__scm_supplier_bank_account_seed.sql: 협력사 지급 계좌의 상태 이력 대상 1개, 데이터 변경 대상 1개(협력사 연락처가 바뀐 때), 정책값 1개(바뀐 연락처 유예)', '-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: WC-428 C, 연락처유예 A (2026-12-25 11:29 승인). 하도급 판정의 회사 전제 3개는 19번의 V160이 서버와 함께 넣는다.', '', 'SET NAMES utf8mb4;', '',
 '-- STATUS_HIST_TARGET 상태 이력 대상', CC + row(S['codes']['SCM_SUPPLIER_BANK_ACCOUNT'], S['gid'], 'STATUS_HIST_TARGET', 'SCM_SUPPLIER_BANK_ACCOUNT', *V['SCM_SUPPLIER_BANK_ACCOUNT'][1:4], 490 + 10, 'N', None, None, None, None, None) + ';', '',
 '-- DATA_CHANGE_TARGET 연락처가 언제 바뀌었는지. 값은 남기지 않는다', CC + ',\n'.join(row(T['codes'][f'DCT_{n:04d}'], T['gid'], 'DATA_CHANGE_TARGET', f'DCT_{n:04d}', x[2], x[3], x[5], n * 10, 'N', x[0], x[1], x[4], '4차', None) for n, x in dct(('SCM_SUPPLIER',)) if x[1] == 'CONTACT_JSON_ENC') + ';', '',
 '-- SOURCING_POLICY 정책값. 유예 일수는 승인한 30일보다 줄일 수 없다', CC + pol('SUPPLIER_CONTACT_HOLD_DAYS', 130, 'Y', 'INTEGER', '30', '365') + ';', '']
open(os.path.join(sys.argv[1], 'V155__scm_supplier_bank_account_seed.sql'), 'w', encoding='utf-8').write('\n'.join(o))
# ---- V159: 정산
VER = 'V159'; ST = ids('code_ids_stl.json'); L = load('stl')
GC = 'INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
clean = lambda x: re.sub(r' ?\[(?:예|제안)\]', '', x)
AT = {'SETTLEMENT_ACCOUNT': ('회계 시스템 계정 번호', 'TEXT', '보통 차대 구분', 'TEXT', None, None, None, None, None, None, None, None), 'COMPANY_BANK_ACCOUNT': ('은행 코드', 'TEXT', '마스킹 계좌번호', 'TEXT', None, '용도', 'TEXT', None, None, None, None, None)}
PT = ('정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT')
g = ST['SETTLEMENT_POLICY']; gr = [row(g['gid'], 'SETTLEMENT_POLICY', '정산 정책 기준값', 'Settlement Policy Threshold', 'SCM', *PT, '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)')]; vr = []
for gc, ko, en, basis, desc, vs in L.EXTRA_GROUPS:
    x = ST[gc]; gr.append(row(x['gid'], gc, ko, en, 'SCM', *AT[gc], clean(desc.replace(' 값은 [제안]', '')) + f' ({basis})'))
    side = lambda d: next((z for z in ('차변', '대변') if d.startswith(z)), None)
    vr += [row(x['codes'][v[0]], x['gid'], gc, v[0], v[1], v[2], clean(v[3]), v[4] * 10, 'Y', None, side(v[3]) if gc == 'SETTLEMENT_ACCOUNT' else None, v[3] if gc == 'COMPANY_BANK_ACCOUNT' else None, None, None) for v in vs if (gc, v[0]) not in L.P4_LATE_VALS3 + L.P4_LATE_VALS4]  # 뒤에 정한 계정은 V314
RG = {'WITHHOLDING_INCOME_TAX_RT': ('DECIMAL', '0', '100'), 'LOCAL_INCOME_TAX_RT': ('DECIMAL', '0', '100'), 'LEDGER_RETENTION_PERIOD': ('INTEGER', '120', '240'), 'RECONCILIATION_RETENTION_PERIOD': ('INTEGER', '60', '240')}
import importlib; _pr = importlib.util.spec_from_file_location('prange', os.path.join(R, 'util', 'policy_range.py')); _pm = importlib.util.module_from_spec(_pr); _pr.loader.exec_module(_pm)
for (gc_, k_), (lo_, hi_) in _pm.RANGE.items():
    if gc_ in ('SETTLEMENT_POLICY', 'SOURCING_POLICY'): RG[k_] = ('DECIMAL' if k_.endswith('_RT') else 'INTEGER', lo_, hi_)
SP = [PP[k_] for k_ in ('STANDARD_FREIGHT_COST_RT', 'STANDARD_CUSTOMS_DUTY_RT', 'LEADTIME_DIFF_ALERT_DAYS')]
_LP = {k for gc_, k in L.P4_LATE_VALS4 if gc_ == 'SETTLEMENT_POLICY'}   # 뒤에 정한 정책값은 V314
_LP3 = {'RETURN_REVENUE_ON_REFUND_YN'}   # 그보다 뒤는 V325
OP = [r for r in L.POLICY if r[3] and r[0] not in _LP]; NO = [r[0] for r in L.POLICY if not r[3]]
vr += [row(g['codes'][r[0]], g['gid'], 'SETTLEMENT_POLICY', r[0], r[1], r[2], f'{clean(r[6])} ({r[5]}).' + (' 지우는 기간이라 화면에서 고치지 않는다.' if 'RETENTION' in r[0] else ''), n * 10, 'N' if 'RETENTION' in r[0] else 'Y', r[3], r[4], *RG.get(r[0], ('YN', None, None))) for n, r in enumerate(OP, 1)]
vr += [row(G['codes'][r[0]], G['gid'], 'SOURCING_POLICY', r[0], r[1], r[2], f'{clean(r[6])} ({r[5]}).', 300 + n * 10, 'Y', r[3], r[4], *RG[r[0]], ) for n, r in enumerate(SP, 1)]
SH = ('SCM_SETTLEMENT_AFFILIATE', 'SCM_SETTLEMENT_AFFILIATE_PAYOUT', 'SCM_SETTLEMENT_MONTHLY_CLOSING'); K = dct(('SCM_SETTLEMENT_AFFILIATE', 'SCM_SETTLEMENT_PG_FEE_CONTRACT')); assert len(K) == 8
AV = json.load(open(next(os.path.join(d, 'code_ids_stl.json') for d, _s, fs in os.walk(W) if 'code_ids_stl.json' in fs), encoding='utf-8'))['added_values']
PR = 1007  # 회원 그룹 PII_RETENTION_REASON (V19)
MN = (('SCM_SETTLEMENT_RECONCILIATION', '정산 대사', 340), ('SCM_SETTLEMENT_AFFILIATE', '제휴 지급', 350), ('SCM_SETTLEMENT_ADJUSTMENT', '손실·조정', 360), ('SCM_SETTLEMENT_CLOSING', '월 마감·보고', 370))
PM = [(155 + 4 * i + j, m, a_, n, s_, 'N') for i, (m, n, s_) in enumerate(MN) for j, a_ in enumerate(('READ', 'WRITE', 'APPROVE', 'EXPORT'))] + [(171, 'SCM_SETTLEMENT_AFFILIATE', 'DOWNLOAD', '제휴 지급', 350, 'Y')]
has = lambda *a_: [p[0] for p in PM if p[2] in a_]
o = ['-- V159__scm_settlement_seed.sql: 정산의 계정 28개와 회사 계좌 2개, 정책값 %d개와 생산·소싱 정책값 3개, 보유 사유 2개, 상태 이력 대상 3개, 데이터 변경 대상 8개, 메뉴 4개의 권한 17개' % len(OP), '-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: AD-32 A·AD-33 A(메뉴와 역할), SY-62 A(이력), WC-22 A·WC-36 A·WC-59 A(계정, 회사 계좌), WC-56 A(보유 사유), 기준값-4차 조건부 A(2026-12-25 12:27).',
 '-- 넣지 않은 것: 값이 아직 정해지지 않은 정책값 %s, 하도급 지연 이자율(공식 고시 확인 전), 정산 배치 작업 행(서버 코드와 함께 넣어야 배치 시험이 통과한다).' % (', '.join(NO) or '없음'), '', 'SET NAMES utf8mb4;', '',
 '-- 그룹 3개. 계정과 회사 계좌는 관리자가 값을 더하는 그룹이라 DB의 값 검사가 없다', GC + ',\n'.join(gr) + ';', '', CC + ',\n'.join(vr) + ';', '',
 'INSERT INTO SYS_CODE_GROUP_COLUMN (CODE_GROUP_ID, TABLE_NM, COLUMN_NM, CHECK_CONSTRAINT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(ST[gc]['gid'], 'SCM_SETTLEMENT_' + t, c, 'N') for gc, t, c in (('SETTLEMENT_ACCOUNT', 'FREIGHT_COST_ALLOCATION', 'ACCOUNT_CD'), ('SETTLEMENT_ACCOUNT', 'ADJUSTMENT_LEDGER', 'ACCOUNT_CD'), ('SETTLEMENT_ACCOUNT', 'JOURNAL_SUMMARY', 'ACCOUNT_CD'), ('COMPANY_BANK_ACCOUNT', 'BANK_TRANSACTION', 'COMPANY_ACCOUNT_CD'))) + ';', '',
 '-- PII_RETENTION_REASON 보유 사유', CC + ',\n'.join(row(AV['PII_RETENTION_REASON_CD:' + v[0]], PR, 'PII_RETENTION_REASON', v[0], v[1], v[2], clean(v[3]), 700 + 10 * n, 'N', None, None, None, None, None) for n, v in enumerate(L.PII_NEW, 1)) + ';', '',
 '-- STATUS_HIST_TARGET 상태 이력 대상', CC + ',\n'.join(row(S['codes'][h], S['gid'], 'STATUS_HIST_TARGET', h, V[h][1], V[h][2], V[h][3], 500 + 10 * n, 'N', None, None, None, None, None) for n, h in enumerate(SH, 1)) + ';', '',
 '-- DATA_CHANGE_TARGET 데이터 변경 대상', CC + ',\n'.join(row(T['codes'][f'DCT_{n:04d}'], T['gid'], 'DATA_CHANGE_TARGET', f'DCT_{n:04d}', x[2], x[3], x[5], n * 10, 'N', x[0], x[1], x[4], '4차', None) for n, x in K) + ';', '',
 '-- 메뉴와 권한. 지급명세서 내려받기(DOWNLOAD)는 주민등록번호가 들어 인터넷망 차단 대상', 'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(i, m, a_, n, s_, 'Y', z) for i, m, a_, n, s_, z in PM) + ';',
 '-- 1 최고 관리자 전부 / 142 재무 담당: 조회, 등록, 자료 내려받기 / 143 재무 승인자: 조회, 승인, 자료 내려받기, 지급명세서', 'INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + ',\n'.join(row(r, i) for r, ii in ((1, [p[0] for p in PM]), (142, has('READ', 'WRITE', 'EXPORT')), (143, has('READ', 'APPROVE', 'EXPORT', 'DOWNLOAD'))) for i in ii) + ';', '']
open(os.path.join(sys.argv[1], 'V159__scm_settlement_seed.sql'), 'w', encoding='utf-8').write('\n'.join(o)); print('씀 V132, V135, V138, V141, V142, V151, V152, V155, V159')
# ---- V161: 협력사 지급 계좌 파기 작업 (28번의 서버 코드와 같은 묶음)
VER = 'V161'; B = load('bat'); J2 = [j for j in B.JOBS if j[0] == 'SCM_SOURCING_RETENTION_PURGE'][0]; assert 'SCM_SOURCING_RETENTION_PURGE' in B.PII_PURGE_JOBS
o = ['-- V161__scm_sourcing_purge_job.sql: 협력사 지급 계좌를 파기하는 매일 작업의 행', '-- tools/pdfgen/sou/seed_p4.py가 만든다. 손으로 고치지 않는다.',
 '-- 이 작업의 서버 코드(28번)와 함께 합친다. 코드 없이 행만 있거나 행 없이 코드만 있으면 배치 시험이 실패한다.', '-- 근거: WC-428 C(계좌를 끝내고 나갈 지급이 없어진 뒤 12개월, 반려는 30일), WC-255 A, BT-52 A. 작업 번호 101은 2번이 줌.', '', 'SET NAMES utf8mb4;', '',
 'INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + row(101, J2[0], J2[1], f'{J2[1]} ({J2[-1]})', J2[2], J2[3], 'Y', J2[6], J2[7], J2[4], J2[5], J2[8], J2[9], 'Y') + ';', '']
open(os.path.join(sys.argv[1], 'V161__scm_sourcing_purge_job.sql'), 'w', encoding='utf-8').write('\n'.join(o)); print('씀 V161')
# ---- V164: 해외 운송 손실 청구의 상태 이력 대상 (WC-453 A)
VER = 'V164'; h = 'SCM_CARGO_LOSS_CLAIM'
o = ['-- V164__scm_cargo_loss_claim_seed.sql: 해외 운송 손실 청구의 상태 이력 대상 1개, 선적·원가 메뉴의 승인 권한 1개', '-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.', '-- 근거: WC-453 A (2026-12-25 12:46 승인), WC-456 A (2026-12-25 14:08 승인). 번호 105922는 10번과 2번이 정함.', '', 'SET NAMES utf8mb4;', '',
 CC + row(S['codes'][h], S['gid'], 'STATUS_HIST_TARGET', h, V[h][1], V[h][2], V[h][3], 540, 'N', None, None, None, None, None) + ';', '',
 '-- 추정 운임, 손실 청구, 덜 받고 끝내기의 승인. 만든 사람은 승인하지 못한다(DB CHECK와 서버)', 'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + row(172, 'SCM_IMPORT_COST', 'APPROVE', '선적·원가', 330, 'Y', 'N') + ';',
 '-- 1 최고 관리자: 승인(조회는 V138) / 143 재무 승인자: 조회와 승인', 'INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(r, i) for r, i in ((1, 172), (143, 153), (143, 172))) + ';', '']
open(os.path.join(sys.argv[1], 'V164__scm_cargo_loss_claim_seed.sql'), 'w', encoding='utf-8').write('\n'.join(o)); print('씀 V164')
# ---- V314: 짝이 되는 계정 셋 (WC-458 A), 회계 검토 전이라 확정하지 않은 정책값 둘 (WC-459 B)
VER = 'V314'; x = ST['SETTLEMENT_ACCOUNT']; _sv = [v for v in next(q[5] for q in L.EXTRA_GROUPS if q[0] == 'SETTLEMENT_ACCOUNT') if ('SETTLEMENT_ACCOUNT', v[0]) in L.P4_LATE_VALS3]; assert len(_sv) == 3
o = ['-- V314__scm_settlement_account_seed.sql: 정산 계정 3개(선수금, 선급비용, 미지급금)와 정책값 2개(부가세 끝수, PG 수수료의 달)', '-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: WC-458 A (2026-12-25 15:13 승인), WC-459 B (15:19 승인). 계정과목과 처리 기준, 정책값 둘은 회계 검토 전이라 미확정이다.', '', 'SET NAMES utf8mb4;', '',
 CC + ',\n'.join(row(x['codes'][v[0]], x['gid'], 'SETTLEMENT_ACCOUNT', v[0], v[1], v[2], clean(v[3]), v[4] * 10, 'Y', None, side(v[3]), None, None, None) for v in _sv) + ',\n' + ',\n'.join(row(g['codes'][r[0]], g['gid'], 'SETTLEMENT_POLICY', r[0], r[1], r[2], f'{clean(r[6])} ({r[5]}).', (len(OP) + n) * 10, 'Y', r[3], r[4], 'YN', None, None) for n, r in enumerate((r for r in L.POLICY if r[0] in _LP - _LP3), 1)) + ';', '']
open(os.path.join(sys.argv[1], 'V314__scm_settlement_account_seed.sql'), 'w', encoding='utf-8').write('\n'.join(o)); print('씀 V314')
# ---- V325: 반품의 매출을 빼는 날 (WC-467 A). 회계 검토 전이라 확정하지 않은 정책값
VER = 'V325'; _r = next(r for r in L.POLICY if r[0] in _LP3)
_ov = [v for v in next(q[5] for q in L.EXTRA_GROUPS if q[0] == 'SETTLEMENT_ACCOUNT') if ('SETTLEMENT_ACCOUNT', v[0]) in L.P4_LATE_VALS4]; assert len(_ov) == 1
o = ['-- V325__scm_settlement_refund_policy_seed.sql: 정산 정책값 1개(반품의 매출을 빼는 날)와 계정 1개(기타 수익), 상대 계정 칸 둘의 코드 그룹', '-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: WC-467 A (2026-12-25 15:48 승인), WC-472 A, WC-473 A (16:13 승인). 매출 차감 시점과 계정과목은 회계 검토 전까지 미확정이다.', '', 'SET NAMES utf8mb4;', '',
 CC + row(g['codes'][_r[0]], g['gid'], 'SETTLEMENT_POLICY', _r[0], _r[1], _r[2], f'{clean(_r[6])} ({_r[5]}).', (len(OP) + len(_LP)) * 10, 'Y', _r[3], _r[4], 'YN', None, None) + ',\n'
 + ',\n'.join(row(x['codes'][v[0]], x['gid'], 'SETTLEMENT_ACCOUNT', v[0], v[1], v[2], clean(v[3]), v[4] * 10, 'Y', None, side(v[3]), None, None, None) for v in _ov) + ';', '',
 'INSERT INTO SYS_CODE_GROUP_COLUMN (CODE_GROUP_ID, TABLE_NM, COLUMN_NM, CHECK_CONSTRAINT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(x['gid'], 'SCM_SETTLEMENT_' + t, 'COUNTER_ACCOUNT_CD', 'N') for t in ('ADJUSTMENT_LEDGER', 'ADJUSTMENT_REQUEST')) + ';', '']
open(os.path.join(sys.argv[1], 'V325__scm_settlement_refund_policy_seed.sql'), 'w', encoding='utf-8').write('\n'.join(o)); print('씀 V325')
# ---- V315: 정산 배치 작업 여섯. 서버 코드(20번)와 같은 판에 넣는다. 행만 있으면 BatchAdminTest가 실패하므로 파일이 이미 있거나 --jobs를 줄 때만 쓴다
_f = os.path.join(sys.argv[1], 'V315__scm_settlement_job_seed.sql')
if '--jobs' in sys.argv or os.path.exists(_f):
    VER = 'V315'; _jobs = {j[0]: j for j in load('bat').JOBS}
    o = ['-- V315__scm_settlement_job_seed.sql: 정산 배치 작업 6개의 행', '-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.', '-- 근거: WC-51 A, BT-49 A. 작업의 서버 코드(20번)와 같은 판에 넣는다. 코드 없이 행만 있으면 배치 시험이 실패한다.',
     '-- 사용 안 함으로 넣고 준비된 작업부터 화면에서 켠다. 상태 변경 일시를 비워 멈춘 작업 알림(24시간)이 가지 않는다.', '', 'SET NAMES utf8mb4;', '',
     'INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, STOP_REASON_CN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, AUTO_RETRY_INTERVAL_MINUTE_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
     + ',\n'.join(row(130 + n, j[0], j[1], f'{j[1]} ({j[-1]})', j[2], j[3], 'N', '정산 서버가 준비되기 전이라 켜지 않음', j[6], j[7], j[4], j[5], j[8], j[9], j[10], 'N') for n, j in enumerate(_jobs['SCM_SETTLEMENT_' + k] for k in ('REVENUE', 'PG_RECON', 'BANK_RECON', 'DAILY_CHECK', 'MONTHLY', 'PURGE'))) + ';', '']
    open(_f, 'w', encoding='utf-8').write('\n'.join(o)); print('씀 V315')
