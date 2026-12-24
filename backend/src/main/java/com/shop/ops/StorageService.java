package com.shop.ops;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DB 저장 용량 관제 (저장용량_관제_설계.md). 1시간에 한 번 스레드 하나가 읽어 메모리에 두고, 화면은 그 값만 받는다. 화면을 몇 개 열어도 DB 조회는 늘지 않는다.
 * 읽기만 한다: 지우기, 정리, OPTIMIZE, ANALYZE, 로그 비우기는 여기에 없고 단추도 없다. 표의 행을 세지 않는다.
 * 기본은 꺼짐이고 SHOP_OPS_STORAGE_ENABLED=true일 때만 읽는다 (켬과 끔의 부담을 견줄 수 있게).
 */
@Service
public class StorageService implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(StorageService.class);

    static final Duration EVERY = Duration.ofHours(1), RETRY = Duration.ofMinutes(5);
    /**
     * information_schema의 답을 MySQL이 저장해 두는 시간 (information_schema_stats_expiry 기본값). 값이 이만큼만 늦다는 뜻이 아니다:
     * 저장된 답 자체가 InnoDB 통계이고, 통계는 표의 행이 10% 넘게 바뀌어야 저절로 다시 계산된다(innodb_stats_auto_recalc). 천천히 느는 큰 표는 며칠 앞의 크기가 나올 수 있다
     */
    static final int STATS_CACHE_HOURS = 24;

    /** 크기 줄 하나. estimatedRows는 InnoDB의 어림이고 실제 행 수가 아니다. freeBytes는 파일 안의 빈 곳(DATA_FREE) */
    public record Size(String name, StorageDomain domain, Integer tableCnt, long dataBytes, long indexBytes, long totalBytes, long freeBytes, long estimatedRows) {}

    /** @param period 보관 기간. 정책값이 있으면 그 값 @param jobCd 지우는 작업. 없으면 null이고 지우지 않는다는 뜻 */
    record Rule(String table, String what, String period, String policyGroup, String policyCode, String jobCd, String basis) {}

    record Db(List<Size> tables, List<Map<String, Object>> jobs, Map<String, String> policies) {}

    private final OpsMapper mapper;
    private final OpsReader reader;
    private final StorageOutside outside;
    private final Clock clock;
    private final boolean enabled;
    private final List<String> expectedDbs;
    private final List<Rule> rules = rules();
    private volatile Db db;
    private volatile LocalDateTime readAt, failedAt;
    private Thread thread;

    public StorageService(OpsMapper mapper, OpsReader reader, StorageOutside outside, Clock clock, @Value("${SHOP_OPS_STORAGE_ENABLED:false}") boolean enabled,
                          @Value("${SHOP_OPS_BACKUP_DBS:}") List<String> expectedDbs) {
        this.mapper = mapper;
        this.reader = reader;
        this.outside = outside;
        this.clock = clock;
        this.enabled = enabled;
        this.expectedDbs = expectedDbs.stream().map(String::strip).filter(x -> !x.isEmpty()).toList();
    }

    @EventListener(ApplicationReadyEvent.class)
    void ready() {
        if (!enabled) return;
        thread = Thread.ofPlatform().daemon().name("ops-storage").start(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    Thread.sleep(refresh() ? EVERY : RETRY);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
    }

    @Override
    public void destroy() {
        if (thread != null) thread.interrupt();
    }

    /** 다른 관제 조회와 함께 연결 하나를 나눠 쓰고 3초를 넘기지 않는다(OpsReader). 읽지 못하면 앞의 값과 그때를 그대로 두고 실패한 때를 적는다. DB 오류가 아닌 예외에도 읽는 스레드가 끝나지 않는다 */
    boolean refresh() {
        try {
            return readOnce();
        } catch (RuntimeException e) {
            log.warn("저장 용량 읽기 실패: {}", e.getClass().getSimpleName());
            failedAt = LocalDateTime.now(clock).withNano(0);
            return false;
        }
    }

    private boolean readOnce() {
        OpsReader.Reading<Db> r = reader.once(() -> new Db(mapper.findTableSizes().stream().map(StorageService::size).toList(),
                mapper.findRetentionJobs(rules.stream().map(Rule::jobCd).filter(j -> j != null).distinct().toList()), policies()));
        if (r.stale()) {
            failedAt = LocalDateTime.now(clock).withNano(0);
            return false;
        }
        db = r.value();
        readAt = r.readAt();
        failedAt = null;
        return true;
    }

    private Map<String, String> policies() {
        Map<String, String> m = new LinkedHashMap<>();
        for (Map<String, Object> p : mapper.findPolicies(rules.stream().filter(r -> r.policyCode() != null).map(r -> new OpsMapper.PolicyRef(r.policyGroup(), r.policyCode())).distinct().toList()))
            m.put(p.get("groupCd") + "." + p.get("codeCd"), p.get("val") + "|" + p.get("unit"));
        return m;
    }

    private static Size size(Map<String, Object> t) {
        String name = (String) t.get("name");
        long data = n(t.get("dataBytes")), index = n(t.get("indexBytes"));
        return new Size(name, StorageDomain.of(name), null, data, index, data + index, n(t.get("freeBytes")), n(t.get("estimatedRows")));
    }

    private static long n(Object v) { return v instanceof Number x ? x.longValue() : 0; }

    public Map<String, Object> view() {
        Map<String, Object> m = new LinkedHashMap<>();
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        m.put("respondedAt", now);
        m.put("enabled", enabled);
        m.put("database", database(now));
        StorageOutside.View out = outside.read();
        m.put("outside", out);
        m.put("expectedBackupDbs", expectedDbs);
        m.put("alarms", StorageAlarm.outside(out, expectedDbs, now, StorageAlarm.Limits.UNDECIDED));
        m.put("retention", retention());
        // 아직 정하지 않은 것. 화면은 "0"이나 "정상"이 아니라 까닭을 보인다
        m.put("undecided", List.of("DAILY_RECORD", "FILE_SIZES", "ALARM_LIMITS"));
        return m;
    }

    /** readAt이 null이면 한 번도 읽지 못했다. outdated면 읽기가 멈춘 것이고 값은 readAt의 것이다 */
    private Map<String, Object> database(LocalDateTime now) {
        Db d = db;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("readAt", readAt);
        m.put("failedAt", failedAt);
        m.put("outdated", readAt != null && readAt.plus(EVERY.multipliedBy(3)).isBefore(now));
        m.put("everyMinutes", EVERY.toMinutes());
        m.put("statsCacheHours", STATS_CACHE_HOURS);
        if (d == null) return m;
        Map<StorageDomain, List<Size>> by = new EnumMap<>(StorageDomain.class);
        d.tables().forEach(t -> by.computeIfAbsent(t.domain(), k -> new ArrayList<>()).add(t));
        m.put("total", sum(null, d.tables()));
        m.put("domains", by.entrySet().stream().map(e -> sum(e.getKey(), e.getValue())).sorted(Comparator.comparingLong(Size::totalBytes).reversed()).toList());
        m.put("tables", d.tables().stream().sorted(Comparator.comparingLong(Size::totalBytes).reversed().thenComparing(Size::name)).toList());
        return m;
    }

    private static Size sum(StorageDomain domain, List<Size> l) {
        return new Size(null, domain, l.size(), l.stream().mapToLong(Size::dataBytes).sum(), l.stream().mapToLong(Size::indexBytes).sum(), l.stream().mapToLong(Size::totalBytes).sum(),
                l.stream().mapToLong(Size::freeBytes).sum(), l.stream().mapToLong(Size::estimatedRows).sum());
    }

    /** 표마다 보관 기간과 지우는 작업의 마지막 실행. 기간이 지난 행 수는 아직 세지 않는다(2번이 대용량 DB에서 재고 난 뒤) */
    private List<Map<String, Object>> retention() {
        Db d = db;
        List<Map<String, Object>> out = new ArrayList<>();
        for (Rule r : rules) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("table", r.table());
            m.put("domain", StorageDomain.of(r.table()));
            m.put("what", r.what());
            String[] v = d == null || r.policyCode() == null ? null : d.policies().getOrDefault(r.policyGroup() + "." + r.policyCode(), "|").split("\\|", -1);
            m.put("periodText", r.period());
            m.put("periodValue", v == null || v[0].isEmpty() || "null".equals(v[0]) ? null : v[0]);
            m.put("periodUnit", v == null || v[0].isEmpty() || "null".equals(v[1]) ? null : v[1]);
            m.put("basis", r.basis());
            m.put("job", d == null || r.jobCd() == null ? null : d.jobs().stream().filter(j -> r.jobCd().equals(j.get("jobCd"))).findFirst().orElse(null));
            m.put("jobCd", r.jobCd());
            out.add(m);
        }
        return out;
    }

    private static List<Rule> rules() {
        try (InputStream in = StorageService.class.getResourceAsStream("/ops/retention_rules.tsv")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.isBlank() && !l.startsWith("#")).skip(1).map(l -> l.split("\t", -1))
                    .map(c -> new Rule(c[0], c[1], c[2], blank(c[3]), blank(c[4]), blank(c[5]), c[6])).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String blank(String s) { return s.isBlank() || "-".equals(s) ? null : s; }
}
