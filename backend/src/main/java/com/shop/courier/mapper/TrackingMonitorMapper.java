package com.shop.courier.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 추적 다시 묻기와 추적 멈춤·회수 접수 목표 초과 표시 (배송 DC-274 B, DC-275 B, DC-276 A) */
@Mapper
public interface TrackingMonitorMapper {

    /** 배송이 끝나지 않은 박스 하나와 마지막으로 움직인 시각 */
    class Quiet {
        public long id;
        public LocalDateTime lastAt;
        /** 도서산간 추가 일수 */
        public int extraDays;
        public long rowVer;
    }

    /** 물을 때가 된 출고 박스: 창고를 떠났고 배송이 끝나지 않았으며 since 뒤에 물은 적이 없음 */
    List<Long> findShipmentsToAsk(@Param("since") LocalDateTime since, @Param("limit") int limit);

    /** 물을 때가 된 회수 박스. 방문 실패한 박스는 회수 요청이 열려 있는 동안만 */
    List<Long> findPickupsToAsk(@Param("since") LocalDateTime since, @Param("limit") int limit);

    /** 택배사 답을 모르는 회수 접수 */
    List<Long> findPendingBookings(@Param("since") LocalDateTime since, @Param("limit") int limit);

    /** before보다 오래 새 기록이 없는 박스. 이미 열린 예외가 있으면 뺀다 */
    List<Quiet> findQuietShipments(@Param("before") LocalDateTime before);

    List<Quiet> findQuietPickups(@Param("before") LocalDateTime before);

    int flagShipment(@Param("q") Quiet q, @Param("row") com.shop.common.persistence.Audited row, @Param("now") LocalDateTime now);

    int flagPickup(@Param("q") Quiet q, @Param("row") com.shop.common.persistence.Audited row, @Param("now") LocalDateTime now);

    /** 다시 움직인 박스의 추적 멈춤 예외를 닫는다 */
    int resolveShipments(@Param("row") com.shop.common.persistence.Audited row, @Param("now") LocalDateTime now);

    int resolvePickups(@Param("row") com.shop.common.persistence.Audited row, @Param("now") LocalDateTime now);

    /** 목표일이 지났는데 택배사에 접수하지 못한 회수 요청을 올린다. 한 번 올려 처리를 마친 요청은 다시 올리지 않는다 */
    int flagLateRequests(@Param("today") LocalDate today, @Param("row") com.shop.common.persistence.Audited row, @Param("now") LocalDateTime now);

    /** 접수됐거나 끝난 요청의 목표 초과 예외를 닫는다 */
    int resolveRequests(@Param("row") com.shop.common.persistence.Audited row, @Param("now") LocalDateTime now);
}
