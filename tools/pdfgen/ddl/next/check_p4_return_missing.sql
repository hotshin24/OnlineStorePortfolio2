-- 반품 환불은 있는데 금액 상세가 없는 것 (WC-466 A, 27번). check_p4_money.sql과 파일을 나눈 까닭: Flyway의 기록 표(flyway_schema_history)를 읽으므로 Flyway로 만든 DB에서만 돈다.
-- 기준은 V322가 적용된 때다. 그 앞의 반품은 상세를 지어내지 않으므로 보지 않는다. 0원이라 환불 요청이 없는 반품은 찾지 못한다.
-- 미수령 환불(MISSING_REFUND)은 WC-469의 답이 올 때까지 뺀다.
-- [RETURN_AMOUNT_MISSING] V322를 적용한 뒤의 반품 환불 요청(도착, 회수 중 분실, 심사로 받아들인 분실)인데 금액 상세가 없음
SELECT 'RETURN_AMOUNT_MISSING', COUNT(*) FROM PAY_REFUND_REQUEST r WHERE (r.REFUND_REQUEST_KEY_VAL LIKE 'WITHDRAW:%' OR r.REFUND_REQUEST_KEY_VAL LIKE 'WITHDRAW\_LOST:%') AND r.REQUESTED_AT >= (SELECT MIN(installed_on) FROM flyway_schema_history WHERE version = '322' AND success = 1) AND NOT EXISTS (SELECT 1 FROM CLM_POST_SALE_REFUND_DETAIL d WHERE d.REFUND_REQUEST_ID = r.REFUND_REQUEST_ID);
