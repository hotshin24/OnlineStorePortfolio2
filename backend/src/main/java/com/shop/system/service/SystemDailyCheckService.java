package com.shop.system.service;

import com.shop.ai.run.AiDailyChecks;
import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchScheduling;
import com.shop.batch.DailyChecks;
import com.shop.system.mapper.SystemDailyCheckMapper;
import com.shop.system.mapper.SystemMasterMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 시스템 매일 검증 SYS_DAILY_CHECK (배치 BT-33 A, 매일 05:50). 데이터는 고치지 않고, 위반이 있으면 배치 감시 알림 (IM-251 A·IM-252 A).
 * <ul>
 *   <li>로그·이력은 최근 8일에 생긴 행만 본다 (IM-737 A). 재사용 금지 값·변경 대상 목록·역할 권한·PG 설정은 행이 적어 전체.</li>
 *   <li>규칙대로 지운 대상은 흔적으로 뺀다 (IM-736 A): 재사용 금지 값의 원래 행, 탈퇴한 회원의 상세. 흔적이 없는 로그인 계정은 보지 않고,
 *       스타일의 컬러·SKU·미디어는 그 기록 뒤에 스타일 삭제가 있었으면 뺀다.</li>
 *   <li>통계는 집계와 같은 기간(어제까지, 재집계 일수 + 1일)을 같은 계산 프로시저로 다시 계산해 비교한다 (IM-738 A). 집계가 한 번도 성공하지 않았으면 보지 않는다.</li>
 *   <li>상태 이력 대상 테이블 이름이 공통코드에 있는지는 공통코드 매일 검증이 본다.</li>
 * </ul>
 */
@Service
public class SystemDailyCheckService {

    public static final String JOB = "SYS_DAILY_CHECK";
    /** 오늘부터 60일 안에 영업일 달력 행이 없는 날짜 (IM-547 A). 다음 해 행은 Flyway로 넣는다 (SY-21 A) */
    public static final String CALENDAR_COVERAGE = "CALENDAR_COVERAGE";
    /** 다운로드 접속 기록의 대상 수와 상세 행 수가 다름, 또는 기록 없는 상세 (SY-10 A, IM-696 A) */
    public static final String DOWNLOAD_SUBJECT_CNT = "DOWNLOAD_SUBJECT_CNT";
    public static final String STATUS_HIST_TARGET = "STATUS_HIST_TARGET";
    public static final String STATUS_HIST_VALUE = "STATUS_HIST_VALUE";
    public static final String CHANGE_LOG_TARGET = "CHANGE_LOG_TARGET";
    public static final String ACTION_LOG_TARGET = "ACTION_LOG_TARGET";
    public static final String ACTION_LOG_REF = "ACTION_LOG_REF";
    public static final String LOG_ADMIN = "LOG_ADMIN";
    public static final String RESERVED_KEY_REUSED = "RESERVED_KEY_REUSED";
    public static final String STAT_SALES = "STAT_SALES";
    public static final String STAT_MEMBER = "STAT_MEMBER";
    public static final String STAT_PRODUCT = "STAT_PRODUCT";
    public static final String STAT_GRADE_SUM = "STAT_GRADE_SUM";
    public static final String STAT_PRODUCT_SUM = "STAT_PRODUCT_SUM";
    public static final String CHANGE_TARGET_LIST = "CHANGE_TARGET_LIST";
    public static final String ROLE_READ = "ROLE_READ";
    public static final String BATCH_RUN_REF = "BATCH_RUN_REF";
    public static final String BATCH_SELF_RERUN = "BATCH_SELF_RERUN";
    public static final String NOTIFICATION_FALLBACK = "NOTIFICATION_FALLBACK";
    public static final String PG_VENDOR = "PG_VENDOR";
    private static final List<String> OWN = List.of(CALENDAR_COVERAGE, DOWNLOAD_SUBJECT_CNT, STATUS_HIST_TARGET, STATUS_HIST_VALUE, CHANGE_LOG_TARGET,
            ACTION_LOG_TARGET, ACTION_LOG_REF, LOG_ADMIN, RESERVED_KEY_REUSED, STAT_SALES, STAT_MEMBER, STAT_PRODUCT, STAT_GRADE_SUM, STAT_PRODUCT_SUM, CHANGE_TARGET_LIST,
            ROLE_READ, BATCH_RUN_REF, BATCH_SELF_RERUN, NOTIFICATION_FALLBACK, PG_VENDOR);
    /** 이 서비스의 규칙과 AI 기록의 규칙 */
    public static final List<String> RULES = java.util.stream.Stream.concat(OWN.stream(), AiDailyChecks.RULES.stream()).toList();
    public static final int LOG_CHECK_DAYS = 8;
    public static final int CALENDAR_AHEAD_DAYS = 60;
    /** 위반 수는 여기까지만 센다 (표본은 20개) */
    static final int COUNT_MAX = 1000;

    private static final String STAT_JOB = "SYS_STAT_DAILY_AGGREGATE", PRODUCT_JOB = "PRD_SALES_AGGREGATE";
    /** 대상 행을 확인하지 않는 테이블: 탈퇴 때 지워지고 흔적이 없다 (IM-736 A) */
    private static final Set<String> SKIP = Set.of("MBR_LOGIN_ACCOUNT");

    private record Lookup(String table, String idCol, String trace) {}

    /** 지우는 규칙이 있거나 대상 ID가 자기 PK가 아닌 테이블. 나머지는 자기 PK + 재사용 금지 값 흔적 */
    private static final Map<String, Lookup> LOOKUPS = Map.of(
            "PRD_STYLE", new Lookup("PRD_STYLE", "STYLE_ID", "STYLE"),
            "PRD_STYLE_CONTENT", new Lookup("PRD_STYLE_CONTENT", "STYLE_ID", "STYLE"),
            "PRD_STYLE_SALE_DETAIL", new Lookup("PRD_STYLE_SALE_DETAIL", "STYLE_ID", "STYLE"),
            "PRD_STYLE_COLOR", new Lookup("PRD_STYLE_COLOR", "STYLE_COLOR_ID", "STYLE_CHILD"),
            "PRD_SKU", new Lookup("PRD_SKU", "SKU_ID", "STYLE_CHILD"),
            "PRD_STYLE_MEDIA", new Lookup("PRD_STYLE_MEDIA", "STYLE_MEDIA_ID", "STYLE_CHILD"),
            "PRD_SET_COMPONENT", new Lookup("PRD_SKU", "SKU_ID", "STYLE_CHILD"),   // 대상 ID = 세트 SKU (IM-274 A). 구성 행은 바꿀 때 지워질 수 있다
            "MBR_MEMBER_DETAIL", new Lookup("MBR_MEMBER_DETAIL", "MEMBER_ID", "MEMBER"));

    private final BatchRunner runner;
    private final DailyChecks checks;
    private final SystemMasterMapper master;
    private final SystemDailyCheckMapper mapper;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final AiDailyChecks ai;

    public SystemDailyCheckService(BatchRunner runner, DailyChecks checks, SystemMasterMapper master, SystemDailyCheckMapper mapper,
                                   PlatformTransactionManager tm, Clock clock, AiDailyChecks ai) {
        this.ai = ai;
        this.runner = runner;
        this.checks = checks;
        this.master = master;
        this.mapper = mapper;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    @Scheduled(cron = "${shop.batch.schedule.sys-daily-check:0 50 5 * * *}", scheduler = BatchScheduling.CHECK, zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow dailyCheck() {
        return runner.runCheck(JOB, ctx -> checks.run(ctx, JOB, "시스템 매일 검증", RULES, this::count, this::sample, null));
    }

    public long count(String rule) {
        return sample(rule, COUNT_MAX).size();
    }

    public List<String> sample(String rule, int max) {
        if (AiDailyChecks.RULES.contains(rule)) return ai.sample(rule, LocalDate.now(clock), LOG_CHECK_DAYS, max);
        LocalDateTime since = LocalDate.now(clock).minusDays(LOG_CHECK_DAYS).atStartOfDay();
        return switch (rule) {
            case CALENDAR_COVERAGE -> missingDates(max);
            case DOWNLOAD_SUBJECT_CNT -> mapper.findDownloadMismatches(since, max).stream().map(String::valueOf).toList();
            case STATUS_HIST_TARGET -> missingTargets("SYS_STATUS_HIST", "STATUS_HIST_ID", "CREATED_AT", since, max);
            case STATUS_HIST_VALUE -> mapper.findBadStatusValues(since, max);
            case CHANGE_LOG_TARGET -> missingTargets("SYS_DATA_CHANGE_LOG", "DATA_CHANGE_LOG_ID", "LOGGED_AT", since, max);
            case ACTION_LOG_TARGET -> missingTargets("SYS_ADMIN_ACTION_LOG", "ADMIN_ACTION_LOG_ID", "LOGGED_AT", since, max);
            case ACTION_LOG_REF -> mapper.findMissingActionLogs(since, max);
            case LOG_ADMIN -> mapper.findMissingAdmins(since, max);
            case RESERVED_KEY_REUSED -> mapper.findReusedKeys(max);
            case STAT_SALES, STAT_MEMBER, STAT_PRODUCT, STAT_GRADE_SUM -> stat(rule, max);
            case STAT_PRODUCT_SUM -> productSums(max);
            case CHANGE_TARGET_LIST -> mapper.findBadChangeTargets(max);
            case ROLE_READ -> mapper.findRolesWithoutRead(max);
            case BATCH_RUN_REF -> mapper.findMissingBatchRuns(since, max);
            case BATCH_SELF_RERUN -> mapper.findSelfReruns(since, max);
            case NOTIFICATION_FALLBACK -> mapper.findBadFallbacks(since, max);
            case PG_VENDOR -> mapper.findUnknownPgCodes(since, max);
            default -> throw new IllegalArgumentException("모르는 규칙: " + rule);
        };
    }

    private List<String> missingDates(int max) {
        LocalDate from = LocalDate.now(clock), to = from.plusDays(CALENDAR_AHEAD_DAYS);
        Set<LocalDate> have = new HashSet<>(master.findCalendarDates(from, to));
        return from.datesUntil(to.plusDays(1)).filter(d -> !have.contains(d)).limit(max).map(LocalDate::toString).toList();
    }

    /** 값 참조 대상 (SY-1 B). 대상 테이블마다 PK를 찾아 행이 있는지 본다 */
    private List<String> missingTargets(String log, String logIdCol, String timeCol, LocalDateTime since, int max) {
        List<String> out = new ArrayList<>();
        for (String table : mapper.findTargetTables(log, timeCol, since)) {
            if (out.size() >= max) break;
            if (SKIP.contains(table)) continue;
            int left = max - out.size();
            Lookup l = LOOKUPS.get(table);
            if (l == null) {
                String pk = mapper.findPkColumn(table);
                if (pk == null) {
                    out.addAll(mapper.findUnknownTableTargets(log, logIdCol, timeCol, table, since, left));
                    continue;
                }
                l = new Lookup(table, pk, "RESERVED");
            }
            out.addAll(mapper.findMissingTargets(log, logIdCol, timeCol, table, l.table, l.idCol, l.trace, since, left));
        }
        return out;
    }

    /** 어제까지의 집계가 끝나지 않아 끝까지 보지 못함. 규칙은 통과가 아니라 미검증으로 남는다 */
    static final class AggregateLateException extends RuntimeException {
        AggregateLateException(String message) { super(message); }
    }

    /**
     * 상품 판매 집계와 매출 집계의 날짜별 합계 (STB-57). 둘은 다른 작업이 따로 만들어, 한쪽만 빠지거나 실패한 날이 있으면 합계가 달라진다.
     * 다시 계산하는 규칙은 최근 며칠만 보지만 이 규칙은 두 집계가 함께 있는 첫날부터 모두 본다. 두 작업이 모두 끝낸 날까지만 견주고,
     * 어제까지 끝나지 않았으면 이미 찾은 위반은 위반으로, 위반이 없으면 통과가 아니라 미검증으로 끝낸다.
     */
    private List<String> productSums(int max) {
        LocalDate yesterday = LocalDate.now(clock).minusDays(1), done = mapper.findAggregatedUntil(STAT_JOB, PRODUCT_JOB);
        LocalDate to = done == null || done.isAfter(yesterday) ? yesterday : done;
        List<String> diffs = done == null ? List.of() : mapper.findProductSumDiffs(to, max);
        if (diffs.isEmpty() && (done == null || done.isBefore(yesterday)))
            throw new AggregateLateException("매출 또는 상품 판매 집계가 " + yesterday + "까지 끝나지 않음 (끝난 날 " + done + ")");
        return diffs;
    }

    /** 통계 대조 (ST-35 A, IM-738 A). 계산 결과가 세션 임시 테이블이라 같은 트랜잭션(연결)에서 부르고 읽는다 */
    private List<String> stat(String rule, int max) {
        if (!mapper.hasSucceeded(rule.equals(STAT_PRODUCT) ? PRODUCT_JOB : STAT_JOB)) return List.of();
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate to = now.toLocalDate().minusDays(1), from = to.minusDays(mapper.findReaggregateDays());
        return tx.execute(s -> switch (rule) {
            case STAT_SALES -> {
                mapper.calcSales(from, to, now);
                yield mapper.findSalesDiffs(max);
            }
            case STAT_MEMBER -> {
                mapper.calcMembers(from, to, now);
                yield mapper.findMemberDiffs(max);
            }
            case STAT_PRODUCT -> {
                mapper.calcProducts(from, to, now);
                List<String> out = new ArrayList<>(mapper.findProductDiffs(max));
                if (out.size() < max) out.addAll(mapper.findProductExtras(from, to, max - out.size()));
                yield out;
            }
            default -> mapper.findGradeSumDiffs(from, to, max);
        });
    }
}
