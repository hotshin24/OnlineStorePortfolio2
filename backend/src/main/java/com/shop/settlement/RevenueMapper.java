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
     * @param from 배송 완료와 되돌림을 기록한 시각의 조회 시작점
     * @param start 장부를 연 때. 그 전에 기록한 것은 찾지 않는다
     */
    List<Long> findPendingOrders(@Param("from") LocalDateTime from, @Param("start") LocalDateTime start, @Param("after") long after, @Param("limit") int limit);

    boolean hasUndetailedRefund(@Param("orderId") long orderId, @Param("start") LocalDateTime start);

    Order findOrder(@Param("orderId") long orderId);

    List<Item> findItems(@Param("orderId") long orderId);

    List<Event> findEvents(@Param("orderId") long orderId);

    List<Line> findLines(@Param("orderId") long orderId);

    /** 반품 금액 상세. 처리 키, 정정 순번 순 (WC-466 A) */
    List<ReturnDetail> findReturns(@Param("orderId") long orderId);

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
