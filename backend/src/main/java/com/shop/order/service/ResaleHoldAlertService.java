package com.shop.order.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.order.domain.ResaleHold;
import com.shop.order.mapper.OrderMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 재판매 의심 보류 알림 ORD_RESALE_HOLD_MONITOR (앱 배치 매일 09:05, 배치 BT-79·알림 NT-69, 구현 IM-853 C).
 * 재판매 의심으로 보류 중인 주문이 있으면 주문 쓰기 권한이 있는 관리자(보류를 풀 수 있는 사람)마다 하루 1건,
 * 키 ORD_RESALE_HOLD_ALERT:{기준 일자}:{관리자 ID}. 보류를 풀거나 주문이 끝나면 다음 날부터 빠진다. 데이터는 고치지 않는다.
 */
@Service
public class ResaleHoldAlertService {

    private static final Logger log = LoggerFactory.getLogger(ResaleHoldAlertService.class);
    public static final String JOB = "ORD_RESALE_HOLD_MONITOR";
    private static final NotificationType ALERT = NotificationType.ORD_RESALE_HOLD_ALERT;
    /** 알림에 적는 주문번호 수 (오래 보류된 순) */
    private static final int SHOWN = 5;

    private final BatchRunner runner;
    private final OrderMapper mapper;
    private final NotificationService notifications;
    private final TransactionTemplate tx;

    public ResaleHoldAlertService(BatchRunner runner, OrderMapper mapper, NotificationService notifications, PlatformTransactionManager tm) {
        this.runner = runner;
        this.mapper = mapper;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.ord-resale-hold-monitor:0 5 9 * * *}")
    @BatchJob(JOB)
    public BatchRunRow monitor() {
        return runner.run(JOB, this::run);
    }

    private void run(BatchContext ctx) {
        LocalDate today = ctx.now().toLocalDate();
        List<ResaleHold> held = mapper.findResaleHolds();
        if (held.isEmpty()) return;
        long fresh = held.stream().filter(h -> h.heldAt.isAfter(ctx.now().minusDays(1))).count();
        List<Long> to = notifications.activeAdminsWithPermission("ORD_ORDER", "WRITE").stream().distinct().sorted().toList();
        Map<String, Object> note = new LinkedHashMap<>();
        note.put("held", held.size());
        note.put("new_24h", fresh);
        note.put("recipients", to.size());
        ctx.note("resale_hold", note);
        if (to.isEmpty()) {
            log.warn("재판매 의심 보류 알림: 받는 관리자가 없음 (주문 {}건)", held.size());
            return;
        }
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("기준일자", today.toString());
        vars.put("보류건수", Integer.toString(held.size()));
        vars.put("새보류건수", Long.toString(fresh));
        vars.put("주문번호요약", held.stream().limit(SHOWN).map(h -> h.orderNo).collect(Collectors.joining(", "))
                + (held.size() > SHOWN ? " 외 " + (held.size() - SHOWN) + "건" : ""));
        String day = today.format(DateTimeFormatter.BASIC_ISO_DATE);
        tx.executeWithoutResult(s -> {
            for (long admin : to) notifications.request(ALERT, Recipient.admin(admin), ALERT.name() + ":" + day + ":" + admin, null, null, vars);
        });
    }
}
