package com.shop.cargoloss;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 해외 운송 손실 청구 (WC-453 A) */
@Mapper
public interface CargoLossClaimMapper {

    int insert(CargoLossClaimRow row);

    CargoLossClaimRow lock(@Param("no") String no);

    int update(CargoLossClaimRow row);

    Long findShipmentId(@Param("no") String no);

    String findLastNo(@Param("prefix") String prefix);

    /** 같은 상품을 같은 유형으로 청구한 살아 있는 청구. 취소와 덜 받고 종결은 뺀다 */
    String findLiveClaimNo(@Param("shipmentId") long shipmentId, @Param("typeCd") String typeCd, @Param("itemId") long itemId, @Param("exceptId") long exceptId);

    /** 지금 쓰는 화물 보험사, 관세사, 포워더 */
    List<Map<String, Object>> findCounterparties();

    List<Map<String, Object>> findResponsibles();

    boolean canBeResponsible(@Param("adminUserId") long adminUserId);

    /** 상품마다 실은 수량과 그 입고 예정으로 받은 수량. 한 예정을 여러 배로 나눠 실었으면 받은 수량은 그 배들의 합이다 */
    List<Map<String, Object>> findItemQtys(@Param("shipmentId") long shipmentId);

    /** brands: 담당 브랜드. 전체 담당이면 null */
    long count(@Param("no") String no, @Param("status") String status, @Param("type") String type, @Param("shipmentId") Long shipmentId, @Param("dueUntil") LocalDate dueUntil, @Param("brands") List<Long> brands);

    List<Map<String, Object>> find(@Param("no") String no, @Param("status") String status, @Param("type") String type, @Param("shipmentId") Long shipmentId, @Param("dueUntil") LocalDate dueUntil,
                                   @Param("brands") List<Long> brands, @Param("limit") int limit, @Param("offset") long offset);
}
