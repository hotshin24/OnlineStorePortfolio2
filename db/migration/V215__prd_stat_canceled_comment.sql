-- V215__prd_stat_canceled_comment.sql: 2차 테이블 0개, 앞 테이블 1개 고침
-- tools/pdfgen/ddl/gen_next.py가 단일 출처에서 만든다. 손으로 고치지 않는다.
-- 근거: 3번의 STB-111(V42)이 단일 출처의 설명만 고친 것을 표에도 반영

SET NAMES utf8mb4;

ALTER TABLE PRD_SKU_SALES_DAILY_STAT
  MODIFY COLUMN CANCELED_QTY INT NOT NULL DEFAULT 0 COMMENT '취소 수량 | Cancel Quantity | 그날 취소 처리된 주문 상품 취소 수량 합계(1차는 결품 취소, 고객의 출고 전 취소, 못 받은 수량의 환불). 원래 결제 일자 행은 고치지 않는다 (PC-337 A).';
