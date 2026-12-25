package com.shop.order.discount;

import com.shop.order.discount.DiscountResolver.Policy;
import com.shop.promotion.rule.DiscountRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.IntStream;

/**
 * 함께 구매 할인에서 어느 상품을 몇 개씩 짝지을지의 후보 (PM-24 A, PM-196 A, 확정설계 8-4의 6). 고르는 일은 {@link DiscountResolver}가 마지막 금액으로 한다.
 * 주문 상품 한 줄은 프로모션 하나만 적을 수 있어(주문 상품 상세의 정책 칸이 하나) 한 줄은 함께 구매 한 정책에만 든다. 짝이 없는 나머지 수량은 함께 구매도 즉시 할인도 받지 않는다.
 */
final class BundlePlanner {

    static final int LIMIT = 1000;

    /** @param minQty 구성 그룹 → 한 짝에 드는 수량 @param members 구성 그룹 → 이 주문에서 그 그룹에 드는 상품의 자리 */
    record Bundle(Policy policy, Map<Integer, Integer> minQty, Map<Integer, Set<Integer>> members) {}

    /** 정책 하나로 만든 짝 @param qty 상품 자리마다 짝에 든 수량 */
    record Pairing(Bundle bundle, int count, int[] qty) {}

    /** @param exact 모든 후보를 다 보았는가. 거짓이면 가장 유리하다고 보장하지 못한다 */
    record Plans(List<List<Pairing>> plans, boolean exact) {}

    private final long[] unit;
    private final int[] bought;
    /** 같은 값이면 짝에 넣는 차례를 가리지 않아도 되는 상품끼리 같은 문자열. 가려야 하면 null */
    private final String[] sameAs;
    private final List<List<Pairing>> found = new ArrayList<>();
    private boolean full;

    private BundlePlanner(long[] unit, int[] bought, String[] sameAs) {
        this.unit = unit;
        this.bought = bought;
        this.sameAs = sameAs;
    }

    /** 짝을 만들지 않는 안은 넣지 않는다. 앞에 있는 안이 비싼 상품부터 많이 짝지은 것이라, 금액이 같으면 앞의 것을 고르면 된다 */
    static Plans plan(List<Bundle> bundles, long[] unit, int[] bought, long[] otherDiscount, String[] sameAs) {
        BundlePlanner p = new BundlePlanner(unit, bought, sameAs);
        List<Bundle> usable = bundles.stream().filter(b -> b.minQty.keySet().stream().allMatch(g -> !b.members.getOrDefault(g, Set.of()).isEmpty())).toList();
        p.policies(usable, 0, new ArrayList<>());
        if (!p.full) return new Plans(p.found, true);
        Comparator<Integer> dear = Comparator.comparingLong((Integer i) -> unit[i]).reversed().thenComparing(Comparator.naturalOrder());
        List<List<Pairing>> two = new ArrayList<>();
        for (Comparator<Integer> c : List.of(dear, Comparator.comparingLong((Integer i) -> otherDiscount[i]).thenComparing(dear))) {
            List<Pairing> plan = p.greedy(usable, c);
            if (!plan.isEmpty()) two.add(plan);
        }
        return new Plans(two, false);
    }

    private void policies(List<Bundle> bundles, int at, List<Pairing> chosen) {
        if (full) return;
        if (at == bundles.size()) {
            if (chosen.isEmpty()) return;
            if (found.size() == LIMIT) full = true;
            else found.add(List.copyOf(chosen));
            return;
        }
        Bundle b = bundles.get(at);
        int[] free = free(chosen);
        for (int n = max(b, free); n > 0 && !full; n--) {
            int count = n;
            spread(b, new ArrayList<>(new TreeMap<>(b.minQty).keySet()), 0, count, free, new int[free.length], q -> {
                chosen.add(new Pairing(b, count, q));
                policies(bundles, at + 1, chosen);
                chosen.removeLast();
            });
        }
        policies(bundles, at + 1, chosen);   // 이 정책은 쓰지 않는다
    }

    /** 다른 정책의 짝에 든 줄은 남은 수량이 있어도 쓰지 못한다 */
    private int[] free(List<Pairing> chosen) {
        int[] out = bought.clone();
        for (Pairing p : chosen) for (int i = 0; i < out.length; i++) if (p.qty[i] > 0) out[i] = 0;
        return out;
    }

    private static int max(Bundle b, int[] free) {
        Map<Integer, Integer> qty = new TreeMap<>();
        b.members.forEach((g, m) -> qty.put(g, m.stream().mapToInt(i -> free[i]).sum()));
        return DiscountRules.bundleCount(b.minQty, qty);
    }

    private void spread(Bundle b, List<Integer> groups, int g, int count, int[] free, int[] used, java.util.function.Consumer<int[]> out) {
        if (full) return;
        if (g == groups.size()) {
            out.accept(used.clone());
            return;
        }
        List<Integer> lines = b.members.get(groups.get(g)).stream().sorted(Comparator.comparingLong((Integer i) -> unit[i]).reversed().thenComparing(Comparator.naturalOrder())).toList();
        fill(b, groups, g, count, free, used, out, lines, 0, count * b.minQty.get(groups.get(g)), new java.util.HashSet<>());
    }

    private void fill(Bundle b, List<Integer> groups, int g, int count, int[] free, int[] used, java.util.function.Consumer<int[]> out, List<Integer> lines, int at, int need, Set<String> closed) {
        if (full) return;
        if (need == 0) {
            spread(b, groups, g + 1, count, free, used, out);
            return;
        }
        if (at == lines.size() || lines.subList(at, lines.size()).stream().mapToInt(i -> free[i] - used[i]).sum() < need) return;
        int i = lines.get(at), can = Math.min(need, free[i] - used[i]);
        String same = sameAs[i];
        for (int q = same != null && closed.contains(same) ? 0 : can; q >= 0 && !full; q--) {
            // 값과 할인이 같은 상품은 앞의 것부터 채운 안 하나만 본다
            boolean close = same != null && q < can && closed.add(same);
            used[i] += q;
            fill(b, groups, g, count, free, used, out, lines, at + 1, need - q, closed);
            used[i] -= q;
            if (close) closed.remove(same);
        }
    }

    private List<Pairing> greedy(List<Bundle> bundles, Comparator<Integer> order) {
        List<Pairing> out = new ArrayList<>();
        for (Bundle b : bundles) {
            int[] free = free(out);
            for (int n = max(b, free); n > 0; n--) {
                int[] q = new int[free.length];
                boolean ok = true;
                for (var e : new TreeMap<>(b.minQty).entrySet()) {
                    int need = n * e.getValue();
                    for (int i : b.members.get(e.getKey()).stream().sorted(order).toList()) {
                        int add = Math.min(need, free[i] - q[i]);
                        q[i] += add;
                        need -= add;
                    }
                    ok &= need == 0;
                }
                if (ok) {
                    out.add(new Pairing(b, n, q));
                    break;
                }
            }
        }
        return out;
    }

    /** 짝을 이룬 상품의 할인 전 금액에 매겨, 짝을 이룬 상품끼리 금액 비율로 나눈다 @param room 등급·임직원 몫을 비워 둔 상품별 남은 금액 */
    static long[] amounts(Pairing p, long[] unit, long[] room) {
        int[] at = IntStream.range(0, unit.length).filter(i -> p.qty[i] > 0).toArray();
        long[] paired = Arrays.stream(at).mapToLong(i -> unit[i] * p.qty[i]).toArray();
        long[] cap = IntStream.range(0, at.length).mapToLong(k -> Math.min(paired[k], room[at[k]])).toArray();
        long sum = Arrays.stream(paired).sum();
        long amt = p.bundle.policy.benefit() instanceof DiscountRules.Benefit.Fixed f ? Math.min(f.amt() * p.count, sum) : DiscountRules.discount(p.bundle.policy.benefit(), sum);
        long[] d = Allocation.allocate(Math.min(amt, Arrays.stream(cap).sum()), paired, cap), out = new long[unit.length];
        for (int k = 0; k < at.length; k++) out[at[k]] = d[k];
        return out;
    }
}
