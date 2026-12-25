package com.shop.order.discount;

import com.shop.order.discount.DiscountResolver.Resolved;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.function.BiFunction;

/**
 * 임직원 할인을 어느 상품에 얼마나 주는지 고른다. DB를 보지 않는 계산이다.
 * <ul>
 *   <li>할인 전 상품 금액에 비율을 매긴다. 원 단위는 버린다 (PM-204 A).</li>
 *   <li>남은 한도가 모자라면 남은 만큼만 상품 금액의 비율로 나눈다 (PM-205 A).</li>
 *   <li>상품마다 등급 할인과 견줘 큰 쪽 하나만 준다. 같으면 등급 할인을 줘서 한도를 아낀다 (PM-206 A).</li>
 *   <li>임직원 할인과 함께 쓸 수 없는 할인이 더 유리하면 그 상품은 임직원 할인을 빼고 등급 할인으로 다시 견준다. 그만큼 남은 한도는 다른 상품이 받는다 (PM-25 A).</li>
 * </ul>
 */
public final class EmployeeDiscount {

    /**
     * @param resolved 고른 할인. 줄의 gradeAmt에는 등급이나 임직원 할인 가운데 준 것이 들어 있고, 어느 쪽인지는 employee가 말한다
     * @param limited  한도가 모자라 줄었다
     */
    public record Plan(Resolved resolved, boolean[] employee, boolean limited) {
        public long total() {
            long t = 0;
            for (int i = 0; i < employee.length; i++) if (employee[i]) t += resolved.amounts().lines().get(i).gradeAmt();
            return t;
        }
    }

    private EmployeeDiscount() {}

    /** @param excluded 임직원 할인을 하지 않는 상품 */
    public static long[] full(long[] sale, boolean[] excluded, BigDecimal rate) {
        long[] out = new long[sale.length];
        for (int i = 0; i < out.length; i++)
            if (!excluded[i]) out[i] = BigDecimal.valueOf(sale[i]).multiply(rate).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).longValueExact();
        return out;
    }

    /**
     * @param full    한도가 넉넉할 때 상품마다의 임직원 할인. 임직원이 아니면 모두 0
     * @param left    남은 한도. 0보다 작을 수 있다
     * @param resolve (상품마다 준 등급·임직원 할인, 임직원 할인인지) → 즉시 할인과 쿠폰까지 고른 결과. 마지막으로 부른 결과가 돌려주는 결과다
     */
    public static Plan best(long[] sale, long[] grade, long[] full, long left, BiFunction<long[], boolean[], Resolved> resolve) {
        int n = sale.length;
        boolean[] in = new boolean[n], bestIn = new boolean[n];
        for (int i = 0; i < n; i++) in[i] = left > 0 && full[i] > 0;
        long[] bestAmt = grade.clone();
        Resolved best = resolve.apply(grade.clone(), new boolean[n]);
        boolean limited = false, last = true;
        while (any(in)) {
            long[] cap = new long[n], weight = new long[n], amt = grade.clone();
            for (int i = 0; i < n; i++) if (in[i]) {
                cap[i] = full[i];
                weight[i] = sale[i];
            }
            long want = Arrays.stream(cap).sum(), give = Math.min(want, left);
            long[] share = Allocation.allocate(give, weight, cap);
            int worse = -1;
            for (int i = 0; i < n; i++)
                if (in[i] && share[i] <= grade[i] && (worse < 0 || grade[i] - share[i] > grade[worse] - share[worse])) worse = i;
            if (worse >= 0) {
                in[worse] = false;
                continue;
            }
            for (int i = 0; i < n; i++) if (in[i]) amt[i] = share[i];
            Resolved r = resolve.apply(amt.clone(), in.clone());
            last = r.amounts().total() > best.amounts().total();
            if (last) {
                best = r;
                bestAmt = amt;
                bestIn = in.clone();
                limited = give < want;
            }
            boolean lost = false;
            for (int i = 0; i < n; i++) if (in[i] && r.amounts().lines().get(i).gradeAmt() == 0) {
                in[i] = false;
                lost = true;
            }
            if (!lost) break;
        }
        if (!last) best = resolve.apply(bestAmt, bestIn);   // 부르는 쪽이 마지막 결과로 쓴 쿠폰과 예산을 적는다
        for (int i = 0; i < n; i++) if (best.amounts().lines().get(i).gradeAmt() == 0) bestIn[i] = false;
        return new Plan(best, bestIn, limited && any(bestIn));
    }

    private static boolean any(boolean[] b) {
        for (boolean x : b) if (x) return true;
        return false;
    }
}
