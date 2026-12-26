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
import java.util.concurrent.CompletableFuture;
import java.time.Clock;
import java.time.YearMonth;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@org.springframework.test.annotation.DirtiesContext
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class FreebieStockConcurrencyTest {
    @Autowired FreebieItemService items;
    @Autowired FreebieStockService stocks;
    @Autowired FreebieStockMapper mapper;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.shop.closing.ClosingMapper closing;
    @Autowired Clock clock;
    @Autowired FreebiePurchaseService purchases;


    @Test void purchaseReceiptIsAtomicAndRejectsDuplicateSeenQuantity() {
        var item = items.register(new FreebieItemService.NewItem("구매 입고 시험", null, "사은품", null, null, 0L, "NOT_TARGET", null), 1);
        items.start(item.freebieItemId, item.rowVer);
        long id = stocks.open(com.shop.fixtures.WarehouseFixture.create(jdbc, clock), item.freebieItemId, 0, 0, null);
        var plan = purchases.plan(id, new FreebiePurchaseService.NewPlan(2, java.time.LocalDate.now(clock)));
        assertThat(purchases.receive(plan.inboundPlanId, new FreebiePurchaseService.Receive(0, 1, null, null)).receivedQty).isEqualTo(1);
        assertThatThrownBy(() -> purchases.receive(plan.inboundPlanId, new FreebiePurchaseService.Receive(0, 1, null, null))).hasMessageContaining("받은 수량");
        assertThat(purchases.receive(plan.inboundPlanId, new FreebiePurchaseService.Receive(1, 1, null, null)).inboundPlanStatusCd).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT NORMAL_QTY FROM INV_FREEBIE_STOCK WHERE FREEBIE_STOCK_ID = ?", Integer.class, id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_FREEBIE_LEDGER WHERE FREEBIE_STOCK_ID = ? AND RECEIPT_ID IS NOT NULL AND INBOUND_PLAN_ID = ?", Integer.class, id, plan.inboundPlanId)).isEqualTo(2);
    }

    @Test void monthlySnapshotUsesOpeningAndAdjustmentAndCanBeRecalculated() {
        var item = items.register(new FreebieItemService.NewItem("월말 시험", null, "사은품", null, null, 0L, "NOT_TARGET", null), 1);
        items.start(item.freebieItemId, item.rowVer);
        YearMonth now = YearMonth.now(clock);
        long id = stocks.open(com.shop.fixtures.WarehouseFixture.create(jdbc, clock), item.freebieItemId, 5, 1, now.minusMonths(1).atDay(1));
        stocks.count(id, new FreebieStockService.Count(5, 1, 7, 1, "FOUND", "실사 초과 발견", null), 1);
        tx.executeWithoutResult(s -> closing.fillFreebieSnapshot(now.toString().replace("-", ""), now.atDay(1), now.atEndOfMonth(), new Audited() {}));
        var row = jdbc.queryForMap("SELECT NORMAL_QTY, OPENING_NORMAL_QTY, MONTH_ADJUST_NORMAL_QTY FROM INV_FREEBIE_MONTHLY_SNAPSHOT WHERE FREEBIE_STOCK_ID = ?", id);
        assertThat(((Number) row.get("NORMAL_QTY")).intValue()).isEqualTo(7);
        assertThat(((Number) row.get("OPENING_NORMAL_QTY")).intValue()).isEqualTo(5);
        assertThat(((Number) row.get("MONTH_ADJUST_NORMAL_QTY")).intValue()).isEqualTo(2);
        stocks.count(id, new FreebieStockService.Count(7, 1, 8, 1, "FOUND", "재확인 초과 발견", null), 1);
        tx.executeWithoutResult(s -> closing.fillFreebieSnapshot(now.toString().replace("-", ""), now.atDay(1), now.atEndOfMonth(), new Audited() {}));
        assertThat(jdbc.queryForObject("SELECT NORMAL_QTY FROM INV_FREEBIE_MONTHLY_SNAPSHOT WHERE FREEBIE_STOCK_ID = ?", Integer.class, id)).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_FREEBIE_MONTHLY_SNAPSHOT WHERE FREEBIE_STOCK_ID = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test void onlyOneOfTwoOrdersCanReserveLastGift() throws Exception {
        var item = items.register(new FreebieItemService.NewItem("동시성 시험", null, "사은품", null, null, 0L, "NOT_TARGET", null), 1);
        items.start(item.freebieItemId, item.rowVer);
        long id = stocks.open(com.shop.fixtures.WarehouseFixture.create(jdbc, clock), item.freebieItemId, 1, 0, null);
        CountDownLatch start = new CountDownLatch(1);
        java.util.function.Supplier<Integer> reserve = () -> {
            try { start.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new RuntimeException(e); }
            return tx.execute(s -> mapper.reserve(id, 1, new Audited() {}));
        };
        var a = CompletableFuture.supplyAsync(reserve);
        var b = CompletableFuture.supplyAsync(reserve);
        start.countDown();
        assertThat(a.get(10, TimeUnit.SECONDS) + b.get(10, TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT RESERVED_QTY FROM INV_FREEBIE_STOCK WHERE FREEBIE_STOCK_ID = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT GENERAL_ISSUABLE_QTY FROM INV_FREEBIE_STOCK WHERE FREEBIE_STOCK_ID = ?", Integer.class, id)).isZero();
    }
}
