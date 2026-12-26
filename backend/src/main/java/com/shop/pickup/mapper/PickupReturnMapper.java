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
        public int requestedQty;
        public int approvedQty;
        /** 센 수량 */
        public int arrivedQty;
        /** 분실로 나눈 수량과, 그 가운데 택배사가 인정한 수량 */
        public int lostQty;
        public int confirmedLostQty;
        /** 택배사가 인정해 이미 환불한 수량. 심사로 받아들여 환불한 것은 들지 않는다 */
        public int refundedLostQty;
        /** 분실 수량을 정한 관리자 */
        public Long resolvedByAdminUserId;

        /** 택배사가 인정했는데 아직 환불하지 않은 수량. 온 상품의 확인을 기다리는 것은 부르는 쪽이 본다 */
        public int dueQty() { return Math.max(0, Math.min(confirmedLostQty - refundedLostQty, requestedQty - approvedQty)); }
    }

    /** 회수가 끝난 신청 상품의 분실 */
    List<Loss> findLosses(@Param("claimItemIds") Collection<Long> claimItemIds);

    /** 분실로 나눈 회수가 있는 주문 상품. 번호 순 */
    List<Long> findItemsWithLoss(@Param("orderItemIds") Collection<Long> orderItemIds);

    List<Arrived> findArrived(@Param("claimItemIds") Collection<Long> claimItemIds);
}
