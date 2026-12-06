package com.shop.inventory.domain;

/** 주문 상품의 진행 중 확보가 잡힌 현재고·창고 (배송이 요청 상태와 출발 검사에 쓴다, DC-65 C·DC-76 B) */
public class CommitmentPlace {
    public long orderItemId;
    public long stockCommitmentId;
    public long stockId;
    public long skuId;
    public long warehouseId;
    /** FULFILLMENT(출고 센터) / STORAGE(보관 센터) */
    public String warehouseRoleCd;
    public String stockCommitmentStatusCd;
    public int remainingCommittedQty;
}
