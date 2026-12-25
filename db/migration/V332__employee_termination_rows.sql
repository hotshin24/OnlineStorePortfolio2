-- V332__employee_termination_rows.sql: 상태 이력 대상 2개 (손으로 씀, 15번). 회원 C-351 A의 "바뀌기 전후의 상태를 남긴다"
-- 임직원 자격 종료의 상태(확인 중 → 끝남)와 자격 표의 임직원 여부(Y → N)를 범용 상태 이력에 적는다. 단일 출처는 sys/data.py이고 번호는 그 번호 그대로다

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102528, 1581, 'STATUS_HIST_TARGET', 'MBR_MEMBER_ELIGIBILITY', '회원 자격·실적', 'Member Eligibility', '특수 자격 승인 상태 QUALIFICATION_APPROVAL_STATUS_CD, 임직원 자격 EMPLOYEE_YN (C-351 A). 2차', 80, 'Y', 'SYSTEM', 'FLYWAY:V332'),
(106674, 1581, 'STATUS_HIST_TARGET', 'MBR_EMPLOYEE_ELIGIBILITY_TERMINATION', '임직원 자격 종료', 'Employee Eligibility Termination', '종료 상태 TERMINATION_STATUS_CD (회원 C-351 A). 보관: 원래 행과 같이. 2차', 420, 'Y', 'SYSTEM', 'FLYWAY:V332');
