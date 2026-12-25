package com.shop.order.service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 주문 상품의 받은 수량이나 반품 수량이 바뀐 것을 알리는 연결 (PM-427 A). 구현이 없으면 아무 일도 하지 않는다.
 * 바뀐 번호만 넘기고 "숨겨라"나 "보여라"를 넘기지 않는다: 구현이 지금 값을 다시 읽어 정하므로 두 번 불러도 결과가 같다.
 * <ul>
 *   <li>부르는 쪽의 트랜잭션 안에서, 재고와 알림까지 끝난 맨 뒤에 한 번 부른다. 주문과 주문 상품 상세는 이미 잠겨 있어야 한다.</li>
 *   <li>구현은 업무 오류를 던지지 않는다. 배송과 반품 처리가 이것 때문에 되돌아가면 안 된다.</li>
 * </ul>
 * 부르는 곳: 배송 완료 입력과 되돌림, 미수령 확정과 환불, 반품 확인, 분실 환불, 구매 확정. 부르지 않는 곳과 까닭: 고객 취소와 출고 확정 무효는 배송 완료 전이라 상품평이 없다.
 * 피킹·검수 결품은 취소 수량만 늘리므로 받은 수량이 그대로다. 받은 뒤의 결품으로 남은 수량이 0이 되는 일은 매일 검증이 찾는다.
 */
public interface OrderItemChangeListener {

    /** @param orderItemIds 번호 순, 겹치지 않음 */
    void onOrderItemsChanged(List<Long> orderItemIds, LocalDateTime now);
}
