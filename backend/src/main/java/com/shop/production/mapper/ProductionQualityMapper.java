package com.shop.production.mapper;

import com.shop.production.domain.ColorSwatchRow;
import com.shop.production.domain.DeliveryConfirmationRow;
import com.shop.production.domain.FactoryInspectionRow;
import com.shop.production.domain.ProductionScheduleRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 납기 확인, 공장 검품, 공정 일정, 기준 견본 (4차, WC-415 A) */
@Mapper
public interface ProductionQualityMapper {

    int insertDeliveryConfirmation(DeliveryConfirmationRow row);

    int insertFactoryInspection(FactoryInspectionRow row);

    int updateFactoryInspection(FactoryInspectionRow row);

    FactoryInspectionRow lockFactoryInspection(@Param("id") long id);

    int insertProductionSchedule(ProductionScheduleRow row);

    int updateProductionSchedule(ProductionScheduleRow row);

    ProductionScheduleRow lockProductionSchedule(@Param("id") long id);

    int insertColorSwatch(ColorSwatchRow row);

    int updateColorSwatch(ColorSwatchRow row);

    ColorSwatchRow lockColorSwatch(@Param("id") long id);

    /** PURCHASE_ORDER_ID, PURCHASE_ORDER_STATUS_CD, SUPPLIER_VENDOR_ID, BRAND_ID */
    Map<String, Object> findOrder(@Param("orderNo") String orderNo);

    /** 입고 예정의 발주: PURCHASE_ORDER_ID, PURCHASE_ORDER_NO, PURCHASE_ORDER_STATUS_CD */
    Map<String, Object> findOrderOfPlan(@Param("planId") long planId);

    int nextConfirmationSn(@Param("planId") long planId);

    int nextInspectionSn(@Param("orderId") long orderId);

    /** 사용 중인 외부 업체인가 */
    int countVendor(@Param("vendorId") long vendorId, @Param("type") String type);

    List<Map<String, Object>> findPlans(@Param("orderId") long orderId);

    List<Map<String, Object>> findConfirmations(@Param("orderId") long orderId);

    List<Map<String, Object>> findInspections(@Param("orderId") long orderId);

    List<Map<String, Object>> findSchedule(@Param("orderId") long orderId);

    List<ProductionScheduleRow> lockSchedule(@Param("orderId") long orderId);

    int deleteSchedule(@Param("ids") List<Long> ids);

    /** 다음 확인일이 지났거나 예정이 지난 것이 있는, 끝나지 않은 발주 */
    List<Map<String, Object>> findOverdue(@Param("today") LocalDate today, @Param("brands") List<Long> brands);

    String findEvidencePath(@Param("id") long confirmationId);

    String findPhotoJson(@Param("id") long inspectionId);

    Integer findColorStandardVer(@Param("colorId") long colorId);

    int countSwatchNo(@Param("swatchNo") String swatchNo);

    List<Map<String, Object>> findSwatches(@Param("colorId") Long colorId, @Param("status") String status, @Param("overdueAt") LocalDate overdueAt);

    List<Map<String, Object>> findSwatchHist(@Param("swatchId") long swatchId);
}
