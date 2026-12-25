-- V299__comment_scm_bank_matched_table.sql: 3차 테이블 0개, 앞 테이블 1개 고침
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 정산 WC-455 A의 설명

SET NAMES utf8mb4;

ALTER TABLE SCM_SETTLEMENT_BANK_TRANSACTION
  MODIFY COLUMN MATCHED_TABLE_NM VARCHAR(64) NULL COMMENT '맞춘 테이블 물리명 | Matched Table Physical Name | 값 참조 (WC-36 A). 예: PAY_DEPOSIT_PAYOUT_REQUEST, SCM_SUPPLIER_PAYMENT(협력사 대금, WC-70 A), 택배사 배상 입금이면 DLV_WAYBILL_ACCIDENT 또는 DLV_PICKUP_WAYBILL_ACCIDENT (WC-66 A). 업체 대금처럼 우리 행이 없으면 NULL.';
