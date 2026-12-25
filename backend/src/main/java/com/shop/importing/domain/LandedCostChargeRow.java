package com.shop.importing.domain;

import com.shop.common.persistence.Audited;

/** 부대비 청구 1행 (SCM_LANDED_COST_CHARGE) */
public class LandedCostChargeRow extends Audited {
    /** 부대비 청구 고유 식별 번호 */
    public Long landedCostChargeId;
    /** 청구 업체 식별 번호 */
    public Long billingVendorId;
    /** 부대비 유형 코드 */
    public String landedCostTypeCd;
    /** 선적 식별 번호 */
    public Long cargoShipmentId;
    /** 발주 식별 번호 */
    public Long purchaseOrderId;
    /** 통화 코드 */
    public String currencyCd;
    /** 청구 금액 (청구 통화) */
    public java.math.BigDecimal chargeForeignAmt;
    /** 환율 사본 */
    public java.math.BigDecimal exchangeRateVal;
    /** 청구 금액 (원화) */
    public java.math.BigDecimal chargeKrwAmt;
    /** 청구 부가세 */
    public java.math.BigDecimal vatAmt;
    /** 청구 증빙 번호 */
    public String evidenceNo;
    /** 청구서 줄 번호 */
    public Integer evidenceLineSn;
    /** 청구 일자 */
    public java.time.LocalDate billedDt;
    /** 증빙 작성 일자 */
    public java.time.LocalDate evidenceIssuedDt;
    /** 배분 일시 */
    public java.time.LocalDateTime allocatedAt;
    /** 늦은 청구 여부 */
    public String lateChargeYn;
    /** 정산 조정 원장 키 */
    public String settlementAdjustmentKeyVal;
    /** 부대비 청구 상태 코드 */
    public String chargeStatusCd;
    /** 취소 사유 */
    public String cancelReasonCn;
    /** 행 버전 */
    public Long rowVer;
}
