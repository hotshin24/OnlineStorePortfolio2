package com.shop.importing.domain;

import com.shop.common.persistence.Audited;

/** 선적 상품 1행 (SCM_CARGO_SHIPMENT_ITEM) */
public class CargoShipmentItemRow extends Audited {
    /** 선적 상품 고유 식별 번호 */
    public Long cargoShipmentItemId;
    /** 선적 식별 번호 */
    public Long cargoShipmentId;
    /** 입고 예정 식별 번호 */
    public Long inboundPlanId;
    /** 발주 라인 식별 번호 */
    public Long purchaseOrderLineId;
    /** 선적 수량 */
    public Integer shippedQty;
    /** 품목별 세번 */
    public String hsCodeNo;
    /** 관세율 */
    public java.math.BigDecimal customsDutyRt;
    /** 관세율 확인 근거 */
    public String dutyRateEvidenceCn;
    /** 과세가격 중 상품 대가 */
    public java.math.BigDecimal goodsCustomsAmt;
    /** 과세가격 중 운임 */
    public java.math.BigDecimal freightCustomsAmt;
    /** 과세가격 중 보험료 */
    public java.math.BigDecimal insuranceCustomsAmt;
    /** 과세가격 중 사급 자재 가산액 */
    public java.math.BigDecimal providedMaterialCustomsAmt;
    /** 과세가격 중 기타 가산액 */
    public java.math.BigDecimal otherCustomsAmt;
    /** 상품별 과세가격 */
    public java.math.BigDecimal customsValueKrwAmt;
    /** 상품별 관세 */
    public java.math.BigDecimal customsDutyAmt;
    /** 상품별 수입 부가세 */
    public java.math.BigDecimal importVatAmt;
}
