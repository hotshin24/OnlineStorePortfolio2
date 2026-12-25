-- V160__scm_company_premise_packaging.sql: 하도급 판정의 회사 전제 정책값 3개와 포장재 하루 차감 작업 행
-- 손으로 쓴 파일. 번호와 작업 번호는 2번이 줌 (2026-12-25).
-- 근거: NS-123 A, WC-438 A (사용자 2026-12-25 11:01, 11:11), 설계 원본 10번 77bfd2e62. 창고 WC-166 B, 재고 IC-527 A, 배치 BT-53 A.
-- 이 작업의 서버 코드(19번)와 함께 합친다. 정책값 행이 없으면 앱이 뜨지 않는다.

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104328, 1887, 'SOURCING_POLICY', 'COMPANY_ANNUAL_REVENUE_AMT', '회사 직전 연도 매출액', 'Company Annual Revenue Amount', '하도급법 적용 판정의 회사 전제. 2조 원을 넘으면 중견기업 협력사에도 적용한다 (WC-438 A, NS-123 A).', 200, 'Y', '375000000000', 'KRW', 'INTEGER', '0', NULL, 'SYSTEM', 'FLYWAY:V160'),
(104329, 1887, 'SOURCING_POLICY', 'COMPANY_BUSINESS_GROUP_YN', '상호출자제한기업집단 소속 여부', 'Company Business Group Flag', '하도급법 적용 판정의 회사 전제. Y면 중견기업 협력사에도 적용한다 (WC-438 A, NS-123 A).', 210, 'Y', 'N', NULL, 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V160'),
(104330, 1887, 'SOURCING_POLICY', 'COMPANY_PREMISE_CONFIRMED_DT', '회사 전제 확인 일자', 'Company Premise Confirmed Date', '매출액과 기업집단 소속을 확인한 날. 1년이 지나면 매일 검증이 다시 확인하라고 알린다 (NS-123 A).', 220, 'Y', '2026-12-25', NULL, 'DATE', NULL, NULL, 'SYSTEM', 'FLYWAY:V160');

INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(68, 'SCM_PACKAGING_DEDUCT', '포장재 차감 (전날 출고 운송장 박스 규격 수만큼 운영자재 차감)', '포장재 차감 (전날 출고 운송장 박스 규격 수만큼 운영자재 차감) (창고 WC-166 B, WC-191 A, 재고 IC-527 A, IC-529 A, 알림 NT-51 A, BT-53 A)', 'SCM', 'APPLICATION', 'Y', 30, 10, '매일 00:30', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V160');
