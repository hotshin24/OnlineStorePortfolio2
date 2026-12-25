package com.shop.ai.outfit;

import com.shop.ai.outfit.OutfitBuilder.Outfit;
import com.shop.ai.outfit.OutfitBuilder.Piece;
import com.shop.ai.outfit.OutfitBuilder.Sets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 코디 묶음 계산. DB와 모델 없이 돈다 */
class OutfitBuilderTest {

    private static List<Piece> part(String name, long... prices) {
        List<Piece> out = new ArrayList<>();
        for (int i = 0; i < prices.length; i++) out.add(new Piece(name + i, prices[i]));
        return out;
    }

    /** 예산 안의 조합을 모두 센 정답 */
    private static Set<List<Piece>> all(List<List<Piece>> parts, long budget) {
        Set<List<Piece>> out = new HashSet<>(Set.of(List.of()));
        for (List<Piece> part : parts) {
            Set<List<Piece>> next = new HashSet<>();
            for (List<Piece> head : out) for (Piece p : part) {
                List<Piece> x = new ArrayList<>(head);
                x.add(p);
                next.add(x);
            }
            out = next;
        }
        out.removeIf(x -> x.stream().mapToLong(Piece::price).sum() > budget);
        return out;
    }

    @Test
    @DisplayName("무작위 3,000번: 모두 예산 안이고 겹치지 않으며, 조합이 12개 이상이면 12개를 채운다 (모두 센 정답과 비교)")
    void matchesBruteForce() {
        Random r = new Random(7);
        for (int n = 0; n < 3000; n++) {
            List<List<Piece>> parts = new ArrayList<>();
            for (int i = 0, m = 2 + r.nextInt(3); i < m; i++) parts.add(part("ABCD".substring(i, i + 1), r.longs(1 + r.nextInt(8), 1, 40).map(x -> x * 10_000).toArray()));
            long budget = r.nextInt(120) * 10_000L + r.nextInt(2);
            Set<List<Piece>> truth = all(parts, budget);
            Sets s = OutfitBuilder.build(parts, budget, 12);
            Set<List<Piece>> got = new HashSet<>(s.outfits().stream().map(Outfit::pieces).toList());
            assertEquals(s.outfits().size(), got.size(), "겹친 묶음");
            assertTrue(truth.containsAll(got), "예산을 넘었거나 부위가 빠짐");
            assertEquals(Math.min(12, truth.size()), got.size());
            assertEquals(all(parts, Long.MAX_VALUE).stream().mapToLong(x -> x.stream().mapToLong(Piece::price).sum()).min().orElseThrow(), s.cheapest());
            assertEquals(truth.isEmpty(), s.cheapest() > budget);
            s.outfits().forEach(o -> assertEquals(o.pieces().stream().mapToLong(Piece::price).sum(), o.total()));
        }
    }

    @Test
    @DisplayName("예산이 가장 싼 총액과 같으면 1개, 1원 모자라면 0개이고 가장 싼 총액을 알려 준다")
    void boundary() {
        List<List<Piece>> parts = List.of(part("T", 84_000, 120_000), part("B", 256_000), part("S", 290_000, 390_000));
        assertEquals(List.of(630_000L), OutfitBuilder.build(parts, 630_000, 12).outfits().stream().map(Outfit::total).toList());
        Sets none = OutfitBuilder.build(parts, 629_999, 12);
        assertEquals(List.of(), none.outfits());
        assertEquals(630_000, none.cheapest());
    }

    @Test
    @DisplayName("살 수 있는 상품이 없는 부위가 있으면 묶음도 총액도 없다")
    void emptyPart() {
        Sets s = OutfitBuilder.build(List.of(part("T", 10_000), List.of()), 1_000_000, 12);
        assertEquals(List.of(), s.outfits());
        assertEquals(null, s.cheapest());
    }

    @Test
    @DisplayName("같은 상품이 두 부위에 있거나 부위가 하나뿐이면 만들지 않고 알린다")
    void badInput() {
        assertThrows(IllegalArgumentException.class, () -> OutfitBuilder.build(List.of(part("T", 10_000), part("T", 10_000)), 100_000, 12));
        assertThrows(IllegalArgumentException.class, () -> OutfitBuilder.build(List.of(part("T", 10_000)), 100_000, 12));
    }

    @Test
    @DisplayName("같은 입력이면 늘 같은 묶음이고, 상품이 넉넉하면 한 상품만 되풀이하지 않는다")
    void steadyAndVaried() {
        List<List<Piece>> parts = List.of(part("T", new Random(1).longs(30, 80, 200).map(x -> x * 1000).toArray()), part("B", new Random(2).longs(30, 80, 200).map(x -> x * 1000).toArray()));
        Sets s = OutfitBuilder.build(parts, 400_000, 12);
        assertEquals(s, OutfitBuilder.build(parts, 400_000, 12));
        assertEquals(12, s.outfits().stream().map(o -> o.pieces().getFirst()).distinct().count());
        assertEquals(12, s.outfits().stream().map(o -> o.pieces().getLast()).distinct().count());
    }

    @Test
    @DisplayName("한 부위 바꾸기: 나머지를 그대로 두고 예산 안의 다른 상품만, 싼 순으로")
    void swap() {
        List<Piece> now = List.of(new Piece("T1", 84_000), new Piece("B1", 256_000), new Piece("S1", 390_000));
        List<Piece> shoes = List.of(new Piece("S3", 460_001), new Piece("S1", 390_000), new Piece("S2", 460_000), new Piece("S0", 290_000));
        assertEquals(List.of("S0", "S2"), OutfitBuilder.swaps(now, 2, shoes, 800_000).stream().map(Piece::styleNo).toList());
        assertThrows(IllegalArgumentException.class, () -> OutfitBuilder.swaps(now, 3, shoes, 800_000));
    }

    @Test
    @DisplayName("부위 6개에 500개씩(조합 1만 6천조 가지)도 1초 안")
    void large() {
        List<List<Piece>> parts = new ArrayList<>();
        for (int i = 0; i < 6; i++) parts.add(part("P" + i + "-", new Random(i).longs(500, 84, 900).map(x -> x * 1000).toArray()));
        assertTimeout(Duration.ofSeconds(1), () -> assertEquals(12, OutfitBuilder.build(parts, 1_500_000, 12).outfits().size()));
    }
}
