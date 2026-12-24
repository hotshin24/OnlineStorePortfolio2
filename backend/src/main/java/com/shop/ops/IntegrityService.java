package com.shop.ops;

import com.shop.batch.BatchPolicy;
import com.shop.ops.OpsMapper.CheckJob;
import com.shop.ops.OpsReader.Reading;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 무결성 관제 (구현 IM-1055). 검증은 기존 매일 검증과 재고 대사가 하고 여기는 마지막 결과만 읽는다. 화면을 열어도 검증이 돌지 않는다.
 * 돌지 않은 규칙과 아직 만들지 않은 규칙을 정상으로 보이지 않는 것이 가장 중요하다. 모두 통과해도 "정해 둔 규칙 n개 통과"이지 돈과 재고가 맞는다는 뜻이 아니다. 규칙 이름과 건수만 주고 위반한 행의 키(주문번호 등)는 주지 않는다.
 */
@Service
public class IntegrityService {

    /** 나쁜 것부터. 도메인의 상태는 그 안에서 가장 앞의 것 */
    public enum Status { DEFECT, UNVERIFIED, KNOWN_EXCEPTION, NORMAL }

    /**
     * 미검증의 까닭. 화면은 넷으로 묶어 보인다: 아직 돌지 않음(NEVER_RUN, RULE_NOT_RUN), 실패(RUN_FAILED, INCOMPLETE), 오래된 결과(OUTDATED), 아직 만들지 않음(NOT_BUILT).
     * 위반이 남아 있는 규칙에도 붙을 수 있다: 옛 결과의 위반이라는 뜻이고 상태는 그대로 결함이다.
     */
    public enum Why { NEVER_RUN, RULE_NOT_RUN, RUN_FAILED, INCOMPLETE, OUTDATED, NOT_BUILT, NO_RULE }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Duration KEEP = Duration.ofSeconds(10);
    private static final int RECON_DAYS = 31;
    private static final String AI = "AI", STOCK_JOB = "INV_RECON";
    /** 매일 도는 재고 대사 셋 (InventoryReconService). 결과가 규칙이 아니라 대사 실행 기록으로 남아 따로 본다. 하나라도 끝나지 않았으면 재고는 정상이 아니다 */
    static final List<String> RECONS = List.of("INTERNAL_RECONCILIATION_COMMITMENT", "INTERNAL_RECONCILIATION_INBOUND_PLAN", "INTERNAL_RECONCILIATION_TRANSFER");
    private static final Map<String, String> DOMAIN = new LinkedHashMap<>();
    static {
        DOMAIN.put("ORD_DAILY_CHECK", "ORDER");
        DOMAIN.put("PAY_DAILY_CHECK", "PAYMENT");
        DOMAIN.put("INV_RECON", "STOCK");
        DOMAIN.put("DLV_DAILY_CHECK", "DELIVERY");
        DOMAIN.put("PRD_DAILY_CHECK", "PRODUCT");
        DOMAIN.put("MBR_WITHDRAWAL_BATCH", "MEMBER");
        DOMAIN.put("SYS_DAILY_CHECK", "SYSTEM");
        DOMAIN.put("SYS_CODE_DAILY_CHECK", "SYSTEM");
    }

    record Guide(String jobCd, String ruleCd, String meaning, String screen, String todo) {}

    /** 2~4차 설계에만 있는 규칙. 표가 없어 돌릴 수 없으므로 상태도 건수도 없고 어느 도메인에도 세지 않는다 */
    public record Planned(int phase, String ruleCd, String meaning, String designStatus) {}

    /** 확인해야 하지만 아직 만들지 않은 규칙 */
    record Missing(String domain, String ruleCd, String meaning) {}

    /** 사람이 확인해 둔 예외. 기한이 지나거나 건수가 늘면 다시 결함이 된다 */
    record Known(String jobCd, String ruleCd, long max, String reason, String evidence, LocalDate until) {}

    /** 나눠 읽는 규칙(STB-52)이 남기는 칸. 없는 칸은 null. notCompared는 위반도 통과도 아닌 "대조하지 못함". violationsAtLeast면 위반 수가 상한에 닿아 "n건 이상"이다 */
    public record Extent(String baseAt, Long slices, String failedSlices, Long rowsSeen, Long rowsTotal, Long notCompared, boolean violationsAtLeast) {}

    /**
     * @param violations 마지막으로 나온 결과. 마지막 실행이 실패했으면 그 앞 성공의 것이고 why가 함께 있다
     * @param checkedAt  violations가 나온 실행이 끝난 때
     * @param previous   violations가 마지막 실행이 아니라 그 앞 성공의 것인가
     * @param extent     어디까지 보았는가. 이 칸을 남기지 않는 규칙이면 null
     */
    public record Rule(String domain, String jobCd, String ruleCd, Status status, Why why, Long violations, String meaning, String screen, String todo, String knownReason, String knownEvidence, LocalDateTime checkedAt, boolean previous, Extent extent) {}

    private final OpsMapper mapper;
    private final OpsReader reader;
    private final BatchPolicy policy;
    private final Clock clock;
    private final List<Guide> guides;
    private final List<Known> known;
    private final List<Missing> missing;
    private final List<Planned> planned = lines("/ops/planned_rules.tsv").stream().map(c -> new Planned(Integer.parseInt(c[0]), c[1], c[2], c[3])).toList();

    @org.springframework.beans.factory.annotation.Autowired
    public IntegrityService(OpsMapper mapper, OpsReader reader, BatchPolicy policy, Clock clock) {
        this(mapper, reader, policy, clock, lines("/ai/rule_guide.tsv").stream().map(c -> new Guide(c[0], c[1], c[2], c[3], c[4])).filter(g -> DOMAIN.containsKey(g.jobCd())).toList(),
                lines("/ops/known_exceptions.tsv").stream().map(c -> new Known(c[0], c[1], Long.parseLong(c[2]), c[3], c[4], LocalDate.parse(c[5]))).toList(),
                lines("/ops/missing_rules.tsv").stream().map(c -> new Missing(c[0], c[1], c[2])).toList());
    }

    IntegrityService(OpsMapper mapper, OpsReader reader, BatchPolicy policy, Clock clock, List<Guide> guides, List<Known> known, List<Missing> missing) {
        this.mapper = mapper;
        this.reader = reader;
        this.policy = policy;
        this.clock = clock;
        this.guides = guides;
        this.known = known;
        this.missing = missing;
    }

    /** 첫 줄(칸 이름)과 #으로 시작하는 줄은 뺀다 */
    private static List<String[]> lines(String file) {
        try (InputStream in = IntegrityService.class.getResourceAsStream(file)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.isBlank() && !l.startsWith("#")).skip(1).map(l -> l.split("\t", -1)).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Reading<Map<String, Object>> view() {
        return reader.read("integrity", KEEP, () -> {
            List<CheckJob> jobs = mapper.findCheckJobs(List.copyOf(DOMAIN.keySet()));
            Map<String, Object> m = new LinkedHashMap<>();
            List<Map<String, Object>> exceptions = mapper.countStockExceptions();
            long open = exceptions.stream().filter(e -> "CHECKING".equals(e.get("statusCd"))).mapToLong(e -> ((Number) e.get("cnt")).longValue()).sum();
            List<Map<String, Object>> recons = recons(mapper.findLastRecons(LocalDate.now(clock).minusDays(RECON_DAYS)), jobs.stream().filter(j -> STOCK_JOB.equals(j.jobCd)).findFirst().orElse(null));
            m.put("domains", domains(rules(jobs), open, recons.stream().filter(r -> r.get("why") != null).count(), jobs.stream().noneMatch(j -> STOCK_JOB.equals(j.jobCd) && "SUCCEEDED".equals(j.batchRunStatusCd))));
            m.put("jobs", jobs.stream().map(this::job).toList());
            m.put("stockExceptions", exceptions.stream().peek(e -> e.put("status", exceptionStatus((String) e.get("statusCd")))).toList());
            m.put("planned", planned);
            m.put("recons", recons);
            return m;
        });
    }

    /** 대사마다 한 줄. 기록이 없어도 줄이 나온다. why가 없을 때만 끝까지 돈 새 결과다 */
    List<Map<String, Object>> recons(List<Map<String, Object>> last, CheckJob job) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String type : RECONS) if (last.stream().noneMatch(r -> type.equals(r.get("typeCd")))) {
            Map<String, Object> none = new LinkedHashMap<>();
            none.put("typeCd", type);
            none.put("why", Why.NEVER_RUN);
            out.add(none);
        }
        for (Map<String, Object> r : last) {
            Why why = null;
            if (!"COMPLETED".equals(r.get("status"))) why = Why.RUN_FAILED;
            else if (number(r.get("comparedCnt")) == 0 && number(r.get("skippedCnt")) > 0) why = Why.INCOMPLETE;
            else if (job == null || outdated(job, (LocalDateTime) r.get("startedAt"))) why = Why.OUTDATED;
            r.put("why", why);
            out.add(r);
        }
        return out;
    }

    private static long number(Object v) { return v instanceof Number n ? n.longValue() : 0; }

    /** 사람이 "조정 없음"으로 마무리한 것은 정상 예외, 확인 중은 결함, 조정·처리를 마친 것은 정상 */
    private static Status exceptionStatus(String statusCd) {
        return switch (statusCd) {
            case "CHECKING" -> Status.DEFECT;
            case "NO_ADJUSTMENT" -> Status.KNOWN_EXCEPTION;
            default -> Status.NORMAL;
        };
    }

    private Map<String, Object> job(CheckJob j) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("jobCd", j.jobCd);
        m.put("jobNm", j.jobNm);
        m.put("schedule", j.scheduleDesc);
        m.put("stopped", !"Y".equals(j.useYn));
        m.put("running", j.running);
        m.put("lastRunId", j.batchRunId);
        m.put("lastStatus", j.batchRunStatusCd);
        m.put("lastStartedAt", j.startedAt);
        m.put("lastEndedAt", j.endedAt);
        m.put("lastSuccessAt", j.successEndedAt);
        m.put("outdated", outdated(j));
        return m;
    }

    private boolean outdated(CheckJob j) { return outdated(j, j.successStartedAt == null ? j.startedAt : j.successStartedAt); }

    /** 기준은 작업 행의 기대 간격 + 기존 배치 감시의 여유(정책값). 여기서 새로 정하지 않는다 */
    private boolean outdated(CheckJob j, LocalDateTime startedAt) {
        return startedAt != null && startedAt.plusMinutes(j.expectedIntervalMinuteCnt).plus(policy.monitor().missedRunMargin()).isBefore(LocalDateTime.now(clock));
    }

    /** 설명표에 있는 규칙은 결과가 없어도 줄이 나온다. 결과에만 있는 규칙도 빠뜨리지 않는다 */
    List<Rule> rules(List<CheckJob> jobs) {
        Map<String, CheckJob> byCd = jobs.stream().collect(Collectors.toMap(j -> j.jobCd, j -> j));
        List<Rule> out = new ArrayList<>();
        for (String jobCd : DOMAIN.keySet()) {
            CheckJob j = byCd.get(jobCd);
            Map<String, Found> found = new LinkedHashMap<>();   // 마지막 성공의 결과 위에 마지막 실행의 결과를 덮는다
            if (j != null) {
                found(j.successChecksJson, j.successStartedAt, j.successEndedAt, false, found);
                found(j.checksJson, j.startedAt, j.endedAt, true, found);
            }
            Map<String, Guide> mine = new LinkedHashMap<>();
            guides.stream().filter(g -> g.jobCd().equals(jobCd)).forEach(g -> mine.put(g.ruleCd(), g));
            found.keySet().forEach(r -> mine.putIfAbsent(r, new Guide(jobCd, r, null, null, null)));
            mine.values().forEach(g -> out.add(rule(j, g, found.get(g.ruleCd()))));
        }
        for (Missing x : missing) if (out.stream().noneMatch(r -> r.ruleCd().equals(x.ruleCd())))
            out.add(new Rule(x.domain(), null, x.ruleCd(), Status.UNVERIFIED, Why.NOT_BUILT, null, x.meaning(), null, null, null, null, null, false, null));
        return out;
    }

    /**
     * @param last       마지막 실행의 결과인가. 아니면 그 앞 성공의 것
     * @param violations 위반 수를 읽을 수 없으면 null
     */
    private record Found(Long violations, LocalDateTime startedAt, LocalDateTime endedAt, boolean last, boolean incomplete, Extent extent) {}

    private static void found(String checksJson, LocalDateTime startedAt, LocalDateTime endedAt, boolean last, Map<String, Found> out) {
        if (checksJson == null) return;
        Map<String, Found> mine = new LinkedHashMap<>();
        for (JsonNode n : JSON.readTree(checksJson)) {
            Extent e = extent(n);
            Long violations = number(n, "violations");
            boolean plain = e.equals(new Extent(null, null, null, null, null, null, false));
            mine.merge(n.path("rule").asString(), new Found(violations, startedAt, endedAt, last, !passed(n, violations, e), plain ? null : e),
                    (a, b) -> new Found(a.violations() == null || b.violations() == null ? null : a.violations() + b.violations(), startedAt, endedAt, last, a.incomplete() || b.incomplete(), a.extent() == null ? b.extent() : a.extent()));
        }
        // 끝까지 보지 못했고 위반도 찾지 못한 줄은 새 결과가 아니다. 앞선 성공의 결과를 지우지 않고, 이번에 보지 못한 것만 적는다
        mine.forEach((rule, f) -> out.merge(rule, f, (old, now) -> now.incomplete() && (now.violations() == null || now.violations() <= 0)
                ? new Found(old.violations(), old.startedAt(), old.endedAt(), false, true, now.extent()) : now));
    }

    private static Extent extent(JsonNode n) {
        return new Extent(text(n, "baseAt"), number(n, "slices"), text(n, "failedSlices"), number(n, "rowsSeen"), number(n, "rowsTotal"), number(n, "notCompared"), n.path("violationsAtLeast").asBoolean(false));
    }

    /** 결과 요약 checks의 한 줄을 끝까지 확인한 결과로 볼 수 있는가. 매일 검증 해설(BatchTools)도 이 판정을 써서 관제와 말이 같다 (구현 IM-1092) */
    public static boolean verified(JsonNode check) { return passed(check, number(check, "violations"), extent(check)); }

    /** 끝까지 보았다고 믿을 수 있는가. 모르는 모양은 모두 "아니오"다. 위반 수가 0인지는 여기서 보지 않는다 */
    private static boolean passed(JsonNode n, Long violations, Extent e) {
        if (violations == null || violations < 0) return false;
        String status = n.path("status").isMissingNode() ? null : n.path("status").asString("");
        if (status != null && !status.equals(violations > 0 ? "VIOLATED" : "PASSED")) return false;
        if (e.failedSlices() != null || !java.util.Objects.equals(e.rowsSeen(), e.rowsTotal())) return false;
        // 대조하지 못한 수는 본 행 수와 단위가 다를 수 있어(반품: SKU와 주문 상품) 견주지 않는다. 하나도 견주지 못했는지는 검사가 status로 말한다. 말하지 않았거나 본 행이 없으면 통과가 아니다
        return e.notCompared() == null || e.notCompared() == 0 || status != null && !Long.valueOf(0).equals(e.rowsSeen());
    }

    /** 글이나 목록. 비었으면 null */
    private static String text(JsonNode n, String key) {
        JsonNode v = n.path(key);
        String s = v.isArray() ? v.valueStream().map(JsonNode::asString).collect(Collectors.joining(", ")) : v.isString() ? v.asString() : "";
        return s.isBlank() ? null : s;
    }

    private static Long number(JsonNode n, String key) { return n.path(key).isNumber() ? n.path(key).asLong() : null; }

    private Rule rule(CheckJob j, Guide g, Found f) {
        Why why = null;
        if (j == null || j.batchRunId == null) why = Why.NEVER_RUN;
        else if (f != null && f.incomplete()) why = Why.INCOMPLETE;
        else if ((f == null || !f.last()) && !"SUCCEEDED".equals(j.batchRunStatusCd)) why = Why.RUN_FAILED;   // 앞선 성공 결과는 지우지 않고 함께 보인다
        else if (f == null || !f.last()) why = Why.RULE_NOT_RUN;
        else if (outdated(j, f.startedAt())) why = Why.OUTDATED;
        Status s = why == null ? Status.NORMAL : Status.UNVERIFIED;
        Known k = null;
        if (f != null && f.violations() != null && f.violations() > 0) {   // 오래된 결과라도 위반은 위반이다
            LocalDate today = LocalDate.now(clock);
            boolean exact = !f.incomplete() && (f.extent() == null || !f.extent().violationsAtLeast());   // 상한에 닿았거나 끝까지 보지 못해 정확한 수를 모르면 확인해 둔 건수 안이라고 할 수 없다
            k = !exact ? null : known.stream().filter(x -> x.jobCd().equals(g.jobCd()) && x.ruleCd().equals(g.ruleCd()) && f.violations() <= x.max() && !today.isAfter(x.until())).findFirst().orElse(null);
            s = k == null ? Status.DEFECT : Status.KNOWN_EXCEPTION;
        }
        return new Rule("SYS_DAILY_CHECK".equals(g.jobCd()) && g.ruleCd().startsWith("AI_") ? AI : DOMAIN.get(g.jobCd()), g.jobCd(), g.ruleCd(), s, why, f == null ? null : f.violations(), g.meaning(), "-".equals(g.screen()) ? null : g.screen(), g.todo(),
                k == null ? null : k.reason(), k == null ? null : k.evidence(), f == null ? null : f.endedAt(), f != null && !f.last(), f == null ? null : f.extent());
    }

    /** 대사 결과를 모르면 모두 미검증으로 본다 */
    static List<Map<String, Object>> domains(List<Rule> rules, long openExceptions) { return domains(rules, openExceptions, RECONS.size(), true); }

    /**
     * @param openExceptions   확인 중인 재고 예외. 재고 대사는 규칙 결과가 아니라 재고 예외로 남으므로 재고 도메인에 함께 센다
     * @param reconUnverified  끝까지 돈 새 결과가 없는 재고 대사의 수
     * @param stockJobFailed   재고 대사 작업의 마지막 실행이 성공이 아님. 규칙과 대사는 끝났어도 도착 기한이 지난 창고 이동을 찾는 일이 실패했을 수 있다
     */
    static List<Map<String, Object>> domains(List<Rule> rules, long openExceptions, long reconUnverified, boolean stockJobFailed) {
        Map<String, List<Rule>> byDomain = new LinkedHashMap<>();
        DOMAIN.values().forEach(d -> byDomain.put(d, new ArrayList<>()));
        byDomain.put(AI, new ArrayList<>());
        rules.forEach(r -> byDomain.get(r.domain()).add(r));
        List<Map<String, Object>> out = new ArrayList<>();
        byDomain.forEach((d, l) -> {
            Map<Status, Long> n = new HashMap<>(l.stream().collect(Collectors.groupingBy(Rule::status, Collectors.counting())));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("domain", d);
            boolean open = "STOCK".equals(d) && openExceptions > 0;
            Status worst = l.stream().map(Rule::status).min(Enum::compareTo).orElse(Status.UNVERIFIED);
            if ("STOCK".equals(d) && (reconUnverified > 0 || stockJobFailed) && worst.compareTo(Status.UNVERIFIED) > 0) worst = Status.UNVERIFIED;
            m.put("status", open ? Status.DEFECT : worst);
            m.put("why", l.isEmpty() ? Why.NO_RULE : null);
            for (Status s : Status.values()) m.put(switch (s) {
                case DEFECT -> "defectCnt";
                case UNVERIFIED -> "unverifiedAllCnt";
                case KNOWN_EXCEPTION -> "knownExceptionCnt";
                case NORMAL -> "normalCnt";
            }, n.getOrDefault(s, 0L));
            long notBuilt = l.stream().filter(r -> r.why() == Why.NOT_BUILT).count();   // 만들지 않은 것과, 있는데 돌지 않은 것을 따로 센다
            m.put("notBuiltCnt", notBuilt);
            m.put("unverifiedCnt", (long) m.remove("unverifiedAllCnt") - notBuilt);   // 아래 셋의 합
            m.put("notRunCnt", unverified(l, Why.NEVER_RUN, Why.RULE_NOT_RUN));
            m.put("failedCnt", unverified(l, Why.RUN_FAILED, Why.INCOMPLETE));
            m.put("outdatedCnt", unverified(l, Why.OUTDATED));
            if ("STOCK".equals(d)) {
                m.put("openExceptionCnt", openExceptions);
                m.put("reconUnverifiedCnt", reconUnverified);
                m.put("jobFailed", stockJobFailed);
            }
            m.put("rules", l);
            out.add(m);
        });
        return out;
    }

    private static long unverified(List<Rule> rules, Why... whys) { return rules.stream().filter(r -> r.status() == Status.UNVERIFIED && List.of(whys).contains(r.why())).count(); }
}
