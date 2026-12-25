"""V280 고객센터 신청인·법정 요구·답변 문구·법정 문서의 기준 행. 값은 cs/phase3b.py, 약관과 처리방침의 글은 고객 앱 config/legal.ts에서 읽는다. 9번 세션
사용: python3 tools/pdfgen/cs/seed_p3b.py db/migration/V280__clm_applicant_legal_document_seed.sql   (node 22 이상)
**legal.ts가 바뀌면 이 파일을 다시 만든다.** 첫 행은 문을 여는 날 고객에게 보이던 글과 같아야 한다."""
import importlib.util, json, os, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
def load(d):
    s = importlib.util.spec_from_file_location('seed_' + d, os.path.join(R, d, 'data.py')); m = importlib.util.module_from_spec(s)
    sys.path.insert(0, os.path.join(R, d)); s.loader.exec_module(m); sys.path.pop(0); return m
W = tempfile.mkdtemp(); C.generators(W)
def ids(n):
    for d, _s, fs in os.walk(W):
        if n in fs: return json.load(open(os.path.join(d, n), encoding='utf-8'))['groups']
D, DS = load('cs'), load('dsp'); G, GD = ids('code_ids_cs.json')['INQUIRY_POLICY'], ids('code_ids_dsp.json')['DISPLAY_POLICY']
V = 'FLYWAY:V280'; q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace(chr(92), chr(92) * 2).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
CC = 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
# 최소·최대: 확정표 6장. 개인정보 요구 10일은 법정 상한이라 늘릴 수 없다
RANGE = {'PRIVACY_REQUEST_LEGAL_DAYS': (1, 10), 'GUEST_VERIFICATION_VALID_PERIOD': (1, 10), 'GUEST_VERIFICATION_ATTEMPT_LIMIT': (3, 10), 'GUEST_LOOKUP_LOCK_PERIOD': (5, 1440), 'GUEST_ACCESS_VALID_PERIOD': (5, 120), 'GUEST_INQUIRY_DAILY_LIMIT': (1, 50)}
P = [r for r in D.POLICY if r[0] in RANGE]; assert len(P) == len(RANGE) and all(r[3] for r in P)
N = next(r for r in DS.POLICY if r[0] == 'NEW_MEMBER_DAYS')
o = ['-- V280__clm_applicant_legal_document_seed.sql: 비회원 문의와 개인정보 요구의 정책값 6개, 신규 회원 기준 1개, 문의 유형 2개를 엶, 메뉴 2개와 권한 7개, 알림 문구 8개, 첫 약관과 처리방침',
 '-- tools/pdfgen/cs/seed_p3b.py가 만든다. 손으로 고치지 않는다.',
 '-- 근거: CL-221 A, CL-222 A, CL-204 A, CL-206 A (사용자 승인 2026-12-25 11:33), 정책값 5개 (12:08).', '', 'SET NAMES utf8mb4;', '',
 '-- 정책값', CC + ',\n'.join([row(G['codes'][c], G['gid'], 'INQUIRY_POLICY', c, ko, en, f'{d} ({b}).', 60 + n * 10, 'Y', v, u, 'INTEGER', str(RANGE[c][0]), str(RANGE[c][1])) for n, (c, ko, en, v, u, b, d) in enumerate(P, 1)]
  + [row(GD['codes'][N[0]], GD['gid'], 'DISPLAY_POLICY', N[0], N[1], N[2], f'{N[6]} ({N[5]}).', 20, 'Y', N[3], N[4], 'INTEGER', '1', '365')]) + ';', '',
 '-- 개인정보 요구와 권리침해 요청을 고객 화면에 보인다 (CL-222 A)',
 "UPDATE SYS_CODE SET ATTR4_VAL = 'Y', CODE_DESC = '중분류. 법정 요구 행을 함께 만든다 (CL-222 A)', UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = '" + V + "', UPDATED_AT = NOW(6) WHERE CODE_GROUP_CD = 'INQUIRY_TYPE' AND CODE_CD IN ('PRIVACY_REQUEST', 'RIGHTS_INFRINGEMENT');",
 "UPDATE SYS_CODE SET ATTR4_VAL = 'Y', UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = '" + V + "', UPDATED_AT = NOW(6) WHERE CODE_GROUP_CD = 'INQUIRY_TYPE' AND CODE_CD = 'PRIVACY_RIGHTS';", '']
PM = [(181, 'CLM_INQUIRY', 'APPROVE', '1:1 문의', 280), (182, 'CLM_INQUIRY', 'PII_UNMASK', '1:1 문의', 280), (183, 'CLM_ANSWER_TEMPLATE', 'READ', '답변 문구', 310), (184, 'CLM_ANSWER_TEMPLATE', 'WRITE', '답변 문구', 310),
      (185, 'CLM_ANSWER_TEMPLATE', 'APPROVE', '답변 문구', 310), (186, 'CLM_POLICY_DOCUMENT', 'READ', '약관·처리방침', 320), (187, 'CLM_POLICY_DOCUMENT', 'WRITE', '약관·처리방침', 320), (188, 'CLM_POLICY_DOCUMENT', 'APPROVE', '약관·처리방침', 320)]
o[0] = o[0].replace('권한 7개', '권한 8개')
RG = [(1, [p[0] for p in PM]), (7, [182, 183, 184]), (8, [113, 114, 181, 182, 186, 187])]   # 113·114는 V97의 문의 조회·쓰기
o += ['-- 메뉴와 권한. 문의 APPROVE = 법정 요구의 결과를 정함(상담원 혼자 전화로 승인하지 못하게 나눔, CL-222 A 조건). 문구와 약관의 APPROVE는 쓴 사람이 아닌 관리자',
 'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(i, m, a, n, s, 'Y', 'N') for i, m, a, n, s in PM) + ';',
 '-- 역할: 1 최고 관리자 / 7 고객 응대 / 8 개인정보 보호 담당',
 'INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(r, p) for r, ps in RG for p in ps) + ';', '']
ANS = '[예시몰] 문의하신 내용에 답변이 등록되었습니다. 문의 번호: #{문의번호}. 회원은 내 계정에서, 비회원은 비회원 문의 조회에서 문의 번호와 휴대폰 번호로 확인해 주세요.'
PRV = '[예시몰] 요청하신 개인정보 #{요구종류}의 처리 결과를 알려 드립니다. 문의 번호: #{문의번호}. 결과: #{처리결과}. #{사유}이의가 있으시면 같은 문의에서 이의를 제기하실 수 있습니다. 문의처: #{문의처}'
RGT = '[예시몰] 권리침해 요청의 처리 결과를 알려 드립니다. 문의 번호: #{문의번호}. 결과: #{처리결과}. #{사유}문의처: #{문의처}'
H = lambda s: '<p>' + s.replace('. ', '.</p><p>') + '</p>'
TT = [('CLM_INQUIRY_ANSWERED', 'LMS', 2, 'lms_inquiry_answered_v2', '[예시몰] 문의 답변 안내', ANS), ('CLM_INQUIRY_ANSWERED', 'EMAIL', 1, None, '[예시몰] 문의 답변 안내', H(ANS)),
      ('CLM_PRIVACY_REQUEST_RESULT', 'ALIMTALK', 1, 'privacy_result_v1', None, PRV), ('CLM_PRIVACY_REQUEST_RESULT', 'LMS', 1, 'lms_privacy_result_v1', '[예시몰] 개인정보 요구 처리 결과', PRV), ('CLM_PRIVACY_REQUEST_RESULT', 'EMAIL', 1, None, '[예시몰] 개인정보 요구 처리 결과', H(PRV)),
      ('CLM_RIGHTS_ACTION_NOTICE', 'LMS', 1, 'lms_rights_action_v1', '[예시몰] 권리침해 요청 처리 결과', RGT), ('CLM_RIGHTS_ACTION_NOTICE', 'EMAIL', 1, None, '[예시몰] 권리침해 요청 처리 결과', H(RGT))]
o[0] = o[0].replace('알림 문구 8개', f'알림 문구 {len(TT)}개')
T0 = '2026-12-25 12:00:00'
o += ['-- 알림 문구. 답변의 내용은 넣지 않는다. 답변 문자는 비회원도 읽을 수 있게 버전 2로 바꾼다(버전 1은 끝냄). 실제 발송은 별도 승인 전까지 하지 않는다',
 "UPDATE SYS_NOTIFICATION_TEMPLATE SET USE_END_AT = '" + T0 + "', UPDATED_BY_TYPE_CD = 'SYSTEM', UPDATED_BY = '" + V + "', UPDATED_AT = NOW(6) WHERE NOTIFICATION_TYPE_CD = 'CLM_INQUIRY_ANSWERED' AND NOTIFICATION_CHANNEL_CD = 'LMS' AND TEMPLATE_VER = 1;",
 'INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
  + ',\n'.join(row(181 + k, t, c, v, 'APPROVED', T0, T0, 5 if vc else None, vc, ti, b) for k, (t, c, v, vc, ti, b) in enumerate(TT)) + ';', '']
L = json.loads(subprocess.run(['node', '--experimental-strip-types', os.path.join(HERE, 'legal_html.mjs')], capture_output=True, text=True, check=True).stdout)
assert L['dates'] == {'terms': '2026-12-01', 'privacy': '2026-12-01'}, '시행일이 바뀌었다. CK_CLM_POLICY_DOCUMENT_REVIEW의 첫 버전 날짜도 함께 고친다'
o += ['-- 첫 약관과 처리방침 (CL-206 A). 고객 앱의 정적 쪽에 있던 글을 옮긴 것이라 작성·검수 관리자가 없다. 공지 일수 0은 "공지가 필요 없었다"가 아니라 "기록이 없다"는 뜻으로 변경 요지에 적는다',
 "INSERT INTO CLM_POLICY_DOCUMENT (DOCUMENT_KIND_CD, DOCUMENT_VER, DOCUMENT_BODY_CN, DOCUMENT_BODY_HASH, CHANGE_SUMMARY_DESC, REVIEW_STATUS_CD, REVIEWED_AT, PUBLISHED_AT, REQUIRED_NOTICE_DAY_CNT, EFFECTIVE_AT, ROW_VER, CREATED_BY_TYPE_CD, CREATED_BY)",
 "SELECT k, '2026-12-01', b, UNHEX(SHA2(b, 256)), '고객 앱에 있던 첫 버전을 옮김. 그때의 공지 기록은 없음', 'APPROVED', '2026-12-01', '2026-12-01', 0, '2026-12-01', 0, 'SYSTEM', '" + V + "' FROM (",
 "  SELECT 'TERMS_OF_SERVICE' AS k, " + q(L['terms']) + " AS b", "  UNION ALL SELECT 'PRIVACY_POLICY', " + q(L['privacy']) + ") d;", '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
