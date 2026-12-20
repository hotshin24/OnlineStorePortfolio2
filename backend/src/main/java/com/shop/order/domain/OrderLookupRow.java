package com.shop.order.domain;

import java.time.LocalDateTime;

/** 로그인 없는 주문 조회가 찾은 주문 (구현 IM-954 A). 회원 ID는 이메일 확인에만 쓰고 응답에 넣지 않는다. */
public class OrderLookupRow {
    public long orderId;
    public String orderNo;
    public Long memberId;
    public String orderStatusCd;
    public LocalDateTime orderedAt;
}
