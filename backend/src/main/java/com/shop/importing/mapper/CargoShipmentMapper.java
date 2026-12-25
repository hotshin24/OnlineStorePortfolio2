package com.shop.importing.mapper;

import com.shop.importing.domain.CargoShipmentItemRow;
import com.shop.importing.domain.CargoShipmentRow;
import com.shop.importing.domain.LandedCostChargeRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 선적, 선적 상품, 부대비 청구의 저장과 조회 (4차 해외 조달) */
@Mapper
public interface CargoShipmentMapper {

    int insertCargoShipment(CargoShipmentRow row);

    CargoShipmentRow lockCargoShipment(@Param("id") long id);

    int updateCargoShipment(CargoShipmentRow row);

    int insertCargoShipmentItem(CargoShipmentItemRow row);

    /** 한 선적의 상품 줄 모두 */
    List<CargoShipmentItemRow> lockItems(@Param("id") long cargoShipmentId);

    int updateCargoShipmentItem(CargoShipmentItemRow row);

    int insertLandedCostCharge(LandedCostChargeRow row);

    LandedCostChargeRow lockLandedCostCharge(@Param("id") long id);

    int updateLandedCostCharge(LandedCostChargeRow row);

    /** 해외 인도 발주의 입고 예정과 지금까지 실은 수량 */
    List<Map<String, Object>> findPlans(@Param("ids") Collection<Long> ids);

    List<Map<String, Object>> findShippable(@Param("brands") List<Long> brands, @Param("orderNo") String orderNo);

    Long findShipmentIdByBl(@Param("bl") String bl);

    Long findShipmentIdByDeclaration(@Param("no") String no);

    List<Long> findPlanIds(@Param("id") long cargoShipmentId);

    /** 사용 중인 업체의 유형. 없으면 null */
    String findVendorType(@Param("id") long id);

    List<Map<String, Object>> findVendors();

    List<Long> findShipmentBrands(@Param("id") long id);

    Map<String, Object> findOrderRef(@Param("orderNo") String orderNo, @Param("orderId") Long orderId);

    record Filter(String bl, String stage, String orderNo, List<Long> brands) {}

    List<Map<String, Object>> findShipments(@Param("f") Filter f, @Param("limit") int limit, @Param("offset") long offset);

    long countShipments(@Param("f") Filter f);

    Map<String, Object> findShipment(@Param("id") long id);

    List<Map<String, Object>> findShipmentItems(@Param("id") long id);

    Map<String, Object> findChargeRef(@Param("id") long id);

    Long findDuplicateCharge(LandedCostChargeRow row);

    /** 원가 행마다 확정(되돌리지 않은)이면 Y. 원가 행을 공유로 잠근다 */
    List<String> lockReceiptCosts(@Param("shipmentId") Long shipmentId, @Param("orderId") Long orderId);

    List<Map<String, Object>> findCharges(@Param("shipmentId") Long shipmentId, @Param("orderNo") String orderNo);

    /** brands가 null이면 브랜드 전체. from과 to는 청구 일자 */
    record ChargeFilter(Long vendorId, String typeCd, String statusCd, boolean lateOnly, java.time.LocalDate from, java.time.LocalDate to, List<Long> brands) {}

    List<Map<String, Object>> searchCharges(@Param("f") ChargeFilter f, @Param("limit") int limit, @Param("offset") long offset);

    long countCharges(@Param("f") ChargeFilter f);
}
