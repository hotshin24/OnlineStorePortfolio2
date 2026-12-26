package com.shop.demo;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExpoOrdersTest {
    static List<ExpoOrders.Entry> entries() {
        int[] counts = {2004, 1904, 1904, 2204, 2525, 2305, 2204};
        var rows = new ArrayList<ExpoOrders.Entry>();
        for (int d = 0; d < 7; d++) for (int i = 0; i < counts[d]; i++) {
            String day = "2026-12-" + (21 + d);
            rows.add(new ExpoOrders.Entry(day, i, "expo-202612-v1_" + day + "_" + String.format(java.util.Locale.ROOT, "%06d", i),
                    i % 20 == 0 ? "CANCELED" : i % 20 == 1 ? "RETURNED" : "DELIVERED"));
        }
        return rows;
    }
    @Test void acceptsFullPlanAndSmallRun() { ExpoOrders.validate(entries(), 0, 50); }
    @Test void rejectsUnsafeRange() {
        for (int[] range : new int[][]{{-1, 50}, {15050, 50}, {0, 0}, {0, 501}})
            assertThrows(IllegalArgumentException.class, () -> ExpoOrders.validate(entries(), range[0], range[1]));
    }
    @Test void rejectsDuplicateAndChangedOutcome() {
        var rows = entries(); rows.set(1, rows.getFirst());
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.validate(rows, 0, 50));
        rows.set(1, new ExpoOrders.Entry("2026-12-21", 1, "expo-202612-v1_2026-12-21_000001", "DELIVERED"));
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.validate(rows, 0, 50));
    }
    @Test void rejectsReorderedAndOutOfPlanSequence() {
        var reordered = entries(); java.util.Collections.swap(reordered, 0, 1);
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.validate(reordered, 0, 50));
        var rows = entries();
        rows.set(0, new ExpoOrders.Entry("2026-12-21", 90000, "expo-202612-v1_2026-12-21_090000", "CANCELED"));
        var changed = rows;
        assertThrows(IllegalArgumentException.class, () -> ExpoOrders.validate(changed, 0, 50));
    }
    // DB 없는 javac 확인 환경에서도 같은 단언을 실행한다.
    public static void main(String[] args) throws Exception {
        var t = new ExpoOrdersTest();
        t.acceptsFullPlanAndSmallRun(); t.rejectsUnsafeRange();
        t.rejectsDuplicateAndChangedOutcome(); t.rejectsReorderedAndOutOfPlanSequence();
        if (args.length == 1) {
            var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            List<ExpoOrders.Entry> generated = mapper.readValue(new java.io.File(args[0]),
                    mapper.getTypeFactory().constructCollectionType(List.class, ExpoOrders.Entry.class));
            ExpoOrders.validate(generated, 0, 50);
            assertEquals(entries(), generated);
        }
        System.out.println("ExpoOrdersTest: 4 tests passed; manifest checked=" + (args.length == 1));
    }
}
