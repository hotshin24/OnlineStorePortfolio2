package com.shop.payment.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Map;

/** 결제 감시 PAY_MONITOR: 결제 원래 테이블에서 바로 센다 (결제 PYC-217 A, 구현 IM-330 A) */
@Mapper
public interface PaymentMonitorMapper {

    /** 항목(UNKNOWN_APPROVAL, UNKNOWN_CANCEL, WEBHOOK_BACKLOG, REFUND_RETRY_BACKLOG)마다 before보다 오래된 행 수 */
    long countBacklog(@Param("item") String item, @Param("before") LocalDateTime before);

    /** before보다 오래 결과를 모르는 결제(PAYMENTS)와 취소(CANCELS) 수 (대기-59 A) */
    Map<String, Object> unknownCounts(@Param("before") LocalDateTime before);

    /** 끝나지 않은 환불 요청의 법정 기한: 지남(OVERDUE)·오늘(TODAY)·다음 영업일까지(SOON). 실패한 요청도 아직 돌려주지 못한 돈이라 센다 (IM-893 A) */
    Map<String, Object> refundDueCounts(@Param("today") java.time.LocalDate today, @Param("next") java.time.LocalDate next);

    /** [from, to) 실패·만료 결제 수(TOTAL)와 그중 기타 사유 수(OTHER_CNT) */
    Map<String, Object> failureCounts(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
