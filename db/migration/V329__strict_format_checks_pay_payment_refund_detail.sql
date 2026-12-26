-- V329__strict_format_checks_pay_payment_refund_detail.sql: 4차 테이블 0개, 앞 테이블 1개 고침
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 위와 같음

SET NAMES utf8mb4;

ALTER TABLE PAY_PAYMENT_REFUND_DETAIL
  DROP CHECK CK_PAY_PAYMENT_REFUND_DETAIL_TRANSFER_REFERENCE_NO,
  ADD CONSTRAINT CK_PAY_PAYMENT_REFUND_DETAIL_TRANSFER_REFERENCE_NO CHECK (REGEXP_LIKE(TRANSFER_REFERENCE_NO, '^RT[0-9]{4}-[0-9]+\\z', 'c'));
