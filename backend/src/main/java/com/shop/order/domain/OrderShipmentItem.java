package com.shop.order.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 배송·구매 확정이 잠그고 읽는 주문 상품 (상세 행을 잠근 값) */
public class OrderShipmentItem {
    public long orderItemId;
    public String orderItemNo;
    public long skuId;
    public String orderItemStatusCd;
    public int orderQty;
    public int canceledQty;
    public int returnedQty;
    public long rowVer;
    public String deliveryServiceTypeCd;
    public LocalDate guaranteedArrivalDt;
    public LocalDate currentPromisedSupplyDt;
    public LocalDateTime firstShippedAt;
    public LocalDateTime deliveredAt;
    /** 저장된 자동 구매 확정 예정일 (OC-396 A) */
    public LocalDate autoPurchaseConfirmDueDt;
    /** 배치가 확정에 쓰는 날: 저장된 예정일. 칸이 생기기 전에 배송 완료돼 비어 있으면 NULL이고 확정하지 않는다 (OC-397 답 전, 매퍼의 confirmDue 한 곳) */
    public LocalDate confirmDueDt;
    public LocalDateTime purchaseConfirmedAt;
}
