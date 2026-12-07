package com.shop.inventory.domain;

/** 주문 상품의 진행 중 확보가 잡힌 현재고·창고 (배송이 요청 상태와 출발 검사에 쓴다, DC-65 C·DC-76 B) */
public class CommitmentPlace {
    /** 주문 출고 확보면 주문 상품, 재발송 확보면 NULL (대상 둘 중 하나, CK_INV_STOCK_COMMITMENT_TARGET) */
    public Long orderItemId;
    /** 재발송 확보면 출고 요청 상품 (4-10 A), 주문 출고 확보면 NULL */
    public Long shipmentRequestItemId;
    public long stockCommitmentId;
    public long stockId;
    public long skuId;
    public long warehouseId;
    /** FULFILLMENT(출고 센터) / STORAGE(보관 센터) */
    public String warehouseRoleCd;
    public String stockCommitmentStatusCd;
    public int remainingCommittedQty;
}
