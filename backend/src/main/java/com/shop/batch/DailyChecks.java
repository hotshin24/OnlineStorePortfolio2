package com.shop.batch;

import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.ToLongFunction;
import java.util.stream.Stream;

/**
 * 매일 검증 공통 도우미 (구현 IM-250 A). 규칙은 도메인마다 규칙 이름 목록과 매퍼 SQL(위반 수 세기, 표본 키)로 둔다.
 * <ul>
 *   <li>규칙마다 대상 1건: 위반 수와 표본(최대 20)을 결과 요약 checks에 남기고, 위반이 있으면 경고 로그 (IM-175 A와 같음).</li>
 *   <li>데이터는 고치지 않는다. 정의서가 "예외로 올림"이라고 적은 규칙의 표시는 도메인 서비스가 onViolation으로 한다 (IM-251 A).</li>
 *   <li>위반 규칙이 하나라도 있으면 실행 상태는 성공 그대로, 감시 알림 종류로 받는 사람에게 실행 1번에 1건 (IM-252 A).</li>
 * </ul>
 */
@Component
public class DailyChecks {

    public static final int SAMPLE_MAX = 20;
    /** 규칙 하나의 결과 */
    public static final String PASSED = "PASSED", VIOLATED = "VIOLATED", UNVERIFIED = "UNVERIFIED";
    private static final Logger log = LoggerFactory.getLogger(DailyChecks.class);

    /** 위반이 있는 규칙을 처리하는 도메인 쪽 동작 (표시 등). 돌려준 수는 결과 요약 marked에 */
    public interface OnViolation {
        int apply(String rule);
    }

    private final BatchMapper batchMapper;
    private final BatchAlerts alerts;
    private final TransactionTemplate tx;
    private final SumChecks sums;

    public DailyChecks(BatchMapper batchMapper, BatchAlerts alerts, PlatformTransactionManager tm, SumChecks sums) {
        this.sums = sums;
        this.batchMapper = batchMapper;
        this.alerts = alerts;
        this.tx = new TransactionTemplate(tm);
    }

    /**
     * 규칙 전부를 대조하고 위반 알림까지. 위반 규칙 수를 돌려준다.
     * 결과 요약 checks에는 규칙이 모두 있고 상태가 셋이다: PASSED 끝까지 보고 0건, VIOLATED 위반 있음, UNVERIFIED 보지 못함(오류, 중단, 차례가 오지 않음).
     * 처음에 모두 UNVERIFIED로 적어 두고 끝낸 규칙만 바꾼다. 앱이 갑자기 꺼져도 보지 못한 규칙이 통과로 보이지 않고, 앞에서 찾은 위반은 남는다 (STB-56)
     */
    public int run(BatchContext ctx, String jobCd, String label, List<String> rules, ToLongFunction<String> count,
                   BiFunction<String, Integer, List<String>> sample, OnViolation onViolation) {
        return run(ctx, jobCd, label, rules, count, sample, onViolation, List.of());
    }

    /** @param sumRules 이어서 볼 합계 규칙 (STB-52). 위반을 기록하고 알리기만 하고 행에 표시하지 않는다 */
    public int run(BatchContext ctx, String jobCd, String label, List<String> rules, ToLongFunction<String> count,
                   BiFunction<String, Integer, List<String>> sample, OnViolation onViolation, List<SumChecks.Rule> sumRules) {
        Map<String, Map<String, Object>> items = new LinkedHashMap<>();
        for (String rule : Stream.concat(rules.stream(), sumRules.stream().map(SumChecks.Rule::code)).toList()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("rule", rule);
            item.put("status", UNVERIFIED);
            items.put(rule, item);
            ctx.note("checks", item);
        }
        ctx.progress();
        Map<String, Long> violated = new LinkedHashMap<>();
        try {
            ctx.each(rules, r -> "RULE:" + r, rule -> {
                Map<String, Object> item = items.get(rule);
                try {
                    long n = count.applyAsLong(rule);
                    item.put("violations", n);
                    item.put("status", n > 0 ? VIOLATED : PASSED);
                    if (n == 0) return Outcome.SUCCESS;
                    violated.put(rule, n);   // 표본이나 표시가 실패해도 찾은 위반은 남긴다
                    ctx.count("rules_violated");
                    List<String> rows = sample.apply(rule, SAMPLE_MAX);
                    item.put("rows", rows);
                    log.warn("{} 위반 {} {}건: {}", label, rule, n, rows);
                    int marked = onViolation == null ? 0 : onViolation.apply(rule);
                    if (marked > 0) item.put("marked", marked);
                    return Outcome.SUCCESS;
                } catch (RuntimeException e) {
                    item.put("error", e.getClass().getSimpleName());
                    throw e;
                }
            });
            ctx.each(sumRules, r -> "RULE:" + r.code(), rule -> {
                Map<String, Object> item = items.get(rule.code());
                long n = sums.check(ctx, rule, item);
                if (n > 0) {
                    violated.put(rule.code(), n);
                    ctx.count("rules_violated");
                    log.warn("{} 위반 {} {}건: {}", label, rule.code(), n, item.get("rows"));
                }
                return UNVERIFIED.equals(item.get("status")) ? Outcome.failed(UNVERIFIED) : Outcome.SUCCESS;
            });
        } finally {   // 도중에 멈춰도 이미 찾은 위반은 알린다
            items.values().stream().filter(i -> UNVERIFIED.equals(i.get("status"))).forEach(i -> ctx.count("rules_unverified"));
            if (!violated.isEmpty()) alert(ctx, jobCd, violated);
        }
        return violated.size();
    }

    private void alert(BatchContext ctx, String jobCd, Map<String, Long> violated) {
        BatchJobRow job = batchMapper.findJob(jobCd);
        long total = violated.values().stream().mapToLong(Long::longValue).sum();
        String detail = "위반 규칙 " + violated.size() + "개, " + total + "건: " + String.join(", ", violated.keySet());
        Integer sent = tx.execute(s -> alerts.send(job.batchJobId, jobCd, BatchAlerts.CHECK_VIOLATION, Long.toString(ctx.runId()), ctx.runId(), detail));
        if (sent != null && sent > 0) ctx.count("alerts");
    }
}
