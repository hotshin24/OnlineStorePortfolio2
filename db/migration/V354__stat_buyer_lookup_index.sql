-- C42-026: V347의 (회원, 결제일) 경로에 주문일 조건도 담아 원장 행 재조회를 피한다.
-- 기존 첫 구매 정의의 ORDERED_AT < 경계 AND PAYMENT_COMPLETED_AT < 경계 둘 다 유지한다.
-- 기존 색인은 다른 조회에서 사용할 수 있으므로 삭제하지 않는다.
ALTER TABLE ORD_ORDER
  ADD KEY IX_ORD_ORDER_STAT_MEMBER_PAID_ORDERED (MEMBER_ID, PAYMENT_COMPLETED_AT, ORDERED_AT);
