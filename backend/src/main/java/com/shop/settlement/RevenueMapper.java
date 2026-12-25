package com.shop.settlement;

import com.shop.settlement.RevenueRows.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 매출 인식 원장 (WC-18~WC-22). 주문, 배송, 반품은 읽기만 하고 잠그지 않는다 */
@Mapper
public interface RevenueMapper {

    /**
     * 아직 원장에 없는 배송 완료, 되돌림, 반품이 있는 주문. 주문 번호 순
     * @param from 일이 생긴 때의 아래 끝
     * @param start 장부를 연 때. 그 전에 기록한 것은 찾지 않는다
     */
    List<Long> findPendingOrders(@Param("from") LocalDateTime from, @Param("start") LocalDateTime start, @Param("after") long after, @Param("limit") int limit);

    Order findOrder(@Param("orderId") long orderId);

    List<Item> findItems(@Param("orderId") long orderId);

    List<Event> findEvents(@Param("orderId") long orderId);

    List<Line> findLines(@Param("orderId") long orderId);

    /** 무료배송 조건이 깨져 반품 환불에서 뺀 배송비. 1차 환불은 그 금액을 따로 적지 않아, 돌려줬어야 할 금액과 실제 환불의 차이로 구한다 */
    long findRebilledDeliveryFee(@Param("orderId") long orderId);

    int insertLine(Line l);

    List<Month> findMonths();

    /** 그 달부터 앞으로 가장 이른 열린 달. 공유로 잠근다 */
    String lockOpenMonthFrom(@Param("ym") String ym);

    int insertMonth(SettlementMonth m);

    int deleteMonthlyRevenue(@Param("ym") String ym);

    int insertMonthlyRevenue(SettlementMonth m);

    class SettlementMonth extends com.shop.common.persistence.Audited {
        public String closingYm;
        public LocalDateTime at;
    }
}
