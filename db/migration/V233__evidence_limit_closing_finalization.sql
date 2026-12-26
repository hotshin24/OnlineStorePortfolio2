-- V233__evidence_limit_closing_finalization.sql: 신원 서류 연장의 상한 2개, 재고 결산 확정 권한 2개, 계정 합치기 승인 권한 1개
-- tools/pdfgen/common/sysvals_p2.py가 만든다. 손으로 고치지 않는다
-- 근거: 회원 C-350 A, 이름 NS-131 A, 관리자 AD-63 A·AD-64 A (2026-12-25 14:52 승인)
-- 세 권한 모두 최고 관리자만 받는다. 자기가 올린 신청을 승인하지 못하는 것과 서류를 신청 한 건 단위로만 여는 것은 서버가 막는다

SET NAMES utf8mb4;

-- MEMBER_POLICY 2개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(106647, 1055, 'MEMBER_POLICY', 'EVIDENCE_EXTENSION_MAX_DAYS', '증빙 연장 한 번의 최대 일수', 'Evidence Extension Maximum Days', '신원 서류의 보관을 한 번에 이 일수까지만 늘린다. 저절로 늘리지 않고 매번 다른 관리자가 승인한다. 까닭이 풀리면 이 일수 전이라도 지운다. 법정 보존 기간이 아니다. 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (회원 C-350 A, NS-131 A).', 260, 'N', '30', 'DAY', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V233'),
(106648, 1055, 'MEMBER_POLICY', 'EVIDENCE_EXTENSION_MAX_COUNT', '증빙 연장 최대 횟수', 'Evidence Extension Maximum Count', '한 서류의 보관을 이 횟수까지만 늘린다. 이어 간 연장을 모두 센다. 화면에서 고칠 수 없고 Flyway로만 바꾼다 (구현 IM-571 B). (회원 C-350 A, NS-131 A).', 270, 'N', '2', 'COUNT', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V233');

INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(99, 'INV_CLOSING_FINALIZATION', 'READ', '재고 결산 확정', 76, 'Y', 'N', 'SYSTEM', 'FLYWAY:V233'),
(100, 'INV_CLOSING_FINALIZATION', 'APPROVE', '재고 결산 확정', 76, 'Y', 'N', 'SYSTEM', 'FLYWAY:V233'),
(101, 'MBR_REQUEST', 'APPROVE', '고객 요청 처리', 240, 'Y', 'N', 'SYSTEM', 'FLYWAY:V233');

-- 1 최고 관리자
INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1, 99, 'SYSTEM', 'FLYWAY:V233'),
(1, 100, 'SYSTEM', 'FLYWAY:V233'),
(1, 101, 'SYSTEM', 'FLYWAY:V233');
