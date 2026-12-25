package com.shop.payment.domain;

/** 주문 상품이 쓴 적립금과 취소·반품으로 끝난 수량 */
public class ItemPointUse {
    public long orderItemId;
    public long purchaseAmt;
    public long otherAmt;
    public int orderQty;
    public int endedQty;
}
