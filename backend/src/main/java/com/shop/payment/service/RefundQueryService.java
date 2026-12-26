package com.shop.payment.service;

import com.shop.payment.domain.RefundView;
import com.shop.payment.mapper.RefundMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

/** 고객 주문 상세의 환불 목록 (IM-95 A). 주문 조회가 부른다 */
@Service
public class RefundQueryService {

    private final RefundMapper mapper;
    private final com.shop.payment.mapper.PaymentMapper payments;

    public RefundQueryService(RefundMapper mapper, com.shop.payment.mapper.PaymentMapper payments) {
        this.payments = payments;
        this.mapper = mapper;
    }

    /** 승인됐는지 모르는 결제가 있는 주문인가 */
    public boolean hasUnconfirmedPayment(long orderId) {
        return mapper.countUnknownPayments(orderId) > 0;
    }

    /** 결과 불명 결제가 있어 이 주문에 새 결제를 받지 않는가. 결제 시작(PaymentService.start)과 같은 판정 */
    public boolean retryBlocked(long orderId) {
        return mapper.countResultUnknown(orderId) > 0;
    }

    /** PG가 취소됐고 남은 청구가 0원이라고 답한 결제만 있는 주문인가. 처음부터 결제되지 않은 것과 다르다 (PYC-242) */
    public boolean canceledWithoutCharge(long orderId) {
        return mapper.countCanceledNoCharge(orderId) > 0;
    }

    /** 할인 조건과 다른 수단으로 내서 취소하고 있는 결제번호 (PYC-254 A) */
    public String cancelingPaymentNo(long orderId) { return payments.findCancelingMismatch(orderId); }

    public List<RefundView> ofOrder(long orderId, LocalDate today) {
        return mapper.findOrderRefunds(orderId, today);
    }
}
