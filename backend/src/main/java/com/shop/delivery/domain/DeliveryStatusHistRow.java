package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 출고 요청·출고 상태 이력 (T-1 C, DC-140 A~DC-146 A). 대상 둘 중 하나, 반영 직후 행 버전 UK */
public class DeliveryStatusHistRow extends Audited {
    public Long statusHistId;
    public Long shipmentRequestId;
    public Long shipmentId;
    public long targetRowVer;
    public String historyEventTypeCd;
    public String beforeStatusCd;
    public String afterStatusCd;
    public String statusChangeReasonCd;
    public LocalDateTime changedAt;
    public String shipmentHoldReasonCd;
    public Integer afterActiveHoldCnt;
    public Long sourceShipmentId;
    public Integer afterRequestShippedQty;
    public Integer afterRequestRemainingQty;
    public Integer afterValidWaybillCnt;
    public Integer afterDeliveredWaybillCnt;
    public Integer afterReturnedWaybillCnt;
    public Integer afterLostWaybillCnt;
}
