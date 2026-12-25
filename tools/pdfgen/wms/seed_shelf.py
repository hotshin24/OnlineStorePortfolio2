"""V313 선반 창고 12개 표의 기준 행. 값은 단일 출처(wms·sys data.py)와 관리자 AD-35 A에서. 17번 세션
사용: python3 tools/pdfgen/wms/seed_shelf.py db/migration/V313__scm_shelf_seed.sql"""
import importlib.util, json, os, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
def load(d):
    s = importlib.util.spec_from_file_location('shelf_' + d, os.path.join(R, d, 'data.py')); m = importlib.util.module_from_spec(s); sys.path.insert(0, os.path.join(R, d)); s.loader.exec_module(m); sys.path.pop(0); return m
W = tempfile.mkdtemp(); C.generators(W)
ids = lambda n: next(json.load(open(os.path.join(d, n), encoding='utf-8'))['groups'] for d, _s, fs in os.walk(W) if n in fs)
q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace("'", "''").replace('`', '') + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', 'FLYWAY:V313')"
CC = 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
WM, SY = ids('code_ids_wms.json'), ids('code_ids_sys.json'); P = {p[0]: p for p in load('wms').POLICY}; V = {v[0]: v for v in load('sys').CODES['TARGET_TABLE_NM']}; G = WM['WAREHOUSE_POLICY']; S = SY['STATUS_HIST_TARGET']
# 값과 허용 범위를 승인받은 것만 (기준값-4차 A). 나머지는 [예]라 그 기능을 열 때 물어 넣는다
OK = (('RECEIPT_ACCEPTABLE_DEFECT_RT', 'Y', 'DECIMAL', '0', '20'), ('PACK_WEIGHT_TOLERANCE_RT', 'Y', 'DECIMAL', '1', '20'), ('EMPTY_LOCATION_STOCK_RETENTION_PERIOD', 'N', 'INTEGER', '1', '365')); NO = [k for k in P if k not in {o[0] for o in OK}]
H = ('SCM_RELOCATION', 'SCM_STOCKTAKE', 'SCM_SET_WORK')
o = ['-- V313__scm_shelf_seed.sql: 선반 창고의 정책값 3개, 상태 이력 대상 3개, 창고 책임자 역할, 확정·승인 메뉴의 권한 2개', '-- tools/pdfgen/wms/seed_shelf.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: 기준값-4차 A(정책값과 범위), WC-140 B·SY-68 A(상태 이력, 피킹은 남기지 않음), AD-35 A(역할과 메뉴). 사용자 승인 2026-12-25.',
 '-- 넣지 않은 것: 값을 승인받지 않은 정책값 ' + ', '.join(NO) + '.', '-- 배치 작업 행(보충, 순환 실사, 매일 검증 등)은 서버 코드와 함께. 로케이션 등록 권한을 물류에서 창고 책임자로 옮기는 것은 선반 재고를 실제로 켤 때.', '', 'SET NAMES utf8mb4;', '',
 'INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + row(G['gid'], 'WAREHOUSE_POLICY', '창고 정책 기준값', 'Warehouse Policy Threshold', 'SCM', '정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT', '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)') + ';', '',
 CC + ',\n'.join(row(G['codes'][k], G['gid'], 'WAREHOUSE_POLICY', k, P[k][1], P[k][2], f'{P[k][6].split(" 허용 범위")[0]} ({P[k][5]}).', n * 10, e, P[k][3], P[k][4], ty, lo, hi) for n, (k, e, ty, lo, hi) in enumerate(OK, 1)) + ';', '',
 '-- STATUS_HIST_TARGET 상태 이력 대상', CC + ',\n'.join(row(S['codes'][h], S['gid'], 'STATUS_HIST_TARGET', h, V[h][1], V[h][2], V[h][3], 540 + 10 * n, 'N', None, None, None, None, None) for n, h in enumerate(H, 1)) + ';', '',
 '-- 역할과 메뉴 (AD-35 A). 실사 확정, 세는 중 표시를 푸는 것, 포장 무게 경고 승인은 확정·승인 메뉴. 확인한 사람과 승인한 사람이 다른지는 DB와 서버가 본다',
 'INSERT INTO SYS_ADMIN_ROLE (ADMIN_ROLE_ID, ROLE_CD, ROLE_NM, ROLE_DESC, USE_YN, USE_STATUS_CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + row(144, 'WAREHOUSE_MANAGER', '창고 책임자', '실사와 처분을 확정하고 창고 기준을 정함. 자기가 한 작업은 확정하지 못함', 'Y', '2026-12-25 09:00:00') + ';',
 'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + ',\n'.join(row(i, 'SCM_WAREHOUSE_APPROVAL', a, '창고 확정·승인', 305, 'Y', 'N') for i, a in ((173, 'READ'), (174, 'APPROVE'))) + ';',
 '-- 1 최고 관리자 / 144 창고 책임자: 창고 작업 조회·등록, 확정·승인, 창고 기준 조회·등록',
 "INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n" + ',\n'.join(row(r, i) for r, ii in ((1, (173, 174)), (144, (146, 147, 173, 174))) for i in ii) + ';',
 "INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY)\nSELECT 144, ADMIN_PERMISSION_ID, 'SYSTEM', 'FLYWAY:V313' FROM SYS_ADMIN_PERMISSION WHERE MENU_CD = 'SCM_WAREHOUSE_SETUP';", '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o)); print('씀', sys.argv[1])
