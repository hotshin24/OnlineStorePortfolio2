package com.shop.closing;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

/** 재고 월 마감 행 만들기 (작업 72, IC-276 A). 날마다 돌고, 만들 것이 없으면 그대로 성공으로 끝난다 */
@Service
public class ClosingBatchService {

    public static final String JOB = "INV_CLOSING";

    private final BatchRunner runner;
    private final ClosingService closing;

    public ClosingBatchService(BatchRunner runner, ClosingService closing) {
        this.runner = runner;
        this.closing = closing;
    }

    @Scheduled(cron = "${shop.batch.schedule.inv-closing:0 15 0 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow prepareMonths() {
        return runner.run(JOB, ctx -> ctx.each(List.of(ctx.now().toLocalDate()), d -> "MONTHS:" + d, d -> closing.prepareMonths(d) > 0 ? Outcome.SUCCESS : Outcome.SKIPPED));
    }
}
