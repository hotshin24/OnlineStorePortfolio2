-- 초안이다 (17번 세션, 2026-12-25). AD-56 A는 사용자가 확정했다(기록: s22-admin-expansion의 관리자화면/04_확정기록_2026-12-25.md).
-- 상품평 테이블이 승인된 뒤 V92에 배치 작업·알림 문구·정책값과 함께 넣는다. 지금 적용하지 않는다. MySQL에 넣어 본 적 없음.
-- 번호 67~69와 메뉴 순서 270은 임시다. 2차 메뉴도 번호를 쓰므로 만들 때 2번과 다시 정한다. 최종은 adm/data.py에서 나온다.
INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(67, 'PRM_REVIEW', 'READ', '상품평 관리', 270, 'Y', 'N', 'SYSTEM', 'FLYWAY:V92'),
(68, 'PRM_REVIEW', 'WRITE', '상품평 관리', 270, 'Y', 'N', 'SYSTEM', 'FLYWAY:V92'),
(69, 'PRM_REVIEW', 'APPROVE', '상품평 관리', 270, 'Y', 'N', 'SYSTEM', 'FLYWAY:V92');
INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1, 67, 'SYSTEM', 'FLYWAY:V92'), (1, 68, 'SYSTEM', 'FLYWAY:V92'), (1, 69, 'SYSTEM', 'FLYWAY:V92'),   -- 1 최고 관리자: 모두
(7, 67, 'SYSTEM', 'FLYWAY:V92'), (7, 68, 'SYSTEM', 'FLYWAY:V92'),                                     -- 7 고객 응대: 조회·변경
(8, 67, 'SYSTEM', 'FLYWAY:V92'), (8, 69, 'SYSTEM', 'FLYWAY:V92'),                                     -- 8 개인정보 보호 담당: 조회·승인
(3, 67, 'SYSTEM', 'FLYWAY:V92');                                                                      -- 3 MD: 조회만
