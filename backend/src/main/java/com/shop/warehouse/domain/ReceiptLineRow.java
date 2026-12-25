package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

/** 입고 줄 1행 (SCM_RECEIPT_LINE) */
public class ReceiptLineRow extends Audited {
    /** 입고 줄 고유 식별 번호 */
    public Long receiptLineId;
    /** 입고 작업 식별 번호 */
    public Long receiptId;
    /** 입고 줄 순번 */
    public Integer receiptLineSn;
    /** 입고 줄 처리 구분 코드 */
    public String receiptLineHandlingCd;
    /** SKU 식별 번호 */
    public Long skuId;
    /** 입고 예정 식별 번호 */
    public Long inboundPlanId;
    /** 예정 수량 */
    public Integer plannedQty;
    /** 센 수량 */
    public Integer countedQty;
    /** 받은 수량 */
    public Integer receivedQty;
    /** 이동 상자 번호 */
    public String cartonNo;
    /** 취소하는 입고 줄 식별 번호 */
    public Long reversedReceiptLineId;
    /** 처리 결정 관리자 식별 번호 */
    public Long decidedByAdminUserId;
    /** 처리 결정 일시 */
    public java.time.LocalDateTime decidedAt;
}
