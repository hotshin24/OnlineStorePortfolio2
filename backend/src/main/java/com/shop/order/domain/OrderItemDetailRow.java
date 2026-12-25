package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;

/** 주문 상품 상세 ORD_ORDER_ITEM_DETAIL (상태·할인·적립, 모든 주문 상품에 1행, OC-231 A). 이번 범위의 할인 출처는 등급 하나 (IM-45 A). */
public class OrderItemDetailRow extends Audited {
    public Long orderItemId;
    public String orderItemStatusCd = "PAYMENT_PENDING";
    public int orderQty;
    public long itemGradeDiscountAmt;
    public long itemEmployeeDiscountAmt;
    public Long employeeAnnualDiscountLimitId;
    public Long productDiscountPolicyId;
    public long itemPromotionDiscountAmt;
    public Long productMemberCouponId;
    public long itemProductCouponDiscountAmt;
    public Long cartMemberCouponId;
    public long itemCartCouponDiscountAmt;
    public Long paymentMethodDiscountPolicyId;
    public long itemPaymentMethodDiscountAmt;
    public long itemPurchasePointUsedAmt;
    public long itemOtherPointUsedAmt;
    public BigDecimal pointEarnRt;
    public long expectedPointEarnAmt;
    public String deliveryServiceTypeCd = "STANDARD";
    public long rowVer;
}
