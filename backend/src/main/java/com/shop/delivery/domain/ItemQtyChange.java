package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

/** 행 하나에 수량을 더하는 갱신 (시스템 경로는 수량을 더하고 CHECK로 막으며 행 버전을 올린다, DC-112 A) */
public class ItemQtyChange extends Audited {
    public long id;
    public long id2;
    public int qty;
    public Long refId;

    public ItemQtyChange(long id, long id2, int qty, Long refId) {
        this.id = id;
        this.id2 = id2;
        this.qty = qty;
        this.refId = refId;
    }
}
