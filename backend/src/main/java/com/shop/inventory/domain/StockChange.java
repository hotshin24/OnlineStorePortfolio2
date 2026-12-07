package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/**
 * 현재고 정상·예약·할당 수량 UPDATE 한 번의 인자. 정상 증감은 피킹 결품 실사 조정만 쓴다(IC-518 B, 그 밖은 0). 수량은 상대값(IC-158 A, 2-6 A)이고, 품절 시작·최초 판매 가능·재고 수량 변경 일시를 같은 문장에서 고친다
 * (IC-73 A, IC-71 A, IC-24 A). requiredOrderableQty가 있으면 "일반 주문 가능 수량 ≥ 그 값"을 조건으로 건다(5-1 B, 0행이면 품절).
 */
public class StockChange extends Audited {
    public long stockId;
    public int normalDelta;
    public int reservedDelta;
    public int allocatedDelta;
    public Integer requiredOrderableQty;
    public LocalDateTime now;

    public StockChange(long stockId, int reservedDelta, int allocatedDelta, Integer requiredOrderableQty, LocalDateTime now) {
        this.stockId = stockId;
        this.reservedDelta = reservedDelta;
        this.allocatedDelta = allocatedDelta;
        this.requiredOrderableQty = requiredOrderableQty;
        this.now = now;
    }
}
