package com.shop.warehouse.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 생산 입고와 검수의 조회 (4차 핵심). 정정 작업은 모두 처음 작업을 가리키므로 "묶음"은 처음 작업 + 그 정정들이다 */
@Mapper
public interface ReceiptMapper {

    record ReceiptFilter(String receiptNo, String orderNo, Long warehouseId, String stage, boolean pendingOnly, LocalDate noticeDueBy, Collection<Long> warehouses) {}

    Long findReceiptId(@Param("receiptNo") String receiptNo);

    Long findInspectionId(@Param("inspectionNo") String inspectionNo);

    Long findReceiptIdOfLine(@Param("lineId") long lineId);

    Long findBrandIdOfLine(@Param("lineId") long lineId);

    String maxReceiptNo(@Param("prefix") String prefix);

    String maxInspectionNo(@Param("prefix") String prefix);

    String maxLotNo(@Param("prefix") String prefix);

    /** 예정마다: 발주, 협력사, 하도급, 창고, SKU, 상태, 남은 수량 */
    List<Map<String, Object>> findPlans(@Param("ids") Collection<Long> ids);

    /** 도착을 기다리는 예정 */
    List<Map<String, Object>> findExpected(@Param("warehouses") Collection<Long> warehouses, @Param("orderNo") String orderNo, @Param("limit") int limit);

    /** 이 예정들을 받는 끝나지 않은 입고. 없으면 빈 목록 */
    List<String> findOpenReceiptNos(@Param("planIds") Collection<Long> planIds);

    List<Long> findLineIds(@Param("receiptId") long receiptId);

    /** 입고 작업이 받는 발주들 (번호 순) */
    List<Long> findOrderIds(@Param("receiptId") long receiptId);

    int maxLineSn(@Param("receiptId") long receiptId);

    int deletePendingLines(@Param("receiptId") long receiptId);

    /** 묶음에서 지금 살아 있는(반대 줄이 없는) 받은 줄 */
    Long findLiveLineId(@Param("rootId") long rootId, @Param("planId") long planId);

    /** 묶음의 예정마다 받은 수량과 검수한 정상·불량 (완료한 검수만). 입고 작업을 잠근 뒤 센다 */
    List<Map<String, Object>> findProgress(@Param("rootId") long rootId);

    List<Long> findInspectionLineIds(@Param("inspectionId") long inspectionId);

    int deleteInspectionLine(@Param("lineId") long lineId);

    /** 검수 묶음에서 이 예정의 원장이 마지막으로 가리키는 검수 */
    Long findLastInspectionId(@Param("rootId") long rootId, @Param("planId") long planId);

    /** 검수 묶음의 살아 있는 줄 */
    List<Map<String, Object>> findLiveInspectionLines(@Param("rootId") long rootId);

    /** FOB·CIF 예정 가운데 선적한 수량보다 많이 받은 것 */
    List<String> findOverShipped(@Param("ids") java.util.Collection<Long> ids);

    /** 살아 있는 불량 줄 가운데 사진이 없는 검수 번호 */
    List<String> findDefectsWithoutPhoto(@Param("rootId") long rootId);

    Long findLotId(@Param("planId") long planId, @Param("ym") String ym);

    List<Long> findDeliveryReceiptIds(@Param("rootId") long rootId);

    String findCertificatePath(@Param("receiptId") long receiptId);

    String findNoticePath(@Param("receiptId") long receiptId);

    boolean usableAdmin(@Param("adminUserId") long adminUserId);

    long countReceipts(@Param("f") ReceiptFilter f);

    List<Map<String, Object>> findReceipts(@Param("f") ReceiptFilter f, @Param("limit") int limit, @Param("offset") long offset);

    Map<String, Object> findReceipt(@Param("receiptId") long receiptId);

    List<Map<String, Object>> findLines(@Param("receiptId") long receiptId);

    List<Map<String, Object>> findCorrections(@Param("receiptId") long receiptId);

    List<Map<String, Object>> findInspections(@Param("rootId") long rootId);

    List<Map<String, Object>> findDeliveryReceipts(@Param("rootId") long rootId);

    Map<String, Object> findInspection(@Param("inspectionId") long inspectionId);

    List<Map<String, Object>> findInspectionLines(@Param("inspectionId") long inspectionId);
}
