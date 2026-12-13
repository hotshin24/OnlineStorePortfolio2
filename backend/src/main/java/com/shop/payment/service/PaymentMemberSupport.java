package com.shop.payment.service;

import com.shop.payment.mapper.PaymentMapper;
import org.springframework.stereotype.Service;

/** 회원 모듈이 결제 테이블을 직접 읽지 않게 두는 조회 (회원 C-297 A, 구현 IM-376 A). */
@Service
public class PaymentMemberSupport {

    private final PaymentMapper mapper;

    public PaymentMemberSupport(PaymentMapper mapper) {
        this.mapper = mapper;
    }

    /** 이 회원 주문의 완료되지 않은 환불 요청 수 (요청·처리 중·일부 실패·보류·실패) */
    public int countOpenRefunds(long memberId) {
        return mapper.countOpenMemberRefunds(memberId);
    }
}
