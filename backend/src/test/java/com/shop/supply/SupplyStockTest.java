package com.shop.supply;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.supply.mapper.SupplyMapper;
import com.shop.supply.service.PackagingDeductService;
import com.shop.supply.service.SupplyDisposalService;
import com.shop.supply.service.SupplyItemService;
import com.shop.supply.service.SupplyPurchaseService;
import com.shop.supply.service.SupplyStockService;
import com.shop.supply.service.SupplyTransferService;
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

    static final long ICH = 1, BSN = 2;
    @Autowired JdbcTemplate jdbc;
    @Autowired SupplyItemService items;
    @Autowired SupplyStockService stocks;
    @Autowired SupplyTransferService transfers;
    @Autowired PackagingDeductService deduct;
    @Autowired SupplyMapper mapper;
    @Autowired com.shop.supply.service.SupplyCheckRules rules;

    long maxItem, maxStock, maxLedger, maxException, maxLog, maxRun, maxSend;

    @Autowired com.shop.supply.service.SupplyDisposalService disposals;
    @Autowired SupplyPurchaseService purchases;
    @Autowired com.shop.sourcing.mapper.SourcingCheckMapper sourcingRules;
    private long maxWork, maxReceipt, maxPlan;
    private java.util.List<java.util.Map<String, Object>> shelves;

    @BeforeEach
    void setUp() {
        shelves = jdbc.queryForList("SELECT WAREHOUSE_ID, LOCATION_STOCK_STARTED_AT FROM SCM_WAREHOUSE");
        jdbc.update("UPDATE SCM_WAREHOUSE SET LOCATION_STOCK_STARTED_AT = NULL");   // 테스트 데이터는 두 창고가 선반 재고를 켠 뒤의 모습이다. 켠 창고의 이동은 막혀 있다
        maxItem = max("SUPPLY_ITEM_ID", "SCM_SUPPLY_ITEM");
        maxWork = max("DISPOSAL_WORK_ID", "SCM_DISPOSAL_WORK");
        maxReceipt = max("RECEIPT_ID", "SCM_RECEIPT");
        maxPlan = max("INBOUND_PLAN_ID", "INV_INBOUND_PLAN");
        maxStock = max("SUPPLY_STOCK_ID", "INV_SUPPLY_STOCK");
        maxLedger = max("SUPPLY_LEDGER_ID", "INV_SUPPLY_LEDGER");
        maxException = max("STOCK_EXCEPTION_ID", "INV_STOCK_EXCEPTION");
        maxLog = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
    }

    @AfterEach
    void restore() {
        for (var w : shelves) jdbc.update("UPDATE SCM_WAREHOUSE SET LOCATION_STOCK_STARTED_AT = ? WHERE WAREHOUSE_ID = ?", w.get("LOCATION_STOCK_STARTED_AT"), w.get("WAREHOUSE_ID"));
        jdbc.update("DELETE FROM INV_SUPPLY_LEDGER WHERE SUPPLY_LEDGER_ID > ? ORDER BY SUPPLY_LEDGER_ID DESC", maxLedger);
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxException);
        jdbc.update("DELETE FROM SCM_RECEIPT_LINE WHERE RECEIPT_ID > ? ORDER BY RECEIPT_LINE_ID DESC", maxReceipt);
        jdbc.update("DELETE FROM SCM_RECEIPT WHERE RECEIPT_ID > ? ORDER BY RECEIPT_ID DESC", maxReceipt);
        jdbc.update("DELETE FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID > ?", maxPlan);
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE (TARGET_TABLE_NM = 'SCM_RECEIPT' AND TARGET_ROW_ID > ?) OR (TARGET_TABLE_NM = 'INV_INBOUND_PLAN' AND TARGET_ROW_ID > ?)", maxReceipt, maxPlan);
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'SCM_DISPOSAL_WORK' AND TARGET_ROW_ID > ?", maxWork);
        jdbc.update("DELETE FROM SCM_DISPOSAL_WORK WHERE DISPOSAL_WORK_ID > ?", maxWork);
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
    @DisplayName("폐기: 요청과 승인은 다른 사람, 폐기 확인서 PDF 필수, 재고보다 많이는 안 됨. 처분 작업·원장·현재고가 함께 바뀌고, 둘이 같은 장부로 폐기하면 하나만, 선반 재고를 켠 창고는 막음")
    void disposal() throws Exception {
        long s = stock(started("LABEL", null), 40);
        byte[] pdf = "%PDF-1.4 test".getBytes();
        code(() -> disposals.dispose(s, new SupplyDisposalService.Disposal(40, 10, "젖음", null), pdf), ErrorCode.STOCK_APPROVAL_REQUIRED);
        code(() -> as(1, () -> disposals.dispose(s, new SupplyDisposalService.Disposal(40, 10, "젖음", 1L), pdf)), ErrorCode.STOCK_SELF_APPROVAL);
        code(() -> as(1, () -> disposals.dispose(s, new SupplyDisposalService.Disposal(40, 10, "젖음", 21L), "사진".getBytes())), ErrorCode.INVALID_REQUEST);
        code(() -> as(1, () -> disposals.dispose(s, new SupplyDisposalService.Disposal(40, 41, "젖음", 21L), pdf)), ErrorCode.SUPPLY_STATE_CONFLICT);
        assertThat(qty(s)).isEqualTo(40);
        var d = as(1, () -> disposals.dispose(s, new SupplyDisposalService.Disposal(40, 10, "물에 젖어 못 씀", 21L), pdf));
        assertThat(d.leftQty()).isEqualTo(30);
        assertThat(qty(s)).isEqualTo(30);
        assertThat(jdbc.queryForMap("SELECT w.DISPOSAL_TYPE_CD, w.DISPOSAL_STATUS_CD, w.REQUESTED_BY_ADMIN_USER_ID AS R, w.APPROVED_BY_ADMIN_USER_ID AS A, l.NORMAL_DELTA_QTY AS Q FROM SCM_DISPOSAL_WORK w"
                + " JOIN INV_SUPPLY_LEDGER l ON l.DISPOSAL_WORK_ID = w.DISPOSAL_WORK_ID WHERE w.DISPOSAL_NO = ?", d.disposalNo()))
                .containsEntry("DISPOSAL_TYPE_CD", "DISPOSAL").containsEntry("DISPOSAL_STATUS_CD", "COMPLETED").containsEntry("R", 21L).containsEntry("A", 1L).containsEntry("Q", -10);
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService ex = Executors.newFixedThreadPool(2)) {
            List<Future<String>> f = List.of(1, 22).stream().map(a -> ex.submit(() -> {
                go.await();
                try {
                    as(a, () -> disposals.dispose(s, new SupplyDisposalService.Disposal(30, 20, "함께", 21L), pdf));
                    return "OK";
                } catch (BusinessException e) { return e.code().name(); }
            })).toList();
            go.countDown();
            assertThat(List.of(f.get(0).get(), f.get(1).get())).containsExactlyInAnyOrder("OK", "SUPPLY_STATE_CONFLICT");
        }
        assertThat(qty(s)).isEqualTo(10);
        assertThat(rules.count("SUPPLY_DISPOSAL_LEDGER")).isZero();
        jdbc.update("INSERT INTO SCM_DISPOSAL_WORK (DISPOSAL_NO, WAREHOUSE_ID, DISPOSAL_TYPE_CD, DISPOSAL_STATUS_CD, DISPOSAL_REASON_CN, REQUESTED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, EVIDENCE_JSON, COMPLETED_AT,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('DP990101-0001', 1, 'DISPOSAL', 'COMPLETED', '원장 없음', 21, 1, NOW(6), '[]', NOW(6), 'ADMIN', '1')");
        assertThat(rules.count("SUPPLY_DISPOSAL_LEDGER")).isEqualTo(1);
        jdbc.update("DELETE FROM SCM_DISPOSAL_WORK WHERE DISPOSAL_NO = 'DP990101-0001'");
        jdbc.update("UPDATE SCM_WAREHOUSE SET LOCATION_STOCK_STARTED_AT = NOW(6)");
        code(() -> as(1, () -> disposals.dispose(s, new SupplyDisposalService.Disposal(10, 1, "선반", 21L), pdf)), ErrorCode.SUPPLY_STATE_CONFLICT);
        assertChecks();
    }

    @Test
    @DisplayName("구매 입고: 예정 100 → 60 → 40을 받아 끝. 많이 온 것은 예정을 먼저 늘리고, 잘못 센 것은 정정하면 예정이 다시 열리고, 닫으면 못 받은 만큼 취소. 둘이 같은 화면으로 받으면 하나만. 매일 검증 0건")
    void purchase() throws Exception {
        long s = stock(started("LABEL", null), 10);
        java.time.LocalDate day = java.time.LocalDate.now().plusDays(3);
        var p = as(21, () -> purchases.plan(s, new SupplyPurchaseService.Plan(100, day)));
        long id = ((Number) p.get("inboundPlanId")).longValue();
        code(() -> as(21, () -> purchases.plan(s, new SupplyPurchaseService.Plan(100, day))), ErrorCode.SUPPLY_STATE_CONFLICT);
        code(() -> purchases.plan(s, new SupplyPurchaseService.Plan(5, day.minusDays(10))), ErrorCode.SUPPLY_INPUT_INVALID);
        assertThat(get(id, 0, 60)).containsEntry("statusCd", "PARTIALLY_RECEIVED").containsEntry("receivedQty", 60);
        assertThat(qty(s)).isEqualTo(70);
        code(() -> get(id, 0, 60), ErrorCode.SUPPLY_STATE_CONFLICT);    // 같은 요청이 두 번
        code(() -> get(id, 60, 41), ErrorCode.SUPPLY_STATE_CONFLICT);   // 예정보다 많음
        long ver = version(id);
        code(() -> as(21, () -> purchases.change(id, new SupplyPurchaseService.Change(ver, 60, day, null))), ErrorCode.SUPPLY_INPUT_INVALID);
        code(() -> as(21, () -> purchases.change(id, new SupplyPurchaseService.Change(ver, 120, day.plusDays(1), null))), ErrorCode.SUPPLY_INPUT_INVALID);
        as(21, () -> purchases.change(id, new SupplyPurchaseService.Change(ver, 120, day.plusDays(1), "PRODUCTION_DELAY")));
        code(() -> as(21, () -> purchases.stop(id, ver, "옛 화면")), ErrorCode.ROW_VERSION_CONFLICT);
        java.time.LocalDateTime earlier = java.time.LocalDateTime.now().minusDays(1).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        assertThat(as(21, () -> purchases.receive(id, new SupplyPurchaseService.Receipt(60, 60, earlier, "7001")))).as("어제 온 것을 오늘 적음").containsEntry("statusCd", "COMPLETED").containsEntry("closeReasonCd", "FULL_RECEIPT");
        assertThat(qty(s)).isEqualTo(130);
        code(() -> get(id, 120, 1), ErrorCode.SUPPLY_STATE_CONFLICT);

        long second = receipt(id);
        assertThat(as(21, () -> purchases.correct(id, second, 50, "10개 더 셈"))).containsEntry("statusCd", "PARTIALLY_RECEIVED").containsEntry("receivedQty", 110);
        assertThat(qty(s)).isEqualTo(120);
        code(() -> as(21, () -> purchases.correct(id, second, 40, "다시")), ErrorCode.SUPPLY_STATE_CONFLICT);   // 이미 고친 입고
        long fixed = receipt(id);
        assertThat(as(21, () -> purchases.correct(id, fixed, 0, "안 옴"))).containsEntry("receivedQty", 60);
        assertThat(jdbc.queryForObject("SELECT FIRST_RECEIVED_AT = LAST_RECEIVED_AT AND FIRST_RECEIVED_AT > ? FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", Boolean.class, earlier, id)).as("없던 일이 된 어제의 입고는 도착 일시에서도 빠진다").isTrue();
        assertThat(qty(s)).isEqualTo(70);
        String no = jdbc.queryForObject("SELECT RECEIPT_NO FROM SCM_RECEIPT WHERE RECEIPT_ID = ?", String.class, second);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_RECEIPT WHERE ORIGINAL_RECEIPT_ID = ?", Integer.class, second)).as(no).isEqualTo(2);

        assertThat(all(() -> get(id, 60, 30), () -> get(id, 60, 30))).containsExactlyInAnyOrder("OK", "SUPPLY_STATE_CONFLICT");
        assertThat(qty(s)).isEqualTo(100);
        assertThat(as(21, () -> purchases.stop(id, version(id), "남은 30은 안 받음"))).containsEntry("statusCd", "COMPLETED").containsEntry("closeReasonCd", "SUPPLY_SHORTAGE").containsEntry("unreceivedCanceledQty", 30);
        var q = as(21, () -> purchases.plan(s, new SupplyPurchaseService.Plan(7, day)));
        long unused = ((Number) q.get("inboundPlanId")).longValue();
        assertThat(as(21, () -> purchases.stop(unused, version(unused), "안 삼"))).containsEntry("statusCd", "CANCELED");
        assertThat(sourcingRules.check("PLAN_RECEIVED", 100, java.time.LocalDateTime.now())).as("생산 입고 검증은 운영자재를 보지 않는다").doesNotContain("INV_INBOUND_PLAN:" + id);
        jdbc.update("UPDATE INV_INBOUND_PLAN SET RECEIVED_QTY = RECEIVED_QTY + 1, UNRECEIVED_CANCELED_QTY = UNRECEIVED_CANCELED_QTY - 1 WHERE INBOUND_PLAN_ID = ?", id);
        assertThat(rules.sample("SUPPLY_PURCHASE_QTY", 100)).as("틀린 장부를 찾는다").contains("INV_INBOUND_PLAN:" + id);   // 시험 자료의 예정 4는 입고 줄이 없는 옛 행이라 늘 함께 나온다
        jdbc.update("UPDATE INV_INBOUND_PLAN SET RECEIVED_QTY = RECEIVED_QTY - 1, UNRECEIVED_CANCELED_QTY = UNRECEIVED_CANCELED_QTY + 1 WHERE INBOUND_PLAN_ID = ?", id);
        assertThat(rules.sample("SUPPLY_PURCHASE_QTY", 100)).as("이 시험이 만든 예정은 모두 맞다").containsExactly("INV_INBOUND_PLAN:4");
        var last = as(21, () -> purchases.plan(s, new SupplyPurchaseService.Plan(9, day)));
        long shelf = ((Number) last.get("inboundPlanId")).longValue();
        jdbc.update("UPDATE SCM_WAREHOUSE SET LOCATION_STOCK_STARTED_AT = NOW(6)");
        code(() -> get(shelf, 0, 9), ErrorCode.SUPPLY_STATE_CONFLICT);
        code(() -> as(21, () -> purchases.correct(id, receipt(id), 1, "선반을 켠 뒤")), ErrorCode.SUPPLY_STATE_CONFLICT);
        assertChecks();
    }

    private java.util.Map<String, Object> get(long planId, int seen, int qty) { return as(21, () -> purchases.receive(planId, new SupplyPurchaseService.Receipt(seen, qty, null, null))); }

    private long version(long planId) { return jdbc.queryForObject("SELECT ROW_VER FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", Long.class, planId); }

    /** 그 예정의 마지막 입고 */
    private long receipt(long planId) { return jdbc.queryForObject("SELECT MAX(RECEIPT_ID) FROM SCM_RECEIPT_LINE WHERE INBOUND_PLAN_ID = ?", Long.class, planId); }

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

    // ---------------------------------------------------------------- 창고 이동 (재고 IC-603 A)

    @Test
    @DisplayName("창고 이동: 100개를 보내 60 → 35를 받고 5를 분실로 정리. 같은 요청은 한 번, 보낸 수보다 많이는 못 받고, 이동 중에는 두 창고의 월 이동 합이 −이동 중 수량")
    void transfer() {
        long s = stock(started("TAPE", null), 150);
        code(() -> transfers.send(new SupplyTransferService.Send(s, BSN, 151, 150, null)), ErrorCode.SUPPLY_STATE_CONFLICT);
        code(() -> transfers.send(new SupplyTransferService.Send(s, ICH, 1, 150, null)), ErrorCode.SUPPLY_INPUT_INVALID);
        var t = send(s, 100, 150);
        String no = no(t);
        assertThat(no).matches("TF\\d{6}-\\d{4}");
        code(() -> transfers.send(new SupplyTransferService.Send(s, BSN, 100, 150, null)), ErrorCode.SUPPLY_STATE_CONFLICT);   // 같은 화면에서 두 번 누름
        long b = ((Number) t.get("toSupplyStockId")).longValue();
        String k = key();
        assertThat(as(22, () -> transfers.receive(no, 60, k, null)).replayed()).isFalse();
        assertThat(as(22, () -> transfers.receive(no, 60, k, null)).replayed()).isTrue();
        code(() -> transfers.receive(no, 59, k, null), ErrorCode.SUPPLY_STATE_CONFLICT);
        assertThat(net(no)).isEqualTo(-40);
        code(() -> transfers.receive(no, 41, key(), null), ErrorCode.SUPPLY_STATE_CONFLICT);
        code(() -> transfers.cancel(no, "취소"), ErrorCode.SUPPLY_STATE_CONFLICT);   // 받은 줄이 있음
        as(22, () -> transfers.receive(no, 35, key(), "둘째 날"));
        code(() -> transfers.settleLoss(no, 4, "못 찾음", null, key()), ErrorCode.SUPPLY_STATE_CONFLICT);
        var d = as(22, () -> transfers.settleLoss(no, 5, "못 찾음", null, key()));
        assertThat(d).containsEntry("statusCd", "DONE");
        assertThat(((Number) d.get("lostQty")).intValue()).isEqualTo(5);
        assertThat(((Number) d.get("inTransitQty")).intValue()).isZero();
        assertThat(qty(s)).isEqualTo(50);
        assertThat(qty(b)).isEqualTo(95);
        assertThat(net(no)).isZero();
        code(() -> transfers.receive(no, 1, key(), null), ErrorCode.SUPPLY_STATE_CONFLICT);
        assertChecks();
    }

    @Test
    @DisplayName("창고 이동: 도착 정정은 보낸 수까지만, 기준을 넘는 분실은 승인이 있어야, 취소는 받은 줄이 없을 때 정정 한 줄로, 선반 재고를 켠 창고는 막음")
    void transferCorrection() {
        long s = stock(started("LABEL", null), 100);
        String no = no(send(s, 40, 100));
        long l = line(as(22, () -> transfers.receive(no, 30, key(), null)).transfer());
        code(() -> transfers.correct(no, l, 41, "다시 셈"), ErrorCode.SUPPLY_STATE_CONFLICT);
        long again = line(as(22, () -> transfers.correct(no, l, 20, "다시 셈")));
        code(() -> transfers.correct(no, l, 25, "또"), ErrorCode.SUPPLY_STATE_CONFLICT);
        assertThat(net(no)).isEqualTo(-20);
        as(22, () -> transfers.correct(no, again, 25, "한 번 더"));
        code(() -> transfers.settleLoss(no, 15, "못 찾음", null, key()), ErrorCode.STOCK_APPROVAL_REQUIRED);
        as(21, () -> transfers.settleLoss(no, 15, "못 찾음", 22L, key()));
        assertThat(net(no)).isZero();

        String c = no(send(s, 10, 60));
        assertThat(as(21, () -> transfers.cancel(c, "잘못 보냄"))).containsEntry("statusCd", "CANCELED");
        assertThat(qty(s)).isEqualTo(60);
        code(() -> transfers.receive(c, 1, key(), null), ErrorCode.SUPPLY_STATE_CONFLICT);
        code(() -> transfers.cancel(c, "또"), ErrorCode.SUPPLY_STATE_CONFLICT);

        // 도착을 잘못 적어 0으로 고친 이동은 취소할 수 있다
        String undo = no(send(s, 7, qty(s)));
        as(22, () -> transfers.receive(undo, 7, key(), null));
        code(() -> transfers.cancel(undo, "취소"), ErrorCode.SUPPLY_STATE_CONFLICT);
        long in = jdbc.queryForObject("SELECT SUPPLY_LEDGER_ID FROM INV_SUPPLY_LEDGER WHERE STOCK_TRANSFER_NO = ? AND SUPPLY_LEDGER_REASON_CD = 'TRANSFER_IN'", Long.class, undo);
        as(22, () -> transfers.correct(undo, in, 0, "다른 이동을 잘못 적음"));
        int had = qty(s);
        assertThat(as(21, () -> transfers.cancel(undo, "보내지 않았음"))).containsEntry("statusCd", "CANCELED");
        assertThat(qty(s)).isEqualTo(had + 7);
        assertChecks();
        String late = no(send(s, 5, 60));
        assertThat(rules.sample("SUPPLY_TRANSFER_OVERDUE", 100)).doesNotContain("SUPPLY_TRANSFER:" + late);
        jdbc.update("UPDATE INV_SUPPLY_LEDGER SET BUSINESS_DT = DATE_SUB(BUSINESS_DT, INTERVAL 3 DAY), CREATED_AT = DATE_SUB(CREATED_AT, INTERVAL 3 DAY) WHERE STOCK_TRANSFER_NO = ?", late);
        assertThat(rules.sample("SUPPLY_TRANSFER_OVERDUE", 100)).contains("SUPPLY_TRANSFER:" + late).doesNotContain("SUPPLY_TRANSFER:" + no, "SUPPLY_TRANSFER:" + c);
        try {
            jdbc.update("UPDATE SCM_WAREHOUSE SET LOCATION_STOCK_STARTED_AT = NOW(6) WHERE WAREHOUSE_ID = ?", BSN);
            code(() -> transfers.receive(late, 5, key(), null), ErrorCode.SUPPLY_STATE_CONFLICT);
        } finally {
            jdbc.update("UPDATE SCM_WAREHOUSE SET LOCATION_STOCK_STARTED_AT = NULL WHERE WAREHOUSE_ID = ?", BSN);
        }
        as(22, () -> transfers.receive(late, 5, key(), null));
        assertChecks();
    }

    @Test
    @DisplayName("창고 이동 동시성: 남은 40을 두 사람이 30씩 받으면 하나만, 취소와 받음은 하나만, 양방향 이동 여러 건은 교착 없이 모두 끝나고 합계 그대로")
    void concurrentTransfer() throws Exception {
        long s = stock(started("CUSHIONING", null), 200);
        var t = send(s, 40, 200);
        String no = no(t);
        long b = ((Number) t.get("toSupplyStockId")).longValue();
        assertThat(all(() -> transfers.receive(no, 30, key(), null), () -> transfers.receive(no, 30, key(), null))).containsExactlyInAnyOrder("OK", "SUPPLY_STATE_CONFLICT");
        assertThat(qty(b)).isEqualTo(30);
        String same = key();
        assertThat(all(() -> transfers.receive(no, 10, same, null), () -> transfers.receive(no, 10, same, null))).containsExactly("OK", "OK");
        assertThat(qty(b)).isEqualTo(40);

        String c = no(send(s, 10, 160));
        assertThat(all(() -> transfers.cancel(c, "취소"), () -> transfers.receive(c, 10, key(), null))).containsExactlyInAnyOrder("OK", "SUPPLY_STATE_CONFLICT");
        assertThat(qty(s) + qty(b)).isEqualTo(200);

        for (int i = 0; i < 10; i++) {
            int a = qty(s), z = qty(b);
            String back = no(as(21, () -> transfers.send(new SupplyTransferService.Send(b, ICH, 1, z, null))));
            assertThat(all(() -> transfers.receive(back, 1, key(), null), () -> transfers.send(new SupplyTransferService.Send(s, BSN, 1, a, null)))).as("서로 반대 방향 " + i)
                    .allMatch(x -> x.equals("OK") || x.equals("SUPPLY_STATE_CONFLICT")).contains("OK");
        }
        assertChecks();
    }

    // ---------------------------------------------------------------- 23번 독립 시험 (합치지 않는 가지)

    // ---------------------------------------------------------------- 23번 독립 시험: 구매 입고

    private java.util.Map<String, Object> planRow(long id) { return jdbc.queryForMap("SELECT * FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", id); }

    private static int n(Object v) { return v == null ? 0 : ((Number) v).intValue(); }

    private long lastReceipt(long planId) {
        return jdbc.queryForObject("SELECT MAX(RECEIPT_ID) FROM SCM_RECEIPT_LINE WHERE INBOUND_PLAN_ID = ?", Long.class, planId);
    }

    @Test
    @DisplayName("[23] 구매 입고를 아무 차례로나: 나눠 받기, 앞뒤 입고의 정정, 예정 늘리기, 닫기. 따로 센 받은 수량, 상태, 못 받은 수량, 현재고, 도착 일시가 늘 같다")
    void purchaseAnyOrder() {
        LocalDate day = LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).plusDays(3);
        java.util.List<String> dates = new java.util.ArrayList<>();
        for (int seed = 0; seed < 25; seed++) {
            java.util.Random r = new java.util.Random(seed);
            long s = stock(started("LABEL", null), 10);
            int planned = 20 + r.nextInt(60), stock = 10;
            long id = ((Number) as(21, () -> purchases.plan(s, new SupplyPurchaseService.Plan(planned, day))).get("inboundPlanId")).longValue();
            int want = planned;
            String state = "PLANNED";
            java.util.TreeMap<Long, Integer> live = new java.util.TreeMap<>();
            java.util.Map<Long, java.time.LocalDateTime> arrived = new java.util.HashMap<>();
            StringBuilder did = new StringBuilder("차례 " + seed);
            for (int step = 0; step < 22; step++) {
                int got = live.values().stream().mapToInt(x -> x).sum(), q = 1 + r.nextInt(25), pick = r.nextInt(10);
                boolean open = java.util.Set.of("PLANNED", "PARTIALLY_RECEIVED").contains(state);
                if (pick < 4) {
                    java.time.LocalDateTime at = java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).minusHours(1 + r.nextInt(200));
                    String a = tell(21, () -> purchases.receive(id, new SupplyPurchaseService.Receipt(got, q, at, null)));
                    boolean ok = open && got + q <= want;
                    assertThat(a.equals("OK")).as(did + " 받기 " + q + " " + a).isEqualTo(ok);
                    if (ok) { long k = lastReceipt(id); live.put(k, q); arrived.put(k, at); stock += q; state = got + q == want ? "COMPLETED" : "PARTIALLY_RECEIVED"; did.append(" +" + q); }
                } else if (pick < 7 && !live.isEmpty()) {
                    long k = new java.util.ArrayList<>(live.keySet()).get(r.nextInt(live.size()));
                    int old = live.get(k), to = r.nextInt(old + 8), total = got - old + to;
                    boolean closedShort = state.equals("SHORT");
                    String a = tell(21, () -> purchases.correct(id, k, to, "[23] 다시 셈"));
                    boolean ok = to != old && total <= want && stock - old + to >= 0 && !(closedShort && total == 0);
                    assertThat(a.equals("OK")).as(did + " 정정 " + old + "→" + to + " " + a).isEqualTo(ok);
                    if (ok) {
                        live.remove(k);
                        if (to > 0) { long fixed = lastReceipt(id); live.put(fixed, to); arrived.put(fixed, arrived.get(k)); }
                        stock += to - old;
                        state = total == want ? "COMPLETED" : closedShort ? "SHORT" : total == 0 ? "PLANNED" : "PARTIALLY_RECEIVED";
                        did.append(" " + old + "→" + to);
                        String again = tell(21, () -> purchases.correct(id, k, to + 1, "[23] 이미 고친 입고"));
                        assertThat(again).as(did + " 고친 입고를 또 고침").isEqualTo("SUPPLY_STATE_CONFLICT");
                    }
                } else if (pick == 7) {
                    long ver = version(id);
                    int to = want + r.nextInt(20) - 6;
                    String a = tell(21, () -> purchases.change(id, new SupplyPurchaseService.Change(ver, to, day, null)));
                    boolean ok = open && to > got && to >= 1;
                    assertThat(a.equals("OK")).as(did + " 예정 " + to + " " + a).isEqualTo(ok);
                    if (ok) { want = to; did.append(" 예정" + to); }
                } else if (pick == 8 && step > 8) {
                    long ver = version(id);
                    String a = tell(21, () -> purchases.stop(id, ver, "[23] 더 안 받음"));
                    assertThat(a.equals("OK")).as(did + " 닫기 " + a).isEqualTo(open);
                    if (open) { state = got == 0 ? "CANCELED" : "SHORT"; did.append(" 닫음"); }
                } else if (pick == 9 && stock > 0) {
                    int seen = stock, use = 1 + r.nextInt(Math.min(stock, 10));
                    if (tell(21, () -> stocks.count(s, new SupplyStockService.Count(seen, seen - use, "LOSS", "[23] 씀", null))).equals("OK")) { stock -= use; did.append(" −" + use); }
                }
                int now = live.values().stream().mapToInt(x -> x).sum();
                var p = planRow(id);
                assertThat(qty(s)).as(did + " 현재고").isEqualTo(stock);
                assertThat(n(p.get("RECEIVED_QTY"))).as(did + " 받은 수량").isEqualTo(now);
                assertThat(n(p.get("PLANNED_QTY"))).as(did + " 예정").isEqualTo(want);
                assertThat(p.get("INBOUND_PLAN_STATUS_CD")).as(did + " 상태").isEqualTo(state.equals("SHORT") ? "COMPLETED" : state);
                boolean closed = java.util.Set.of("COMPLETED", "SHORT", "CANCELED").contains(state);
                assertThat(p.get("CLOSED_AT") != null).as(did + " 닫힌 때").isEqualTo(closed);
                assertThat(p.get("UNRECEIVED_CANCELED_QTY")).as(did + " 못 받은 수량").isEqualTo(closed ? want - now : null);
                java.time.LocalDateTime first = live.keySet().stream().map(arrived::get).min(java.util.Comparator.naturalOrder()).orElse(null), last = live.keySet().stream().map(arrived::get).max(java.util.Comparator.naturalOrder()).orElse(null);
                if (!java.util.Objects.equals(at(p.get("FIRST_RECEIVED_AT")), first) || !java.util.Objects.equals(at(p.get("LAST_RECEIVED_AT")), last))
                    dates.add(did + ": 처음 " + p.get("FIRST_RECEIVED_AT") + " 기대 " + first + ", 마지막 " + p.get("LAST_RECEIVED_AT") + " 기대 " + last);
            }
            if (seed < 5) System.out.println("[23] 구매 " + did + " = " + state + " " + planRow(id).get("RECEIVED_QTY") + "/" + want + ", 현재고 " + stock);
        }
        assertChecks();
        System.out.println("[23] 구매 도착 일시가 남은 입고와 다름 " + dates.size() + "번. 처음: " + (dates.isEmpty() ? "없음" : dates.getFirst()));
        assertThat(dates).as("도착 일시 = 남아 있는 입고의 처음과 마지막").isEmpty();
    }

    private static java.time.LocalDateTime at(Object v) { return v == null ? null : v instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (java.time.LocalDateTime) v; }

    @Test
    @DisplayName("[23] 구매 입고가 겹칠 때: 남은 수량을 둘이, 같은 입고를 둘이 정정, 받기와 정정, 받기와 닫기, 받기와 예정 줄이기. 하나씩 차례로 한 것과 같고 교착이 없다")
    void purchaseTogether() throws Exception {
        LocalDate day = LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).plusDays(3);
        java.util.Map<String, Integer> seen = new java.util.TreeMap<>();
        for (int i = 0; i < 30; i++) {
            int kind = i % 5;
            long s = stock(started("LABEL", null), 5);
            long id = ((Number) as(21, () -> purchases.plan(s, new SupplyPurchaseService.Plan(100, day))).get("inboundPlanId")).longValue();
            get(id, 0, 60);
            long first = lastReceipt(id), ver = version(id);
            Callable<?> take40 = () -> purchases.receive(id, new SupplyPurchaseService.Receipt(60, 40, null, null));
            Callable<?> other = switch (kind) {
                case 0 -> take40;
                case 1 -> () -> purchases.correct(id, first, 50, "[23] 둘째");
                case 2 -> () -> purchases.correct(id, first, 50, "[23] 정정");
                case 3 -> () -> purchases.stop(id, ver, "[23] 닫기");
                default -> () -> purchases.change(id, new SupplyPurchaseService.Change(ver, 70, day, null));
            };
            List<String> r = all(kind == 1 ? () -> purchases.correct(id, first, 55, "[23] 첫째") : take40, other);
            var p = planRow(id);
            int got = n(p.get("RECEIVED_QTY"));
            String name = List.of("받기·받기", "정정·정정", "받기·정정", "받기·닫기", "받기·줄이기").get(kind) + " " + r + " → " + got + "/" + p.get("PLANNED_QTY") + " " + p.get("INBOUND_PLAN_STATUS_CD");
            seen.merge(name, 1, Integer::sum);
            assertThat(r).as(name).contains("OK").allMatch(x -> java.util.Set.of("OK", "SUPPLY_STATE_CONFLICT", "ROW_VERSION_CONFLICT", "SUPPLY_INPUT_INVALID").contains(x));
            boolean a = r.get(0).equals("OK"), b = r.get(1).equals("OK");
            int expect = switch (kind) { case 0 -> 100; case 1 -> a ? 55 : 50; case 2 -> a && b ? 90 : a ? 100 : 50; case 3, 4 -> a ? 100 : 60; default -> -1; };
            if (kind == 0 || kind == 1 || kind == 3 || kind == 4) assertThat(a && b).as(name + " 하나만").isFalse();
            assertThat(got).as(name).isEqualTo(expect);
            assertThat(qty(s)).as(name + " 현재고").isEqualTo(5 + got);
        }
        seen.forEach((k, v) -> System.out.println("[23] 구매 겹침 " + k + " × " + v));
        assertChecks();
    }

    @Test
    @DisplayName("[23] 선반 재고를 켠 뒤에는 앞서 받은 구매 입고의 정정도 막는다: 받기와 이동처럼 선반을 함께 고치지 못하기 때문이다")
    void purchaseCorrectionOnShelfWarehouse() {
        LocalDate day = LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).plusDays(3);
        long s = stock(started("LABEL", null), 5);
        long id = ((Number) as(21, () -> purchases.plan(s, new SupplyPurchaseService.Plan(50, day))).get("inboundPlanId")).longValue();
        get(id, 0, 30);
        long first = lastReceipt(id);
        jdbc.update("UPDATE SCM_WAREHOUSE SET LOCATION_STOCK_STARTED_AT = NOW(6)");
        assertThat(tell(21, () -> purchases.receive(id, new SupplyPurchaseService.Receipt(30, 5, null, null)))).isEqualTo("SUPPLY_STATE_CONFLICT");
        String a = tell(21, () -> purchases.correct(id, first, 20, "[23] 선반 켠 뒤"));
        System.out.println("[23] 구매 선반을 켠 뒤의 정정: " + a + ", 현재고 " + qty(s));
        assertThat(a).isEqualTo("SUPPLY_STATE_CONFLICT");
        assertThat(qty(s)).isEqualTo(35);
    }

    private String tell(long who, Callable<?> c) {
        try { as(who, c); return "OK"; }
        catch (BusinessException e) { return e.code().name(); }
        catch (RuntimeException e) { return "!! " + e.getClass().getSimpleName() + " " + String.valueOf(e.getMessage()).replaceAll("(?s).*(Check constraint '[^']+'|Duplicate entry[^;]+|Deadlock[^;]+).*", "$1"); }
    }

    private int one(String sql, Object... a) { return jdbc.queryForObject(sql, Integer.class, a); }

    @org.junit.jupiter.params.ParameterizedTest(name = "[23] 운영자재 이동 무작위 {0}")
    @org.junit.jupiter.params.provider.ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12})
    @SuppressWarnings("unchecked")
    void transferWalk(int seed) {
        java.util.Random r = new java.util.Random(seed * 104_729L);
        byte[] pdf = "%PDF-1.4 test".getBytes();
        long item = started("TAPE", null), s = stock(item, 100), b = stock(item, 30, BSN);
        int here = 100, there = 30;                                      // 내 장부
        java.util.Map<String, int[]> open = new java.util.LinkedHashMap<>();   // 번호 → 보낸 수, 받은 수, 분실, 방향, 취소
        java.util.Map<String, Integer> did = new java.util.TreeMap<>();
        for (int step = 0; step < 60; step++) {
            List<String> nos = List.copyOf(open.keySet());
            int d = r.nextInt(100), n = 1 + r.nextInt(40);
            int[] t = nos.isEmpty() ? null : open.get(nos.get(r.nextInt(nos.size())));
            String no = null;
            for (var e : open.entrySet()) if (e.getValue() == t) no = e.getKey();
            final String tn = no;
            String what, got;
            if (d < 30 || t == null) {
                boolean out = r.nextInt(3) > 0;
                long from = out ? s : b;
                int seen = r.nextInt(8) == 0 ? -1 : qty(from), have = out ? here : there;
                String[] made = new String[1];
                what = "보냄";
                got = tell(21, () -> made[0] = no(transfers.send(new SupplyTransferService.Send(from, out ? BSN : ICH, n, seen, null))));
                assertThat(got.equals("OK")).as("보내기 " + n + "/" + have + " 본 수 " + seen).isEqualTo(seen == have && n <= have);
                if (got.equals("OK")) { open.put(made[0], new int[]{n, 0, 0, out ? 1 : 0, 0}); if (out) here -= n; else there -= n; }
            } else if (d < 60) {
                what = "받음";
                String k = key();
                got = tell(22, () -> transfers.receive(tn, n, k, null));
                boolean ok = t[4] == 0 && t[1] + t[2] + n <= t[0];
                assertThat(got.equals("OK")).as("받기").isEqualTo(ok);
                if (ok) { t[1] += n; if (t[3] == 1) there += n; else here += n; assertThat(tell(22, () -> transfers.receive(tn, n, k, null))).as("같은 키").isEqualTo("OK"); }
            } else if (d < 74) {
                what = "도착 정정";
                var lines = ((List<java.util.Map<String, Object>>) transfers.detail(tn).get("lines")).stream().filter(x -> "Y".equals(x.get("correctableYn"))).toList();
                if (lines.isEmpty()) continue;
                var l = lines.get(r.nextInt(lines.size()));
                long lid = ((Number) l.get("supplyLedgerId")).longValue();
                int old = one("SELECT NORMAL_DELTA_QTY FROM INV_SUPPLY_LEDGER WHERE SUPPLY_LEDGER_ID = ?", lid), right = r.nextInt(3) == 0 ? 0 : n, diff = right - old, have = t[3] == 1 ? there : here;
                got = tell(22, () -> transfers.correct(tn, lid, right, "다시 셈"));
                boolean ok = t[4] == 0 && diff != 0 && t[1] + t[2] + diff <= t[0] && have + diff >= 0;
                assertThat(got.equals("OK")).as("정정 " + old + "→" + right).isEqualTo(ok);
                if (ok) { t[1] += diff; if (t[3] == 1) there += diff; else here += diff; }
            } else if (d < 82) {
                what = "분실";
                int left = t[4] == 1 ? 0 : t[0] - t[1] - t[2];
                got = tell(21, () -> transfers.settleLoss(tn, Math.max(left, 1), "못 찾음", 22L, key()));
                assertThat(got.equals("OK")).as("분실").isEqualTo(left > 0);
                if (got.equals("OK")) t[2] += left;
            } else if (d < 90) {
                what = "취소";
                boolean any = t[1] + t[2] > 0;   // 받은 합이 0이면 취소할 수 있다
                got = tell(21, () -> transfers.cancel(tn, "취소"));
                assertThat(got.equals("OK")).as("취소").isEqualTo(!any && t[4] == 0);
                if (got.equals("OK")) { t[4] = 1; if (t[3] == 1) here += t[0]; else there += t[0]; }
            } else {
                what = "폐기";
                boolean at = r.nextBoolean();
                long who = r.nextInt(3) == 0 ? 21 : 1;
                int have = at ? here : there;
                got = tell(who, () -> disposals.dispose(at ? s : b, new SupplyDisposalService.Disposal(have, n, "젖음", 21L), pdf));
                assertThat(got.equals("OK")).as("폐기").isEqualTo(who == 1 && n <= have);
                if (got.equals("OK")) { if (at) here -= n; else there -= n; }
            }
            did.merge(what + (got.equals("OK") ? "" : " 거절"), 1, Integer::sum);
            assertThat(got).doesNotStartWith("!!");
            assertThat(qty(s)).as("이천 " + what).isEqualTo(here);
            assertThat(qty(b)).as("부산 " + what).isEqualTo(there);
            if (tn != null) {
                var v = transfers.detail(tn);
                assertThat(((Number) v.get("inTransitQty")).intValue()).as("이동 중 " + v).isEqualTo(t[4] == 1 ? 0 : t[0] - t[1] - t[2]);
                assertThat(((Number) v.get("lostQty")).intValue()).as("분실 " + v).isEqualTo(t[2]);
                assertThat(net(tn)).isEqualTo(t[4] == 1 ? 0 : -(t[0] - t[1] - t[2]));
            }
        }
        for (long x : new long[]{s, b}) assertThat(one("SELECT CAST(SUM(NORMAL_DELTA_QTY) AS SIGNED) FROM INV_SUPPLY_LEDGER WHERE SUPPLY_STOCK_ID = ?", x)).as("원장 합").isEqualTo(qty(x));
        assertThat(one("SELECT COUNT(*) FROM SCM_DISPOSAL_WORK w WHERE w.DISPOSAL_WORK_ID > ? AND (SELECT COUNT(*) FROM INV_SUPPLY_LEDGER l WHERE l.DISPOSAL_WORK_ID = w.DISPOSAL_WORK_ID) <> 1", maxWork)).as("원장 없는 폐기").isZero();
        System.out.println("[23] 운영자재 seed " + seed + " " + here + "/" + there + " " + did);
        assertChecks();
    }

    @Test
    @DisplayName("[23] 여섯 사람이 두 창고에서 보내기, 받기, 취소, 분실, 실사, 폐기, 정정을 함께 해도 합계가 맞고 우리 오류만 난다. 받는 창고에 처음 놓는 품목도 같다")
    void transferStorm() throws Exception {
        byte[] pdf = "%PDF-1.4 test".getBytes();
        java.util.Map<String, Integer> seen = new java.util.concurrent.ConcurrentSkipListMap<>();
        for (int round = 0; round < 5; round++) {
            long item = started("LABEL", null), s = stock(item, 500);
            List<String> nos = new java.util.concurrent.CopyOnWriteArrayList<>();
            CountDownLatch go = new CountDownLatch(1);
            final int base = round * 100;
            try (ExecutorService ex = Executors.newFixedThreadPool(6)) {
                List<Future<?>> f = new java.util.ArrayList<>();
                for (int i = 0; i < 6; i++) {
                    final int me = i;
                    f.add(ex.submit(() -> {
                        go.await();
                        java.util.Random r = new java.util.Random(base + me);
                        for (int k = 0; k < 25; k++) {
                            Long bb = mapper.findStockId(BSN, item);
                            boolean out = bb == null || r.nextInt(3) > 0;
                            long from = out ? s : bb;
                            int n = 1 + r.nextInt(5), d = r.nextInt(100);
                            String no = nos.isEmpty() ? null : nos.get(r.nextInt(nos.size())), what, got;
                            if (d < 40 || no == null) { what = "보냄"; got = tell(21, () -> nos.add(no(transfers.send(new SupplyTransferService.Send(from, out ? BSN : ICH, n, qty(from), null))))); }
                            else if (d < 70) { what = "받음"; got = tell(22, () -> transfers.receive(no, n, key(), null)); }
                            else if (d < 78) { what = "취소"; got = tell(21, () -> transfers.cancel(no, "취소")); }
                            else if (d < 84) { what = "분실"; got = tell(21, () -> transfers.settleLoss(no, ((Number) transfers.detail(no).get("inTransitQty")).intValue(), "못 찾음", null, key())); }
                            else if (d < 90) { what = "정정"; got = tell(22, () -> transfers.correct(no, line(transfers.detail(no)), n, "다시")); if (got.startsWith("!! NoSuchElement")) got = "줄 없음"; }
                            else if (d < 95) { what = "실사"; got = tell(21, () -> { int q = qty(from); return stocks.count(from, new SupplyStockService.Count(q, q + 1, "FOUND", "더 있음", null)); }); }
                            else { what = "폐기"; got = tell(1, () -> disposals.dispose(from, new SupplyDisposalService.Disposal(qty(from), 1, "젖음", 21L), pdf)); }
                            seen.merge(what + " " + got, 1, Integer::sum);
                        }
                        return null;
                    }));
                }
                go.countDown();
                for (Future<?> x : f) x.get(120, java.util.concurrent.TimeUnit.SECONDS);
            }
            long b = mapper.findStockId(BSN, item);
            for (long x : new long[]{s, b}) assertThat(one("SELECT CAST(SUM(NORMAL_DELTA_QTY) AS SIGNED) FROM INV_SUPPLY_LEDGER WHERE SUPPLY_STOCK_ID = ?", x)).isEqualTo(qty(x));
            int transit = 0;
            for (String no : nos) {
                int in = ((Number) transfers.detail(no).get("inTransitQty")).intValue();
                assertThat(in).isNotNegative();
                transit += in;
            }
            int other = one("SELECT CAST(COALESCE(SUM(NORMAL_DELTA_QTY), 0) AS SIGNED) FROM INV_SUPPLY_LEDGER WHERE SUPPLY_STOCK_ID IN (?, ?) AND SUPPLY_LEDGER_REASON_CD NOT IN ('TRANSFER_OUT', 'TRANSFER_IN')", s, b);
            assertThat(qty(s) + qty(b) + transit).as("두 창고 + 이동 중 = 기초 + 실사 − 분실 − 폐기").isEqualTo(other);
        }
        System.out.println("[23] 운영자재 겹침 " + seen);
        assertThat(seen.keySet()).noneMatch(k -> k.contains("!!"));
        assertChecks();
    }

    @Test
    @DisplayName("[23] 매일 확인: 틀린 수량을 직접 넣으면 규칙이 찾는다")
    void checksCatch() {
        long s = stock(started("TAPE", null), 100), other = stock(started("LABEL", null), 50, BSN);
        var t = send(s, 20, 100);
        String no = no(t);
        long b = ((Number) t.get("toSupplyStockId")).longValue();
        as(22, () -> transfers.receive(no, 15, key(), null));
        assertChecks();
        java.util.Map<String, Boolean> r = new java.util.LinkedHashMap<>();
        r.put("현재고 +1", caught("SUPPLY_LEDGER_SUM", "UPDATE INV_SUPPLY_STOCK SET NORMAL_QTY = NORMAL_QTY + 1 WHERE SUPPLY_STOCK_ID = " + b, "UPDATE INV_SUPPLY_STOCK SET NORMAL_QTY = NORMAL_QTY - 1 WHERE SUPPLY_STOCK_ID = " + b));
        String in = "UPDATE INV_SUPPLY_LEDGER SET %s WHERE STOCK_TRANSFER_NO = '" + no + "' AND SUPPLY_LEDGER_REASON_CD = 'TRANSFER_IN'";
        r.put("보낸 20보다 많은 21을 받음", caught("SUPPLY_TRANSFER_QTY", in.formatted("NORMAL_DELTA_QTY = 21"), in.formatted("NORMAL_DELTA_QTY = 15")));
        r.put("받은 창고가 다른 품목", caught("SUPPLY_TRANSFER_PAIR", in.formatted("SUPPLY_STOCK_ID = " + other), in.formatted("SUPPLY_STOCK_ID = " + b)));
        as(1, () -> disposals.dispose(other, new SupplyDisposalService.Disposal(50, 5, "젖음", 21L), "%PDF-1.4 test".getBytes()));
        long w = max("DISPOSAL_WORK_ID", "SCM_DISPOSAL_WORK"), dl = jdbc.queryForObject("SELECT SUPPLY_LEDGER_ID FROM INV_SUPPLY_LEDGER WHERE DISPOSAL_WORK_ID = ?", Long.class, w);
        var row = jdbc.queryForMap("SELECT * FROM INV_SUPPLY_LEDGER WHERE SUPPLY_LEDGER_ID = ?", dl);
        long none = rules.count("SUPPLY_DISPOSAL_LEDGER");
        jdbc.update("DELETE FROM INV_SUPPLY_LEDGER WHERE SUPPLY_LEDGER_ID = ?", dl);
        r.put("원장 없는 폐기", rules.count("SUPPLY_DISPOSAL_LEDGER") > none);
        jdbc.update("INSERT INTO INV_SUPPLY_LEDGER (" + String.join(", ", row.keySet()) + ") VALUES (" + String.join(", ", java.util.Collections.nCopies(row.size(), "?")) + ")", row.values().toArray());
        r.put("없는 이동 번호로 받음", caught(null, in.formatted("STOCK_TRANSFER_NO = 'TF260101-9999'"), "UPDATE INV_SUPPLY_LEDGER SET STOCK_TRANSFER_NO = '" + no + "' WHERE STOCK_TRANSFER_NO = 'TF260101-9999'"));
        System.out.println("[23] 운영자재 매일 확인 " + r);
        assertThat(r).allSatisfy((k, v) -> assertThat(v).as(k).isTrue());
        assertChecks();
    }

    /** rule이 null이면 이동의 세 규칙 가운데 하나라도 찾으면 된다 */
    private boolean caught(String rule, String bad, String back) {
        List<String> rs = rule != null ? List.of(rule) : List.of("SUPPLY_TRANSFER_QTY", "SUPPLY_TRANSFER_PAIR", "SUPPLY_LEDGER_SUM");
        long before = rs.stream().mapToLong(rules::count).sum();
        jdbc.update(bad);
        try { return rs.stream().mapToLong(rules::count).sum() > before; } finally { jdbc.update(back); }
    }

    private java.util.Map<String, Object> send(long s, int qty, int seen) { return as(21, () -> transfers.send(new SupplyTransferService.Send(s, BSN, qty, seen, "보냄"))); }

    private static String no(java.util.Map<String, Object> t) { return (String) t.get("stockTransferNo"); }

    private static String key() { return java.util.UUID.randomUUID().toString(); }

    /** 고칠 수 있는 마지막 도착 줄 */
    @SuppressWarnings("unchecked")
    private static long line(java.util.Map<String, Object> t) {
        return ((List<java.util.Map<String, Object>>) t.get("lines")).stream().filter(x -> "Y".equals(x.get("correctableYn"))).mapToLong(x -> ((Number) x.get("supplyLedgerId")).longValue()).max().orElseThrow();
    }

    /** 모든 창고의 이동 순증감 합 = −이동 중 수량 (월말 기록이 이 합을 쓴다) */
    private int net(String no) {
        return jdbc.queryForObject("SELECT CAST(SUM(NORMAL_DELTA_QTY) AS SIGNED) FROM INV_SUPPLY_LEDGER WHERE STOCK_TRANSFER_NO = ? AND SUPPLY_LEDGER_REASON_CD IN ('TRANSFER_OUT', 'TRANSFER_IN')", Integer.class, no);
    }

    private List<String> all(Callable<?> x, Callable<?> y) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService ex = Executors.newFixedThreadPool(2)) {
            List<Future<String>> f = List.<Callable<?>>of(x, y).stream().map(c -> ex.submit(() -> {
                go.await();
                try { as(21, c); return "OK"; } catch (BusinessException e) { return e.code().name(); }
            })).toList();
            go.countDown();
            return List.of(f.get(0).get(), f.get(1).get());
        }
    }

    private void assertChecks() {
        for (String r : List.of("SUPPLY_LEDGER_SUM", "SUPPLY_USE_TYPE", "SUPPLY_REVERSAL", "SUPPLY_TRANSFER_QTY", "SUPPLY_TRANSFER_PAIR", "SUPPLY_DISPOSAL_LEDGER", "SUPPLY_PURCHASE_QTY"))
            assertThat(rules.sample(r, 10)).as("매일 검증 " + r).noneMatch(k -> k.startsWith("SUPPLY_TRANSFER:") || k.startsWith("INV_SUPPLY_STOCK:") && Long.parseLong(k.split(":")[1]) > maxStock || k.startsWith("INV_SUPPLY_LEDGER:") && Long.parseLong(k.split(":")[1]) > maxLedger);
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
