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

    public RefundQueryService(RefundMapper mapper) {
        this.mapper = mapper;
    }

    /** 승인됐는지 모르는 결제가 있는 주문인가 */
    public boolean hasUnconfirmedPayment(long orderId) {
        return mapper.countUnknownPayments(orderId) > 0;
    }

    public List<RefundView> ofOrder(long orderId, LocalDate today) {
        return mapper.findOrderRefunds(orderId, today);
    }
}
