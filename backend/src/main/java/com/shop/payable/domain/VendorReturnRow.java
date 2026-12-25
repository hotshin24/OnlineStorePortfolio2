package com.shop.payable.domain;

import com.shop.common.persistence.Audited;

/** 업체 반품·차감 1행 (SCM_VENDOR_RETURN) */
public class VendorReturnRow extends Audited {
    /** 업체 반품·차감 고유 식별 번호 */
    public Long vendorReturnId;
    /** 업체 반품 번호 */
    public String vendorReturnNo;
    /** 업체 반품 상태 코드 */
    public String vendorReturnStatusCd;
    /** 협력사 식별 번호 */
    public Long supplierVendorId;
    /** 발주 라인 식별 번호 */
    public Long purchaseOrderLineId;
    /** 반품·차감 유형 코드 */
    public String vendorReturnTypeCd;
    /** 납품 수령 기록 식별 번호 */
    public Long deliveryReceiptId;
    /** 귀책 구분 코드 */
    public String faultCd;
    /** 하도급법 적용 여부 */
    public String subcontractActAppliedYn;
    /** 반품·차감 사유 */
    public String returnReasonCn;
    /** 반품 수량 */
    public Integer returnQty;
    /** 통화 코드 */
    public String currencyCd;
    /** 차감 금액 (거래 통화) */
    public java.math.BigDecimal deductionAmt;
    /** 재고 처분 원장 키 */
    public String stockLedgerKeyVal;
    /** 대체 납품 입고 예정 식별 번호 */
    public Long replacementInboundPlanId;
    /** 협력사 합의 일시 */
    public java.time.LocalDateTime supplierAgreedAt;
    /** 처리 관리자 식별 번호 */
    public Long processedByAdminUserId;
    /** 승인 관리자 식별 번호 */
    public Long approvedByAdminUserId;
    /** 승인 일시 */
    public java.time.LocalDateTime approvedAt;
    /** 취소 사유 */
    public String cancelReasonCn;
    /** 협력사가 받은 수량 */
    public Integer supplierReceivedQty;
    /** 협력사 수령 일시 */
    public java.time.LocalDateTime supplierReceivedAt;
    /** 수량 차이 처리 내용 */
    public String qtyDifferenceResolutionCn;
    /** 합의한 최종 차감 금액 (거래 통화) */
    public java.math.BigDecimal agreedDeductionAmt;
    /** 수량 차이 승인 관리자 식별 번호 */
    public Long differenceApprovedByAdminUserId;
    /** 근거 감액 조건 키 (하도급) */
    public String deductionConditionKeyVal;
    /** 감액 서면 발급 일시 (하도급) */
    public java.time.LocalDateTime deductionNoticeIssuedAt;
    /** 감액 서면 경로 (하도급) */
    public String deductionNoticeFileUrl;
    /** 행 버전 */
    public Long rowVer;
}
