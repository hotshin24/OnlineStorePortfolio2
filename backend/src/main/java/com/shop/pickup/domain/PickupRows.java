package com.shop.pickup.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 회수 표의 행 (배송 DC-244 A~DC-263 A, 이름은 NS-117). 갱신은 모두 행 버전 조건이다 */
public final class PickupRows {

    private PickupRows() {}

    /** 회수 요청. 주소는 지금 회수지이고, 택배사에 보낸 주소는 접수 행에 남는다 (20-1) */
    public static class Request extends Audited {
        public Long pickupRequestId;
        public String pickupReasonCd;
        public String pickupRequestKeyVal;
        public long orderId;
        public long claimId;
        public String pickupRequestStatusCd;
        public LocalDateTime requestedAt;
        public LocalDateTime statusChangedAt;
        public LocalDate internalPickupTargetDt;
        public LocalDateTime firstBoxArrivedAt;
        public LocalDateTime lastBoxArrivedAt;
        public long warehouseId;
        public LocalDate desiredPickupDt;
        public String senderNm;
        public byte[] senderMobilePhoneNumberEnc;
        public String postalCodeVal;
        public String legalDongCd;
        public String roadAddr;
        public String lotNumberAddr;
        public byte[] detailAddressEnc;
        public String pickupPlaceCd;
        public byte[] pickupRequestEnc;
        public int pickupRetryCnt;
        public String lastPickupFailureReasonCd;
        public Long currentPickupId;
        public String pickupRequestCancelReasonCd;
        public String pickupManualCheckReasonCd;
        public LocalDateTime manualCheckFlaggedAt;
        public LocalDateTime manualCheckResolvedAt;
        public long rowVer;
        public String piiRetentionReasonCd;
        public LocalDate piiRetentionBaseDt;
        public LocalDate piiRetentionEndDt;
        /** 잠금 조회 때만 채움 */
        public String claimStatusCd;
        public String requestGroupNo;
        /** 상태 말고 다른 값도 바뀌어 써야 함 (DB 칸 아님) */
        public transient boolean dirty;
    }

    public static class Item extends Audited {
        public Long pickupRequestItemId;
        public long pickupRequestId;
        public long claimItemId;
        public Long skuId;
        public Long freebieItemId;
        public String pickupRequestItemStatusCd;
        public LocalDateTime statusChangedAt;
        public int requestQty;
        public int canceledQty;
        public int bookedQty;
        public int pickedUpQty;
        public int arrivedQty;
        public int notArrivedQty;
        public int excessArrivedQty;
        public int courierLostQty;
        public int courierDamagedQty;
        public LocalDateTime firstArrivedAt;
        public LocalDateTime lastArrivedAt;
        public LocalDateTime lastCanceledAt;
        public String lastCancelReasonCd;
        public String excessHandlingCd;
        public LocalDateTime excessHandledAt;
        public Long excessHandledByAdminUserId;
        public long rowVer;
        /** 잠금 조회 때만 채움: 클레임 검수를 저장했으면 센 수량을 고치지 못한다 */
        public LocalDateTime inspectedAt;
        /** 취소 수량이나 초과 처리를 바꿔 써야 함 (DB 칸 아님) */
        public transient boolean dirty;
    }

    public static class Pickup extends Audited {
        public Long pickupId;
        public String pickupBookingKeyVal;
        public String courierBookingNo;
        public String pickupStatusCd;
        public LocalDateTime statusChangedAt;
        public LocalDateTime pickupBookedAt;
        public LocalDate scheduledVisitDt;
        public LocalDateTime deliveredAt;
        public String pickupFailureReasonCd;
        public String pickupCancelReasonCd;
        public String senderNm;
        public byte[] senderMobilePhoneNumberEnc;
        public String postalCodeVal;
        public String roadAddr;
        public String lotNumberAddr;
        public byte[] detailAddressEnc;
        public String pickupPlaceCd;
        public byte[] pickupRequestEnc;
        public String remoteAreaCd;
        public Long remoteAreaPostcodeId;
        public long warehouseId;
        public long rowVer;
        public String piiRetentionReasonCd;
        public LocalDate piiRetentionBaseDt;
        public LocalDate piiRetentionEndDt;
    }

    public static class Waybill extends Audited {
        public Long pickupWaybillId;
        public long pickupId;
        public String trackingNo;
        public long externalVendorId;
        public String courierCustomerCd;
        public String pickupWaybillStatusCd;
        public LocalDateTime statusEventOccurredAt;
        public LocalDateTime waybillIssuedAt;
        public LocalDateTime pickedUpAt;
        public LocalDate expectedDeliveryDt;
        public LocalDateTime deliveredAt;
        public String deliveryEvidenceCourierEventRawVal;
        public String manualDeliveryBasisCn;
        public LocalDateTime manualDeliveryInputAt;
        public Long manualDeliveryInputByAdminUserId;
        public String boxSizeCd;
        public Integer weightGramVal;
        public Long declaredValueAmt;
        public Long courierRateId;
        public Long baseFreightAmt;
        public Long surchargeFreightAmt;
        public String freightBearerCd;
        public String pickupWaybillManualCheckReasonCd;
        public LocalDateTime manualCheckFlaggedAt;
        public LocalDateTime manualCheckResolvedAt;
        public long rowVer;
    }

    /** 운송장 상품: 한 박스의 한 상품 */
    public static class Line extends Audited {
        public long pickupWaybillId;
        public long pickupRequestItemId;
        public int bookedQty;
        public Integer countedQty;
        public String countMethodCd;
        public LocalDateTime countedAt;
        public Long countedByAdminUserId;
        public int courierLostQty;
        public int notPackedQty;
        public int otherBoxQty;
        public int courierDamagedQty;
        public LocalDateTime differenceResolvedAt;
        public Long differenceResolvedByAdminUserId;
        public Long lossPickupWaybillAccidentId;
        public Long damagePickupWaybillAccidentId;
        public Integer previousCountedQty;
        public LocalDateTime countCorrectedAt;
        public Long countCorrectedByAdminUserId;
        public String countCorrectionReasonCn;
        public long rowVer;

        public int shortageQty() {
            return countedQty == null ? 0 : Math.max(0, bookedQty - countedQty);
        }
    }

    public static class Hist extends Audited {
        public Long pickupStatusHistId;
        public Long pickupRequestId;
        public Long pickupId;
        public long targetRowVer;
        public String historyEventTypeCd;
        public String beforeStatusCd;
        public String afterStatusCd;
        public String pickupStatusChangeReasonCd;
        public String changeReasonCn;
        public LocalDateTime changedAt;
        public String changedItemsJson;
        public Integer validWaybillCnt;
        public Integer arrivedWaybillCnt;
        public Integer lostWaybillCnt;
        public Integer failedWaybillCnt;
        public Long sourcePickupId;
        public Long sourcePickupRequestItemId;
        public Long sourcePickupWaybillId;
        public Long sourcePickupTrackingEventId;
    }

    public static class Event extends Audited {
        public Long pickupTrackingEventId;
        public long pickupWaybillId;
        public String eventDedupKeyVal;
        public String eventSourceCd;
        public String courierEventCd;
        public String courierEventNm;
        public String pickupWaybillStatusCd;
        public LocalDateTime eventOccurredAt;
        public LocalDateTime receivedAt;
        public String locationNm;
        public String courierLocationCd;
        public String statusDecisionCd;
        public LocalDateTime statusDecidedAt;
        public String previousPickupWaybillStatusCd;
        public LocalDateTime invalidatedAt;
        public String courierFailureReasonCd;
        public String pickupFailureReasonCd;
        public LocalDate revisitScheduledDt;
        public String courierIngestChannelCd;
        public String courierEventIdVal;
        public Long courierEventSequenceNo;
        public Long sourceInterfaceLogId;
        public LocalDateTime sourceInterfaceRequestedAt;
    }

    /** 택배사 연동 요약 로그 (DC-264 A). 개인정보와 원문은 넣지 않는다 */
    public static class CourierLog extends Audited {
        public Long courierInterfaceLogId;
        public Long batchRunId;
        public LocalDateTime requestedAt;
        public long externalVendorId;
        public String courierApiTypeCd;
        public String requestKeyVal;
        public String apiCallResultCd;
        public String courierResultCd;
        public LocalDateTime respondedAt;
        public Long elapsedMillisecondCnt;
        public Integer receivedEventCnt;
        public Integer storedEventCnt;
        public Integer duplicateEventCnt;
        public Integer rejectedEventCnt;
        public Long pickupRequestId;
        public Long pickupId;
        public Long pickupWaybillId;
        public String trackingNo;
    }

    /** 회수 요청을 만들 때 읽는 클레임과 주문의 값 */
    public static class Source {
        public LocalDateTime approvedAt;
        public long claimId;
        public long orderId;
        public String claimTypeCd;
        public String claimStatusCd;
        public String senderNm;
        public byte[] senderMobilePhoneNumberEnc;
        public String postalCodeVal;
        public String legalDongCd;
        public String roadAddr;
        public String lotNumberAddr;
        public byte[] detailAddressEnc;
        public String pickupPlaceCd;
        public String piiRetentionReasonCd;
        public LocalDate piiRetentionBaseDt;
        public LocalDate piiRetentionEndDt;
        public LocalDateTime piiPurgedAt;
    }

    /** 회수할 클레임 상품과 그 상품을 보낸 창고 */
    public static class SourceItem {
        public long claimItemId;
        public Long skuId;
        public Long freebieItemId;
        public int openQty;
        public Long warehouseId;
    }

    /** 도서산간 기준표에서 지금 쓸 수 있는 행 */
    public static class Area {
        public long remoteAreaPostcodeId;
        public String remoteAreaCd;
        public String pickupAvailableYn;
        public Integer pickupAdditionalDayCnt;
    }

    /** 클레임의 회수 방법: 택배 회수 COURIER_PICKUP, 고객 직접 발송 CUSTOMER_SEND */
    public static class ClaimMethod extends Audited {
        public long claimId;
        public String pickupMethodCd;
        /** 회수 기한. 고객이 직접 보내면 NULL (CL-216 A) */
        public LocalDateTime pickupDueAt;
    }
}
