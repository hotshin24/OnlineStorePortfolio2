package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 주문 ORD_ORDER (주문 생성 때 넣는 컬럼). 금액은 원 단위 정수 (DECIMAL(15,0)). */
public class OrderRow extends Audited {
    public Long orderId;
    public String orderNo;
    public String orderRequestKeyVal;
    public byte[] orderRequestContentHash;
    public String orderStatusCd = "PAYMENT_PENDING";
    public LocalDateTime orderedAt;
    public LocalDateTime paymentDueAt;
    public Long memberId;
    public String guestOrderYn = "N";
    public String salesChannelCd;
    public String orderEntryPathCd;
    public String osCd;
    public long paymentAmt;
    public long productTotalAmt;
    public long gradeDiscountAmt;
    public long employeeDiscountAmt;
    public long promotionDiscountAmt;
    public long couponDiscountAmt;
    public long pointUsedAmt;
    public Long deliveryFeeMemberCouponId;
    public long baseDeliveryFeeAmt;
    public long remoteAreaDeliveryFeeAmt;
    public long deliveryFeeDiscountAmt;
    public String deliveryFeeDiscountReasonCd;
    public Long freeDeliveryThresholdAmt;
    public long returnDeliveryFeeAmt;
    public long pgTaxableAmt;
    public long pgVatAmt;
    public long pgTaxExemptAmt;
    public String representativeProductNm;
    public int orderItemCnt;
    public String representativeImageUrl;
}
