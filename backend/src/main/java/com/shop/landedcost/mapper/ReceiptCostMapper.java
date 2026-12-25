package com.shop.landedcost.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 입고 원가 조회 */
@Mapper
public interface ReceiptCostMapper {

    Long findIdOfLine(@Param("receiptLineId") long receiptLineId);

    /** 처음 입고와 그 정정에서, 되돌려지지 않은 줄의 원가 */
    List<Long> findLiveIds(@Param("rootReceiptId") long rootReceiptId, @Param("inboundPlanId") long inboundPlanId);

    long count(@Param("f") Filter f);

    List<Map<String, Object>> find(@Param("f") Filter f, @Param("limit") int limit, @Param("offset") long offset);

    /** 발주 하나의 사이즈·컬러별 평균 원가와 목표 원가 비교. 정정으로 되돌린 줄은 세지 않는다 */
    List<Map<String, Object>> findSummary(@Param("purchaseOrderNo") String purchaseOrderNo);

    /** @param status PROVISIONAL | CONFIRMED, 모두면 null. 정정으로 되돌린 줄도 목록에는 보인다(REVERSED_YN) */
    record Filter(String purchaseOrderNo, String styleNo, String status, LocalDate from, LocalDate to) {}
}
