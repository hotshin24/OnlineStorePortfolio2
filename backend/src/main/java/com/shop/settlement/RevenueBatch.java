package com.shop.settlement;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/** 매출 인식 배치 (매일 02:30, 배치 BT-49 A). 작업 행을 시드에 넣기 전까지 꺼 둔다. 회계 확인 전이라 켜는 것도 따로 정한다 */
@Component
@ConditionalOnProperty("shop.settlement.batch-enabled")
public class RevenueBatch {

    public static final String JOB = "SCM_SETTLEMENT_REVENUE";
    /** 늦게 적은 배송 완료까지 찾는 날수. 이보다 오래된 것은 매일 검증이 찾는다 */
    private static final int LOOKBACK_DAYS = 100;

    private final BatchRunner runner;
    private final RevenueService service;

    public RevenueBatch(BatchRunner runner, RevenueService service) {
        this.runner = runner;
        this.service = service;
    }

    @Scheduled(cron = "${shop.batch.schedule.scm-settlement-revenue:0 30 2 * * *}")
    @BatchJob(JOB)
    public BatchRunRow recognize() {
        return runner.run(JOB, ctx -> {
            YearMonth first = service.openMonths();
            if (first == null) {
                ctx.count("not_started");
                return;
            }
            LocalDateTime from = ctx.now().minusDays(LOOKBACK_DAYS);
            long after = 0;
            for (List<Long> ids; !(ids = service.pendingOrders(from, first, after, ctx.pageSize())).isEmpty(); after = ids.getLast()) {
                ctx.each(ids, String::valueOf, id -> {
                    try {
                        return service.recognize(id, first, why -> ctx.note("notices", Map.of("order_id", id, "why", why))) > 0 ? Outcome.SUCCESS : Outcome.SKIPPED;
                    } catch (RevenueService.UnclearException e) {
                        ctx.note("unclear", Map.of("order_id", id, "why", e.getMessage()));
                        return Outcome.failed("UNCLEAR");
                    }
                });
            }
            ctx.note("months", Map.of("aggregated", service.aggregateOpenMonths()));
        });
    }
}
