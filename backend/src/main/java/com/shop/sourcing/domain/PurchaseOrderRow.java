package com.shop.sourcing.domain;

import com.shop.common.persistence.Audited;

/** 발주 1행 (SCM_PURCHASE_ORDER) */
public class PurchaseOrderRow extends Audited {
    /** 발주 고유 식별 번호 */
    public Long purchaseOrderId;
    /** 발주 번호 */
    public String purchaseOrderNo;
    /** 발주 유형 코드 */
    public String purchaseOrderTypeCd;
    /** 발주 상태 코드 */
    public String purchaseOrderStatusCd;
    /** 협력사 식별 번호 */
    public Long supplierVendorId;
    /** 스타일 식별 번호 */
    public Long styleId;
    /** 생산 계획 식별 번호 */
    public Long productionPlanId;
    /** 생산 방식 코드 */
    public String productionMethodCd;
    /** 협력사 스타일 품번 */
    public String supplierStyleNo;
    /** 제조국 코드 */
    public String manufacturingCountryCd;
    /** 통화 코드 */
    public String currencyCd;
    /** 인도 조건 코드 */
    public String incotermsCd;
    /** 결제 조건 코드 */
    public String paymentTermCd;
    /** 지급 일수 */
    public Integer paymentDayCnt;
    /** 선급 비율 */
    public java.math.BigDecimal prepaymentRt;
    /** 납기 일자 */
    public java.time.LocalDate dueDt;
    /** 납품 창고 식별 번호 */
    public Long deliveryWarehouseId;
    /** 제조 위탁 여부 */
    public String manufactureEntrustYn;
    /** 하도급법 적용 여부 */
    public String subcontractActAppliedYn;
    /** 발주 금액 (거래 통화) */
    public java.math.BigDecimal plannedTotalAmt;
    /** 예정 환율 */
    public java.math.BigDecimal planExchangeRateVal;
    /** 예정 환율 기준 일자 */
    public java.time.LocalDate planRateBaseDt;
    /** 발주 예정 원화 금액 */
    public java.math.BigDecimal plannedTotalKrwAmt;
    /** 작성 관리자 식별 번호 */
    public Long writtenByAdminUserId;
    /** 결재 관리자 식별 번호 */
    public Long approvedByAdminUserId;
    /** 결재 일시 */
    public java.time.LocalDateTime approvedAt;
    /** 발주 확정 일시 */
    public java.time.LocalDateTime confirmedAt;
    /** 취소 일시 */
    public java.time.LocalDateTime canceledAt;
    /** 취소 사유 */
    public String cancelReasonCn;
    /** 행 버전 */
    public Long rowVer;
}
