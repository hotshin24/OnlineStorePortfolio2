package com.shop.display.service;

import com.shop.batch.BatchAlerts;
import com.shop.batch.BatchJob;
import com.shop.batch.BatchMapper;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchScheduling;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.batch.DailyChecks;
import com.shop.display.domain.DisplayRows.Kind;
import com.shop.display.mapper.DisplayMapper;
import com.shop.display.mapper.HomeMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/** 기획전과 공지의 배치 3개: 때가 된 공개와 종료, 보관 정리, 매일 검증 */
@Service
public class DisplayJobs {

    public static final String PUBLISH = "PRM_DISPLAY_PUBLISH", PURGE = "PRM_DISPLAY_PURGE", CHECK = "PRM_DISPLAY_DAILY_CHECK";
    static final List<String> RULES = List.of("EXHIBITION_VERSION", "NOTICE_VERSION", "CONTENT_VERSION", "PIN_OVERLAP", "DISCOUNT_OVERSTATED", "HOME_CHANGED_AFTER_APPROVAL", "MENU_BROKEN");

    private final com.shop.display.audience.AudienceMapper audience;
    private final BatchRunner runner;
    private final DisplayMapper mapper;
    private final DisplayFlowService flow;
    private final ExhibitionService exhibitions;
    private final NoticeService notices;
    private final ContentService contents;
    private final HomePageService homes;
    private final HomeMapper homeRows;
    private final DailyChecks checks;
    private final BatchAlerts alerts;
    private final BatchMapper batches;
    private final TransactionTemplate tx;

    public DisplayJobs(BatchRunner runner, DisplayMapper mapper, DisplayFlowService flow, ExhibitionService exhibitions, NoticeService notices, ContentService contents, HomePageService homes, HomeMapper homeRows, DailyChecks checks, BatchAlerts alerts, BatchMapper batches, PlatformTransactionManager tm, com.shop.display.audience.AudienceMapper audience) {
        this.audience = audience;
        this.runner = runner;
        this.mapper = mapper;
        this.flow = flow;
        this.exhibitions = exhibitions;
        this.notices = notices;
        this.contents = contents;
        this.homes = homes;
        this.homeRows = homeRows;
        this.checks = checks;
        this.alerts = alerts;
        this.batches = batches;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.prm-display-publish:20 * * * * *}")
    @BatchJob(PUBLISH)
    public BatchRunRow publish() {
        return runner.run(PUBLISH, ctx -> {
            for (Kind k : Kind.VERSIONED) {
                each(ctx, "OPEN:" + k + ":", after -> mapper.findDue(k, "SCHEDULED", k.startColumn, ctx.now(), after, ctx.pageSize()),
                        id -> k == Kind.NOTICE ? done(flow.open(k, id, () -> notices.content(id), ctx.now())) : opened(ctx, k, id));
                each(ctx, "END:" + k + ":", after -> mapper.findDue(k, "PUBLISHED", k.endColumn, ctx.now(), after, ctx.pageSize()), id -> ended(ctx, k, id));
                each(ctx, "EXPIRED:" + k + ":", after -> mapper.findExpiredOpen(k, ctx.now(), after, ctx.pageSize()), id -> ended(ctx, k, id));
            }
            each(ctx, "OPEN:PAGE:", after -> homeRows.findToOpen(ctx.now(), after, ctx.pageSize()), id -> done(homes.open(id, ctx.now())));
            each(ctx, "END:PAGE:", after -> homeRows.findToEnd(ctx.now(), after, ctx.pageSize()), id -> done(homes.end(id, ctx.now())));
        });
    }

    /** 게시 버전은 끝난 뒤 6개월, 그다음 버전이 모두 없어진 끝난 기획전과 공지. 올린 이미지 파일은 지우지 않는다(다른 버전이 쓸 수 있음) */
    @Scheduled(cron = "${shop.batch.schedule.prm-display-purge:0 50 4 * * *}")
    @BatchJob(PURGE)
    public BatchRunRow purge() {
        return runner.run(PURGE, ctx -> {
            int n;
            do {
                n = Objects.requireNonNull(tx.execute(s -> mapper.purgeVersions(ctx.now(), 500)));
                for (int i = 0; i < n; i++) ctx.count("versions");
            } while (n == 500);
            LocalDateTime before = ctx.now().minusMonths(6);
            for (Kind k : Kind.VERSIONED)
                each(ctx, "PURGE:" + k + ":", after -> mapper.findPurgeTargets(k, before, after, ctx.pageSize()), id -> {
                    if (k != Kind.NOTICE) mapper.retireNo(k, id);
                    if (k == Kind.EXHIBITION) {
                        mapper.deleteItems(id);
                        mapper.deleteSections(id);
                        audience.deleteTargets(id);
                    }
                    if (k == Kind.CONTENT) mapper.deleteContentProducts(id);
                    mapper.deleteHistory(k.table, id);
                    return done(mapper.delete(k, id) > 0);
                });
            each(ctx, "PURGE:PAGE:", after -> homeRows.findToPurge(before, after, ctx.pageSize()), id -> done(homes.purge(id)));
        });
    }

    @Scheduled(cron = "${shop.batch.schedule.prm-display-daily-check:0 20 6 * * *}", scheduler = BatchScheduling.CHECK, zone = "Asia/Seoul")
    @BatchJob(CHECK)
    public BatchRunRow dailyCheck() {
        return runner.runCheck(CHECK, ctx -> checks.run(ctx, CHECK, "전시 매일 검증", RULES, rule -> "DISCOUNT_OVERSTATED".equals(rule) ? overstated().size() : mapper.countCheck(rule),
                (rule, n) -> "DISCOUNT_OVERSTATED".equals(rule) ? overstated().stream().limit(n).toList() : mapper.check(rule, n), null));
    }

    /** 공개 중인데 할인율 문구가 지금의 최대 할인율보다 큰 기획전의 번호. 품절이나 할인 종료로 달라진다 (PM-95 A) */
    public List<String> overstated() {
        return mapper.findOpenAll(Kind.EXHIBITION, flow.now()).stream().map(v -> exhibitions.overstated(v)).filter(Objects::nonNull).toList();
    }

    /** 할인율 문구가 거짓이 된 기획전, 사진 사용 기한이 지난 콘텐츠는 공개하지 않고 배치 담당자에게 알린다 */
    private Outcome opened(BatchContext ctx, Kind k, long id) {
        String refused = k == Kind.EXHIBITION ? exhibitions.open(id, ctx.now()) : contents.open(id, ctx.now());
        if (refused == null) return Outcome.SUCCESS;
        alerts.send(batches.findJob(PUBLISH).batchJobId, PUBLISH, BatchAlerts.OPENING_REFUSED, k.keyPrefix + id + "-" + ctx.runId(), ctx.runId(), refused);
        return Outcome.SKIPPED;
    }

    private Outcome ended(BatchContext ctx, Kind k, long id) {
        if (k != Kind.CONTENT) return done(flow.end(k, id, ctx.now()));
        String expired = contents.end(id, ctx.now());
        if (expired == null) return Outcome.SKIPPED;
        if (!expired.isEmpty()) alerts.send(batches.findJob(PUBLISH).batchJobId, PUBLISH, BatchAlerts.USAGE_EXPIRED, k.keyPrefix + id + "-" + ctx.runId(), ctx.runId(), expired);
        return Outcome.SUCCESS;
    }

    private static Outcome done(boolean changed) {
        return changed ? Outcome.SUCCESS : Outcome.SKIPPED;
    }

    private void each(BatchContext ctx, String key, Function<Long, List<Long>> page, Function<Long, Outcome> work) {
        long after = 0;
        while (true) {
            List<Long> ids = page.apply(after);
            if (ids.isEmpty()) return;
            ctx.each(ids, id -> key + id, id -> tx.execute(s -> work.apply(id)));
            after = ids.getLast();
        }
    }
}
