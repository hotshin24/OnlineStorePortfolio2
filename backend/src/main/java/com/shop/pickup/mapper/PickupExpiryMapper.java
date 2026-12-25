package com.shop.pickup.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 회수 기한이 다가오거나 지난 반품 (클레임 CL-216 A) */
@Mapper
public interface PickupExpiryMapper {

    class Candidate {
        public long claimId;
        public long pickupRequestId;
        public long orderId;
        public String orderNo;
        public Long memberId;
        public LocalDateTime pickupDueAt;
        /** 신청한 상품. 여러 개면 "외 n건" */
        public String itemNm;
    }

    /** 기한이 until 전인 승인 상태의 택배 회수. 이미 가져간 것도 섞여 있으므로 잠근 뒤 다시 본다 */
    List<Candidate> findDue(@Param("until") LocalDateTime until);
}
