"""V283 매거진·룩북, 검색 사전, 상담 평가, 답글 임시 숨김의 기준 행. 값은 dsp·cs·rvw의 phase3c.py에서 읽는다. 9번 세션
사용: python3 tools/pdfgen/dsp/seed_p3c.py db/migration/V283__prm_content_dictionary_evaluation_seed.sql"""
import importlib.util, json, os, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
def load(d):
    s = importlib.util.spec_from_file_location('seedc_' + d, os.path.join(R, d, 'data.py')); m = importlib.util.module_from_spec(s)
    sys.path.insert(0, os.path.join(R, d)); s.loader.exec_module(m); sys.path.pop(0); return m
W = tempfile.mkdtemp(); C.generators(W)
def ids(n):
    for d, _s, fs in os.walk(W):
        if n in fs: return json.load(open(os.path.join(d, n), encoding='utf-8'))['groups']
V = 'FLYWAY:V283'; q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
# 정책값: (도메인, 번호 파일, 그룹, 코드, 정렬, 최소, 최대)
P = [('cs', 'code_ids_cs.json', 'INQUIRY_POLICY', 'SATISFACTION_PERIOD', 130, 1, 30), ('cs', 'code_ids_cs.json', 'INQUIRY_POLICY', 'SATISFACTION_MIN_SAMPLE', 140, 1, 1000), ('rvw', 'code_ids_rvw.json', 'REVIEW_POLICY', 'REVIEW_REPLY_REPORT_MIN_JOIN_DAYS', 270, 0, 90)]
rows = []
for d, f, g, c, s, a, b in P:
    r = next(x for x in load(d).POLICY if x[0] == c); G = ids(f)[g]
    rows.append(row(G['codes'][c], G['gid'], g, c, r[1], r[2], f'{r[6]} ({r[5]}).', s, 'Y', r[3], r[4], 'INTEGER', str(a), str(b)))
S = ids('code_ids_sys.json')['STATUS_HIST_TARGET']
rows.append(row(S['codes']['PRM_DISPLAY_CONTENT'], S['gid'], 'STATUS_HIST_TARGET', 'PRM_DISPLAY_CONTENT', '전시 콘텐츠', 'Display Content', '전시 상태 DISPLAY_STATUS_CD (전시 PM-59 A, PM-404 B). 보관: 원래 행과 같이 지운다 (SY-57 A)', 145, 'Y', None, None, None, None, None))
PM = [(189, 'PRM_DISPLAY_CONTENT', 'READ', '매거진·룩북', 315), (190, 'PRM_DISPLAY_CONTENT', 'WRITE', '매거진·룩북', 315), (191, 'PRM_DISPLAY_CONTENT', 'APPROVE', '매거진·룩북', 315), (192, 'PRM_SEARCH_DICTIONARY', 'READ', '검색 사전·금칙어', 325), (193, 'PRM_SEARCH_DICTIONARY', 'WRITE', '검색 사전·금칙어', 325), (194, 'PRM_SEARCH_DICTIONARY', 'APPROVE', '검색 사전·금칙어', 325)]
o = ['-- V283__prm_content_dictionary_evaluation_seed.sql: 정책값 3개, 상태 이력 대상 1개, 메뉴 2개와 권한 6개', '-- tools/pdfgen/dsp/seed_p3c.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: PM-404 B, PM-419 A, CL-224 A (사용자 승인 2026-12-25 11:57), 답글-숨김 조건부 B, IM-1419 B (12:20). 기간 도래와 보관 정리는 V104의 작업(PRM_DISPLAY_PUBLISH, PRM_DISPLAY_PURGE)이 함께 한다.', '', 'SET NAMES utf8mb4;', '',
 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(rows) + ';', '',
 '-- 메뉴와 권한. 콘텐츠의 승인은 쓴 사람이 아닌 관리자. 금칙어는 고객 응대(7)가 넣고 다른 관리자가 승인한다 (IM-1421 A). 나머지 역할은 관리자 화면에서 준다',
 'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(i, m, a, n, s, 'Y', 'N') for i, m, a, n, s in PM) + ';',
 'INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join([row(1, p[0]) for p in PM] + [row(7, 192), row(7, 193)]) + ';', '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
