package com.shop.system.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.DailyChecks;
import com.shop.system.mapper.SystemDailyCheckMapper;
import com.shop.system.mapper.SystemMasterMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 시스템 매일 검증 SYS_DAILY_CHECK (배치 BT-33 A, 매일 05:50). 1차 규칙은 영업일 달력 범위(구현 IM-547 A)와 다운로드 대상 수(IM-696 A):
 * 오늘부터 60일 안에 달력 행이 없는 날짜가 있으면 위반이고 배치 감시 알림이 간다. 다음 해 행은 Flyway로 넣는다 (SY-21 A).
 * 설계의 나머지 규칙(값 참조 대상, 재사용 금지 값 등)은 그 테이블을 구현할 때 더한다.
 */
@Service
public class SystemDailyCheckService {

    public static final String JOB = "SYS_DAILY_CHECK";
    public static final String CALENDAR_COVERAGE = "CALENDAR_COVERAGE";
    /** 다운로드 접속 기록의 대상 수와 상세 행 수가 다름, 또는 기록 없는 상세 (SY-10 A, IM-696 A). 최근 8일 */
    public static final String DOWNLOAD_SUBJECT_CNT = "DOWNLOAD_SUBJECT_CNT";
    public static final int DOWNLOAD_CHECK_DAYS = 8;
    public static final List<String> RULES = List.of(CALENDAR_COVERAGE, DOWNLOAD_SUBJECT_CNT);
    public static final int CALENDAR_AHEAD_DAYS = 60;

    private final BatchRunner runner;
    private final DailyChecks checks;
    private final SystemMasterMapper mapper;
    private final SystemDailyCheckMapper downloads;
    private final Clock clock;

    public SystemDailyCheckService(BatchRunner runner, DailyChecks checks, SystemMasterMapper mapper, SystemDailyCheckMapper downloads, Clock clock) {
        this.downloads = downloads;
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
        if (rule.equals(DOWNLOAD_SUBJECT_CNT)) return downloads.findDownloadMismatches(LocalDate.now(clock).minusDays(DOWNLOAD_CHECK_DAYS).atStartOfDay(), 1000).size();
        LocalDate from = LocalDate.now(clock), to = from.plusDays(CALENDAR_AHEAD_DAYS);
        return (CALENDAR_AHEAD_DAYS + 1) - mapper.countCalendar(from, to);
    }

    public List<String> sample(String rule, int max) {
        if (rule.equals(DOWNLOAD_SUBJECT_CNT)) return downloads.findDownloadMismatches(LocalDate.now(clock).minusDays(DOWNLOAD_CHECK_DAYS).atStartOfDay(), max).stream().map(String::valueOf).toList();
        LocalDate from = LocalDate.now(clock), to = from.plusDays(CALENDAR_AHEAD_DAYS);
        Set<LocalDate> have = new HashSet<>(mapper.findCalendarDates(from, to));
        return from.datesUntil(to.plusDays(1)).filter(d -> !have.contains(d)).limit(max).map(LocalDate::toString).toList();
    }
}
