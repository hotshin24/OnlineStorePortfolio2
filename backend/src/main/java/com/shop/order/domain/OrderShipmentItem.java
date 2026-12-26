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
    /** 예정일의 근거: POLICY_AT_DELIVERY 배송 완료 때의 정책, MAX_PERIOD_EXCEPTION 그때의 기준을 알 수 없어 가장 긴 30일 (V47만 넣음, OC-398 A), HOLD_EXTENDED 보류됐던 날수만큼 미룸 (OC-400 A) */
    public String autoPurchaseConfirmBasisCd;
    public LocalDateTime purchaseConfirmedAt;
}
