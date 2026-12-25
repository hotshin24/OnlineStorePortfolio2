-- V159__scm_settlement_seed.sql: 정산의 계정 28개와 회사 계좌 2개, 정책값 10개와 생산·소싱 정책값 3개, 보유 사유 2개, 상태 이력 대상 3개, 데이터 변경 대상 8개, 메뉴 4개의 권한 17개
-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: AD-32 A·AD-33 A(메뉴와 역할), SY-62 A(이력), WC-22 A·WC-36 A·WC-59 A(계정, 회사 계좌), WC-56 A(보유 사유), 기준값-4차 조건부 A(2026-12-25 12:27).
-- 넣지 않은 것: 값이 아직 정해지지 않은 정책값 없음, 하도급 지연 이자율(공식 고시 확인 전), 정산 배치 작업 행(서버 코드와 함께 넣어야 배치 시험이 통과한다).

SET NAMES utf8mb4;

-- 그룹 3개. 계정과 회사 계좌는 관리자가 값을 더하는 그룹이라 DB의 값 검사가 없다
INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1811, 'SETTLEMENT_POLICY', '정산 정책 기준값', 'Settlement Policy Threshold', 'SCM', '정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT', '배치·애플리케이션 판단 기준값 (CM-15 A~CM-17 A)', 'SYSTEM', 'FLYWAY:V159'),
(1809, 'SETTLEMENT_ACCOUNT', '전기 계정', 'Settlement Account', 'SCM', '회계 시스템 계정 번호', 'TEXT', '보통 차대 구분', 'TEXT', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, '회계 전기 자료·손실·조정 원장·운임 배분의 ACCOUNT_CD. ATTR1 회계 시스템 계정 번호 [확인 필요: 회계], ATTR2 보통 차대 구분. (WC-22 A, WC-32 A, WC-59 A)', 'SYSTEM', 'FLYWAY:V159'),
(1810, 'COMPANY_BANK_ACCOUNT', '회사 계좌', 'Company Bank Account', 'SCM', '은행 코드', 'TEXT', '마스킹 계좌번호', 'TEXT', NULL, '용도', 'TEXT', NULL, NULL, NULL, NULL, NULL, '회사 계좌 거래 내역 COMPANY_ACCOUNT_CD. ATTR1 은행 코드, ATTR2 마스킹 계좌번호, ATTR3 용도. 전체 계좌번호는 두지 않는다. (WC-36 A)', 'SYSTEM', 'FLYWAY:V159');

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103908, 1809, 'SETTLEMENT_ACCOUNT', 'PRODUCT_SALES', '상품 매출', 'Product Sales', '대변', 10, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103909, 1809, 'SETTLEMENT_ACCOUNT', 'DELIVERY_FEE_SALES', '배송비 매출', 'Delivery Fee Sales', '대변', 20, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103910, 1809, 'SETTLEMENT_ACCOUNT', 'VAT_PAYABLE', '부가세 예수금', 'VAT Payable', '대변', 30, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103911, 1809, 'SETTLEMENT_ACCOUNT', 'COST_OF_GOODS_SOLD', '매출원가', 'Cost of Goods Sold', '차변', 40, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103912, 1809, 'SETTLEMENT_ACCOUNT', 'INVENTORY', '재고자산', 'Inventory', '차변', 50, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103913, 1809, 'SETTLEMENT_ACCOUNT', 'FREIGHT_EXPENSE', '운반비', 'Freight Expense', '차변. 출고·회수 운임, 포장재, 기타 비주문 출고 (WC-59 A, WC-63 B)', 60, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103914, 1809, 'SETTLEMENT_ACCOUNT', 'PAYMENT_FEE', '지급수수료 (PG)', 'Payment Fee', '차변', 70, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103915, 1809, 'SETTLEMENT_ACCOUNT', 'NOTIFICATION_EXPENSE', '통신비 (알림)', 'Notification Expense', '차변', 80, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103916, 1809, 'SETTLEMENT_ACCOUNT', 'AFFILIATE_COMMISSION', '제휴 수수료', 'Affiliate Commission', '차변', 90, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103917, 1809, 'SETTLEMENT_ACCOUNT', 'ADVERTISING_EXPENSE', '광고선전비', 'Advertising Expense', '차변. 협찬 물건값과 출고 운임 (배송 DC-206 A)', 100, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103918, 1809, 'SETTLEMENT_ACCOUNT', 'SAMPLE_EXPENSE', '견본비', 'Sample Expense', '차변. 임직원 샘플 물건값과 출고 운임 (배송 DC-206 A)', 110, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103919, 1809, 'SETTLEMENT_ACCOUNT', 'CUSTOMER_COMPENSATION', '고객 보상비', 'Customer Compensation', '차변. 보상품 물건값과 출고 운임 (배송 DC-206 A)', 120, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103942, 1809, 'SETTLEMENT_ACCOUNT', 'SALES_PROMOTION_EXPENSE', '판매촉진비', 'Sales Promotion Expense', '차변. 주문에 딸려 나간 사은품 (WC-59 A)', 130, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103943, 1809, 'SETTLEMENT_ACCOUNT', 'REPAIR_EXPENSE', '수선비', 'Repair Expense', '차변. 수선에 쓴 부자재 (WC-59 A)', 140, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103920, 1809, 'SETTLEMENT_ACCOUNT', 'LOSS', '잡손실·대손', 'Loss', '차변. 차지백·과다 환불, 재고·사은품·운영자재 폐기와 실사 부족 (WC-59 A)', 150, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103921, 1809, 'SETTLEMENT_ACCOUNT', 'COMPENSATION_INCOME', '배상 수익', 'Compensation Income', '대변. 택배사 배상', 160, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103922, 1809, 'SETTLEMENT_ACCOUNT', 'DEPOSIT_LIABILITY', '예치금 부채', 'Deposit Liability', '대변', 170, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103923, 1809, 'SETTLEMENT_ACCOUNT', 'POINT_LIABILITY', '적립금 부채', 'Point Liability', '대변', 180, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103924, 1809, 'SETTLEMENT_ACCOUNT', 'WITHHOLDING_TAX_PAYABLE', '원천세 예수금', 'Withholding Tax Payable', '대변', 190, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103925, 1809, 'SETTLEMENT_ACCOUNT', 'RECEIVABLE', '미수금 (PG)', 'Receivable', '차변', 200, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103951, 1809, 'SETTLEMENT_ACCOUNT', 'ACCOUNTS_PAYABLE', '외상매입금', 'Accounts Payable', '대변. 생산·소싱 매입 확정 (WC-72 A)', 210, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103952, 1809, 'SETTLEMENT_ACCOUNT', 'PREPAYMENT', '선급금', 'Prepayment', '차변. 선급 지급, 선급 상계 때 대변 (WC-72 A)', 220, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103953, 1809, 'SETTLEMENT_ACCOUNT', 'BANK_DEPOSIT', '보통예금', 'Bank Deposit', '대변. 협력사 지급 (WC-72 A)', 230, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103954, 1809, 'SETTLEMENT_ACCOUNT', 'INTEREST_EXPENSE', '이자비용', 'Interest Expense', '차변. 하도급 지연 이자 (WC-72 A)', 240, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103955, 1809, 'SETTLEMENT_ACCOUNT', 'FOREIGN_EXCHANGE_LOSS', '외환차손', 'Foreign Exchange Loss', '차변. 환차손 (WC-69 A)', 250, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103956, 1809, 'SETTLEMENT_ACCOUNT', 'FOREIGN_EXCHANGE_GAIN', '외환차익', 'Foreign Exchange Gain', '대변. 환차익 (WC-69 A)', 260, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103957, 1809, 'SETTLEMENT_ACCOUNT', 'VAT_RECEIVABLE', '부가세 대급금', 'VAT Receivable', '차변. 매입세액 (WC-72 A)', 270, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103959, 1809, 'SETTLEMENT_ACCOUNT', 'BULK_SALE_SALES', '처분 매출', 'Bulk Sale Sales', '대변. 창고 일괄 매각의 공급가액, 장부가는 매출원가로. 상품 매출과 나눠 일반 판매 통계·순매출에 넣지 않음 [확인 필요: 회계] (WC-269 A)', 280, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103926, 1810, 'COMPANY_BANK_ACCOUNT', 'OPERATING', '운영 계좌', 'Operating Account', 'PG 입금, 업체 대금', 10, 'Y', NULL, NULL, 'PG 입금, 업체 대금', NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103927, 1810, 'COMPANY_BANK_ACCOUNT', 'REFUND', '환불·출금 계좌', 'Refund Account', '예치금 출금, 계좌 송금 환불, 제휴 지급', 20, 'Y', NULL, NULL, '예치금 출금, 계좌 송금 환불, 제휴 지급', NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103928, 1811, 'SETTLEMENT_POLICY', 'ESCROW_PAYOUT_DUE_DAYS', '결제대금예치 지급 확인 일수', 'Escrow Payout Due Days', '구매 확정 등록 뒤 이 일수가 지나도 지급이 없으면 차이 건. 내부 처리 목표이고 줄 돈을 늦출 근거가 아니다 (기준값-4차 A) [확인 필요: PG 계약] 허용 범위 1 ~ 30 (공통코드 CM-56 A). (WC-29 A).', 10, 'Y', '7', 'DAY', 'INTEGER', '1', '30', 'SYSTEM', 'FLYWAY:V159'),
(103929, 1811, 'SETTLEMENT_POLICY', 'NOTIFICATION_COUNT_DIFF_RT', '알림 청구 건수 차이 허용 비율', 'Notification Count Difference Rate', '이 비율을 넘으면 차이 건. 경고 기준일 뿐이고 이하인 차이도 정상으로 처리하지 않고 건수를 남긴다 (기준값-4차 A) 허용 범위 0 ~ 10 (공통코드 CM-56 A). (WC-34 A).', 20, 'Y', '1', 'PERCENT', 'DECIMAL', '0', '10', 'SYSTEM', 'FLYWAY:V159'),
(103930, 1811, 'SETTLEMENT_POLICY', 'BANK_MATCH_WAIT_DAYS', '계좌 대사 대기 일수', 'Bank Match Wait Days', '완료로 적힌 이체가 이 일수 안에 계좌에 없으면 차이 건. 내부 처리 목표이고 줄 돈을 늦출 근거가 아니다 (기준값-4차 A) 허용 범위 1 ~ 10 (공통코드 CM-56 A). (WC-37 B).', 30, 'Y', '3', 'DAY', 'INTEGER', '1', '10', 'SYSTEM', 'FLYWAY:V159'),
(103931, 1811, 'SETTLEMENT_POLICY', 'OTHER_POINT_TAXABLE_YN', '기타 적립금 과세 포함 여부', 'Other Point Taxable', 'Y면 리뷰·이벤트·보상 적립금 사용액을 과세 금액에 넣는다. 세무 확인 뒤 바꾸면 그 뒤 마감하는 달부터 [확인 필요: 세무] (WC-42 A).', 40, 'Y', 'Y', NULL, 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103932, 1811, 'SETTLEMENT_POLICY', 'EMPLOYEE_DISCOUNT_VAT_YN', '임직원 할인 차액 과세 포함 여부', 'Employee Discount VAT', 'N이면 차액을 줄로만 보이고 합계에 넣지 않는다. 실제 운영 전에 세무 확인을 마친다 [확인 필요: 세무] (WC-44 A).', 50, 'Y', 'N', NULL, 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103944, 1811, 'SETTLEMENT_POLICY', 'FREE_SUPPLY_VAT_YN', '무상 제공 과세 포함 여부', 'Free Supply VAT', 'N이면 협찬·보상품의 시가를 줄로만 보이고 합계에 넣지 않는다. 실제 운영 전에 세무 확인을 마친다 [확인 필요: 세무] (WC-61 A).', 60, 'Y', 'N', NULL, 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103933, 1811, 'SETTLEMENT_POLICY', 'WITHHOLDING_INCOME_TAX_RT', '사업소득 원천징수 세율', 'Withholding Income Tax Rate', '소득세법 129조 1항 3호 (WC-54 A).', 70, 'Y', '3', 'PERCENT', 'DECIMAL', '0', '100', 'SYSTEM', 'FLYWAY:V159'),
(103934, 1811, 'SETTLEMENT_POLICY', 'LOCAL_INCOME_TAX_RT', '지방소득세 비율', 'Local Income Tax Rate', '소득세의 10% [확인 필요: 세무] (WC-54 A).', 80, 'Y', '10', 'PERCENT', 'DECIMAL', '0', '100', 'SYSTEM', 'FLYWAY:V159'),
(103935, 1811, 'SETTLEMENT_POLICY', 'LEDGER_RETENTION_PERIOD', '정산 장부 보관 기간', 'Settlement Ledger Retention Period', '결산 확정 일시 뒤 (상법 33조 10년) (WC-49 A). 지우는 기간이라 화면에서 고치지 않는다.', 90, 'N', '120', 'MONTH', 'INTEGER', '120', '240', 'SYSTEM', 'FLYWAY:V159'),
(103936, 1811, 'SETTLEMENT_POLICY', 'RECONCILIATION_RETENTION_PERIOD', '정산 대사 자료 보관 기간', 'Settlement Reconciliation Retention Period', '신고 기한 뒤 (국세기본법 85조의3 2항 5년) (WC-49 A). 지우는 기간이라 화면에서 고치지 않는다.', 100, 'N', '60', 'MONTH', 'INTEGER', '60', '240', 'SYSTEM', 'FLYWAY:V159'),
(104263, 1887, 'SOURCING_POLICY', 'STANDARD_FREIGHT_COST_RT', '표준 운임 비율', 'Standard Freight Cost Rate', '상품 대가 대비 운임. 시뮬레이션 전용이고 원가, 세금, 정산에는 쓰지 않는다 (기준값-4차 A) 허용 범위 0 ~ 50 (공통코드 CM-56 A). (WC-238 A).', 310, 'Y', '5', 'PERCENT', 'DECIMAL', '0', '50', 'SYSTEM', 'FLYWAY:V159'),
(104264, 1887, 'SOURCING_POLICY', 'STANDARD_CUSTOMS_DUTY_RT', '표준 관세 비율', 'Standard Customs Duty Rate', '과세가격 대비 관세. 시뮬레이션 전용이고 원가, 세금, 정산에는 쓰지 않는다 (기준값-4차 A) 허용 범위 0 ~ 50 (공통코드 CM-56 A). (WC-238 A).', 320, 'Y', '13', 'PERCENT', 'DECIMAL', '0', '50', 'SYSTEM', 'FLYWAY:V159'),
(104265, 1887, 'SOURCING_POLICY', 'LEADTIME_DIFF_ALERT_DAYS', '리드타임 차이 알림 일수', 'Lead Time Difference Alert Days', '실제 평균과 재고 등급 표준 조달 일수 차이가 넘으면 알림 (기준값-4차 A) 허용 범위 1 ~ 90 (공통코드 CM-56 A). (WC-229 A).', 330, 'Y', '7', 'DAY', 'INTEGER', '1', '90', 'SYSTEM', 'FLYWAY:V159');

INSERT INTO SYS_CODE_GROUP_COLUMN (CODE_GROUP_ID, TABLE_NM, COLUMN_NM, CHECK_CONSTRAINT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1809, 'SCM_SETTLEMENT_FREIGHT_COST_ALLOCATION', 'ACCOUNT_CD', 'N', 'SYSTEM', 'FLYWAY:V159'),
(1809, 'SCM_SETTLEMENT_ADJUSTMENT_LEDGER', 'ACCOUNT_CD', 'N', 'SYSTEM', 'FLYWAY:V159'),
(1809, 'SCM_SETTLEMENT_JOURNAL_SUMMARY', 'ACCOUNT_CD', 'N', 'SYSTEM', 'FLYWAY:V159'),
(1810, 'SCM_SETTLEMENT_BANK_TRANSACTION', 'COMPANY_ACCOUNT_CD', 'N', 'SYSTEM', 'FLYWAY:V159');

-- PII_RETENTION_REASON 보유 사유
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103937, 1007, 'PII_RETENTION_REASON', 'AFFILIATE_CONTRACT', '제휴 계약 정보', 'Affiliate Contract', '제휴처 행의 계좌번호·연락처. 기산은 마지막 지급·이월 정리 확인일, 기간 0일 (WC-56 A)', 710, 'N', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(103938, 1007, 'PII_RETENTION_REASON', 'AFFILIATE_TAX_RECORD', '제휴 원천징수 기록', 'Affiliate Tax Record', '분리 보관한 이름·주민등록번호. 신고 기한 + 60개월 (국세기본법 85조의3 2항, WC-56 A). 기산 [확인 필요: 세무]', 720, 'N', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159');

-- STATUS_HIST_TARGET 상태 이력 대상
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104021, 1581, 'STATUS_HIST_TARGET', 'SCM_SETTLEMENT_AFFILIATE', '제휴처', 'Affiliate', '제휴 상태 AFFILIATE_STATUS_CD (정산 WC-38 A). 보관: 원래 행과 같이 (SY-62 A). 4차', 510, 'N', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(104022, 1581, 'STATUS_HIST_TARGET', 'SCM_SETTLEMENT_AFFILIATE_PAYOUT', '제휴 지급 대장', 'Affiliate Payout', '지급 상태 AFFILIATE_PAYOUT_STATUS_CD (정산 WC-38 A, WC-51 A). 보관: 원래 행과 같이 (SY-62 A). 4차', 520, 'N', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159'),
(104023, 1581, 'STATUS_HIST_TARGET', 'SCM_SETTLEMENT_MONTHLY_CLOSING', '월 정산 마감', 'Monthly Settlement Closing', '정산 마감 상태 SETTLEMENT_CLOSING_STATUS_CD (정산 WC-51 A). 보관: 원래 행과 같이 (SY-62 A). 4차', 530, 'N', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V159');

-- DATA_CHANGE_TARGET 데이터 변경 대상
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104027, 1601, 'DATA_CHANGE_TARGET', 'DCT_0091', '제휴처 · 현재 수수료율', 'Affiliate · Current Commission Rate', '정산 WC-38 A, SY-62 A', 910, 'N', 'SCM_SETTLEMENT_AFFILIATE', 'COMMISSION_RT', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V159'),
(104028, 1601, 'DATA_CHANGE_TARGET', 'DCT_0092', '제휴처 · 다음 수수료율', 'Affiliate · Next Commission Rate', '정산 WC-38 A, SY-62 A', 920, 'N', 'SCM_SETTLEMENT_AFFILIATE', 'NEXT_COMMISSION_RT', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V159'),
(104029, 1601, 'DATA_CHANGE_TARGET', 'DCT_0093', '제휴처 · 계약 종료 일자', 'Affiliate · Contract End Date', '정산 WC-38 A, SY-62 A', 930, 'N', 'SCM_SETTLEMENT_AFFILIATE', 'CONTRACT_END_DT', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V159'),
(104030, 1601, 'DATA_CHANGE_TARGET', 'DCT_0094', '제휴처 · 지급 계좌번호', 'Affiliate · Payout Account Number', '정산 WC-38 A, WC-53 A, SY-62 A', 940, 'N', 'SCM_SETTLEMENT_AFFILIATE', 'ACCOUNT_NUMBER_ENC', 'FACT', '4차', NULL, 'SYSTEM', 'FLYWAY:V159'),
(104031, 1601, 'DATA_CHANGE_TARGET', 'DCT_0095', 'PG 수수료 계약 · 수수료율', 'PG Fee Contract · Fee Rate', '정산 WC-35 A, SY-62 A', 950, 'N', 'SCM_SETTLEMENT_PG_FEE_CONTRACT', 'FEE_RT', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V159'),
(104032, 1601, 'DATA_CHANGE_TARGET', 'DCT_0096', 'PG 수수료 계약 · 무이자 개월별 분담률', 'PG Fee Contract · Interest Free Share Rate', '정산 WC-35 A, SY-62 A', 960, 'N', 'SCM_SETTLEMENT_PG_FEE_CONTRACT', 'INTEREST_FREE_SHARE_JSON', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V159'),
(104033, 1601, 'DATA_CHANGE_TARGET', 'DCT_0097', 'PG 수수료 계약 · 적용 시작 일자', 'PG Fee Contract · Apply Start Date', '정산 WC-35 A, SY-62 A', 970, 'N', 'SCM_SETTLEMENT_PG_FEE_CONTRACT', 'APPLY_START_DT', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V159'),
(104034, 1601, 'DATA_CHANGE_TARGET', 'DCT_0098', 'PG 수수료 계약 · 적용 종료 일자', 'PG Fee Contract · Apply End Date', '정산 WC-35 A, SY-62 A', 980, 'N', 'SCM_SETTLEMENT_PG_FEE_CONTRACT', 'APPLY_END_DT', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V159');

-- 메뉴와 권한. 지급명세서 내려받기(DOWNLOAD)는 주민등록번호가 들어 인터넷망 차단 대상
INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(155, 'SCM_SETTLEMENT_RECONCILIATION', 'READ', '정산 대사', 340, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(156, 'SCM_SETTLEMENT_RECONCILIATION', 'WRITE', '정산 대사', 340, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(157, 'SCM_SETTLEMENT_RECONCILIATION', 'APPROVE', '정산 대사', 340, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(158, 'SCM_SETTLEMENT_RECONCILIATION', 'EXPORT', '정산 대사', 340, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(159, 'SCM_SETTLEMENT_AFFILIATE', 'READ', '제휴 지급', 350, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(160, 'SCM_SETTLEMENT_AFFILIATE', 'WRITE', '제휴 지급', 350, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(161, 'SCM_SETTLEMENT_AFFILIATE', 'APPROVE', '제휴 지급', 350, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(162, 'SCM_SETTLEMENT_AFFILIATE', 'EXPORT', '제휴 지급', 350, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(163, 'SCM_SETTLEMENT_ADJUSTMENT', 'READ', '손실·조정', 360, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(164, 'SCM_SETTLEMENT_ADJUSTMENT', 'WRITE', '손실·조정', 360, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(165, 'SCM_SETTLEMENT_ADJUSTMENT', 'APPROVE', '손실·조정', 360, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(166, 'SCM_SETTLEMENT_ADJUSTMENT', 'EXPORT', '손실·조정', 360, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(167, 'SCM_SETTLEMENT_CLOSING', 'READ', '월 마감·보고', 370, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(168, 'SCM_SETTLEMENT_CLOSING', 'WRITE', '월 마감·보고', 370, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(169, 'SCM_SETTLEMENT_CLOSING', 'APPROVE', '월 마감·보고', 370, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(170, 'SCM_SETTLEMENT_CLOSING', 'EXPORT', '월 마감·보고', 370, 'Y', 'N', 'SYSTEM', 'FLYWAY:V159'),
(171, 'SCM_SETTLEMENT_AFFILIATE', 'DOWNLOAD', '제휴 지급', 350, 'Y', 'Y', 'SYSTEM', 'FLYWAY:V159');
-- 1 최고 관리자 전부 / 142 재무 담당: 조회, 등록, 자료 내려받기 / 143 재무 승인자: 조회, 승인, 자료 내려받기, 지급명세서
INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1, 155, 'SYSTEM', 'FLYWAY:V159'),
(1, 156, 'SYSTEM', 'FLYWAY:V159'),
(1, 157, 'SYSTEM', 'FLYWAY:V159'),
(1, 158, 'SYSTEM', 'FLYWAY:V159'),
(1, 159, 'SYSTEM', 'FLYWAY:V159'),
(1, 160, 'SYSTEM', 'FLYWAY:V159'),
(1, 161, 'SYSTEM', 'FLYWAY:V159'),
(1, 162, 'SYSTEM', 'FLYWAY:V159'),
(1, 163, 'SYSTEM', 'FLYWAY:V159'),
(1, 164, 'SYSTEM', 'FLYWAY:V159'),
(1, 165, 'SYSTEM', 'FLYWAY:V159'),
(1, 166, 'SYSTEM', 'FLYWAY:V159'),
(1, 167, 'SYSTEM', 'FLYWAY:V159'),
(1, 168, 'SYSTEM', 'FLYWAY:V159'),
(1, 169, 'SYSTEM', 'FLYWAY:V159'),
(1, 170, 'SYSTEM', 'FLYWAY:V159'),
(1, 171, 'SYSTEM', 'FLYWAY:V159'),
(142, 155, 'SYSTEM', 'FLYWAY:V159'),
(142, 156, 'SYSTEM', 'FLYWAY:V159'),
(142, 158, 'SYSTEM', 'FLYWAY:V159'),
(142, 159, 'SYSTEM', 'FLYWAY:V159'),
(142, 160, 'SYSTEM', 'FLYWAY:V159'),
(142, 162, 'SYSTEM', 'FLYWAY:V159'),
(142, 163, 'SYSTEM', 'FLYWAY:V159'),
(142, 164, 'SYSTEM', 'FLYWAY:V159'),
(142, 166, 'SYSTEM', 'FLYWAY:V159'),
(142, 167, 'SYSTEM', 'FLYWAY:V159'),
(142, 168, 'SYSTEM', 'FLYWAY:V159'),
(142, 170, 'SYSTEM', 'FLYWAY:V159'),
(143, 155, 'SYSTEM', 'FLYWAY:V159'),
(143, 157, 'SYSTEM', 'FLYWAY:V159'),
(143, 158, 'SYSTEM', 'FLYWAY:V159'),
(143, 159, 'SYSTEM', 'FLYWAY:V159'),
(143, 161, 'SYSTEM', 'FLYWAY:V159'),
(143, 162, 'SYSTEM', 'FLYWAY:V159'),
(143, 163, 'SYSTEM', 'FLYWAY:V159'),
(143, 165, 'SYSTEM', 'FLYWAY:V159'),
(143, 166, 'SYSTEM', 'FLYWAY:V159'),
(143, 167, 'SYSTEM', 'FLYWAY:V159'),
(143, 169, 'SYSTEM', 'FLYWAY:V159'),
(143, 170, 'SYSTEM', 'FLYWAY:V159'),
(143, 171, 'SYSTEM', 'FLYWAY:V159');
