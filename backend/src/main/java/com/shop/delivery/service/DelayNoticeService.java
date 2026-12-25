package com.shop.delivery.service;

import com.shop.common.persistence.Audited;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.domain.ShipmentRequestRow;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationBusinessApplier;
import com.shop.notification.service.NotificationService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 배송 지연 안내 DLV_DELAYED (배송 DC-232 B, 알림 NT-68·NT-70 A, 전자상거래법 15조 3항).
 * 공급 기한 감시(매일 09:00)가 기한 당일인데 아직 다 나가지 않은 회원 주문 출고 요청마다 한 번 보내고(안내 차수 1), 관리자는 출고 요청 상세에서 다시 보낸다(차수 +1).
 * 보류 중이어도 보낸다 (구현 IM-871 A). 새 예정일은 시스템이 모르므로 적지 않고 주문번호와 출고 기한만 알린다 (IM-870 A).
 */
@Component
public class DelayNoticeService implements NotificationBusinessApplier {

    private static final NotificationType TYPE = NotificationType.DLV_DELAYED;
    private static final Set<String> OPEN = Set.of("WAITING_STOCK", "READY", "WAREHOUSE_WORKING", "PARTIALLY_SHIPPED");

    private final DeliveryMapper mapper;
    private final NotificationService notifications;
    private final TransactionTemplate tx;

    public DelayNoticeService(DeliveryMapper mapper, NotificationService notifications, PlatformTransactionManager tm) {
        this.mapper = mapper;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(tm);
    }

    /** 기한이 오늘인 요청마다 첫 안내. 이미 안내한 요청은 건너뛴다. 요청 1건 = 트랜잭션 1개. 새로 요청한 건수를 돌려준다 */
    public int noticeDueToday(LocalDate today) {
        int n = 0;
        for (long id : mapper.findDelayNoticeTargets(today))
            n += tx.execute(s -> notifications.countRequests(lockedPrefix(id)) > 0 || !sendable(id) ? 0 : send(id, 1));
        return n;
    }

    public int resend(long shipmentRequestId) {
        return resend(shipmentRequestId, null);
    }

    /**
     * 관리자가 다시 보낸다. 안내 차수를 돌려준다.
     * seenCnt: 화면에서 본 지금까지의 안내 수. 같은 요청이 두 번 오면 첫 요청이 수를 늘려 두어 거절된다 (STB-94). null이면 보지 않는다
     */
    public int resend(long shipmentRequestId, Integer seenCnt) {
        return tx.execute(s -> {
            String prefix = lockedPrefix(shipmentRequestId);
            if (!sendable(shipmentRequestId))
                throw new BusinessException(ErrorCode.DELAY_NOTICE_NOT_ALLOWED, "아직 다 나가지 않은 회원 주문의 출고 요청에만 지연 안내를 보낼 수 있습니다.");
            int sent = notifications.countRequests(prefix), seq = sent + 1;
            if (seenCnt != null && seenCnt != sent)
                throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "화면을 연 뒤 이 요청의 지연 안내가 이미 나갔습니다. 지금까지 " + sent + "번");
            send(shipmentRequestId, seq);
            return seq;
        });
    }

    /** 요청 행을 잠가 차수가 겹치지 않게 한다 */
    private String lockedPrefix(long id) {
        if (mapper.lockRequests(List.of(id)).isEmpty()) throw new BusinessException(ErrorCode.SHIPMENT_REQUEST_NOT_FOUND, "출고 요청이 없습니다. " + id);
        return TYPE.name() + ":" + id + ":";
    }

    private boolean sendable(long id) {
        ShipmentRequestRow r = mapper.findRequest(id);
        return "ORDER".equals(r.shipmentRequestReasonCd) && OPEN.contains(r.shipmentRequestStatusCd) && mapper.findNoticeOrder(id).get("MEMBER_ID") != null;
    }

    private int send(long id, int seq) {
        Map<String, Object> o = mapper.findNoticeOrder(id);
        LocalDate due = ((java.sql.Date) o.get("SHIP_DUE_DT")).toLocalDate();
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("주문번호", (String) o.get("ORDER_NO"));
        vars.put("출고기한", due.getMonthValue() + "월 " + due.getDayOfMonth() + "일");
        notifications.request(TYPE, Recipient.member(((Number) o.get("MEMBER_ID")).longValue()), TYPE.name() + ":" + id + ":" + seq,
                "DLV_SHIPMENT_REQUEST", id, vars);
        return 1;
    }

    @Override
    public boolean supports(String notificationTypeCd) {
        return TYPE.name().equals(notificationTypeCd);
    }

    @Override
    public void apply(NotificationSendRow row, LocalDateTime at) {
        mapper.markDelayNoticed(row.businessRefId, at, new Audited() {});
    }
}
