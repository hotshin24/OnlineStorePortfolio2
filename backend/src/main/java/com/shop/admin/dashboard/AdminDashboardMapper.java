package com.shop.admin.dashboard;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 관리자 33 대시보드 숫자 (구현 IM-951~IM-953). SQL은 mapper/admin/AdminDashboardMapper.xml */
@Mapper
public interface AdminDashboardMapper {

    // 1. 주문
    Map<String, Object> orderSales(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    Map<String, Object> orderOpen(@Param("since") LocalDateTime since);
    Map<String, Object> refundOpen(@Param("since") LocalDateTime since);
    Map<String, Object> orderDone(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                                  @Param("shipmentRead") boolean shipmentRead, @Param("warehouseIds") List<Long> warehouseIds);
    List<Map<String, Object>> orderTrend(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    List<Map<String, Object>> paidHourly(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    List<Map<String, Object>> orderStages(@Param("since") LocalDateTime since);

    // 2. 상품 (담당 브랜드 범위)
    Map<String, Object> productSoldOut(@Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);
    long mediaPending(@Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);
    long scheduledPrices(@Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now, @Param("until") LocalDateTime until);
    List<Map<String, Object>> productSeasons(@Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);
    List<Map<String, Object>> lowStockSkus(@Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now, @Param("warehouseIds") List<Long> warehouseIds);

    // 3. 고객
    long consentMemberTotal();

    Map<String, Object> memberCounts(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    List<Map<String, Object>> recentMembers();

    // 4. 메시지
    List<Map<String, Object>> sendByChannel(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    List<Map<String, Object>> sendTrend(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    List<Map<String, Object>> consents(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    List<Map<String, Object>> templateTypes(@Param("now") LocalDateTime now, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    List<Map<String, Object>> recentFailures();

    // 5. 통계
    List<Map<String, Object>> grades();
    List<Map<String, Object>> manualGrades();
    Map<String, Object> histToday(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    Map<String, Object> todayItemCounts(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    List<Map<String, Object>> paidByMethod(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    List<Map<String, Object>> todayTopSkus(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("limit") int limit);
    List<Map<String, Object>> cancelReturnSkus(@Param("fromDt") LocalDate fromDt, @Param("toDt") LocalDate toDt,
                                               @Param("byRate") boolean byRate, @Param("minQty") int minQty);

    // 6. 애널리틱스
    List<Map<String, Object>> sourceBuyers(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    Map<String, Object> funnel(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    List<Long> payMinutes(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    Map<String, Object> buyers(@Param("prevFrom") LocalDateTime prevFrom, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    // 7. 재고·물류 (warehouseIds NULL = 전체)
    List<Map<String, Object>> stockByWarehouse(@Param("warehouseIds") List<Long> warehouseIds);
    List<Map<String, Object>> logisticsTrend(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("warehouseIds") List<Long> warehouseIds);
    /** by = CATEGORY(대분류) 또는 BRAND */
    List<Map<String, Object>> stockShare(@Param("by") String by, @Param("warehouseIds") List<Long> warehouseIds);
    List<Map<String, Object>> shortage(@Param("warehouseIds") List<Long> warehouseIds);
    long countShortage(@Param("warehouseIds") List<Long> warehouseIds);
    long countAwaitingDispatch(@Param("warehouseIds") List<Long> warehouseIds);

    // 8. 관리자·보안
    Map<String, Object> adminAccounts(@Param("inactiveBefore") LocalDateTime inactiveBefore, @Param("monthFrom") LocalDateTime monthFrom);
    long unmaskCnt(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    List<Map<String, Object>> securityTrend(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
    long openBreaches();
}
