package com.shop.order.domain;

import com.shop.common.persistence.Audited;

/** 주문 상품 ORD_ORDER_ITEM (무엇을, 어디서, 몇 개, 얼마에, 4-2 A). */
public class OrderItemRow extends Audited {
    public Long orderItemId;
    public Long orderId;
    public int orderItemSn;
    public String orderItemNo;
    public Long skuId;
    public Long styleId;
    public int orderQty;
    public long productAmt;
    public long itemPaymentAmt;
    /** 보통 고객에게 파는 값: 상품 금액에서 누구나 받는 즉시 할인을 뺀 것. 임직원 할인이 있는 상품만 (OC-28 A) */
    public Long employeePurchaseMarketPriceAmt;
    public long listPriceAmt;
    public long salePriceAmt;
    public long skuExtraPriceAmt;
    public Long priceHistId;
    public long unitPriceAmt;
    public String addedSourceTypeCd = "DIRECT";
    public String styleNo;
    public String styleNm;
    public String brandNm;
    public String colorCd;
    public String colorDisplayNm;
    public String sizeCd;
    public String sizeNm;
    public String skuNo;
    public String taxationTypeCd;
    public String productImageUrl;
    public Long styleDisplayContentHistId;
    public String consumerWithdrawalRestrictionCd;
    public String consumerWithdrawalRestrictionNoticeCn;
}
