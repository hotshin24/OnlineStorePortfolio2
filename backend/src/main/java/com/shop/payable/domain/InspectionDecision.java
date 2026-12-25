package com.shop.payable.domain;

import com.shop.common.persistence.Audited;

/** 납품의 판단 기록 끝에 더할 한 항목 (SCM_DELIVERY_RECEIPT.INSPECTION_DECISION_JSON, WC-440 A) */
public class InspectionDecision extends Audited {
    public long deliveryReceiptId;
    public String entryJson;
}
