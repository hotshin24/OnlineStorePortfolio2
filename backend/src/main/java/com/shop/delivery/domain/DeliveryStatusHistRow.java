package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 출고 요청·출고 상태 이력 (T-1 C, DC-140 A~DC-146 A). 대상 둘 중 하나, 반영 직후 행 버전 UK */
public class DeliveryStatusHistRow extends Audited {
    public Long statusHistId;
    public Long shipmentRequestId;
    public Long shipmentId;
    public long afterTargetRowVer;
    public String historyEventTypeCd;
    public String beforeStatusCd;
    public String afterStatusCd;
    public String statusChangeReasonCd;
    public LocalDateTime changedAt;
    /** 관리자 처리·정정 사유 문구 (애플리케이션 검사로 필수) */
    public String statusChangeReasonCn;
    /** 판정의 계기가 된 운송장 (DC-143 A) */
    public Long sourceShipmentWaybillId;
    /** 원인 추적 이벤트. 있으면 위 운송장도 있다 (DC-143 A) */
    public Long sourceTrackingEventId;
    /** 정정 행: 정정 대상 이력·정정 유형 (DC-144 A, CK_DLV_STATUS_HIST_CORRECTION) */
    public Long correctedStatusHistId;
    public String statusCorrectionTypeCd;
    public String shipmentHoldReasonCd;
    public Integer afterActiveHoldCnt;
    /** 보류 해제 행이 푼 보류 적용 이력 (DC-142 A) */
    public Long releasedShipmentStatusHistId;
    public String holdReleaseReasonCd;
    public Long sourceShipmentId;
    /** 결품으로 바뀐 요청 상태: 원인 출고 요청 상품·결품 처리 키 (DC-107 A, CK_DLV_STATUS_HIST_SOURCE) */
    public Long sourceShipmentRequestItemId;
    public String outOfStockProcessKeyVal;
    public Integer afterRequestShippedQty;
    public Integer afterRequestRemainingShipQty;
    public Integer afterValidWaybillCnt;
    public Integer afterDeliveredWaybillCnt;
    public Integer afterCourierReturnedWaybillCnt;
    public Integer afterLostWaybillCnt;
}
