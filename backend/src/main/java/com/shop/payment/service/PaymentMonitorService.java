package com.shop.payment.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.common.time.BusinessCalendar;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.payment.PaymentMonitorPolicy;
import com.shop.payment.mapper.PaymentMonitorMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 결제 감시 PAY_MONITOR (앱 배치 5분마다, 결제 PYC-217 A, 7-6 B, 배치 BT-55 A, 구현 IM-330 A·IM-332 A·IM-333 A).
 * <ul>
 *   <li>밀림 4항목(결과 불명 승인·결과 불명 취소·웹훅 미처리·환불 재시도 대기)마다 정책값 시간보다 오래된 행이 기준 건수 이상이면 알림.
 *       키 PAY_MONITOR_ALERT:{감시 항목}:{5분 구간 시작 yyyyMMddHHmm}:{관리자 ID}</li>
 *   <li>그날 실패·만료 가운데 기타 사유 비율이 기준을 넘으면(그날 20건 미만이면 판단 안 함) 하루 한 번:
 *       키 PAY_MONITOR_ALERT:OTHER_FAILURE_RATE:{yyyyMMdd}:{관리자 ID} (구현 IM-333 A, 알림 설계 넘김)</li>
 *   <li>보관 기한(12개월)이 지나도 처리가 끝나지 않은 웹훅(운영 검토 필요 포함)이 1건이라도 있으면 하루 한 번 (PYC-152 A, 구현 IM-609 A):
 *       정리 작업 PAY_WEBHOOK_INBOX_PURGE는 이 행을 남기고, 알림은 여기서 보낸다. 키 PAY_MONITOR_ALERT:WEBHOOK_OVER_RETENTION:{yyyyMMdd}:{관리자 ID}</li>
 *   <li>받는 사람: 효력 있는 역할로 (PAY_PAYMENT, WRITE)를 가진 사용 중 관리자, 없으면 (SYS_BATCH, READ) 관리자 (구현 IM-332 A)</li>
 *   <li>법정 환급 기한이 다음 영업일 안이거나 이미 지난, 끝나지 않은 환불 요청이 있으면 09시부터 하루 한 번 (결제 PYC-144 A, 구현 IM-893 A):
 *       관리자마다 1건으로 묶고, 끝날 때까지 날마다 다시 알린다. 키 PAY_MONITOR_ALERT:REFUND_DUE:{yyyyMMdd}:{관리자 ID}</li>
 * </ul>
 * 결과를 오래 모르는 결제·취소 (대기-59 A): 24시간이 지나면 결제 담당, 48시간이 지나면 최고 관리자에게도 날마다 09시 뒤 1건.
 * 결과는 PG 조회로만 정해지고 여기서는 알리기만 한다. 키 PAY_MONITOR_ALERT:UNKNOWN_OVER_1D 또는 UNKNOWN_OVER_2D:{yyyyMMdd}:{관리자 ID}.
 * 같은 키는 알림 요청이 한 번만 만든다(발송 키 UK). 데이터는 세기만 하고 고치지 않는다.
 */
@Service
public class PaymentMonitorService {

    public static final String JOB = "PAY_MONITOR";
    public static final List<String> BACKLOG_ITEMS = List.of("UNKNOWN_APPROVAL", "UNKNOWN_CANCEL", "WEBHOOK_BACKLOG", "REFUND_RETRY_BACKLOG");
    public static final String OLD_WEBHOOK_ITEM = "WEBHOOK_OVER_RETENTION";
    public static final String REFUND_DUE_ITEM = "REFUND_DUE";
    /** 환불 기한 알림을 보내는 시각 (이 시각 뒤 첫 감시) */
    static final int REFUND_DUE_HOUR = 9;
    public static final String UNKNOWN_1D = "UNKNOWN_OVER_1D", UNKNOWN_2D = "UNKNOWN_OVER_2D";
    public static final String RATE_ITEM = "OTHER_FAILURE_RATE";
    static final Map<String, String> LABEL = Map.of("UNKNOWN_APPROVAL", "결과 불명 승인", "UNKNOWN_CANCEL", "결과 불명 취소",
            "WEBHOOK_BACKLOG", "웹훅 미처리", "REFUND_RETRY_BACKLOG", "환불 재시도 대기", RATE_ITEM, "기타 실패 비율", OLD_WEBHOOK_ITEM, "보관 기한 지난 미처리 웹훅",
            REFUND_DUE_ITEM, "환불 기한 임박·지남", UNKNOWN_1D, "하루 넘게 결과를 모르는 결제·취소", UNKNOWN_2D, "이틀 넘게 결과를 모르는 결제·취소");
    private static final DateTimeFormatter MIN = DateTimeFormatter.ofPattern("yyyyMMddHHmm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter SHOW = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Logger log = LoggerFactory.getLogger(PaymentMonitorService.class);

    private final BatchRunner runner;
    private final PaymentMonitorMapper mapper;
    private final NotificationService notifications;
    private final PaymentMonitorPolicy props;
    private final TransactionTemplate tx;
    private final BusinessCalendar calendar;

    public PaymentMonitorService(BatchRunner runner, PaymentMonitorMapper mapper, NotificationService notifications,
                                 PaymentMonitorPolicy props, PlatformTransactionManager tm, BusinessCalendar calendar) {
        this.calendar = calendar;
        this.runner = runner;
        this.mapper = mapper;
        this.notifications = notifications;
        this.props = props;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(fixedDelayString = "${shop.batch.schedule.pay-monitor:PT5M}", initialDelayString = "PT50S")
    @BatchJob(JOB)
    public BatchRunRow monitor() {
        return runner.run(JOB, this::run);
    }

    private void run(BatchContext ctx) {
        LocalDateTime now = ctx.now();
        LocalDateTime bucket = now.withSecond(0).withNano(0).withMinute(now.getMinute() / 5 * 5);
        LocalDateTime before = now.minus(props.backlogAge());
        for (String item : BACKLOG_ITEMS) {
            long n = mapper.countBacklog(item, before);
            ctx.count("backlog_" + item.toLowerCase());
            if (n >= props.backlogCount()) {
                int sent = alert(item, bucket.format(MIN), n, props.backlogCount() + "건, " + props.backlogAge().toMinutes() + "분 넘은 행", now);
                note(ctx, item, n, sent);
            }
        }
        // 보관 기한이 지난 미처리 웹훅 (하루 한 번, IM-609 A). 정리 작업과 같은 경계: 수신 일시 < 오늘 0시 − 보관 개월
        long old = mapper.countBacklog(OLD_WEBHOOK_ITEM, now.toLocalDate().minusMonths(props.webhookRetentionMonths()).atStartOfDay());
        if (old > 0) note(ctx, OLD_WEBHOOK_ITEM, old, alert(OLD_WEBHOOK_ITEM, now.toLocalDate().format(DAY), old, "1건, 수신 뒤 " + props.webhookRetentionMonths() + "개월 넘은 행", now));
        if (now.getHour() >= REFUND_DUE_HOUR) {
            refundDue(ctx, now);
            unknownTooLong(ctx, UNKNOWN_1D, 1, recipients(), now);
            unknownTooLong(ctx, UNKNOWN_2D, 2, notifications.activeAdminsWithRole("SUPER_ADMIN"), now);
        }
        // 그날 기타 실패 비율 (하루 한 번, IM-333 A)
        LocalDateTime dayStart = now.toLocalDate().atStartOfDay();
        Map<String, Object> f = mapper.failureCounts(dayStart, now);
        long total = ((Number) f.get("TOTAL")).longValue();
        long other = ((Number) f.get("OTHER_CNT")).longValue();
        if (total >= props.otherFailureMinCount() && other * 100 > (long) props.otherFailureRatePct() * total) {
            BigDecimal pct = BigDecimal.valueOf(other * 100).divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP);
            int sent = alert(RATE_ITEM, now.toLocalDate().format(DAY), other, props.otherFailureRatePct() + "%, 오늘 " + pct + "% = " + other + "/" + total, now);
            note(ctx, RATE_ITEM, other, sent);
        }
    }

    private void unknownTooLong(BatchContext ctx, String item, int days, List<Long> to, LocalDateTime now) {
        Map<String, Object> c = mapper.unknownCounts(now.minusDays(days));
        long pays = ((Number) c.get("PAYMENTS")).longValue(), cancels = ((Number) c.get("CANCELS")).longValue();
        if (pays + cancels == 0) return;
        note(ctx, item, pays + cancels, alert(item, now.toLocalDate().format(DAY), pays + cancels, "결제 " + pays + "건, 취소 " + cancels + "건. 예외 처리함에서 PG에 다시 조회", now, to));
    }

    /** 기한 전 영업일부터: 기한 ≤ 오늘 다음 영업일 (IM-893 A) */
    private void refundDue(BatchContext ctx, LocalDateTime now) {
        LocalDate today = now.toLocalDate(), next = calendar.plusBusinessDays(today, 1);
        Map<String, Object> d = mapper.refundDueCounts(today, next);
        long over = ((Number) d.get("OVERDUE")).longValue(), due = ((Number) d.get("TODAY")).longValue(), soon = ((Number) d.get("SOON")).longValue();
        long total = over + due + soon;
        if (total == 0) return;
        note(ctx, REFUND_DUE_ITEM, total, alert(REFUND_DUE_ITEM, today.format(DAY), total, "기한 지남 " + over + "건, 오늘 " + due + "건, 다음 영업일까지 " + soon + "건", now));
    }

    private void note(BatchContext ctx, String item, long n, int sent) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("item", item);
        m.put("count", n);
        m.put("recipients", sent);
        ctx.note("alerts", m);
    }

    /** 받는 사람마다 알림 1건 (같은 키면 다시 만들지 않음). 받는 사람 수를 돌려줌 */
    private int alert(String item, String part, long count, String basis, LocalDateTime now) {
        return alert(item, part, count, basis, now, recipients());
    }

    private int alert(String item, String part, long count, String basis, LocalDateTime now, List<Long> to) {
        if (to.isEmpty()) {
            log.warn("결제 감시 알림 받는 사람 없음: {} {}", item, basis);
            return 0;
        }
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("감시항목", LABEL.get(item));
        vars.put("건수", Long.toString(count));
        vars.put("기준", basis);
        vars.put("확인시각", now.format(SHOW));
        tx.executeWithoutResult(s -> {
            for (long admin : to)
                notifications.request(NotificationType.PAY_MONITOR_ALERT, Recipient.admin(admin),
                        NotificationType.PAY_MONITOR_ALERT.name() + ":" + item + ":" + part + ":" + admin, null, null, vars);
        });
        return to.size();
    }

    List<Long> recipients() {
        List<Long> to = notifications.activeAdminsWithPermission("PAY_PAYMENT", "WRITE");
        return to.isEmpty() ? notifications.activeAdminsWithPermission("SYS_BATCH", "READ") : to;
    }
}
