package com.shop.settlement;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 매출 인식이 읽는 주문 자료와 매출 인식 원장의 줄 */
public final class RevenueRows {

    private RevenueRows() {}

    /** 매출 인식 원장 1줄. 고치지 않는다. 금액은 되돌림과 반품이면 0 이하 */
    public static class Line extends Audited {
        public Long revenueLedgerId, originalRevenueLedgerId, brandId, styleId, skuId, affiliateId, orderItemId, orderItemStatusHistId, claimItemId, refundRequestId, costAmt;
        public String ledgerKeyVal, revenueEventCd, recognitionYm, originalRecognitionYm, salesChannelCd, taxationTypeCd, orderNo, feeTypeCd;
        public LocalDateTime occurredAt;
        public int recognizedQty;
        public long orderId, grossSalesAmt, discountAmt, pointUsedAmt, netRevenueAmt, vatAmt, supplyRevenueAmt;
        public BigDecimal unitCostAmt;
    }

    public static class Order {
        public String pgEnvironmentCd;
        public long paymentCount, approvedAmt;
        public long orderId, baseDeliveryFeeAmt, remoteAreaDeliveryFeeAmt, deliveryFeeDiscountAmt;
        public String orderNo, salesChannelCd, deliveryFeeDiscountReasonCd;
    }

    /** 주문 상품 한 줄의 주문 당시 금액. discountAmt와 pointAmt는 줄 합계 */
    public static class Item {
        public long orderItemId, unitPriceAmt, discountAmt, pointAmt, skuId, styleId;
        public Long brandId, affiliateId;
        public int orderQty, canceledQty, returnedQty;
        public LocalDateTime missingClaimAt, lastReturnedAt;
        public String taxationTypeCd;
    }

    /**
     * 반품 금액 상세 한 줄 (WC-466 A). 정정 줄에는 바뀐 차이가 아니라 바른 값 전체가 적혀 있다.
     * discountAmt는 할인과 끝수의 합, returnFeeAmt는 반품 배송비와 도서산간 추가의 합
     */
    public static class ReturnDetail {
        public long returnDetailId, orderItemId, grossSalesAmt, discountAmt, pointAmt, returnFeeAmt, pointShortageAmt, waivedDeliveryFeeAmt, deliveryFeeRefundAmt;
        /** 못 받은 상품의 환불이면 신청 상품이 없다 (WC-469) */
        public Long claimItemId, refundRequestId;
        public String processKeyVal;
        public boolean invalidSource;
        public int correctionSn, qty;
        /** refundedAt은 환불이 끝난 때. 환불 요청이 없으면(0원) confirmedAt과 같고, 아직 끝나지 않았으면 null */
        public LocalDateTime confirmedAt, refundedAt, recordedAt;

        long netAmt() { return grossSalesAmt - discountAmt - pointAmt; }
    }

    /** 주문에서 일어난 일 하나. kind: DELIVERED 배송 완료, REVERTED 배송 완료 되돌림, RETURNED 반품. 반품이면 금액은 detail */
    public static class Event {
        public String kind;
        public long sourceId, orderItemId;
        public int qty;
        public LocalDateTime occurredAt, recordedAt;
        public ReturnDetail detail;
    }

    public static class Month { public String closingYm, settlementClosingStatusCd; }
}
