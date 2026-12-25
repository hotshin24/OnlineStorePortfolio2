-- V323__scm_settlement_return_policy_seed.sql: 정산 정책값 1개(반품의 매출을 빼는 날)
-- tools/pdfgen/sou/seed_p4.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: WC-467 A (2026-12-25 15:48 승인). 실제 회계상 매출 차감 시점은 회계 검토 전까지 미확정이다.

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104016, 1811, 'SETTLEMENT_POLICY', 'RETURN_REVENUE_ON_REFUND_YN', '반품 매출 환불일 차감 여부', 'Return Revenue Deducted on Refund', 'N = 검수를 확정한 날에 매출을 뺌, Y = 환불이 끝난 날에 뺌. 어느 쪽이든 도착할 때마다 따로 적는다. 회계 검토 전이라 확정이 아니다 [확인 필요: 회계]. (WC-467 A).', 130, 'Y', 'N', 'NONE', 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V323');
