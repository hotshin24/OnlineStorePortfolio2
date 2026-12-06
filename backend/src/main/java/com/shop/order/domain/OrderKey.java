package com.shop.order.domain;

/** 주문 요청 키로 찾은 기존 주문 (중복 요청 판정, OC-66 B) */
public class OrderKey {
    public Long orderId;
    public String orderNo;
    public Long memberId;
    public byte[] orderRequestContentHash;
}
