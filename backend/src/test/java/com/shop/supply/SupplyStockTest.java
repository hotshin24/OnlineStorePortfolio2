package com.shop.supply;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.supply.mapper.SupplyMapper;
import com.shop.supply.service.PackagingDeductService;
import com.shop.supply.service.SupplyItemService;
import com.shop.supply.service.SupplyStockService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 운영자재 품목, 현재고, 원장, 포장재 하루 차감 (4차) */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class SupplyStockTest {

    static final long ICH = 1;
    @Autowired JdbcTemplate jdbc;
    @Autowired SupplyItemService items;
    @Autowired SupplyStockService stocks;
    @Autowired PackagingDeductService deduct;
    @Autowired SupplyMapper mapper;

    long maxItem, maxStock, maxLedger, maxException, maxLog, maxRun, maxSend;

    @BeforeEach
    void setUp() {
        maxItem = max("SUPPLY_ITEM_ID", "SCM_SUPPLY_ITEM");
        maxStock = max("SUPPLY_STOCK_ID", "INV_SUPPLY_STOCK");
        maxLedger = max("SUPPLY_LEDGER_ID", "INV_SUPPLY_LEDGER");
        maxException = max("STOCK_EXCEPTION_ID", "INV_STOCK_EXCEPTION");
        maxLog = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM INV_SUPPLY_LEDGER WHERE SUPPLY_LEDGER_ID > ? ORDER BY SUPPLY_LEDGER_ID DESC", maxLedger);
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxException);
        jdbc.update("DELETE FROM INV_SUPPLY_STOCK WHERE SUPPLY_STOCK_ID > ?", maxStock);
        jdbc.update("DELETE FROM SCM_SUPPLY_ITEM WHERE SUPPLY_ITEM_ID > ?", maxItem);
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("UPDATE SYS_BATCH_JOB SET CURRENT_BATCH_RUN_ID = NULL, LOCK_EXPIRES_AT = NULL, LOCK_OWNER_INSTANCE_NM = NULL WHERE JOB_CD = 'SCM_PACKAGING_DEDUCT'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
    }

    @Test
    @DisplayName("품목: 새 품목은 준비 중이라 창고에 못 놓는다. 사용을 시작하면 놓을 수 있다. 박스만 규격을 갖고, 같은 규격의 박스는 하나만 사용 중이다")
    void items() {
        code(() -> items.register(new SupplyItemService.NewItem("테이프", "TAPE", "ROLL", 1, "SMALL", null)), ErrorCode.SUPPLY_INPUT_INVALID);
        code(() -> items.register(new SupplyItemService.NewItem("박스", "BOX", "PIECE", 1, null, null)), ErrorCode.SUPPLY_INPUT_INVALID);
        long a = box("SMALL"), b = box("SMALL");
        assertThat((String) items.item(b).get("supplyItemCd")).matches("SP\\d{4}").isGreaterThan((String) items.item(a).get("supplyItemCd"));
        code(() -> stocks.open(ICH, a, 10, null, null, null, null), ErrorCode.SUPPLY_STATE_CONFLICT);
        jdbc.update("UPDATE SCM_SUPPLY_ITEM SET USE_YN = 'N', ITEM_STOP_REASON_CD = 'REPLACED' WHERE BOX_SIZE_CD = 'SMALL' AND USE_YN = 'Y' AND SUPPLY_ITEM_ID <= ?", maxItem);
        as(21, () -> { items.start(a, 0); return null; });
        code(() -> { items.start(b, 0); return null; }, ErrorCode.SUPPLY_STATE_CONFLICT);
        code(() -> { items.stop(a, 0, "REPLACED", null); return null; }, ErrorCode.ROW_VERSION_CONFLICT);
        as(21, () -> { items.stop(a, 1, "REPLACED", null); items.start(b, 0); return null; });
        assertThat(items.item(b)).containsEntry("useYn", "Y");
    }

    @Test
    @DisplayName("재고: 기초 100 → 실사 95(분실) → 기초 재고 정정 90 → 현재고 85. 틀린 장부로는 실사하지 못하고, 기준을 넘는 차이는 다른 관리자의 승인이 있어야 하고, 매일 검증 0건")
    void stock() {
        long s = stock(started("LABEL", null), 100);
        code(() -> stocks.count(s, new SupplyStockService.Count(99, 95, "LOSS", "x", null)), ErrorCode.SUPPLY_STATE_CONFLICT);
        code(() -> stocks.count(s, new SupplyStockService.Count(100, 95, "FOUND", "x", null)), ErrorCode.SUPPLY_INPUT_INVALID);
        assertThat(as(21, () -> stocks.count(s, new SupplyStockService.Count(100, 100, null, null, null))).diff()).isZero();
        as(21, () -> stocks.count(s, new SupplyStockService.Count(100, 95, "LOSS", "5장이 없음", null)));
        long opening = jdbc.queryForObject("SELECT SUPPLY_LEDGER_ID FROM INV_SUPPLY_LEDGER WHERE SUPPLY_STOCK_ID = ? AND SUPPLY_LEDGER_REASON_CD = 'OPENING_STOCK'", Long.class, s);
        Long re = as(21, () -> stocks.correct(s, opening, 90, "처음 수를 잘못 적음"));
        assertThat(qty(s)).isEqualTo(85);
        code(() -> stocks.correct(s, opening, 80, "두 번"), ErrorCode.SUPPLY_STATE_CONFLICT);
        code(() -> stocks.correct(s, re, 4, "실사보다 적게"), ErrorCode.SUPPLY_STATE_CONFLICT);   // 4 − 5 = −1
        code(() -> stocks.count(s, new SupplyStockService.Count(85, 50, "LOSS", "35장", null)), ErrorCode.STOCK_APPROVAL_REQUIRED);
        assertThat(as(1, () -> stocks.count(s, new SupplyStockService.Count(85, 50, "LOSS", "35장", 21L))).approved()).isTrue();
        assertThat(qty(s)).isEqualTo(50);
        assertChecks();
    }

    @Test
    @DisplayName("포장재 하루 차감: 어제 떠난 박스보다 재고가 1개 적으면 0까지만 빼고, 모자란 1개를 결과와 알림에 남긴다. 다시 돌려도 더 빼지 않는다")
    void packaging() {
        LocalDate yesterday = LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).minusDays(1);
        jdbc.update("UPDATE SCM_SUPPLY_ITEM SET USE_YN = 'N', ITEM_STOP_REASON_CD = 'REPLACED' WHERE BOX_SIZE_CD IS NOT NULL AND USE_YN = 'Y' AND SUPPLY_ITEM_ID <= ?", maxItem);
        List<java.util.Map<String, Object>> saved = jdbc.queryForList("SELECT s.SHIPMENT_ID, s.SHIPPED_AT FROM DLV_SHIPMENT s WHERE s.SHIPPED_AT IS NOT NULL");
        try {
            jdbc.update("UPDATE DLV_SHIPMENT SET SHIPPED_AT = ? WHERE SHIPPED_AT IS NOT NULL", yesterday.atTime(15, 0));
            List<SupplyMapper.BoxUse> use = mapper.findBoxUse(yesterday.atStartOfDay(), yesterday.plusDays(1).atStartOfDay());
            assertThat(use).as("시험 자료에 떠난 박스가 있다").isNotEmpty();
            SupplyMapper.BoxUse u = use.getFirst();
            long s = stock(started("BOX", u.boxSizeCd), u.cnt - 1, u.warehouseId);
            var run = deduct.deduct();
            assertThat(run.batchRunStatusCd).isEqualTo("SUCCEEDED");
            assertThat(run.resultSummaryJson).contains("shortages").contains("재고가 모자람");
            assertThat(qty(s)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND SEND_KEY_VAL LIKE 'SYS_BATCH_MONITOR_ALERT:%'", Integer.class, maxSend)).isPositive();
            deduct.deduct();
            assertThat(qty(s)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_SUPPLY_LEDGER WHERE LEDGER_KEY_VAL = ?", Integer.class, "PACK:" + yesterday + ":" + s)).isEqualTo(u.cnt > 1 ? 1 : 0);
            assertChecks();
        } finally {
            for (var r : saved) jdbc.update("UPDATE DLV_SHIPMENT SET SHIPPED_AT = ? WHERE SHIPMENT_ID = ?", r.get("SHIPPED_AT"), r.get("SHIPMENT_ID"));
            jdbc.update("UPDATE SCM_SUPPLY_ITEM SET USE_YN = 'N', ITEM_STOP_REASON_CD = 'REPLACED' WHERE USE_YN = 'Y' AND SUPPLY_ITEM_ID > ?", maxItem);   // 같은 규격의 박스는 하나만 쓴다
            jdbc.update("UPDATE SCM_SUPPLY_ITEM SET USE_YN = 'Y', ITEM_STOP_REASON_CD = NULL WHERE BOX_SIZE_CD IS NOT NULL AND ITEM_STOP_REASON_CD = 'REPLACED' AND SUPPLY_ITEM_ID <= ?", maxItem);
        }
    }

    @Test
    @DisplayName("동시성: 같은 장부를 보고 두 사람이 실사하면 하나만 이긴다. 원장 합계 = 현재고")
    void concurrentCount() throws Exception {
        long s = stock(started("TAPE", null), 20);
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService ex = Executors.newFixedThreadPool(2)) {
            List<Future<String>> f = List.of(21, 22).stream().map(a -> ex.submit(() -> {
                go.await();
                try {
                    as(a, () -> stocks.count(s, new SupplyStockService.Count(20, a == 21 ? 18 : 17, "LOSS", "실사", null)));
                    return "OK";
                } catch (BusinessException e) { return e.code().name(); }
            })).toList();
            go.countDown();
            List<String> r = List.of(f.get(0).get(), f.get(1).get());
            assertThat(r).containsExactlyInAnyOrder("OK", "SUPPLY_STATE_CONFLICT");
        }
        assertThat(qty(s)).isIn(17, 18);
        assertChecks();
    }

    private void assertChecks() {
        for (String r : List.of("SUPPLY_LEDGER_SUM", "SUPPLY_USE_TYPE", "SUPPLY_REVERSAL"))
            assertThat(mapper.check(r, 10)).as("매일 검증 " + r).noneMatch(k -> k.startsWith("INV_SUPPLY_STOCK:") && Long.parseLong(k.split(":")[1]) > maxStock || k.startsWith("INV_SUPPLY_LEDGER:") && Long.parseLong(k.split(":")[1]) > maxLedger);
    }

    private long box(String size) { return as(21, () -> items.register(new SupplyItemService.NewItem("시험 박스 " + size, "BOX", "PIECE", 10, size, null))); }

    private long started(String type, String size) {
        long id = as(21, () -> items.register(new SupplyItemService.NewItem("시험 " + type, type, "PIECE", 10, size, null)));
        as(21, () -> { items.start(id, 0); return null; });
        return id;
    }

    private long stock(long item, int qty) { return stock(item, qty, ICH); }

    private long stock(long item, int qty, long warehouse) { return as(21, () -> stocks.open(warehouse, item, qty, null, 10, 50, null)); }

    private int qty(long s) { return jdbc.queryForObject("SELECT NORMAL_QTY FROM INV_SUPPLY_STOCK WHERE SUPPLY_STOCK_ID = ?", Integer.class, s); }

    private long max(String col, String table) { return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class); }

    private void code(Callable<?> c, ErrorCode code) {
        assertThatThrownBy(() -> as(21, c)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private <T> T as(long admin, Callable<T> c) {
        return ActorContext.callAs(Actor.admin(admin), () -> {
            try { return c.call(); } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); }
        });
    }
}
