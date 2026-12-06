package com.shop.order.domain;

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
        public long unitPriceAmt;
        public long productAmt;
        public long itemGradeDiscountAmt;
        public long itemPaymentAmt;
        public long expectedPointAmt;
        public String productImageUrl;
        public String withdrawalRestrictionNoticeCn;
    }
}
