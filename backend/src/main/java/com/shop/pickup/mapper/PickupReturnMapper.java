package com.shop.pickup.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/** 반품 확인이 창고에서 센 수량을 볼 때 쓴다. 취소하지 않은 회수가 있는 신청 상품만 나온다 */
@Mapper
public interface PickupReturnMapper {

    class Arrived {
        public long claimItemId;
        /** 센 수량 합계(더 온 것은 빼고) */
        public int arrivedQty;
    }

    List<Arrived> findArrived(@Param("claimItemIds") Collection<Long> claimItemIds);
}
