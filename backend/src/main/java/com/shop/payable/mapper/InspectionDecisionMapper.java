package com.shop.payable.mapper;

import com.shop.payable.domain.InspectionDecision;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/** 검수 대금 판단 기록 (WC-440 A) */
@Mapper
public interface InspectionDecisionMapper {

    /** 납품 한 건: 발주, 입고, 받은·검수한·불량 수량, 취소하지 않은 업체 반품 수량, 지금까지의 판단 */
    Map<String, Object> findDelivery(@Param("id") long deliveryReceiptId);

    Long lockDelivery(@Param("id") long deliveryReceiptId);

    Long sharePlan(@Param("id") long inboundPlanId);

    /** 이 납품의 물건을 산 원장 (입고로 산 것과 배에서 산 것) */
    List<Long> findLedgerIds(@Param("receiptId") long receiptId, @Param("planId") long inboundPlanId);

    /** 끝에 한 항목을 더한다. 앞 항목은 문장이 건드리지 않는다 */
    int append(InspectionDecision d);

    List<Map<String, Object>> findAdminNames(@Param("ids") java.util.Collection<Long> ids);
}
