package com.shop.product.service;

import com.shop.batch.BatchAlerts;
import com.shop.batch.BatchJob;
import com.shop.batch.BatchMapper;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.product.domain.MediaUsage;
import com.shop.product.mapper.MediaUsageMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 매일 08:30 사진 사용 권리 (PC-405 A, PM-72 A): 끝난 게시물은 내림 요청으로 바꾸고, 30일 안에 끝나는 것은 한 번 알린다.
 * 매거진·룩북을 내리는 것은 1분마다 도는 PRM_DISPLAY_PUBLISH가 하고, 여기서는 끝나기 전의 알림만 보낸다.
 * 보관 기한(내린 뒤 6개월)이 지난 게시 기록도 여기서 지운다. 그 뒤에 상품 사진의 파일이 지워질 수 있다.
 */
@Service
public class MediaUsageJobs {

    public static final String JOB = "PRM_DISPLAY_USAGE_EXPIRE";
    private static final int KEEP_MONTHS = 6;   // 표시·광고 기록 (전자상거래법 시행령 6조 1항 1호)

    private final BatchRunner runner;
    private final MediaUsageMapper mapper;
    private final MediaUsageService service;
    private final BatchAlerts alerts;
    private final BatchMapper batches;
    private final TransactionTemplate tx;

    public MediaUsageJobs(BatchRunner runner, MediaUsageMapper mapper, MediaUsageService service, BatchAlerts alerts, BatchMapper batches, PlatformTransactionManager tm) {
        this.runner = runner;
        this.mapper = mapper;
        this.service = service;
        this.alerts = alerts;
        this.batches = batches;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.prm-display-usage-expire:0 30 8 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow run() {
        return runner.run(JOB, ctx -> {
            LocalDateTime now = ctx.now(), soon = now.plusDays(service.noticeDays());
            each(ctx, "TAKEDOWN:", after -> mapper.findToTakeDown(now, after, ctx.pageSize()), id -> {
                MediaUsage u = service.expire(id, now);
                return alerted(ctx, u, BatchAlerts.TAKEDOWN_NEEDED, u == null ? null : String.valueOf(id), u == null ? null : "게시 기록 " + id + ", " + u.usageChannelCd);
            });
            each(ctx, "NOTIFY:", after -> mapper.findToNotify(now, soon, after, ctx.pageSize()), id -> {
                MediaUsage u = service.markNotified(id, now, soon);
                LocalDate end = u == null ? null : u.usableUntil().toLocalDate();
                return alerted(ctx, u, BatchAlerts.USAGE_EXPIRING, id + "-" + end, "게시 기록 " + id + ", " + end + "까지");
            });
            // 매거진·룩북은 알린 때를 적는 칸이 없다. 끝나는 날이 든 발송 키가 같은 알림을 두 번 보내지 않게 한다
            for (Map<String, Object> c : mapper.findContentsToNotify(now, soon)) {
                String end = String.valueOf(c.get("UNTIL")).substring(0, 10);
                tx.executeWithoutResult(s -> alerts.send(jobId(), JOB, BatchAlerts.USAGE_EXPIRING, "CONTENT-" + c.get("ID") + "-" + end, ctx.runId(), "콘텐츠 " + c.get("NO") + ", " + end + "까지"));
            }
            LocalDateTime before = now.minusMonths(KEEP_MONTHS);
            each(ctx, "PURGE:", after -> mapper.findToPurge(before, after, ctx.pageSize()), id -> mapper.purge(id, before) > 0 ? Outcome.SUCCESS : Outcome.SKIPPED);
        });
    }

    private Outcome alerted(BatchContext ctx, MediaUsage u, String reason, String part, String detail) {
        if (u == null) return Outcome.SKIPPED;
        alerts.send(jobId(), JOB, reason, part, ctx.runId(), detail);
        return Outcome.SUCCESS;
    }

    private long jobId() {
        return batches.findJob(JOB).batchJobId;
    }

    /** 1건 = 트랜잭션 1개. 상태를 바꾼 것과 알림 요청이 함께 커밋된다 */
    private void each(BatchContext ctx, String key, Function<Long, List<Long>> page, Function<Long, Outcome> work) {
        for (long after = 0; ; ) {
            List<Long> ids = page.apply(after);
            if (ids.isEmpty()) return;
            ctx.each(ids, id -> key + id, id -> tx.execute(s -> work.apply(id)));
            after = ids.getLast();
        }
    }
}
