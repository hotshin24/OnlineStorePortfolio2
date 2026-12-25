-- V155__scm_supplier_bank_account_seed.sql: 협력사 지급 계좌의 상태 이력 대상 1개, 데이터 변경 대상 1개(협력사 연락처가 바뀐 때), 정책값 4개(바뀐 연락처 유예, 하도급 판정의 회사 전제 3개)
-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: WC-428 C, 연락처유예 A (2026-12-25 11:29 승인), WC-438 A·NS-123 A (11:10 승인). 회사 전제 3개는 발주의 하도급 적용 판정(19번)이 읽는다.

SET NAMES utf8mb4;

-- STATUS_HIST_TARGET 상태 이력 대상
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(105902, 1581, 'STATUS_HIST_TARGET', 'SCM_SUPPLIER_BANK_ACCOUNT', '협력사 지급 계좌', 'Supplier Bank Account', '계좌 상태 (생산·소싱 WC-428 C). 보관: 원래 행과 같이 (SY-67 A와 같은 기준). 4차', 500, 'N', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V155');

-- DATA_CHANGE_TARGET 연락처가 언제 바뀌었는지. 값은 남기지 않는다
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(105919, 1601, 'DATA_CHANGE_TARGET', 'DCT_0176', '협력사 · 담당자 연락처', 'Supplier · Contact', '생산·소싱 WC-428 C', 1760, 'N', 'SCM_SUPPLIER', 'CONTACT_JSON_ENC', 'FACT', '4차', NULL, 'SYSTEM', 'FLYWAY:V155');

-- SOURCING_POLICY 정책값. 유예 일수는 승인한 30일보다 줄일 수 없다
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104315, 1887, 'SOURCING_POLICY', 'SUPPLIER_CONTACT_HOLD_DAYS', '바뀐 협력사 연락처 확인 사용 유예 일수', 'Supplier Contact Hold Days', '이 일수 안에 바뀐 연락처로는 계좌를 확인하지 못한다. 연락처를 먼저 바꾸고 계좌를 바꾸는 사기를 막는다 (WC-428 C).', 130, 'Y', '30', 'DAY', 'INTEGER', '30', '365', 'SYSTEM', 'FLYWAY:V155'),
(104328, 1887, 'SOURCING_POLICY', 'COMPANY_ANNUAL_REVENUE_AMT', '회사 직전 연도 매출액', 'Company Annual Revenue Amount', '2025년 3,750억 원(회사 전제). 2조 원을 넘으면 중견기업 발주도 하도급법 적용 (WC-438 A, NS-123 A).', 140, 'Y', '375000000000', 'KRW', 'INTEGER', '0', '100000000000000', 'SYSTEM', 'FLYWAY:V155'),
(104329, 1887, 'SOURCING_POLICY', 'COMPANY_BUSINESS_GROUP_YN', '상호출자제한기업집단 소속 여부', 'Company Business Group Yes or No', 'Y이면 중견기업 발주도 하도급법 적용 (WC-438 A, NS-123 A).', 150, 'Y', 'N', NULL, 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V155'),
(104330, 1887, 'SOURCING_POLICY', 'COMPANY_PREMISE_CONFIRMED_DT', '회사 전제 확인 일자', 'Company Premise Confirmed Date', '매출액과 기업집단 여부를 확인한 날. 1년이 지나면 매일 검증이 알림 (WC-438 A, NS-123 A).', 160, 'Y', '2026-12-25', NULL, 'DATE', NULL, NULL, 'SYSTEM', 'FLYWAY:V155');
