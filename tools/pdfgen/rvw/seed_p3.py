"""V92 상품평 기준 행. 값은 단일 출처(rvw/data.py·phase3.py, bat/data.py, sys/data.py)에서 읽는다. 17번 세션
사용: python3 tools/pdfgen/rvw/seed_p3.py db/migration/V92__prm_review_seed.sql"""
import json, os, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); sys.path.insert(0, os.path.join(R, 'ddl'))
import codes as C
import importlib.util
def load(d):
    s = importlib.util.spec_from_file_location('seed_' + d, os.path.join(R, d, 'data.py')); m = importlib.util.module_from_spec(s)
    sys.path.insert(0, os.path.join(R, d)); s.loader.exec_module(m); sys.path.pop(0); return m
W = tempfile.mkdtemp(); C.generators(W)
def ids(n):
    for d, _s, fs in os.walk(W):
        if n in fs: return json.load(open(os.path.join(d, n), encoding='utf-8'))['groups']
D = load('rvw')
RV, SY = ids('code_ids_rvw.json'), ids('code_ids_sys.json')
V = 'FLYWAY:V92'; q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
CC = 'INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
GC = ('INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, '
      'ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n')
# 허용 최소·최대. 임시조치 기간의 30은 법정 상한(정보통신망법 44조의2 4항), 나머지 범위는 제안값이다
RANGE = {'REVIEW_WRITE_PERIOD': (1, 365), 'REVIEW_MIN_BODY_LENGTH': (1, 100), 'REVIEW_MEDIA_MAX_CNT': (1, 10), 'REVIEW_MEDIA_MAX_SIZE': (1, 20), 'REVIEW_REPORT_HIDE_CNT': (2, 100),
         'REVIEW_AGGREGATE_INTERVAL': (1, 60), 'REVIEW_DELETED_CONTENT_RETENTION': (1, 90), 'REVIEW_TEMP_MEASURE_PERIOD': (1, 30), 'REVIEW_TEMP_MEASURE_ALERT_DAYS': (1, 29),
         'REVIEW_HIDDEN_MEDIA_RETENTION': (1, 365), 'REVIEW_OBJECTION_PERIOD': (1, 365), 'REVIEW_REJECTED_MEDIA_RETENTION': (1, 90), 'REVIEW_ADMIN_DELETED_MEDIA_RETENTION': (1, 90), 'REVIEW_REMOVED_MEDIA_HOLD_PERIOD': (1, 30),
         'REVIEW_FALSE_REPORT_LIMIT': (2, 20), 'REVIEW_FALSE_REPORT_PERIOD': (1, 36), 'REVIEW_HELPFUL_GUARD_YN': ('', ''), 'REVIEW_HELPFUL_BURST_MEMBER_CNT': (5, 1000), 'REVIEW_HELPFUL_BURST_MINUTES': (10, 1440), 'REVIEW_VIDEO_MAX_CNT': (0, 5), 'REVIEW_TEMP_MEASURE_FIRST_ALERT_DAYS': (1, 29), 'REVIEW_TEMP_MEASURE_ESCALATION_DAYS': (1, 29), 'REVIEW_HELPFUL_NEW_MEMBER_DAYS': (1, 90),
         'REVIEW_HELPFUL_NEW_MEMBER_RATE': (1, 99), 'REVIEW_HELPFUL_DAILY_LIMIT': (10, 10000), 'REVIEW_HELPFUL_TOGGLE_LIMIT': (2, 1000)}
EDIT_N = {'REVIEW_DELETED_CONTENT_RETENTION', 'REVIEW_HIDDEN_MEDIA_RETENTION', 'REVIEW_OBJECTION_PERIOD', 'REVIEW_REJECTED_MEDIA_RETENTION', 'REVIEW_ADMIN_DELETED_MEDIA_RETENTION', 'REVIEW_REMOVED_MEDIA_HOLD_PERIOD', 'REVIEW_AGGREGATE_INTERVAL'}  # 지우는 기간은 Flyway로만 (IM-571 B), 주기는 DB 이벤트에 적혀 있어 화면에서 바꿔도 달라지지 않는다
P = D.POLICY; assert all(r[3] != '' for r in P); assert {r[0] for r in P} == set(RANGE)
G = RV['REVIEW_POLICY']; o = [f'-- V92__prm_review_seed.sql: 상품평 정책값 {len(P)}개, 세부 평가 항목 4개, 상태 이력 대상, 메뉴·권한 3개, 배치 작업 5개, 알림 문구 5개',
 '-- tools/pdfgen/rvw/seed_p3.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: PM-415 A·PM-422 A·PM-428 A·PM-434 A~PM-436 A(정책값), IM-1353 A(세부 평가), PM-121 A·SY-57 A(상태 이력), AD-56 A(권한), PM-131 A·PM-409 A·BT-46 A·BT-47 A(작업). 사용자 승인 2026-12-25.',
 '-- 넣지 않은 것: 권리침해의 저절로 공개·삭제(PM-432 보류), 판매자 답글의 변경 기록 대상(답글을 열 때).', '', 'SET NAMES utf8mb4;', '',
 '-- REVIEW_POLICY 정책값', GC + row(G['gid'], 'REVIEW_POLICY', '리뷰 정책 기준값', 'Review Policy Threshold', 'PRM', '정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT', '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)') + ';',
 CC + ',\n'.join(row(G['codes'][c], G['gid'], 'REVIEW_POLICY', c, ko, en, f'{d} ({b}).', n * 10, 'N' if c in EDIT_N else 'Y', v, u, 'YN' if c.endswith('_YN') else 'INTEGER', str(RANGE[c][0]), str(RANGE[c][1])) for n, (c, ko, en, v, u, b, d) in enumerate(P, 1)) + ';', '']
E_ = RV['REVIEW_DETAIL_RATING_ITEM']; x = D.EXTRA_GROUPS[0]; assert x[0] == 'REVIEW_DETAIL_RATING_ITEM'
CLOTH = 'OUTER,TOP,BOTTOM,ONEPIECE,JUMPSUIT'
o += ['-- REVIEW_DETAIL_RATING_ITEM 세부 평가 항목 (IM-1353 A). ATTR1 = 묻는 관리 분류 대분류, ATTR2 = 고를 수 있는 값', GC + row(E_['gid'], x[0], x[1], x[2], 'PRM', '관리 분류 대분류', 'TEXT', '값 목록', 'TEXT', None, None, None, None, None, None, None, None, '리뷰 DETAIL_RATING_JSON의 항목. 값이 목록에 있는지, 그 상품에 묻는 항목인지는 서버가 검사한다 (PM-114 A, IM-1353 A)') + ';',
 CC + ',\n'.join(row(E_['codes'][c], E_['gid'], x[0], c, ko, en, f'값: {vs} (IM-1353 A)', n * 10, 'N', a, vs, None, None, None) for n, (c, ko, en, a, vs) in enumerate((('THICKNESS', '두께', 'Thickness', CLOTH, 'THIN,MEDIUM,THICK'), ('STRETCH', '신축성', 'Stretch', CLOTH, 'NONE,SLIGHT,YES'),
   ('SHEERNESS', '비침', 'Sheerness', CLOTH, 'NONE,SLIGHT,HIGH'), ('WEIGHT_FEEL', '무게감', 'Weight Feel', 'OUTER', 'LIGHT,MEDIUM,HEAVY')), 1)) + ';', '']
S = SY['STATUS_HIST_TARGET']
o += ['-- STATUS_HIST_TARGET 상태 이력 대상', CC + row(S['codes']['PRM_REVIEW'], S['gid'], 'STATUS_HIST_TARGET', 'PRM_REVIEW', '리뷰', 'Review', '리뷰 상태 REVIEW_STATUS_CD (리뷰 PM-121 A). 보관: 원래 행과 같이, 주문 10년 삭제의 리뷰 단계가 함께 지운다 (SY-57 A)', 120, 'Y', None, None, None, None, None) + ';', '']
PID = {'READ': 110, 'WRITE': 111, 'APPROVE': 112}  # 3차 자리 110~139, 작업 행은 80~99 (2번이 나눔)
ROLE = [(1, ('READ', 'WRITE', 'APPROVE'), '최고 관리자'), (3, ('READ',), 'MD'), (7, ('READ', 'WRITE'), '고객 응대'), (8, ('READ', 'APPROVE'), '개인정보 보호 담당')]
o += ['-- 메뉴와 권한 (AD-56 A): 숨기기·신고 처리 = WRITE, 이의 심사·삭제 확정 = APPROVE', 'INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
  + ',\n'.join(row(i, 'PRM_REVIEW', a, '상품평 관리', 270, 'Y', 'N') for a, i in PID.items()) + ';',
 '-- 역할: ' + ' / '.join(f'{r} {n} {"·".join(a)}' for r, a, n in ROLE),
 'INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n' + ',\n'.join(row(r, PID[a]) for r, aa, _n in ROLE for a in aa) + ';', '']
B = load('bat'); J = [j for j in B.JOBS if j[0].startswith('PRM_REVIEW_')]; assert len(J) == 5
o += ['-- 배치 작업', 'INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
  + ',\n'.join(row(80 + k, j[0], j[1], f'{j[1]} ({j[-1]})', j[2], j[3], 'Y', j[6], j[7], j[4], j[5], j[8], j[9], 'Y' if j[0] in B.PII_PURGE_JOBS else 'N') for k, j in enumerate(J)) + ';', '']
# 알림 문구. 변수는 서버(18번)가 정한 이름이다. 업체 코드는 1차 시드와 같은 예시이고 카카오 검수는 [확인 필요: 알림 업체 계약]
OBJ = '[예시몰] #{상품명} 상품평의 이의제기 결과: #{처리결과}. 사유: #{처리사유}'
ACT = '[예시몰] #{상품명} 상품평이 권리침해 신고로 #{종료일}까지 임시로 가려졌습니다. 이의가 있으면 그 전에 내 상품평에서 다시 게시를 요청할 수 있습니다.'
TT = [('PRM_REVIEW_OBJECTION_RESULT', 'ALIMTALK', 'review_objection_result_v1', None, OBJ), ('PRM_REVIEW_OBJECTION_RESULT', 'LMS', 'lms_review_objection_result_v1', '[예시몰] 이의제기 결과 안내', OBJ),
      ('PRM_REVIEW_RIGHTS_ACTION', 'ALIMTALK', 'review_rights_action_v1', None, ACT), ('PRM_REVIEW_RIGHTS_ACTION', 'LMS', 'lms_review_rights_action_v1', '[예시몰] 상품평 임시조치 안내', ACT),
      ('PRM_REVIEW_TEMP_MEASURE_EXPIRING', 'EMAIL', None, '[상품평] 판단을 기다리는 임시조치 #{대상건수}건', '<p>기한이 다가오거나 지난 권리침해 임시조치가 #{대상건수}건 있습니다. 가장 이른 종료일은 #{가장이른종료일}입니다. 저절로 공개되거나 지워지지 않으니 상품평 관리에서 판단해 주세요.</p>')]
o += ['-- 알림 문구 (NT-45 A, NT-46 A, PM-126 A, PM-143 A, PM-432 보류의 경보)', 'INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
  + ',\n'.join(row(110 + k, t, c, 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5 if v else None, v, ti, b) for k, (t, c, v, ti, b) in enumerate(TT)) + ';', '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
