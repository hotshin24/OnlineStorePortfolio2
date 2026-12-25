package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

/** 로트 1행 (SCM_STOCK_LOT) */
public class StockLotRow extends Audited {
    /** 로트 고유 식별 번호 */
    public Long stockLotId;
    /** 로트 번호 */
    public String stockLotNo;
    /** SKU 식별 번호 */
    public Long skuId;
    /** 로트 미상 여부 */
    public String unknownLotYn;
    /** 입고 예정 식별 번호 */
    public Long inboundPlanId;
    /** 제조연월 */
    public String manufacturedYm;
    /** 처음 입고 일시 */
    public java.time.LocalDateTime firstReceivedAt;
    /** 마지막 출고 일시 */
    public java.time.LocalDateTime lastShippedAt;
    /** 출고 중지 여부 */
    public String shipmentStopYn;
    /** 출고 중지 사유 */
    public String shipmentStopReasonCn;
    /** 출고 중지 변경 일시 */
    public java.time.LocalDateTime shipmentStopChangedAt;
    /** 한 개 실측 무게 (그램) */
    public Integer unitWeightGramVal;
    /** 포장 가로 (mm) */
    public Integer widthMmVal;
    /** 포장 세로 (mm) */
    public Integer lengthMmVal;
    /** 포장 높이 (mm) */
    public Integer heightMmVal;
    /** 실측 일시 */
    public java.time.LocalDateTime measuredAt;
    /** 행 버전 */
    public Long rowVer;
}
