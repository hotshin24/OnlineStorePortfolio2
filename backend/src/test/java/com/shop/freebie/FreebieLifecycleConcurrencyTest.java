package com.shop.freebie;

import com.shop.TestcontainersConfiguration;
import com.shop.common.persistence.Audited;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

/** CI의 MySQL 8.4에서 실행한다. 각 시험은 고유 품목·주문을 사용하며 실행 중 DB는 로컬에서 시작하지 않는다. */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class FreebieLifecycleConcurrencyTest {
    @Autowired FreebieItemService items;
    @Autowired FreebieStockService stocks;
    @Autowired FreebieStockMapper stockMapper;
    @Autowired FreebieFulfillmentService lifecycle;
    @Autowired FreebieFulfillmentMapper mapper;
    @Autowired com.shop.inventory.mapper.ReconMapper recon;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired Clock clock;

    private record Fixture(long stock, long item, long order, long warehouse) {}
    private Fixture fixture(int qty, boolean reserve) {
        var item = items.register(new FreebieItemService.NewItem("경합 " + UUID.randomUUID().toString().substring(0, 30), null, "사은품", null, null, 1000L, "NOT_TARGET", null), 1);
        items.start(item.freebieItemId, item.rowVer);
        long warehouse = warehouse();
        long stock = stocks.open(warehouse, item.freebieItemId, qty, 0, null);
        long order = cloneOrder();
        if (reserve) tx.executeWithoutResult(s -> { lock(order); reserve(stock, item.freebieItemId, order); });
        return new Fixture(stock, item.freebieItemId, order, warehouse);
    }
    private long warehouse() {
        // 선반 관리 중인 공유 창고를 되돌리지 않고 활성 보관 창고를 새로 만든다.
        for (int attempt = 0; attempt < 10; attempt++) {
            int value = ThreadLocalRandom.current().nextInt(26 * 26 * 26 * 100);
            String code = "" + (char) ('A' + value / 67600) + (char) ('A' + value / 2600 % 26)
                    + (char) ('A' + value / 100 % 26) + String.format(Locale.ROOT, "%02d", value % 100);
            var key = new org.springframework.jdbc.support.GeneratedKeyHolder();
            try {
                jdbc.update(connection -> {
                    var statement = connection.prepareStatement("INSERT INTO SCM_WAREHOUSE "
                            + "(WAREHOUSE_CD, WAREHOUSE_NM, WAREHOUSE_ROLE_CD, CUSTOMER_SHIPMENT_YN, USE_YN, USE_STATUS_CHANGED_AT, "
                            + "WAYBILL_DISPLAY_NM, POSTAL_CODE_VAL, ROAD_ADDR, REPRESENTATIVE_PHONE_NO, CREATED_BY_TYPE_CD, CREATED_BY) "
                            + "VALUES (?, '사은품 경합 전용', 'STORAGE', 'N', 'Y', ?, '시험 창고', '00000', '시험 주소', '000-000-0000', 'SYSTEM', 'C36-TEST')",
                            java.sql.Statement.RETURN_GENERATED_KEYS);
                    statement.setString(1, code);
                    statement.setObject(2, LocalDateTime.now(clock));
                    return statement;
                }, key);
                return Objects.requireNonNull(key.getKey()).longValue();
            } catch (org.springframework.dao.DuplicateKeyException collision) {
                if (attempt == 9) throw collision;
            }
        }
        throw new AssertionError("시험 창고 코드 생성 실패");
    }
    private long cloneOrder() {
        // 기존 테스트 주문의 필수 사본을 복제하고 중복 방지 값만 새로 만든다. 운영 자료에는 실행하지 않는다.
        var columns = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ORD_ORDER' AND EXTRA NOT LIKE '%GENERATED%' AND EXTRA NOT LIKE '%auto_increment%' ORDER BY ORDINAL_POSITION", String.class);
        String names = String.join(",", columns);
        String values = String.join(",", columns.stream().map(c -> switch (c) {
            case "ORDER_NO", "ORDER_REQUEST_KEY_VAL" -> "?";
            default -> c;
        }).toList());
        String unique = UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO ORD_ORDER (" + names + ") SELECT " + values + " FROM ORD_ORDER ORDER BY ORDER_ID LIMIT 1", "20261226-" + unique.substring(0,6).toUpperCase(Locale.ROOT), "C33-" + unique);
        return jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_REQUEST_KEY_VAL = ?", Long.class, "C33-" + unique);
    }
    private void lock(long order) { jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_ID = ? FOR UPDATE", Long.class, order); }
    private boolean reserve(long stock, long item, long order) {
        stockMapper.lockStock(stock);
        if (stockMapper.reserve(stock, 1, new Audited() {}) == 0) return false;
        jdbc.update("INSERT INTO ORD_ORDER_SUPPLEMENT (ORDER_ID, FREEBIE_ITEM_ID, FREEBIE_STOCK_ID, FREEBIE_QTY, FREEBIE_UNIT_VALUE_AMT, FREEBIE_RESERVATION_STATUS_CD, FREEBIE_RESERVATION_CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?,?,?,1,1000,'RESERVED',?,'SYSTEM','C33-TEST')", order, item, stock, LocalDateTime.now(clock));
        return true;
    }
    private List<Object> race(Callable<?> a, Callable<?> b) throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var gate = new CountDownLatch(1);
            var fa = pool.submit(() -> { if (!gate.await(5, TimeUnit.SECONDS)) throw new AssertionError("시작 대기 초과"); return a.call(); });
            var fb = pool.submit(() -> { if (!gate.await(5, TimeUnit.SECONDS)) throw new AssertionError("시작 대기 초과"); return b.call(); });
            gate.countDown(); return Arrays.asList(fa.get(15, TimeUnit.SECONDS), fb.get(15, TimeUnit.SECONDS));
        }
    }
    private String status(long order) { return jdbc.queryForObject("SELECT FREEBIE_RESERVATION_STATUS_CD FROM ORD_ORDER_SUPPLEMENT WHERE ORDER_ID = ?", String.class, order); }
    private void balanced(long stock) {
        assertThat(recon.freebieDiffs().stream().filter(d -> Objects.equals(d.freebieStockId, stock)).toList())
            .hasSize(1).allSatisfy(d -> assertThat(d.firstBookQty).isEqualTo(d.firstComparedQty));
    }
    @Test void twoOrdersCompeteForLastUnit() throws Exception {
        var f = fixture(1, false); long second = cloneOrder();
        var result = race(() -> tx.execute(s -> { lock(f.order); return reserve(f.stock, f.item, f.order); }),
                          () -> tx.execute(s -> { lock(second); return reserve(f.stock, f.item, second); }));
        assertThat(result.stream().filter(Boolean.TRUE::equals).count()).isEqualTo(1); balanced(f.stock);
    }
    @Test void sameDispatchTwicePostsOneLedger() throws Exception {
        var f = fixture(1, true); var now = LocalDateTime.now(clock);
        Callable<Object> ship = () -> tx.execute(s -> { lock(f.order); lifecycle.ship(f.order, f.warehouse, 770001, 770002, 1, now); return true; });
        race(ship, ship);
        assertThat(status(f.order)).isEqualTo("SHIPPED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_FREEBIE_LEDGER WHERE FREEBIE_STOCK_ID = ? AND FREEBIE_LEDGER_REASON_CD = 'ORDER_SHIPMENT'", Integer.class, f.stock)).isEqualTo(1);
        balanced(f.stock);
    }
    @Test void cancelAndDispatchSerializeAndNeverConsumeReleasedStock() throws Exception {
        var f = fixture(1, true); var now = LocalDateTime.now(clock);
        race(() -> tx.execute(s -> { lock(f.order); lifecycle.release(f.order, now); return true; }),
             () -> { try { return tx.execute(s -> { lock(f.order); lifecycle.ship(f.order, f.warehouse, 770011, 770012, 1, now); return true; }); }
                     catch (com.shop.common.web.BusinessException ex) { return false; } });
        assertThat(status(f.order)).isIn("RELEASED", "SHIPPED"); balanced(f.stock);
        assertThat(jdbc.queryForObject("SELECT RESERVED_QTY FROM INV_FREEBIE_STOCK WHERE FREEBIE_STOCK_ID = ?", Integer.class, f.stock)).isZero();
    }
    @Test void twoFollowUpRequestsCreateOnlyOneRequestAndLine() throws Exception {
        var f = fixture(1, true); var now = LocalDateTime.now(clock); String key = "FREEBIE:" + f.order + ":1";
        Callable<Object> follow = () -> tx.execute(s -> { lock(f.order); mapper.insertFollowUp(f.order, key, now, new Audited() {}); lifecycle.attach(f.order, mapper.followUpId(key)); return true; });
        race(follow, follow);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_KEY_VAL = ?", Integer.class, key)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST_ITEM WHERE FREEBIE_ORDER_ID = ?", Integer.class, f.order)).isEqualTo(1);
    }
    @Test void repeatedCancellationLeavesZeroReservationAndNoReconDifference() {
        var f = fixture(1, true); var now = LocalDateTime.now(clock);
        tx.executeWithoutResult(s -> { lock(f.order); lifecycle.release(f.order, now); lifecycle.release(f.order, now); });
        assertThat(status(f.order)).isEqualTo("RELEASED");
        assertThat(jdbc.queryForObject("SELECT RESERVED_QTY FROM INV_FREEBIE_STOCK WHERE FREEBIE_STOCK_ID = ?", Integer.class, f.stock)).isZero(); balanced(f.stock);
    }
}
