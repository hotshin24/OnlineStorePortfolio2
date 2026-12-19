package com.shop.order.domain;

import java.time.LocalDateTime;

/** 재판매 의심 합산에 든 주문 × 스타일 1행 (주문 8-3 A, 구현 IM-852 A). 취소 수량은 뺀 수량 */
public class ResaleRow {
    public long styleId;
    public String styleNo;
    public String orderNo;
    public LocalDateTime paidAt;
    public int qty;
    public boolean sameMember;
    public boolean sameAddress;
}
