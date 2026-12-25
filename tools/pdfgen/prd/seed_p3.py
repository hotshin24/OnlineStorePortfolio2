"""V186 사진 외부 게시 건의 기준 행: 알림 일수와 감시 작업. 값은 dsp/data.py와 bat/data.py에서 읽는다. 9번 세션
사용: python3 tools/pdfgen/prd/seed_p3.py db/migration/V186__prd_media_usage_relation_seed.sql"""
import importlib.util, json, os, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
def load(d):
    s = importlib.util.spec_from_file_location('seedp_' + d, os.path.join(R, d, 'data.py')); m = importlib.util.module_from_spec(s)
    sys.path.insert(0, os.path.join(R, d)); s.loader.exec_module(m); sys.path.pop(0); return m
W = tempfile.mkdtemp(); C.generators(W)
G = next(json.load(open(os.path.join(d, 'code_ids_dsp.json'), encoding='utf-8'))['groups'] for d, _s, f in os.walk(W) if 'code_ids_dsp.json' in f)['DISPLAY_POLICY']
V = 'FLYWAY:V186'; q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
r = next(x for x in load('dsp').POLICY if x[0] == 'USAGE_EXPIRY_NOTICE_DAYS'); j = next(x for x in load('bat').JOBS if x[0] == 'PRM_DISPLAY_USAGE_EXPIRE'); assert j[4] == '매일 08:30'
o = ['-- V186__prd_media_usage_relation_seed.sql: 정책값 1개, 배치 작업 1개', '-- tools/pdfgen/prd/seed_p3.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: PC-405 A (사용자 승인 2026-12-25 11:57, 30일), IM-1420 A와 조건 7 (13:03). 권한은 상품 등록·심사(PRD_STYLE)의 것을 쓴다.', '', 'SET NAMES utf8mb4;', '',
 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES',
 row(G['codes'][r[0]], G['gid'], 'DISPLAY_POLICY', r[0], r[1], r[2], f'{r[6]} ({r[5]}).', 30, 'Y', r[3], r[4], 'INTEGER', '1', '180') + ';', '',
 '-- 매일 08:30: 권리가 끝난 매거진·룩북은 종료, 끝난 게시 건은 내림 요청으로 바꾸고, 끝나기 전 것은 담당에게 알린다',
 'INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES',
 row(120, j[0], j[1], f'{j[1]} ({j[12]})', j[2], 'APPLICATION', 'Y', j[6], j[7], j[4], j[5], j[8], j[9], 'N') + ';', '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
