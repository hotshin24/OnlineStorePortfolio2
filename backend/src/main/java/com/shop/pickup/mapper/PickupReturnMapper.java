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

    class Loss {
        public long claimItemId;
        public int approvedQty;
        /** 센 수량 */
        public int arrivedQty;
        /** 분실로 나눈 수량과, 그 가운데 택배사가 인정한 수량 */
        public int lostQty;
        public int confirmedLostQty;
    }

    /** 회수가 끝난 신청 상품의 분실 */
    List<Loss> findLosses(@Param("claimItemIds") Collection<Long> claimItemIds);

    List<Arrived> findArrived(@Param("claimItemIds") Collection<Long> claimItemIds);
}
