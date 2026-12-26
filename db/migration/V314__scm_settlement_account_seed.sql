-- V314__scm_settlement_account_seed.sql: 정산 계정 3개(선수금, 선급비용, 미지급금)와 정책값 2개(부가세 끝수, PG 수수료의 달)
-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: WC-458 A (2026-12-25 15:13 승인), WC-459 B (15:19 승인). 계정과목과 처리 기준, 정책값 둘은 회계 검토 전이라 미확정이다.

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104009, 1809, 'SETTLEMENT_ACCOUNT', 'ADVANCE_RECEIVED', '선수금', 'Advance Received', '대변. 결제는 받았지만 아직 매출로 인식하지 않은 돈. 배송 완료되면 매출로, 환불하면 줄어듦 [확인 필요: 회계] (WC-458 A)', 290, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V314'),
(104010, 1809, 'SETTLEMENT_ACCOUNT', 'PREPAID_EXPENSE', '선급비용', 'Prepaid Expense', '차변. 상자는 나갔지만 아직 비용으로 넣지 않은 운임(월 잔액의 미인식 운임과 같은 금액) [확인 필요: 회계] (WC-458 A)', 300, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V314'),
(104011, 1809, 'SETTLEMENT_ACCOUNT', 'OTHER_PAYABLE', '미지급금', 'Other Payable', '대변. 택배사, 알림 업체처럼 물건값이 아닌 청구의 줄 돈. 물건값은 외상매입금 [확인 필요: 회계] (WC-458 A)', 310, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V314'),
(104013, 1811, 'SETTLEMENT_POLICY', 'VAT_ROUND_HALF_UP_YN', '부가세 원 미만 반올림 여부', 'VAT Half-Up Rounding', 'N = 버림, Y = 반올림. 매출 원장 줄마다 계산하고 월 합계는 줄의 합이다. 회계 검토 전이라 확정이 아니다 [확인 필요: 회계]. 이미 넣은 줄은 값을 바꿔도 다시 계산하지 않는다. (WC-459 B).', 110, 'Y', 'N', 'NONE', 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V314'),
(104014, 1811, 'SETTLEMENT_POLICY', 'PG_FEE_ON_PAYOUT_MONTH_YN', 'PG 수수료 입금월 인식 여부', 'PG Fee Recognized in Payout Month', 'N = 거래한 달의 비용, Y = 입금된 달의 비용. 회계 검토 전이라 확정이 아니다 [확인 필요: 회계]. 가마감한 달은 바꾸지 않는다. (WC-459 B).', 120, 'Y', 'N', 'NONE', 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V314');
