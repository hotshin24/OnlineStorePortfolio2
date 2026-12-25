-- V218__comment_sales_stat.sql: 상품 판매 일 집계의 취소 수량 설명을 설계 원본과 같게 (2번). 값과 형식은 그대로다.
-- V42(STB-111)가 세는 방법을 바꾸었고 설계 원본의 설명도 바뀌었는데 DB의 칸 설명만 옛 글이었다.
SET NAMES utf8mb4;

ALTER TABLE PRD_SKU_SALES_DAILY_STAT
  MODIFY COLUMN CANCELED_QTY INT NOT NULL DEFAULT 0 COMMENT '취소 수량 | Cancel Quantity | 그날 취소 처리된 주문 상품 취소 수량 합계(1차는 결품 취소, 고객의 출고 전 취소, 못 받은 수량의 환불). 원래 결제 일자 행은 고치지 않는다 (PC-337 A).';
