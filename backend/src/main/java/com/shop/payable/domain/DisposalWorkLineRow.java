package com.shop.payable.domain;

import com.shop.common.persistence.Audited;

/** 처분 작업 줄 1행 (SCM_DISPOSAL_WORK_LINE) */
public class DisposalWorkLineRow extends Audited {
    /** 처분 작업 줄 고유 식별 번호 */
    public Long disposalWorkLineId;
    /** 처분 작업 식별 번호 */
    public Long disposalWorkId;
    /** 처분 줄 순번 */
    public Integer disposalWorkLineSn;
    /** 로트 식별 번호 */
    public Long stockLotId;
    /** 나온 로케이션 식별 번호 */
    public Long fromWarehouseLocationId;
    /** 미입고 입고 줄 식별 번호 */
    public Long receiptLineId;
    /** 처분 수량 */
    public Integer disposedQty;
    /** 처분 당시 재고 상태 코드 */
    public String disposedStockStatusCd;
    /** 불량 사유 코드 */
    public String defectReasonCd;
    /** 줄 반출 일시 */
    public java.time.LocalDateTime carriedOutAt;
    /** 반출 관리자 식별 번호 */
    public Long carriedOutByAdminUserId;
    /** 재고 원장 키 */
    public String stockLedgerKeyVal;
}
