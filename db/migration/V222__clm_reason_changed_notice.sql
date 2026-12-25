-- V222__clm_reason_changed_notice.sql: 반품 사유 변경 안내의 공통코드 1행과 문구 2행
-- tools/pdfgen/common/sysvals_p2.py가 만든다. 손으로 고치지 않는다. 알림 종류의 값 목록 검사는 V221
-- 근거: NS-126 A (2026-12-25 12:08 승인). 담는 것: 앞뒤 사유, 판단 근거, 환불 예정 금액, 뺀 내역, 이의 방법. 이의가 있어도 환불 기한을 늦추지 않는다

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, USE_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(105903, 1641, 'NOTIFICATION_TYPE', 'CLM_REASON_CHANGED', '반품 사유 변경 안내', 'Return Reason Changed Notice', '광고성 N · 대체 순서 ALIMTALK → LMS · 우선순위 4 · 보관 정책값 기본 (12개월) (클레임 대기-53 A, NS-126 A (이의가 있어도 환불 기한을 늦추지 않음))', 620, 'Y', 'N', 'ALIMTALK,LMS', NULL, '4', NULL, 'SYSTEM', 'FLYWAY:V222');

INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(81, 'CLM_REASON_CHANGED', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'clm_reason_changed_v1', NULL, '[예시몰] 반품 사유 변경 안내\n주문번호: #{주문번호}\n신청하신 사유: #{신청사유}\n확인한 사유: #{확정사유}\n확인 내용: #{판단근거}\n환불 예정 금액: #{환불금액}원\n뺀 금액: #{차감내역}\n확인한 내용이 다르면 고객센터로 알려 주세요. 이의를 내셔도 환불은 늦어지지 않으며, 결과에 따라 차액을 더 돌려드립니다.', 'SYSTEM', 'FLYWAY:V222'),
(82, 'CLM_REASON_CHANGED', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_clm_reason_changed_v1', '[예시몰] 반품 사유 변경 안내', '[예시몰] 반품 사유 변경 안내\n주문번호: #{주문번호}\n신청하신 사유: #{신청사유}\n확인한 사유: #{확정사유}\n확인 내용: #{판단근거}\n환불 예정 금액: #{환불금액}원\n뺀 금액: #{차감내역}\n확인한 내용이 다르면 고객센터로 알려 주세요. 이의를 내셔도 환불은 늦어지지 않으며, 결과에 따라 차액을 더 돌려드립니다.', 'SYSTEM', 'FLYWAY:V222');
