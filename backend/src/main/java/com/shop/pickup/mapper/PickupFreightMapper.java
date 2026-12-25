package com.shop.pickup.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/** 회수 박스의 신고 가액과 운임 부담을 정하는 데 필요한 값 */
@Mapper
public interface PickupFreightMapper {

    /** 요청 상품 한 줄: 상품 결제 분담액(주문 수량분), 주문 수량, 고객이 반품 배송비를 내는 반품인지 */
    class Basis {
        public long pickupRequestItemId;
        public long itemPaymentAmt;
        public int orderQty;
        public boolean customerPays;
    }

    List<Basis> findBasis(@Param("ids") Collection<Long> requestItemIds);
}
