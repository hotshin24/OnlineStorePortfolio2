package com.shop.review.service;

import com.shop.order.discount.PolicyMatcher;
import com.shop.order.discount.PolicyMatcher.Target;
import com.shop.order.discount.PolicyMatcher.TargetType;
import com.shop.order.mapper.OrderDiscountMapper;
import com.shop.order.mapper.OrderDiscountMapper.MemberFacts;
import com.shop.order.mapper.OrderDiscountMapper.StyleKeys;
import com.shop.payment.point.PointLedgerService;
import com.shop.payment.point.PointLedgerService.Accrual;
import com.shop.payment.point.PointLedgerService.Clawback;
import com.shop.promotion.service.DiscountBudgetService;
import com.shop.review.domain.ReviewRows;
import com.shop.review.domain.ReviewRows.Media;
import com.shop.review.domain.ReviewRows.Purchase;
import com.shop.review.domain.ReviewRows.Review;
import com.shop.review.domain.ReviewRows.Writer;
import com.shop.review.mapper.ReviewMapper;
import com.shop.review.mapper.ReviewRewardMapper;
import com.shop.review.mapper.ReviewRewardMapper.Offer;
import com.shop.review.mapper.ReviewRewardMapper.Reward;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 상품평 적립 (PM-408 A, PM-136 A, PM-201 A, PM-202 A). 부르는 쪽의 트랜잭션에서 돈다.
 * <ul>
 *   <li>잠그는 순서: 주문 → 회원(배타) → 상품평 → 적립 행 → 할인 정책 규칙 → 적립금 원장 → 예산 원장.
 *       회원은 부르는 쪽이 상품평보다 먼저 {@link #lockMember}로 잡는다. 공유로 먼저 잡으면 같은 회원의 두 처리가 서로를 기다린다.</li>
 *   <li>주는 때는 둘뿐이다: 상품평을 쓴 때와, 사진 없이 쓴 글에 처음 사진을 더한 때. 그때 행사나 예산이 없으면 주지 않고 나중에 소급하지 않는다.</li>
 *   <li>구매 확정 전이면 예정으로 두고, 확정되면 쓸 수 있게 한다.</li>
 *   <li>거두는 것은 이 표의 행에서만 시작한다. 회원의 원장을 뒤져 거두지 않는다.</li>
 *   <li>회사 잘못(불량, 오배송, 설명과 다름)으로만 모두 반품했으면 거두지 않는다. 고객 사정이 섞였으면 거둔다.</li>
 *   <li>신고나 관리자가 잠시 숨긴 동안은 거두지 않는다. 지우기로 확정되면 거둔다.</li>
 * </ul>
 */
@Service
public class ReviewRewardService {

    static final String WRITTEN = "REVIEW_WRITTEN", PHOTO = "PHOTO_REVIEW_WRITTEN", PHOTO_ADDED = "PHOTO_ADDED";
    private static final Set<String> PHOTO_TYPES = Set.of(PHOTO, PHOTO_ADDED);

    private final ReviewRewardMapper rewards;
    private final ReviewMapper reviews;
    private final OrderDiscountMapper discounts;
    private final PointLedgerService points;
    private final DiscountBudgetService budgets;

    public ReviewRewardService(ReviewRewardMapper rewards, ReviewMapper reviews, OrderDiscountMapper discounts, PointLedgerService points, DiscountBudgetService budgets) {
        this.rewards = rewards;
        this.reviews = reviews;
        this.discounts = discounts;
        this.points = points;
        this.budgets = budgets;
    }

    /** 상품평 행을 잡기 전에 부른다. 탈퇴한 회원(null)은 건너뛴다 */
    void lockMember(Long memberId) {
        points.lockMembers(Collections.singletonList(memberId));
    }

    /** 새 상품평. 사진이 있으면 포토 적립, 포토 행사가 없으면 작성 적립. 작성 적립이 더 크면 그쪽을 준다: 사진을 붙여서 덜 받는 일이 없게 */
    void written(Review r, Purchase p, LocalDateTime now) {
        Offer photo = "Y".equals(r.photoReviewYn) ? best(r, PHOTO, now, now) : null, plain = best(r, WRITTEN, now, now);
        boolean byPhoto = photo != null && (plain == null || photo.discountAmt >= plain.discountAmt);
        Offer o = byPhoto ? photo : plain;
        String type = byPhoto ? PHOTO : WRITTEN;
        if (o != null) give(r, p, type, "ACCRUAL:REVIEW:" + r.reviewId + ":1", o, o.discountAmt, null, now);
    }

    /** 고친 뒤. 처음으로 사진이 생겼으면 포토 적립과의 차이를 한 번만 주고, 사진이 모두 없어졌으면 사진 몫을 거둔다 */
    void edited(Review r, Purchase p, LocalDateTime now) {
        List<Reward> rows = rewards.lockOf(r.reviewId);
        if (photosLeft(r) == 0) {
            withdrawPhotoShare(r, p, rows, now);
            return;
        }
        if (!"Y".equals(r.photoReviewYn) || rows.stream().anyMatch(w -> PHOTO_TYPES.contains(w.rewardTypeCd))) return;   // 사진 몫은 거둔 뒤에도 평생 한 번
        Offer o = best(r, PHOTO, now, now);
        if (o == null) return;
        long had = rows.stream().filter(w -> WRITTEN.equals(w.rewardTypeCd)).mapToLong(w -> w.rewardAmt - w.revocationTargetAmt).sum();
        if (o.discountAmt > had) give(r, p, PHOTO_ADDED, "ACCRUAL:REVIEW:" + r.reviewId + ":PHOTO_ADDED", o, o.discountAmt - had, null, now);
    }

    /** 상품평이나 주문 상품의 상태가 바뀐 뒤. 지금 값을 다시 읽어 거둘 것과 확정할 것을 정하므로 여러 번 불러도 결과가 같다 */
    void settle(Review r, Purchase p, LocalDateTime now) {
        List<Reward> rows = rewards.lockOf(r.reviewId);
        if (rows.isEmpty()) return;
        String reason = lost(r, p);
        if (reason != null) {
            for (Reward w : rows) revoke(w, w.rewardAmt, reason, now);
            return;
        }
        if (photosLeft(r) == 0) withdrawPhotoShare(r, p, rows, now);
        // 회사 잘못으로 모두 돌려받은 상품은 구매 확정이 오지 않는다. 거두지 않기로 했으므로 그때 쓸 수 있게 한다 (PM-201 A, D23-62)
        boolean allReturned = p.remainingQty < 1 && p.returnedQty > 0;
        if (!"PURCHASE_CONFIRMED".equals(p.orderItemStatusCd) && !allReturned) return;
        for (Reward w : rewards.lockOf(r.reviewId))
            if ("GRANTED".equals(w.rewardStatusCd) && "SCHEDULED".equals(points.statusOf(w.pointLedgerId)))
                points.confirm(w.pointLedgerId, now.toLocalDate().plusMonths(rewards.validMonths(w.discountPolicyId)));
    }

    // ----------------------------------------------------------------

    private String lost(Review r, Purchase p) {
        if (ReviewRows.DELETED_BY_WRITER.equals(r.reviewStatusCd)) return "DELETED_BY_WRITER";
        if (ReviewRows.DELETED_BY_ADMIN.equals(r.reviewStatusCd)) return "MODERATION_CONFIRMED";
        return p.remainingQty < 1 && p.returnedQty > 0 && rewards.sumSellerFaultReturned(p.orderItemId) < p.returnedQty ? "ORDER_RETURNED" : null;
    }

    /** 작성자가 뺐거나 지우기로 확정된 것을 뺀 사진 수. 신고로 잠시 가린 사진은 아직 있는 것이다 */
    private long photosLeft(Review r) {
        return reviews.findMedia(List.of(r.reviewId)).stream().filter(m -> !"REMOVED_BY_WRITER".equals(m.mediaDisplayStatusCd) && !confirmedOut(r, m)).count();
    }

    private boolean confirmedOut(Review r, Media m) {
        return "HIDDEN".equals(m.mediaDisplayStatusCd) && reviews.findActiveMediaModeration(r.reviewId, m.reviewMediaId) == null;
    }

    /** 사진 몫만 거둔다. 포토로 한 번에 준 것은 그때의 작성 적립 금액만 남긴다 (PYC-211 A) */
    private void withdrawPhotoShare(Review r, Purchase p, List<Reward> rows, LocalDateTime now) {
        for (Reward w : rows) {
            if (!PHOTO_TYPES.contains(w.rewardTypeCd) || !"GRANTED".equals(w.rewardStatusCd)) continue;
            if (PHOTO_ADDED.equals(w.rewardTypeCd)) {
                revoke(w, w.rewardAmt, "PHOTO_REMOVED", now);
                continue;
            }
            Offer plain = best(r, WRITTEN, w.grantedAt, now);
            long keep = plain == null ? 0 : Math.min(plain.discountAmt, w.rewardAmt);
            if (keep == w.rewardAmt) continue;
            if (!"SCHEDULED".equals(points.statusOf(w.pointLedgerId))) {
                revoke(w, w.rewardAmt - keep, "PHOTO_REMOVED", now);
                continue;
            }
            revoke(w, w.rewardAmt, "PHOTO_REMOVED", now);   // 예정은 금액을 고치지 않고 취소한 뒤 새로 만든다
            if (keep > 0) give(r, p, WRITTEN, "ACCRUAL:REVIEW:" + r.reviewId + ":" + (rows.size() + 1), plain, keep, w.reviewRewardId, now);
        }
    }

    private void give(Review r, Purchase p, String type, String key, Offer o, long amt, Long replaces, LocalDateTime now) {
        if (!budgets.canAccrue(o.discountPolicyId, amt)) return;
        Accrual a = new Accrual(r.memberId, key, "OTHER", "EVENT", amt, WRITTEN.equals(type) ? "상품평 적립" : "포토 상품평 적립", null, r.orderItemId, null, o.discountPolicyId);
        boolean confirmed = "PURCHASE_CONFIRMED".equals(p.orderItemStatusCd);
        Reward w = new Reward();
        w.pointLedgerId = confirmed ? points.grant(a, now.toLocalDate().plusMonths(o.pointValidMonthCnt)) : points.schedule(a);
        w.reviewId = r.reviewId;
        w.memberId = r.memberId;
        w.rewardTypeCd = type;
        w.ledgerKeyVal = key;
        w.discountPolicyId = o.discountPolicyId;
        w.rewardAmt = amt;
        w.grantedAt = now;
        w.replacedReviewRewardId = replaces;
        rewards.insert(w);
        budgets.accrue(o.discountPolicyId, key, amt, w.pointLedgerId, now);
    }

    /** @param target 이 적립에서 거둘 금액의 누계. 이미 그만큼 거두기로 했으면 아무것도 하지 않는다. 잔액이 모자라 못 거둔 것은 다시 시도하지 않는다 */
    private void revoke(Reward w, long target, String reason, LocalDateTime now) {
        long more = target - w.revocationTargetAmt;
        if (more <= 0 || "NOT_REVOCABLE".equals(w.rewardStatusCd)) return;
        long taken;
        Long ledgerId;
        if ("SCHEDULED".equals(points.statusOf(w.pointLedgerId))) {
            if (target != w.rewardAmt) throw new IllegalStateException("예정 적립은 일부만 거두지 않는다: " + w.reviewRewardId);
            points.cancelScheduled(w.pointLedgerId);
            taken = w.rewardAmt;
            ledgerId = w.pointLedgerId;
        } else {
            Clawback c = points.clawbackTo(w.pointLedgerId, "REVIEW:" + reason, target, 0, null, null);
            taken = c.takenAmt();
            ledgerId = c.pointLedgerId();
        }
        w.revocationTargetAmt = target;
        w.revocationReasonCd = reason;
        if (taken > 0) {
            w.revokedAmt += taken;
            w.revocationPointLedgerId = ledgerId;
            w.revokedAt = now;
            budgets.reverseAccrual(w.discountPolicyId, w.ledgerKeyVal, reason, taken, ledgerId, now);   // 실제로 거둔 만큼만 예산에 돌려놓는다
        }
        w.rewardStatusCd = w.revokedAmt == w.rewardAmt ? "REVOKED" : "PARTIALLY_REVOKED";
        rewards.updateRevocation(w);
    }

    /** @param at 정책의 기간을 보는 때 (사진 몫을 거둘 때는 처음 준 때) @param now 대상 행을 보는 때 */
    private Offer best(Review r, String trigger, LocalDateTime at, LocalDateTime now) {
        if (r.memberId == null || "EMPLOYEE".equals(r.compensationTypeCd)) return null;   // 임직원 구매는 적립 행사에서 뺀다 (PM-145 A)
        List<Offer> offers = rewards.findOffers(trigger, at, r.orderItemId);
        if (offers.isEmpty() || !rewards.isRewardable(r.memberId)) return null;
        var targets = discounts.findTargets(offers.stream().map(o -> o.discountPolicyId).toList(), at).stream().collect(Collectors.groupingBy(t -> t.discountPolicyId));
        StyleKeys s = discounts.findStyleKeys(List.of(r.styleId)).getFirst();
        var product = new PolicyMatcher.Product(r.styleId, r.styleColorId, set(s.categoryId, s.middleCategoryId, s.largeCategoryId), set(s.brandId, s.parentBrandId), s.seasonId);
        MemberFacts m = discounts.findMemberFacts(r.memberId, now);
        Writer w = reviews.findWriter(r.memberId);
        for (Offer o : offers) {
            List<Target> t = targets.getOrDefault(o.discountPolicyId, List.of()).stream().filter(x -> !"BUNDLE_GROUP".equals(x.targetTypeCd))
                    .map(x -> new Target(TargetType.valueOf(x.targetTypeCd), "INCLUDE".equals(x.inclusionTypeCd), x.gradeCd == null ? x.targetKeyId : x.gradeCd)).toList();
            if (PolicyMatcher.matches(t, product) && PolicyMatcher.matchesGrade(t, w.gradeCd)
                    && (o.newMemberJoinDayCnt == null || at.isBefore(m.joinedAt.plusDays(o.newMemberJoinDayCnt)))
                    && (!"Y".equals(o.rejoinRestrictionAppliedYn) || m.newMemberBenefitRestrictionEndDt == null || m.newMemberBenefitRestrictionEndDt.isBefore(at.toLocalDate()))
                    && (!"Y".equals(o.firstPurchaseOnlyYn) || m.firstPurchase)) return o;
        }
        return null;
    }

    private static Set<Long> set(Long... ids) {
        return Stream.of(ids).filter(Objects::nonNull).collect(Collectors.toSet());
    }
}
