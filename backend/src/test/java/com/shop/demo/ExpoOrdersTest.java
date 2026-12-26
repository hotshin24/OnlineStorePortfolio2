package com.shop.demo;

import java.util.ArrayList;
import java.util.List;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExpoOrdersTest {
    static List<ExpoOrders.Entry> entries() {
        int[] counts = {2400, 2000, 2000, 2000, 2000, 2000, 2596};
        var rows = new ArrayList<ExpoOrders.Entry>();
        for (int d = 0; d < 7; d++) for (int i = 0; i < counts[d]; i++) {
            String day = "2026-12-" + (20 + d);
            rows.add(new ExpoOrders.Entry(day, i, "expo-202612-v1_" + day + "_" + String.format(java.util.Locale.ROOT, "%06d", i),
                    i % 20 == 0 ? "CANCELED" : i % 20 == 1 ? "RETURNED" : "DELIVERED"));
        }
        return rows;
    }
    @Test void acceptsFullPlanAndSmallRun() { ExpoOrders.validate(entries(), 0, 50); }
    @Test void rejectsUnsafeRange() {
        for (int[] range : new int[][]{{-1, 50}, {14996, 50}, {0, 0}, {0, 501}})
            assertThrows(IllegalArgumentException.class, () -> ExpoOrders.validate(entries(), range[0], range[1]));
    }
    @Test void rejectsDuplicateAndChangedOutcome() {
        var rows = entries(); rows.set(1, rows.getFirst());
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.validate(rows, 0, 50));
        rows.set(1, new ExpoOrders.Entry("2026-12-20", 1, "expo-202612-v1_2026-12-20_000001", "DELIVERED"));
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.validate(rows, 0, 50));
    }
    @Test void rejectsReorderedAndOutOfPlanSequence() {
        var reordered = entries(); java.util.Collections.swap(reordered, 0, 1);
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.validate(reordered, 0, 50));
        var rows = entries();
        rows.set(0, new ExpoOrders.Entry("2026-12-20", 90000, "expo-202612-v1_2026-12-20_090000", "CANCELED"));
        var changed = rows;
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.validate(changed, 0, 50));
    }
    @Test void channelsFollowObservedWeights() {
        long[] weights = {2, 3, 5};
        int[] actual = new int[3];
        for (int i = 0; i < 2000; i++) actual[ExpoOrders.channelIndex(i, 2000, weights)]++;
        assertArrayEquals(new int[]{400, 600, 1000}, actual);
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.channelIndex(0, 2000, new long[]{0, 0, 0}));
    }
    // 근거: C42-025 실행 안내의 약 1건 반올림·구간 재개 계약(정식 정책 결정 근거 없음, 1번 확인 필요).
    @Test void roundedAllocationIsStableAcrossResumeAndSkipsZeroWeights() {
        long[] weights = {0, 2, 5};
        int[] counts = new int[3];
        int[] whole = new int[2596];
        for (int i = 0; i < whole.length; i++) {
            whole[i] = ExpoOrders.channelIndex(i, whole.length, weights);
            counts[whole[i]]++;
        }
        assertArrayEquals(new int[]{0, 742, 1854}, counts);
        for (int start = 0; start < whole.length; start += 500)
            for (int i = start; i < Math.min(start + 500, whole.length); i++)
                assertEquals(whole[i], ExpoOrders.channelIndex(i, whole.length, weights));
        assertArrayEquals(new long[]{0, 2, 5}, weights);
    }

    // 근거: C42-025 실행 안내의 유효 순번·관측치 없는 실행 중단 계약(정식 정책 결정 근거 없음, 1번 확인 필요).
    @Test void rejectsInvalidChannelBoundariesAndOverflow() {
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.channelIndex(-1, 2000, new long[]{1}));
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.channelIndex(2000, 2000, new long[]{1}));
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.channelIndex(0, 0, new long[]{1}));
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.channelIndex(0, 2000, new long[]{2, -1}));
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.channelIndex(0, 2000, new long[]{}));
        assertThrows(ArithmeticException.class, () -> ExpoOrders.channelIndex(0, 2000, new long[]{Long.MAX_VALUE, 1}));
        assertThrows(ArithmeticException.class, () -> ExpoOrders.channelIndex(2, 3, new long[]{Long.MAX_VALUE}));
    }

    @Test void globalMembersAddressesAndTimesAreUniqueAndResumeStable() {
        var ordinals = new java.util.HashSet<Integer>();
        var addresses = new java.util.HashSet<String>();
        for (var e : entries()) {
            int n = ExpoOrders.ordinal(e);
            assertTrue(ordinals.add(n));
            assertTrue(addresses.add(ExpoOrders.member(n + 1L, n).address().detailAddress()));
            var at = ExpoOrders.orderedAt(e);
            assertEquals(LocalDate.parse(e.day()), at.toLocalDate());
            assertEquals(LocalDate.parse(e.day()), at.plusMinutes(40).toLocalDate());
            if (e.sequence() == ExpoOrders.dayCount(e) - 1) assertEquals(23, at.getHour());
        }
        assertEquals(14996, ordinals.size());
        assertTrue(ordinals.contains(0)); assertTrue(ordinals.contains(14995));
    }
    @Test void weightedAlternativesAndChannelPeriodBoundaries() {
        var start = java.time.LocalDateTime.of(2026, 12, 20, 0, 0);
        var a = new ExpoOrders.Product(1, 1, 1, start, start.plusDays(1), true, false, false);
        var b = new ExpoOrders.Product(2, 2, 100, start, null, true, true, true);
        assertTrue(a.visible(com.shop.common.web.SalesChannel.PC, start));
        assertFalse(a.visible(com.shop.common.web.SalesChannel.PC, start.minusSeconds(1)));
        assertFalse(a.visible(com.shop.common.web.SalesChannel.PC, start.plusDays(1)));
        assertFalse(a.visible(com.shop.common.web.SalesChannel.APP, start));
        int popular = 0;
        for (int n = 0; n < 14996; n++) if (ExpoOrders.pick(List.of(a, b), java.util.Set.of(), n, 0).skuId() == 2) popular++;
        assertTrue(popular > 14000);
        assertEquals(a, ExpoOrders.pick(List.of(a, b), java.util.Set.of(2L), 0, 1));
        assertThrows(IllegalStateException.class, () -> ExpoOrders.pick(List.of(a), java.util.Set.of(1L), 0, 2));
        var plan = entries();
        for (int workers = 1; workers <= 4; workers++) {
            for (int n = 0; n < 14996; n++) assertEquals(n % workers, ExpoOrders.ordinal(plan.get(n)) % workers);
        }
    }
    @Test void checkpointNeverSkipsFailureOrOutOfOrderWorker() {
        boolean[] completed = new boolean[4];
        assertEquals(50, ExpoOrders.checkpoint(completed, 50, 53));
        assertEquals(51, ExpoOrders.checkpoint(completed, 50, 50));
        assertEquals(51, ExpoOrders.checkpoint(completed, 50, 52));
        assertEquals(54, ExpoOrders.checkpoint(completed, 50, 51));
    }
    @Test void parallelClockDoesNotChangeOtherWorker() throws Exception {
        var initial = java.time.Instant.parse("2026-12-20T00:00:00Z");
        var clock = new DemoOrders.MovableClock(initial, true);
        var changed = java.time.LocalDateTime.of(2026, 12, 21, 9, 0);
        var thread = new Thread(() -> { clock.set(changed); assertEquals(changed.atZone(DemoOrders.KST).toInstant(), clock.instant()); });
        thread.setUncaughtExceptionHandler((t, e) -> failure = e);
        thread.start(); thread.join();
        assertNull(failure); assertEquals(initial, clock.instant());
    }
    static volatile Throwable failure;

    // DB 없는 javac 확인 환경에서도 같은 단언을 실행한다.
    public static void main(String[] args) throws Exception {
        var t = new ExpoOrdersTest();
        t.globalMembersAddressesAndTimesAreUniqueAndResumeStable();
        t.checkpointNeverSkipsFailureOrOutOfOrderWorker();
        t.weightedAlternativesAndChannelPeriodBoundaries(); t.parallelClockDoesNotChangeOtherWorker();
        t.roundedAllocationIsStableAcrossResumeAndSkipsZeroWeights(); t.rejectsInvalidChannelBoundariesAndOverflow();
        t.channelsFollowObservedWeights(); t.acceptsFullPlanAndSmallRun(); t.rejectsUnsafeRange();
        t.rejectsDuplicateAndChangedOutcome(); t.rejectsReorderedAndOutOfPlanSequence();
        if (args.length == 1) {
            var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            List<ExpoOrders.Entry> generated = mapper.readValue(new java.io.File(args[0]),
                    mapper.getTypeFactory().constructCollectionType(List.class, ExpoOrders.Entry.class));
            ExpoOrders.validate(generated, 0, 50);
            assertEquals(entries(), generated);
        }
        System.out.println("ExpoOrdersTest: 11 tests passed; manifest checked=" + (args.length == 1));
    }
}
