package com.shop.promotion.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 탈퇴 확정에서 쓰지 않은 쿠폰을 지운다 (PM-46 A) */
@Mapper
public interface CouponWithdrawalMapper {

    /** 쓰지 않았고 어느 주문도 가리키지 않는 쿠폰을 번호 순으로 잠근다 */
    List<Long> lockUnused(@Param("memberId") long memberId);

    int clearCartSelection(@Param("ids") List<Long> ids);

    int deleteHist(@Param("ids") List<Long> ids);

    int deleteCoupons(@Param("ids") List<Long> ids);
}
