package com.shop.member.taste;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

/** 회원 취향 점수 다시 계산 (작업 121, C-404 B). 켠 회원만, 한 회원이 한 트랜잭션 */
@Service
public class TasteBatchService {

    public static final String JOB = "MBR_PREFERENCE_CALCULATE";

    private final BatchRunner runner;
    private final TasteMapper mapper;
    private final TasteService service;

    public TasteBatchService(BatchRunner runner, TasteMapper mapper, TasteService service) {
        this.runner = runner;
        this.mapper = mapper;
        this.service = service;
    }

    @Scheduled(cron = "${shop.batch.schedule.mbr-preference-calculate:0 20 3 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow calculate() {
        return runner.run(JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findEnabledMembers(after, ctx.pageSize());
                if (ids.isEmpty()) return;
                ctx.each(ids, id -> "MEMBER:" + id, id -> service.recalculate(id) ? Outcome.SUCCESS : Outcome.SKIPPED);
                after = ids.getLast();
            }
        });
    }
}
