package com.shop.review.service;

import com.shop.batch.*;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.review.ReviewPolicy;
import com.shop.review.mapper.ReviewJobMapper;
import com.shop.review.mapper.ReviewRewardMapper;
import com.shop.review.mapper.ReviewJobMapper.OpenRights;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** 임시조치 기한 알림과 이관(확정표 8-5), 상품평 매일 검증. 둘 다 데이터를 고치지 않는다 */
@Service
public class ReviewMonitorService {

    public static final String TEMP_JOB = "PRM_REVIEW_TEMP_MEASURE_MONITOR", CHECK_JOB = "PRM_REVIEW_DAILY_CHECK";
    public static final List<String> RULES = List.of("PHOTO_YN", "OPEN_REPORT_CNT", "HELPFUL_CNT", "GROUP_STYLE", "SKU_STYLE", "SNAPSHOT_MISSING", "CURRENT_MODERATION",
            "PHOTO_MODERATION", "REPLY_MODERATION", "REWARD_LEDGER", "REWARD_NOT_SETTLED", "REWARD_SHORTAGE", "DELIVERY_FACT", "OBJECTION_SAME_ADMIN", "RIGHTS_NOT_NOTIFIED", "RIGHTS_OVERDUE", "PURGE_OVERDUE", "WITHDRAWN_ACTOR");
    private static final NotificationType ALERT = NotificationType.PRM_REVIEW_TEMP_MEASURE_EXPIRING;

    private final BatchRunner runner;
    private final ReviewJobMapper jobs;
    private final ReviewPolicy policy;
    private final NotificationService notifications;
    private final DailyChecks checks;
    private final TransactionTemplate tx;
    private final ReviewRewardMapper rewards;

    public ReviewMonitorService(BatchRunner runner, ReviewJobMapper jobs, ReviewPolicy policy, NotificationService notifications, DailyChecks checks, PlatformTransactionManager tm, ReviewRewardMapper rewards) {
        this.rewards = rewards;
        this.runner = runner;
        this.jobs = jobs;
        this.policy = policy;
        this.notifications = notifications;
        this.checks = checks;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.prm-review-temp-measure-monitor:0 15 9 * * *}")
    @BatchJob(TEMP_JOB)
    public BatchRunRow tempMeasures() {
        return runner.run(TEMP_JOB, this::alert);
    }

    /**
     * 기한 7일 전에 한 번, 3일 전부터 매일 승인 권한자에게, 1일 전부터와 지난 뒤에는 최고 관리자에게도. 심사할 사람이 없으면 첫날부터 최고 관리자에게.
     * 받는 사람마다 하루 한 통. 기한이 지난 것도 저절로 끝내지 않고 판단할 때까지 매일 알린다.
     */
    private void alert(BatchContext ctx) {
        LocalDate today = ctx.now().toLocalDate();
        List<Long> approvers = notifications.activeAdminsWithPermission("PRM_REVIEW", "APPROVE");
        List<Long> supers = jobs.findSuperAdmins(ctx.now());
        Map<Long, List<OpenRights>> to = new TreeMap<>();
        for (OpenRights m : jobs.findOpenRights()) {
            long left = today.until(m.tempMeasureEndAt.toLocalDate(), java.time.temporal.ChronoUnit.DAYS);
            List<Long> judges = approvers.stream().filter(a -> !a.equals(m.hiddenByAdminUserId)).toList();
            Set<Long> who = new TreeSet<>();
            if (left == policy.tempMeasureFirstAlertDays() || left <= policy.tempMeasureAlertDays() || m.hiddenAt.isAfter(ctx.now().minusDays(1))) who.addAll(judges);
            if (left <= policy.tempMeasureEscalationDays() || judges.isEmpty()) who.addAll(supers);
            who.forEach(a -> to.computeIfAbsent(a, x -> new ArrayList<>()).add(m));
            if (!m.tempMeasureEndAt.isAfter(ctx.now())) ctx.count("overdue");
        }
        String day = today.format(DateTimeFormatter.BASIC_ISO_DATE);
        tx.executeWithoutResult(s -> to.forEach((admin, list) -> notifications.request(ALERT, Recipient.admin(admin), ALERT.name() + ":" + day + ":" + admin, null, null,
                Map.of("대상건수", String.valueOf(list.size()), "가장이른종료일", list.stream().map(m -> m.tempMeasureEndAt).min(LocalDateTime::compareTo).orElseThrow().toLocalDate().toString()))));
    }

    @Scheduled(cron = "${shop.batch.schedule.prm-review-daily-check:0 30 6 * * *}", scheduler = BatchScheduling.CHECK, zone = "Asia/Seoul")
    @BatchJob(CHECK_JOB)
    public BatchRunRow dailyCheck() {
        return runner.runCheck(CHECK_JOB, ctx -> {
            verifyRewards(ctx);
            checks.run(ctx, CHECK_JOB, "상품평 매일 검증", RULES,
                rule -> jobs.countCheck(rule, ctx.now(), policy.falseReportsSince(ctx.now()), policy.falseReportLimit()),
                (rule, n) -> jobs.check(rule, ctx.now(), policy.falseReportsSince(ctx.now()), policy.falseReportLimit(), n), null);
        });
    }

    /** 적립 행을 원장과 견줘 결과만 적는다. 다른 것은 REWARD_LEDGER 규칙이 알린다 (PM-408 A) */
    private void verifyRewards(BatchContext ctx) {
        for (Long after = 0L, last; (last = rewards.lastIdOfPage(after, 500)) != null; after = last) {
            long from = after, to = last;
            tx.executeWithoutResult(s -> rewards.verify(from, to, ctx.now()));
        }
    }
}
