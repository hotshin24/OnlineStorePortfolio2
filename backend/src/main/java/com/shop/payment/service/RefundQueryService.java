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

    /** 할인 조건과 다른 수단으로 내서 취소하고 있는 결제번호 (PYC-254 A) */
    public String cancelingPaymentNo(long orderId) { return payments.findCancelingMismatch(orderId); }

    public List<RefundView> ofOrder(long orderId, LocalDate today) {
        return mapper.findOrderRefunds(orderId, today);
    }
}
