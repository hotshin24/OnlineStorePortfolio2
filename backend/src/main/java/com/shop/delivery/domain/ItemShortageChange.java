package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 출고 요청 상품 결품 (DC-107 A): 결품 수량 +qty, 결품 처리 횟수 +1, 최근 결품 일시·사유. 조건 = 행 버전, 남은 수량 */
public class ItemShortageChange extends Audited {
    public long shipmentRequestItemId;
    public int qty;
    public String reasonCd;
    public LocalDateTime at;
    public long expectRowVer;

    public ItemShortageChange(long shipmentRequestItemId, int qty, String reasonCd, LocalDateTime at, long expectRowVer) {
        this.shipmentRequestItemId = shipmentRequestItemId;
        this.qty = qty;
        this.reasonCd = reasonCd;
        this.at = at;
        this.expectRowVer = expectRowVer;
    }
}
