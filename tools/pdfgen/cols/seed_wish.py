"""V308 찜 가격 인하 알림의 기준 행: 스위치 1개(N), 배치 작업 1개, 이메일 문구 1개. 9번 세션
사용: python3 tools/pdfgen/cols/seed_wish.py db/migration/V308__mbr_wishlist_price_drop_seed.sql"""
import importlib.util, os, subprocess, sys
HERE = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(HERE); V = 'FLYWAY:V308'
P = subprocess.run([sys.executable, os.path.join(R, 'ddl', 'next', 'policy_check.py'), '--sql', 'V308', 'MEMBER_POLICY', 'WISH_PRICE_DROP_SEND_YN'], check=True, capture_output=True, text=True).stdout.strip().replace(' ().', '')
P = P.replace(", 'Y', 'N', NULL, 'INTEGER', NULL, NULL, ", ", 'N', 'N', NULL, 'YN', NULL, NULL, "); assert "'N', 'N', NULL, 'YN'" in P and '106107' in P, P   # 화면에서 켤 수 없다
s = importlib.util.spec_from_file_location('bat', os.path.join(R, 'bat', 'data.py')); sys.path.insert(0, os.path.join(R, 'bat')); B = importlib.util.module_from_spec(s); s.loader.exec_module(B)
q = lambda x: 'NULL' if x in (None, '') else str(x) if isinstance(x, int) else "'" + str(x).replace("'", "''") + "'"
row = lambda *a: '(' + ', '.join(map(q, a)) + ", 'SYSTEM', '" + V + "')"
j = next(j for j in B.JOBS if j[0] == 'MBR_WISH_PRICE_DROP_SEND')
# 제목 앞 (광고), 본문 한글·영문 수신거부 안내: 정보통신망법 50조 4항, 시행령 별표 6
BODY = ('<p>찜하신 #{상품명} #{컬러명}의 판매가가 #{찜가격}원에서 #{현재가격}원으로 바뀌었습니다. 이 가격은 #{확인시각} 기준이며 바뀔 수 있습니다.</p>'
        '<p>이 메일은 가격 알림을 켜신 상품에만 보냅니다. 찜 목록에서 상품마다 끌 수 있습니다.</p>'
        '<p>수신을 원하지 않으시면 <a href="#{수신거부링크}">수신거부</a>를 눌러 주세요. To unsubscribe, click <a href="#{수신거부링크}">unsubscribe</a>.</p>')
o = ['-- V308__mbr_wishlist_price_drop_seed.sql: 스위치 1개(N), 배치 작업 1개, 이메일 문구 1개', '-- tools/pdfgen/cols/seed_wish.py가 단일 출처에서 만든다. 손으로 고치지 않는다.',
 '-- 근거: 회원 C-406 조건부 A (사용자 승인 2026-12-25 11:57). 실제 발송은 법무 검토와 별도 승인 전까지 하지 않는다. 그래서 스위치가 N이다', '', 'SET NAMES utf8mb4;', '', P, '',
 '-- 앱이 없어 푸시로 보낼 수 없다. 이메일로 바꾼다', "UPDATE SYS_CODE SET ATTR2_VAL = 'EMAIL', CODE_DESC = REPLACE(CODE_DESC, 'APP_PUSH', 'EMAIL') WHERE CODE_ID = 102738;", '',
 'INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + row(124, j[0], j[1], f'{j[1]} ({j[-1]})', j[2], j[3], 'Y', j[6], j[7], j[4], j[5], j[8], j[9], 'N') + ';', '',
 'INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES\n'
 + row(190, 'MBR_WISH_PRICE_DROP', 'EMAIL', 1, 'APPROVED', '2026-12-25 12:00:00', '2026-12-25 12:00:00', None, None, '(광고) [예시몰] 찜하신 상품의 가격이 바뀌었습니다', BODY) + ';', '']
open(sys.argv[1], 'w', encoding='utf-8').write('\n'.join(o))
