package com.shop.notification.service;

import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.mapper.NotificationMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 발송 이력 조회 (관리자 화면, IM-234 A). 수신처 해시·변수 원문·업체 메시지는 돌려주지 않는다 */
@Service
public class NotificationQueryService {

    private final NotificationMapper mapper;

    public NotificationQueryService(NotificationMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> byBusinessRefs(List<String> refs) {
        return mapper.findByBusinessRef(refs).stream().map(NotificationQueryService::view).toList();
    }

    @Transactional(readOnly = true)
    public NotificationSendRow find(long id) {
        return mapper.findSend(id);
    }

    private static Map<String, Object> view(NotificationSendRow r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("notificationSendId", r.notificationSendId);
        m.put("sendKey", r.sendKeyVal);
        m.put("attempt", r.sendAttemptSn);
        m.put("type", r.notificationTypeCd);
        m.put("channel", r.notificationChannelCd);
        m.put("status", r.notificationSendStatusCd);
        m.put("scheduledSendAt", r.scheduledSendAt);
        m.put("vendorAcceptedAt", r.vendorAcceptedAt);
        m.put("resultConfirmedAt", r.resultConfirmedAt);
        m.put("failureReason", r.failureReasonCd);
        m.put("retryCount", r.retryCnt);
        m.put("fallbackOf", r.fallbackOfNotificationSendId);
        m.put("businessRef", r.businessRefTypeCd + ":" + r.businessRefId);
        m.put("businessAppliedAt", r.businessAppliedAt);
        return m;
    }
}
