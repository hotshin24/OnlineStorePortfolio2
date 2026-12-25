package com.shop.landedcost.domain;

import com.shop.common.persistence.Audited;

/** 입고 원가 1행 (SCM_RECEIPT_COST) */
public class ReceiptCostRow extends Audited {
    /** 입고 원가 고유 식별 번호 */
    public Long receiptCostId;
    /** 입고 예정 식별 번호 */
    public Long inboundPlanId;
    /** 창고 입고 줄 식별 번호 */
    public Long receiptLineId;
    /** 환율을 읽은 선적 상품. FOB·CIF만 */
    public Long cargoShipmentItemId;
    /** 발주 라인 식별 번호 */
    public Long purchaseOrderLineId;
    /** 원가 상태 코드 */
    public String costStatusCd;
    /** 입고 수량 */
    public java.math.BigDecimal receiptQty;
    /** 통화 코드 */
    public String currencyCd;
    /** 상품 대가 (거래 통화) */
    public java.math.BigDecimal goodsForeignAmt;
    /** 상품 대가 (원화) */
    /** 통화 1단위당 원화. 원화면 null */
    public java.math.BigDecimal goodsExchangeRateVal;
    public java.time.LocalDate goodsRateBaseDt;
    public java.math.BigDecimal goodsKrwAmt;
    /** 사급 자재 사용 원가 */
    public java.math.BigDecimal providedMaterialCostAmt;
    /** 부대비 배분 합계 */
    public String landedCostJson;
    public java.math.BigDecimal landedCostAmt;
    /** 확정 원가 합계 */
    public java.math.BigDecimal totalCostAmt;
    /** 확정 원화 단가 */
    public java.math.BigDecimal confirmedUnitCostAmt;
    /** 확정 일시 */
    public java.time.LocalDateTime confirmedAt;
}
