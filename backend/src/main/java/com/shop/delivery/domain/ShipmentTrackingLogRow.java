package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 출고 추적의 택배사 연동 요약 로그 한 줄 (DLV_COURIER_INTERFACE_LOG). 이름·주소·예외 글은 남기지 않는다 */
public class ShipmentTrackingLogRow extends Audited {
    public Long courierInterfaceLogId;
    public LocalDateTime requestedAt;
    public long externalVendorId;
    public String courierApiTypeCd;
    public String apiCallResultCd;
    public LocalDateTime respondedAt;
    public Long elapsedMillisecondCnt;
    public Integer receivedEventCnt;
    public Integer storedEventCnt;
    public Integer duplicateEventCnt;
    public Integer rejectedEventCnt;
    public long shipmentWaybillId;
    public String trackingNo;
}
