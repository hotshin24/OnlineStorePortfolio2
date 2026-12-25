package com.shop.payable.domain;

import com.shop.common.persistence.Audited;

/** 협력사 지급 건 1행 (SCM_SUPPLIER_PAYMENT) */
public class SupplierPaymentRow extends Audited {
    /** 지급 건 고유 식별 번호 */
    public Long supplierPaymentId;
    /** 지급 번호 */
    public String supplierPaymentNo;
    /** 협력사 식별 번호 */
    public Long supplierVendorId;
    /** 지급을 요청할 때 승인돼 있던 계좌 버전 */
    public Long supplierBankAccountId;
    /** 지급 건 유형 코드 */
    public String supplierPaymentTypeCd;
    /** 지급 건 상태 코드 */
    public String supplierPaymentStatusCd;
    /** 통화 코드 */
    public String currencyCd;
    /** 지급 금액 (거래 통화) */
    public java.math.BigDecimal paymentForeignAmt;
    /** 지급 원화 금액 */
    public java.math.BigDecimal paymentKrwAmt;
    /** 근거 매입 원장 원화 합계 */
    public java.math.BigDecimal ledgerTotalKrwAmt;
    /** 하도급법 적용 여부 */
    public String subcontractActAppliedYn;
    /** 기산 구분 코드 */
    public String dueBaseTypeCd;
    /** 기산 일자 */
    public java.time.LocalDate dueBaseDt;
    /** 법정 지급 기한 */
    public java.time.LocalDate legalDueDt;
    /** 약정 지급일 */
    public java.time.LocalDate agreedPaymentDt;
    /** 지급 수단 코드 */
    public String paymentMeansCd;
    /** 지급 요청 관리자 식별 번호 */
    public Long requestedByAdminUserId;
    /** 지급 요청 일시 */
    public java.time.LocalDateTime requestedAt;
    /** 지급 승인 관리자 식별 번호 */
    public Long approvedByAdminUserId;
    /** 지급 승인 일시 */
    public java.time.LocalDateTime approvedAt;
    /** 지급 완료 일시 */
    public java.time.LocalDateTime paidAt;
    /** 지급 완료 기록 관리자 식별 번호 */
    public Long paidByAdminUserId;
    /** 이체 참조 번호 */
    public String transferReferenceNo;
    /** 끝난 송금 시도 기록 */
    public String transferAttemptJson;
    /** 증빙 유형 코드 */
    public String evidenceTypeCd;
    /** 증빙 번호 */
    public String evidenceNo;
    /** 증빙 작성 일자 */
    public java.time.LocalDate evidenceIssuedDt;
    /** 공급가액 */
    public java.math.BigDecimal supplyAmt;
    /** 세액 */
    public java.math.BigDecimal vatAmt;
    /** 세액 근거와 정정 사유 */
    public String vatBasisCn;
    /** 행 버전 */
    public Long rowVer;
}
