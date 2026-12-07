package com.shop.order.domain;

import com.shop.payment.domain.RefundView;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 고객 주문 상세 응답 (IM-44 B). 배송지 암호문은 서비스가 복호화하고, 휴대폰은 가운데를 가려 내보낸다. */
public class OrderView {
    @JsonIgnore public Long orderId;
    public String orderNo;
    public String orderStatusCd;
    public LocalDateTime orderedAt;
    public LocalDateTime paymentDueAt;
    public String salesChannelCd;
    public String orderEntryPathCd;

    public long productTotalAmt;
    public long gradeDiscountAmt;
    public long baseDeliveryFeeAmt;
    public long remoteAreaDeliveryFeeAmt;
    public long deliveryFeeDiscountAmt;
    public String deliveryFeeDiscountReasonCd;
    public Long freeDeliveryThresholdAmt;
    public long returnDeliveryFeeAmt;
    public long paymentAmt;

    public String orderGradeCd;
    public BigDecimal orderGradeDiscountRt;

    public String recipientNm;
    @JsonIgnore public byte[] recipientMobilePhoneNumberEnc;
    public String recipientMobilePhoneMasked;
    public String postalCodeVal;
    public String roadAddr;
    public String lotNumberAddr;
    @JsonIgnore public byte[] detailAddressEnc;
    public String detailAddress;
    public String deliveryPlaceCd;
    public String entranceAccessMethodCd;

    public List<Item> items = new ArrayList<>();

    /** 환불 (IM-95 A): 금액, 고객 상태(진행 중·완료·지연), 요청·완료 일시, 사유 */
    public List<RefundView> refunds = new ArrayList<>();

    public static class Item {
        @JsonIgnore public Long orderId;
        public String orderItemNo;
        public String orderItemStatusCd;
        public String styleNo;
        public String styleNm;
        public String brandNm;
        public String colorDisplayNm;
        public String sizeNm;
        public String skuCd;
        public int orderQty;
        /** 취소 수량과 사유 (IM-95 A). 1차는 결품만이라 사유 = 공급 곤란 사유(OUT_OF_STOCK), 취소가 없으면 NULL */
        public int canceledQty;
        public String cancelReasonCd;
        public long unitPriceAmt;
        public long productAmt;
        public long itemGradeDiscountAmt;
        public long itemPaymentAmt;
        public long expectedPointAmt;
        public String productImageUrl;
        public String withdrawalRestrictionNoticeCn;
        /** 배송 완료 일시(청약철회 기산점)·구매 확정 일시와 방식 (IM-112 A) */
        public java.time.LocalDateTime deliveredAt;
        public java.time.LocalDateTime purchaseConfirmedAt;
        public String purchaseConfirmationMethodCd;
    }
}
