package com.shop.payable.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/** 업체 반품·차감의 조회 (4차, WC-411 A) */
@Mapper
public interface VendorReturnMapper {

    String maxReturnNo(@Param("prefix") String prefix);

    String maxDisposalNo(@Param("prefix") String prefix);

    Long findId(@Param("returnNo") String returnNo);

    /** 검사에서 떨어진 물건의 근거 1건: 협력사, 발주, 통화, 하도급, 창고, SKU, FAILED_QTY, RETURNED_QTY, PURCHASED_AMT, DEDUCTED_AMT */
    Map<String, Object> findBasis(@Param("deliveryReceiptId") long deliveryReceiptId);

    /** 이 발주에서 검사에 떨어진 물건이 있는 납품 */
    List<Map<String, Object>> findReturnable(@Param("purchaseOrderNo") String purchaseOrderNo);

    /** 이 납품의 검사에서 불량이 나온 로트: STOCK_LOT_ID, STOCK_LOT_NO, MANUFACTURED_YM, DEFECTIVE_QTY */
    List<Map<String, Object>> findDefectiveLots(@Param("deliveryReceiptId") long deliveryReceiptId);

    int countDefectiveLocation(@Param("warehouseId") long warehouseId, @Param("locationId") long locationId);

    /** 발주서에 적은 감액 조건 (JSON) */
    String findDeductionConditions(@Param("orderLineId") long orderLineId);

    String findNoticePath(@Param("returnId") long returnId);

    /** 이 반품의 상품 브랜드. 자재 발주면 null */
    Long findBrandOfReturn(@Param("returnNo") String returnNo);

    Long findBrandOfDelivery(@Param("deliveryReceiptId") long deliveryReceiptId);

    Long findLedgerIdOfKey(@Param("key") String key);

    java.time.LocalDateTime findCarriedOutAt(@Param("returnId") long returnId);

    long count(@Param("f") Filter f);

    List<Map<String, Object>> find(@Param("f") Filter f, @Param("limit") int limit, @Param("offset") long offset);

    Map<String, Object> findOne(@Param("returnId") long returnId);

    List<Map<String, Object>> findDisposal(@Param("returnId") long returnId);

    List<Map<String, Object>> findLedgers(@Param("returnId") long returnId);

    List<Map<String, Object>> findHist(@Param("returnId") long returnId);

    /** 끝나지 않은 업체 반품 (협력사 거래 종료 검사) */
    List<String> findOpenNos(@Param("supplierId") long supplierId);

    /** @param status OPEN(끝나지 않은 것) | ALL | 상태 값. approver 내가 승인할 것만이면 내 번호. brands 담당 브랜드, 전체면 null */
    record Filter(String no, Long supplierId, String purchaseOrderNo, String status, Long approver, List<Long> brands) {}

    List<Map<String, Object>> findDefectiveLocations(@Param("warehouseId") long warehouseId);

    /** 승인됐고 아직 내보내지 않은 반품. warehouseIds는 담당 창고, 전체면 null */
    List<Map<String, Object>> findCarryOutWaiting(@Param("warehouseIds") java.util.Collection<Long> warehouseIds);

    long findDeliveryReceiptId(@Param("returnId") long returnId);

    /** 그 납품의 입고 예정을 공유로 */
    Long sharePlanOfDelivery(@Param("deliveryReceiptId") long deliveryReceiptId);

    /** 화면에 보일 그날의 매매기준율(1단위당 원). 쉬는 날이면 그 전의 가장 가까운 고시. 없으면 null */
    java.math.BigDecimal findBaseRate(@Param("currencyCd") String currencyCd, @Param("from") java.time.LocalDate from, @Param("to") java.time.LocalDate to);
}
