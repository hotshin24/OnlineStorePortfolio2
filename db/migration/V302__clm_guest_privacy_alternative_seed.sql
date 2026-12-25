-- V302__clm_guest_privacy_alternative_seed.sql: 정책값 3개, 알림 문구 2개
-- tools/pdfgen/cs/seed_p3e.py가 만든다. 손으로 고치지 않는다.
-- 근거: 고객센터 CL-229 A, CL-231 A와 조건 (사용자 승인 2026-12-25). 스위치 GUEST_PRIVACY_ALTERNATIVE_YN은 N: 법률과 보안 검증이 끝나기 전에는 켜지 않는다

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106083, 1754, 'INQUIRY_POLICY', 'PRIVACY_OBJECTION_WAIT_DAYS', '개인정보 요구 이의 대기 일수', 'Privacy Objection Wait Days', '본인인증을 못 한 요구를 받은 뒤 본인의 이의를 기다리는 날. 받을 때 끝나는 때를 적어 두므로 값을 바꿔도 이미 받은 요구는 그대로 (CL-229 A, CL-231 A, 사용자 승인 2026-12-25).', 300, 'Y', '3', 'DAY', 'INTEGER', '1', '7', 'SYSTEM', 'FLYWAY:V302'),
(106084, 1754, 'INQUIRY_POLICY', 'PRIVACY_RESULT_VIEW_DAYS', '개인정보 결과를 볼 수 있는 일수', 'Privacy Result View Days', '통지한 때부터 한 번 볼 수 있는 기간. 바꾸면 이미 보낸 것에도 바로 적용된다. 지나면 다시 요구한다 (CL-229 A, CL-231 A, 사용자 승인 2026-12-25).', 310, 'Y', '7', 'DAY', 'INTEGER', '1', '30', 'SYSTEM', 'FLYWAY:V302'),
(106085, 1754, 'INQUIRY_POLICY', 'GUEST_PRIVACY_ALTERNATIVE_YN', '본인인증을 못 하는 비회원의 요구 받기', 'Guest Privacy Alternative Verification', '법률과 보안 검증이 끝나기 전에는 N이고 관리자 화면에서 바꾸지 못한다. N이면 기록 대조와 배송지 우편으로 확인할 수 없고 담당자가 보완 요청으로 답한다 (CL-229 A, CL-231 A, 사용자 승인 2026-12-25).', 320, 'N', 'N', NULL, 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V302');

-- 무엇을 요구했는지와 개인정보는 적지 않는다. 실제 발송은 별도 승인 전까지 하지 않는다
INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(188, 'CLM_PRIVACY_REQUEST_RECEIVED', 'SMS', 1, 'APPROVED', '2026-12-25 12:00:00', '2026-12-25 12:00:00', 5, 'sms_privacy_received_v1', '[예시몰] 개인정보 요구를 받았습니다', '[예시몰] 개인정보에 관한 요구를 받았습니다. 문의 번호: #{문의번호}. 본인이 요구하신 것이 아니면 #{이의기한}까지 고객센터 #{문의처}로 알려 주세요. 알려 주시면 처리를 멈춥니다.', 'SYSTEM', 'FLYWAY:V302'),
(189, 'CLM_PRIVACY_REQUEST_RECEIVED', 'EMAIL', 1, 'APPROVED', '2026-12-25 12:00:00', '2026-12-25 12:00:00', NULL, NULL, '[예시몰] 개인정보 요구를 받았습니다', '<p>[예시몰] 개인정보에 관한 요구를 받았습니다.</p><p>문의 번호: #{문의번호}.</p><p>본인이 요구하신 것이 아니면 #{이의기한}까지 고객센터 #{문의처}로 알려 주세요.</p><p>알려 주시면 처리를 멈춥니다.</p>', 'SYSTEM', 'FLYWAY:V302');
