package com.shop.order.discount;

import com.shop.promotion.rule.DiscountRules;
import com.shop.promotion.rule.DiscountRules.Benefit;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * 한 주문에 겹친 할인의 계산 (PM-192 A, OC-391 A). 어떤 정책과 쿠폰을 쓸 수 있는지는 부르는 쪽이 골라 준다.
 * <ol>
 *   <li>즉시 할인·함께 구매 → 상품 쿠폰 → 장바구니 쿠폰 → 결제 수단 행사 차례로, 앞에서 뺀 금액에 매긴다.</li>
 *   <li>등급·임직원 할인은 할인 전 금액에 매겨 넘겨받은 값을 그대로 쓴다. 줄이지 않는다. 1의 "뺀 금액"에도 넣지 않는다(구현 해석: 답의 순서에 등급이 없다).</li>
 *   <li>등급·임직원 몫을 먼저 비워 두고 남은 금액까지만 깎는다. 그래서 상품값을 넘칠 때는 뒤에 매기는 할인부터 줄고, 장바구니 쿠폰의 넘친 몫은 자리가 남은 다른 상품이 받는다.</li>
 *   <li>0원이 된 할인은 쓰지 않은 것이다. 쿠폰이면 고객에게 남는다.</li>
 * </ol>
 */
public final class OrderDiscounts {

    /** @param saleAmt 판매가 × 수량 @param promotion 즉시 할인이나 함께 구매 @param coupon 이 상품에 쓴 상품 쿠폰. 없으면 null. 정액은 상품 줄 전체의 금액이다 */
    public record Line(long saleAmt, long gradeAmt, long employeeAmt, Benefit promotion, Benefit coupon) {
        public Line {
            if (saleAmt < 0 || gradeAmt < 0 || employeeAmt < 0) throw new IllegalArgumentException("금액은 0 이상이다");
            if (gradeAmt + employeeAmt > saleAmt) throw new IllegalArgumentException("등급과 임직원 할인이 상품 금액을 넘는다");
        }
    }

    /** 여러 상품에 걸리는 할인. targets는 대상 상품의 자리(0부터) */
    public record Shared(Benefit benefit, Set<Integer> targets) {}

    public record LineResult(long gradeAmt, long employeeAmt, long promotionAmt, long couponAmt, long cartCouponAmt, long paymentMethodAmt) {
        public long total() { return gradeAmt + employeeAmt + promotionAmt + couponAmt + cartCouponAmt + paymentMethodAmt; }
    }

    public record Result(List<LineResult> lines) {
        public long total() { return lines.stream().mapToLong(LineResult::total).sum(); }
        /** 0이면 장바구니 쿠폰을 쓰지 않은 것이다 */
        public long cartCouponTotal() { return lines.stream().mapToLong(LineResult::cartCouponAmt).sum(); }
        public long paymentMethodTotal() { return lines.stream().mapToLong(LineResult::paymentMethodAmt).sum(); }
    }

    private OrderDiscounts() {}

    /** @param cartCoupon 없으면 null @param paymentMethod 없으면 null */
    public static Result calculate(List<Line> lines, Shared cartCoupon, Shared paymentMethod) {
        int n = lines.size();
        long[] sale = new long[n], base = new long[n], room = new long[n], promotion = new long[n], coupon = new long[n];
        for (int i = 0; i < n; i++) {
            Line l = lines.get(i);
            sale[i] = base[i] = l.saleAmt();
            room[i] = l.saleAmt() - l.gradeAmt() - l.employeeAmt();
            promotion[i] = one(l.promotion(), i, base, room);
            coupon[i] = one(l.coupon(), i, base, room);
        }
        long[] cart = shared(cartCoupon, sale, base, room);
        long[] method = shared(paymentMethod, sale, base, room);
        LineResult[] out = new LineResult[n];
        for (int i = 0; i < n; i++) out[i] = new LineResult(lines.get(i).gradeAmt(), lines.get(i).employeeAmt(), promotion[i], coupon[i], cart[i], method[i]);
        return new Result(Arrays.asList(out));
    }

    /** 앞에서 뺀 금액(base)에 매기고, 등급·임직원 몫까지 비워 둔 남은 금액(room)까지만 깎는다 */
    private static long one(Benefit b, int i, long[] base, long[] room) {
        if (b == null) return 0;
        long d = Math.min(DiscountRules.discount(b, base[i]), room[i]);
        base[i] -= d;
        room[i] -= d;
        return d;
    }

    /** 대상 상품의 금액 합계에 매기고, 할인 전 금액의 비율로 나눠 상품마다 남은 금액까지 깎는다 */
    private static long[] shared(Shared s, long[] sale, long[] base, long[] room) {
        long[] out = new long[sale.length];
        if (s == null) return out;
        int[] at = s.targets().stream().mapToInt(Integer::intValue).sorted().toArray();
        long[] w = Arrays.stream(at).mapToLong(i -> sale[i]).toArray(), cap = Arrays.stream(at).mapToLong(i -> room[i]).toArray();
        long amt = Math.min(DiscountRules.discount(s.benefit(), Arrays.stream(at).mapToLong(i -> base[i]).sum()), Arrays.stream(cap).sum());
        long[] d = Allocation.allocate(amt, w, cap);
        for (int k = 0; k < at.length; k++) {
            out[at[k]] = d[k];
            base[at[k]] -= d[k];
            room[at[k]] -= d[k];
        }
        return out;
    }
}
