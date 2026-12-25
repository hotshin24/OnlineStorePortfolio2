"""V305 회원 태그와 검색어 기록의 기준 행: 정책값 3개, 변경 기록 대상 1개, 메뉴 1개와 권한 2개, 배치 작업 1개. 9번 세션
사용: python3 tools/pdfgen/cols/seed_tag.py db/migration/V305__mbr_tag_search_log_seed.sql"""
import importlib.util, os, subprocess, sys
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); V = 'FLYWAY:V305'
def pol(g, k, a, b):   # 허용 최소·최대는 제안값
    s = subprocess.run([sys.executable, os.path.join(R, 'ddl', 'next', 'policy_check.py'), '--sql', 'V305', g, k], check=True, capture_output=True, text=True).stdout.strip().replace(' ().', '')
    if "'INTEGER', NULL, NULL, " in s: s = s.replace("'INTEGER', NULL, NULL, ", f"'INTEGER', '{a}', '{b}', ")
    assert "'INTEGER', '" in s and f"'{k}'" in s, s
    return s
s = importlib.util.spec_from_file_location('bat', os.path.join(R, 'bat', 'data.py')); sys.path.insert(0, os.path.join(R, 'bat')); B = importlib.util.module_from_spec(s); s.loader.exec_module(B)
q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
j = next(j for j in B.JOBS if j[0] == 'MBR_TAG_APPLY')
o = ['-- V305__mbr_tag_search_log_seed.sql: 정책값 3개, 변경 기록 대상 1개, 메뉴 1개와 권한 2개, 배치 작업 1개', '-- tools/pdfgen/cols/seed_tag.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: 회원 C-401 A, 검색-임시 A와 조건 (사용자 승인 2026-12-25 11:33). **태그는 한 줄도 넣지 않는다.** 옛 초안의 처음 태그 8개(반품 잦음, 이탈 위험 등)는 조건에 맞지 않아 쓰지 않는다', '', 'SET NAMES utf8mb4;', '',
 pol('MEMBER_POLICY', 'MEMBER_TAG_RELEASED_RETENTION', 30, 365), pol('MEMBER_POLICY', 'MEMBER_TAG_RULE_MAX_PERIOD', 30, 365), '', pol('SYSTEM_POLICY', 'SEARCH_KEYWORD_LOG_RETENTION', 1, 3), '',
 '-- 조건을 고친 이력(앞의 조건, 고친 관리자, 까닭)을 데이터 변경 로그에 남긴다',
 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + row(106104, 1601, 'DATA_CHANGE_TARGET', 'DCT_0191', '회원 태그 · 자동 부여 조건', 'Tag Assignment Rule', '조건을 고칠 때마다 (C-401 A)', 1910, 'N', 'MBR_TAG', 'ASSIGNMENT_RULE_JSON', 'VALUE', '3차', None) + ';', '',
 '-- 메뉴와 권한. 검색어 기록은 새 메뉴 없이 검색 사전 화면에서 본다(PRM_SEARCH_DICTIONARY READ). 나머지 역할은 관리자 화면에서 준다',
 'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(200 + i, 'MBR_TAG', a, '회원 태그', 307, 'Y', 'N') for i, a in enumerate(('READ', 'WRITE'))) + ';',
 'INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(1, i) for i in (200, 201)) + ';', '',
 'INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + row(123, j[0], j[1], f'{j[1]} ({j[-1]})', j[2], j[3], 'Y', j[6], j[7], j[4], j[5], j[8], j[9], 'N') + ';', '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
