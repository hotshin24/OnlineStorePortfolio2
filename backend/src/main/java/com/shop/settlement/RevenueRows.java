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
        public long orderId, baseDeliveryFeeAmt, remoteAreaDeliveryFeeAmt, deliveryFeeDiscountAmt;
        public String orderNo, salesChannelCd, deliveryFeeDiscountReasonCd;
    }

    /** 주문 상품 한 줄의 주문 당시 금액. discountAmt와 pointAmt는 줄 합계 */
    public static class Item {
        public long orderItemId, unitPriceAmt, discountAmt, pointAmt, skuId, styleId;
        public Long brandId, affiliateId;
        public int orderQty, canceledQty;
        public String taxationTypeCd;
    }

    /** 주문에서 일어난 일 하나. kind: DELIVERED 배송 완료, REVERTED 배송 완료 되돌림, RETURNED 반품 완료 */
    public static class Event {
        public String kind;
        public long sourceId, orderItemId;
        public int qty;
        public LocalDateTime occurredAt, recordedAt;
    }

    public static class Month { public String closingYm, settlementClosingStatusCd; }
}
