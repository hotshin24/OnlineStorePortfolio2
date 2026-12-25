package com.shop.demo;

import com.shop.ShopApplication;
import com.shop.batch.domain.BatchRunRow;
import com.shop.order.service.PurchaseConfirmService;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 큰 DB 복사본에서 자동 구매 확정을 실제 서비스로 여러 번 돌려, 이미 확정된 상품이 다시 확정되지 않는지 본다 (STB-126, 사용자 조건).
 * REHEARSAL_KEEP=1이면 처음 상태(임시 표 2개)를 지우지 않고 남긴다. 도는 중에 끊긴 뒤 다시 부르면, 남은 처음 상태에 견주어 이어서 센다.
 * 다 본 뒤에는 REHEARSAL_KEEP 없이 한 번 더 부르거나 임시 표 TMP_REHEARSAL_DELIVERED, TMP_REHEARSAL_STATE를 지운다.
 * 자료를 바꾸므로 버려도 되는 복사본에서만. 이름이 REHEARSAL_DB_OK=perf5-work로 분명히 허락된 때만 돈다. main에 합치지 않는다.
 */
public final class ConfirmRehearsal {

    public static void main(String[] args) {
        if (!"perf5-work".equals(System.getenv("REHEARSAL_DB_OK"))) throw new IllegalStateException("버려도 되는 복사본인지 확인하고 REHEARSAL_DB_OK=perf5-work를 주세요.");
        try (var ctx = new SpringApplicationBuilder(ShopApplication.class, DemoOrders.Config.class)
                .properties("spring.config.location=classpath:/application.yml", "shop.batch.scheduling.enabled=false", "spring.flyway.enabled=false", "spring.main.banner-mode=off", "server.port=0")
                .initializers(c -> c.getBeanFactory().registerSingleton("demoTestClassExclude", new DemoOrders.TestClassExclude())).run(args)) {
            var clock = ctx.getBean(DemoOrders.MovableClock.class);
            Map<String, Object> r = rehearse(ctx.getBean(JdbcTemplate.class), ctx.getBean(PurchaseConfirmService.class), clock::set, "1".equals(System.getenv("REHEARSAL_KEEP")));
            r.forEach((k, v) -> System.out.println("[확정예행] " + k + " = " + v));
        }
        System.exit(0);
    }

    /** 마지막 예정일이 지난 날의 02:00에 한 번, 같은 날 또 한 번, 다음 날 한 번. 이어서 셀 때는 부를 때마다 이틀 뒤로 */
    public static Map<String, Object> rehearse(JdbcTemplate jdbc, PurchaseConfirmService confirm, Consumer<LocalDateTime> clock, boolean keep) {
        Map<String, Object> r = new LinkedHashMap<>();
        boolean resumed = n(jdbc, "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'TMP_REHEARSAL_STATE'") == 1;
        if (!resumed) {
            jdbc.execute("DROP TABLE IF EXISTS TMP_REHEARSAL_DELIVERED");
            jdbc.execute("CREATE TABLE TMP_REHEARSAL_DELIVERED (ORDER_ITEM_ID BIGINT PRIMARY KEY, BASIS_CD VARCHAR(30)) SELECT ORDER_ITEM_ID, AUTO_PURCHASE_CONFIRM_BASIS_CD AS BASIS_CD FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_STATUS_CD = 'DELIVERED'");
        }
        long lastItem = resumed ? n(jdbc, "SELECT LAST_ITEM FROM TMP_REHEARSAL_STATE") : n(jdbc, "SELECT MAX(ORDER_ITEM_ID) FROM ORD_ORDER_ITEM_DETAIL");
        long lastHist = resumed ? n(jdbc, "SELECT LAST_HIST FROM TMP_REHEARSAL_STATE") : n(jdbc, "SELECT COALESCE(MAX(ORDER_ITEM_STATUS_HIST_ID), 0) FROM ORD_ORDER_ITEM_STATUS_HIST");
        {
            String others = "SELECT CONCAT(COUNT(*), ':', COALESCE(SUM(CRC32(CONCAT_WS('|', d.ORDER_ITEM_ID, d.ORDER_ITEM_STATUS_CD, d.ROW_VER, d.DELIVERED_AT, d.PURCHASE_CONFIRMED_AT, d.PURCHASE_CONFIRMATION_METHOD_CD, d.FINAL_STATUS_REACHED_AT))), 0))"
                    + " FROM ORD_ORDER_ITEM_DETAIL d LEFT JOIN TMP_REHEARSAL_DELIVERED t ON t.ORDER_ITEM_ID = d.ORDER_ITEM_ID WHERE t.ORDER_ITEM_ID IS NULL AND d.ORDER_ITEM_ID <= " + lastItem;
            if (!resumed) {   // 배치를 부르기 전에 처음 상태를 모두 남긴다. 이 표가 있어야 이어서 센다
                String crc = jdbc.queryForObject(others, String.class);
                LocalDateTime first = jdbc.queryForObject("SELECT MAX(AUTO_PURCHASE_CONFIRM_DUE_DT) + INTERVAL 26 HOUR FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_STATUS_CD = 'DELIVERED'", LocalDateTime.class);
                jdbc.execute("CREATE TABLE TMP_REHEARSAL_STATE SELECT " + lastItem + " AS LAST_ITEM, " + lastHist + " AS LAST_HIST, '" + crc + "' AS OTHERS_CRC, CAST('" + java.sql.Timestamp.valueOf(first) + "' AS DATETIME(6)) AS NEXT_AT");
            }
            String before = jdbc.queryForObject("SELECT OTHERS_CRC FROM TMP_REHEARSAL_STATE", String.class);
            LocalDateTime at = jdbc.queryForObject("SELECT NEXT_AT FROM TMP_REHEARSAL_STATE", LocalDateTime.class);
            jdbc.update("UPDATE TMP_REHEARSAL_STATE SET NEXT_AT = NEXT_AT + INTERVAL 2 DAY");
            r.put("이어서 센 것", resumed);
            r.put("이번에 부르기 전 이미 확정", n(jdbc, "SELECT COUNT(*) FROM TMP_REHEARSAL_DELIVERED t JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = t.ORDER_ITEM_ID WHERE d.ORDER_ITEM_STATUS_CD = 'PURCHASE_CONFIRMED'"));
            r.put("배송 완료였던 상품", n(jdbc, "SELECT COUNT(*) FROM TMP_REHEARSAL_DELIVERED"));
            r.put("그 가운데 예외 31일", n(jdbc, "SELECT COUNT(*) FROM TMP_REHEARSAL_DELIVERED WHERE BASIS_CD = 'MAX_PERIOD_EXCEPTION'"));
            String made = "SELECT COUNT(*) FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_STATUS_HIST_ID > " + lastHist + " AND AFTER_STATUS_CD = 'PURCHASE_CONFIRMED'";
            LocalDateTime[] runs = {at, at.plusHours(1), at.plusDays(1)};
            long seen = n(jdbc, made);
            for (int i = 0; i < runs.length; i++) {
                clock.accept(runs[i]);
                System.out.println("[확정예행] 배치 시작 " + (i + 1) + "번째 " + runs[i]);   // 끊을 때를 고르는 표시
                long t = System.nanoTime();
                BatchRunRow b = confirm.autoConfirm();
                long now = n(jdbc, made);
                r.put((i + 1) + "번째 실행 " + runs[i], (b == null ? "돌지 않음" : b.batchRunStatusCd + " " + b.resultSummaryJson) + ", 새로 확정 " + (now - seen) + ", " + (System.nanoTime() - t) / 1_000_000 + "ms");
                seen = now;
            }
            r.put("새 확정 이력", seen);
            r.put("이력이 두 번 생긴 상품", n(jdbc, "SELECT COUNT(*) FROM (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_STATUS_HIST_ID > " + lastHist + " AND AFTER_STATUS_CD = 'PURCHASE_CONFIRMED' GROUP BY ORDER_ITEM_ID HAVING COUNT(*) > 1) x"));
            r.put("배송 완료가 아니던 상품에 생긴 이력", n(jdbc, "SELECT COUNT(*) FROM ORD_ORDER_ITEM_STATUS_HIST h LEFT JOIN TMP_REHEARSAL_DELIVERED t ON t.ORDER_ITEM_ID = h.ORDER_ITEM_ID WHERE h.ORDER_ITEM_STATUS_HIST_ID > " + lastHist + " AND t.ORDER_ITEM_ID IS NULL"));
            r.put("배송 완료가 아니던 상품이 그대로", before.equals(jdbc.queryForObject(others, String.class)));
            r.put("이제 확정된 상품", n(jdbc, "SELECT COUNT(*) FROM TMP_REHEARSAL_DELIVERED t JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = t.ORDER_ITEM_ID WHERE d.ORDER_ITEM_STATUS_CD = 'PURCHASE_CONFIRMED'"));
            r.put("근거가 이력에도 남은 예외", n(jdbc, "SELECT COUNT(*) FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_STATUS_HIST_ID > " + lastHist + " AND STATUS_CHANGE_REASON_CN = '" + PurchaseConfirmService.UNKNOWN_BASIS + "'"));
            r.put("예정일보다 이른 확정", n(jdbc, "SELECT COUNT(*) FROM TMP_REHEARSAL_DELIVERED t JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = t.ORDER_ITEM_ID WHERE d.PURCHASE_CONFIRMED_AT < d.AUTO_PURCHASE_CONFIRM_DUE_DT"));
        }
        if (!keep) jdbc.execute("DROP TABLE TMP_REHEARSAL_DELIVERED, TMP_REHEARSAL_STATE");
        return r;
    }

    private static long n(JdbcTemplate jdbc, String sql) { return jdbc.queryForObject(sql, Long.class); }
}
