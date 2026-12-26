package com.shop.payment.mapper;

import com.shop.payment.service.PostSaleRefundDetails.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PostSaleRefundDetailMapper {
    Basis findBasis(@Param("itemId") long itemId);
    ClaimBasis findClaim(@Param("claimId") long claimId, @Param("itemId") long itemId);
    boolean exists(@Param("key") String key);
    long remoteFee(@Param("key") String key);
    int insert(Detail detail);
}
