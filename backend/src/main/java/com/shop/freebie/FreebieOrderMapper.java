package com.shop.freebie;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.List;

/** 호출자가 주문 소유권 또는 관리자 담당 범위를 확인한 뒤 사용하는 읽기 전용 매퍼. */
@Mapper
public interface FreebieOrderMapper {
    class Row {
        public long orderId, unitValueAmt;
        public String name, reservationStatusCd;
        public int qty;
        public boolean preparing, followUpPending;
    }
    Row findOrder(@Param("orderId") long orderId);
    Row findForRequest(@Param("requestId") long requestId);
    List<FreebieOrderQuery.Waybill> findWaybills(@Param("orderId") long orderId, @Param("requestId") Long requestId);
}
