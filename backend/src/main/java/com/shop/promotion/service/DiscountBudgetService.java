package com.shop.promotion.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.promotion.domain.PromotionRows.Budget;
import com.shop.promotion.domain.PromotionRows.BudgetLedger;
import com.shop.promotion.mapper.PromotionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * 할인 정책의 예산 (PM-160 A, PM-163~PM-166, 확정설계 3장). 주문이 부르는 네 가지: 예약, 확정, 해제, 환원.
 * 규칙 행을 잠근 뒤 원장 1행과 누계를 함께 쓴다. 정책이 여럿이면 정책 ID 순으로 잠그고, 정의 행은 잠그지 않는다.
 * 같은 사건을 다시 부르면 아무것도 바꾸지 않는다. 같은 키인데 금액이나 원천이 다르면 409 BUDGET_EVENT_CONFLICT.
 * 예산이 없는 정책은 기록하지 않는다.
 */
@Service
public class DiscountBudgetService {

    private static final Set<String> RELEASE_REASONS = Set.of("PAYMENT_EXPIRED", "PAYMENT_FAILED", "CANCELED_BEFORE_PAYMENT");
    private static final Set<String> RESTORE_REASONS = Set.of("ORDER_CANCELED", "ORDER_RETURNED");

    private final PromotionMapper mapper;

    public DiscountBudgetService(PromotionMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 주문 생성: 할인 금액만큼 예약한다. 남은 예산이 모자라면 거절을 기록하고 false를 돌려준다. 주문은 그 할인만 빼고 이어 간다 (PM-164).
     * 여러 정책을 예약할 때는 부르는 쪽이 정책 ID 순으로 부른다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean reserve(long policyId, long orderId, long amt, Long memberCouponId, LocalDateTime now) {
        if (amt < 0) throw new IllegalArgumentException("예약 금액: " + amt);
        Budget b = mapper.lockBudget(policyId);
        if (b.budgetAmt == null) return true;
        if (already(b, "RESERVE:" + orderId, "RESERVED", amt, null)) return true;
        if (already(b, "REJECT:" + orderId, "REJECTED", amt, null)) return false;
        if (b.reservedAmt + b.usedAmt + amt > b.budgetAmt) {
            BudgetLedger r = row(b, "REJECTED", "REJECT:" + orderId, "BUDGET_SHORTAGE", amt, 0, 0, orderId, now);
            r.memberCouponId = memberCouponId;
            mapper.insertBudgetLedger(r);
            mapper.insertBudgetStatChange(r);   // 거절 주문 수는 원장에서 다시 센다
            return false;
        }
        BudgetLedger r = row(b, "RESERVED", "RESERVE:" + orderId, null, amt, amt, 0, orderId, now);
        r.memberCouponId = memberCouponId;
        apply(b, r, now);
        return true;
    }

    /** 결제 승인: 이 주문의 예약을 모두 확정한다. 이미 해제된 예약은 늦은 승인이라 그대로 둔다 (PM-165) */
    @Transactional(propagation = Propagation.MANDATORY)
    public int settle(long orderId, long paymentId, LocalDateTime now) {
        return finish(orderId, "SETTLED", null, paymentId, now);
    }

    /** 결제 만료·최종 실패·결제 전 취소: 예약을 푼다. 이미 확정된 예약은 그대로 둔다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int release(long orderId, String reasonCd, LocalDateTime now) {
        if (!RELEASE_REASONS.contains(reasonCd)) throw new IllegalArgumentException("예산 해제 사유: " + reasonCd);
        return finish(orderId, "RELEASED", reasonCd, null, now);
    }

    private int finish(long orderId, String type, String reasonCd, Long paymentId, LocalDateTime now) {
        int n = 0;
        for (BudgetLedger src : mapper.findBudgetLedgers(orderId, "RESERVED")) {
            Budget b = mapper.lockBudget(src.discountPolicyId);
            if (mapper.findBudgetLedgerByKey(b.discountPolicyId, "SETTLE:" + orderId) != null) continue;   // 확정과 해제는 키 하나를 나눠 써 둘 중 하나만 된다
            long amt = src.reservedDeltaAmt;
            BudgetLedger r = row(b, type, "SETTLE:" + orderId, reasonCd, amt, -amt, "SETTLED".equals(type) ? amt : 0, orderId, now);
            r.sourceBudgetLedgerId = src.discountPolicyBudgetLedgerId;
            r.paymentId = paymentId;
            r.memberCouponId = src.memberCouponId;
            apply(b, r, now);
            n++;
        }
        return n;
    }

    /**
     * 취소·반품 수량이 최종 확정될 때 그 상품에 나눠 준 할인만큼 돌려놓는다 (PM-166).
     * @param cumulativeQty 이번까지 취소·반품한 누적 수량. 같은 누적 수량은 한 번만 환원한다
     * @param amt 이번에 늘어난 수량의 할인 금액
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean restore(long policyId, long orderId, long orderItemId, int cumulativeQty, long amt, String reasonCd, LocalDateTime now) {
        if (!RESTORE_REASONS.contains(reasonCd) || amt < 0 || cumulativeQty < 1) throw new IllegalArgumentException("예산 환원: " + reasonCd + " " + amt + " " + cumulativeQty);
        Budget b = mapper.lockBudget(policyId);
        if (b.budgetAmt == null) return false;
        BudgetLedger src = mapper.findBudgetLedgerByKey(policyId, "SETTLE:" + orderId);
        if (src == null || !"SETTLED".equals(src.budgetEventTypeCd)) return false;   // 이 주문에서 예산을 쓰지 않았다
        String key = "RESTORE:" + orderItemId + ":" + cumulativeQty;
        if (already(b, key, "RESTORED", amt, src.discountPolicyBudgetLedgerId)) return false;
        if (mapper.sumRestored(policyId, orderId) + amt > src.usedDeltaAmt)
            throw new BusinessException(ErrorCode.BUDGET_EVENT_CONFLICT, "환원 금액이 이 주문이 쓴 할인보다 큽니다.");
        BudgetLedger r = row(b, "RESTORED", key, reasonCd, amt, 0, -amt, orderId, now);
        r.sourceBudgetLedgerId = src.discountPolicyBudgetLedgerId;
        r.orderItemId = orderItemId;
        apply(b, r, now);
        return true;
    }

    /** 이벤트 적립을 주기 전에 묻는다. 규칙 행을 잠그므로 참이면 이어지는 accrue까지 예산이 줄지 않는다. 예산이 없는 정책은 늘 참 */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean canAccrue(long policyId, long amt) {
        Budget b = mapper.lockBudget(policyId);
        return b.budgetAmt == null || b.reservedAmt + b.usedAmt + amt <= b.budgetAmt;
    }

    /** 적립금 원장에 넣은 이벤트 적립을 예산에 적는다 (PM-408 A). accrualKey는 적립금 원장의 키 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void accrue(long policyId, String accrualKey, long amt, long pointLedgerId, LocalDateTime now) {
        if (amt < 1) throw new IllegalArgumentException("적립 금액: " + amt);
        Budget b = mapper.lockBudget(policyId);
        if (b.budgetAmt == null || already(b, "ACCRUE:" + accrualKey, "ACCRUED", amt, null)) return;
        if (b.reservedAmt + b.usedAmt + amt > b.budgetAmt) throw new IllegalStateException("예산을 넘는 적립: 정책 " + policyId);   // canAccrue를 먼저 부르지 않았다
        BudgetLedger r = row(b, "ACCRUED", "ACCRUE:" + accrualKey, null, amt, 0, amt, null, now);
        r.pointLedgerId = pointLedgerId;
        apply(b, r, now);
    }

    /** 거둔 만큼 돌려놓는다. 까닭마다 한 번이고, 그 적립에 쓴 금액을 넘기지 않는다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reverseAccrual(long policyId, String accrualKey, String cause, long amt, long pointLedgerId, LocalDateTime now) {
        if (amt < 1) throw new IllegalArgumentException("되돌릴 금액: " + amt);
        Budget b = mapper.lockBudget(policyId);
        BudgetLedger src = b.budgetAmt == null ? null : mapper.findBudgetLedgerByKey(policyId, "ACCRUE:" + accrualKey);
        if (src == null) return;
        String key = "ACCRUE_REVERSE:" + accrualKey + ":" + cause;
        if (already(b, key, "ACCRUAL_REVERSED", amt, src.discountPolicyBudgetLedgerId)) return;
        if (mapper.sumAccrualReversed(src.discountPolicyBudgetLedgerId) + amt > src.usedDeltaAmt)
            throw new BusinessException(ErrorCode.BUDGET_EVENT_CONFLICT, "되돌릴 금액이 이 적립이 쓴 예산보다 큽니다.");
        BudgetLedger r = row(b, "ACCRUAL_REVERSED", key, null, amt, 0, -amt, null, now);
        r.sourceBudgetLedgerId = src.discountPolicyBudgetLedgerId;
        r.pointLedgerId = pointLedgerId;
        apply(b, r, now);
    }

    /** 재고보다 먼저 규칙 행을 잠가야 하는 취소·반품이 미리 부른다. 이 주문이 예산을 쓴 정책을 ID 순으로 잠근다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForOrder(long orderId) {
        for (BudgetLedger l : mapper.findBudgetLedgers(orderId, "RESERVED")) mapper.lockBudget(l.discountPolicyId);
    }

    // ---------------------------------------------------------------- 공통

    private boolean already(Budget b, String key, String type, long amt, Long sourceId) {
        BudgetLedger had = mapper.findBudgetLedgerByKey(b.discountPolicyId, key);
        if (had == null) return false;
        if (!type.equals(had.budgetEventTypeCd) || had.requestedAmt != amt || !java.util.Objects.equals(had.sourceBudgetLedgerId, sourceId))
            throw new BusinessException(ErrorCode.BUDGET_EVENT_CONFLICT, "같은 예산 사건인데 내용이 다릅니다: " + key);
        return true;
    }

    private static BudgetLedger row(Budget b, String type, String key, String reasonCd, long requested, long reservedDelta, long usedDelta, Long orderId, LocalDateTime now) {
        BudgetLedger r = new BudgetLedger();
        r.discountPolicyId = b.discountPolicyId;
        r.budgetEventTypeCd = type;
        r.budgetEventKeyVal = key;
        r.budgetEventReasonCd = reasonCd;
        r.requestedAmt = requested;
        r.reservedDeltaAmt = reservedDelta;
        r.usedDeltaAmt = usedDelta;
        r.reservedAfterAmt = b.reservedAmt + reservedDelta;
        r.usedAfterAmt = b.usedAmt + usedDelta;
        r.budgetAmt = b.budgetAmt;
        r.orderId = orderId;
        r.occurredAt = now;
        return r;
    }

    /** 원장 1행과 누계. 소진은 사용 누계로만 판정해, 예약이 몰려 잠깐 모자란 것과 구분한다 (PM-164) */
    private void apply(Budget b, BudgetLedger r, LocalDateTime now) {
        mapper.insertBudgetLedger(r);
        b.reservedAmt = r.reservedAfterAmt;
        b.usedAmt = r.usedAfterAmt;
        save(b, now);
    }

    /** 시작 뒤 예산 금액 바꾸기. 이미 예약하거나 쓴 금액보다 작게는 못 한다. 늘려서 다시 쓸 수 있게 되면 소진이 풀린다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void resize(long policyId, long amt, LocalDateTime now) {
        Budget b = mapper.lockBudget(policyId);
        if (b.budgetAmt == amt) return;
        if (amt < b.reservedAmt + b.usedAmt) throw new BusinessException(ErrorCode.DISCOUNT_POLICY_INVALID, "이미 예약하거나 쓴 금액보다 예산을 줄일 수 없습니다.");
        mapper.updateBudgetAmt(policyId, amt);
        b.budgetAmt = amt;
        save(b, now);
    }

    private void save(Budget b, LocalDateTime now) {
        boolean exhausted = b.budgetAmt - b.usedAmt < (b.exhaustionBaseAmt == null ? 1 : b.exhaustionBaseAmt);
        if (exhausted != (b.exhaustedAt != null)) {
            b.exhaustedAt = exhausted ? now : null;
            b.statusChangedAt = now;
        }
        if (mapper.updateBudget(b) != 1) throw new IllegalStateException("예산 누계를 고치지 못함: " + b.discountPolicyId);
    }
}
