"""V104 기획전·공지 기준 행. 값은 단일 출처(dsp/data.py, bat/data.py)에서 읽는다. 9번 세션
사용: python3 tools/pdfgen/dsp/seed_p3.py db/migration/V104__prm_exhibition_notice_seed.sql"""
import importlib.util, json, os, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
def load(d):
    s = importlib.util.spec_from_file_location('seed_' + d, os.path.join(R, d, 'data.py')); m = importlib.util.module_from_spec(s)
    sys.path.insert(0, os.path.join(R, d)); s.loader.exec_module(m); sys.path.pop(0); return m
W = tempfile.mkdtemp(); C.generators(W)
def ids(n):
    for d, _s, fs in os.walk(W):
        if n in fs: return json.load(open(os.path.join(d, n), encoding='utf-8'))['groups']
G = ids('code_ids_dsp.json')['DISPLAY_POLICY']; S = ids('code_ids_sys.json')['STATUS_HIST_TARGET']; D, B = load('dsp'), load('bat')
V = 'FLYWAY:V104'; q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
CC = 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
p = next(r for r in D.POLICY if r[0] == 'PUBLISH_RETENTION_PERIOD')
o = ['-- V104__prm_exhibition_notice_seed.sql: 전시 정책값 1개, 상태 이력 대상 2개, 메뉴 2개와 권한 6개, 배치 작업 3개', '-- tools/pdfgen/dsp/seed_p3.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
     '-- 근거: PM-406 A(조건부, 사용자 승인 2026-12-25 08:26), PM-59 A(이력), PM-86 A(보존), PM-91 A(작업), SY-57 A.',
     '-- 넣지 않은 것: 콘텐츠 사용 기간, 미리보기 링크, 신규 회원 일수, 편입 아웃박스 정책값. 그 기능을 여는 때 넣는다. 재사용 금지 유형 EXHIBITION_NO는 1차 시드에 이미 있다.', '', 'SET NAMES utf8mb4;', '',
     '-- DISPLAY_POLICY 정책값. 삭제에 쓰는 보존 기간이라 화면에서 고칠 수 없다 (구현 IM-571 B). DB가 6개월보다 짧은 보존을 막는다',
     "INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, "
     'ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
     + row(G['gid'], 'DISPLAY_POLICY', '전시 정책 기준값', 'Display Policy Threshold', 'PRM', '정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT', '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)') + ';',
     CC + row(G['codes'][p[0]], G['gid'], 'DISPLAY_POLICY', p[0], p[1], p[2], f'{p[6]} ({p[5]}).', 10, 'N', p[3], p[4], 'INTEGER') .replace(", 'SYSTEM'", ", NULL, NULL, 'SYSTEM'") + ';', '',
     '-- STATUS_HIST_TARGET 상태 이력 대상',
     CC + ',\n'.join(row(S['codes'][t], S['gid'], 'STATUS_HIST_TARGET', t, ko, en, f'전시 상태 DISPLAY_STATUS_CD (전시 PM-59 A). 긴급 숨김과 다시 공개도 여기에 남는다 (PM-406 A). 보관: 원래 행과 같이 지운다 (SY-57 A)', n, 'Y').replace(", 'SYSTEM'", ", NULL, NULL, NULL, NULL, NULL, 'SYSTEM'")
                     for t, ko, en, n in (('PRM_EXHIBITION', '기획전', 'Exhibition', 140), ('PRM_NOTICE', '공지', 'Notice', 150))) + ';', '']
MENU = [('PRM_EXHIBITION', '기획전', 310, 119), ('PRM_NOTICE', '공지', 320, 122)]; ACT = ('READ', 'WRITE', 'APPROVE')
o += ['-- 메뉴와 권한. 작성·검수 요청·철회·긴급 숨김 = WRITE, 승인·반려 = APPROVE. 역할은 최고 관리자만 준다. 다른 역할은 관리자 화면에서 준다',
      'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
      + ',\n'.join(row(i + k, m, a, n, s, 'Y', 'N') for m, n, s, i in MENU for k, a in enumerate(ACT)) + ';',
      'INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(1, i + k) for _m, _n, _s, i in MENU for k in range(3)) + ';', '']
J = [next(j for j in B.JOBS if j[0] == c) for c in ('PRM_DISPLAY_PUBLISH', 'PRM_DISPLAY_PURGE', 'PRM_DISPLAY_DAILY_CHECK')]
o += ['-- 배치 작업', 'INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
      + ',\n'.join(row(90 + k, j[0], j[1], f'{j[1]} ({j[-1]})', j[2], j[3], 'Y', j[6], j[7], j[4], j[5], j[8], j[9], 'N') for k, j in enumerate(J)) + ';', '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
