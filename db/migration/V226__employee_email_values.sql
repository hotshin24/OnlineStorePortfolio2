-- V226__employee_email_values.sql: 임직원 회사 이메일 확인의 인증 목적 1개와 기준값 2개
-- tools/pdfgen/common/sysvals_p2.py가 만든다. 손으로 고치지 않는다. 인증 목적의 값 목록 검사는 V225
-- 근거: 회원 C-332 A (2026-12-25 12:13 승인). 회사 이메일 인증은 그 메일을 받을 수 있다는 뜻일 뿐 실제 재직을 다 확인한 것이 아니다

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, USE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(105904, 1592, 'VERIFICATION_PURPOSE', 'EMPLOYEE_COMPANY_EMAIL', '임직원 회사 이메일 확인', 'Employee Company Email', '회사 이메일로 보냄. 받을 수 있다는 뜻일 뿐 실제 재직을 다 확인한 것은 아니다 (회원 C-332 A)', 60, 'Y', 'SYSTEM', 'FLYWAY:V226');

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(105905, 1602, 'SYSTEM_POLICY', 'VERIFICATION_VALID_PERIOD_EMPLOYEE_COMPANY_EMAIL', '인증번호 유효 시간 (임직원 회사 이메일 확인)', 'Verification Expiry (Employee Company Email)', '발급 일시 + 이 값 = 만료 일시. 허용 범위 3 ~ 30 (공통코드 CM-56 A). (SY-16 A, 회원 C-332 A).', 250, 'Y', '10', 'MINUTE', 'INTEGER', '3', '30', 'SYSTEM', 'FLYWAY:V226'),
(105906, 1602, 'SYSTEM_POLICY', 'VERIFICATION_ATTEMPT_LIMIT_EMPLOYEE_COMPANY_EMAIL', '인증 시도 한도 (임직원 회사 이메일 확인)', 'Verification Attempt Limit (Employee Company Email)', '발급 때 행에 복사. 다시 받아도 틀린 횟수를 0으로 되돌리지 않는다. 허용 범위 3 ~ 10 (공통코드 CM-56 A). (SY-16 A, SY-17 A, 회원 C-332 A).', 260, 'Y', '5', 'COUNT', 'INTEGER', '3', '10', 'SYSTEM', 'FLYWAY:V226');
