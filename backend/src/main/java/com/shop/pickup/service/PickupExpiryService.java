package com.shop.pickup.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.claim.service.ReturnRequestService;
import com.shop.member.service.MemberLockSupport;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.pickup.domain.PickupRows.Pickup;
import com.shop.pickup.domain.PickupRows.Request;
import com.shop.pickup.mapper.PickupExpiryMapper;
import com.shop.pickup.mapper.PickupExpiryMapper.Candidate;
import com.shop.pickup.mapper.PickupMapper;
import com.shop.pickup.rule.PickupExpiryRules;
import com.shop.pickup.rule.PickupExpiryRules.Action;
import com.shop.pickup.rule.PickupExpiryRules.Facts;
import com.shop.pickup.rule.PickupWaybillState;
import com.shop.pickup.service.PickupLocks.Locked;
import com.shop.pickup.service.PickupSync.Cause;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 회수 기한이 지난 반품 신청의 안내와 자동 철회 CLM_AUTO_WITHDRAW (앱 배치 1시간마다, 배치 BT-38 A, 클레임 CL-216 A). 신청 1건 = 트랜잭션 1개.
 * 잠금은 회원(공유) → 주문 → 주문 상품 상세 → 클레임 → 회수 순이고, 잠근 뒤 상태를 다시 본다. 그래서 그사이 기사가 가져간 회수는 끝내지 않는다.
 * 끝난 접수만 있는 신청을 끝내므로 택배사에 취소를 보낼 송장이 없다.
 */
@Service
public class PickupExpiryService {

    public static final String JOB = "CLM_AUTO_WITHDRAW";
    /** 기한이 지났는데 저절로 끝낼 수 없는 회수를 예외 처리함에 올리는 사유. 값의 이름은 8번이 확인 중 */
    static final String CHECK_REASON = "OTHER";

    private final BatchRunner runner;
    private final PickupExpiryMapper mapper;
    private final PickupMapper pickups;
    private final PickupLocks locks;
    private final PickupSync sync;
    private final ReturnRequestService returns;
    private final MemberLockSupport members;
    private final NotificationService notifications;
    private final TransactionTemplate tx;
    private final int noticeDays;

    public PickupExpiryService(BatchRunner runner, PickupExpiryMapper mapper, PickupMapper pickups, PickupLocks locks, PickupSync sync, ReturnRequestService returns, MemberLockSupport members,
                               NotificationService notifications, PlatformTransactionManager tm, @Value("${shop.claim.pickup-expiry-notice-days:3}") int noticeDays) {
        this.runner = runner;
        this.mapper = mapper;
        this.pickups = pickups;
        this.locks = locks;
        this.sync = sync;
        this.returns = returns;
        this.members = members;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(tm);
        this.noticeDays = noticeDays;
    }

    @Scheduled(cron = "${shop.batch.schedule.clm-auto-withdraw:0 20 * * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow withdrawExpired() {
        return runner.run(JOB, this::run);
    }

    private void run(BatchContext ctx) {
        LocalDateTime now = ctx.now();
        Map<Action, Integer> done = new EnumMap<>(Action.class);
        List<Candidate> due = mapper.findDue(now.toLocalDate().plusDays(noticeDays + 1L).atStartOfDay());
        ctx.each(due, c -> "CLAIM:" + c.claimId, c -> {
            Action a = tx.execute(t -> one(c, now));
            done.merge(a, 1, Integer::sum);
            return a == Action.NONE ? Outcome.SKIPPED : Outcome.SUCCESS;
        });
        Map<String, Object> note = new LinkedHashMap<>();
        for (Action a : Action.values()) note.put(a.name().toLowerCase(), done.getOrDefault(a, 0));
        ctx.note("pickup_expiry", note);
    }

    private Action one(Candidate c, LocalDateTime now) {
        members.lockShared(c.memberId);
        pickups.lockOrders(List.of(c.orderId));
        if (!returns.lockWaiting(c.orderId, c.claimId)) return Action.NONE;
        Locked k = locks.byRequest(c.pickupRequestId, true);
        Request r = k.request(c.pickupRequestId);
        if (!List.of("PICKUP_READY", "PICKUP_BOOKED", "PICKUP_FAILED").contains(r.pickupRequestStatusCd)) return Action.NONE;

        String key = NotificationType.CLM_PICKUP_EXPIRY_NOTICE.name() + ":" + c.claimId;
        var reach = notifications.reach(key);
        // 비회원에게는 보낼 길이 없다. 안내하지 못한 신청은 저절로 끝내지 않는다
        boolean guest = c.memberId == null;
        Action a = PickupExpiryRules.decide(new Facts(c.pickupDueAt, moved(k, r), waiting(k, r), failures(k, r), guest || reach.requested(), guest || reach.finished(), reach.deliveredAt()), now, noticeDays);
        switch (a) {
            case NOTICE -> notifications.request(NotificationType.CLM_PICKUP_EXPIRY_NOTICE, Recipient.member(c.memberId), key, "CLM_CLAIM", c.claimId,
                    Map.of("주문번호", c.orderNo, "상품명", c.itemNm, "회수기한", PickupExpiryRules.lastDay(c.pickupDueAt, now.toLocalDate(), noticeDays).toString()));
            case CHECK -> {
                // 한 번 올렸으면 담당자가 끝낸 뒤 다시 올리지 않는다. 다른 사유로 이미 올라 있으면 그것이 끝난 뒤에 올린다
                if (r.manualCheckFlaggedAt != null && (r.manualCheckResolvedAt == null || (CHECK_REASON.equals(r.pickupManualCheckReasonCd) && r.manualCheckFlaggedAt.isAfter(c.pickupDueAt)))) return Action.NONE;
                PickupSync.flag(r, CHECK_REASON, now);
                sync.write(r);
            }
            case WITHDRAW -> withdraw(c, k, r, now);
            case NONE -> { }
        }
        return a;
    }

    private void withdraw(Candidate c, Locked k, Request r, LocalDateTime now) {
        returns.withdrawExpired(c.claimId, now);
        k.cancelReason = k.requestCancelReason = "CLAIM_WITHDRAWN";
        PickupRequestService.cancelItems(k, r.pickupRequestId, now);
        if (r.pickupManualCheckReasonCd != null && r.manualCheckResolvedAt == null) {
            r.manualCheckResolvedAt = now;
            r.dirty = true;
        }
        sync.apply(k, now, new Cause("회수 기한이 지나 신청을 끝냄", null, null));
        notifications.request(NotificationType.CLM_WITHDRAWN, Recipient.member(c.memberId), NotificationType.CLM_WITHDRAWN.name() + ":" + c.claimId, "CLM_CLAIM", c.claimId,
                Map.of("주문번호", c.orderNo, "상품명", c.itemNm, "철회사유", "기한 안에 상품을 회수하지 못했습니다"));
    }

    private static boolean moved(Locked k, Request r) {
        return k.waybillsOfRequest(r.pickupRequestId).stream().map(Locked::state).anyMatch(s -> s == PickupWaybillState.PICKED_UP || s == PickupWaybillState.IN_TRANSIT
                || s == PickupWaybillState.ARRIVED || s == PickupWaybillState.LOST);
    }

    private static boolean waiting(Locked k, Request r) {
        return r.currentPickupId != null && k.alive(k.pickup(r.currentPickupId));
    }

    /** 이 신청의 상품을 가지러 갔다가 실패로 끝난 접수의 사유. 취소한 접수는 실패가 아니다 */
    private static List<String> failures(Locked k, Request r) {
        return k.pickups.values().stream().filter(p -> p.pickupStatusCd.equals("PICKUP_FAILED") && mine(k, p, r)).map(p -> p.pickupFailureReasonCd == null ? "" : p.pickupFailureReasonCd).toList();
    }

    private static boolean mine(Locked k, Pickup p, Request r) {
        return k.waybillsOf(p.pickupId).stream().flatMap(w -> k.linesOf(w.pickupWaybillId).stream()).anyMatch(l -> k.items.containsKey(l.pickupRequestItemId) && k.item(l.pickupRequestItemId).pickupRequestId == r.pickupRequestId);
    }
}
