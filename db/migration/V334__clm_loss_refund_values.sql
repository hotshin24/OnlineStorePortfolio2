-- V334__clm_loss_refund_values.sql: 분실 의심 반품의 먼저 환불. 기준값 4개, 이력 까닭 2개, 알림 종류 1개와 문구 3행, 배치 작업 1개
-- tools/pdfgen/common/sysvals_p2.py가 만든다. 손으로 고치지 않는다. 값 목록 검사는 V333
-- 근거: 클레임 CL-234 A (2026-12-25 15:31 승인, docs/db/2차구현/질문_분실환불과_택배사배상_CL-234.md). 허용 범위의 최소·최대는 제안값이다. 자동으로 나가는 돈의 상한은 화면에서 고치지 않는다
-- 저절로 환불하는 일은 서버 설정이 꺼져 있으면 돌지 않는다 (28일 전에는 켜지 않는다)

SET NAMES utf8mb4;

-- CLAIM_POLICY 4개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106654, 1680, 'CLAIM_POLICY', 'COURIER_LOSS_REFUND_DUE_BUSINESS_DAYS', '분실 의심 상품의 환불 기한 (영업일)', 'Courier Loss Refund Due Business Days', '영업일 수. 창고가 부족을 확정한 날 또는 멈춤으로 오른 날부터 센다. 이미 정해진 환불 예정일은 바꾸지 않는다. 허용 범위 1 ~ 5 (공통코드 CM-56 A). (클레임 CL-234 A).', 90, 'Y', '3', 'DAY', 'INTEGER', '1', '5', 'SYSTEM', 'FLYWAY:V334'),
(106655, 1680, 'CLAIM_POLICY', 'COURIER_LOSS_REPEAT_PERIOD_MONTHS', '분실 반복을 보는 기간', 'Courier Loss Repeat Period Months', '같은 회원이나 같은 회수지에서 최근 이 기간에 없어진 반품을 센다. 허용 범위 1 ~ 24 (공통코드 CM-56 A). (클레임 CL-234 A).', 100, 'Y', '12', 'MONTH', 'INTEGER', '1', '24', 'SYSTEM', 'FLYWAY:V334'),
(106656, 1680, 'CLAIM_POLICY', 'COURIER_LOSS_REPEAT_HOLD_COUNT', '분실 반복 보류 횟수', 'Courier Loss Repeat Hold Count', '그 기간에 없어진 반품이 이미 이만큼 있었으면 먼저 환불하지 않고 심사한다. 허용 범위 1 ~ 5 (공통코드 CM-56 A). (클레임 CL-234 A).', 110, 'Y', '1', 'COUNT', 'INTEGER', '1', '5', 'SYSTEM', 'FLYWAY:V334'),
(106657, 1680, 'CLAIM_POLICY', 'COURIER_LOSS_AUTO_REFUND_MAX_AMT', '분실 의심 자동 환불 최대 금액', 'Courier Loss Automatic Refund Maximum Amount', '신청 하나에서 없어진 상품의 환불액 합계가 이 금액을 넘으면 먼저 환불하지 않고 심사한다. 허용 범위 0 ~ 1000000 (공통코드 CM-56 A). (클레임 CL-234 A).', 120, 'N', '500000', 'KRW', 'INTEGER', '0', '1000000', 'SYSTEM', 'FLYWAY:V334');

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, USE_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102951, 1679, 'CLAIM_STATUS_CHANGE_REASON', 'LOST_AUTO_REFUNDED', '분실 의심 먼저 환불', 'Lost Item Auto Refunded', '가져간 기록이 있고 보류할 까닭이 없어 택배사의 답과 상관없이 회사가 기한 안에 환불. 2차부터 (CL-234 A)', 210, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V334'),
(102952, 1679, 'CLAIM_STATUS_CHANGE_REASON', 'LOST_REFUND_HELD', '분실 의심 환불 보류', 'Lost Item Refund Held', '보류할 까닭이 있어 심사로 보냄. 까닭은 상세에 적음. 2차부터 (CL-234 A)', 220, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V334'),
(106658, 1641, 'NOTIFICATION_TYPE', 'CLM_LOSS_CHECKING', '반품 상품 확인 중 안내', 'Return Item Checking Notice', '광고성 N · 대체 순서 ALIMTALK → LMS · 우선순위 3 · 보관 정책값 기본 (12개월) (클레임 CL-234 A (먼저 환불하지 않고 심사로 보낼 때 1번. 보류한 까닭은 적지 않음))', 720, 'Y', 'N', 'ALIMTALK,LMS', NULL, '4', NULL, 'SYSTEM', 'FLYWAY:V334');

INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(191, 'CLM_LOSS_CHECKING', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'clm_loss_checking_v1', NULL, '[예시몰] 반품 상품 확인 중 안내\n주문번호: #{주문번호}\n상품: #{상품명}\n확인하는 수량: #{확인수량}개\n보내신 반품 상품을 확인하고 있습니다. #{예정일}까지 결과를 알려 드리겠습니다.\n따로 하실 일은 없습니다. 상품을 보낼 때의 사진이나 접수증이 있으면 고객센터로 보내 주셔도 됩니다.', 'SYSTEM', 'FLYWAY:V334'),
(192, 'CLM_LOSS_CHECKING', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_clm_loss_checking_v1', '[예시몰] 반품 상품 확인 중 안내', '[예시몰] 반품 상품 확인 중 안내\n주문번호: #{주문번호}\n상품: #{상품명}\n확인하는 수량: #{확인수량}개\n보내신 반품 상품을 확인하고 있습니다. #{예정일}까지 결과를 알려 드리겠습니다.\n따로 하실 일은 없습니다. 상품을 보낼 때의 사진이나 접수증이 있으면 고객센터로 보내 주셔도 됩니다.', 'SYSTEM', 'FLYWAY:V334'),
(193, 'CLM_DEADLINE_ALERT', 'EMAIL', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', NULL, NULL, '[예시몰] 기한이 지난 분실 심사 #{기한지남건수}건', '<p>목표일이 지난 분실 심사가 #{기한지남건수}건 있습니다. 가장 오래된 목표일은 #{가장오래된목표일}입니다. 저절로 거절되거나 환불되지 않으니 심사를 끝내 주세요.</p><p>#{목록}</p>', 'SYSTEM', 'FLYWAY:V334');

INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(76, 'CLM_LOSS_REFUND', '분실 의심 반품의 먼저 환불·보류 (심사 기한 경과 알림)', '회수 중 없어진 것으로 보이는 상품을 기한 안에 먼저 환불하거나, 보류할 까닭이 있으면 심사로 보낸다. 심사 목표일을 넘긴 것은 관리자에게 날마다 알린다 (클레임 CL-234 A, CL-220 A)', 'CLM', 'APPLICATION', 'Y', 10, 5, '매일 09:40', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V334');
