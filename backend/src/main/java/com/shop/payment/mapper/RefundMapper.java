package com.shop.payment.mapper;

import com.shop.payment.domain.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 환불 요청 → 결제 취소 (1-3 A, 5-1 B, 5-9 A, IM-81 A). 잠그는 순서는 회원 행 → 결제 행 → 환불 요청 → 취소 행이다
 * (예외 완료 트랜잭션의 취소 행 → 환불 요청 순서(PYC-170 A)는 운영자 재전송과 함께 뒤 범위).
 */
@Mapper
public interface RefundMapper {
    String findPgEnvironment(@Param("cancelNo") String cancelNo);


    // ---- 환불 요청

    RefundRequestRow findRefundByKey(@Param("key") String key);

    RefundRequestRow findRefund(@Param("refundRequestId") long refundRequestId);

    RefundRequestRow lockRefund(@Param("refundRequestId") long refundRequestId);

    RefundNoticeInfo findRefundNoticeInfo(@Param("refundRequestId") long refundRequestId);

    void insertRefund(RefundRequestRow row);

    /** 상태 칸을 한 번에 쓴다. 조건: 상태 = expectStatusCd */
    int updateRefund(RefundRequestRow row);

    /** 다음 처리 예정 일시가 지난 요청 (IX_PAY_REFUND_REQUEST_NEXT_PROCESS_AT) */
    List<Long> findRefundDue(@Param("now") LocalDateTime now, @Param("afterId") long afterId, @Param("limit") int limit);

    /** 결품 환불 금액 근거 */
    OutOfStockBasis findOutOfStockBasis(@Param("shipmentRequestItemId") long shipmentRequestItemId);

    /** 같은 주문 상품의 결품 환불 요청 총액 합계 (beforeId가 있으면 그보다 앞 요청만) */
    long sumItemOutOfStockRefunds(@Param("orderItemId") long orderItemId, @Param("beforeId") Long beforeId);



    /** 주문의 정상 승인 결제 (용도 주문, 상태 승인, 이상 승인 아님). 없으면 null */
    CancelBalance findApprovedOrderPayment(@Param("orderId") long orderId);

    long findOrderItemOfClaimItem(@Param("claimItemId") long claimItemId);
    OutOfStockBasis findItemRefundBasis(@Param("orderItemId") long orderItemId);

    java.util.List<com.shop.payment.service.RefundRequestService.RefundState> findRefundStates(@Param("keyLike") String keyLike, @Param("id") Long id);

    long sumPaymentRefunds(@Param("paymentId") long paymentId);

    int countUnknownPayments(@Param("orderId") long orderId);

    int countResultUnknown(@Param("orderId") long orderId);

    int countCanceledNoCharge(@Param("orderId") long orderId);

    List<RefundView> findOrderRefunds(@Param("orderId") long orderId, @Param("today") java.time.LocalDate today);

    // ---- 결제 행 금액

    /** 완료 알림의 회원 FK 잠금보다 먼저, 결제 잠금 전에 같은 회원을 공유 잠금한다. 비회원은 없음 */
    Long lockMemberBeforePayment(@Param("paymentId") long paymentId);

    CancelBalance lockBalance(@Param("paymentId") long paymentId);

    int addCancelAmounts(CancelAmountChange change);

    /** 이 결제의 취소 행이 이미 쓴 과세·부가세·면세 (재시도를 끝낸 실패 행은 빼고) */
    TaxUsed sumCancelTax(@Param("paymentId") long paymentId);

    // ---- 결제 취소

    /** 이 요청의 끝나지 않은 취소 행 금액 (요청·결과 불명·재시도 예정인 실패) */
    long sumUnfinishedCancel(@Param("refundRequestId") long refundRequestId);

    int nextCancelSn(@Param("paymentId") long paymentId);

    void insertCancel(PaymentRefundRow row);

    void insertCancelDetail(PaymentRefundRow row);

    PaymentRefundRow findCancel(@Param("paymentRefundId") long paymentRefundId);

    /** 취소 행과 상세 행을 잠근다 (결제 행 잠금 뒤) */
    PaymentRefundRow lockCancel(@Param("paymentRefundId") long paymentRefundId);

    /** 조건: 상태 = expectStatusCd */
    int updateCancel(PaymentRefundRow row);

    int updateCancelDetail(PaymentRefundRow row);

    List<PaymentRefundRow> findCancelsOfRefund(@Param("refundRequestId") long refundRequestId);

    /** 다음 조회 예정이 지난 취소 행 (IX_PAY_PAYMENT_CANCEL_NEXT_INQUIRY_AT) */
    List<Long> findCancelInquiryDue(@Param("now") LocalDateTime now, @Param("afterId") long afterId, @Param("limit") int limit);

    /** 재시도 예정이 지난 실패 행 (IX_PAY_PAYMENT_CANCEL_NEXT_RETRY_AT) */
    List<Long> findCancelRetryDue(@Param("now") LocalDateTime now, @Param("afterId") long afterId, @Param("limit") int limit);

    int resolveCancelManual(@Param("paymentRefundId") long paymentRefundId, @Param("at") java.time.LocalDateTime at,
                            @Param("adminId") long adminId, @Param("row") com.shop.common.persistence.Audited row);

    int reopenCancelManual(@Param("paymentRefundId") long paymentRefundId, @Param("reasonCd") String reasonCd,
                           @Param("row") com.shop.common.persistence.Audited row);

    int countOpenExceptionCancels(@Param("refundRequestId") long refundRequestId);

    Long findCancelIdByNo(@Param("cancelNo") String cancelNo);

    com.shop.payment.domain.ItemPointUse findItemPointUse(@org.apache.ibatis.annotations.Param("orderItemId") long orderItemId);

    java.util.List<com.shop.payment.domain.ItemPointUse> findOrderPointUses(@org.apache.ibatis.annotations.Param("orderId") long orderId);

    long findOrderMember(@org.apache.ibatis.annotations.Param("orderId") long orderId);
}
