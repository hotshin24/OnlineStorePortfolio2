package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

/** 입고 검수 작업 1행 (SCM_RECEIPT_INSPECTION) */
public class ReceiptInspectionRow extends Audited {
    /** 입고 검수 작업 고유 식별 번호 */
    public Long receiptInspectionId;
    /** 검수 번호 */
    public String inspectionNo;
    /** 입고 작업 식별 번호 */
    public Long receiptId;
    /** 작업 상태 코드 */
    public String workStatusCd;
    /** 정정 대상 입고 검수 작업 식별 번호 */
    public Long originalReceiptInspectionId;
    /** 입고 검수 방법 코드 */
    public String receiptInspectionMethodCd;
    /** 표본 비율 (%) */
    public java.math.BigDecimal sampleRt;
    /** 표본 불량 허용 비율 (%) */
    public java.math.BigDecimal acceptableDefectRt;
    /** 전수 전환 일시 */
    public java.time.LocalDateTime switchedToFullAt;
    /** 작업 우선순위 코드 */
    public String workPriorityCd;
    /** 작업 목표 일시 */
    public java.time.LocalDateTime targetAt;
    /** 작업 담당 관리자 식별 번호 */
    public Long responsibleAdminUserId;
    /** 담당 배정 일시 */
    public java.time.LocalDateTime responsibleAssignedAt;
    /** 작업 시작 일시 */
    public java.time.LocalDateTime startedAt;
    /** 작업 완료 일시 */
    public java.time.LocalDateTime completedAt;
    /** 작업 취소 일시 */
    public java.time.LocalDateTime canceledAt;
    /** 작업 취소 사유 */
    public String cancelReasonCn;
    /** 행 버전 */
    public Long rowVer;
}
