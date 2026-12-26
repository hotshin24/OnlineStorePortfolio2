package com.shop.demo;

import java.util.ArrayList;
import java.util.List;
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

    // DB 없는 javac 확인 환경에서도 같은 단언을 실행한다.
    public static void main(String[] args) throws Exception {
        var t = new ExpoOrdersTest();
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
        System.out.println("ExpoOrdersTest: 7 tests passed; manifest checked=" + (args.length == 1));
    }
}
