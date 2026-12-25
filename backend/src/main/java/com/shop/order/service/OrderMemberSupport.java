package com.shop.order.service;

import com.shop.order.mapper.OrderMapper;
import org.springframework.stereotype.Service;

/** 회원 모듈이 주문 테이블을 직접 읽지 않게 두는 조회 (회원 C-297 A, 구현 IM-376 A). */
@Service
public class OrderMemberSupport {

    private final OrderMapper mapper;

    public OrderMemberSupport(OrderMapper mapper) {
        this.mapper = mapper;
    }

    /** 결제 완료·출고 요청·출고·배송 완료이거나 끝나지 않은 클레임이 있는 이 회원의 주문 상품 수 (결제 대기는 결제 만료로 끝나므로 세지 않는다) */
    public int countOpenItems(long memberId) {
        return mapper.countOpenMemberItems(memberId);
    }
}
