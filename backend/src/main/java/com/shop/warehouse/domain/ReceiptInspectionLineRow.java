package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

/** 입고 검수 줄 1행 (SCM_RECEIPT_INSPECTION_LINE) */
public class ReceiptInspectionLineRow extends Audited {
    /** 입고 검수 줄 고유 식별 번호 */
    public Long receiptInspectionLineId;
    /** 입고 검수 작업 식별 번호 */
    public Long receiptInspectionId;
    /** 입고 줄 식별 번호 */
    public Long receiptLineId;
    /** 로트 식별 번호 */
    public Long stockLotId;
    /** 검수한 수량 */
    public Integer inspectedQty;
    /** 정상 수량 */
    public Integer normalQty;
    /** 불량 수량 */
    public Integer defectiveQty;
    /** 보류 수량 */
    public Integer holdQty;
    /** 열어 본 수량 */
    public Integer openedQty;
    /** 불량 사유별 수량 */
    public String defectReasonJson;
    /** 불량 사진 목록 */
    public String defectPhotoJson;
    /** 라벨 스캔 수량 */
    public Integer labelScannedQty;
    /** 라벨 스캔 실패 수량 */
    public Integer labelFailedQty;
    /** 라벨 확인 일시 */
    public java.time.LocalDateTime labelScannedAt;
    /** 취소하는 입고 검수 줄 식별 번호 */
    public Long reversedReceiptInspectionLineId;
}
