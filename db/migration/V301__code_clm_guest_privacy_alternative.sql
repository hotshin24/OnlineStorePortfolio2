-- V301__code_clm_guest_privacy_alternative.sql: 공통코드 그룹 0개, 값 5개, 사용 칸 0개. 앞 번호까지 만든 테이블이 쓰는 것 가운데 아직 없는 것
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 위와 같음, 공통코드 CM-9 A·CM-13 A

SET NAMES utf8mb4;

-- VERIFICATION_PURPOSE 인증번호 목적 (있던 그룹에 더함)
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106086, 1592, 'VERIFICATION_PURPOSE', 'PRIVACY_RESULT_VIEW', '개인정보 요구 결과 보기', 'Privacy Result View', '메일로만 보낸다. 다시 보기의 번호로는 열리지 않는다 (고객센터 CL-231 A)', 90, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V301');

-- VERIFICATION_INVALIDATION_REASON 인증번호 무효 사유 (있던 그룹에 더함)
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106105, 1595, 'VERIFICATION_INVALIDATION_REASON', 'SECURITY_REVOKED', '보안 폐기', 'Security Revoked', '보안 사고로 관리자가 그 발급 한 건을 폐기. 까닭은 관리자 작업 로그 (고객센터 CL-232 B, 3차)', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V301');

-- NOTIFICATION_TYPE 알림 종류 (있던 그룹에 더함)
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106087, 1641, 'NOTIFICATION_TYPE', 'CLM_PRIVACY_REQUEST_RECEIVED', '개인정보 요구 접수 확인 (본인이 아니면 알림)', 'Privacy Request Received Notice', '광고성 N · 채널 SMS, EMAIL (대체 없음, 적힌 연락처 모두에 하나씩 (고객센터 CL-229 A)) · 우선순위 2 · 보관 정책값 기본 (12개월) (고객센터 CL-229 A (본인인증을 못 한 요구만. 문자와 이메일에 모두 보내고 대체 발송이 아니다. 무엇을 요구했는지와 개인정보는 적지 않는다))', 630, 'Y', 'N', 'SMS,EMAIL', NULL, '2', NULL, 'SYSTEM', 'FLYWAY:V301');

-- INQUIRY_IDENTITY_VERIFICATION_METHOD 본인 확인 방법 (있던 그룹에 더함)
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106081, 2162, 'INQUIRY_IDENTITY_VERIFICATION_METHOD', 'RECORD_MATCH', '기록 대조', 'Record Match', '주문이나 문의에 남은 기록과 대조. 주문 조회 비밀번호, 잊었으면 결제 내용. 다른 관리자의 승인과 이의 대기가 더 필요 (CL-229 A)', 40, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V301'),
(106082, 2162, 'INQUIRY_IDENTITY_VERIFICATION_METHOD', 'DELIVERY_ADDRESS_MAIL', '배송지 등기 우편', 'Delivery Address Mail', '비밀번호, 휴대폰, 이메일을 모두 잃은 고객. 배송지로 보낸 번호를 받음 (CL-231 A)', 50, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V301');
