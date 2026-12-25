package com.shop.sourcing.domain;

import com.shop.common.persistence.Audited;

/** 발주 라인 1행 (SCM_PURCHASE_ORDER_LINE) */
public class PurchaseOrderLineRow extends Audited {
    /** 발주 라인 고유 식별 번호 */
    public Long purchaseOrderLineId;
    /** 발주 식별 번호 */
    public Long purchaseOrderId;
    /** 라인 번호 */
    public Integer purchaseOrderLineSn;
    /** SKU 식별 번호 */
    public Long skuId;
    /** 협력사 품목 번호 */
    public String supplierItemNo;
    /** 컬러 기준 개정 번호 */
    public Integer colorStandardVer;
    /** 발주 수량 */
    public java.math.BigDecimal orderQty;
    /** 취소 수량 */
    public java.math.BigDecimal canceledQty;
    /** 입고 수량 캐시 */
    public java.math.BigDecimal receivedQty;
    /** 단위 코드 */
    public String stockUnitCd;
    /** 단가 (거래 통화) */
    public java.math.BigDecimal unitPriceAmt;
    /** 라인 금액 (거래 통화) */
    public java.math.BigDecimal lineAmt;
    /** 예정 원화 단가 */
    public java.math.BigDecimal planUnitKrwAmt;
    /** 원단비 (거래 통화) */
    public java.math.BigDecimal fabricCostAmt;
    /** 부자재비 (거래 통화) */
    public java.math.BigDecimal trimCostAmt;
    /** 공임 (거래 통화) */
    public java.math.BigDecimal laborCostAmt;
    /** 기타 원가 (거래 통화) */
    public java.math.BigDecimal otherCostAmt;
    /** 행 버전 */
    public Long rowVer;
}
