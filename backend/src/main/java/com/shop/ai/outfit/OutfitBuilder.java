package com.shop.ai.outfit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 예산 안의 코디 묶음 만들기 (스타일리스트).
 * 한 부위를 고를 때마다 남은 부위의 가장 싼 값을 남겨 두므로 만든 묶음은 모두 예산 안이다. "가장 좋은" 묶음을 찾지는 않는다.
 */
public final class OutfitBuilder {

    public record Piece(String styleNo, long price) {}

    /** pieces는 받은 부위의 차례 */
    public record Outfit(List<Piece> pieces, long total) {}

    /** cheapest: 예산과 상관없이 가장 싼 총액. 살 상품이 없는 부위가 있으면 null */
    public record Sets(List<Outfit> outfits, Long cheapest) {}

    /** 조합이 이보다 적으면 모두 센 뒤에 고른다 */
    private static final int COUNT_ALL = 100;

    private OutfitBuilder() {}

    /** budget은 "이하"다. "미만"은 부르는 쪽이 1을 뺀다. 묶음은 max개까지이고, 가능한 조합이 그보다 적으면 모두 준다 */
    public static Sets build(List<List<Piece>> parts, long budget, int max) {
        if (parts.size() < 2) throw new IllegalArgumentException("부위는 둘 이상");
        Set<String> seen = new HashSet<>();
        for (List<Piece> part : parts) for (Piece p : part) if (!seen.add(p.styleNo)) throw new IllegalArgumentException("같은 상품이 두 번: " + p.styleNo);
        if (parts.stream().anyMatch(List::isEmpty)) return new Sets(List.of(), null);

        List<List<Piece>> sorted = parts.stream().map(x -> x.stream().sorted(Comparator.comparingLong(Piece::price).thenComparing(Piece::styleNo)).toList()).toList();
        long cheapest = sorted.stream().mapToLong(x -> x.getFirst().price).sum();
        if (cheapest > budget) return new Sets(List.of(), cheapest);

        List<List<Piece>> first = new ArrayList<>();
        count(sorted, budget, cheapest, new ArrayList<>(), first);
        Set<List<Piece>> picked = new LinkedHashSet<>();
        Map<String, Integer> used = new HashMap<>();
        if (first.size() > COUNT_ALL) for (int n = 0; n < max * 3 && picked.size() < max; n++) {
            List<Piece> x = pick(sorted, budget, cheapest, n, used);
            x.forEach(p -> used.merge(p.styleNo, 1, Integer::sum));
            picked.add(x);
        }
        // 모두 셌거나 위에서 덜 채워졌으면, 센 것 가운데 덜 쓰인 상품이 든 것부터
        first.removeAll(picked);
        while (picked.size() < max && !first.isEmpty()) {
            List<Piece> x = first.stream().min(Comparator.comparingInt(o -> o.stream().mapToInt(p -> used.getOrDefault(p.styleNo, 0)).sum())).orElseThrow();
            first.remove(x);
            x.forEach(p -> used.merge(p.styleNo, 1, Integer::sum));
            picked.add(x);
        }
        return new Sets(picked.stream().map(x -> new Outfit(x, x.stream().mapToLong(Piece::price).sum())).toList(), cheapest);
    }

    /** 한 부위만 바꿀 때 고를 수 있는 상품. 지금 코디에 있는 것은 뺀다 */
    public static List<Piece> swaps(List<Piece> now, int part, List<Piece> candidates, long budget) {
        if (part < 0 || part >= now.size()) throw new IllegalArgumentException("없는 부위");
        long rest = now.stream().mapToLong(Piece::price).sum() - now.get(part).price;
        Set<String> have = new HashSet<>(now.stream().map(Piece::styleNo).toList());
        return candidates.stream().filter(p -> !have.contains(p.styleNo) && rest + p.price <= budget).sorted(Comparator.comparingLong(Piece::price).thenComparing(Piece::styleNo)).toList();
    }

    /** COUNT_ALL보다 하나 많을 때까지만 센다. need = 아직 고르지 않은 부위의 가장 싼 값의 합 */
    private static void count(List<List<Piece>> sorted, long left, long need, List<Piece> head, List<List<Piece>> out) {
        if (head.size() == sorted.size()) {
            out.add(List.copyOf(head));
            return;
        }
        List<Piece> part = sorted.get(head.size());
        long after = need - part.getFirst().price;
        for (Piece p : part) {
            if (p.price > left - after || out.size() > COUNT_ALL) return;
            head.add(p);
            count(sorted, left - p.price, after, head, out);
            head.removeLast();
        }
    }

    /** 먼저 고르는 부위를 돌아가며 바꾸고, 덜 쓰인 상품부터, 싼 쪽과 비싼 쪽을 번갈아 */
    private static List<Piece> pick(List<List<Piece>> sorted, long left, long need, int n, Map<String, Integer> used) {
        Piece[] out = new Piece[sorted.size()];
        for (int k = 0; k < out.length; k++) {
            int i = (n + k) % out.length;
            need -= sorted.get(i).getFirst().price;
            Piece best = null;
            for (Piece p : sorted.get(i)) {
                if (p.price > left - need) break;
                int more = best == null ? -1 : used.getOrDefault(p.styleNo, 0) - used.getOrDefault(best.styleNo, 0);
                if (more < 0 || more == 0 && n % 2 == 1) best = p;   // 싼 순이라 같으면 뒤의 것이 비싸다
            }
            out[i] = best;
            left -= best.price;
        }
        return List.of(out);
    }
}
