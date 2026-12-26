package com.shop.settlement;

import java.time.YearMonth;

/** 같은 달의 재고 월 마감이 끝났는지 (WC-48 A). 재고 월 마감 기능이 구현한다. 구현이 없으면 정산 달을 마감할 수 없다 */
public interface InventoryClosingStatus {

    /** 마감 또는 결산 확정이면 true */
    boolean closed(YearMonth month);
}
