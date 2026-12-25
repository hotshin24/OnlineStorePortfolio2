-- V82__pay_ledger_permissions.sql: 적립금과 예치금 메뉴의 권한 6개 (87~92)
-- 손으로 쓴 파일이다. 표는 docs/db/2차재설계/확정설계_결제.md의 "권한 (AD-60 수정 A)"이다.
-- 근거: 관리자 AD-60 수정 A, 메뉴 이름 NS-121 A (2026-12-25 사용자 승인)
-- 자기가 요청한 것은 승인하지 못한다는 규칙은 권한이 아니라 서버와 원장 CHECK가 막는다.

SET NAMES utf8mb4;

INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(87, 'PAY_POINT', 'READ', '적립금', 300, 'Y', 'N', 'SYSTEM', 'FLYWAY:V82'),
(88, 'PAY_POINT', 'WRITE', '적립금', 300, 'Y', 'N', 'SYSTEM', 'FLYWAY:V82'),
(89, 'PAY_POINT', 'APPROVE', '적립금', 300, 'Y', 'N', 'SYSTEM', 'FLYWAY:V82'),
(90, 'PAY_DEPOSIT', 'READ', '예치금', 310, 'Y', 'N', 'SYSTEM', 'FLYWAY:V82'),
(91, 'PAY_DEPOSIT', 'WRITE', '예치금', 310, 'Y', 'N', 'SYSTEM', 'FLYWAY:V82'),
(92, 'PAY_DEPOSIT', 'APPROVE', '예치금', 310, 'Y', 'N', 'SYSTEM', 'FLYWAY:V82');

-- 1 최고 관리자, 6 결제 운영, 7 고객 응대. 적립금 승인은 최고 관리자만, 예치금 요청과 승인은 결제 운영과 최고 관리자
INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1, 87, 'SYSTEM', 'FLYWAY:V82'),
(1, 88, 'SYSTEM', 'FLYWAY:V82'),
(1, 89, 'SYSTEM', 'FLYWAY:V82'),
(1, 90, 'SYSTEM', 'FLYWAY:V82'),
(1, 91, 'SYSTEM', 'FLYWAY:V82'),
(1, 92, 'SYSTEM', 'FLYWAY:V82'),
(6, 87, 'SYSTEM', 'FLYWAY:V82'),
(6, 88, 'SYSTEM', 'FLYWAY:V82'),
(6, 90, 'SYSTEM', 'FLYWAY:V82'),
(6, 91, 'SYSTEM', 'FLYWAY:V82'),
(6, 92, 'SYSTEM', 'FLYWAY:V82'),
(7, 87, 'SYSTEM', 'FLYWAY:V82'),
(7, 88, 'SYSTEM', 'FLYWAY:V82'),
(7, 90, 'SYSTEM', 'FLYWAY:V82');
