package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

/** 입고 작업 1행 (SCM_RECEIPT) */
public class ReceiptRow extends Audited {
    /** 입고 작업 고유 식별 번호 */
    public Long receiptId;
    /** 입고 번호 */
    public String receiptNo;
    /** 창고 식별 번호 */
    public Long warehouseId;
    /** 입고 종류 코드 */
    public String receiptTypeCd;
    /** 작업 상태 코드 */
    public String workStatusCd;
    /** 도착한 택배 송장번호 */
    public String incomingWaybillNo;
    /** 정정 대상 입고 작업 식별 번호 */
    public Long originalReceiptId;
    /** 도착 예정 일자 */
    public java.time.LocalDate expectedArrivalDt;
    /** 도착 일시 */
    public java.time.LocalDateTime arrivedAt;
    /** 도착 상자 수 */
    public Integer arrivedBoxCnt;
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
