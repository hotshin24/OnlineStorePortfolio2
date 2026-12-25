package com.shop.pickup.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 관리자 회수 조회. 칸 이름은 DB 이름 대문자 그대로 (1차 관리자 조회와 같음) */
@Mapper
public interface PickupQueryMapper {

    /** scopes가 null이면 전체 창고. 빈 목록이면 부르지 않는다 */
    record Filter(String status, String reason, Long warehouseId, String claimNo, String orderNo, LocalDateTime from, LocalDateTime to, boolean openOnly,
                  boolean manualOpen, boolean overdue, boolean countWaiting, boolean resultPending, LocalDate today, List<Long> scopes, int size, long offset) {}

    List<Map<String, Object>> list(@Param("f") Filter f);
    long count(@Param("f") Filter f);
    Map<String, Object> counts(@Param("today") LocalDate today, @Param("scopes") List<Long> scopes);

    Map<String, Object> head(@Param("id") long pickupRequestId, @Param("now") java.time.LocalDateTime now);
    List<Map<String, Object>> itemNames(@Param("ids") Collection<Long> pickupRequestIds);
    List<Map<String, Object>> history(@Param("requestId") long requestId, @Param("pickupIds") Collection<Long> pickupIds);
    List<Map<String, Object>> events(@Param("ids") Collection<Long> waybillIds);
    List<Map<String, Object>> adminNames(@Param("ids") Collection<Long> adminUserIds);

    Map<String, Object> findByTrackingNo(String trackingNo);
    List<Map<String, Object>> requestsOfWaybill(long pickupWaybillId);
    List<Map<String, Object>> shipmentOfTrackingNo(String trackingNo);

    Long warehouseOfRequest(long id);
    Long warehouseOfPickup(long id);
    Long warehouseOfWaybill(long id);
    Long warehouseOfItem(long id);
    Long warehouseOfClaim(String claimNo);
}
