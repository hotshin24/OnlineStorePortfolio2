package com.shop.order.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.LocalDateTime;

/** 고객 주문 목록 한 줄 (IM-44 B, 대표 상품명 "외 N건" 10-6 A) */
public class OrderSummary {
    @JsonIgnore public Long orderId;
    public String orderNo;
    public String orderStatusCd;
    public LocalDateTime orderedAt;
    public LocalDateTime paymentDueAt;
    public long paymentAmt;
    public String representativeProductNm;
    public int orderItemCnt;
    public String representativeImageUrl;
}
