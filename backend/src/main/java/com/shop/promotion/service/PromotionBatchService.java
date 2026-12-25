package com.shop.promotion.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.batch.BatchScheduling;
import com.shop.batch.DailyChecks;
import com.shop.promotion.domain.PromotionRows.Coupon;
import com.shop.promotion.mapper.PromotionCheckMapper;
import com.shop.promotion.mapper.PromotionMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** 쿠폰 만료(매일 00:10)와 할인·쿠폰 매일 검증(매일 06:10). 작업 목록 BT-42 A */
@Service
public class PromotionBatchService {

    public static final String EXPIRE = "PRM_COUPON_EXPIRE", CHECK = "PRM_DAILY_CHECK";

    /** 데이터는 고치지 않고 어긋난 행만 알린다 */
    public static final List<String> RULES = List.of(
            "COUPON_HIST_VERSION",      // 이력 행 수 = 행 버전 + 1, 마지막 버전 = 행 버전
            "COUPON_HIST_CHAIN",        // 앞 이력의 다음 상태 = 뒤 이력의 이전 상태, 마지막 이력 = 지금 상태
            "COUPON_RESERVED_ORDER",    // 예약 쿠폰의 주문은 결제 대기
            "COUPON_USED_ORDER",        // 사용 쿠폰의 주문은 결제가 끝난 주문
            "COUPON_EXPIRE_MISSED",     // 어제까지 만료된 쿠폰이 사용 가능으로 남음
            "COUPON_REVOKE_MISSED",     // 발급분을 회수하기로 한 정책의 쿠폰이 사용 가능으로 남음
            "ISSUED_QTY_CHANGE",        // 발급 누계 = 발급 증감 합계
            "ISSUED_QTY_ROWS",          // 발급 누계 >= 남은 쿠폰 행 수
            "BUDGET_LEDGER_SUM",        // 예산 예약·사용 누계 = 원장 합계 (사용은 이월분을 더함)
            "BUDGET_RESERVED_ORDER",    // 결제 대기가 아닌 주문의 예산 예약이 풀리지 않음
            "APPROVAL_SELF",            // 등록자나 요청자가 직접 결재
            "APPROVAL_LAST_ROUND",      // 정책의 결재 상태 = 마지막 회차
            "BUNDLE_SHAPE");            // 함께 구매에만 묶음이 있고, 묶음은 둘 이상이며, 묶음마다 상품이 있음

    private final BatchRunner runner;
    private final DailyChecks checks;
    private final PromotionMapper mapper;
    private final PromotionCheckMapper checkMapper;
    private final CouponOrderService coupons;
    private final TransactionTemplate tx;

    public PromotionBatchService(BatchRunner runner, DailyChecks checks, PromotionMapper mapper, PromotionCheckMapper checkMapper, CouponOrderService coupons,
                                 PlatformTransactionManager tm) {
        this.runner = runner;
        this.checks = checks;
        this.mapper = mapper;
        this.checkMapper = checkMapper;
        this.coupons = coupons;
        this.tx = new TransactionTemplate(tm);
    }

    /** 쿠폰 1장 = 트랜잭션 1개. 만료가 지나면 이 배치 전에도 주문에서 쓸 수 없으므로, 늦게 돌아도 고객이 더 쓰지 못한다 */
    @Scheduled(cron = "${shop.batch.schedule.prm-coupon-expire:0 10 0 * * *}", zone = "Asia/Seoul")
    @BatchJob(EXPIRE)
    public BatchRunRow expire() {
        return runner.run(EXPIRE, ctx -> {
            LocalDateTime until = ctx.now();
            Coupon after = null;
            while (true) {
                List<Coupon> page = mapper.findExpirableCoupons(until, after, ctx.pageSize());
                if (page.isEmpty()) break;
                ctx.each(page, c -> "MEMBER_COUPON:" + c.memberCouponId, c -> tx.execute(s ->
                        coupons.expire(c.memberCouponId, ctx.runId(), ctx.now().truncatedTo(ChronoUnit.MICROS)) ? Outcome.SUCCESS : Outcome.SKIPPED));
                after = page.getLast();
                if (page.size() < ctx.pageSize()) break;
            }
        });
    }

    @Scheduled(cron = "${shop.batch.schedule.prm-daily-check:0 10 6 * * *}", scheduler = BatchScheduling.CHECK, zone = "Asia/Seoul")
    @BatchJob(CHECK)
    public BatchRunRow dailyCheck() {
        return runner.runCheck(CHECK, ctx -> {
            LocalDateTime now = ctx.now();
            checks.run(ctx, CHECK, "할인·쿠폰 매일 검증", RULES, r -> checkMapper.countCheck(r, now), (r, n) -> checkMapper.check(r, now, n), null);
        });
    }
}
