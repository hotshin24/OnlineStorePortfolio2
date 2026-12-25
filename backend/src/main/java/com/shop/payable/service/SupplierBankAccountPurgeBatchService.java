package com.shop.payable.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 보관 기한이 지난 협력사 지급 계좌의 번호, 예금주, 연락처와 사람이 적은 글을 파기한다. 매일 04:15.
 * 계좌 하나가 트랜잭션 하나이고, 그사이 나갈 지급이 생긴 계좌는 건너뛴다. 실패한 계좌는 다음 날 다시 한다 (확정_협력사지급계좌.md)
 */
@Service
public class SupplierBankAccountPurgeBatchService {

    public static final String JOB = "SCM_SOURCING_RETENTION_PURGE";
    static final int MAX_PER_RUN = 5_000;

    private final BatchRunner runner;
    private final SupplierBankAccountService accounts;

    public SupplierBankAccountPurgeBatchService(BatchRunner runner, SupplierBankAccountService accounts) {
        this.runner = runner;
        this.accounts = accounts;
    }

    @Scheduled(cron = "${shop.batch.schedule.scm-sourcing-retention-purge:0 15 4 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow purge() {
        return runner.run(JOB, ctx -> ctx.each(accounts.purgeTargets(MAX_PER_RUN), id -> "ACCOUNT:" + id, id -> accounts.purge(id) ? Outcome.SUCCESS : Outcome.SKIPPED));
    }
}
