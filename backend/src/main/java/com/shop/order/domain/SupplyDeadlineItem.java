package com.shop.order.domain;

import java.time.LocalDate;

/** 공급 조치 기한에 걸린 미출고 주문 상품 1행 (주문 OC-247 A·OC-257 A, 구현 IM-604 A·IM-606 A). 개인정보 없음 */
public class SupplyDeadlineItem {
    public long orderItemId;
    public long orderId;
    public String orderNo;
    public String orderItemNo;
    public String styleNm;
    public String colorDisplayNm;
    public String sizeNm;
    public LocalDate supplyActionDueDt;
    public int orderQty;
    public int canceledQty;
    public int shippedQty;
    public Long shipmentRequestId;
    public String shipmentRequestStatusCd;
    public String holdReasonCd;
    /** NO_REQUEST, CONTRACT_NOT_ISSUED, REQUEST_HELD, WAITING_STOCK, NOT_RELEASED, SHORTAGE_PENDING, WAREHOUSE_WORKING */
    public String blockReasonCd;

    public int remainingQty() {
        return orderQty - canceledQty - shippedQty;
    }
}
