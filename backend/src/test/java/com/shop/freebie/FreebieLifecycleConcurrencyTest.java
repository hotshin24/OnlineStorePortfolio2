package com.shop.freebie;

import com.shop.TestcontainersConfiguration;
import com.shop.common.persistence.Audited;
import com.shop.common.web.SalesChannel;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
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
    @Autowired OrderCreateService orders;

    private record Fixture(long stock, long item, long order, long warehouse) {}
    private Fixture fixture(int qty, boolean reserve) {
        var item = items.register(new FreebieItemService.NewItem("경합 " + UUID.randomUUID().toString().substring(0, 30), null, "사은품", null, null, 1000L, "NOT_TARGET", null), 1);
        items.start(item.freebieItemId, item.rowVer);
        long warehouse = warehouse();
        long stock = stocks.open(warehouse, item.freebieItemId, qty, 0, null);
        long order = createOrder();
        if (reserve) tx.executeWithoutResult(s -> { lock(order); reserve(stock, item.freebieItemId, order); });
        return new Fixture(stock, item.freebieItemId, order, warehouse);
    }
    private long warehouse() { return com.shop.fixtures.WarehouseFixture.create(jdbc, clock); }
    // 근거: ord_content.py OC-59 A·OC-241 A·OC-130 B — 번호·결제 기한·주문 상세는 정식 주문 생성 경로로 함께 준비한다.
    private long createOrder() {
        // RetentionJudgeTest.buy와 같은 견적 → 주문 생성 서비스. 상품 재고는 경합 대상인 사은품 재고와 분리한다.
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 2, SOLD_OUT_AT = NULL WHERE SKU_ID = 1");
        var address = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236",
                "서울특별시 강남구 테헤란로 123", null, "101동 1001호", "DOOR", null, null, null, null);
        var lines = List.of(new OrderCreateRequest.Line(1L, 1));
        long amount = orders.quote(1, SalesChannel.APP, new OrderCreateService.QuoteRequest("BUY_NOW", lines)).paymentAmt();
        String orderNo = orders.create(1, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1",
                new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, address, "TERMS-2026-11")).orderNo();
        long id = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT PAYMENT_DUE_AT > ORDERED_AT FROM ORD_ORDER WHERE ORDER_ID = ?", Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER_SUPPLEMENT WHERE ORDER_ID = ?", Integer.class, id))
                .as("수동 예약 전 주문에 다른 행사 사은품이 없어야 한다").isZero();
        return id;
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
    // 근거: inv_content.py IC-383 A — 증정 가능 수량 이상으로 예약하지 않는다.
    @Test void twoOrdersCompeteForLastUnit() throws Exception {
        var f = fixture(1, false); long second = createOrder();
        var result = race(() -> tx.execute(s -> { lock(f.order); return reserve(f.stock, f.item, f.order); }),
                          () -> tx.execute(s -> { lock(second); return reserve(f.stock, f.item, second); }));
        assertThat(result.stream().filter(Boolean.TRUE::equals).count()).isEqualTo(1); balanced(f.stock);
    }
    // 근거: inv_content.py IC-395 A — 출고 때 정상·예약을 함께 한 번 줄인다.
    @Test void sameDispatchTwicePostsOneLedger() throws Exception {
        var f = fixture(1, true); var now = LocalDateTime.now(clock);
        Callable<Object> ship = () -> tx.execute(s -> { lock(f.order); lifecycle.ship(f.order, f.warehouse, 770001, 770002, 1, now); return true; });
        race(ship, ship);
        assertThat(status(f.order)).isEqualTo("SHIPPED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_FREEBIE_LEDGER WHERE FREEBIE_STOCK_ID = ? AND FREEBIE_LEDGER_REASON_CD = 'ORDER_SHIPMENT'", Integer.class, f.stock)).isEqualTo(1);
        balanced(f.stock);
    }
    // 근거: inv_content.py IC-395 A·IC-501 A — 취소·출고는 직렬 처리하고 예약을 한 번 소진한다.
    @Test void cancelAndDispatchSerializeAndNeverConsumeReleasedStock() throws Exception {
        var f = fixture(1, true); var now = LocalDateTime.now(clock);
        race(() -> tx.execute(s -> { lock(f.order); lifecycle.release(f.order, now); return true; }),
             () -> { try { return tx.execute(s -> { lock(f.order); lifecycle.ship(f.order, f.warehouse, 770011, 770012, 1, now); return true; }); }
                     catch (com.shop.common.web.BusinessException ex) { return false; } });
        assertThat(status(f.order)).isIn("RELEASED", "SHIPPED"); balanced(f.stock);
        assertThat(jdbc.queryForObject("SELECT RESERVED_QTY FROM INV_FREEBIE_STOCK WHERE FREEBIE_STOCK_ID = ?", Integer.class, f.stock)).isZero();
    }
    // 근거: ord_content.py 1-6 A·V9 상태/수량 제약 — 전체 취소 상태와 취소 수량을 함께 준비한다.
    private void endProductItems(long order) {
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM i USING (ORDER_ITEM_ID) SET d.ORDER_ITEM_STATUS_CD = 'CANCELED', d.CANCELED_QTY = i.ORDER_QTY WHERE i.ORDER_ID = ?", order);
        assertThat(mapper.allEnded(order)).isTrue();
    }
    // 근거: inv_content.py IC-395 A·ord_content.py OC-362~OC-365 — 전 상품 종료 시 예약을 한 번 해제한다.
    @Test void allEndedReleaseTwiceClosesWorkingUnpackedFollowUpOnce() {
        var f = fixture(1, true); var now = LocalDateTime.now(clock);
        long request = tx.execute(s -> {
            lock(f.order); endProductItems(f.order); String key = "FREEBIE:" + f.order + ":1";
            mapper.insertFollowUp(f.order, key, now, new Audited() {});
            long id = mapper.followUpId(key); lifecycle.attach(f.order, id);
            // 근거: dlv_content.py DC-49 A·V11 CK — 작업 지시 상태에는 처음 지시 시각이 필수다.
            jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = 'WAREHOUSE_WORKING', WAREHOUSE_RELEASED_AT = ? WHERE SHIPMENT_REQUEST_ID = ?", now, id);
            return id;
        });
        tx.executeWithoutResult(s -> { lock(f.order); lifecycle.releaseIfAllEnded(f.order, now); lifecycle.releaseIfAllEnded(f.order, now); });
        assertThat(status(f.order)).isEqualTo("RELEASED");
        assertThat(jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, request)).isEqualTo("CANCELED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ? AND STATUS_CHANGE_REASON_CD = 'ORDER_CANCELED'", Integer.class, request)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT RESERVED_QTY FROM INV_FREEBIE_STOCK WHERE FREEBIE_STOCK_ID = ?", Integer.class, f.stock)).isZero();
        balanced(f.stock);
    }
    // 근거: inv_content.py IC-395 A·ord_content.py OC-362~OC-365 — 전 상품 종료 시 예약을 한 번 해제한다.
    @Test void allEndedReleaseAndDispatchSerialize() throws Exception {
        var f = fixture(1, true); var now = LocalDateTime.now(clock);
        tx.executeWithoutResult(s -> { lock(f.order); endProductItems(f.order); });
        race(() -> tx.execute(s -> { lock(f.order); lifecycle.releaseIfAllEnded(f.order, now); return true; }),
             () -> { try { return tx.execute(s -> { lock(f.order); lifecycle.ship(f.order, f.warehouse, 770021, 770022, 1, now); return true; }); }
                     catch (com.shop.common.web.BusinessException ex) { return false; } });
        assertThat(status(f.order)).isIn("RELEASED", "SHIPPED");
        assertThat(jdbc.queryForObject("SELECT RESERVED_QTY FROM INV_FREEBIE_STOCK WHERE FREEBIE_STOCK_ID = ?", Integer.class, f.stock)).isZero();
        balanced(f.stock);
    }
    // 근거: dlv_content.py DC-227 A — 후속 발송은 FREEBIE:{주문 ID}:{순번} 요청 키를 쓴다.
    @Test void twoFollowUpRequestsCreateOnlyOneRequestAndLine() throws Exception {
        var f = fixture(1, true); var now = LocalDateTime.now(clock); String key = "FREEBIE:" + f.order + ":1";
        Callable<Object> follow = () -> tx.execute(s -> { lock(f.order); mapper.insertFollowUp(f.order, key, now, new Audited() {}); lifecycle.attach(f.order, mapper.followUpId(key)); return true; });
        race(follow, follow);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_KEY_VAL = ?", Integer.class, key)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST_ITEM WHERE FREEBIE_ORDER_ID = ?", Integer.class, f.order)).isEqualTo(1);
    }
    // 근거: inv_content.py IC-395 A — 취소는 기존 사은품 예약을 해제한다.
    @Test void repeatedCancellationLeavesZeroReservationAndNoReconDifference() {
        var f = fixture(1, true); var now = LocalDateTime.now(clock);
        tx.executeWithoutResult(s -> { lock(f.order); lifecycle.release(f.order, now); lifecycle.release(f.order, now); });
        assertThat(status(f.order)).isEqualTo("RELEASED");
        assertThat(jdbc.queryForObject("SELECT RESERVED_QTY FROM INV_FREEBIE_STOCK WHERE FREEBIE_STOCK_ID = ?", Integer.class, f.stock)).isZero(); balanced(f.stock);
    }
}
