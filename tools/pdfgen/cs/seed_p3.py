"""V97 고객센터 기준 행. 값은 단일 출처(cs/phase3.py, bat/data.py, sys/data.py)에서 읽는다. 9번 세션
사용: python3 tools/pdfgen/cs/seed_p3.py db/migration/V97__clm_inquiry_seed.sql"""
import json, os, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
import importlib.util
def load(d):
    s = importlib.util.spec_from_file_location('seed_' + d, os.path.join(R, d, 'data.py')); m = importlib.util.module_from_spec(s)
    sys.path.insert(0, os.path.join(R, d)); s.loader.exec_module(m); sys.path.pop(0); return m
W = tempfile.mkdtemp(); GEN = C.generators(W)
def ids(n):
    for d, _s, fs in os.walk(W):
        if n in fs: return json.load(open(os.path.join(d, n), encoding='utf-8'))['groups']
D = load('cs'); CS, SY = ids('code_ids_cs.json'), ids('code_ids_sys.json')
V = 'FLYWAY:V97'; q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
CC = 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
GC = ('INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, '
      'ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n')
# 허용 최소·최대는 제안값. 첨부 한도의 위쪽은 확정값(5장, 10MB)과 같게 두어 화면에서 더 늘리지 못하게 한다 (고객-임시 A 조건 11)
RANGE = {'INQUIRY_REOPEN_PERIOD': (1, 90), 'INQUIRY_NO_RESPONSE_CLOSE_PERIOD': (1, 90), 'INQUIRY_DEADLINE_ALERT_HOURS': (1, 48), 'INQUIRY_ATTACHMENT_MAX_CNT': (0, 5), 'INQUIRY_ATTACHMENT_MAX_SIZE': (1, 10), 'PRODUCT_QNA_DAILY_LIMIT': (1, 100)}
P = [r for r in D.POLICY if r[0] in RANGE]; assert all(r[3] != '' for r in P); assert {r[0] for r in P} == set(RANGE)
G = CS['INQUIRY_POLICY']; T_ = CS['INQUIRY_TYPE']; x = D.EXTRA_GROUPS[0]
o = [f'-- V97__clm_inquiry_seed.sql: 고객센터 정책값 {len(P)}개, 문의 유형 {len(D.INQUIRY_TYPES)}개, 상태 이력·데이터 변경 대상, 메뉴 3개와 권한 6개, 배치 작업 3개, 알림 문구 3개',
 '-- tools/pdfgen/cs/seed_p3.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: CL-211 A·고객-임시 A(정책값, 문의 유형), CL-60 A·CL-61 A(이력), CL-62 A·CL-64 A·CL-80 A(작업), CL-65 A(알림), CL-209 A(여는 범위). 사용자 승인 2026-12-25 08:26.',
 '-- 넣지 않은 것: 만족도, 민감 증빙 보관, 개인정보 요구 기한, 비회원 신청인 가림 해제 권한. 그 기능을 여는 때 넣는다.', '', 'SET NAMES utf8mb4;', '',
 '-- INQUIRY_POLICY 정책값', GC + row(G['gid'], 'INQUIRY_POLICY', '문의 정책 기준값', 'Inquiry Policy Threshold', 'CLM', '정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT', '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)') + ';',
 CC + ',\n'.join(row(G['codes'][c], G['gid'], 'INQUIRY_POLICY', c, ko, en, f'{d} ({b}).', n * 10, 'Y', v, u, 'INTEGER', str(RANGE[c][0]), str(RANGE[c][1])) for n, (c, ko, en, v, u, b, d) in enumerate(P, 1)) + ';', '',
 '-- INQUIRY_TYPE 문의 유형. 답변 목표 영업일은 내부 목표이고 관리자 화면에서 바꾼다 (CL-211 A)',
 GC + row(T_['gid'], 'INQUIRY_TYPE', x[1], x[2], 'CLM', '상위 대분류', 'TEXT', '답변 목표 영업일', 'INTEGER', None, '담당 팀 (역할 코드)', 'TEXT', None, '고객 화면 노출', 'YN', None, None, '문의 INQUIRY_TYPE_CD(중분류)와 FAQ INQUIRY_TYPE_GROUP_CD(대분류) (CL-75 A, CL-211 A)') + ';',
 CC + ',\n'.join(row(T_['codes'][c], T_['gid'], 'INQUIRY_TYPE', c, ko, en, f'{d} (CL-211 A)', n * 10, 'Y', p, str(dd) if dd not in ('', None) else None, r, v, None) for n, (c, ko, en, p, dd, r, v, d) in enumerate(D.INQUIRY_TYPES, 1)) + ';', '']
S = SY['STATUS_HIST_TARGET']
o += ['-- STATUS_HIST_TARGET 상태 이력 대상', CC + row(S['codes']['CLM_INQUIRY'], S['gid'], 'STATUS_HIST_TARGET', 'CLM_INQUIRY', '1:1 문의', 'One-to-One Inquiry', '문의 상태 INQUIRY_STATUS_CD (고객센터 CL-60 A). 보관: 원래 행과 같이, 문의 파기(종료 + 3년) 때 함께 지움 (SY-57 A)', 130, 'Y', None, None, None, None, None) + ';', '']
DT = SY['DATA_CHANGE_TARGET']; M = load('sys')
hit = [(n, t) for n, t in enumerate(M.DATA_CHANGE_TARGET, 1) if t[0] == 'CLM_INQUIRY']; assert len(hit) == 1
o += ['-- DATA_CHANGE_TARGET 데이터 변경 대상', CC + ',\n'.join(row(DT['codes'][f'DCT_{n:04d}'], DT['gid'], 'DATA_CHANGE_TARGET', f'DCT_{n:04d}', t[2], t[3], t[5], n * 10, 'N', t[0], t[1], t[4], '3차', None) for n, t in hit) + ';', '']
MENU = [('CLM_INQUIRY', '1:1 문의', 280, 113), ('CLM_PRODUCT_QNA', '상품 Q&A', 290, 115), ('CLM_FAQ', 'FAQ 관리', 300, 117)]
PID = {(m, a): i + k for m, _n, _s, i in MENU for k, a in enumerate(('READ', 'WRITE'))}
ROLE = [(1, list(PID), '최고 관리자'), (7, list(PID), '고객 응대')]
o += ['-- 메뉴와 권한. 답변·배정·종료·숨기기 = WRITE', 'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
  + ',\n'.join(row(PID[m, a], m, a, n, s, 'Y', 'N') for m, n, s, _i in MENU for a in ('READ', 'WRITE')) + ';',
 '-- 역할: ' + ' / '.join(f'{r} {n}' for r, _a, n in ROLE),
 'INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(r, PID[k]) for r, ks, _n in ROLE for k in ks) + ';', '']
B = load('bat'); J = [j for j in B.JOBS if j[0].startswith('CLM_INQUIRY_')]; assert len(J) == 3
o += ['-- 배치 작업 (모두 앱 배치: 파일을 지우고 알림을 요청해야 해서)', 'INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
  + ',\n'.join(row(85 + k, j[0], j[1], f'{j[1]} ({j[-1]})', j[2], j[3], 'Y', j[6], j[7], j[4], j[5], j[8], j[9], 'Y' if j[0] in B.PII_PURGE_JOBS else 'N') for k, j in enumerate(J)) + ';', '']
# 알림 문구. 답변 내용은 넣지 않는다(잠금 화면과 가족에게 보일 수 있음). 업체 코드는 1차 시드와 같은 예시이고 카카오 검수는 [확인 필요: 알림 업체 계약]
ANS = '[예시몰] 문의하신 내용에 답변이 등록되었습니다. 문의 번호: #{문의번호}. 내 계정의 문의 내역에서 확인해 주세요.'
TT = [('CLM_INQUIRY_ANSWERED', 'ALIMTALK', 'inquiry_answered_v1', None, ANS), ('CLM_INQUIRY_ANSWERED', 'LMS', 'lms_inquiry_answered_v1', '[예시몰] 문의 답변 안내', ANS),
      ('CLM_INQUIRY_DEADLINE_ALERT', 'EMAIL', None, '[고객센터] 답변 목표가 다가온 문의 #{임박건수}건, 지난 문의 #{경과건수}건', '<p>답변 목표가 다가온 문의가 #{임박건수}건, 지난 문의가 #{경과건수}건 있습니다. 가장 이른 목표 시각은 #{가장이른목표시각}입니다. 1:1 문의 화면에서 확인해 주세요.</p>')]
o += ['-- 알림 문구 (CL-65 A, NT-47 A)', 'INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
  + ',\n'.join(row(115 + k, t, c, 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5 if v else None, v, ti, b) for k, (t, c, v, ti, b) in enumerate(TT)) + ';', '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
