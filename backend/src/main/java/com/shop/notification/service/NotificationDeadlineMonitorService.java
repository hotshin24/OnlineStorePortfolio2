package com.shop.notification.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.notification.NotificationProperties;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.mapper.NotificationMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 알림 법정 기한 감시 SYS_NOTIFICATION_DEADLINE_MONITOR (매일 09:10, 알림 NT-36 A, 배치 BT-36 A·BT-69 A, 구현 IM-534 A).
 * 광고 수신 처리 결과 통지는 의사 표시일부터 14일 안에 보내야 한다(정보통신망법 시행령 62조의2). 감시는 동의 행을 직접 본다:
 * 광고 동의 행 중 RESULT_NOTICE_SENT_AT이 비었고 의사 표시 뒤 정책값 일수(10일)가 지난 행 (탈퇴 확정 회원 제외).
 * <ul>
 *   <li>통지 요청은 있는데 끝나지 않은 것: 통지마다 1건, 키 SYS_NOTIFICATION_FINAL_FAILURE_ALERT:{발송 ID}:{관리자 ID}:DEADLINE</li>
 *   <li>통지 요청이 없는 것: 관리자마다 하루 1건에 건수, 키 SYS_NOTIFICATION_FINAL_FAILURE_ALERT:NOT_REQUESTED:{기준 일자}:{관리자 ID}</li>
 *   <li>알림 종류는 최종 실패 관리자 알림, 받는 사람은 최종 실패 알림과 같은 (SYS_NOTIFICATION, READ) 관리자 (구현 IM-232 A)</li>
 * </ul>
 * 같은 키는 알림 요청이 한 번만 만든다(발송 키 UK). 데이터는 고치지 않는다(빠진 요청을 배치가 대신 보내지 않음, BT-69 A).
 */
@Service
public class NotificationDeadlineMonitorService {

    public static final String JOB = "SYS_NOTIFICATION_DEADLINE_MONITOR";
    private static final NotificationType ALERT = NotificationType.SYS_NOTIFICATION_FINAL_FAILURE_ALERT;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final Logger log = LoggerFactory.getLogger(NotificationDeadlineMonitorService.class);

    private final BatchRunner runner;
    private final NotificationMapper mapper;
    private final NotificationService notifications;
    private final NotificationProperties props;
    private final TransactionTemplate tx;

    public NotificationDeadlineMonitorService(BatchRunner runner, NotificationMapper mapper, NotificationService notifications,
                                              NotificationProperties props, PlatformTransactionManager tm) {
        this.runner = runner;
        this.mapper = mapper;
        this.notifications = notifications;
        this.props = props;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.sys-notification-deadline-monitor:0 10 9 * * *}")
    @BatchJob(JOB)
    public BatchRunRow monitor() {
        return runner.run(JOB, this::run);
    }

    private void run(BatchContext ctx) {
        LocalDateTime now = ctx.now();
        List<Map<String, Object>> rows = mapper.findOverdueAdConsents(now.minusDays(props.adConsentResultAlertDays()));
        Map<Long, List<Long>> unfinished = new TreeMap<>();   // 발송 ID → 동의 행
        List<Long> notRequested = new ArrayList<>();
        Set<Long> notRequestedMembers = new HashSet<>();
        for (Map<String, Object> r : rows) {
            long consentId = ((Number) r.get("CONSENT_ID")).longValue();
            Object send = r.get("SEND_ID");
            if (send == null) {
                notRequested.add(consentId);
                notRequestedMembers.add(((Number) r.get("MEMBER_ID")).longValue());
            } else unfinished.computeIfAbsent(((Number) send).longValue(), k -> new ArrayList<>()).add(consentId);
        }
        rows.forEach(r -> ctx.count("overdue_consent_rows"));
        if (rows.isEmpty()) return;
        List<Long> to = notifications.activeAdminsWithPermission("SYS_NOTIFICATION", "READ");
        if (to.isEmpty()) {
            log.warn("광고 수신 처리 결과 통지 기한 감시: 받는 관리자가 없음 (행 {}건)", rows.size());
            return;
        }
        tx.executeWithoutResult(s -> {
            unfinished.forEach((sendId, ids) -> {
                Map<String, String> vars = vars("MBR_CONSENT:" + join(ids), Long.toString(sendId));
                for (long admin : to)
                    notifications.request(ALERT, Recipient.admin(admin), ALERT.name() + ":" + sendId + ":" + admin + ":DEADLINE",
                            "SYS_NOTIFICATION_SEND", sendId, vars);
            });
            if (!notRequested.isEmpty()) {
                Map<String, String> vars = vars("MBR_CONSENT 통지 요청 없음 " + notRequested.size() + "건 (회원 " + notRequestedMembers.size() + "명)", "없음");
                for (long admin : to)
                    notifications.request(ALERT, Recipient.admin(admin), ALERT.name() + ":NOT_REQUESTED:" + now.toLocalDate().format(DAY) + ":" + admin,
                            null, null, vars);
            }
        });
        Map<String, Object> note = new LinkedHashMap<>();
        note.put("unfinished_notices", unfinished.size());
        note.put("not_requested_rows", notRequested.size());
        note.put("recipients", to.size());
        ctx.note("alerts", note);
        log.warn("광고 수신 처리 결과 통지 기한 감시: 끝나지 않은 통지 {}건, 요청 없는 동의 행 {}건", unfinished.size(), notRequested.size());
    }

    private static Map<String, String> vars(String business, String sendNo) {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("알림종류", NotificationType.MBR_AD_CONSENT_RESULT.name());
        v.put("업무번호", business);
        v.put("발송번호", sendNo);
        return v;
    }

    private static String join(List<Long> ids) {
        StringJoiner j = new StringJoiner(",");
        ids.forEach(i -> j.add(Long.toString(i)));
        return j.toString();
    }
}
