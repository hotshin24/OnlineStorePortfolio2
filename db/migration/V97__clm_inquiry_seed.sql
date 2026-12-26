-- V97__clm_inquiry_seed.sql: 고객센터 정책값 6개, 문의 유형 21개, 상태 이력·데이터 변경 대상, 메뉴 3개와 권한 6개, 배치 작업 3개, 알림 문구 3개
-- tools/pdfgen/cs/seed_p3.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: CL-211 A·고객-임시 A(정책값, 문의 유형), CL-60 A·CL-61 A(이력), CL-62 A·CL-64 A·CL-80 A(작업), CL-65 A(알림), CL-209 A(여는 범위). 사용자 승인 2026-12-25 08:26.
-- 넣지 않은 것: 만족도, 민감 증빙 보관, 개인정보 요구 기한, 비회원 신청인 가림 해제 권한. 그 기능을 여는 때 넣는다.

SET NAMES utf8mb4;

-- INQUIRY_POLICY 정책값
INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1754, 'INQUIRY_POLICY', '문의 정책 기준값', 'Inquiry Policy Threshold', 'CLM', '정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT', '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)', 'SYSTEM', 'FLYWAY:V97');
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103570, 1754, 'INQUIRY_POLICY', 'INQUIRY_REOPEN_PERIOD', '재문의 허용 기간', 'Inquiry Reopen Period', '답변을 받은 뒤 이 기간 안이면 같은 문의에 이어 묻는다. 지나면 저절로 닫되, 자동 종료 보류 사유가 있거나 끝나지 않은 클레임·환불이 걸린 문의는 닫지 않는다 (CL-57 A, CL-64 A, CL-211 A).', 10, 'Y', '7', 'DAY', 'INTEGER', '1', '90', 'SYSTEM', 'FLYWAY:V97'),
(103571, 1754, 'INQUIRY_POLICY', 'INQUIRY_NO_RESPONSE_CLOSE_PERIOD', '고객 무응답 자동 종료 기간', 'Inquiry No Response Close Period', '상담원이 되물은 뒤 이 기간 동안 고객이 답하지 않으면 닫는다. 닫지 않는 조건은 위와 같다 (CL-64 A, CL-211 A).', 20, 'Y', '7', 'DAY', 'INTEGER', '1', '90', 'SYSTEM', 'FLYWAY:V97'),
(103573, 1754, 'INQUIRY_POLICY', 'INQUIRY_DEADLINE_ALERT_HOURS', '기한 임박 알림 시간', 'Inquiry Deadline Alert Hours', '답변 목표 이 시간 전에 담당자에게 알린다 (CL-65 A, CL-211 A).', 30, 'Y', '4', 'HOUR', 'INTEGER', '1', '48', 'SYSTEM', 'FLYWAY:V97'),
(103574, 1754, 'INQUIRY_POLICY', 'INQUIRY_ATTACHMENT_MAX_CNT', '메시지당 첨부 최대 개수', 'Inquiry Attachment Maximum Count', '메시지 하나에 붙이는 사진 수 (CL-72 A, 고객-임시 A).', 40, 'Y', '5', 'PIECE', 'INTEGER', '0', '5', 'SYSTEM', 'FLYWAY:V97'),
(103575, 1754, 'INQUIRY_POLICY', 'INQUIRY_ATTACHMENT_MAX_SIZE', '첨부 파일당 최대 크기', 'Inquiry Attachment Maximum Size', '사진 한 장의 크기 (CL-72 A, 고객-임시 A).', 50, 'Y', '10', 'MEGABYTE', 'INTEGER', '1', '10', 'SYSTEM', 'FLYWAY:V97'),
(103604, 1754, 'INQUIRY_POLICY', 'PRODUCT_QNA_DAILY_LIMIT', '상품 Q&A 하루 작성 한도', 'Product Q&A Daily Limit', '회원 한 명이 하루에 쓰는 질문 수 (고객-임시 A).', 60, 'Y', '10', 'PIECE', 'INTEGER', '1', '100', 'SYSTEM', 'FLYWAY:V97');

-- INQUIRY_TYPE 문의 유형. 답변 목표 영업일은 내부 목표이고 관리자 화면에서 바꾼다 (CL-211 A)
INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1753, 'INQUIRY_TYPE', '문의 유형', 'Inquiry Type', 'CLM', '상위 대분류', 'TEXT', '답변 목표 영업일', 'INTEGER', NULL, '담당 팀 (역할 코드)', 'TEXT', NULL, '고객 화면 노출', 'YN', NULL, NULL, '문의 INQUIRY_TYPE_CD(중분류)와 FAQ INQUIRY_TYPE_GROUP_CD(대분류) (CL-75 A, CL-211 A)', 'SYSTEM', 'FLYWAY:V97');
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103548, 1753, 'INQUIRY_TYPE', 'DELIVERY', '배송', 'Delivery', '대분류. FAQ의 분류로도 쓴다 (CL-211 A)', 10, 'Y', NULL, NULL, NULL, 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103549, 1753, 'INQUIRY_TYPE', 'DELIVERY_STATUS', '배송 조회·지연', 'Delivery Status', '중분류 (CL-211 A)', 20, 'Y', 'DELIVERY', '1', 'CUSTOMER_SERVICE', 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103550, 1753, 'INQUIRY_TYPE', 'DELIVERY_ADDRESS_CHANGE', '배송지 변경', 'Delivery Address Change', '중분류 (CL-211 A)', 30, 'Y', 'DELIVERY', '1', 'CUSTOMER_SERVICE', 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103551, 1753, 'INQUIRY_TYPE', 'DELIVERY_SHORTAGE_DAMAGE', '미수령·훼손 신고', 'Delivery Shortage or Damage', '중분류 (CL-211 A)', 40, 'Y', 'DELIVERY', '1', 'CUSTOMER_SERVICE', 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103552, 1753, 'INQUIRY_TYPE', 'ORDER_PAYMENT', '주문·결제', 'Order and Payment', '대분류. FAQ의 분류로도 쓴다 (CL-211 A)', 50, 'Y', NULL, NULL, NULL, 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103553, 1753, 'INQUIRY_TYPE', 'ORDER_CHANGE', '주문 변경·취소', 'Order Change', '중분류 (CL-211 A)', 60, 'Y', 'ORDER_PAYMENT', '1', 'CUSTOMER_SERVICE', 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103554, 1753, 'INQUIRY_TYPE', 'PAYMENT_REFUND', '결제·환불', 'Payment and Refund', '중분류 (CL-211 A)', 70, 'Y', 'ORDER_PAYMENT', '2', 'CUSTOMER_SERVICE', 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103555, 1753, 'INQUIRY_TYPE', 'CLAIM', '교환·반품', 'Exchange and Return', '대분류. FAQ의 분류로도 쓴다 (CL-211 A)', 80, 'Y', NULL, NULL, NULL, 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103556, 1753, 'INQUIRY_TYPE', 'RETURN', '반품', 'Return', '중분류 (CL-211 A)', 90, 'Y', 'CLAIM', '1', 'CUSTOMER_SERVICE', 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103557, 1753, 'INQUIRY_TYPE', 'EXCHANGE', '교환', 'Exchange', '교환을 열 때 보인다 (CL-211 A)', 100, 'Y', 'CLAIM', '1', 'CUSTOMER_SERVICE', 'N', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103558, 1753, 'INQUIRY_TYPE', 'PRODUCT', '상품', 'Product', '대분류. FAQ의 분류로도 쓴다 (CL-211 A)', 110, 'Y', NULL, NULL, NULL, 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103559, 1753, 'INQUIRY_TYPE', 'PRODUCT_INFO', '상품 정보·사이즈', 'Product Information', '중분류 (CL-211 A)', 120, 'Y', 'PRODUCT', '1', 'CUSTOMER_SERVICE', 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103560, 1753, 'INQUIRY_TYPE', 'AFTER_SERVICE', 'A/S·수선', 'After Service', '중분류 (CL-211 A)', 130, 'Y', 'PRODUCT', '3', 'CUSTOMER_SERVICE', 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103561, 1753, 'INQUIRY_TYPE', 'MEMBER', '회원·혜택', 'Member and Benefit', '대분류. FAQ의 분류로도 쓴다 (CL-211 A)', 140, 'Y', NULL, NULL, NULL, 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103562, 1753, 'INQUIRY_TYPE', 'ACCOUNT', '회원 정보·탈퇴', 'Account', '중분류 (CL-211 A)', 150, 'Y', 'MEMBER', '2', 'CUSTOMER_SERVICE', 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103563, 1753, 'INQUIRY_TYPE', 'BENEFIT', '등급·혜택', 'Grade and Benefit', '쿠폰과 적립금은 그 기능을 열 때 이름에 더한다 (CL-211 A)', 160, 'Y', 'MEMBER', '2', 'CUSTOMER_SERVICE', 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103564, 1753, 'INQUIRY_TYPE', 'PRIVACY_RIGHTS', '개인정보·권리침해', 'Privacy and Rights', '대분류. FAQ의 분류로도 쓴다 (CL-211 A)', 170, 'Y', NULL, NULL, NULL, 'N', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103565, 1753, 'INQUIRY_TYPE', 'PRIVACY_REQUEST', '개인정보 요구', 'Privacy Request', '다음 순서에서 연다. 그 전에는 전화와 이메일 (CL-209 A) (CL-211 A)', 180, 'Y', 'PRIVACY_RIGHTS', '10', 'PRIVACY_OFFICER', 'N', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103566, 1753, 'INQUIRY_TYPE', 'RIGHTS_INFRINGEMENT', '권리침해 요청', 'Rights Infringement', '다음 순서에서 연다. 그 전에는 전화와 이메일 (CL-209 A) (CL-211 A)', 190, 'Y', 'PRIVACY_RIGHTS', '1', 'PRIVACY_OFFICER', 'N', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103567, 1753, 'INQUIRY_TYPE', 'ETC', '기타', 'Other', '대분류. FAQ의 분류로도 쓴다 (CL-211 A)', 200, 'Y', NULL, NULL, NULL, 'Y', NULL, 'SYSTEM', 'FLYWAY:V97'),
(103568, 1753, 'INQUIRY_TYPE', 'OTHER_INQUIRY', '기타 문의', 'Other Inquiry', '중분류 (CL-211 A)', 210, 'Y', 'ETC', '2', 'CUSTOMER_SERVICE', 'Y', NULL, 'SYSTEM', 'FLYWAY:V97');

-- STATUS_HIST_TARGET 상태 이력 대상
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103650, 1581, 'STATUS_HIST_TARGET', 'CLM_INQUIRY', '1:1 문의', 'One-to-One Inquiry', '문의 상태 INQUIRY_STATUS_CD (고객센터 CL-60 A). 보관: 원래 행과 같이, 문의 파기(종료 + 3년) 때 함께 지움 (SY-57 A)', 130, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V97');

-- DATA_CHANGE_TARGET 데이터 변경 대상
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103681, 1601, 'DATA_CHANGE_TARGET', 'DCT_0083', '1:1 문의 · 담당 상담원', 'Inquiry · Assigned Agent', '고객센터 CL-61 A, SY-59 A', 830, 'N', 'CLM_INQUIRY', 'ASSIGNED_ADMIN_USER_ID', 'VALUE', '3차', NULL, 'SYSTEM', 'FLYWAY:V97');

-- 메뉴와 권한. 답변·배정·종료·숨기기 = WRITE
INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(113, 'CLM_INQUIRY', 'READ', '1:1 문의', 280, 'Y', 'N', 'SYSTEM', 'FLYWAY:V97'),
(114, 'CLM_INQUIRY', 'WRITE', '1:1 문의', 280, 'Y', 'N', 'SYSTEM', 'FLYWAY:V97'),
(115, 'CLM_PRODUCT_QNA', 'READ', '상품 Q&A', 290, 'Y', 'N', 'SYSTEM', 'FLYWAY:V97'),
(116, 'CLM_PRODUCT_QNA', 'WRITE', '상품 Q&A', 290, 'Y', 'N', 'SYSTEM', 'FLYWAY:V97'),
(117, 'CLM_FAQ', 'READ', 'FAQ 관리', 300, 'Y', 'N', 'SYSTEM', 'FLYWAY:V97'),
(118, 'CLM_FAQ', 'WRITE', 'FAQ 관리', 300, 'Y', 'N', 'SYSTEM', 'FLYWAY:V97');
-- 역할: 1 최고 관리자 / 7 고객 응대
INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1, 113, 'SYSTEM', 'FLYWAY:V97'),
(1, 114, 'SYSTEM', 'FLYWAY:V97'),
(1, 115, 'SYSTEM', 'FLYWAY:V97'),
(1, 116, 'SYSTEM', 'FLYWAY:V97'),
(1, 117, 'SYSTEM', 'FLYWAY:V97'),
(1, 118, 'SYSTEM', 'FLYWAY:V97'),
(7, 113, 'SYSTEM', 'FLYWAY:V97'),
(7, 114, 'SYSTEM', 'FLYWAY:V97'),
(7, 115, 'SYSTEM', 'FLYWAY:V97'),
(7, 116, 'SYSTEM', 'FLYWAY:V97'),
(7, 117, 'SYSTEM', 'FLYWAY:V97'),
(7, 118, 'SYSTEM', 'FLYWAY:V97');

-- 배치 작업 (모두 앱 배치: 파일을 지우고 알림을 요청해야 해서)
INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(85, 'CLM_INQUIRY_DEADLINE_MONITOR', '문의 기한 감시 (처리 기한 임박·경과)', '문의 기한 감시 (처리 기한 임박·경과) (고객센터 CL-62 A, CL-63 A, CL-84 A, 알림 NT-47 A, BT-46 A)', 'CLM', 'APPLICATION', 'Y', 10, 5, '1시간마다', 60, 'N', 0, 'N', 'SYSTEM', 'FLYWAY:V97'),
(86, 'CLM_INQUIRY_AUTO_CLOSE', '문의 무응답 자동 종료', '문의 무응답 자동 종료 (고객센터 CL-64 A, BT-46 A)', 'CLM', 'APPLICATION', 'Y', 30, 10, '매일 00:20', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V97'),
(87, 'CLM_INQUIRY_PURGE', '문의·상품 Q&A 파기 (종료나 답변 + 3년, 첨부 파일 먼저)', '문의·상품 Q&A 파기 (종료나 답변 + 3년, 첨부 파일 먼저) (고객센터 CL-80 A, CL-215 A, 시스템 SY-56 A·SY-57 A, BT-46 A·BT-47 A)', 'CLM', 'APPLICATION', 'Y', 60, 10, '매일 03:55', 1440, 'Y', 0, 'Y', 'SYSTEM', 'FLYWAY:V97');

-- 알림 문구 (CL-65 A, NT-47 A)
INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(115, 'CLM_INQUIRY_ANSWERED', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'inquiry_answered_v1', NULL, '[예시몰] 문의하신 내용에 답변이 등록되었습니다. 문의 번호: #{문의번호}. 내 계정의 문의 내역에서 확인해 주세요.', 'SYSTEM', 'FLYWAY:V97'),
(116, 'CLM_INQUIRY_ANSWERED', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_inquiry_answered_v1', '[예시몰] 문의 답변 안내', '[예시몰] 문의하신 내용에 답변이 등록되었습니다. 문의 번호: #{문의번호}. 내 계정의 문의 내역에서 확인해 주세요.', 'SYSTEM', 'FLYWAY:V97'),
(117, 'CLM_INQUIRY_DEADLINE_ALERT', 'EMAIL', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', NULL, NULL, '[고객센터] 답변 목표가 다가온 문의 #{임박건수}건, 지난 문의 #{경과건수}건', '<p>답변 목표가 다가온 문의가 #{임박건수}건, 지난 문의가 #{경과건수}건 있습니다. 가장 이른 목표 시각은 #{가장이른목표시각}입니다. 1:1 문의 화면에서 확인해 주세요.</p>', 'SYSTEM', 'FLYWAY:V97');
