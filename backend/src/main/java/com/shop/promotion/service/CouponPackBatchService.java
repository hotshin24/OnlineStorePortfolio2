package com.shop.promotion.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.web.BusinessException;
import com.shop.promotion.domain.PackRows.Candidate;
import com.shop.promotion.domain.PackRows.Item;
import com.shop.promotion.mapper.CouponPackMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 쿠폰팩 발급 (확정설계 13-2). 매일 돌며 등급 월 팩은 그 달 1일분을, 가입·첫 구매 팩은 발급일이 된 회원을 찾는다.
 * 하루 멈춰도 다음 날 채운다: 발급일이 지난 7일[제안] 안이고 아직 받지 않은 회원까지. 회원 한 명 = 트랜잭션 1개라 한 명이 안 돼도 나머지는 받는다
 */
@Service
public class CouponPackBatchService {

    public static final String ISSUE = "PRM_COUPON_PACK_ISSUE";
    static final int CATCH_UP_DAYS = 7;

    private final BatchRunner runner;
    private final CouponPackMapper mapper;
    private final CouponIssueService issue;

    public CouponPackBatchService(BatchRunner runner, CouponPackMapper mapper, CouponIssueService issue) {
        this.runner = runner;
        this.mapper = mapper;
        this.issue = issue;
    }

    private interface Finder {
        List<Candidate> find(long after, int size);
    }

    @Scheduled(cron = "${shop.batch.schedule.prm-coupon-pack-issue:0 30 0 * * *}", zone = "Asia/Seoul")
    @BatchJob(ISSUE)
    public BatchRunRow issue() {
        return runner.run(ISSUE, ctx -> {
            LocalDate today = ctx.now().toLocalDate(), month = today.withDayOfMonth(1);
            // 등급 월 팩: 1일에서 7일이 지나면 그 달은 더 주지 않는다
            if (!month.isBefore(today.minusDays(CATCH_UP_DAYS))) {
                String keyMonth = month.format(DateTimeFormatter.ofPattern("yyyyMM"));
                for (Item i : mapper.findIssuableItems("GRADE_MONTHLY", month, month))
                    each(ctx, i, "GRADE_COUPON_PACK", "PACK", keyMonth, (after, size) -> mapper.findGradeCandidates(i, month, keyMonth, after, size));
            }
            for (String type : List.of("JOIN", "FIRST_PURCHASE")) for (Item i : mapper.findIssuableItems(type, today.minusDays(CATCH_UP_DAYS), today)) {
                // 기준일에 유효한 구성만 (13-2). 발급일 = 기준일 + 지연
                LocalDate from = later(today.minusDays(CATCH_UP_DAYS + i.issueDelayDayCnt), i.applyStartDt), to = today.minusDays(i.issueDelayDayCnt);
                if (i.applyEndDt != null && i.applyEndDt.isBefore(to)) to = i.applyEndDt;
                if (to.isBefore(from)) continue;
                var a = from.atStartOfDay();
                var b = to.plusDays(1).atStartOfDay();
                each(ctx, i, type, type, "ONCE", "JOIN".equals(type) ? (after, size) -> mapper.findJoinCandidates(i, a, b, after, size)
                        : (after, size) -> mapper.findFirstPurchaseCandidates(i, a, b, after, size));
            }
        });
    }

    private void each(BatchRunner.BatchContext ctx, Item i, String route, String keyRoute, String keyPeriod, Finder finder) {
        long after = 0;
        while (true) {
            List<Candidate> page = finder.find(after, ctx.pageSize());
            if (page.isEmpty()) return;
            ctx.each(page, m -> "COUPON_PACK_ITEM:" + i.couponPackItemId + ":MEMBER:" + m.memberId, m -> {
                try {
                    int n = issue.issuePack(i, m, route, keyRoute, keyPeriod, ctx.runId());
                    if (n == 0) return Outcome.SKIPPED;
                    for (int k = 0; k < n; k++) ctx.count("issued");
                    return Outcome.SUCCESS;
                } catch (BusinessException e) {   // 조건이 안 되는 회원은 실패가 아니다. 까닭마다 몇 명인지만 결과에 남긴다
                    ctx.count("not_issued_" + e.code().name().toLowerCase(java.util.Locale.ROOT));
                    return Outcome.SKIPPED;
                }
            });
            after = page.getLast().memberId;
            if (page.size() < ctx.pageSize()) return;
        }
    }

    private static LocalDate later(LocalDate a, LocalDate b) { return a.isAfter(b) ? a : b; }
}
