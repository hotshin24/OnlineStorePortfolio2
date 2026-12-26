package com.shop.ops;

import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.run.AiEngine;
import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.ops.OpsReader.Reading;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 관제 (구현 IM-1054). 실행 기록(SYS_AI_*)을 읽기만 한다. 기간 합계와 비용 분석은 사용량 화면(/api/admin/ai/usage)이 하고 여기는 지금과 실행 한 건만 본다.
 */
@Service
public class AiOpsService {

    /** 한 대화에서 보일 회차 */
    private static final int TURN_MAX = 20;
    static final int ACTIVE_MAX = 100, ENDED_MAX = 20;
    private static final Duration NOW_KEEP = Duration.ofSeconds(2), TODAY_KEEP = Duration.ofSeconds(10);

    private final OpsMapper mapper;
    private final OpsReader reader;
    private final AiEngine engine;
    private final PolicyValues policies;
    private final Clock clock;

    public AiOpsService(OpsMapper mapper, OpsReader reader, AiEngine engine, PolicyValues policies, Clock clock) {
        this.mapper = mapper;
        this.reader = reader;
        this.engine = engine;
        this.policies = policies;
        this.clock = clock;
    }

    public Map<String, Object> now() {
        Reading<Map<String, Object>> runs = reader.read("ai.now", NOW_KEEP, () -> {
            LocalDateTime now = LocalDateTime.now(clock);
            return Map.of("active", clean(mapper.findActiveRuns(now, ACTIVE_MAX)), "ended", clean(mapper.findEndedRuns(now.minusDays(1), ENDED_MAX)));
        });
        Reading<Map<String, Object>> today = reader.read("ai.today", TODAY_KEEP, this::today);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("respondedAt", LocalDateTime.now(clock));   // engine은 이 순간의 메모리 값, runs와 today는 각자의 readAt에 DB에서 읽은 값
        m.put("enabled", !engine.definitions().isEmpty());
        m.put("engine", engineLoad());
        m.put("runs", runs);
        m.put("today", today);
        return m;
    }

    /** 이 서버의 메모리 값. 서버가 여럿이면 그 가운데 하나만 보인다 */
    private Map<String, Object> engineLoad() {
        AiEngine.Load l = engine.load();
        AiEngineLimits limits = AiEngineLimits.initial();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("running", l.runs());
        m.put("runningMax", limits.realtime().running() + limits.background().running());
        m.put("modelCalls", l.modelCalls());
        m.put("modelCallsMax", limits.maxModelCalls());
        m.put("dbAccesses", l.dbAccesses());
        m.put("dbAccessesMax", limits.maxDbAccess());
        return m;
    }

    private Map<String, Object> today() {
        LocalDateTime since = LocalDate.now(clock).atStartOfDay();
        List<Map<String, Object>> budgets = new ArrayList<>();
        BigDecimal settled = BigDecimal.ZERO, reserved = BigDecimal.ZERO;
        for (Map<String, Object> b : mapper.sumSpent(since)) {
            settled = settled.add((BigDecimal) b.get("settledUsd"));
            reserved = reserved.add((BigDecimal) b.get("reservedUsd"));
            budgets.add(b);
        }
        BigDecimal limit = new BigDecimal(policies.text(PolicyKey.AI_DAILY_COST_LIMIT));
        Map<String, Object> m = new LinkedHashMap<>();
        List<Map<String, Object>> statuses = mapper.countRunsByStatus(since);
        statuses.forEach(x -> flag(x, "test"));
        m.put("statuses", statuses);
        m.put("notJoined", mapper.countNotJoined(since));
        m.put("calls", mapper.sumCalls(since));
        m.put("budgets", budgets);
        m.put("limitUsd", limit);
        m.put("settledUsd", settled);
        m.put("reservedUsd", reserved);
        m.put("remainingUsd", limit.subtract(settled).subtract(reserved));
        return m;
    }

    @SuppressWarnings("unchecked")
    /** 실행 한 건과 자식들의 모델·도구 호출을 부른 차례로. 자식의 번호로 물으면 그 자식만 */
    public Reading<Map<String, Object>> run(String runNo) {
        if (!runNo.matches("[0-9A-Za-z-]{1,40}")) throw notFound();
        Reading<Map<String, Object>> r = reader.once(() -> {
            List<Map<String, Object>> tree = mapper.findRunTree(runNo);
            if (tree.isEmpty()) return Map.of();
            List<Long> ids = tree.stream().map(x -> (Long) x.get("id")).toList();
            Map<Object, List<Map<String, Object>>> calls = new HashMap<>();
            for (List<Map<String, Object>> l : List.of(mapper.findModelCalls(ids), mapper.findToolCalls(ids))) for (Map<String, Object> c : l) {
                c.put("durationMs", between(c.get("startedAt"), c.get("endedAt")));
                flag(c, "usageVerified");
                flag(c, "truncated");
                calls.computeIfAbsent(c.remove("runId"), k -> new ArrayList<>()).add(c);
            }
            for (Map<String, Object> x : tree) {
                List<Map<String, Object>> mine = calls.getOrDefault(x.get("id"), new ArrayList<>());
                mine.sort(Comparator.comparingInt(c -> ((Number) c.get("sn")).intValue()));
                x.put("queueMs", between(x.get("acceptedAt"), x.get("startedAt")));
                x.put("durationMs", between(x.get("startedAt"), x.get("endedAt")));
                x.put("calls", mine);
                x.put("times", times(mine));
                if (tree.size() == 1 || x != tree.getFirst()) x.put("reading", com.shop.ai.run.AiReading.of((String) x.get("status"), mine.stream().filter(c -> "TOOL".equals(c.get("kind"))).map(c -> new com.shop.ai.run.AiReading.Call(((Number) c.get("sn")).intValue(), (String) c.get("toolCd"), (String) c.get("status"),
                        (String) c.get("rejectionCd"), (String) c.get("failureCd"), c.get("resultCnt") == null ? null : ((Number) c.get("resultCnt")).intValue(), (String) c.remove("scopeJson"))).toList()));   // 회의실 화면과 같은 규칙 (HX-32)
            }
            calls.values().forEach(l -> l.forEach(c -> c.remove("scopeJson")));   // 총괄의 것
            tree.forEach(x -> x.put("usage", usage((List<Map<String, Object>>) x.get("calls"))));
            Map<String, Object> total = usage(calls.values().stream().flatMap(List::stream).toList());   // 부모와 자식의 호출을 한 번씩
            clean(tree);
            List<Map<String, Object>> turns = mapper.findTurns(runNo, TURN_MAX);
            turns.forEach(t -> { t.put("durationMs", between(t.get("startedAt"), t.get("endedAt"))); flag(t, "fake"); });
            return Map.of("run", tree.getFirst(), "children", tree.subList(1, tree.size()), "total", total, "turns", turns);
        });
        if (r.value() != null && r.value().isEmpty()) throw notFound();
        return r;
    }

    /**
     * 시간을 넷으로: 허가를 기다림, 모델, 도구, 그리고 전체(durationMs). 끝난 호출만 더한다. 도구 여러 개가 함께 돌면 합이 전체보다 길 수 있고,
     * 저장과 답 검사 시간은 어디에도 들지 않으므로 셋을 더해 전체와 맞추지 않는다.
     */
    static Map<String, Object> times(List<Map<String, Object>> calls) {
        long wait = 0, model = 0, tool = 0;
        int open = 0;
        for (Map<String, Object> c : calls) {
            if (c.get("durationMs") == null) {
                open++;
                continue;
            }
            long d = (Long) c.get("durationMs");
            if ("TOOL".equals(c.get("kind"))) tool += d;
            else {
                long w = Math.min(((Number) c.get("waitMs")).longValue(), d);
                wait += w;
                model += d - w;
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("permitWaitMs", wait);
        m.put("modelMs", model);
        m.put("toolMs", tool);
        m.put("openCallCnt", open);
        return m;
    }

    /** 자기 호출만 더한 값. 부모의 값에 자식 것을 더하지 않는다 */
    private static Map<String, Object> usage(List<Map<String, Object>> calls) {
        long input = 0, output = 0;
        int model = 0, tool = 0;
        BigDecimal cost = BigDecimal.ZERO;
        for (Map<String, Object> c : calls) {
            if ("TOOL".equals(c.get("kind"))) {
                tool++;
                continue;
            }
            model++;
            input += ((Number) c.get("inputTokens")).longValue();
            output += ((Number) c.get("outputTokens")).longValue();
            cost = cost.add((BigDecimal) c.get("costUsd"));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("modelCallCnt", model);
        m.put("toolCallCnt", tool);
        m.put("inputTokens", input);
        m.put("outputTokens", output);
        m.put("costUsd", cost);
        return m;
    }

    /** DB 안의 번호를 빼고, 가짜 모델인지를 적는다 */
    private static List<Map<String, Object>> clean(List<Map<String, Object>> runs) {
        for (Map<String, Object> r : runs) {
            r.remove("id");
            r.put("fake", "FAKE".equals(r.remove("vendorCd")));
            flag(r, "overdue");
        }
        return runs;
    }

    private static void flag(Map<String, Object> m, String key) { if (m.get(key) instanceof Number n) m.put(key, n.intValue() == 1); }

    /** 아직 끝나지 않았으면 null */
    private static Long between(Object from, Object to) { return from instanceof LocalDateTime a && to instanceof LocalDateTime b ? Duration.between(a, b).toMillis() : null; }

    private static BusinessException notFound() { return new BusinessException(ErrorCode.AI_NOT_FOUND, "없는 AI 실행입니다."); }
}
