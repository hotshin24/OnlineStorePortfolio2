package com.shop.payment.deposit;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.point.MemberMergeView;
import com.shop.payment.point.PointLedgerService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 예치금 원장을 바꾸는 유일한 창구 (2차, 12-2 A, 12-4 A, 12-5 C, PYC-94 C, PYC-229 A, PYC-231 A, AD-60 수정 A).
 * <ul>
 * <li>모두 호출한 쪽의 트랜잭션에서 돌고, 맨 처음에 회원 행을 배타로 잠근다. 잠그는 차례와 주의할 점은 {@link PointLedgerService}와 같다.</li>
 * <li>같은 원인은 같은 키라 한 번만 들어간다. 다시 부르면 앞 결과를 돌려준다. 같은 키인데 금액이 다르면 거절한다.</li>
 * <li>들어오는 즉시 확정이라 상태가 없다. 결제하지 못한 주문은 되돌리는 행을 넣는다.</li>
 * <li>쓸 때는 카드성부터 빼고, 출금은 현금성에서만 한다 (12-2 A).</li>
 * <li>계정이 합쳐진 뒤 옛 회원의 사용을 되돌리면, 옛 입금 건에 되돌린 다음 남는 회원에게 옮기는 행을 함께 남긴다. 그래야 회원마다 원장의 합과 잔액이 맞는다.</li>
 * </ul>
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class DepositLedgerService {

    /** 입금 한 건. sourceCd: CARD_LIKE, CASH_LIKE, OTHER. REFUND_CREDIT이면 paymentRefundId, 보상이면 claimId가 필요하다 */
    public record Credit(long memberId, String key, String reasonCd, String sourceCd, long amt, String desc, Long paymentId, Long paymentRefundId, Long orderId, Long orderItemId,
                         Long claimId, Long refundRequestId) {}

    /** 관리자 조정. 언제나 다른 관리자의 승인이 있어야 한다 (AD-60 수정 A). originalDepositLedgerId가 있으면 오류 정정이고, 뺄 때는 꼭 있어야 한다 */
    public record Adjustment(long memberId, String key, long amt, String reason, String desc, long requestedByAdminUserId, long approvedByAdminUserId, Long originalDepositLedgerId) {}

    /** takenAmt: 실제로 뺀 금액, shortageAmt: 잔액이 모자라 빼지 못한 금액 */
    public record Recovered(Long depositLedgerId, long takenAmt, long shortageAmt) {}

    /** 차감 내역 한 줄 */
    record Deduction(long creditLedgerId, long deductedAmt, long restoredAmt) {}

    /** 서버가 정해진 원인으로 넣는 입금. 관리자 조정과 계정 합치기는 따로 있는 메서드로만 넣는다 */
    private static final Set<String> CREDIT_REASONS = Set.of("REFUND_CREDIT", "VIRTUAL_ACCOUNT_OVERPAYMENT", "DELAY_COMPENSATION", "CLAIM_COMPENSATION");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final DepositLedgerMapper mapper;
    private final PointLedgerService points;
    private final ObjectProvider<MemberMergeView> merges;

    public DepositLedgerService(DepositLedgerMapper mapper, PointLedgerService points, ObjectProvider<MemberMergeView> merges) {
        this.mapper = mapper;
        this.points = points;
        this.merges = merges;
    }

    /** 쓸 수 있는 예치금. 화면 표시용이면 잠그지 않은 값이다 */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public long balance(long memberId) { return mapper.sumRemaining(memberId, false); }

    /** 출금할 수 있는 예치금: 현금성 입금 건의 남은 금액 */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public long payoutable(long memberId) { return mapper.sumRemaining(memberId, true); }

    // ---------------------------------------------------------------- 입금

    /** 환불, 가상계좌 과오입금, 보상으로 넣는다. 금액이 0이면 만들지 않고 null. 합쳐진 계정이면 남는 회원에게 넣는다 */
    public Long credit(Credit c) {
        if (!CREDIT_REASONS.contains(c.reasonCd())) throw new IllegalArgumentException("이 메서드로 넣을 수 없는 사유: " + c.reasonCd());
        if (c.amt() < 0) throw new IllegalArgumentException("입금 금액은 0 이상: " + c.amt());
        if (c.amt() == 0) return null;
        long owner = lockOwner(c.memberId());
        DepositLedgerRow done = same(c.key(), c.amt(), owner);
        if (done != null) return done.depositLedgerId;
        DepositLedgerRow r = lot(owner, c.key(), "CREDIT", c.amt(), c.reasonCd(), c.sourceCd());
        r.transactionDesc = c.desc();
        r.paymentId = c.paymentId();
        r.paymentRefundId = c.paymentRefundId();
        r.orderId = c.orderId();
        r.orderItemId = c.orderItemId();
        r.claimId = c.claimId();
        r.refundRequestId = c.refundRequestId();
        return insert(r);
    }

    /** 관리자가 준다. 출처는 기타라 출금할 수 없다. 원래 원장을 가리키면 오류 정정이고 출처를 그 건에서 이어받는다. 권한은 부르는 쪽이 본다 */
    public long creditByAdmin(Adjustment a) {
        requireAdjustment(a);
        long owner = lockOwner(a.memberId());
        DepositLedgerRow done = same(a.key(), a.amt(), owner);
        if (done != null) return done.depositLedgerId;
        DepositLedgerRow o = original(a, owner);
        DepositLedgerRow r = lot(owner, a.key(), "CREDIT", a.amt(), o == null ? "ADMIN_ADJUSTMENT" : "ERROR_CORRECTION", o == null || o.depositSourceTypeCd == null ? "OTHER" : o.depositSourceTypeCd);
        fill(r, a);
        return insert(r);
    }

    /** 관리자가 잘못 준 것을 뺀다. 원래 거래가 입금이면 그 건에서 먼저 뺀다. 모자라면 409이고 아무것도 빼지 않는다 */
    public long debitByAdmin(Adjustment a) {
        requireAdjustment(a);
        if (a.originalDepositLedgerId() == null) throw new IllegalArgumentException("빼는 정정은 원래 거래가 있어야 한다");
        long owner = lockOwner(a.memberId());
        DepositLedgerRow done = same(a.key(), -a.amt(), owner);
        if (done != null) return done.depositLedgerId;
        long from = original(a, owner).depositLedgerId;
        List<DepositLedgerRow> lots = new ArrayList<>(mapper.findLots(owner));
        lots.sort((x, y) -> Boolean.compare(y.depositLedgerId == from, x.depositLedgerId == from));   // 나머지 순서는 그대로
        DepositLedgerRow r = row(owner, a.key(), "ADJUSTMENT", -a.amt());
        r.depositDeductionJson = json(takeAll(lots, a.amt()));
        fill(r, a);
        return insert(r);
    }

    // ---------------------------------------------------------------- 주문에서 쓰기

    /** 주문을 만들 때 쓴다. 주문마다 한 번. 카드성부터 빼고, 모자라면 409이고 아무것도 빼지 않는다 */
    public long use(long memberId, long orderId, long amt) {
        if (amt <= 0) throw new IllegalArgumentException("사용 금액은 1원 이상: " + amt);
        points.lockMember(memberId);
        DepositLedgerRow done = same(useKey(orderId), -amt, memberId);
        if (done != null) {
            if (mapper.findByKey(closeKey(orderId)) != null) throw new IllegalStateException("결제하지 못해 이미 되돌린 주문이다: " + orderId);   // 돌려준 돈을 또 쓴 것으로 답하면 안 된다
            return done.depositLedgerId;
        }
        DepositLedgerRow r = row(memberId, useKey(orderId), "USE", -amt);
        r.orderId = orderId;
        r.transactionDesc = "주문에 사용";
        r.depositDeductionJson = json(takeAll(mapper.findLots(memberId), amt));
        return insert(r);
    }

    /** 결제하지 못하고 끝난 주문(만료, 실패, 결제 전 취소). 쓴 것을 모두 되돌린다. 예치금을 쓰지 않은 주문이면 아무 일도 없다 */
    public void releaseUse(long orderId) {
        DepositLedgerRow use = lockRow(mapper.findByKey(useKey(orderId)));
        if (use == null || mapper.findByKey(closeKey(orderId)) != null) return;
        if (deductions(use).stream().anyMatch(d -> d.restoredAmt() > 0)) throw new IllegalStateException("이미 환불로 되돌린 사용이다: 주문 " + orderId);
        restore(use, closeKey(orderId), "USE_CANCEL", -use.depositAmt, null, null);
    }

    /** 환불로 쓴 예치금을 되돌린다. 나눠 되돌릴 때는 쓴 차례의 반대로, 현금성 → 기타 → 카드성 순이다 (PYC-246 A). 뺀 입금 건에 되돌리므로 유형이 바뀌지 않고 유형마다 쓴 금액을 넘지 않는다. 쓴 금액보다 많이 되돌릴 수 없다. 환불 요청 하나에 한 번. 되돌린 행 번호, 0원이면 null */
    public Long restoreUse(long orderId, long refundRequestId, Long claimId, long amt) {
        if (amt < 0) throw new IllegalArgumentException("되돌릴 금액은 0 이상: " + amt);
        if (amt == 0) return null;
        DepositLedgerRow use = lockRow(mapper.findByKey(useKey(orderId)));
        if (use == null || mapper.findByKey(closeKey(orderId)) != null) throw new IllegalStateException("되돌릴 예치금 사용이 없음: 주문 " + orderId);
        String key = "USE_CANCEL:" + refundRequestId + ":" + use.depositLedgerId;
        DepositLedgerRow done = same(key, amt, survivorOf(use.memberId));
        return done != null ? done.depositLedgerId : Long.valueOf(restore(use, key, "USE_CANCEL", amt, refundRequestId, claimId));
    }

    // ---------------------------------------------------------------- 출금

    /** 출금을 신청하는 순간 잔액에서 뺀다(잔액 예약). 현금성에서만. 모자라면 409. 신청 행을 넣은 트랜잭션에서 부른다 (PYC-231 A) */
    public long reservePayout(long memberId, long payoutRequestId, long amt) {
        if (amt <= 0) throw new IllegalArgumentException("출금 금액은 1원 이상: " + amt);
        points.lockMember(memberId);
        DepositLedgerRow done = same("PAYOUT:" + payoutRequestId, -amt, memberId);
        if (done != null) return done.depositLedgerId;
        DepositLedgerRow r = row(memberId, "PAYOUT:" + payoutRequestId, "PAYOUT", -amt);
        r.depositPayoutRequestId = payoutRequestId;
        r.transactionDesc = "출금 신청";
        r.depositDeductionJson = json(takeAll(mapper.findLots(memberId).stream().filter(l -> "CASH_LIKE".equals(l.depositSourceTypeCd)).toList(), amt));
        return insert(r);
    }

    /** 출금이 취소되거나 끝내 실패했거나, 보낸 돈이 되돌아왔다. 뺀 금액을 모두 되돌린다. 한 번만 (PYC-237 조건부 A, PYC-241 A) */
    public void cancelPayout(long payoutRequestId) {
        DepositLedgerRow p = lockRow(mapper.findPayout(payoutRequestId));
        if (p == null) throw new IllegalStateException("출금 원장 행이 없음: " + payoutRequestId);
        String key = "PAYOUT_CANCEL:" + payoutRequestId;
        if (mapper.findByKey(key) == null) restore(p, key, "PAYOUT_CANCEL", -p.depositAmt, null, null);
    }

    // ---------------------------------------------------------------- 과다 환불 회수, 옮기기

    /** 더 돌려준 환불을 고객의 동의를 받아 예치금에서 거둔다 (5-7 A). 있는 만큼만 빼고 모자란 금액을 돌려준다. 잔액은 음수가 되지 않는다 */
    public Recovered recoverOverRefund(long memberId, long paymentRefundId, long amt) {
        if (amt <= 0) throw new IllegalArgumentException("거둘 금액은 1원 이상: " + amt);
        long owner = lockOwner(memberId);
        String key = "OVER_REFUND_RECOVERY:" + paymentRefundId;
        DepositLedgerRow done = mapper.findByKey(key);
        if (done != null) requireOwner(done, owner);
        if (done != null) return new Recovered(done.depositLedgerId, -done.depositAmt, Math.max(0, amt + done.depositAmt));
        List<Deduction> ds = take(mapper.findLots(owner), amt);
        long got = total(ds);
        if (got == 0) return new Recovered(null, 0, amt);
        DepositLedgerRow r = row(owner, key, "OVER_REFUND_RECOVERY", -got);
        r.paymentRefundId = paymentRefundId;
        r.transactionDesc = "더 돌려준 환불을 거둠";
        r.depositDeductionJson = json(ds);
        return new Recovered(insert(r), got, amt - got);
    }

    /** 계정 병합. 병합 이력을 넣기 전에 같은 트랜잭션에서 부른다. 입금 건의 출처를 그대로 옮긴다. 옮긴 금액을 돌려준다 */
    public long move(long fromMemberId, long toMemberId) {
        if (fromMemberId == toMemberId) throw new IllegalArgumentException("같은 회원");
        points.lockMembers(List.of(fromMemberId, toMemberId));
        List<DepositLedgerRow> lots = mapper.findLots(fromMemberId);
        String key = "MOVE_OUT:" + fromMemberId + ":" + toMemberId;
        DepositLedgerRow done = mapper.findByKey(key);
        if (done != null) return -done.depositAmt;
        return forward(fromMemberId, toMemberId, key, take(lots, Long.MAX_VALUE));
    }

    // ---------------------------------------------------------------- 도우미

    /** 뺀 입금 건에 나중에 뺀 것부터 되돌리고 되돌림 행을 넣는다. 계정이 합쳐졌으면 되돌린 금액을 남는 회원에게 옮긴다 */
    private long restore(DepositLedgerRow from, String key, String type, long amt, Long refundRequestId, Long claimId) {
        List<Deduction> after = new ArrayList<>(deductions(from)), back = new ArrayList<>();
        long left = amt, can = after.stream().mapToLong(d -> d.deductedAmt() - d.restoredAmt()).sum();
        if (can < amt) throw new IllegalStateException("뺀 예치금보다 많이 되돌리려 함: 원장 " + from.depositLedgerId + ", 되돌릴 수 있는 " + can);
        for (int i = after.size() - 1; i >= 0; i--) {
            Deduction d = after.get(i);
            long t = Math.min(left, d.deductedAmt() - d.restoredAmt());
            after.set(i, new Deduction(d.creditLedgerId(), d.deductedAmt(), d.restoredAmt() + t));
            if (t == 0) continue;
            DepositLedgerRow lot = mapper.find(d.creditLedgerId());
            lot.remainingAmt += t;
            update(lot);
            back.add(new Deduction(d.creditLedgerId(), t, 0));
            left -= t;
        }
        from.depositDeductionJson = json(after);
        update(from);
        DepositLedgerRow r = row(from.memberId, key, type, amt);
        r.originalDepositLedgerId = from.depositLedgerId;
        r.transactionDesc = "PAYOUT_CANCEL".equals(type) ? "출금하지 않아 되돌림" : "주문 취소로 되돌림";
        r.orderId = from.orderId;
        r.depositPayoutRequestId = from.depositPayoutRequestId;
        r.refundRequestId = refundRequestId;
        r.claimId = claimId;
        long id = insert(r);
        long owner = survivorOf(from.memberId);
        if (owner != from.memberId) {
            for (Deduction b : back) {
                DepositLedgerRow lot = mapper.find(b.creditLedgerId());
                lot.remainingAmt -= b.deductedAmt();
                update(lot);
            }
            forward(from.memberId, owner, "MOVE_OUT:RESTORED:" + id, back);
        }
        return id;
    }

    /** 이미 뺀 입금 건들을 받는 회원의 새 입금 건으로 옮긴다 */
    private long forward(long from, long to, String outKey, List<Deduction> ds) {
        long all = total(ds);
        if (all == 0) return 0;
        DepositLedgerRow out = row(from, outKey, "MOVE_OUT", -all);
        out.transactionDesc = "계정 합치기로 옮김";
        out.depositDeductionJson = json(ds);
        long outId = insert(out);
        for (Deduction d : ds) {
            DepositLedgerRow in = lot(to, "MOVE_IN:" + outId + ":" + d.creditLedgerId(), "MOVE_IN", d.deductedAmt(), "MEMBER_MERGE", mapper.find(d.creditLedgerId()).depositSourceTypeCd);
            in.originalDepositLedgerId = d.creditLedgerId();
            in.transactionDesc = "계정 합치기로 받음";
            insert(in);
        }
        return all;
    }

    private List<Deduction> takeAll(List<DepositLedgerRow> lots, long amt) {
        long have = lots.stream().mapToLong(l -> l.remainingAmt).sum();
        if (have < amt) throw new BusinessException(ErrorCode.DEPOSIT_NOT_ENOUGH, "쓸 수 있는 예치금이 모자랍니다.", Map.of("availableAmt", have));
        return take(lots, amt);
    }

    /** 앞에서부터 빼고 남은 금액을 줄인다. 모자라면 있는 만큼만 뺀다 */
    private List<Deduction> take(List<DepositLedgerRow> lots, long amt) {
        long left = amt;
        List<Deduction> ds = new ArrayList<>();
        for (DepositLedgerRow l : lots) {
            long t = Math.min(left, l.remainingAmt);
            if (t == 0) continue;
            l.remainingAmt -= t;
            update(l);
            ds.add(new Deduction(l.depositLedgerId, t, 0));
            left -= t;
        }
        return ds;
    }

    private static void requireAdjustment(Adjustment a) {
        if (a.amt() <= 0) throw new IllegalArgumentException("조정 금액은 1원 이상: " + a.amt());
        if (a.reason() == null || a.reason().isBlank()) throw new IllegalArgumentException("조정 사유가 필요하다");
        if (a.requestedByAdminUserId() == a.approvedByAdminUserId()) throw new BusinessException(ErrorCode.DEPOSIT_APPROVAL_REQUIRED, "예치금 조정은 요청한 사람이 아닌 관리자의 승인이 필요합니다.");
    }

    private DepositLedgerRow original(Adjustment a, long owner) {
        if (a.originalDepositLedgerId() == null) return null;
        DepositLedgerRow o = mapper.find(a.originalDepositLedgerId());
        if (o == null || survivorOf(o.memberId) != owner) throw new IllegalArgumentException("이 회원의 거래가 아님: " + a.originalDepositLedgerId());
        return o;
    }

    private static void fill(DepositLedgerRow r, Adjustment a) {
        r.transactionDesc = a.desc();
        r.adjustmentReasonCn = a.reason();
        r.requestedByAdminUserId = a.requestedByAdminUserId();
        r.approvedByAdminUserId = a.approvedByAdminUserId();
        r.originalDepositLedgerId = a.originalDepositLedgerId();
    }

    private static String useKey(long orderId) { return "USE:" + orderId; }

    private static String closeKey(long orderId) { return "USE_CANCEL:ORDER_CLOSE:" + orderId; }

    private static long total(List<Deduction> ds) { return ds.stream().mapToLong(Deduction::deductedAmt).sum(); }

    private static String json(List<Deduction> ds) { return JSON.writeValueAsString(ds); }

    private static List<Deduction> deductions(DepositLedgerRow r) { return List.of(JSON.readValue(r.depositDeductionJson, Deduction[].class)); }

    /** 같은 키의 행. 회원이나 금액이 다르면 다른 요청이 같은 키를 쓴 것이라 거절한다. 앞사람의 거래를 성공으로 답하지 않는다 (23번이 찾음) */
    private DepositLedgerRow same(String key, long amt, long owner) {
        DepositLedgerRow r = mapper.findByKey(key);
        if (r != null) requireOwner(r, owner);
        if (r != null && r.depositAmt != amt) throw new BusinessException(ErrorCode.DEPOSIT_REQUEST_KEY_REUSED, "같은 요청 번호로 다른 금액이 이미 처리됐습니다.");
        return r;
    }

    /** 계정이 합쳐졌으면 앞 회원의 거래도 남은 회원의 것이다 */
    private void requireOwner(DepositLedgerRow r, long owner) {
        if (survivorOf(r.memberId) != survivorOf(owner)) throw new BusinessException(ErrorCode.DEPOSIT_REQUEST_KEY_REUSED, "같은 요청 번호로 다른 회원의 거래가 이미 처리됐습니다.");
    }

    private static DepositLedgerRow row(long memberId, String key, String type, long amt) {
        if (key == null || key.isBlank() || key.length() > 100) throw new IllegalArgumentException("원장 키는 1~100자: " + key);
        DepositLedgerRow r = new DepositLedgerRow();
        r.memberId = memberId;
        r.ledgerKeyVal = key;
        r.depositTransactionTypeCd = type;
        r.depositAmt = amt;
        return r;
    }

    private static DepositLedgerRow lot(long memberId, String key, String type, long amt, String reasonCd, String sourceCd) {
        DepositLedgerRow r = row(memberId, key, type, amt);
        r.depositCreditReasonCd = reasonCd;
        r.depositSourceTypeCd = sourceCd;
        r.remainingAmt = amt;
        return r;
    }

    private long insert(DepositLedgerRow r) {
        mapper.insert(r);
        return r.depositLedgerId;
    }

    private void update(DepositLedgerRow r) {
        if (mapper.update(r) != 1) throw new IllegalStateException("예치금 원장 행을 고치지 못함: " + r.depositLedgerId);
    }

    /** 그 행의 회원(과 합쳐진 뒤의 회원)을 잠그고 다시 읽는다 */
    private DepositLedgerRow lockRow(DepositLedgerRow at) {
        if (at == null) return null;
        lockOwner(at.memberId);
        return mapper.find(at.depositLedgerId);
    }

    /** 원래 회원과 지금 예치금을 가진 회원을 번호 순으로 잠근다. 잠그는 사이 계정이 합쳐졌으면 다시 해 달라고 한다 */
    private long lockOwner(long memberId) {
        long owner = survivorOf(memberId);
        points.lockMembers(List.of(memberId));
        if (survivorOf(memberId) != owner) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "계정이 방금 합쳐졌습니다. 다시 시도해 주세요.");
        return owner;
    }

    private long survivorOf(long memberId) {
        MemberMergeView m = merges.getIfAvailable();
        return m == null ? memberId : m.survivorOf(memberId);
    }
}
