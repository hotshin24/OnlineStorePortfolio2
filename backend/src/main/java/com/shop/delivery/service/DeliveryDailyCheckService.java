package com.shop.delivery.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchScheduling;
import com.shop.batch.DailyChecks;
import com.shop.delivery.mapper.DeliveryCheckMapper;
import com.shop.pickup.mapper.PickupCheckMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Stream;

/** 배송 매일 검증 DLV_DAILY_CHECK (매일 05:40, 구현 IM-248 A·IM-250 A). 1차 규칙은 묶음 불가 줄 1개 (DC-175 A, DC-177 A). 2차 규칙은 {@link PickupCheckMapper#RULES} */
@Service
public class DeliveryDailyCheckService {

    public static final String JOB = "DLV_DAILY_CHECK";
    public static final List<String> RULES = List.of("BUNDLE_SINGLE_LINE");

    private final BatchRunner runner;
    private final DailyChecks checks;
    private final DeliveryCheckMapper mapper;
    private final PickupCheckMapper pickup;

    public DeliveryDailyCheckService(BatchRunner runner, DailyChecks checks, DeliveryCheckMapper mapper, PickupCheckMapper pickup) {
        this.pickup = pickup;
        this.runner = runner;
        this.checks = checks;
        this.mapper = mapper;
    }

    @Scheduled(cron = "${shop.batch.schedule.dlv-daily-check:0 40 5 * * *}", scheduler = BatchScheduling.CHECK, zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow dailyCheck() {
        // 한 번에 돌린다. 위반 알림이 실행마다 한 통이라 나누면 뒤의 위반을 알리지 못한다
        List<String> all = Stream.concat(RULES.stream(), PickupCheckMapper.RULES.stream()).toList();
        return runner.runCheck(JOB, ctx -> checks.run(ctx, JOB, "배송 매일 검증", all, r -> RULES.contains(r) ? mapper.countCheck(r) : pickup.countCheck(r),
                (r, n) -> RULES.contains(r) ? mapper.check(r, n) : pickup.check(r, n), null));
    }
}
