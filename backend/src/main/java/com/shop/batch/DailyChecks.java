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
    private static final Logger log = LoggerFactory.getLogger(DailyChecks.class);

    /** 위반이 있는 규칙을 처리하는 도메인 쪽 동작 (표시 등). 돌려준 수는 결과 요약 marked에 */
    public interface OnViolation {
        int apply(String rule);
    }

    private final BatchMapper batchMapper;
    private final BatchAlerts alerts;
    private final TransactionTemplate tx;

    public DailyChecks(BatchMapper batchMapper, BatchAlerts alerts, PlatformTransactionManager tm) {
        this.batchMapper = batchMapper;
        this.alerts = alerts;
        this.tx = new TransactionTemplate(tm);
    }

    /** 규칙 전부를 대조하고 위반 알림까지. 위반 규칙 수를 돌려준다 */
    public int run(BatchContext ctx, String jobCd, String label, List<String> rules, ToLongFunction<String> count,
                   BiFunction<String, Integer, List<String>> sample, OnViolation onViolation) {
        Map<String, Long> violated = new LinkedHashMap<>();
        try {
            ctx.each(rules, r -> "RULE:" + r, rule -> {
                long n = count.applyAsLong(rule);
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("rule", rule);
                item.put("violations", n);
                if (n > 0) {
                    List<String> rows = sample.apply(rule, SAMPLE_MAX);
                    item.put("rows", rows);
                    if (onViolation != null) {
                        int marked = onViolation.apply(rule);
                        if (marked > 0) item.put("marked", marked);
                    }
                    log.warn("{} 위반 {} {}건: {}", label, rule, n, rows);
                    ctx.count("rules_violated");
                    violated.put(rule, n);
                }
                ctx.note("checks", item);
                return Outcome.SUCCESS;
            });
        } finally {   // 도중에 멈춰도 이미 찾은 위반은 알린다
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
