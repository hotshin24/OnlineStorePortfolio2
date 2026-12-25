package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

/** 납품 수령 기록 1행 (SCM_DELIVERY_RECEIPT) */
public class DeliveryReceiptRow extends Audited {
    /** 납품 수령 기록 고유 식별 번호 */
    public Long deliveryReceiptId;
    /** 재고 입고 원장 식별 번호 */
    public Long stockLedgerId;
    /** 창고 입고 식별 번호 */
    public Long receiptId;
    /** 입고 예정 식별 번호 */
    public Long inboundPlanId;
    /** 발주 라인 식별 번호 */
    public Long purchaseOrderLineId;
    /** 하도급법 적용 여부 */
    public String subcontractActAppliedYn;
    /** 수령 일시 */
    public java.time.LocalDateTime receivedAt;
    /** 수령 수량 */
    public Integer receivedQty;
    /** 수령증명서 발급 일시 */
    public java.time.LocalDateTime receiptCertificateIssuedAt;
    /** 수령증명서 파일 경로 */
    public String receiptCertificateFileUrl;
    /** 수령증명서 해시 */
    public byte[] receiptCertificateFileHash;
    /** 검사 결과 코드 */
    public String inspectionResultCd;
    /** 합격 수량 */
    public Integer inspectionPassedQty;
    /** 불합격 수량 */
    public Integer inspectionFailedQty;
    /** 검사 종료 일자 */
    public java.time.LocalDate inspectionCompletedDt;
    /** 검사 결과 통지 일시 */
    public java.time.LocalDateTime inspectionNotifiedAt;
    /** 검사 결과 통지서 경로 */
    public String inspectionNoticeFileUrl;
}
