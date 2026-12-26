package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

/** 출고 요청 상품 */
public class ShipmentRequestItemRow extends Audited {
    public Long shipmentRequestItemId;
    public long shipmentRequestId;
    public String shipmentRequestReasonCd;
    public Long orderItemId;
    public Long skuId;
    public Long freebieOrderId, freebieItemId;
    /** 재발송: 원래 운송장·원래 요청 상품(복합 FK → 운송장 상품 PK)과 재발송 근거 (DC-47 B, DC-106 A) */
    public Long originalShipmentWaybillId;
    public Long originalShipmentRequestItemId;
    public String reshipmentBasisCd;
    public String bundleDeliveryYn;
    public int requestQty;
    public int packedTotalQty;
    public int shippedQty;
    public int outOfStockQty;
    public int cancelPendingQty;
    public int canceledQty;
    public int remainingShipQty;
    public int outOfStockEventCnt;
    public long rowVer;
    /** 읽을 때 부모 요청에서 같이 읽는 값 */
    public Long orderId;
    public String shipmentRequestStatusCd;
    public long warehouseId;

    /** 박스에 더 담을 수 있는 수량 (CK_DLV_SHIPMENT_REQUEST_ITEM_QTY) */
    public int packableQty() {
        return requestQty - packedTotalQty - outOfStockQty - canceledQty - cancelPendingQty;
    }
}
