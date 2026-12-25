package com.shop.order.discount;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.order.mapper.EmployeeLimitMapper;
import com.shop.order.mapper.EmployeeLimitMapper.Eligibility;
import com.shop.order.mapper.EmployeeLimitMapper.ItemUse;
import com.shop.order.mapper.EmployeeLimitMapper.Limit;
import com.shop.order.mapper.EmployeeLimitMapper.OrderUse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.function.ToIntFunction;

/**
 * 임직원의 한 해 할인 한도 (주문 6-9 A, 회원 C-312 A, C-313 A). 주문의 때에 맞춰 한도를 옮긴다: 주문 생성에서 예약, 결제에서 사용, 만료에서 풀기, 취소·결품·반품에서 되돌리기.
 * <ul>
 *   <li>언제나 주문한 해의 한도다. 12월에 사고 1월에 결제하거나 반품해도 12월의 해에서 옮긴다.</li>
 *   <li>주문할 때의 자격으로 본다. 그 뒤 자격이 끝나도 주문은 그대로다. 할인은 처음 정한 결제 기한까지만 산다 (OC-395 A). 결제 기한을 늘리는 기능이 생기면 그때 자격을 다시 봐야 한다.</li>
 *   <li>회원 행을 배타로 잡은 뒤에만 부른다. 그래서 같은 회원의 두 주문이 같은 한도를 함께 쓰지 못한다.</li>
 * </ul>
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class EmployeeLimits {

    /**
     * 주문할 때 본 임직원 자격과 한도.
     *
     * @param judged   자격을 봤다. 기능이 꺼져 있거나 자격 행이 없으면 거짓이고 주문에는 비워 둔다
     * @param limitId  미리 보기에서 아직 한도 행이 없으면 null
     */
    public record State(boolean judged, boolean employee, LocalDate dueDt, Long limitId, long limitAmt, long usedBeforeAmt, long leftAmt, BigDecimal rate,
                        String couponPointRestrictedYn, Long recentPurchaseAmt) {
        static final State UNKNOWN = new State(false, false, null, null, 0, 0, 0, BigDecimal.ZERO, null, null);

        /** 임직원이 아니면 null */
        public String resultCd(EmployeeDiscount.Plan plan, long[] full) {
            if (!employee) return null;
            long want = 0;
            for (long f : full) want += f;
            if (want > 0 && leftAmt <= 0) return "LIMIT_EXHAUSTED";
            return plan.total() == 0 ? "ITEMS_EXCLUDED" : plan.limited() ? "LIMIT_PARTIAL" : "APPLIED";
        }
    }

    private final EmployeeLimitMapper mapper;
    private final boolean enabled;
    private final BigDecimal rate;
    private final long annualLimit;

    /**
     * @param enabled 임직원 할인. 검증과 회사 이메일 인증이 끝날 때까지 꺼 둔다
     * @param rate    할인율(%). 공통코드 EMPLOYEE_DISCOUNT_RATE가 V 파일로 오면 정책값으로 읽는다 (PM-204 A, NS-127 A)
     * @param annualLimit 한 해 한도(원). 공통코드 EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_AMT가 오면 정책값으로 읽는다 (C-331 A)
     */
    public EmployeeLimits(EmployeeLimitMapper mapper, @Value("${shop.order.employee-discount-enabled:false}") boolean enabled,
                          @Value("${shop.order.employee-discount-rate:30}") BigDecimal rate, @Value("${shop.order.employee-annual-discount-limit:2000000}") long annualLimit) {
        this.mapper = mapper;
        this.enabled = enabled;
        this.rate = rate;
        this.annualLimit = annualLimit;
    }

    /** @param create 주문 생성이면 참. 그해의 한도 행이 없으면 만든다. 연중에 임직원이 되어도 한 해 금액 전부다 (C-331 A) */
    public State open(long memberId, LocalDateTime now, boolean create) {
        Eligibility e = enabled ? mapper.findEligibility(memberId) : null;
        if (e == null) return State.UNKNOWN;
        boolean employee = "Y".equals(e.employeeYn) && !e.employeeReverificationDueDt.isBefore(now.toLocalDate());   // 재인증 기한 당일까지. 배치가 자격을 끄기 전이라도 지났으면 임직원이 아니다
        if (!employee) return new State(true, false, null, null, 0, 0, 0, BigDecimal.ZERO, e.couponPointRestrictedYn, e.recentTwelveMonthPurchaseConfirmedAmt);
        Limit l = mapper.findByYear(memberId, now.getYear());
        if (l == null) {
            l = new Limit();
            l.memberId = memberId;
            l.discountYearVal = now.getYear();
            l.limitStatusCd = "AVAILABLE";
            l.baseDiscountLimitAmt = l.annualDiscountLimitAmt = annualLimit;
            l.limitGrantedAt = now;
            if (create) mapper.insert(l);
        } else if (create) l = mapper.lock(List.of(l.employeeAnnualDiscountLimitId)).getFirst();
        long left = "AVAILABLE".equals(l.limitStatusCd) ? l.left() : 0;
        return new State(true, true, e.employeeReverificationDueDt, l.employeeAnnualDiscountLimitId == 0 ? null : l.employeeAnnualDiscountLimitId, l.annualDiscountLimitAmt, l.usedBefore(), left,
                rate, e.couponPointRestrictedYn, e.recentTwelveMonthPurchaseConfirmedAmt);
    }

    public void reserve(State s, long amt) {
        if (amt == 0) return;
        if (mapper.reserve(change(s.limitId, amt, null)) == 0) throw new BusinessException(ErrorCode.ORDER_AMOUNT_CHANGED, "임직원 할인의 남은 한도가 바뀌었습니다. 다시 확인한 뒤 주문하세요.");
    }

    /** 결제 기한을 늘려도 되는가. 임직원 할인이 든 주문은 지금도 임직원일 때만 늘린다. 자격이 끝났으면 처음 정한 기한까지만 산다 (OC-395 A) */
    public boolean mayExtendDue(long orderId, LocalDateTime now) {
        OrderUse u = use(orderId);
        return u == null || open(u.memberId, now, false).employee;
    }

    public void paid(long orderId, LocalDateTime now) {
        OrderUse u = use(orderId);
        if (u == null) return;
        lockChain(u.limitId);   // 합쳐진 계정이면 남는 행에는 예약까지 이미 넘어와 있어 바꿀 것이 없다
        need(mapper.confirm(change(u.limitId, u.discountAmt, now)), u.limitId);
    }

    public void expired(long orderId) {
        OrderUse u = use(orderId);
        if (u == null) return;
        Long tail = lockChain(u.limitId);
        need(mapper.release(change(u.limitId, u.discountAmt, null)), u.limitId);
        if (tail != null) need(mapper.reduceMerged(change(tail, u.discountAmt, null)), tail);
    }

    /** 취소·결품·반품으로 이 수량이 끝났다. 주문 상품의 끝난 수량에 이미 더해진 뒤에 부른다 */
    public void ended(long orderItemId, int qty) {
        ItemUse u = mapper.findItemUse(orderItemId);
        if (u != null) restore(u.limitId, part(u, u.endedQty) - part(u, u.endedQty - qty));
    }

    /** 주문에서 아직 되돌리지 않은 금액. 주문 전체 취소가 주문 상품을 취소로 바꾸기 전에 읽는다 */
    public long left(long orderId) { return sum(mapper.findOrderItemUses(orderId), u -> u.endedQty); }

    /** @param amt {@link #left}로 읽어 둔 금액 */
    public void canceled(long orderId, long amt) {
        if (amt > 0) restore(use(orderId).limitId, amt);
    }

    private OrderUse use(long orderId) { return mapper.findOrderUse(orderId); }

    private void restore(long limitId, long amt) {
        if (amt == 0) return;
        Long tail = lockChain(limitId);
        need(mapper.restore(change(limitId, amt, null)), limitId);
        if (tail != null) need(mapper.reduceMerged(change(tail, amt, null)), tail);
    }

    /** 한도 번호 순서로 잠근 뒤 합쳐졌는지 다시 읽는다. 그사이 합쳐졌으면 처음부터 다시 한다 @return 합쳐졌으면 끝에 남은 행, 아니면 null */
    private Long lockChain(long limitId) {
        while (true) {
            List<Long> before = chain(limitId);
            mapper.lock(new TreeSet<>(before));
            if (chain(limitId).equals(before)) return before.size() == 1 ? null : before.getLast();
        }
    }

    private List<Long> chain(long limitId) {
        List<Long> out = new ArrayList<>();
        for (Long id = limitId; id != null; id = mapper.find(id).mergedIntoDiscountLimitId) {
            if (out.contains(id)) throw new IllegalStateException("합쳐진 한도가 서로를 가리킨다: " + limitId);
            out.add(id);
        }
        return out;
    }

    private static long sum(List<ItemUse> us, ToIntFunction<ItemUse> ended) {
        long out = 0;
        for (ItemUse u : us) out += u.discountAmt - part(u, ended.applyAsInt(u));
        return out;
    }

    /** 끝난 수량까지의 누계에서 앞 누계를 뺀다. 여러 번 나눠 끝나도 합이 할인액과 같다 (주문 6-4 A) */
    private static long part(ItemUse u, int ended) { return Math.floorDiv(u.discountAmt * ended, (long) u.orderQty); }

    private static Limit change(long limitId, long amt, LocalDateTime at) {
        Limit l = new Limit();
        l.employeeAnnualDiscountLimitId = limitId;
        l.amt = amt;
        l.at = at;
        return l;
    }

    private static void need(int rows, long limitId) {
        if (rows != 1) throw new IllegalStateException("임직원 할인 한도의 금액이 주문과 맞지 않는다: 한도 " + limitId);
    }
}
