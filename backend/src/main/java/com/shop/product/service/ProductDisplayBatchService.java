package com.shop.product.service;

import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.product.mapper.ProductDisplayMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 상품 공개 시작 PRD_DISPLAY_START (1분)와 상품 매일 검증 PRD_DAILY_CHECK (매일 05:10).
 * <ul>
 *   <li>공개 시작: 스타일 1개 = 트랜잭션 1개 (IM-173 A). 실패한 스타일만 되돌리고 실패 건에 남긴다.</li>
 *   <li>매일 검증: 1차 규칙 8개를 대조만 하고 고치지 않는다. 결과 요약 JSON의 checks에 규칙별 위반 건수와 행 최대 20개, 위반이 있으면 경고 로그 (IM-175 A).</li>
 * </ul>
 */
@Service
public class ProductDisplayBatchService {

    public static final String DISPLAY_JOB = "PRD_DISPLAY_START";
    public static final String CHECK_JOB = "PRD_DAILY_CHECK";
    public static final List<String> RULES = List.of("STYLE_ONE_TO_ONE", "SELF_REFERENCE", "PRICE_CACHE", "SKU_OWNERSHIP",
            "DISPLAY_MISSING", "EXTENSION_SHAPE", "PARENT_STOPPED", "SET_INCOMPLETE");
    static final int SAMPLE_MAX = 20;

    private static final Logger log = LoggerFactory.getLogger(ProductDisplayBatchService.class);

    private final BatchRunner runner;
    private final ProductDisplayMapper mapper;
    private final DisplayPublisher publisher;
    private final TransactionTemplate tx;

    public ProductDisplayBatchService(BatchRunner runner, ProductDisplayMapper mapper, DisplayPublisher publisher, PlatformTransactionManager tm) {
        this.runner = runner;
        this.mapper = mapper;
        this.publisher = publisher;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(fixedDelayString = "${shop.batch.schedule.prd-display-start:PT1M}", initialDelayString = "PT55S")
    public BatchRunRow startDisplay() {
        return runner.run(DISPLAY_JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findDisplayTargets(ctx.now(), after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "STYLE:" + id, id -> {
                    DisplayPublisher.Published p = tx.execute(s -> {
                        DisplayPublisher.Locked l = publisher.lock(id);
                        return l == null ? null : publisher.publish(l);
                    });
                    if (p == null || !p.any()) return Outcome.SKIPPED;
                    if (p.style()) ctx.count("styles");
                    p.colorIds().forEach(c -> ctx.count("colors"));
                    p.skuIds().forEach(k -> ctx.count("sku_schedules"));
                    for (int i = 0; i < p.histRows(); i++) ctx.count("hist_rows");
                    return Outcome.SUCCESS;
                });
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
        });
    }

    @Scheduled(cron = "${shop.batch.schedule.prd-daily-check:0 10 5 * * *}", zone = "Asia/Seoul")
    public BatchRunRow dailyCheck() {
        return runner.run(CHECK_JOB, ctx -> ctx.each(RULES, r -> "RULE:" + r, rule -> {
            long n = mapper.countCheck(rule);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("rule", rule);
            item.put("violations", n);
            if (n > 0) {
                List<String> rows = mapper.check(rule, SAMPLE_MAX);
                item.put("rows", rows);
                log.warn("상품 매일 검증 위반 {} {}건: {}", rule, n, rows);
                ctx.count("rules_violated");
            }
            ctx.note("checks", item);
            return Outcome.SUCCESS;
        }));
    }
}
