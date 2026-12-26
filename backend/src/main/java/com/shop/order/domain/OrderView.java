package com.shop.order.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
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
    public long employeeDiscountAmt;
    public long promotionDiscountAmt;
    public long couponDiscountAmt;
    /** 쓴 적립금 */
    public long pointUsedAmt;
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

    /** 사은품 예약 기록이 없으면 null. 고객 표시 이름과 배송 상태만 공개한다. */
    public com.shop.freebie.FreebieOrderQuery.View freebie;

    /** 결제 수단 할인의 조건 (PYC-254 A). 받지 않은 주문이면 null. 할인액은 promotionDiscountAmt에 이미 들어 있다 */
    public PaymentCondition paymentCondition;

    /** 조건과 다른 수단으로 내서 취소하고 있는 결제. 이것이 취소됐다고 확인되기 전에는 다시 결제할 수 없다. 없으면 null */
    public String cancelingPaymentNo;

    /** 고객 출고 전 주문 취소를 받는가 (구현 IM-512 A, 취소 서비스와 같은 판정: 남은 주문 상품이 모두 출고 요청이고 출고 요청이 모두 출고 대기·재고 입고 대기) */
    public boolean cancelable;
    /** 결제 결과를 아직 모름. 주문이 끝났어도 "결제하지 않음"이라고 말하지 않는다 (재고풀기 A) */
    public boolean paymentUnconfirmed;
    /** 결제사에서 결제가 취소됐고 남은 청구가 0원으로 확인됨. 처음부터 결제되지 않은 것과 나눠 보인다 (PYC-242) */
    public boolean paymentCanceledNoCharge;
    /** 결과 불명 결제가 있어 다시 결제할 수 없음. 화면은 결제 단추를 숨긴다 */
    public boolean paymentRetryBlocked;

    /** 창고를 떠난 운송장 (구현 IM-511 A). 택배사 이름·조회 주소는 설정값, 도착 예정일은 DC-231 A */
    public List<Waybill> waybills = new ArrayList<>();

    public static class Waybill {
        public String trackingNo;
        public String carrierNm;
        public String trackingUrl;
        @JsonIgnore
        public String shipmentWaybillStatusCd;
        public String receiptMethodCd;
        public String failureReasonCd;
        public java.time.LocalDate redeliveryDt;
        /** 볼 수 있는 추적 기록이 있는지. 1차 주문이거나 보관 기간(12개월)이 지났으면 false */
        public boolean hasHistory;

        /** 고객 API 기존 키·값 유지 (명명 반영 전 운송장 상태 값) */
        @JsonProperty("waybillStatusCd")
        public String legacyWaybillStatusCd() { return com.shop.common.web.CustomerLegacyCodes.waybillStatus(shipmentWaybillStatusCd); }
        public LocalDateTime shippedAt;
        public java.time.LocalDate expectedDeliveryDt;
        public LocalDateTime deliveredAt;
        /** 이 운송장에 담긴 주문 상품 번호 */
        public List<String> orderItemNos = new ArrayList<>();
    }

    /** 환불 (IM-95 A): 금액, 고객 상태(진행 중·완료·지연), 요청·완료 일시, 사유 */
    public List<RefundView> refunds = new ArrayList<>();

    public static class Item {
        @JsonIgnore public Long orderId;
        @JsonIgnore public Long orderItemId;
        public String orderItemNo;
        public String orderItemStatusCd;
        public String styleNo;
        public String styleNm;
        public String brandNm;
        public String colorDisplayNm;
        public String sizeNm;
        @JsonProperty("skuCd")   // 고객 API 기존 키 유지
        public String skuNo;
        public int orderQty;
        /** 취소 수량과 사유 (IM-95 A). 1차는 결품만이라 사유 = 공급 곤란 사유(OUT_OF_STOCK), 취소가 없으면 NULL */
        public int canceledQty;
        public String cancelReasonCd;
        public long unitPriceAmt;
        public long productAmt;
        public long itemGradeDiscountAmt;
        public long itemEmployeeDiscountAmt;
        public long itemPromotionDiscountAmt;
        public String promotionNm;
        public long itemProductCouponDiscountAmt;
        public long itemCartCouponDiscountAmt;
        public long itemPaymentMethodDiscountAmt;
        public long itemPointUsedAmt;
        public long itemPaymentAmt;
        @JsonProperty("expectedPointAmt")
        public long expectedPointEarnAmt;
        public String productImageUrl;
        @JsonProperty("withdrawalRestrictionNoticeCn")
        public String consumerWithdrawalRestrictionNoticeCn;
        /** 배송 완료 일시(청약철회 기산점)·구매 확정 일시와 방식 (IM-112 A) */
        public java.time.LocalDateTime deliveredAt;
        /** 이날 새벽에 자동으로 구매 확정된다. 배송 완료 상태일 때만 뜻이 있고, 모르면 NULL (OC-396 A) */
        public java.time.LocalDate autoPurchaseConfirmDueDt;
        /** 예정일의 저장된 근거. 예정일이 없으면 NULL */
        public String autoPurchaseConfirmBasisCd;
        public java.time.LocalDateTime purchaseConfirmedAt;
        public String purchaseConfirmationMethodCd;
    }
}
