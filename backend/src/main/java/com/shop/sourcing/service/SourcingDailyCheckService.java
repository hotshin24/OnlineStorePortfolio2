package com.shop.sourcing.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchScheduling;
import com.shop.batch.DailyChecks;
import com.shop.sourcing.mapper.SourcingCheckMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 발주·입고 매일 검증 SCM_SOURCING_DAILY_CHECK (매일 06:10). DB 제약으로 막지 못하는 약속을 다시 본다. 고치지 않고 알리기만 한다 */
@Service
public class SourcingDailyCheckService {

    public static final String JOB = "SCM_SOURCING_DAILY_CHECK";
    public static final List<String> RULES = List.of("ORDER_PLAN_QTY", "PLAN_RECEIVED", "PLAN_INSPECTED", "RECEIPT_INSPECTED", "ORDER_LINE_RECEIVED", "ORDER_STATUS", "ISSUED_DOCUMENT", "EDITED_BY_OTHER",
            "OPEN_RECEIPT_DUPLICATE", "LOT_ITEM", "NOTICE_OVERDUE", "DEFECT_PHOTO", "EXCHANGE_RATE_OVERLAP", "CARGO_QTY", "CARGO_LINE", "CUSTOMS_SUM", "TERMINATED_SUPPLIER");

    private final BatchRunner runner;
    private final DailyChecks checks;
    private final SourcingCheckMapper mapper;
    private final SourcingPolicy policy;
    private final Clock clock;
    private final List<String> all = new ArrayList<>(RULES);
    private final Map<String, SourcingCheckRules> added = new HashMap<>();

    public SourcingDailyCheckService(BatchRunner runner, DailyChecks checks, SourcingCheckMapper mapper, SourcingPolicy policy, Clock clock, List<SourcingCheckRules> more) {
        this.runner = runner;
        this.checks = checks;
        this.mapper = mapper;
        this.policy = policy;
        this.clock = clock;
        for (SourcingCheckRules m : more) for (String r : m.rules()) {
            if (all.contains(r)) throw new IllegalStateException("매일 검증 규칙 이름이 겹칩니다: " + r);
            all.add(r);
            added.put(r, m);
        }
    }

    @Scheduled(cron = "${shop.batch.schedule.scm-sourcing-daily-check:0 10 6 * * *}", scheduler = BatchScheduling.CHECK, zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow dailyCheck() {
        LocalDateTime before = LocalDateTime.now(clock).minusDays(policy.inspectionNoticeDueDays());
        return runner.runCheck(JOB, ctx -> checks.run(ctx, JOB, "발주·입고 매일 검증", all,
                r -> added.containsKey(r) ? added.get(r).count(r) : mapper.countCheck(r, before), (r, n) -> added.containsKey(r) ? added.get(r).sample(r, n) : mapper.check(r, n, before), null));
    }
}
