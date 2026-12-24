-- V67__prm_mbr_system_values.sql: 할인 정책값 5개, 상태 이력 대상 1개, 데이터 변경 대상 8개
-- tools/pdfgen/prm/sysvals_p2.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: PM-18 A, PM-36 B, PM-37 A, PM-38 A, PM-47 A, PM-154 A, PM-160 A, PM-170 A, C-312 A, 쿠폰-3 A, 시스템 SY-53 A

SET NAMES utf8mb4;

-- PROMOTION_POLICY 정책값. 최소와 최대는 제안값이다
INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1695, 'PROMOTION_POLICY', '프로모션 정책 기준값', 'Promotion Policy Threshold', 'PRM', '정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT', '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)', 'SYSTEM', 'FLYWAY:V67');
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103063, 1695, 'PROMOTION_POLICY', 'GRADE_EXCLUSION_RELEASE_DAYS', '등급 할인 제외 발매 일수', 'Grade Discount Exclusion Release Days', '발매(첫 판매 시작) 뒤 이 일수 안의 상품은 등급 할인을 자동으로 뺀다. 제안값 (회원 C-162, PM-18 A).', 10, 'Y', '7', 'DAY', 'INTEGER', '0', '90', 'SYSTEM', 'FLYWAY:V67'),
(103064, 1695, 'PROMOTION_POLICY', 'GRADE_EXCLUSION_DISCOUNT_RT', '등급 할인 제외 할인율', 'Grade Discount Exclusion Discount Rate', '판매가 할인율이 이 값 이상이면 등급 할인을 자동으로 뺀다. 제안값 (회원 C-162, PM-18 A).', 20, 'Y', '50', 'PERCENT', 'INTEGER', '1', '100', 'SYSTEM', 'FLYWAY:V67'),
(103065, 1695, 'PROMOTION_POLICY', 'BUDGET_AGGREGATION_INTERVAL', '예산 집계 주기', 'Budget Aggregation Interval', '예산 사용 금액 집계 배치 주기. 제안값 (PM-36 B).', 30, 'Y', '10', 'MINUTE', 'INTEGER', '1', '60', 'SYSTEM', 'FLYWAY:V67'),
(103066, 1695, 'PROMOTION_POLICY', 'APPROVAL_DISCOUNT_RT_LIMIT', '결재 필요 할인율 한도', 'Approval Discount Rate Limit', '정률 할인율이 이 값을 넘으면 결재 필요. 제안값 (PM-38 A).', 40, 'Y', '50', 'PERCENT', 'INTEGER', '1', '100', 'SYSTEM', 'FLYWAY:V67'),
(103067, 1695, 'PROMOTION_POLICY', 'APPROVAL_BUDGET_AMT_LIMIT', '결재 필요 예산 금액', 'Approval Budget Amount Limit', '할인 비용이 이 금액을 넘으면 결재 필요. 처음 정책값 (PM-38 A, 쿠폰-3 A).', 50, 'Y', '10000000', 'KRW', 'INTEGER', '0', '10000000000', 'SYSTEM', 'FLYWAY:V67');

-- STATUS_HIST_TARGET 상태 이력 대상
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(105231, 1581, 'STATUS_HIST_TARGET', 'PRM_CAMPAIGN', '캠페인', 'Campaign', '캠페인 상태 CAMPAIGN_STATUS_CD (프로모션 PM-170 A). 보관: 원래 행과 같이. 2차', 110, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V67');

-- DATA_CHANGE_TARGET 데이터 변경 로그 대상 항목
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103162, 1601, 'DATA_CHANGE_TARGET', 'DCT_0021', '할인 정책 · 정책 종료 일시', 'Discount Policy · Policy End At', '프로모션 PM-37 A, SY-53 A', 210, 'N', 'PRM_DISCOUNT_POLICY', 'POLICY_END_AT', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V67'),
(103163, 1601, 'DATA_CHANGE_TARGET', 'DCT_0022', '할인 정책 · 최대 발급 수량', 'Discount Policy · Max Issue Quantity', '프로모션 PM-34 A·PM-37 A, SY-53 A, 칸이 적용 규칙으로 옮겨짐 PM-154 A·PM-160 A', 220, 'N', 'PRM_DISCOUNT_POLICY_RULE', 'MAX_ISSUE_QTY', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V67'),
(103164, 1601, 'DATA_CHANGE_TARGET', 'DCT_0023', '할인 정책 · 예산 금액', 'Discount Policy · Budget Amount', '프로모션 PM-36 B·PM-37 A, SY-53 A, 칸이 적용 규칙으로 옮겨짐 PM-154 A·PM-160 A', 230, 'N', 'PRM_DISCOUNT_POLICY_RULE', 'BUDGET_AMT', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V67'),
(103165, 1601, 'DATA_CHANGE_TARGET', 'DCT_0024', '할인 정책 · 사용 여부', 'Discount Policy · Use Flag', '프로모션 PM-37 A·PM-39 A, SY-53 A', 240, 'N', 'PRM_DISCOUNT_POLICY', 'USE_YN', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V67'),
(103166, 1601, 'DATA_CHANGE_TARGET', 'DCT_0025', '할인 정책 · 고객 표시 이름', 'Discount Policy · Customer Display Name', '프로모션 PM-47 A, SY-53 A', 250, 'N', 'PRM_DISCOUNT_POLICY', 'CUSTOMER_DISPLAY_NM', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V67'),
(103167, 1601, 'DATA_CHANGE_TARGET', 'DCT_0026', '할인 정책 · 유의 사항', 'Discount Policy · Notice', '프로모션 PM-47 A, SY-53 A', 260, 'N', 'PRM_DISCOUNT_POLICY', 'NOTICE_DESC', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V67'),
(105234, 1601, 'DATA_CHANGE_TARGET', 'DCT_0166', '임직원 할인 한도 · 조정 금액', 'Employee Discount Limit · Adjusted Amount', '회원 C-312 A', 1660, 'N', 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT', 'ADJUSTED_LIMIT_AMT', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V67'),
(105235, 1601, 'DATA_CHANGE_TARGET', 'DCT_0167', '임직원 할인 한도 · 조정 사유', 'Employee Discount Limit · Adjustment Reason', '회원 C-312 A', 1670, 'N', 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT', 'LIMIT_ADJUST_REASON_CD', 'VALUE', '2차', NULL, 'SYSTEM', 'FLYWAY:V67');
