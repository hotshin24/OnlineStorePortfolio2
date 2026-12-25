package com.shop.sourcing.domain;

import com.shop.common.persistence.Audited;

/** 발주 변경 1행 (SCM_PURCHASE_ORDER_CHANGE) */
public class PurchaseOrderChangeRow extends Audited {
    /** 발주 변경 고유 식별 번호 */
    public Long purchaseOrderChangeId;
    /** 발주 식별 번호 */
    public Long purchaseOrderId;
    /** 변경 순번 */
    public Integer changeSn;
    /** 발주 변경 상태 코드 */
    public String changeStatusCd;
    /** 변경 사유 코드 */
    public String purchaseOrderChangeReasonCd;
    /** 변경 상세 사유 */
    public String changeReasonCn;
    /** 요청 주체 코드 */
    public String requestedBySideCd;
    /** 변경 전 값 */
    public String beforeJson;
    /** 변경 후 값 */
    public String afterJson;
    /** 발주 금액 증감 (거래 통화) */
    public java.math.BigDecimal amountChangeAmt;
    /** 요청 등록 관리자 식별 번호 */
    public Long requestedByAdminUserId;
    /** 변경 요청 접수 일시 */
    public java.time.LocalDateTime requestReceivedAt;
    /** 협력사 합의 일시 */
    public java.time.LocalDateTime supplierAgreedAt;
    /** 결재 관리자 식별 번호 */
    public Long approvedByAdminUserId;
    /** 결재 일시 */
    public java.time.LocalDateTime approvedAt;
    /** 반영 일시 */
    public java.time.LocalDateTime appliedAt;
    /** 반려 사유 */
    public String rejectionReasonCn;
}
