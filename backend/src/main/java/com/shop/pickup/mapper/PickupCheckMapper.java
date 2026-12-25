package com.shop.pickup.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 배송 2차(회수·추적·사고·운임)의 매일 검증 규칙. 배송 매일 검증 DLV_DAILY_CHECK가 부른다 */
@Mapper
public interface PickupCheckMapper {

    /** 규칙 이름. SQL에 없는 이름이면 빈 문장이 되어 오류가 난다 */
    List<String> RULES = List.of("PICKUP_ITEM_TOTAL", "PICKUP_STATUS_HIST", "PICKUP_LINK_HIST", "PICKUP_PII", "COURIER_CALL_STUCK",
            "ACCIDENT_BASE_DATE", "ACCIDENT_RECEIVED_LIMIT", "ACCIDENT_DECISION_HIST", "ACCIDENT_REDUCTION_UNAPPROVED", "ACCIDENT_REPAYMENT", "ACCIDENT_SELF_APPROVAL", "ACCIDENT_APPROVAL_APPLIED", "COURIER_BASIS_OVERLAP", "TRACKING_EVENT_ORPHAN", "TRACKING_NO_BOTH_SIDES",
            "SHIPMENT_TRACKING_STATE", "RETURN_APPROVED_OVER_ARRIVED", "RETURN_REASON_REFUND", "RETURN_FEE_PER_PICKUP",
            "PICKUP_TIME_UNKNOWN", "ACCIDENT_NOT_CLAIMED", "LOST_CLAIM_REVIEW", "LOST_AUTO_REFUND");

    List<String> check(@Param("rule") String rule, @Param("limit") int limit);

    long countCheck(@Param("rule") String rule);
}
