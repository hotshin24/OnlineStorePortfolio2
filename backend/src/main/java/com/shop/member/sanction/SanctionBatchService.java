package com.shop.member.sanction;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 기간이 지난 제재를 끝내고 회원 상태를 전체 정지에 맞춘다. 1분마다 (구현 IM-1490, 제안).
 * 기능 제한은 이 배치가 늦어도 기간이 지나면 풀리지만, 전체 정지가 끝난 회원은 이 배치가 돌아야 다시 로그인할 수 있다.
 */
@Service
public class SanctionBatchService {

    public static final String JOB = "MBR_SANCTION_EXPIRY";

    private final BatchRunner runner;
    private final SanctionService service;

    public SanctionBatchService(BatchRunner runner, SanctionService service) {
        this.runner = runner;
        this.service = service;
    }

    @Scheduled(fixedDelayString = "${shop.batch.schedule.mbr-sanction-expiry:PT1M}")
    @BatchJob(JOB)
    public BatchRunRow expire() {
        return runner.run(JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = service.membersToSync(after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "MEMBER:" + id, id -> {   // 회원 1명 = 트랜잭션 1개
                    service.sync(id);
                    return Outcome.SUCCESS;
                });
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
        });
    }
}
