package com.shop.pickup.mapper;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/** 회수의 개인정보 보유 날짜 (배송 DC-257 A, DC-260 A) */
@Mapper
public interface PickupPrivacyMapper {
    List<Long> findRequestIdsOfOrder(long orderId);
    int setRequestRetention(@Param("ids") Collection<Long> requestIds, @Param("reasonCd") String reasonCd, @Param("baseDt") LocalDate baseDt, @Param("endDt") LocalDate endDt, @Param("row") Audited row);
    int setPickupRetention(@Param("pickupId") long pickupId, @Param("reasonCd") String reasonCd, @Param("baseDt") LocalDate baseDt, @Param("endDt") LocalDate endDt, @Param("row") Audited row);
}
