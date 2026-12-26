package com.shop.payment.point;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 적립금 원장을 바꾸는 유일한 창구 (2차, 12-1 A~12-5 C, PYC-94 C, PYC-164 A, PYC-210 A, PYC-229 A, PYC-230 A).
 * <ul>
 * <li>모두 호출한 쪽의 트랜잭션에서 돈다. 주문, 결제, 상품평의 상태와 함께 저장되고 함께 되돌아간다.</li>
 * <li>맨 처음에 회원 행을 배타로 잠근다. 호출한 쪽이 주문, 결제를 잡는다면 그 뒤에, 재고와 쿠폰을 잡는다면 그 앞에 부른다.
 *     같은 트랜잭션에서 회원 행을 먼저 공유로 잡아 두면 두 처리가 서로 기다릴 수 있으니, 공유로 잡기 전에 {@link #lockMember}를 부른다.</li>
 * <li>같은 원인은 같은 키라 한 번만 들어간다. 다시 부르면 앞 결과를 돌려준다.</li>
 * <li>잔액은 확정됐고 기한이 남은 적립 건의 남은 금액 합이다. 남은 금액은 0보다 작아지지 않는다.</li>
 * </ul>
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class PointLedgerService {

    /** 적립 한 건. kindCd: PURCHASE(구매 적립), OTHER. EVENT면 discountPolicyId, PURCHASE면 orderItemId, CLAIM_COMPENSATION이면 claimId가 필요하다 */
    public record Accrual(long memberId, String key, String kindCd, String reasonCd, long amt, String desc, Long orderId, Long orderItemId, Long claimId, Long discountPolicyId) {}

    /** 뺀 금액을 종류별로 나눈 것. 주문 상품에 배분할 때 쓴다 (주문 OC-26 A) */
    public record Used(long pointLedgerId, long purchaseAmt, long otherAmt) {}

    /** originalAmt: 원래 적립 건에 되돌린 금액, reissuedAmt: 새 유효기한으로 다시 준 금액 */
    public record Restored(long originalAmt, long reissuedAmt) {}

    /** takenAmt: 실제로 거둔 금액, shortageAmt: 잔액이 모자라 거두지 못한 금액. pointLedgerId는 거둔 것이 없으면 null */
    public record Clawback(Long pointLedgerId, long takenAmt, long shortageAmt) {}

    /** 관리자가 주는 적립금. originalPointLedgerId가 있으면 덜 준 것을 채우는 오류 정정 */
    public record AdminGrant(long memberId, String key, long amt, LocalDate expiresDt, String reason, String desc, long requestedByAdminUserId, Long approvedByAdminUserId, Long originalPointLedgerId) {}

    /** 차감 내역 한 줄 */
    /** 반품 배송비까지 뺀 결과. feeTakenAmt는 되돌린 적립금에서 실제로 뺀 배송비 */
    public record RestoredWithFee(long originalAmt, long reissuedAmt, long feeTakenAmt) {}

    record Deduction(long accrualLedgerId, long deductedAmt, long restoredAmt) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final PointLedgerMapper mapper;
    private final PolicyValues policy;
    private final ObjectProvider<MemberMergeView> merges;
    private final Clock clock;

    public PointLedgerService(PointLedgerMapper mapper, PolicyValues policy, ObjectProvider<MemberMergeView> merges, Clock clock) {
        this.mapper = mapper;
        this.policy = policy;
        this.merges = merges;
        this.clock = clock;
    }

    /** 이 회원의 적립금 처리를 줄 세운다. 아래 메서드들이 스스로 부르므로, 회원 행을 더 일찍 잡아야 할 때만 부른다 */
    public void lockMember(long memberId) {
        if (mapper.lockMember(memberId) == null) throw new IllegalStateException("회원 행이 없음: " + memberId);
    }

    /**
     * 여러 회원의 적립금 처리를 한꺼번에 줄 세운다. 회원 번호 순이고, 합쳐진 계정이면 지금 적립금을 가진 회원도 함께 잡는다.
     * 결제 승인, 취소, 반품, 결품처럼 뒤에서 적립금을 바꿀 수 있는 처리는 재고를 잡기 전의 자리에서 MemberLockSupport의 공유 잠금 <b>대신</b> 이것을 부른다.
     * 공유로 잡은 뒤 배타로 올리면 같은 회원의 두 처리가 서로의 공유 잠금을 기다려 교착이 난다. null(비회원)은 건너뛴다
     */
    public void lockMembers(Collection<Long> memberIds) {
        TreeSet<Long> ids = new TreeSet<>();
        for (Long m : memberIds) if (m != null) {
            ids.add(m);
            ids.add(survivorOf(m));
        }
        ids.forEach(this::lockMember);
    }

    /** 지금 쓸 수 있는 금액. 화면 표시용이면 잠그지 않은 값이다 */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public long balance(long memberId) { return mapper.sumSpendable(memberId, today()); }

    // ---------------------------------------------------------------- 적립

    /** 예정 적립. 아직 쓸 수 없다. 금액이 0이면 만들지 않고 null */
    public Long schedule(Accrual a) { return accrue(a, "SCHEDULED", null); }

    /** 바로 쓸 수 있는 적립. 금액이 0이면 만들지 않고 null */
    public Long grant(Accrual a, LocalDate expiresDt) { return accrue(a, "CONFIRMED", expiresDt); }

    /** 원장 행의 상태: SCHEDULED면 cancelScheduled로 취소하고 CONFIRMED면 clawback으로 거둔다. 회원을 잠근 뒤에 물어야 바뀌지 않는다 */
    public String statusOf(long pointLedgerId) { return lockRow(pointLedgerId).pointLedgerStatusCd; }

    /** 구매 적립을 확정한다. 끝나는 날은 오늘부터 정책의 개월 수(1년)가 되는 달의 말일이고 행에 저장한다 (PYC-245 A) */
    public boolean confirm(long pointLedgerId) { return confirm(pointLedgerId, defaultExpiry()); }

    /** 오늘 준 적립금이 끝나는 날. 구매 적립, 그리고 관리자가 날짜를 고르지 않은 지급 [제안] */
    public LocalDate defaultExpiry() { return java.time.YearMonth.from(today().plusMonths(policy.number(PolicyKey.POINT_VALID_MONTHS))).atEndOfMonth(); }

    /** 예정을 확정한다. 이미 확정됐으면 그대로 참, 취소된 예정이면 거짓. */
    public boolean confirm(long pointLedgerId, LocalDate expiresDt) {
        PointLedgerRow r = lockRow(pointLedgerId);
        if (!"SCHEDULED".equals(r.pointLedgerStatusCd)) return "CONFIRMED".equals(r.pointLedgerStatusCd);
        r.pointLedgerStatusCd = "CONFIRMED";
        r.confirmedAt = now();
        r.expiresDt = usable(expiresDt);
        r.remainingAmt = r.pointAmt;
        update(r);
        return true;
    }

    /**
     * 예정 적립을 줄이거나 없앤다: 원래 예정을 취소하고 새 금액의 예정을 만든다. 원장 행의 금액은 고치지 않는다 (PYC-211 A).
     * 새 금액은 줄어든 금액이 아니라 처음 금액에서 계산해 준다.
     *
     * @param newKey 바꾼 원인을 붙인 키. 예: ACCRUAL:PURCHASE:{주문 상품}:OOS:{결품 처리 키}
     * @return 새 예정 행. newAmt가 0이면 취소만 하고 null
     */
    public Long replaceScheduled(long pointLedgerId, String newKey, long newAmt) {
        PointLedgerRow r = lockRow(pointLedgerId);
        if (newAmt < 0 || newAmt > r.pointAmt) throw new IllegalArgumentException("줄인 금액은 0~" + r.pointAmt + ": " + newAmt);
        PointLedgerRow done = newAmt == 0 ? null : existing(newKey, r.memberId);
        if (done != null) return done.pointLedgerId;
        if ("CONFIRMED".equals(r.pointLedgerStatusCd)) throw new IllegalStateException("확정된 적립은 회수로 거둔다: " + pointLedgerId);
        if ("CANCELED".equals(r.pointLedgerStatusCd)) {
            if (newAmt == 0) return null;
            throw new IllegalStateException("이미 취소된 예정이다: " + pointLedgerId);
        }
        r.pointLedgerStatusCd = "CANCELED";
        r.canceledAt = now();
        update(r);
        if (newAmt == 0) return null;
        return accrue(new Accrual(r.memberId, newKey, r.pointKindCd, r.pointAccrualReasonCd, newAmt, r.transactionDesc, r.orderId, r.orderItemId, r.claimId, r.discountPolicyId), "SCHEDULED", null);
    }

    /** 예정 적립을 취소한다. 이미 취소됐으면 아무 일도 없다 */
    public void cancelScheduled(long pointLedgerId) { replaceScheduled(pointLedgerId, null, 0); }

    private Long accrue(Accrual a, String status, LocalDate expiresDt) {
        if (a.amt() < 0) throw new IllegalArgumentException("적립 금액은 0 이상: " + a.amt());
        if (a.amt() == 0) return null;
        long owner = lockOwner(a.memberId());   // 합쳐진 계정의 옛 주문에서 온 적립은 남는 회원의 돈이다 (23번)
        PointLedgerRow done = existing(a.key(), owner);
        if (done != null) return done.pointLedgerId;   // 서버가 계산한 금액은 재시도 사이에 정책이 바뀔 수 있어 다시 견주지 않는다
        PointLedgerRow r = row(owner, a.key(), "ACCRUAL", status, a.amt());
        r.pointKindCd = a.kindCd();
        r.pointAccrualReasonCd = a.reasonCd();
        r.transactionDesc = a.desc();
        r.orderId = a.orderId();
        r.orderItemId = a.orderItemId();
        r.claimId = a.claimId();
        r.discountPolicyId = a.discountPolicyId();
        if ("CONFIRMED".equals(status)) {
            r.expiresDt = usable(expiresDt);
            r.remainingAmt = a.amt();
        }
        return insert(r);
    }

    /**
     * 관리자가 준다 (PYC-230 A). 이번 금액과 최근에 승인 없이 준 금액의 합이 기준을 넘으면 다른 관리자의 승인이 있어야 한다.
     * 권한과 승인자가 정말 그 사람인지는 부르는 쪽이 본다. 같은 키로 금액이 다르면 409
     */
    public long grantByAdmin(AdminGrant g) {
        if (g.amt() <= 0) throw new IllegalArgumentException("지급 금액은 1원 이상: " + g.amt());
        long owner = lockOwner(g.memberId());
        PointLedgerRow done = existing(g.key(), owner);
        if (done != null) {
            if (done.pointAmt != g.amt()) throw new BusinessException(ErrorCode.POINT_REQUEST_KEY_REUSED, "같은 요청 번호로 다른 금액이 이미 지급됐습니다.");
            return done.pointLedgerId;
        }
        if (g.approvedByAdminUserId() == null) {
            long limit = policy.amount(PolicyKey.POINT_ADMIN_GRANT_APPROVAL_LIMIT_AMT), sum = 0;
            LocalDateTime since = now().minusDays(policy.number(PolicyKey.POINT_ADMIN_GRANT_SUM_DAYS));
            for (long m : withAbsorbed(owner)) sum += mapper.sumGrantedWithoutApproval(m, since);
            if (sum + g.amt() > limit) throw new BusinessException(ErrorCode.POINT_APPROVAL_REQUIRED, "최근에 승인 없이 준 금액까지 더하면 기준을 넘습니다. 다른 관리자의 승인을 받아 주세요.", Map.of("grantedAmt", sum, "limitAmt", limit));
        } else if (g.approvedByAdminUserId() == g.requestedByAdminUserId()) throw new BusinessException(ErrorCode.POINT_APPROVAL_REQUIRED, "요청한 사람은 승인할 수 없습니다.");
        PointLedgerRow r = row(owner, g.key(), "ACCRUAL", "CONFIRMED", g.amt());
        r.pointKindCd = "OTHER";
        r.pointAccrualReasonCd = g.originalPointLedgerId() == null ? "ADMIN_GRANT" : "ERROR_CORRECTION";
        r.originalPointLedgerId = g.originalPointLedgerId();
        r.transactionDesc = g.desc();
        r.adjustmentReasonCn = g.reason();
        r.requestedByAdminUserId = g.requestedByAdminUserId();
        r.approvedByAdminUserId = g.approvedByAdminUserId();
        r.expiresDt = usable(g.expiresDt());
        r.remainingAmt = g.amt();
        return insert(r);
    }

    // ---------------------------------------------------------------- 주문에서 쓰기

    /** 결제 대기 주문이 쓸 금액을 잡아 둔다(예정). 유효기한이 이른 것부터 뺀다. 모자라면 409이고 아무것도 빼지 않는다 */
    public Used reserveUse(long memberId, long orderId, long amt) {
        if (amt <= 0) throw new IllegalArgumentException("사용 금액은 1원 이상: " + amt);
        lockMember(memberId);
        PointLedgerRow done = existing(useKey(orderId), memberId);
        if (done != null) {
            if ("CANCELED".equals(done.pointLedgerStatusCd)) throw new IllegalStateException("결제하지 못해 이미 풀린 주문이다: " + orderId);   // 돌려준 돈을 또 쓴 것으로 답하면 안 된다
            if (-done.pointAmt != amt) throw new BusinessException(ErrorCode.POINT_REQUEST_KEY_REUSED, "이 주문은 다른 금액의 적립금을 이미 쓰고 있습니다.");
            return used(done);
        }
        List<Deduction> ds = take(mapper.findSpendable(memberId, today()), amt);
        long got = ds.stream().mapToLong(Deduction::deductedAmt).sum();
        if (got < amt) throw new BusinessException(ErrorCode.POINT_NOT_ENOUGH, "쓸 수 있는 적립금이 모자랍니다.", Map.of("availableAmt", got));
        PointLedgerRow r = row(memberId, useKey(orderId), "USE", "SCHEDULED", -amt);
        r.orderId = orderId;
        r.transactionDesc = "주문에 사용";
        r.pointDeductionJson = JSON.writeValueAsString(ds);
        insert(r);
        return used(r);
    }

    /** 결제가 끝났다. 회원이 아니라 주문으로 원장 행을 찾는다. 이미 확정했거나 적립금을 쓰지 않은 주문이면 아무 일도 없다 */
    public void confirmUse(long orderId) {
        PointLedgerRow r = lockUse(orderId);
        if (r == null || "CONFIRMED".equals(r.pointLedgerStatusCd)) return;
        if ("CANCELED".equals(r.pointLedgerStatusCd)) throw new IllegalStateException("이미 풀린 적립금 사용이다: 주문 " + orderId);   // 늦은 승인. 부르는 쪽이 이상 승인으로 다룬다
        r.pointLedgerStatusCd = "CONFIRMED";
        r.confirmedAt = now();
        update(r);
    }

    /** 결제하지 못하고 끝났다(만료, 실패). 잡아 둔 것을 원래 적립 건에 되돌린다. 그사이 기한이 지난 건은 유예 기한으로 다시 준다 */
    public void releaseUse(long orderId) {
        PointLedgerRow r = lockUse(orderId);
        if (r == null || "CANCELED".equals(r.pointLedgerStatusCd)) return;
        if ("CONFIRMED".equals(r.pointLedgerStatusCd)) throw new IllegalStateException("확정된 사용은 환불로 되돌린다: 주문 " + orderId);
        List<Deduction> after = new ArrayList<>();
        for (Deduction d : deductions(r)) {
            PointLedgerRow lot = mapper.find(d.accrualLedgerId());
            giveBack(lot, d.deductedAmt());
            after.add(new Deduction(d.accrualLedgerId(), d.deductedAmt(), d.deductedAmt()));
            if (lot.expiresDt.isBefore(today())) {   // 원래 건은 소멸시키고 같은 금액을 새로 준다. 그래야 원장의 합계가 잔액과 맞는다
                expireLot(lot, d.deductedAmt(), "EXPIRE:" + lot.pointLedgerId + ":RELEASE:" + r.pointLedgerId);
                reissue(r.memberId, "REISSUE:RELEASE:" + r.pointLedgerId + ":" + lot.pointLedgerId, lot, d.deductedAmt(), r.orderId, null, null);
            }
        }
        r.pointDeductionJson = JSON.writeValueAsString(after);
        r.pointLedgerStatusCd = "CANCELED";
        r.canceledAt = now();
        update(r);
    }

    /**
     * 환불로 쓴 적립금을 되돌린다 (12-3 A). 종류별 금액은 주문 상품에 나눠 둔 두 금액이다.
     * 원래 기한이 지났거나 유예 일수 안에 끝나는 건은 유예 기한을 준 새 적립으로 준다. 쓴 금액보다 많이 되돌릴 수 없다. 환불 요청 하나에 한 번
     */
    public Restored restoreUse(long memberId, long orderId, long refundRequestId, Long claimId, long purchaseAmt, long otherAmt) {
        RestoredWithFee r = restoreUse(memberId, orderId, refundRequestId, claimId, purchaseAmt, otherAmt, 0);
        return new Restored(r.originalAmt(), r.reissuedAmt());
    }

    /**
     * 되돌린 다음 바로 그 적립금에서 반품 배송비를 뺀다 (PYC-247 A). 원장에는 되돌림과 배송비가 따로 두 줄로 남는다.
     * 빼는 차례는 그 밖의 적립금(기한이 이른 것부터) → 구매 적립금이고, 손해 배상으로 준 것에서는 빼지 않는다. 모자라면 뺄 수 있는 만큼만 뺀다.
     */
    public RestoredWithFee restoreUse(long memberId, long orderId, long refundRequestId, Long claimId, long purchaseAmt, long otherAmt, long feeAmt) {
        if (purchaseAmt < 0 || otherAmt < 0 || feeAmt < 0) throw new IllegalArgumentException("되돌릴 금액은 0 이상");
        long owner = lockOwner(memberId);
        PointLedgerRow use = mapper.findByKey(useKey(orderId));
        if (purchaseAmt + otherAmt == 0) return new RestoredWithFee(0, 0, 0);
        if (use == null || !"CONFIRMED".equals(use.pointLedgerStatusCd)) throw new IllegalStateException("확정된 적립금 사용이 없음: 주문 " + orderId);
        String key = "USE_CANCEL:" + refundRequestId + ":" + use.pointLedgerId, feeKey = "RETURN_FEE:" + refundRequestId;
        PointLedgerRow done = mapper.findByKey(key);
        List<PointLedgerRow> again = mapper.findReissuedOfRefund(refundRequestId);
        if (done != null || !again.isEmpty()) {
            PointLedgerRow fee = mapper.findByKey(feeKey);
            return new RestoredWithFee(done == null ? 0 : done.pointAmt, again.stream().mapToLong(x -> x.pointAmt).sum(), fee == null ? 0 : -fee.pointAmt);
        }

        List<Back> backs = backs(use, owner, orderId, purchaseAmt, otherAmt);
        Map<Long, Long> toOriginal = new HashMap<>();
        Map<Back, PointLedgerRow> now = new HashMap<>();
        long back = 0, renewed = 0;
        for (Back b : backs) {
            if (b.reissue()) {
                now.put(b, reissue(owner, "REISSUE:" + refundRequestId + ":" + b.lot().pointLedgerId, b.lot(), b.amt(), orderId, refundRequestId, claimId));
                renewed += b.amt();
            } else {
                giveBack(b.lot(), b.amt());
                now.put(b, b.lot());
                toOriginal.put(b.lot().pointLedgerId, b.amt());
                back += b.amt();
            }
        }
        if (back > 0) {
            PointLedgerRow r = row(owner, key, "USE_CANCEL", "CONFIRMED", back);
            r.originalPointLedgerId = use.pointLedgerId;
            r.transactionDesc = "주문 취소로 되돌림";
            r.orderId = orderId;
            r.refundRequestId = refundRequestId;
            r.claimId = claimId;
            insert(r);
            use.pointDeductionJson = JSON.writeValueAsString(deductions(use).stream()
                    .map(d -> new Deduction(d.accrualLedgerId(), d.deductedAmt(), d.restoredAmt() + toOriginal.getOrDefault(d.accrualLedgerId(), 0L))).toList());
            update(use);
        }

        Map<Back, Long> fees = fees(backs, feeAmt);
        long taken = fees.values().stream().mapToLong(x -> x).sum();
        if (taken > 0) {
            List<Deduction> from = new ArrayList<>();
            fees.forEach((b, x) -> {
                PointLedgerRow lot = now.get(b);
                lot.remainingAmt -= x;
                update(lot);
                from.add(new Deduction(lot.pointLedgerId, x, 0));
            });
            PointLedgerRow r = row(owner, feeKey, "RETURN_SHIPPING_FEE_DEDUCTION", "CONFIRMED", -taken);
            r.transactionDesc = "반품 배송비";
            r.orderId = orderId;
            r.refundRequestId = refundRequestId;
            r.claimId = claimId;
            r.pointDeductionJson = JSON.writeValueAsString(from);
            insert(r);
        }
        return new RestoredWithFee(back, renewed, taken);
    }

    /** 저장하기 전에 보는 금액: 되돌린 적립금에서 뺄 수 있는 배송비. restoreUse와 같은 계산이다. 읽기만 한다 */
    @Transactional(readOnly = true, propagation = org.springframework.transaction.annotation.Propagation.SUPPORTS)
    public long previewReturnFee(long memberId, long orderId, long purchaseAmt, long otherAmt, long feeAmt) {
        PointLedgerRow use = mapper.findByKey(useKey(orderId));
        if (use == null || !"CONFIRMED".equals(use.pointLedgerStatusCd) || purchaseAmt + otherAmt == 0) return 0;
        return fees(backs(use, survivorOf(memberId), orderId, purchaseAmt, otherAmt), feeAmt).values().stream().mapToLong(x -> x).sum();
    }

    /** 되돌릴 적립 건 하나. reissue면 기한을 늘려 새로 준다 */
    private record Back(PointLedgerRow lot, long amt, boolean reissue) {}

    private List<Back> backs(PointLedgerRow use, long owner, long orderId, long purchaseAmt, long otherAmt) {
        LocalDate grace = today().plusDays(policy.number(PolicyKey.POINT_RESTORE_GRACE_DAYS));
        long[] left = {purchaseAmt, otherAmt};
        List<Back> out = new ArrayList<>();
        for (Deduction d : deductions(use)) {
            PointLedgerRow lot = mapper.find(d.accrualLedgerId());
            int k = "PURCHASE".equals(lot.pointKindCd) ? 0 : 1;
            long amt = Math.min(left[k], d.deductedAmt() - d.restoredAmt() - mapper.sumReissued(orderId, lot.pointLedgerId));
            if (amt <= 0) continue;
            left[k] -= amt;
            out.add(new Back(lot, amt, lot.memberId != owner || lot.expiresDt.isBefore(grace)));
        }
        if (left[0] + left[1] > 0) throw new IllegalStateException("쓴 적립금보다 많이 되돌리려 함: 주문 " + orderId + ", 남은 " + left[0] + ", " + left[1]);
        return out;
    }

    /** 되돌리는 건마다 뺄 배송비. 되돌린 금액을 넘지 않으므로 고객이 따로 갖고 있던 적립금은 건드리지 않는다 */
    private Map<Back, Long> fees(List<Back> backs, long feeAmt) {
        Map<Back, Long> out = new LinkedHashMap<>();
        long left = feeAmt;
        if (left == 0) return out;
        for (Back b : backs.stream().sorted(Comparator.comparing((Back b) -> "PURCHASE".equals(b.lot().pointKindCd)).thenComparing(b -> b.lot().expiresDt).thenComparing(b -> b.lot().pointLedgerId)).toList()) {
            if (left == 0) break;
            if (feeProtected(b.lot())) continue;
            long x = Math.min(left, b.amt());
            out.put(b, x);
            left -= x;
        }
        return out;
    }

    // ---------------------------------------------------------------- 거두기, 소멸, 옮기기

    /**
     * 확정된 적립을 거둔다 (12-3 A, PYC-210 A, PYC-256 B). 지급 건마다 셈한다: 이번에 거둘 금액 = 지금까지 거둬야 할 합계 − 쓰지 못하고 사라진 금액 − 이미 거둔 금액 − 환불에서 뺀 금액.
     * 그 지급 건에서 나온 것(다시 준 건, 계정 합치기로 옮긴 건도)에서 먼저, 모자라면 다른 적립금에서 기한이 이른 것부터 뺀다. 처음 준 금액을 넘겨 거두지 않는다.
     * 모자란 금액은 돌려주기만 하고, 사라진 금액은 모자란 금액이 아니다. 잔액은 음수가 되지 않는다. 환불에서 빼거나 알리는 일은 부르는 쪽이 같은 트랜잭션에서 한다.
     *
     * @param cause                 거두는 원인. 예: CLAIM_ITEM:{클레임 상품}:{승인 수량 누계}, RESTRICT:{노출 제한}. 같은 원인으로 다시 오면 처음 결과를 돌려주고 더 거두지 않는다
     * @param dueTotalAmt           <b>지금까지의 합계</b>: 처음 준 금액 − 지금 받을 몫. 이번에 늘어난 금액이 아니다
     * @param deductedFromRefundAmt 이 지급 건에서 거두지 못해 이미 환불에서 뺀 금액의 합계. 빠뜨리면 고객에게 두 번 받는다
     */
    public Clawback clawbackTo(long pointLedgerId, String cause, long dueTotalAmt, long deductedFromRefundAmt, Long claimId, Long refundRequestId) {
        if (dueTotalAmt < 0 || deductedFromRefundAmt < 0) throw new IllegalArgumentException("거둘 금액은 0 이상");
        PointLedgerRow at = mapper.find(pointLedgerId);
        if (at == null) throw new IllegalStateException("적립 행이 없음: " + pointLedgerId);
        long owner = lockOwner(at.memberId);   // 사용, 소멸, 회수가 모두 이 줄을 선다. 아래의 셈은 잠근 뒤에 다시 읽은 원장으로 한다
        PointLedgerRow a = mapper.find(pointLedgerId);
        if (!"ACCRUAL".equals(a.pointTransactionTypeCd) || !"CONFIRMED".equals(a.pointLedgerStatusCd)) throw new IllegalStateException("확정된 적립만 거둔다. 예정은 취소한다: " + pointLedgerId);
        String key = "CLAWBACK:" + pointLedgerId + ":" + cause;
        PointLedgerRow done = mapper.findByKey(key);
        if (done != null) {
            if ("CANCELED".equals(done.pointLedgerStatusCd)) return new Clawback(null, 0, -done.pointAmt);   // 처음에 한 푼도 거두지 못하고 끝난 요청 (D23-66)
            long asked = collectable(a, dueTotalAmt, deductedFromRefundAmt, done.pointLedgerId);
            return new Clawback(done.pointLedgerId, -done.pointAmt, Math.max(0, asked + done.pointAmt));
        }
        long want = collectable(a, dueTotalAmt, deductedFromRefundAmt, Long.MAX_VALUE);
        List<PointLedgerRow> lots = new ArrayList<>(mapper.findSpendable(owner, today())), own = new ArrayList<>();
        for (PointLedgerRow l : lots) if (first(l).pointLedgerId == pointLedgerId) own.add(l);
        lots.removeAll(own);
        lots.addAll(0, own);   // 나머지 순서(기한이 이른 것부터)는 그대로
        List<Deduction> ds = want == 0 ? List.of() : take(lots, want);
        long got = ds.stream().mapToLong(Deduction::deductedAmt).sum();
        if (want == 0) return new Clawback(null, 0, 0);
        if (got == 0) {
            // 거둔 것이 없어도 이 요청이 끝났다는 줄을 남긴다. 뒤에 적립금이 생긴 다음 같은 요청이 다시 와도 거두지 않게 한다 (D23-66).
            // 취소 상태라 잔액, 거둔 금액, 통계에 들어가지 않고 고객 내역에도 나오지 않는다. 금액은 그때 거두려던 금액, 적립 건은 키에 있다
            PointLedgerRow none = row(owner, key, "ACCRUAL_CANCEL", "CANCELED", -want);
            none.canceledAt = now();
            none.transactionDesc = "적립 회수: 거둘 적립금 없음";
            none.orderId = a.orderId;
            none.orderItemId = a.orderItemId;
            none.claimId = claimId;
            none.refundRequestId = refundRequestId;
            insert(none);
            return new Clawback(null, 0, want);
        }
        PointLedgerRow r = row(owner, key, "ACCRUAL_CLAWBACK", "CONFIRMED", -got);
        r.originalPointLedgerId = pointLedgerId;
        r.transactionDesc = "적립 회수";
        r.pointDeductionJson = JSON.writeValueAsString(ds);
        r.orderId = a.orderId;
        r.orderItemId = a.orderItemId;
        r.claimId = claimId;
        r.refundRequestId = refundRequestId;
        return new Clawback(insert(r), got, want - got);
    }

    /**
     * 저장하기 전에 보는 회수: 거둘 금액(takenAmt)과 모자랄 금액(shortageAmt). clawbackTo와 같은 셈이고 읽기만 한다. 아직 하지 않은 새 원인을 물을 때 쓴다.
     *
     * @param restoringAmt 같은 처리에서 먼저 되돌릴 적립금. 거둘 수 있는 잔액으로 본다
     */
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public Clawback previewClawbackTo(long pointLedgerId, long dueTotalAmt, long deductedFromRefundAmt, long restoringAmt) {
        PointLedgerRow a = mapper.find(pointLedgerId);
        if (a == null || !"ACCRUAL".equals(a.pointTransactionTypeCd) || !"CONFIRMED".equals(a.pointLedgerStatusCd)) return new Clawback(null, 0, 0);
        long want = collectable(a, dueTotalAmt, deductedFromRefundAmt, Long.MAX_VALUE), got = Math.min(want, mapper.sumSpendable(survivorOf(a.memberId), today()) + restoringAmt);
        return new Clawback(null, got, want - got);
    }

    /** 이 지급 건에서 쓰지 못하고 사라진 금액. 다시 준 건과 옮긴 건의 소멸까지 이어 센다. 매일 검증이 "거둬야 할 합계 − 사라진 금액 − 거둔 금액"을 볼 때 쓴다 */
    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public long lapsed(long pointLedgerId) { return mapper.sumLapsed(pointLedgerId, today()); }

    /** beforeId: 이 원장 행보다 먼저 거둔 것만 뺀다. 같은 요청이 다시 왔을 때 그때의 셈을 하려고 */
    private long collectable(PointLedgerRow a, long dueTotalAmt, long deductedFromRefundAmt, long beforeId) {
        return Math.max(0, Math.min(dueTotalAmt, a.pointAmt) - mapper.sumLapsed(a.pointLedgerId, today()) - mapper.sumClawedBack(a.pointLedgerId, beforeId) - deductedFromRefundAmt);
    }

    /** 유효기한이 지난 적립 건의 남은 금액을 없앤다. 회원 한 명이 트랜잭션 하나. 없앤 금액을 돌려준다 */
    public long expire(long memberId) {
        lockMember(memberId);
        long sum = 0;
        for (PointLedgerRow lot : mapper.findExpired(memberId, today())) {
            long amt = lot.remainingAmt;
            expireLot(lot, amt, "EXPIRE:" + lot.pointLedgerId);
            sum += amt;
        }
        return sum;
    }

    /**
     * 탈퇴가 확정된 회원의 남은 적립금을 없앤다 (PYC-244 B). 유효기한이 지나 사라진 것과 다른 유형으로 적는다. 탈퇴 확정 트랜잭션 안에서 부른다.
     * 기한이 지난 것은 먼저 소멸로 적고, 예정 적립은 취소한다. 두 번 불러도 한 번이다. 결제를 기다리는 주문이 적립금을 잡고 있으면 409
     *
     * @return 이번에 없앤 금액. 남은 것이 없거나 이미 했으면 0
     */
    public long forfeit(long memberId) {
        lockMember(memberId);
        String key = "WITHDRAWAL_FORFEITURE:" + memberId;
        if (existing(key, memberId) != null) return 0;
        List<PointLedgerRow> scheduled = mapper.findScheduled(memberId);
        if (scheduled.stream().anyMatch(s -> "USE".equals(s.pointTransactionTypeCd))) throw new BusinessException(ErrorCode.POINT_IN_USE, "결제가 끝나지 않은 주문이 적립금을 쓰고 있습니다.");
        for (PointLedgerRow s : scheduled) cancelScheduled(s.pointLedgerId);
        expire(memberId);
        // 손해를 물어 준 보상은 없애지 않는다 (적립금소멸-1 A). 나머지 유형의 구분은 8번이 설계 중이라 여기 한 곳에서만 가른다
        List<PointLedgerRow> lots = mapper.findSpendable(memberId, today()).stream().filter(l -> !compensation(l)).toList();
        long all = lots.stream().mapToLong(l -> l.remainingAmt).sum();
        if (all == 0) return 0;
        PointLedgerRow r = row(memberId, key, "WITHDRAWAL_FORFEITURE", "CONFIRMED", -all);
        r.transactionDesc = "탈퇴로 사라짐";
        r.pointDeductionJson = JSON.writeValueAsString(take(lots, all));
        insert(r);
        return all;
    }

    /** 소멸시킬 것이 있는 회원. 회원 번호 순으로 이어 읽는다 */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public List<Long> membersToExpire(long afterMemberId, int limit) { return mapper.findMembersToExpire(today(), afterMemberId, limit); }

    /** confirmedAmt: 옮긴 잔액, scheduledCnt·scheduledAmt: 회원 번호를 바꾼 예정 적립 */
    public record Moved(long confirmedAmt, int scheduledCnt, long scheduledAmt) {}

    /**
     * 계정 병합 (병합 규칙은 8번 확정설계_회원.md 3장). 병합 이력을 넣기 전에, 같은 트랜잭션에서 부른다.
     * 쓸 수 있는 적립 건은 종류와 유효기한 그대로 이동 두 행으로 옮긴다. 예정 적립은 아직 잔액이 아니라 회원 번호만 바꾼다.
     * 결제가 끝나지 않은 주문이 적립금을 잡아 두고 있으면 409
     */
    public Moved move(long fromMemberId, long toMemberId) {
        if (fromMemberId == toMemberId) throw new IllegalArgumentException("같은 회원");
        for (long m : new TreeSet<>(List.of(fromMemberId, toMemberId))) lockMember(m);
        List<PointLedgerRow> scheduled = mapper.findScheduled(fromMemberId);
        if (scheduled.stream().anyMatch(s -> "USE".equals(s.pointTransactionTypeCd))) throw new BusinessException(ErrorCode.POINT_IN_USE, "결제가 끝나지 않은 주문이 적립금을 쓰고 있어 합칠 수 없습니다.");
        for (PointLedgerRow s : scheduled) {
            s.memberId = toMemberId;
            if (mapper.changeMember(s) != 1) throw new IllegalStateException("예정 적립의 회원을 바꾸지 못함: " + s.pointLedgerId);
        }
        long scheduledAmt = scheduled.stream().mapToLong(s -> s.pointAmt).sum();
        String key = "MOVE_OUT:" + fromMemberId + ":" + toMemberId;
        PointLedgerRow done = existing(key, fromMemberId);
        if (done != null) return new Moved(-done.pointAmt, scheduled.size(), scheduledAmt);
        List<PointLedgerRow> lots = mapper.findSpendable(fromMemberId, today());
        long all = lots.stream().mapToLong(l -> l.remainingAmt).sum();
        if (all == 0) return new Moved(0, scheduled.size(), scheduledAmt);
        for (PointLedgerRow l : lots) moveIn(l, l.remainingAmt, toMemberId, "MOVE_IN:" + l.pointLedgerId);
        PointLedgerRow out = row(fromMemberId, key, "MOVE_OUT", "CONFIRMED", -all);
        out.transactionDesc = "계정 합치기로 옮김";
        out.pointDeductionJson = JSON.writeValueAsString(take(lots, all));
        insert(out);
        return new Moved(all, scheduled.size(), scheduledAmt);
    }

    // ---------------------------------------------------------------- 도우미

    /** 그 주문의 사용 행. 잠근 뒤에 다시 읽는다 */
    private PointLedgerRow lockUse(long orderId) {
        PointLedgerRow at = mapper.findByKey(useKey(orderId));
        if (at == null) return null;   // 사용 행은 주문을 만드는 트랜잭션에서만 생긴다
        lockOwner(at.memberId);
        return mapper.findByKey(useKey(orderId));
    }

    private void moveIn(PointLedgerRow lot, long amt, long owner, String key) {
        PointLedgerRow in = row(owner, key, "MOVE_IN", "CONFIRMED", amt);
        in.pointKindCd = lot.pointKindCd;
        in.pointAccrualReasonCd = "MEMBER_MERGE";
        in.originalPointLedgerId = lot.pointLedgerId;
        in.transactionDesc = "계정 합치기로 받음";
        in.expiresDt = lot.expiresDt;
        in.remainingAmt = amt;
        insert(in);
    }

    private static String useKey(long orderId) { return "USE:" + orderId; }

    /** 앞에서부터 빼고 남은 금액을 줄인다. 모자라면 있는 만큼만 뺀다 */
    private List<Deduction> take(List<PointLedgerRow> lots, long amt) {
        long all = lots.stream().mapToLong(l -> l.remainingAmt).sum(), left = Math.min(amt, all);
        List<Deduction> ds = new ArrayList<>();
        for (PointLedgerRow l : lots) {
            long t = Math.min(left, l.remainingAmt);
            if (t == 0) continue;
            l.remainingAmt -= t;
            update(l);
            ds.add(new Deduction(l.pointLedgerId, t, 0));
            left -= t;
        }
        return ds;
    }

    private void giveBack(PointLedgerRow lot, long amt) {
        lot.remainingAmt += amt;
        update(lot);
    }

    private void expireLot(PointLedgerRow lot, long amt, String key) {
        PointLedgerRow r = row(lot.memberId, key, "EXPIRATION", "CONFIRMED", -amt);
        r.originalPointLedgerId = lot.pointLedgerId;
        r.transactionDesc = "유효기한이 지남";
        r.pointDeductionJson = JSON.writeValueAsString(List.of(new Deduction(lot.pointLedgerId, amt, 0)));
        insert(r);
        lot.remainingAmt -= amt;
        update(lot);
    }

    /** 손해를 물어 준 적립인지. 기한을 늘려 다시 준 건은 사유가 RESTORE로, 계정 합치기로 옮긴 건은 MEMBER_MERGE로 바뀌므로 처음 건까지 따라간다 */
    private boolean compensation(PointLedgerRow lot) { return List.of("CLAIM_COMPENSATION", "DAMAGE_COMPENSATION").contains(String.valueOf(first(lot).pointAccrualReasonCd)); }

    /** 배송비를 빼지 않을 건: 손해 배상, 그리고 손해 배상의 값이 생기기 전에 준 고객 보상(어느 쪽인지 알 수 없음, 8번) */
    private boolean feeProtected(PointLedgerRow lot) {
        PointLedgerRow f = first(lot);
        return "DAMAGE_COMPENSATION".equals(f.pointAccrualReasonCd) || "CLAIM_COMPENSATION".equals(f.pointAccrualReasonCd) && mapper.givenBeforeDamageReason(f.pointLedgerId);
    }

    /** 다시 주거나 옮긴 건이면 처음 준 건 */
    private PointLedgerRow first(PointLedgerRow lot) {
        PointLedgerRow l = lot;
        for (Long from = source(l); from != null; from = source(l)) l = mapper.find(from);
        return l;
    }

    private static Long source(PointLedgerRow l) {
        return l.restoredFromPointLedgerId != null ? l.restoredFromPointLedgerId : "MOVE_IN".equals(l.pointTransactionTypeCd) ? l.originalPointLedgerId : null;
    }

    private PointLedgerRow reissue(long memberId, String key, PointLedgerRow lot, long amt, Long orderId, Long refundRequestId, Long claimId) {
        LocalDate grace = today().plusDays(policy.number(PolicyKey.POINT_RESTORE_GRACE_DAYS));
        PointLedgerRow r = row(memberId, key, "RESTORE_REISSUE", "CONFIRMED", amt);
        r.pointKindCd = lot.pointKindCd;
        r.pointAccrualReasonCd = "RESTORE";
        r.restoredFromPointLedgerId = lot.pointLedgerId;
        r.transactionDesc = "기한을 늘려 다시 줌";
        r.expiresDt = lot.expiresDt.isAfter(grace) ? lot.expiresDt : grace;   // 합친 계정이라 새 행으로 줄 때 원래 기한이 더 길면 그대로
        r.remainingAmt = amt;
        r.orderId = orderId;
        r.refundRequestId = refundRequestId;
        r.claimId = claimId;
        insert(r);
        return r;
    }

    private Used used(PointLedgerRow r) {
        long purchase = 0, other = 0;
        for (Deduction d : deductions(r)) {
            if ("PURCHASE".equals(mapper.find(d.accrualLedgerId()).pointKindCd)) purchase += d.deductedAmt();
            else other += d.deductedAmt();
        }
        return new Used(r.pointLedgerId, purchase, other);
    }

    private static List<Deduction> deductions(PointLedgerRow r) { return List.of(JSON.readValue(r.pointDeductionJson, Deduction[].class)); }

    private PointLedgerRow lockRow(long id) {
        PointLedgerRow at = mapper.find(id);
        if (at == null) throw new IllegalStateException("적립금 원장 행이 없음: " + id);
        lockOwner(at.memberId);
        return mapper.find(id);
    }

    /** 이미 처리한 요청. 합치기 전에 옛 계정에 적힌 행도 같은 사람의 것이다 */
    private PointLedgerRow existing(String key, long memberId) {
        PointLedgerRow r = mapper.findByKey(key);
        if (r != null && !withAbsorbed(memberId).contains(r.memberId)) throw new IllegalStateException("다른 회원의 원장 키: " + key);
        return r;
    }

    private PointLedgerRow row(long memberId, String key, String type, String status, long amt) {
        if (key == null || key.isBlank() || key.length() > 100) throw new IllegalArgumentException("원장 키는 1~100자: " + key);
        PointLedgerRow r = new PointLedgerRow();
        r.memberId = memberId;
        r.ledgerKeyVal = key;
        r.pointTransactionTypeCd = type;
        r.pointLedgerStatusCd = status;
        r.pointAmt = amt;
        if ("CONFIRMED".equals(status)) r.confirmedAt = now();
        return r;
    }

    private long insert(PointLedgerRow r) {
        mapper.insert(r);
        return r.pointLedgerId;
    }

    private void update(PointLedgerRow r) {
        if (mapper.update(r) != 1) throw new IllegalStateException("적립금 원장 행을 고치지 못함: " + r.pointLedgerId);
    }

    private LocalDate usable(LocalDate d) {
        if (d == null || d.isBefore(today())) throw new IllegalArgumentException("유효기한은 오늘 이후여야 함: " + d);
        return d;
    }

    private Collection<Long> withAbsorbed(long memberId) {
        TreeSet<Long> ids = new TreeSet<>(List.of(memberId));
        merges.ifAvailable(m -> ids.addAll(m.absorbedBy(memberId)));
        return ids;
    }

    /** 원래 회원과 지금 적립금을 가진 회원을 번호 순으로 잠근다. 잠그는 사이 계정이 합쳐졌으면 다시 해 달라고 한다 */
    private long lockOwner(long memberId) {
        long owner = survivorOf(memberId);
        for (long m : new TreeSet<>(List.of(memberId, owner))) lockMember(m);
        if (survivorOf(memberId) != owner) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "계정이 방금 합쳐졌습니다. 다시 시도해 주세요.");
        return owner;
    }

    private long survivorOf(long memberId) {
        MemberMergeView m = merges.getIfAvailable();
        return m == null ? memberId : m.survivorOf(memberId);
    }

    private LocalDate today() { return LocalDate.now(clock); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
