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

    long sumClaimedQty(@Param("shipmentId") long shipmentId, @Param("typeCd") String typeCd, @Param("itemId") long itemId, @Param("exceptId") long exceptId);

    /** 같은 상품을 같은 유형으로 청구한 살아 있는 청구. 취소와 덜 받고 종결은 뺀다 */
    String findLiveClaimNo(@Param("shipmentId") long shipmentId, @Param("typeCd") String typeCd, @Param("itemId") long itemId, @Param("exceptId") long exceptId);

    boolean canBeResponsible(@Param("adminUserId") long adminUserId);

    long count(@Param("no") String no, @Param("status") String status, @Param("type") String type, @Param("shipmentId") Long shipmentId, @Param("dueUntil") LocalDate dueUntil);

    List<Map<String, Object>> find(@Param("no") String no, @Param("status") String status, @Param("type") String type, @Param("shipmentId") Long shipmentId, @Param("dueUntil") LocalDate dueUntil,
                                   @Param("limit") int limit, @Param("offset") long offset);
}
