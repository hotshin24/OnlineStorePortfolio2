package com.shop.system.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.DailyChecks;
import com.shop.system.mapper.SystemMasterMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 시스템 매일 검증 SYS_DAILY_CHECK (배치 BT-33 A, 매일 05:50). 1차 규칙은 영업일 달력 범위 하나 (구현 IM-547 A):
 * 오늘부터 60일 안에 달력 행이 없는 날짜가 있으면 위반이고 배치 감시 알림이 간다. 다음 해 행은 Flyway로 넣는다 (SY-21 A).
 * 설계의 나머지 규칙(값 참조 대상, 재사용 금지 값, 다운로드 건수 등)은 그 테이블을 구현할 때 더한다.
 */
@Service
public class SystemDailyCheckService {

    public static final String JOB = "SYS_DAILY_CHECK";
    public static final String CALENDAR_COVERAGE = "CALENDAR_COVERAGE";
    public static final List<String> RULES = List.of(CALENDAR_COVERAGE);
    public static final int CALENDAR_AHEAD_DAYS = 60;

    private final BatchRunner runner;
    private final DailyChecks checks;
    private final SystemMasterMapper mapper;
    private final Clock clock;

    public SystemDailyCheckService(BatchRunner runner, DailyChecks checks, SystemMasterMapper mapper, Clock clock) {
        this.runner = runner;
        this.checks = checks;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Scheduled(cron = "${shop.batch.schedule.sys-daily-check:0 50 5 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow dailyCheck() {
        return runner.run(JOB, ctx -> checks.run(ctx, JOB, "시스템 매일 검증", RULES, this::count, this::sample, null));
    }

    public long count(String rule) {
        LocalDate from = LocalDate.now(clock), to = from.plusDays(CALENDAR_AHEAD_DAYS);
        return (CALENDAR_AHEAD_DAYS + 1) - mapper.countCalendar(from, to);
    }

    public List<String> sample(String rule, int max) {
        LocalDate from = LocalDate.now(clock), to = from.plusDays(CALENDAR_AHEAD_DAYS);
        Set<LocalDate> have = new HashSet<>(mapper.findCalendarDates(from, to));
        return from.datesUntil(to.plusDays(1)).filter(d -> !have.contains(d)).limit(max).map(LocalDate::toString).toList();
    }
}
