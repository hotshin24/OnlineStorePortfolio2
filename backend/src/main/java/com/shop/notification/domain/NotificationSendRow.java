package com.shop.notification.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 알림 발송 SYS_NOTIFICATION_SEND 한 행 = 한 채널 한 번 시도 (NT-1 A). 이 행이 대기열이고 이력이다 (NT-2 A) */
public class NotificationSendRow extends Audited {
    public Long notificationSendId;
    public String sendKeyVal;
    public int sendAttemptSn;
    public String notificationTypeCd;
    public String notificationChannelCd;
    public long notificationTemplateId;
    public String notificationSendStatusCd;
    public LocalDateTime statusChangedAt;
    public LocalDateTime scheduledSendAt;
    public LocalDateTime vendorAcceptedAt;
    public LocalDateTime resultConfirmedAt;
    public String suppressReasonCd;
    public String failureReasonCd;
    public String recipientTypeCd;
    public Long memberId;
    public Long orderId;
    public Long adminUserId;
    public byte[] recipientHash;
    public Integer recipientHashKeyVer;
    public String advertisingYn = "N";
    public String templateVariableJson;
    public byte[] contentHash;
    public Long fallbackOfNotificationSendId;
    public String vendorAutoFallbackYn = "N";
    public Long externalVendorId;
    public String vendorRequestNo;
    public String vendorResultCodeRawVal;
    public String vendorResultMessageCn;
    public int sendPrioritySn;
    public LocalDateTime lockExpiresAt;
    public String lockOwnerInstanceNm;
    public int retryCnt;
    public String businessRefTypeCd;
    public Long businessRefId;
    public String businessApplyRequiredYn = "N";
    public LocalDateTime businessAppliedAt;
    public LocalDateTime retainUntilAt;
    /** updateState의 이전 상태 조건 (행 칸 아님) */
    public String previousStatusCd;

    public NotificationType type() {
        return NotificationType.valueOf(notificationTypeCd);
    }

    public long recipientId() {
        return switch (recipientTypeCd) {
            case "MEMBER" -> memberId;
            case "ADMIN" -> adminUserId;
            default -> orderId;
        };
    }
}
