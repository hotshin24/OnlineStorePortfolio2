package com.shop.order.domain;

import com.shop.common.persistence.Audited;

/** 결품으로 주문 상품 취소 수량을 늘린다 (8-4 A, OC-322 A). 상태가 바뀌면 newStatusCd = CANCELED */
public class OrderItemShortageChange extends Audited {
    public long orderItemId;
    public int qty;
    public String previousStatusCd;
    public String newStatusCd;
    public long rowVersionNo;
    /** 공급 곤란 사유: 피킹 결품 OUT_OF_STOCK, 검수 양품 부족 QUALITY_ISSUE (OC-324 A) */
    public String supplyDifficultyReasonCd = "OUT_OF_STOCK";
}
