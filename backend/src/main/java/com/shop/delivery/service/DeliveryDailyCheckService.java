package com.shop.delivery.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchScheduling;
import com.shop.batch.DailyChecks;
import com.shop.delivery.mapper.DeliveryCheckMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

/** 배송 매일 검증 DLV_DAILY_CHECK (매일 05:40, 구현 IM-248 A·IM-250 A). 1차 규칙은 묶음 불가 줄 1개 (DC-175 A, DC-177 A) */
@Service
public class DeliveryDailyCheckService {

    public static final String JOB = "DLV_DAILY_CHECK";
    public static final List<String> RULES = List.of("BUNDLE_SINGLE_LINE");

    private final BatchRunner runner;
    private final DailyChecks checks;
    private final DeliveryCheckMapper mapper;

    public DeliveryDailyCheckService(BatchRunner runner, DailyChecks checks, DeliveryCheckMapper mapper) {
        this.runner = runner;
        this.checks = checks;
        this.mapper = mapper;
    }

    @Scheduled(cron = "${shop.batch.schedule.dlv-daily-check:0 40 5 * * *}", scheduler = BatchScheduling.CHECK, zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow dailyCheck() {
        return runner.runCheck(JOB, ctx -> checks.run(ctx, JOB, "배송 매일 검증", RULES, mapper::countCheck, mapper::check, null));
    }
}
