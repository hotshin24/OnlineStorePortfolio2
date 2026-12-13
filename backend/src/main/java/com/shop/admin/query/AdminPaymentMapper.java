package com.shop.admin.query;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 관리자 결제·환불·예외 처리함 조회 (구현 IM-495 A·IM-502 A). 응답 행은 컬럼 이름 그대로의 맵. 암호문은 가림 해제 조회(find*Pii)로만 읽는다.
 */
@Mapper
public interface AdminPaymentMapper {

    long countPayments(@Param("f") Filter f);
    List<Map<String, Object>> findPayments(@Param("f") Filter f, @Param("offset") int offset, @Param("size") int size);
    Map<String, Object> findPayment(String paymentNo);
    Map<String, Object> findPaymentProcessing(long paymentId);
    Map<String, Object> findPaymentMethodDetail(long paymentId);
    List<Map<String, Object>> findPaymentCancels(long paymentId);
    List<Map<String, Object>> findOrderRefundRequests(long orderId);
    Map<String, Object> findPaymentPii(long paymentId);
    List<Map<String, Object>> findCancelAccountPii(long paymentId);

    long countRefunds(@Param("f") Filter f);
    List<Map<String, Object>> findRefunds(@Param("f") Filter f, @Param("offset") int offset, @Param("size") int size);
    Map<String, Object> findRefund(long refundRequestId);
    List<Map<String, Object>> findRefundCancels(long refundRequestId);

    List<Map<String, Object>> findPaymentExceptions(@Param("includeResolved") boolean includeResolved, @Param("limit") int limit);
    List<Map<String, Object>> findCancelExceptions(@Param("includeResolved") boolean includeResolved, @Param("limit") int limit);

    /** 목록 조건. from·to는 [from, to). 결제번호·주문번호가 있으면 서비스가 기간을 비운다 */
    class Filter {
        public LocalDateTime from;
        public LocalDateTime to;
        public String status;
        public String orderNo;
        public String paymentNo;
        public String holdReasonCd;
        public LocalDate dueBy;
    }
}
