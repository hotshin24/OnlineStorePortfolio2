package com.shop.inventory;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

/** 재고 정책값 (IM-42 A, 구현 IM-568 A). 값은 공통코드 STOCK_POLICY에서 읽는다 */
@Component
public class InventoryPolicy {

    private final PolicyValues p;

    public InventoryPolicy(PolicyValues p) {
        this.p = p;
    }

    /** "n개 남음" 표시 임계값 (LOW_REMAINING_DISPLAY_QTY, 5-4 A) */
    public int lowRemainingDisplayQty() { return p.number(PolicyKey.STOCK_LOW_REMAINING_DISPLAY_QTY); }

    /** 실사 조정 승인 기준 수량 (STOCKTAKE_APPROVAL_QTY, 7-7 A). 원장에 적용 기준 수량으로 복사 */
    public int stocktakeApprovalQty() { return p.number(PolicyKey.STOCK_STOCKTAKE_APPROVAL_QTY); }

    /** 창고 이동 도착 확인 기한 시간 (TRANSFER_ARRIVAL_DUE_HOURS, IC-438 B) */
    public int transferArrivalDueHours() { return p.number(PolicyKey.STOCK_TRANSFER_ARRIVAL_DUE_HOURS); }

    /** 재입고 알림을 보내는 최소 판매 가능 수량 (RESTOCK_NOTIFY_MIN_QTY, 5-5 B) */
    public int restockNotifyMinQty() { return p.number(PolicyKey.STOCK_RESTOCK_NOTIFY_MIN_QTY); }
}
