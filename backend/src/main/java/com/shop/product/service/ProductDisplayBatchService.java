package com.shop.product.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchScheduling;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.batch.DailyChecks;
import com.shop.product.mapper.ProductDisplayMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * 상품 공개 시작 PRD_DISPLAY_START (1분)와 상품 매일 검증 PRD_DAILY_CHECK (매일 05:10).
 * <ul>
 *   <li>공개 시작: 스타일 1개 = 트랜잭션 1개 (IM-173 A). 같은 잠금 안에서 이어서 판매 시작 시각이 된 스타일·컬러·SKU를 판매 중으로 (IM-715 A). 실패한 스타일만 되돌리고 실패 건에 남긴다.</li>
 *   <li>매일 검증: 1차 규칙 8개를 대조만 하고 고치지 않는다. 결과 요약 JSON의 checks에 규칙별 위반 건수와 행 최대 20개, 위반이 있으면 경고 로그 (IM-175 A).
 *       공통 도우미 DailyChecks로 옮기고 위반이 있으면 감시 알림 1건 (구현 IM-250 A·IM-252 A).</li>
 * </ul>
 */
@Service
public class ProductDisplayBatchService {

    public static final String DISPLAY_JOB = "PRD_DISPLAY_START";
    public static final String CHECK_JOB = "PRD_DAILY_CHECK";
    public static final List<String> RULES = List.of("STYLE_ONE_TO_ONE", "SELF_REFERENCE", "PRICE_CACHE", "SKU_OWNERSHIP",
            "DISPLAY_MISSING", "EXTENSION_SHAPE", "PARENT_STOPPED", "SUCCESSOR_LOOP", "SET_INCOMPLETE");

    /** 결과 요약에 적는 권고 행 수 상한 */
    static final int KOREAN_NOTICE_ROWS = 200;

    /** 한 스타일에서 한 일: 첫 공개와 판매 시작 (IM-715 A) */
    private record Done(DisplayPublisher.Published published, DisplayPublisher.SaleStarted sale) {}

    private final BatchRunner runner;
    private final ProductDisplayMapper mapper;
    private final DisplayPublisher publisher;
    private final TransactionTemplate tx;
    private final DailyChecks checks;

    public ProductDisplayBatchService(BatchRunner runner, ProductDisplayMapper mapper, DisplayPublisher publisher, PlatformTransactionManager tm,
                                      DailyChecks checks) {
        this.runner = runner;
        this.mapper = mapper;
        this.publisher = publisher;
        this.tx = new TransactionTemplate(tm);
        this.checks = checks;
    }

    @Scheduled(fixedDelayString = "${shop.batch.schedule.prd-display-start:PT1M}", initialDelayString = "PT55S")
    @BatchJob(DISPLAY_JOB)
    public BatchRunRow startDisplay() {
        return runner.run(DISPLAY_JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findDisplayTargets(ctx.now(), after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "STYLE:" + id, id -> {
                    Done d = tx.execute(s -> {
                        DisplayPublisher.Locked l = publisher.lock(id);
                        return l == null ? null : new Done(publisher.publish(l), publisher.startSale(l));
                    });
                    if (d == null || !d.published().any() && !d.sale().any()) return Outcome.SKIPPED;
                    DisplayPublisher.Published p = d.published();
                    if (d.sale().style()) ctx.count("sale_started_styles");
                    d.sale().colorIds().forEach(c -> ctx.count("sale_started_colors"));
                    d.sale().skuIds().forEach(k -> ctx.count("sale_started_skus"));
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

    @Scheduled(cron = "${shop.batch.schedule.prd-daily-check:0 10 5 * * *}", scheduler = BatchScheduling.CHECK, zone = "Asia/Seoul")
    @BatchJob(CHECK_JOB)
    public BatchRunRow dailyCheck() {
        return runner.runCheck(CHECK_JOB, ctx -> {
            // 권고 목록 (사이즈안내-1): 고객 화면은 영문인데 사이즈 안내가 한글인 SKU. 막거나 고치지 않고, 위반이 아니라 알림도 보내지 않는다
            mapper.findKoreanSizeNotices(ctx.now(), KOREAN_NOTICE_ROWS).forEach(r -> ctx.note("korean_size_notices", r));
            checks.run(ctx, CHECK_JOB, "상품 매일 검증", RULES, mapper::countCheck, mapper::check, null);
        });
    }
}
