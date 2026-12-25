package com.shop.payment.point;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * 유효기한이 지난 적립금을 소멸시킨다. 매일 00:20, 회원 1명 = 트랜잭션 1개 (보완검토_2026-12-24.md 8장).
 * 결제 매일 검증보다 먼저 돈다. 늦게 돌아도 기한이 지난 적립 건은 이미 쓸 수 없고 잔액에도 보이지 않는다.
 */
@Service
public class PointExpireBatchService {

    public static final String JOB = "PAY_POINT_EXPIRE";

    private final BatchRunner runner;
    private final PointLedgerService points;
    private final TransactionTemplate tx;

    public PointExpireBatchService(BatchRunner runner, PointLedgerService points, PlatformTransactionManager tm) {
        this.runner = runner;
        this.points = points;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.pay-point-expire:0 20 0 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow expire() {
        return runner.run(JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = points.membersToExpire(after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "MEMBER:" + id, id -> {
                    tx.executeWithoutResult(s -> points.expire(id));
                    return Outcome.SUCCESS;
                });
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
        });
    }
}
