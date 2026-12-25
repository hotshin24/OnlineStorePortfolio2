-- V236__inv_closing_permissions.sql: 재고 월 마감 메뉴의 권한 3개 (96~98)
-- 손으로 쓴 파일이다. 표는 docs/db/2차재설계/확정설계_회원.md의 "재고 월 마감의 권한 (AD-63 A)"이다.
-- 근거: 관리자 AD-63 A (2026-12-25 14:18 사용자 승인)
-- 읽기는 보기, 쓰기는 가마감·마감·다시 열기 요청, 승인은 다시 열기 승인. 결산 확정은 메뉴 이름(NS-131) 답을 받은 뒤 새 파일로 더한다. 그 전까지 결산 확정은 아무도 할 수 없다.
-- 자기가 요청한 다시 열기는 승인하지 못하고, 창고 하나만 맡은 물류는 볼 수만 있다. 이 둘은 권한이 아니라 서버와 월 마감 표의 검사가 막는다.

SET NAMES utf8mb4;

INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(96, 'INV_MONTHLY_CLOSING', 'READ', '재고 월 마감', 75, 'Y', 'N', 'SYSTEM', 'FLYWAY:V236'),
(97, 'INV_MONTHLY_CLOSING', 'WRITE', '재고 월 마감', 75, 'Y', 'N', 'SYSTEM', 'FLYWAY:V236'),
(98, 'INV_MONTHLY_CLOSING', 'APPROVE', '재고 월 마감', 75, 'Y', 'N', 'SYSTEM', 'FLYWAY:V236');

-- 1 최고 관리자 모두, 5 물류 보기와 마감, 6 결제 운영 보기
INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1, 96, 'SYSTEM', 'FLYWAY:V236'),
(1, 97, 'SYSTEM', 'FLYWAY:V236'),
(1, 98, 'SYSTEM', 'FLYWAY:V236'),
(5, 96, 'SYSTEM', 'FLYWAY:V236'),
(5, 97, 'SYSTEM', 'FLYWAY:V236'),
(6, 96, 'SYSTEM', 'FLYWAY:V236');
