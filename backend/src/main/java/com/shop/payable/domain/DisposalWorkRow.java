package com.shop.payable.domain;

import com.shop.common.persistence.Audited;

/** 처분 작업 1행 (SCM_DISPOSAL_WORK) */
public class DisposalWorkRow extends Audited {
    /** 처분 작업 고유 식별 번호 */
    public Long disposalWorkId;
    /** 처분 번호 */
    public String disposalNo;
    /** 창고 식별 번호 */
    public Long warehouseId;
    /** 처분 종류 코드 */
    public String disposalTypeCd;
    /** 처분 상태 코드 */
    public String disposalStatusCd;
    /** 처분 사유 */
    public String disposalReasonCn;
    /** 처분 요청 관리자 식별 번호 */
    public Long requestedByAdminUserId;
    /** 처분 승인 관리자 식별 번호 */
    public Long approvedByAdminUserId;
    /** 처분 승인 일시 */
    public java.time.LocalDateTime approvedAt;
    /** 업체 반품·차감 식별 번호 */
    public Long vendorReturnId;
    /** 처분 증빙 목록 */
    public String evidenceJson;
    /** 반출 일시 */
    public java.time.LocalDateTime carriedOutAt;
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
