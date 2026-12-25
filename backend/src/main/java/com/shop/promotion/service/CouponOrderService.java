package com.shop.promotion.service;

import com.shop.common.persistence.Audited;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.service.MemberLockSupport;
import com.shop.promotion.domain.PromotionRows.Coupon;
import com.shop.promotion.domain.PromotionRows.Policy;
import com.shop.promotion.mapper.PromotionMapper;
import com.shop.promotion.rule.CouponRules;
import com.shop.promotion.rule.CouponRules.State;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 주문이 부르는 회원 쿠폰의 상태 변경: 예약, 사용, 예약 해제, 복원 (확정설계 9-3).
 * 부르는 쪽이 회원과 주문을 먼저 잠근 트랜잭션 안에서 부른다. 여기서는 정의(공유, ID 순) → 쿠폰(배타, ID 순)으로 잠근다.
 * 네 함수는 두 번 불러도 결과가 같다: 이미 된 쿠폰은 건너뛰고 이번에 바꾼 장수를 돌려준다.
 */
@Service
public class CouponOrderService {

    private static final Set<String> RELEASE_REASONS = Set.of("PAYMENT_EXPIRED", "PAYMENT_FAILED", "CANCELED_BEFORE_PAYMENT");
    private static final Set<String> RESTORE_REASONS = Set.of("ORDER_CANCELED", "ORDER_RETURNED");

    private final MemberLockSupport members;
    private final PromotionMapper mapper;
    private final CouponRecorder recorder;

    public CouponOrderService(MemberLockSupport members, PromotionMapper mapper, CouponRecorder recorder) {
        this.members = members;
        this.mapper = mapper;
        this.recorder = recorder;
    }

    /** 사용 가능 → 예약. 한 장이라도 못 쓰면 409 COUPON_NOT_USABLE이고 부른 트랜잭션이 되돌려진다. 상품과 금액 조건은 부르는 쪽이 본다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int reserve(long memberId, long orderId, Collection<Long> couponIds, LocalDateTime now) {
        if (couponIds.isEmpty()) return 0;
        Set<Long> ids = new TreeSet<>(couponIds);
        Locked l = lock(mapper.findCouponsByIds(ids));
        if (l.coupons.size() != ids.size()) throw notUsable();
        int n = 0;
        for (Coupon c : l.coupons) {
            if (c.memberId != memberId) throw notUsable();   // 남의 쿠폰인지 없는 쿠폰인지 알리지 않는다
            if ("RESERVED".equals(c.couponStatusCd) && c.reservedOrderId == orderId) continue;
            if (!"AVAILABLE".equals(c.couponStatusCd) || now.isBefore(c.usageStartAt) || !now.isBefore(c.expiresAt) || l.revoked(c)) throw notUsable();
            c.reservedOrderId = orderId;
            c.reservedAt = now;
            change(c, "RESERVED", "RESERVED", null, orderId, null, now);
            n++;
        }
        return n;
    }

    /** 결제 승인: 이 주문이 예약한 쿠폰 → 사용. 정책이 중지·회수됐거나 만료가 지났어도 예약한 주문의 결제는 그대로 된다 (PM-165) */
    @Transactional(propagation = Propagation.MANDATORY)
    public int use(long orderId, LocalDateTime now) {
        Locked l = lock(mapper.findCouponsByOrder("RESERVED", orderId));
        int n = 0;
        for (Coupon c : l.coupons) {
            if (!"RESERVED".equals(c.couponStatusCd) || c.reservedOrderId != orderId) continue;
            c.reservedOrderId = null;
            c.reservedAt = null;
            c.usedOrderId = orderId;
            c.usedAt = now;
            change(c, "USED", "USED", null, orderId, "USED_COUPON_CNT", now);
            n++;
        }
        return n;
    }

    /**
     * 결제 전 주문이 끝남: 예약 → 사용 가능. 회수된 정책이면 이어서 회수, 만료가 지났으면 만료 (PM-185 A).
     * @param reasonCd PAYMENT_EXPIRED, PAYMENT_FAILED, CANCELED_BEFORE_PAYMENT
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int release(long orderId, String reasonCd, LocalDateTime now) {
        if (!RELEASE_REASONS.contains(reasonCd)) throw new IllegalArgumentException("예약 해제 사유: " + reasonCd);
        Locked l = lock(mapper.findCouponsByOrder("RESERVED", orderId));
        int n = 0;
        for (Coupon c : l.coupons) {
            if (!"RESERVED".equals(c.couponStatusCd) || c.reservedOrderId != orderId) continue;
            c.reservedOrderId = null;
            c.reservedAt = null;
            walk(c, CouponRules.release(l.revoked(c), c.expiresAt, now), "RESERVATION_RELEASED", reasonCd, orderId, null, now);
            n++;
        }
        return n;
    }

    /**
     * 쿠폰이 걸린 상품이 모두 취소·반품됨: 사용 → 사용 가능. 만료가 지났으면 사용 그대로 둔다 (PM-13 A).
     * 쓴 뒤에 계정이 합쳐졌으면 되살린 쿠폰을 맨 끝의 남는 회원에게 옮긴다. 병합은 두 회원의 주문을 먼저 잠그므로, 부르는 쪽이 주문을 잡고 있는 동안 남는 회원은 바뀌지 않는다.
     * @param reasonCd ORDER_CANCELED, ORDER_RETURNED
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int restore(long orderId, Collection<Long> couponIds, String reasonCd, LocalDateTime now) {
        if (!RESTORE_REASONS.contains(reasonCd)) throw new IllegalArgumentException("복원 사유: " + reasonCd);
        Set<Long> ids = Set.copyOf(couponIds);
        List<Coupon> found = mapper.findCouponsByOrder("USED", orderId).stream().filter(c -> ids.contains(c.memberCouponId)).toList();
        Map<Long, Long> owners = new HashMap<>();
        for (Coupon c : found) owners.computeIfAbsent(c.memberId, mapper::findCouponOwner);
        members.lockShared(owners.values());   // 회원 → 정책 → 쿠폰 순 (D23-28)
        Locked l = lock(found);
        int n = 0;
        for (Coupon c : l.coupons) {
            if (!"USED".equals(c.couponStatusCd) || c.usedOrderId != orderId) continue;
            List<State> path = CouponRules.restore(l.revoked(c), c.expiresAt, now);
            if (path.isEmpty()) continue;
            c.usedOrderId = null;
            c.usedAt = null;
            walk(c, path, "RESTORED", reasonCd, orderId, "RESTORED_COUPON_CNT", now);
            if ("AVAILABLE".equals(c.couponStatusCd)) handOver(c, owners.getOrDefault(c.memberId, c.memberId), now);   // 이어서 회수된 쿠폰은 옛 회원의 기록으로 둔다
            n++;
        }
        return n;
    }

    private void handOver(Coupon c, long owner, LocalDateTime now) {
        long before = c.memberId;
        if (owner == before) return;
        c.memberId = owner;
        RowVersions.requireUpdated(mapper.moveRestoredCoupon(c), "PRM_MEMBER_COUPON", c.memberCouponId);
        mapper.insertCouponMoveHist(c.memberCouponId, ++c.rowVer, before, now, new Audited() {});
    }

    /**
     * 쿠폰의 상태를 바꾸면 회원 행이 공유로 잠긴다(회원 외래 키의 색인에 상태가 들어 있다). 주문은 회원 → 쿠폰 순이므로 여기서도 회원부터 잡는다 (D23-28).
     * 예약·사용·해제·복원은 부르는 쪽이 회원 행을 먼저 잡는다.
     * 만료 배치: 잠근 뒤에도 사용 가능하고 만료가 지난 쿠폰만 만료로. 그 사이 주문이 예약했거나 회수됐으면 false */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean expire(long couponId, long batchRunId, LocalDateTime now) {
        List<Coupon> found = mapper.findCouponsByIds(Set.of(couponId));
        members.lockShared(found.stream().map(c -> c.memberId).toList());
        for (Coupon c : lock(found).coupons) {
            if (!"AVAILABLE".equals(c.couponStatusCd) || now.isBefore(c.expiresAt)) return false;
            c.batchRunId = batchRunId;
            change(c, "EXPIRED", "EXPIRED", null, null, "EXPIRED_COUPON_CNT", now);
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- 공통

    private record Locked(List<Coupon> coupons, Map<Long, Policy> policies) {
        boolean revoked(Coupon c) { return "Y".equals(policies.get(c.discountPolicyId).issuedCouponRevokedYn); }
    }

    /** 잠그지 않고 읽은 쿠폰으로 정책을 알아낸 뒤(쿠폰의 정책은 바뀌지 않음) 정의 → 쿠폰 순으로 잠그고 다시 읽는다 */
    private Locked lock(List<Coupon> found) {
        Map<Long, Policy> policies = new HashMap<>();
        for (long id : new TreeSet<>(found.stream().map(c -> c.discountPolicyId).toList())) policies.put(id, mapper.lockPolicyShared(id));
        Set<Long> ids = new TreeSet<>(found.stream().map(c -> c.memberCouponId).toList());
        return new Locked(ids.isEmpty() ? List.of() : mapper.lockCouponsByIds(ids), policies);
    }

    /** 첫 상태 변경은 주어진 사건으로, 이어지는 회수는 정책 중지 사유로 남긴다. 상태마다 행 버전 +1, 이력 1행 */
    private void walk(Coupon c, List<State> path, String event, String reasonCd, long orderId, String metric, LocalDateTime now) {
        State first = path.getFirst();
        change(c, first.name(), event, reasonCd, orderId, first == State.EXPIRED ? "EXPIRED_COUPON_CNT" : metric, now);
        for (State s : path.subList(1, path.size())) {
            c.revocationReasonCd = "POLICY_STOPPED";
            change(c, s.name(), "REVOKED", "POLICY_STOPPED", null, "REVOKED_COUPON_CNT", now);
        }
    }

    private void change(Coupon c, String after, String event, String reasonCd, Long orderId, String metric, LocalDateTime now) {
        String before = c.couponStatusCd;
        c.couponStatusCd = after;
        c.statusChangedAt = now;
        RowVersions.requireUpdated(mapper.updateCouponStatus(c), "PRM_MEMBER_COUPON", c.memberCouponId);
        c.rowVer++;
        recorder.record(c, event, reasonCd, before, after, c.rowVer, null, orderId, metric, now);
    }

    private static BusinessException notUsable() {
        return new BusinessException(ErrorCode.COUPON_NOT_USABLE, "쓸 수 없는 쿠폰이 있습니다. 쿠폰을 다시 고르세요.");
    }
}
