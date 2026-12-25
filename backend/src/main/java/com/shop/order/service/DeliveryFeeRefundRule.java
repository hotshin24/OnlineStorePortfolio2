package com.shop.order.service;

import com.shop.claim.mapper.ClaimMapper;
import com.shop.order.domain.OrderShipmentItem;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 처음 낸 배송비를 돌려줄지 정하는 하나의 판단 (배송비-1 A, STB-141). 반품 확인, 피킹 결품, 창고 이동 검수 부족, 못 받은 수량의 환불이 함께 쓴다.
 * <p>주문 상품이 모두 끝났고(취소 + 반품 = 주문 수량) 돌려받은 것이 모두 판매자 잘못(불량, 오배송, 설명과 다름)이면 돌려준다. 단순 변심 반품이 하나라도 섞이면 돌려주지 않는다.
 * 어느 쪽이 먼저 처리되든 마지막 처리에서 한 번만 참이 된다. 그 뒤에는 끝낼 수량이 없다.
 * <p>취소 수량은 결품, 검수 부족, 못 받은 수량뿐이라 판매자 쪽으로 본다. 고객의 출고 전 취소는 주문 전체이고 남은 결제 금액을 모두 돌려주므로 여기로 오지 않는다.
 * 고객이 상품 일부를 취소하는 기능이 생기면 그 수량을 여기서 갈라야 한다.
 */
@Component
public class DeliveryFeeRefundRule {

    private final ClaimMapper claims;

    public DeliveryFeeRefundRule(ClaimMapper claims) { this.claims = claims; }

    /** 이번 처리의 수량이 items에 이미 들어 있을 때 (결품) */
    public boolean refundable(long orderId, List<OrderShipmentItem> items) { return refundable(orderId, items, 0, 0, 0, 0); }

    /**
     * 호출자가 주문 행과 주문 상품 상세를 잠근 뒤 부른다. 뒤의 넷은 아직 items에 넣지 않은 이번 처리다.
     *
     * @param sellerFaultQty returnQty 가운데 판매자 잘못으로 돌려받는 수량
     */
    public boolean refundable(long orderId, List<OrderShipmentItem> items, long orderItemId, int cancelQty, int returnQty, int sellerFaultQty) {
        boolean finished = items.stream().allMatch(i -> i.canceledQty + i.returnedQty + (i.orderItemId == orderItemId ? cancelQty + returnQty : 0) == i.orderQty);
        return finished && claims.sumSellerFaultReturned(orderId) + sellerFaultQty == items.stream().mapToInt(i -> i.returnedQty).sum() + returnQty;
    }
}
