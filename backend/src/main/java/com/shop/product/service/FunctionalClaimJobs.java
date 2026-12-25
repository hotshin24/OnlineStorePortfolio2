package com.shop.product.service;

import com.shop.batch.*;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.product.ProductPolicy;
import com.shop.product.domain.FabricRows.Claim;
import com.shop.product.mapper.FabricMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;

/** 매일 00:15 기한이 어제까지였던 성적서의 표시를 내리고, 곧 끝나는 것은 한 번 알린다 (PC-401 A). 표시 1건 = 트랜잭션 1개 */
@Service
public class FunctionalClaimJobs {

    public static final String JOB = "PRD_FUNCTIONAL_CLAIM_EXPIRE";

    private final BatchRunner runner;
    private final FabricMapper mapper;
    private final FunctionalClaimService service;
    private final ProductPolicy policy;
    private final BatchAlerts alerts;
    private final BatchMapper batches;
    private final TransactionTemplate tx;

    public FunctionalClaimJobs(BatchRunner runner, FabricMapper mapper, FunctionalClaimService service, ProductPolicy policy, BatchAlerts alerts, BatchMapper batches, PlatformTransactionManager tm) {
        this.runner = runner;
        this.mapper = mapper;
        this.service = service;
        this.policy = policy;
        this.alerts = alerts;
        this.batches = batches;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.prd-functional-claim-expire:0 15 0 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow run() {
        return runner.run(JOB, ctx -> {
            LocalDate today = ctx.now().toLocalDate();
            long job = batches.findJob(JOB).batchJobId;
            for (long after = 0; ; ) {
                List<Long> ids = mapper.findExpired(today, after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "CLAIM:" + id, id -> tx.execute(s -> {
                    if (!service.expire(id)) return Outcome.SKIPPED;
                    alerts.send(job, JOB, BatchAlerts.REPORT_EXPIRED, String.valueOf(id), ctx.runId(), "기능성 표시 " + id);
                    return Outcome.SUCCESS;
                }));
                after = ids.getLast();
            }
            // 끝나는 날이 든 발송 키가 같은 알림을 두 번 보내지 않게 한다
            for (Claim c : mapper.findExpiring(today, today.plusDays(policy.testReportExpiryNoticeDays())))
                tx.executeWithoutResult(s -> alerts.send(job, JOB, BatchAlerts.REPORT_EXPIRING, c.styleFunctionalClaimId + "-" + c.reportValidUntilDt, ctx.runId(), "기능성 표시 " + c.styleFunctionalClaimId + ", " + c.reportValidUntilDt + "까지"));
        });
    }
}
