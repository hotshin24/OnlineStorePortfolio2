package com.shop.payment.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/** 구매 적립: 주문 상품의 적립 예정 금액과 살아 있는 원장 행 */
@Mapper
public interface PurchasePointMapper {

    /** ledgerId, ledgerStatusCd는 아직 적립 행이 없으면 null */
    class Earn {
        public long orderItemId;
        public long orderId;
        public Long memberId;
        public String guestOrderYn;
        public String styleNm;
        public long expectedAmt;
        public int orderQty;
        public int endedQty;
        /** 끝난 수량 가운데 고객이 받지 못한 것(취소)과 회수 중 잃어버린 것. 거두지 못해도 환불에서 빼지 않는다 */
        public int exemptQty;
        public Long ledgerId;
        public long grantedAmt;

        public long due(int ended) {
            if (ended < 0 || ended > orderQty) throw new IllegalArgumentException("끝난 수량이 주문 범위를 벗어남");
            return Math.max(0, grantedAmt - keep(ended));
        }
        public String ledgerStatusCd;

        /** 끝난 수량이 ended일 때 남는 적립: 처음 금액에서 바로 계산하고 원 미만은 버린다. 여러 번 나눠 끝나도 합이 어긋나지 않는다 */
        public long keep(int ended) { return Math.floorDiv(expectedAmt * (orderQty - ended), (long) orderQty); }
    }

    long sumDeducted(@Param("orderItemId") long orderItemId);

    List<Earn> findByOrder(@Param("orderId") long orderId);

    List<Earn> findByItems(@Param("ids") Collection<Long> orderItemIds);
}
