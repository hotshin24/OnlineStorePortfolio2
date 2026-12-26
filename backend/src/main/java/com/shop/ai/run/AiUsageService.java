package com.shop.ai.run;

import com.shop.common.code.PolicyKey;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AI 사용량과 비용 (화면 계약 frontend/admin/src/lib/aiAdmin.ts). 이 DB의 기록만 센다. 질문, 답, 이용자는 주지 않는다.
 * 비용은 앱이 단가로 계산한 값이고 업체 청구서가 아니다. 실제·추정·예약을 나누며 셋의 합이 접수가 보는 하루 사용액과 같다.
 */
@Service
public class AiUsageService {

    private static final int MAX_DAYS = 92, MAX_SIZE = 100;
    private static final Set<String> STATUS = Set.of("ACCEPTED", "RUNNING", "SUCCEEDED", "PARTIALLY_SUCCEEDED", "FAILED", "CANCELED");
    private static final Map<String, PolicyKey> LIMITS = new LinkedHashMap<>();
    static {
        LIMITS.put("TOTAL", PolicyKey.AI_DAILY_COST_LIMIT);
        LIMITS.put("CUSTOMER", PolicyKey.AI_CUSTOMER_DAILY_COST_LIMIT);
        LIMITS.put("ADMIN", PolicyKey.AI_ADMIN_DAILY_COST_LIMIT);
        LIMITS.put("TEST", PolicyKey.AI_TEST_DAILY_COST_LIMIT);
    }

    private final AiUsageMapper usage;
    private final AiMapper mapper;
    private final AiProperties props;
    private final Clock clock;

    public AiUsageService(AiUsageMapper usage, AiMapper mapper, AiProperties props, Clock clock) {
        this.usage = usage;
        this.mapper = mapper;
        this.props = props;
        this.clock = clock;
    }

    private record Period(LocalDateTime from, LocalDateTime until) {}

    @Transactional(readOnly = true)
    public Map<String, Object> usage(LocalDate from, LocalDate to) {
        Period p = period(from, to);
        LocalDate today = LocalDate.now(clock);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("environmentNm", props.environmentNm());
        m.put("budgetDt", today);
        m.put("budgets", budgets(new Period(today.atStartOfDay(), today.plusDays(1).atStartOfDay())));
        Map<String, Object> runs = usage.countRuns(p.from(), p.until());
        runs.put("totalCnt", runs.remove("runCnt"));
        m.put("runs", runs);
        m.put("tokens", usage.sumTokens(p.from(), p.until()));
        BigDecimal actual = BigDecimal.ZERO, estimated = BigDecimal.ZERO, reserved = BigDecimal.ZERO;
        for (Map<String, Object> b : usage.sumByBudget(p.from(), p.until())) {
            actual = actual.add(usd(b, "actualUsd"));
            estimated = estimated.add(usd(b, "estimatedUsd"));
        }
        for (Map<String, Object> b : usage.sumReserved(p.from(), p.until())) reserved = reserved.add(usd(b, "reservedUsd"));
        m.put("cost", Map.of("actualUsd", actual, "estimatedUsd", estimated, "reservedUsd", reserved));
        m.put("models", usage.sumByModel(p.from(), p.until()).stream().peek(x -> x.put("fake", "FAKE".equals(x.get("vendorNm")))).toList());
        Map<Object, Map<String, Object>> spent = new HashMap<>();
        usage.sumByAgent(p.from(), p.until()).forEach(x -> spent.put(x.get("agentCd"), x));
        m.put("agents", usage.countByAgent(p.from(), p.until()).stream().peek(x -> {
            x.putAll(Map.of("modelCallCnt", 0, "retryCnt", 0, "inputTokens", 0, "outputTokens", 0, "actualUsd", 0, "estimatedUsd", 0));
            x.putAll(spent.getOrDefault(x.get("agentCd"), Map.of()));
        }).toList());
        m.put("failures", usage.countFailures(p.from(), p.until()));
        return m;
    }

    private static final List<String> COUNTS = List.of("runCnt", "succeededCnt", "partialCnt", "failedCnt", "canceledCnt", "activeCnt", "modelCallCnt", "retryCnt"), AMOUNTS = List.of("actualUsd", "estimatedUsd", "reservedUsd");

    /**
     * 날마다의 실행과 비용. 접수한 날(한국 시각)로 세고 실제 모델(real)과 테스트 모델(fake)을 섞지 않는다. 기간 안의 빈 날도 0으로 준다.
     * 날을 모두 더하면 같은 기간의 {@link #usage}와 같다. counting = 아직 끝나지 않은 날(오늘): 끝난 날과 나란히 견주지 않는다.
     * 세 조회가 같은 순간을 보도록 REPEATABLE READ로 읽는다(그사이 끝난 실행이 두 번 세어지거나 빠지지 않게).
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> daily(LocalDate from, LocalDate to) {
        Period p = period(from, to);
        Map<String, Map<String, Object>> agents = new LinkedHashMap<>();
        for (List<Map<String, Object>> rows : List.of(usage.countDaily(p.from(), p.until()), usage.sumDaily(p.from(), p.until()), usage.sumDailyReserved(p.from(), p.until())))
            for (Map<String, Object> r : rows) {
                boolean fake = ((Number) r.get("fake")).intValue() == 1;
                Map<String, Object> a = agents.computeIfAbsent(r.get("dt") + "/" + fake + "/" + r.get("agentCd"), k -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("dt", r.get("dt"));
                    m.put("fake", fake);
                    m.put("agentCd", r.get("agentCd"));
                    m.putAll(zero());
                    return m;
                });
                add(a, r);
            }
        LocalDateTime now = LocalDateTime.now(clock);
        Map<String, Object> real = zero(), fake = zero();
        Map<String, Map<String, Object>> days = new LinkedHashMap<>();
        for (LocalDate d = p.from().toLocalDate(); d.isBefore(p.until().toLocalDate()); d = d.plusDays(1)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("dt", d.toString());
            m.put("counting", !d.isBefore(now.toLocalDate()));
            m.put("real", zero());
            m.put("fake", zero());
            days.put(d.toString(), m);
        }
        for (Map<String, Object> a : agents.values()) {
            boolean test = (boolean) a.get("fake");
            @SuppressWarnings("unchecked") Map<String, Object> day = (Map<String, Object>) days.get(a.get("dt").toString()).get(test ? "fake" : "real");
            add(day, a);
            add(test ? fake : real, a);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("readAt", now);
        m.put("days", List.copyOf(days.values()));
        m.put("total", Map.of("real", real, "fake", fake));
        m.put("agents", List.copyOf(agents.values()));
        return m;
    }

    private static Map<String, Object> zero() {
        Map<String, Object> m = new LinkedHashMap<>();
        COUNTS.forEach(k -> m.put(k, 0L));
        AMOUNTS.forEach(k -> m.put(k, BigDecimal.ZERO));
        return m;
    }

    private static void add(Map<String, Object> to, Map<String, Object> from) {
        for (String k : COUNTS) if (from.get(k) instanceof Number n) to.merge(k, n.longValue(), (a, b) -> (long) a + (long) b);
        for (String k : AMOUNTS) if (from.containsKey(k)) to.merge(k, usd(from, k), (a, b) -> ((BigDecimal) a).add((BigDecimal) b));
    }

    private List<Map<String, Object>> budgets(Period today) {
        Map<String, BigDecimal> actual = new HashMap<>(), estimated = new HashMap<>(), reserved = new HashMap<>();
        for (Map<String, Object> b : usage.sumByBudget(today.from(), today.until())) for (String k : List.of((String) b.get("code"), "TOTAL")) {
            actual.merge(k, usd(b, "actualUsd"), BigDecimal::add);
            estimated.merge(k, usd(b, "estimatedUsd"), BigDecimal::add);
        }
        for (Map<String, Object> b : usage.sumReserved(today.from(), today.until())) for (String k : List.of((String) b.get("code"), "TOTAL")) reserved.merge(k, usd(b, "reservedUsd"), BigDecimal::add);
        List<Map<String, Object>> out = new ArrayList<>();
        LIMITS.forEach((code, key) -> {
            String v = mapper.findPolicyValue(key.group, key.code);
            BigDecimal limit = PolicyKey.check("DECIMAL", v, "0", null) == null ? new BigDecimal(v) : BigDecimal.ZERO;   // 읽을 수 없으면 접수도 받지 않는다
            BigDecimal a = actual.getOrDefault(code, BigDecimal.ZERO), e = estimated.getOrDefault(code, BigDecimal.ZERO), r = reserved.getOrDefault(code, BigDecimal.ZERO);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", code);
            m.put("limitUsd", limit);
            m.put("actualUsd", a);
            m.put("estimatedUsd", e);
            m.put("reservedUsd", r);
            m.put("remainingUsd", limit.subtract(a).subtract(e).subtract(r));
            out.add(m);
        });
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> runs(LocalDate from, LocalDate to, String agentCd, String status, int page, int size) {
        Period p = period(from, to);
        if (page < 1 || size < 1 || size > MAX_SIZE || agentCd != null && !agentCd.matches("[A-Z_]{1,50}") || status != null && !STATUS.contains(status)) throw invalid("조회 조건이 맞지 않습니다.");
        List<Map<String, Object>> items = usage.findRunList(p.from(), p.until(), agentCd, status, size, (long) (page - 1) * size);
        for (Map<String, Object> r : items) {
            r.remove("id");
            r.put("fake", "FAKE".equals(r.remove("vendorCd")));
            String code = (String) r.remove("failureCd");
            Object started = r.remove("startedAt");
            r.put("failure", code == null ? null : AiRunService.failure(code, started != null, true));
            r.put("reservedUsd", usd(r, "expected").subtract(usd(r, "actualUsd")).subtract(usd(r, "estimatedUsd")).max(BigDecimal.ZERO));
            r.remove("expected");
            r.putIfAbsent("finishedAt", null);
        }
        return Map.of("page", page, "size", size, "totalCnt", usage.countRunList(p.from(), p.until(), agentCd, status), "items", items);
    }

    private Period period(LocalDate from, LocalDate to) {
        LocalDate end = to == null ? LocalDate.now(clock) : to, start = from == null ? end.minusDays(6) : from;
        if (start.isAfter(end) || ChronoUnit.DAYS.between(start, end) >= MAX_DAYS) throw invalid("기간은 시작일부터 종료일까지 " + MAX_DAYS + "일 안에서 고릅니다.");
        return new Period(start.atStartOfDay(), end.plusDays(1).atStartOfDay());
    }

    private static BigDecimal usd(Map<String, Object> m, String key) { return m.get(key) instanceof BigDecimal d ? d : new BigDecimal(m.getOrDefault(key, 0).toString()); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.AI_INPUT_INVALID, m); }
}
