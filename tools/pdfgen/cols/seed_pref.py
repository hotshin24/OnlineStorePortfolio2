"""V295 취향 점수의 기준 행: 기준값 5개와 밤 계산 작업. 값은 단일 출처(cmm/cmm.py, bat/data.py)에서 읽는다. 9번 세션
사용: python3 tools/pdfgen/cols/seed_pref.py db/migration/V295__mbr_preference_seed.sql"""
import importlib.util, os, subprocess, sys
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); V = 'FLYWAY:V295'
# 허용 최소·최대는 제안값. 계산 기간은 동의 글이 '지난 12개월의 주문'이라 365일보다 늘리지 못한다 (12번). 규칙 버전은 서버가 올리므로 관리자 화면에서 고치지 않는다
RANGE = {'PREFERENCE_PERIOD': (30, 365), 'PREFERENCE_HALF_LIFE': (30, 730), 'PREFERENCE_HALF_SCORE_ORDER_COUNT': (1, 20), 'PREFERENCE_SELECTED_SCORE': (0, 100)}
sql = subprocess.run([sys.executable, os.path.join(R, 'ddl', 'next', 'policy_check.py'), '--sql', 'V295', 'MEMBER_POLICY', *RANGE, 'PREFERENCE_RULE_VER'], check=True, capture_output=True, text=True).stdout.strip()
ls = sql.replace(' ().', '').split('\n')
for i, x in enumerate(ls):
    for k, (a, b) in RANGE.items():
        if f"'{k}'" in x: assert "'INTEGER', NULL, NULL, " in x, k; ls[i] = x.replace("'INTEGER', NULL, NULL, ", f"'INTEGER', '{a}', '{b}', ")
    if "'PREFERENCE_RULE_VER'" in x: assert x.count(", 'Y', '1'") == 1; ls[i] = x.replace(", 'Y', '1'", ", 'N', '1'")
s = importlib.util.spec_from_file_location('bat', os.path.join(R, 'bat', 'data.py')); sys.path.insert(0, os.path.join(R, 'bat')); B = importlib.util.module_from_spec(s); s.loader.exec_module(B)
q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
j = next(j for j in B.JOBS if j[0] == 'MBR_PREFERENCE_CALCULATE')
o = ['-- V295__mbr_preference_seed.sql: 취향 점수 기준값 5개, 변경 기록 대상 1개, 배치 작업 1개', '-- tools/pdfgen/cols/seed_pref.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
     '-- 근거: 회원 C-404 B와 조건 13 (사용자 승인 2026-12-25 11:57), IM-1572 A (12:13), C-407 A. 기준값의 숫자는 제안이다', '', 'SET NAMES utf8mb4;', '', *ls, '',
     '-- "처음부터 다시"를 누른 이력을 데이터 변경 로그에 남긴다 (C-407 A 조건). 켬과 거둠은 동의 기록에 남는다',
     'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES',
     row(106080, 1601, 'DATA_CHANGE_TARGET', 'DCT_0190', '회원 개인 설정 · 취향 점수 초기화 일시', 'Preference Reset At', '회원이 처음부터 다시를 누를 때마다 (C-407 A)', 1900, 'N', 'MBR_MEMBER_SETTING', 'PREFERENCE_RESET_AT', 'VALUE', '3차', None) + ';', '',
     '-- 개인화를 켠 회원만 밤마다 다시 계산한다', 'INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES',
     row(121, j[0], j[1], f'{j[1]} ({j[-1]})', j[2], j[3], 'Y', j[6], j[7], j[4], j[5], j[8], j[9], 'N') + ';', '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
