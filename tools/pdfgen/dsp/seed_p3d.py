"""V292 메인 편성과 전시 메뉴의 기준 행. 9번 세션
사용: python3 tools/pdfgen/dsp/seed_p3d.py db/migration/V292__prm_main_menu_seed.sql"""
import importlib.util, json, os, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
W = tempfile.mkdtemp(); C.generators(W)
S = next(json.load(open(os.path.join(d, 'code_ids_sys.json'), encoding='utf-8'))['groups'] for d, _s, fs in os.walk(W) if 'code_ids_sys.json' in fs)['STATUS_HIST_TARGET']
V = 'FLYWAY:V292'; q = lambda x: 'NULL' if x is None else str(x) if isinstance(x, int) else "'" + x.replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
M1, M2 = ('PRM_DISPLAY_PAGE', '메인 화면', 305), ('PRM_DISPLAY_CATEGORY', '고객 메뉴', 306)
PM = [(195 + i, m[0], a, m[1], m[2]) for i, (m, a) in enumerate([(M1, 'READ'), (M1, 'WRITE'), (M1, 'APPROVE'), (M2, 'READ'), (M2, 'WRITE')])]
D = lambda c: f"LOWER(REPLACE({c}, '_', '-'))"
o = ['-- V292__prm_main_menu_seed.sql: 상태 이력 대상 1개, 메뉴 2개와 권한 5개, 지금 관리 분류와 같은 모양의 고객 메뉴와 조건', '-- tools/pdfgen/dsp/seed_p3d.py가 만든다. 손으로 고치지 않는다.',
 '-- 근거: PM-199 A, PM-401 A (사용자 승인 2026-12-25 11:33). 공개·종료는 V104의 작업 PRM_DISPLAY_PUBLISH가 함께 한다. 메인 화면의 첫 판은 넣지 않는다: 판이 없으면 고객 앱의 설정값이 보인다', '', 'SET NAMES utf8mb4;', '',
 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + row(S['codes']['PRM_DISPLAY_PAGE'], S['gid'], 'STATUS_HIST_TARGET', 'PRM_DISPLAY_PAGE', '메인 편성 판', 'Display Page', '전시 상태 DISPLAY_STATUS_CD (전시 PM-199 A). 보관: 원래 행과 같이 지운다', 146, 'Y', None, None, None, None, None) + ';', '',
 '-- 메뉴와 권한. 메인의 승인은 쓴 사람이 아닌 관리자. 고객 메뉴는 승인 없이 바로 바뀐다. 나머지 역할은 관리자 화면에서 준다',
 'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(i, m, a, n, s, 'Y', 'N') for i, m, a, n, s in PM) + ';',
 'INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(1, p[0]) for p in PM) + ';', '',
 '-- 지금 쓰는 관리 분류를 고객 메뉴로 옮긴다. 상위 메뉴가 먼저 있어야 하므로 단계마다 나눈다. 밑줄은 하이픈으로 (예: OUTER/JACKET/DENIM_JK → outer/jacket/denim-jk)']
for lv in (1, 2, 3):
    o.append('INSERT INTO PRM_DISPLAY_CATEGORY (DEPTH1_CD, DEPTH2_CD, DEPTH3_CD, DISPLAY_CATEGORY_NM, DISPLAY_CATEGORY_EN_NM, SORT_SN, DEFAULT_SORT_METHOD_CD, CREATED_BY_TYPE_CD, CREATED_BY)\n'
             f"SELECT {D('LARGE_CATEGORY_CD')}, {D('MIDDLE_CATEGORY_CD')}, {D('SMALL_CATEGORY_CD')}, CATEGORY_NM, LEFT(CATEGORY_ENGLISH_NM, 50), SORT_SN, 'NEW', 'SYSTEM', '{V}'\n"
             f"FROM PRD_CATEGORY WHERE CATEGORY_LEVEL_VAL = {lv} AND USE_YN = 'Y' AND DELETED_AT IS NULL ORDER BY CATEGORY_ID;")
o += ['-- 메뉴마다 같은 관리 분류를 넣는 조건 하나. 하위 분류의 상품도 들어온다',
      f"INSERT INTO PRM_DISPLAY_RULE (DISPLAY_CATEGORY_ID, RULE_CONDITION_TYPE_CD, INCLUSION_TYPE_CD, CATEGORY_ID, REGISTRATION_REASON_CN, CREATED_BY_TYPE_CD, CREATED_BY)\nSELECT m.DISPLAY_CATEGORY_ID, 'CATEGORY', 'INCLUDE', c.CATEGORY_ID, '관리 분류와 같은 처음 메뉴', 'SYSTEM', '{V}'\n"
      f"FROM PRD_CATEGORY c JOIN PRM_DISPLAY_CATEGORY m ON m.DISPLAY_CATEGORY_PATH_KEY_VAL = {D('c.CATEGORY_PATH_KEY_VAL')}\nWHERE c.USE_YN = 'Y' AND c.DELETED_AT IS NULL ORDER BY c.CATEGORY_ID;", '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
