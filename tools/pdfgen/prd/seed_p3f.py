"""V298 기능성 표시의 기준 행: 알림 일수와 기한 작업. 값은 prd/phase3f.py와 bat/data.py에서 읽는다. 9번 세션
사용: python3 tools/pdfgen/prd/seed_p3f.py db/migration/V298__prd_fabric_claim_seed.sql"""
import importlib.util, json, os, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
def load(d):
    s = importlib.util.spec_from_file_location('seedp_' + d, os.path.join(R, d, 'data.py')); m = importlib.util.module_from_spec(s)
    sys.path.insert(0, os.path.join(R, d)); s.loader.exec_module(m); sys.path.pop(0); return m
W = tempfile.mkdtemp(); C.generators(W)
gid = next(json.load(open(os.path.join(d, 'code_ids_prd.json'), encoding='utf-8'))['groups'] for d, _s, f in os.walk(W) if 'code_ids_prd.json' in f)['PRODUCT_POLICY']['gid']
V = 'FLYWAY:V298'; q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
p = load('prd').P3_POLICY; j = next(x for x in load('bat').JOBS if x[0] == 'PRD_FUNCTIONAL_CLAIM_EXPIRE')
o = ['-- V298__prd_fabric_claim_seed.sql: 정책값 1개, 상태 이력 대상 1개, 배치 작업 1개', '-- tools/pdfgen/prd/seed_p3f.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: PC-401 A와 조건 (사용자 승인 2026-12-25 11:33). 권한은 있는 것을 쓴다: 원단은 상품 마스터(PRD_MASTER), 상품의 소재와 기능성 표시는 상품 등록·심사(PRD_STYLE)', '', 'SET NAMES utf8mb4;', '',
 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES',
 row(p[0], gid, 'PRODUCT_POLICY', p[1], p[2], p[3], p[4], p[5], 'Y', p[6], p[7], 'INTEGER', p[8], p[9]) + ',',
 row(106077, 1581, 'STATUS_HIST_TARGET', 'PRD_STYLE_FUNCTIONAL_CLAIM', '기능성 표시', 'Functional Claim', '상태 FUNCTIONAL_CLAIM_STATUS_CD (PC-401 A). 원래 행과 같이 둔다', 510, 'Y', None, None, None, None, None) + ';', '',
 '-- 매일 00:15: 어제까지였던 성적서의 표시를 내리고 상품의 표시 이력을 닫는다. 곧 끝날 것은 담당에게 알린다',
 'INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES',
 row(122, j[0], j[1], f'{j[1]} ({j[12]})', j[2], 'APPLICATION', 'Y', j[6], j[7], j[4], j[5], j[8], j[9], 'N') + ';', '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
