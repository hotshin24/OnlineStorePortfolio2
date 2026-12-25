"""V101 찜·상품 알림 기준 행. 값은 단일 출처(공통코드 정책값, bat/data.py)에서 읽는다. 9번 세션
사용: python3 tools/pdfgen/cols/seed_p3.py db/migration/V101__mbr_product_notification_seed.sql"""
import importlib.util, os, subprocess, sys
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); V = 'FLYWAY:V101'
def pol(g, *k): return subprocess.run([sys.executable, os.path.join(R, 'ddl', 'next', 'policy_check.py'), '--sql', 'V101', g, *k], check=True, capture_output=True, text=True).stdout.strip().replace(' ().', '').replace('. 재입고 알림은 후속 차수 (5-5 B, CM-51 A)', '')
# 허용 최소·최대는 제안값. 공용 표 util/policy_range.py에 적으면 이미 합친 V66에 끼어들므로 여기에 둔다
RANGE = {'RESTOCK_REQUEST_VALID_PERIOD': (1, 365), 'RESTOCK_REQUEST_MAX_COUNT': (1, 500), 'RESTOCK_SEND_MULTIPLIER': (1, 20)}
def rng(sql):
    ls = sql.split('\n')
    for k, (a, b) in RANGE.items():
        n = [i for i, x in enumerate(ls) if f"'{k}'" in x]; assert len(n) == 1 and "'INTEGER', NULL, NULL, " in ls[n[0]], k
        ls[n[0]] = ls[n[0]].replace("'INTEGER', NULL, NULL, ", f"'INTEGER', '{a}', '{b}', ")
    return '\n'.join(ls)
s = importlib.util.spec_from_file_location('bat', os.path.join(R, 'bat', 'data.py')); sys.path.insert(0, os.path.join(R, 'bat')); B = importlib.util.module_from_spec(s); s.loader.exec_module(B)
q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
J = [j for j in B.JOBS if j[0].startswith('MBR_PRODUCT_NOTIFICATION_')]; assert len(J) == 2
# 재고 상태만 알리고 구매를 권하는 말은 쓰지 않는다 (사용자 2026-12-25). 광고성인지의 경계는 [확인 필요: 법무]
RS = '[예시몰] 재입고 알림을 신청하신 #{상품명} #{옵션명}이(가) 다시 들어왔습니다. 신청은 내 계정에서 취소할 수 있습니다.'
LA = '[예시몰] 신청하신 #{상품명} #{컬러명}의 판매가 시작되었습니다. 내 계정에서 신청을 취소할 수 있습니다.'
o = ['-- V101__mbr_product_notification_seed.sql: 재입고 알림 정책값 4개, 배치 작업 2개, 알림 문구 2개', '-- tools/pdfgen/cols/seed_p3.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
     '-- 근거: 회원 C-402 A(사용자 승인 2026-12-25 08:26), 상품 R-1 B, R-3 B~R-5 B, 재고 5-5 B, 회원 C-249 A.',
     '-- 입고 기준 수량 STOCK_POLICY.RESTOCK_NOTIFY_MIN_QTY(3개)는 1차 시드에 이미 있다.',
     '-- 넣지 않은 것: 앱 푸시 문구와 가격 인하 알림(앱을 낼 때), 종류별 수신 설정(회원 개인 설정을 열 때).', '', 'SET NAMES utf8mb4;', '',
     '-- 정책값', rng(pol('MEMBER_POLICY', 'RESTOCK_SENT_RETENTION', 'RESTOCK_REQUEST_VALID_PERIOD', 'RESTOCK_REQUEST_MAX_COUNT', 'RESTOCK_SEND_MULTIPLIER')), '',
     '-- 배치 작업', 'INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
     + ',\n'.join(row(88 + k, j[0], j[1], f'{j[1]} ({j[-1]})', j[2], j[3], 'Y', j[6], j[7], j[4], j[5], j[8], j[9], 'N') for k, j in enumerate(J)) + ';', '',
     '-- 알림 문구. 업체 코드는 1차 시드와 같은 예시이고 카카오 검수는 [확인 필요: 알림 업체 계약]', 'INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
     + ',\n'.join(row(118 + k, t, 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, v, None, b) for k, (t, v, b) in enumerate((('MBR_RESTOCK', 'restock_v1', RS), ('MBR_LAUNCH', 'launch_v1', LA)))) + ';', '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
