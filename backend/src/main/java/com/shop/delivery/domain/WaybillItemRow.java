package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

/** 출고 운송장 상품 (어느 박스에 무엇을 몇 개) */
public class WaybillItemRow extends Audited {
    public long shipmentWaybillId;
    public long shipmentRequestItemId;
    public int packedQty;
}
