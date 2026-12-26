package com.shop.order.service;

import com.shop.claim.mapper.ClaimMapper;
import com.shop.claim.service.ReturnRequestService;
import com.shop.order.domain.OrderShipmentItem;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 한 주문에서 판매자 잘못이 있었는지와, 그에 따라 처음 배송비를 어떻게 하는지를 정하는 하나의 판단 (배송비-1 A, 배송비-3 A, STB-141).
 * 반품 확인, 피킹 결품, 창고 이동 검수 부족, 못 받은 수량의 환불, 매일 검증이 함께 쓴다. 금액은 {@link ReturnRefundBreakdown}이 센다.
 * <ul>
 *   <li>판매자 잘못으로 확정된 것: 주문 상품의 취소 수량(결품, 검수 부족, 못 받은 수량)과, 도착을 확인한 불량·오배송·설명과 다름의 반품.
 *       신청만 했거나 철회·거절된 반품은 세지 않는다. 반품 사유의 귀책은 {@link ReturnRequestService#SELLER_REASONS} 하나를 읽는다.</li>
 *   <li>배송비를 낸 주문: 모두 끝났고 까닭이 모두 판매자 쪽이면 처음 낸 배송비를 돌려준다. 단순 변심이 하나라도 섞이면 돌려주지 않는다. 마지막 처리에서 한 번만 참이 된다.</li>
 *   <li>무료배송 기준으로 면제받은 주문: 판매자 잘못이 하나라도 있으면 면제 배송비를 빼지 않고, 먼저 뺐으면 한 번 돌려준다.</li>
 * </ul>
 * 고객의 출고 전 취소는 주문 전체이고 남은 결제 금액을 모두 돌려주므로 여기로 오지 않는다. 고객이 상품 일부를 취소하는 기능이 생기면 취소 수량을 여기서 갈라야 한다.
 */
@Component
public class DeliveryFeeRefundRule {

    private final ClaimMapper claims;

    public DeliveryFeeRefundRule(ClaimMapper claims) { this.claims = claims; }

    private int sellerFaultReturned(long orderId) { return claims.sumReturnedByReasons(orderId, ReturnRequestService.SELLER_REASONS); }

    /** 판매자 잘못으로 확정된 수량이 있음. canceledQty = 주문의 취소 수량 합계 */
    public boolean sellerFault(long orderId, long canceledQty) { return canceledQty > 0 || sellerFaultReturned(orderId) > 0; }

    /** 처음 낸 배송비를 돌려줌. 이번 처리의 수량이 items에 이미 들어 있을 때 (결품) */
    public boolean refundable(long orderId, List<OrderShipmentItem> items) { return refundable(orderId, items, 0, 0, 0, 0); }

    /**
     * 처음 낸 배송비를 돌려줌. 호출자가 주문 행과 주문 상품 상세를 잠근 뒤 부른다. 뒤의 넷은 아직 items에 넣지 않은 이번 처리다.
     *
     * @param sellerFaultQty returnQty 가운데 판매자 잘못으로 돌려받는 수량
     */
    public boolean refundable(long orderId, List<OrderShipmentItem> items, long orderItemId, int cancelQty, int returnQty, int sellerFaultQty) {
        boolean finished = items.stream().allMatch(i -> i.canceledQty + i.returnedQty + (i.orderItemId == orderItemId ? cancelQty + returnQty : 0) == i.orderQty);
        return finished && sellerFaultReturned(orderId) + sellerFaultQty == items.stream().mapToInt(i -> i.returnedQty).sum() + returnQty;
    }
}
