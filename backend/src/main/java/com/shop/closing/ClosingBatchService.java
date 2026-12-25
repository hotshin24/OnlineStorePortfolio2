package com.shop.closing;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.batch.DailyChecks;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

/** 재고 월 마감 행 만들기와, 마감한 뒤 원장이 달라진 달 찾기 (작업 72, IC-276 A, IC-253 A). 날마다 돌고, 만들 것이 없으면 그대로 성공으로 끝난다 */
@Service
public class ClosingBatchService {

    public static final String JOB = "INV_CLOSING";

    private final BatchRunner runner;
    private final ClosingService closing;
    private final DailyChecks checks;

    public ClosingBatchService(BatchRunner runner, ClosingService closing, DailyChecks checks) {
        this.runner = runner;
        this.closing = closing;
        this.checks = checks;
    }

    @Scheduled(cron = "${shop.batch.schedule.inv-closing:0 15 0 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow prepareMonths() {
        return runner.runCheck(JOB, ctx -> {
            ctx.each(List.of(ctx.now().toLocalDate()), d -> "MONTHS:" + d, d -> closing.prepareMonths(d) > 0 ? Outcome.SUCCESS : Outcome.SKIPPED);
            closing.recalculatePending();
            checks.run(ctx, JOB, "재고 월 마감 검증", List.of("CLOSED_MONTH_CHANGED"), r -> closing.changedAfterClosing().size(), (r, max) -> closing.changedAfterClosing().stream().limit(max).toList(), null);
        });
    }
}
