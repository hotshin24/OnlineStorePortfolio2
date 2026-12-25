package com.shop.payable.domain;

import com.shop.common.persistence.Audited;

/** 매입 확정 원장 1행 (SCM_PURCHASE_LEDGER) */
public class PurchaseLedgerRow extends Audited {
    /** 매입 확정 원장 고유 식별 번호 */
    public Long purchaseLedgerId;
    /** 원장 중복 방지 키 */
    public String ledgerKeyVal;
    /** 매입 원장 사건 코드 */
    public String purchaseLedgerEventCd;
    /** 협력사 식별 번호 */
    public Long supplierVendorId;
    /** 발주 라인 식별 번호 */
    public Long purchaseOrderLineId;
    /** 입고 예정 식별 번호 */
    public Long inboundPlanId;
    /** 창고 입고 줄 식별 번호 */
    public Long receiptLineId;
    /** 선적 상품 식별 번호. FOB·CIF의 확정이면 이 칸을, 아니면 입고 줄을 채운다 */
    public Long cargoShipmentItemId;
    /** 수량 */
    public java.math.BigDecimal ledgerQty;
    /** 통화 코드 */
    public String currencyCd;
    /** 금액 (거래 통화) */
    public java.math.BigDecimal foreignAmt;
    /** 원화 금액 */
    /** 통화 1단위당 원화. 원화면 null */
    public java.math.BigDecimal exchangeRateVal;
    public java.math.BigDecimal krwAmt;
    /** 발생 일시 */
    public java.time.LocalDateTime occurredAt;
    /** 차감 사유 코드 */
    public String deductionReasonCd;
    /** 업체 반품·차감 식별 번호 */
    public Long vendorReturnId;
    /** 근거 감액 조건 키 */
    public String deductionConditionKeyVal;
    /** 하도급법 적용 여부 */
    public String subcontractActAppliedYn;
    /** 협력사 합의 일시 */
    public java.time.LocalDateTime supplierAgreedAt;
    /** 감액 서면 발급 일시 */
    public java.time.LocalDateTime deductionNoticeIssuedAt;
    /** 감액 서면 경로 */
    public String deductionNoticeFileUrl;
    /** 지급 건 식별 번호 */
    public Long supplierPaymentId;
    /** 원래 원장 식별 번호 */
    public Long originalPurchaseLedgerId;
    /** 은행 입금 증빙 JSON. 협력사 반환과 선급 반환만 (WC-452 A) */
    public String bankEvidenceJson;
}
