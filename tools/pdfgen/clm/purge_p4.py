"""반품 금액 상세를 주문 10년 삭제(ORD_TEN_YEAR_PURGE_ONE)에 넣는 단계 (WC-466 A). 2번의 ddl/next/purge.py가 STEPS에 옮긴다.
클레임 상품과 환불 요청을 가리키므로 둘보다 먼저 지운다. 정정 줄이 앞 줄을 가리켜 순번이 큰 것부터 지운다.
정산 매출 원장은 이 표를 FK로 가리키지 않고 키에 번호만 적으므로 막지 않는다."""
STEPS = [
 ('반품 금액 상세', 'BEFORE_ORDER', '4차', 'WC-466 A', """
  DELETE FROM CLM_RETURN_AMOUNT_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = p_order) ORDER BY CORRECTION_SN DESC;
"""),
]
GUARDS = {}
