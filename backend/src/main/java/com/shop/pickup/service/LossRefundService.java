package com.shop.pickup.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.claim.mapper.LostClaimMapper;
import com.shop.claim.mapper.LostClaimMapper.Case;
import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.time.BusinessCalendar;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.order.service.LostClaimService;
import com.shop.pickup.rule.LossRefundRules;
import com.shop.pickup.rule.LossRefundRules.Action;
import com.shop.pickup.rule.LossRefundRules.Decision;
import com.shop.pickup.rule.LossRefundRules.Facts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 오지 않은 반품 상품을 회사가 먼저 환불하거나 심사로 보낸다 CLM_LOSS_REFUND (앱 배치, 매일 09:40, 클레임 CL-234 A). 신청 상품 1개 = 트랜잭션 1개.
 * <ul>
 *   <li>저절로 하는 환불과 보류는 shop.claim.loss-refund-enabled가 켜져 있을 때만 한다. 기본은 꺼짐이다.</li>
 *   <li>심사 목표일을 넘긴 상품은 켜져 있지 않아도 담당자와 승인 권한자에게 날마다 알린다. 심사로 간 것이 끝없이 기다리지 않게 한다.</li>
 *   <li>잠금은 주문 → 주문 상품 → 신청 → 회수 순이고, 잠근 뒤 값을 다시 읽는다. 도중에 멈춰도 끝난 상품은 이력이 있어 다음 실행이 다시 고르지 않는다.</li>
 * </ul>
 * PG에는 이 배치가 요청하지 않는다. 환불 요청만 저장하고, 보내기와 다시 묻기는 다른 환불과 같은 처리기가 한다.
 */
@Service
public class LossRefundService {

    public static final String JOB = "CLM_LOSS_REFUND";
    private static final int LISTED = 10;

    private final BatchRunner runner;
    private final LostClaimMapper mapper;
    private final LostClaimService lost;
    private final PickupLocks locks;
    private final BusinessCalendar calendar;
    private final NotificationService notifications;
    private final PolicyValues policy;
    private final TransactionTemplate tx;
    private final boolean enabled;

    public LossRefundService(BatchRunner runner, LostClaimMapper mapper, LostClaimService lost, PickupLocks locks, BusinessCalendar calendar, NotificationService notifications,
                             PolicyValues policy, PlatformTransactionManager tm, @Value("${shop.claim.loss-refund-enabled:false}") boolean enabled) {
        this.runner = runner;
        this.mapper = mapper;
        this.lost = lost;
        this.locks = locks;
        this.calendar = calendar;
        this.notifications = notifications;
        this.policy = policy;
        this.tx = new TransactionTemplate(tm);
        this.enabled = enabled;
    }

    @Scheduled(cron = "${shop.batch.schedule.clm-loss-refund:0 40 9 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow refundLosses() {
        return runner.run(JOB, this::run);
    }

    private void run(BatchContext ctx) {
        LocalDateTime now = ctx.now();
        Map<Action, Integer> done = new EnumMap<>(Action.class);
        if (enabled)
            ctx.each(mapper.findLossCandidates(), id -> "CLAIM_ITEM:" + id, id -> {
                Action a = tx.execute(t -> one(id, now));
                done.merge(a, 1, Integer::sum);
                return a == Action.WAIT ? Outcome.SKIPPED : Outcome.SUCCESS;
            });
        List<Map<String, Object>> overdue = lost.overdue(now.toLocalDate());
        Map<String, Object> note = new LinkedHashMap<>();
        note.put("enabled", enabled);
        for (Action a : Action.values()) note.put(a.name().toLowerCase(), done.getOrDefault(a, 0));
        note.put("review_overdue", overdue.size());
        ctx.note("loss_refund", note);
        if (!overdue.isEmpty()) alert(ctx, now.toLocalDate(), overdue);
    }

    Action one(long claimItemId, LocalDateTime now) {
        Case c = lost.lockForAuto(claimItemId);
        if (c == null || !"APPROVED".equals(c.claimStatusCd) || !"PENDING".equals(c.itemResultCd)) return Action.WAIT;
        locks.byRequest(c.pickupRequestId, true);   // 창고가 세거나 택배사 이벤트를 반영하는 중이면 끝난 뒤의 값을 본다
        c = mapper.find(claimItemId);
        LocalDate due = c.knownAt == null ? null : calendar.plusBusinessDays(c.knownAt.toLocalDate(), policy.number(PolicyKey.CLAIM_LOSS_REFUND_DUE_BUSINESS_DAYS));
        Facts f = new Facts(LostClaimService.missing(c), c.approvedQty >= c.arrivedQty, "PICKUP_COMPLETED".equals(c.pickupRequestStatusCd), c.openCnt, c.lostQty, due,
                c.lostQty > 0 && c.unrecordedCnt == 0, c.correctedCnt > 0, c.splitCnt > 0,
                mapper.countPriorLosses(c.claimId, now.minusMonths(policy.number(PolicyKey.CLAIM_LOSS_REPEAT_PERIOD_MONTHS))), mapper.lossAmount(c.claimId));
        Decision d = LossRefundRules.decide(f, now.toLocalDate(), policy.number(PolicyKey.CLAIM_LOSS_REPEAT_HOLD_COUNT), policy.number(PolicyKey.CLAIM_LOSS_AUTO_REFUND_MAX_AMT));
        switch (d.action()) {
            case REFUND -> lost.autoRefund(c, due);
            case HOLD -> lost.hold(c, d.holds().stream().map(Enum::name).toList(), d.holds().stream().map(h -> h.label).collect(Collectors.joining(". ")));
            case WAIT -> { }
        }
        return d.action();
    }

    /** 담당자(출고 쓰기)와 상위 담당자(출고 승인)에게 하루 한 통 */
    private void alert(BatchContext ctx, LocalDate today, List<Map<String, Object>> rows) {
        TreeSet<Long> to = new TreeSet<>(notifications.activeAdminsWithPermission("DLV_SHIPMENT", "WRITE"));
        to.addAll(notifications.activeAdminsWithPermission("DLV_SHIPMENT", "APPROVE"));
        Map<String, String> vars = Map.of("기한지남건수", Integer.toString(rows.size()), "가장오래된목표일", rows.stream().map(r -> r.get("TARGET_DT").toString()).min(String::compareTo).orElseThrow(),
                "목록", rows.stream().limit(LISTED).map(r -> r.get("CLAIM_NO") + " " + r.get("MISSING_QTY") + "개").collect(Collectors.joining(", ")) + (rows.size() > LISTED ? " 외 " + (rows.size() - LISTED) + "건" : ""));
        String day = today.format(DateTimeFormatter.BASIC_ISO_DATE);
        ctx.each(List.copyOf(to), a -> "ADMIN:" + a, a -> {
            tx.executeWithoutResult(s -> notifications.request(NotificationType.CLM_DEADLINE_ALERT, Recipient.admin(a), NotificationType.CLM_DEADLINE_ALERT.name() + ":LOSS_REVIEW:" + day + ":" + a, null, null, vars));
            return Outcome.SUCCESS;
        });
    }
}
