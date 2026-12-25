package com.shop.scenario;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.util.*;
import java.util.stream.Collectors;

import static com.shop.scenario.NameMap.sql;

/**
 * 4번 세션: 새 V17(구현 IM-960, 500건 묶음 반복) 파기의 500건 초과 검증. 판정은 supplement/scripts/purge_check.py(DB 전체 전후 비교)가 한다.
 * 데이터: 만료 주문 1,203건(앞 501건은 알림이 가리켜 건너뜀 → 첫 묶음 전체가 지울 수 없는 주문), 파기 주문 1,001건, 파기 출고 1,201건.
 * 예전 V17(한 번에 500건)로 돌리면 "파기해야 할 칸·행이 남음"으로 잡혀야 한다 (판정기 양성 대조).
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class PurgeOver500Test {

    static final int EXPIRED = 1203, REFERENCED = 501, ORDERS = 1001, SHIPMENTS = 1201;
    static final String CH = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    static final JsonMapper JSON = JsonMapper.builder().build();
    @Autowired JdbcTemplate jdbc;
    final Map<String, List<String>> cols = new HashMap<>();

    static String no(String ymd, int k) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 6; i++, k /= 31) b.insert(0, CH.charAt(k % 31));
        return ymd + "-" + b;
    }

    /** 틀 행 하나를 값만 바꿔 n번 복사 */
    void copy(String table, String pk, long from, List<Map<String, Object>> rows) {
        String t = NameMap.t(table);
        List<String> cs = cols.computeIfAbsent(t, x -> jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?"
                + " AND EXTRA NOT IN ('VIRTUAL GENERATED', 'STORED GENERATED') ORDER BY ORDINAL_POSITION", String.class, x));
        List<String> keys = new ArrayList<>(rows.getFirst().keySet());
        List<String> over = keys.stream().map(k -> NameMap.c(table, k)).toList();
        if (!cs.containsAll(over)) throw new IllegalStateException(table + " 없는 칸 " + over);
        List<String> order = cs.stream().filter(over::contains).toList();
        String q = "INSERT INTO `" + t + "` (" + cs.stream().map(c -> "`" + c + "`").collect(Collectors.joining(", ")) + ") SELECT "
                + cs.stream().map(c -> over.contains(c) ? "?" : "`" + c + "`").collect(Collectors.joining(", ")) + " FROM `" + t + "` WHERE `" + NameMap.c(table, pk) + "` = " + from;
        List<Object[]> args = rows.stream().map(r -> order.stream().map(c -> r.get(keys.get(over.indexOf(c)))).toArray()).toList();
        int n = Arrays.stream(jdbc.batchUpdate(q, args)).sum();
        if (n != rows.size()) throw new IllegalStateException("복사 " + table + " " + n + "/" + rows.size());
    }

    interface Row { Map<String, Object> of(int k); }

    static List<Map<String, Object>> rows(int n, Row f) {
        List<Map<String, Object>> l = new ArrayList<>();
        for (int k = 0; k < n; k++) l.add(new LinkedHashMap<>(f.of(k)));
        return l;
    }

    @Test
    @DisplayName("P2 파기 500건 초과: 만료 주문 1,203(앞 501건 건너뜀)·파기 주문 1,001·출고 1,201, 재실행")
    void over500() throws Exception {
        ObjectNode facts = JSON.createObjectNode();
        PurgeRegressionTest.repeatable = true;   // 실제로는 DB 이벤트가 부른다
        facts.put("isolation", "RR");
        facts.put("today", jdbc.queryForObject("SELECT CURDATE()", String.class));
        facts.putObject("size").put("expired", EXPIRED).put("referenced", REFERENCED).put("orders", ORDERS).put("shipments", SHIPMENTS);
        // 만료 주문의 틀: 주문 4를 결제 만료로 만들고 확보를 실제 흐름처럼 푼다
        jdbc.update(sql("UPDATE ${ORD_ORDER} SET ${ORD_ORDER.ORDER_STATUS_CD} = 'PAYMENT_EXPIRED', ${ORD_ORDER.PAYMENT_EXPIRED_AT} = NOW(6) - INTERVAL 40 DAY WHERE ${ORD_ORDER.ORDER_ID} = 4"));
        jdbc.update(sql("UPDATE ${ORD_ORDER_ITEM_DETAIL} SET ${ORD_ORDER_ITEM_DETAIL.ORDER_ITEM_STATUS_CD} = 'PAYMENT_EXPIRED' WHERE ${ORD_ORDER_ITEM_DETAIL.ORDER_ITEM_ID} = 5"));
        jdbc.update(sql("UPDATE ${ORD_ORDER_DETAIL} SET ${ORD_ORDER_DETAIL.PII_RETENTION_END_DT} = CURDATE() - INTERVAL 1 DAY WHERE ${ORD_ORDER_DETAIL.ORDER_ID} IN (1, 4)"));
        jdbc.update(sql("UPDATE ${DLV_SHIPMENT} SET ${DLV_SHIPMENT.PII_RETENTION_END_DT} = CURDATE() - INTERVAL 1 DAY WHERE ${DLV_SHIPMENT.SHIPMENT_ID} = 1"));
        PurgeRegressionTest.release(jdbc, 5, "RESERVED_QTY", "PAYMENT_EXPIRED");
        PurgeRegressionTest.finishPayment(jdbc);   // 끝나지 않은 결제가 있으면 남긴다 (V38)

        long e = 100_000, i = 200_000, o = 300_000;
        copy("ORD_ORDER", "ORDER_ID", 4, rows(EXPIRED, k -> Map.of("ORDER_ID", e + k, "ORDER_NO", no("20261031", k), "ORDER_REQUEST_KEY_VAL", "P2E-" + (e + k))));
        copy("ORD_ORDER_DETAIL", "ORDER_ID", 4, rows(EXPIRED, k -> Map.of("ORDER_ID", e + k)));
        copy("ORD_ORDER_ITEM", "ORDER_ITEM_ID", 5, rows(EXPIRED, k -> Map.of("ORDER_ITEM_ID", i + k, "ORDER_ID", e + k, "ORDER_ITEM_NO", no("20261031", k) + "-01")));
        copy("ORD_ORDER_ITEM_DETAIL", "ORDER_ITEM_ID", 5, rows(EXPIRED, k -> Map.of("ORDER_ITEM_ID", i + k)));
        // 종결된 확보: 주문이 지워진 뒤 값 참조가 끊기는 것이 정상인지(IM-967) 많은 건수로 본다
        copy("INV_STOCK_COMMITMENT", "STOCK_COMMITMENT_ID", 5, rows(EXPIRED, k -> Map.of("STOCK_COMMITMENT_ID", i + k, "ORDER_ITEM_ID", i + k)));
        long send = jdbc.queryForObject(sql("SELECT MIN(${SYS_NOTIFICATION_SEND.NOTIFICATION_SEND_ID}) FROM ${SYS_NOTIFICATION_SEND} WHERE ${SYS_NOTIFICATION_SEND.ORDER_ID} IS NOT NULL"), Long.class);
        copy("SYS_NOTIFICATION_SEND", "NOTIFICATION_SEND_ID", send, rows(REFERENCED, k -> Map.of("NOTIFICATION_SEND_ID", 900_000L + k, "ORDER_ID", e + k,
                "SEND_KEY_VAL", "P2SKIP:" + (e + k), "VENDOR_REQUEST_NO", "P2SKIP-" + (e + k))));
        copy("ORD_ORDER", "ORDER_ID", 1, rows(ORDERS, k -> Map.of("ORDER_ID", o + k, "ORDER_NO", no("20261030", k), "ORDER_REQUEST_KEY_VAL", "P2O-" + (o + k))));
        copy("ORD_ORDER_DETAIL", "ORDER_ID", 1, rows(ORDERS, k -> Map.of("ORDER_ID", o + k)));
        copy("DLV_SHIPMENT", "SHIPMENT_ID", 1, rows(SHIPMENTS, k -> Map.of("SHIPMENT_ID", 400_000L + k, "SHIPMENT_NO", no("20261029", k))));

        File root = new File(Optional.ofNullable(NameMap.prop("regression.out", "REGRESSION_OUT")).orElse("build/test-results/test/purge_PurgeOver500Test"));
        RegressionDump.dump(jdbc, new File(root, "before"));
        facts.put("beforeAt", jdbc.queryForObject("SELECT NOW(6)", String.class));
        ObjectNode first = facts.putObject("runs1");
        for (String[] j : PurgeRegressionTest.JOBS) {
            PurgeRegressionTest.call(jdbc, j[1] + "('MANUAL', 1, CURDATE(), NULL)");
            first.set(j[0], PurgeRegressionTest.lastRun(jdbc, j[0]));
        }
        facts.put("after1At", jdbc.queryForObject("SELECT NOW(6)", String.class));
        RegressionDump.dump(jdbc, new File(root, "after1"));
        ObjectNode again = facts.putObject("runs2");
        for (String[] j : PurgeRegressionTest.JOBS) {
            PurgeRegressionTest.call(jdbc, j[1] + "('RERUN', 1, CURDATE(), " + first.get(j[0]).get("id").asLong() + ")");
            again.set(j[0], PurgeRegressionTest.lastRun(jdbc, j[0]));
        }
        RegressionDump.dump(jdbc, new File(root, "after2"));
        JSON.writeValue(new File(root, "facts.json"), facts);
    }
}
