package com.shop.delivery.mapper;

import com.shop.delivery.domain.ShipmentTrackingEventRow;
import com.shop.delivery.domain.ShipmentTrackingLogRow;
import com.shop.delivery.domain.ShipmentWaybillRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 출고 추적 (배송 2차) */
@Mapper
public interface ShipmentTrackingMapper {

    /** 발생 순. 운송장 행을 잠근 뒤 읽는다 */
    List<ShipmentTrackingEventRow> findEvents(@Param("waybillId") long waybillId);

    int insertEvent(ShipmentTrackingEventRow e);

    int countDuplicate(ShipmentTrackingEventRow e);

    int invalidate(ShipmentTrackingEventRow e);

    int updateWaybill(ShipmentWaybillRow w);

    int insertLog(ShipmentTrackingLogRow r);

    int updateLog(ShipmentTrackingLogRow r);
}
