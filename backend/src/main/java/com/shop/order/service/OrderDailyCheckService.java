package com.shop.order.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchScheduling;
import com.shop.batch.DailyChecks;
import com.shop.batch.SumChecks;
import com.shop.order.mapper.OrderCheckMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Stream;

/**
 * 주문 매일 검증 ORD_DAILY_CHECK (매일 05:20, 구현 IM-248 A·IM-250 A). DDL 구현 목록의 주문 매일 검증 17개 문장을 규칙 15개로 대조하고, 탈퇴 회원 주문의 분리 보관 누락(구현 IM-865 A)과 2차의 할인 합계, 쿠폰 상태, 결제 수단 할인의 조건(DISCOUNT_SUM, COUPON_STATE, PAYMENT_CONDITION)을 더 본다
 * 주문 상품과 상태 이력을 처음부터 끝까지 읽는 세 규칙은 한 문장이 조회 한도를 넘어 {@link SumChecks#ORDER}에서 주문 상품 번호로 나눠 전부 본다 (STB-30 C).
 * (회원·비회원 상세 두 문장은 한 규칙, 주문 부가 정보 문장은 그 테이블이 2차라 뒤로). 데이터는 고치지 않는다 (IM-251 A).
 */
@Service
public class OrderDailyCheckService {

    public static final String JOB = "ORD_DAILY_CHECK";
    public static final List<String> RULES = List.of("GRADE_FREE_SHIPPING_REASON", "ORDER_DETAIL_MISSING", "MEMBER_DETAIL_MATCH",
            "CONTENT_CONFIRMED_MISSING", "CONTENT_CONFIRMED_AFTER_PAYMENT", "REMOTE_AREA_FEE", "RECIPIENT_REQUIRED", "GRADE_DISCOUNT_SUM",
            "ITEM_PAYMENT_AMT", "ITEM_DETAIL_MISSING", "CART_COUPON_SAME", "DISCOUNT_SUM", "PAYMENT_CONDITION", "COUPON_STATE", "ORDER_POINT_USE", "ORDER_POINT_RESTORE", "ORDER_POINT_EARN", "EMPLOYEE_DISCOUNT_SUM", "EMPLOYEE_LIMIT_BALANCE", "WITHDRAWN_ORDER_PII", "CONFIRMED_WITH_OPEN_CLAIM", "CONFIRM_OVERDUE",
            "STATUS_CURRENT");

    /** 문장 하나로 견주지 못해 자바로 계산하는 규칙 (STB-53) */
    public static final List<String> COMPUTED_RULES = List.of(ReturnRefundBreakdown.RULE);

    private final ReturnRefundBreakdown returns;
    private final BatchRunner runner;
    private final DailyChecks checks;
    private final OrderCheckMapper mapper;

    public OrderDailyCheckService(BatchRunner runner, DailyChecks checks, OrderCheckMapper mapper, ReturnRefundBreakdown returns) {
        this.returns = returns;
        this.runner = runner;
        this.checks = checks;
        this.mapper = mapper;
    }

    @Scheduled(cron = "${shop.batch.schedule.ord-daily-check:0 20 5 * * *}", scheduler = BatchScheduling.CHECK, zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow dailyCheck() {
        return runner.runCheck(JOB, ctx -> checks.run(ctx, JOB, "주문 매일 검증", Stream.concat(RULES.stream(), COMPUTED_RULES.stream()).toList(), this::count, this::sample, null, SumChecks.ORDER));
    }

    private long count(String rule) { return COMPUTED_RULES.contains(rule) ? returns.violations().size() : mapper.countCheck(rule); }

    private List<String> sample(String rule, int max) { return COMPUTED_RULES.contains(rule) ? returns.violations().stream().limit(max).toList() : mapper.check(rule, max); }
}
