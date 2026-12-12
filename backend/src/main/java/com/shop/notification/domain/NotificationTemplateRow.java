package com.shop.notification.domain;

/** 지금 쓰는 알림 템플릿 행 (SYS_NOTIFICATION_TEMPLATE, NT-10 A): 사용 시작 ≤ 지금 < 사용 종료 */
public class NotificationTemplateRow {
    public long notificationTemplateId;
    public String notificationTypeCd;
    public String notificationChannelCd;
    public int templateVersionNo;
    public Long externalVendorId;
    public String vendorTemplateCd;
    public String titleCn;
    public String bodyCn;
}
