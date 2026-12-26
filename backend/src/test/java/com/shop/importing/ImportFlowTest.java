package com.shop.importing;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.importing.service.CargoOutcomeHandler;
import com.shop.importing.service.CargoQueryService;
import com.shop.importing.service.CargoShipmentService;
import com.shop.importing.service.CargoShipmentService.CustomsForm;
import com.shop.importing.service.CargoShipmentService.CustomsItem;
import com.shop.importing.service.CargoShipmentService.Item;
import com.shop.importing.service.CargoShipmentService.QtyFix;
import com.shop.importing.service.ExchangeRateService;
import com.shop.importing.service.LandedCostChargeService;
import com.shop.sourcing.mapper.SourcingCheckMapper;
import com.shop.sourcing.service.ProductionPlanGate;
import com.shop.sourcing.service.PurchaseOrderChangeService;
import com.shop.sourcing.service.PurchaseOrderChangeService.ChangeForm;
import com.shop.sourcing.service.PurchaseOrderChangeService.LineChange;
import com.shop.sourcing.service.PurchaseOrderService;
import com.shop.sourcing.service.PurchaseOrderService.LineForm;
import com.shop.sourcing.service.PurchaseOrderService.OrderForm;
import com.shop.sourcing.service.PurchaseOrderService.TermsForm;
import com.shop.sourcing.service.SourcingDailyCheckService;
import com.shop.sourcing.service.SupplierService;
import com.shop.sourcing.service.SupplierService.NewVendor;
import com.shop.sourcing.service.SupplierService.Terms;
import com.shop.warehouse.service.ReceiptOutcomeHandler;
import com.shop.warehouse.service.ReceiptService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 외화 발주 → 선적 → 통관 → 부대비 → 입고 (WC-409 A, WC-413 A, WC-414 A, WC-240 A). 시각 2026-12-06 12:00 고정 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({com.shop.fixtures.DomainEvidenceConfiguration.class, TestcontainersConfiguration.class, ImportFlowTest.Config.class})
class ImportFlowTest {

    static final long WRITER = 21, APPROVER = 22, ICH = 1, M = 1, L = 2;
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    // 근거: C34-041·C34-049 — 정상 증빙은 공용 정제 고정점 자료로 올리고 재조회 바이트를 비교한다.
    static final byte[] PDF = com.shop.fixtures.DomainEvidenceConfiguration.document();

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(kst).toInstant(), kst);
        }

        @Bean
        @org.springframework.context.annotation.Primary   // 매입·생산 쪽 구현(28번)과 함께 떠도 이 시험은 이것을 듣는다
        Heard heard() { return new Heard(); }
    }

    /** 매입 쪽과 생산 계획이 받을 것을 적어 두는 시험용 구현 */
    static class Heard implements CargoOutcomeHandler, ReceiptOutcomeHandler, ProductionPlanGate {
        final List<String> calls = Collections.synchronizedList(new ArrayList<>());
        RuntimeException fail;
        boolean planApproved = true;

        @Override
        public void departed(List<CargoOutcomeHandler.Line> lines, LocalDateTime departedAt, LocalDateTime now) {
            for (var l : lines) calls.add("출항 " + l.shippedQty() + " x " + l.unitPriceAmt().stripTrailingZeros().toPlainString() + " " + l.currencyCd() + " " + l.incotermsCd());
            if (fail != null) throw fail;
        }

        @Override
        public void corrected(List<CargoOutcomeHandler.Line> lines, LocalDateTime departedAt, String reason, LocalDateTime now) { calls.add("선적 정정 " + lines.size() + "줄"); }

        @Override
        public void cleared(long cargoShipmentId, LocalDateTime now) { calls.add("통관"); }

        @Override
        public void chargesChanged(Long cargoShipmentId, Long purchaseOrderId, LocalDateTime now) { calls.add("부대비 " + (cargoShipmentId != null ? "선적" : "발주")); }

        @Override
        public void received(List<ReceiptOutcomeHandler.Line> lines, LocalDateTime arrivedAt, LocalDateTime now) { for (var l : lines) calls.add("입고 " + l.receivedQty() + " " + l.currencyCd() + " " + l.incotermsCd()); }

        @Override
        public void corrected(long reversed, ReceiptOutcomeHandler.Line line, String reason, LocalDateTime arrivedAt, LocalDateTime now) {}

        @Override
        public void inspectionChanged(long rootReceiptId, Map<Long, Integer> remaining, LocalDateTime now) {}

        @Override
        public void requireApproved(long productionPlanId, long styleId) { if (!planApproved) throw new BusinessException(ErrorCode.PURCHASE_ORDER_STATE_CONFLICT, "승인되지 않은 계획"); }

        @Override
        public void ordered(long productionPlanId) { calls.add("계획 발주됨"); }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired Heard heard;
    @Autowired ExchangeRateService rates;
    @Autowired SupplierService suppliers;
    @Autowired PurchaseOrderService orders;
    @Autowired PurchaseOrderChangeService changes;
    @Autowired CargoShipmentService cargo;
    @Autowired CargoQueryService queries;
    @Autowired LandedCostChargeService charges;
    @Autowired ReceiptService receipts;
    @Autowired SourcingCheckMapper checks;

    long maxVendor, maxOrder, maxInbound, maxLedger, maxReceipt, maxHist, maxLog, maxRate, maxPlan, maxCargo;
    List<Map<String, Object>> savedStocks;
    String styleNo;
    long plan, supplier, forwarder, broker;

    @BeforeEach
    void setUp() {
        maxVendor = max("EXTERNAL_VENDOR_ID", "SYS_EXTERNAL_VENDOR");
        maxOrder = max("PURCHASE_ORDER_ID", "SCM_PURCHASE_ORDER");
        maxInbound = max("INBOUND_PLAN_ID", "INV_INBOUND_PLAN");
        maxLedger = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxReceipt = max("RECEIPT_ID", "SCM_RECEIPT");
        maxHist = max("STATUS_HIST_ID", "SYS_STATUS_HIST");
        maxLog = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        maxRate = max("EXCHANGE_RATE_ID", "SCM_EXCHANGE_RATE");
        maxPlan = max("PRODUCTION_PLAN_ID", "SCM_PRODUCTION_PLAN");
        maxCargo = max("CARGO_SHIPMENT_ID", "SCM_CARGO_SHIPMENT");
        savedStocks = jdbc.queryForList("SELECT * FROM INV_STOCK");
        Map<String, Object> st = jdbc.queryForMap("SELECT STYLE_NO, SEASON_ID FROM PRD_STYLE WHERE STYLE_ID = 1");
        styleNo = (String) st.get("STYLE_NO");
        jdbc.update("INSERT INTO SCM_PRODUCTION_PLAN (STYLE_ID, PRODUCTION_ROUND_SN, SEASON_ID, PLANNED_QTY, TARGET_INBOUND_DT, RESPONSIBLE_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, 90, ?, 300, '2026-12-20', 21, 'SYSTEM', 'test')", st.get("SEASON_ID"));
        plan = max("PRODUCTION_PLAN_ID", "SCM_PRODUCTION_PLAN");
        forwarder = vendor("FORWARDER");
        broker = vendor("CUSTOMS_BROKER");
        rate("USD", "BASE_RATE", LocalDate.of(2026, 12, 4), "1400");   // 12-06은 일요일이라 금요일 고시를 쓴다
        rate("USD", "CUSTOMS_RATE", LocalDate.of(2026, 12, 6), "1390.5");
        supplier = as(() -> suppliers.create(WRITER, null, new NewVendor("T" + rnd(12), "호찌민의류 " + rnd(6), null, null, null, null), new Terms(true, false, false, true, "VN", "SHIPMENT_BASED", 30, "FOB", null, null, "OVERSEAS",
                LocalDate.of(2026, 11, 1), null, 60, 50, 100, "USD", "FOB", null), null));
        as(() -> { suppliers.changeTradeStatus(supplier, jdbc.queryForObject("SELECT ROW_VER FROM SCM_SUPPLIER WHERE EXTERNAL_VENDOR_ID = ?", Long.class, supplier), "ACTIVE", "검토를 마침", null); return null; });
        heard.calls.clear();
    }

    @AfterEach
    void restore() {
        heard.fail = null;
        heard.planApproved = true;
        // 매입 쪽(28번)이 이어지면 생기는 행. 선적 상품과 입고 줄을 가리켜 먼저 지운다
        jdbc.update("DELETE FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID > ? ORDER BY PURCHASE_LEDGER_ID DESC", maxVendor);
        jdbc.update("DELETE FROM SCM_RECEIPT_COST WHERE RECEIPT_LINE_ID IN (SELECT RECEIPT_LINE_ID FROM SCM_RECEIPT_LINE WHERE RECEIPT_ID > ?) OR CARGO_SHIPMENT_ITEM_ID IN (SELECT CARGO_SHIPMENT_ITEM_ID FROM SCM_CARGO_SHIPMENT_ITEM WHERE CARGO_SHIPMENT_ID > ?)", maxReceipt, maxCargo);
        jdbc.update("DELETE FROM SCM_LANDED_COST_CHARGE WHERE BILLING_VENDOR_ID > ?", maxVendor);
        jdbc.update("DELETE FROM SCM_CARGO_SHIPMENT_ITEM WHERE CARGO_SHIPMENT_ID > ?", maxCargo);
        jdbc.update("DELETE FROM SCM_CARGO_SHIPMENT WHERE CARGO_SHIPMENT_ID > ?", maxCargo);
        jdbc.update("DELETE FROM SCM_DELIVERY_RECEIPT WHERE RECEIPT_ID > ?", maxReceipt);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? ORDER BY STOCK_LEDGER_ID DESC", maxLedger);
        jdbc.update("DELETE FROM SCM_RECEIPT_LINE WHERE RECEIPT_ID > ? ORDER BY RECEIPT_LINE_ID DESC", maxReceipt);
        jdbc.update("DELETE FROM SCM_RECEIPT WHERE RECEIPT_ID > ? ORDER BY RECEIPT_ID DESC", maxReceipt);
        jdbc.update("DELETE FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID > ?", maxInbound);
        for (Map<String, Object> s : savedStocks)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, INSPECTION_PENDING_QTY = ?, DEFECTIVE_QTY = ?, SOLD_OUT_AT = ?, LAST_PRODUCTION_INBOUND_AT = ? WHERE STOCK_ID = ?", s.get("NORMAL_QTY"), s.get("INSPECTION_PENDING_QTY"),
                    s.get("DEFECTIVE_QTY"), s.get("SOLD_OUT_AT"), s.get("LAST_PRODUCTION_INBOUND_AT"), s.get("STOCK_ID"));
        jdbc.update("DELETE FROM SCM_PURCHASE_ORDER_DOCUMENT WHERE PURCHASE_ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM SCM_PURCHASE_ORDER_CHANGE WHERE PURCHASE_ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM SCM_PURCHASE_ORDER_LINE WHERE PURCHASE_ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM SCM_PURCHASE_ORDER WHERE PURCHASE_ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM SCM_PRODUCTION_PLAN WHERE PRODUCTION_PLAN_ID > ?", maxPlan);
        jdbc.update("DELETE FROM SCM_SUPPLIER WHERE EXTERNAL_VENDOR_ID > ?", maxVendor);
        jdbc.update("DELETE FROM SYS_EXTERNAL_VENDOR WHERE EXTERNAL_VENDOR_ID > ?", maxVendor);
        jdbc.update("DELETE FROM SCM_EXCHANGE_RATE WHERE EXCHANGE_RATE_ID > ? ORDER BY EXCHANGE_RATE_ID DESC", maxRate);
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE STATUS_HIST_ID > ?", maxHist);
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxLog);
    }

    // ---------------------------------------------------------------- 외화 발주

    @Test
    @DisplayName("외화 발주: 소수 단가, 줄 금액은 센트에서 반올림, 쉬는 날에는 앞의 고시를 쓰고, 확정할 때 그날 환율로 다시 적는다. 계획 없이는 안 되고 승인을 잃은 계획으로는 확정하지 못한다")
    void foreignOrder() {
        code(() -> orders.create(WRITER, form(null, "12.345", 100, 50)), ErrorCode.PURCHASE_ORDER_INPUT_INVALID);
        code(() -> orders.create(WRITER, form(plan, "12.34567", 100, 50)), ErrorCode.PURCHASE_ORDER_INPUT_INVALID);
        String no = as(() -> orders.create(WRITER, form(plan, "12.345", 101, 50)));
        Map<String, Object> o = jdbc.queryForMap("SELECT CURRENCY_CD, INCOTERMS_CD, PLANNED_TOTAL_AMT, PLAN_EXCHANGE_RATE_VAL, PLAN_RATE_BASE_DT, PLANNED_TOTAL_KRW_AMT, SUBCONTRACT_ACT_APPLIED_YN FROM SCM_PURCHASE_ORDER WHERE PURCHASE_ORDER_NO = ?", no);
        assertThat(o.get("CURRENCY_CD") + " " + o.get("INCOTERMS_CD") + " " + o.get("SUBCONTRACT_ACT_APPLIED_YN")).isEqualTo("USD FOB N");
        assertThat((BigDecimal) o.get("PLANNED_TOTAL_AMT")).as("1246.85 + 617.25").isEqualByComparingTo("1864.10");
        assertThat((BigDecimal) o.get("PLANNED_TOTAL_KRW_AMT")).isEqualByComparingTo("2609740");
        assertThat(o.get("PLAN_RATE_BASE_DT").toString()).isEqualTo("2026-12-04");
        as(() -> { orders.putFile(WRITER, no, PDF); return null; });
        as(() -> { orders.submit(WRITER, no, over(no)); return null; });
        rate("USD", "BASE_RATE", LocalDate.of(2026, 12, 5), "1410");   // 결재를 기다리는 사이의 새 고시
        heard.planApproved = false;
        code(() -> { orders.confirm(APPROVER, no, over(no)); return null; }, ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);
        heard.planApproved = true;
        as(() -> { orders.confirm(APPROVER, no, over(no)); return null; });
        assertThat(jdbc.queryForObject("SELECT PLANNED_TOTAL_KRW_AMT FROM SCM_PURCHASE_ORDER WHERE PURCHASE_ORDER_NO = ?", BigDecimal.class, no)).isEqualByComparingTo("2628381");
        assertThat(jdbc.queryForObject("SELECT PLAN_UNIT_KRW_AMT FROM SCM_PURCHASE_ORDER_LINE WHERE PURCHASE_ORDER_ID > ? LIMIT 1", BigDecimal.class, maxOrder)).isEqualByComparingTo("17406.45");
        assertThat(heard.calls).containsExactly("계획 발주됨");
        clean();
    }

    // ---------------------------------------------------------------- 선적

    @Test
    @DisplayName("선적: FOB는 출항 때 매입 쪽에 한 번 알린다. 예정보다 많이 싣지 못하고, 실은 것보다 많이 받지 못하고, 도착 예정이 늦으면 입고 예정일이 밀린다")
    void ship() {
        String no = confirmed(100, 50);
        long pm = inbound(no, M), pl = inbound(no, L);
        long id = as(() -> cargo.register(bl("HCM1", LocalDateTime.of(2026, 12, 28, 9, 0), new Item(pm, 60), new Item(pl, 50))));
        assertThat(heard.calls).contains("출항 60 x 12.5 USD FOB", "출항 50 x 12.5 USD FOB");
        assertThat(jdbc.queryForMap("SELECT PLANNED_DT, DELAY_REASON_CD FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", pm).toString()).contains("2026-12-28").contains("CARGO_SHIPMENT_DELAY");
        code(() -> cargo.register(bl("HCM1", null, new Item(pm, 1))), ErrorCode.CARGO_SHIPMENT_STATE_CONFLICT);
        code(() -> cargo.register(bl("HCM2", null, new Item(pm, 41))), ErrorCode.CARGO_SHIPMENT_QTY_EXCEEDED);

        // 실은 60장까지만 받는다
        code(() -> { receive(pm, 61); return null; }, ErrorCode.RECEIPT_STATE_CONFLICT);
        jdbc.update("UPDATE SCM_RECEIPT SET WORK_STATUS_CD = 'CANCELED', CANCELED_AT = ?, CANCEL_REASON_CN = '시험' WHERE RECEIPT_ID > ? AND WORK_STATUS_CD <> 'COMPLETED'", NOW, maxReceipt);
        receive(pm, 40);
        assertThat(heard.calls).contains("입고 40 USD FOB");

        // 수량 정정은 받은 40장 밑으로는 안 된다
        long item = jdbc.queryForObject("SELECT CARGO_SHIPMENT_ITEM_ID FROM SCM_CARGO_SHIPMENT_ITEM WHERE CARGO_SHIPMENT_ID = ? AND INBOUND_PLAN_ID = ?", Long.class, id, pm);
        code(() -> { cargo.correct(id, seen(id), null, List.of(new QtyFix(item, 39)), "잘못 셈"); return null; }, ErrorCode.CARGO_SHIPMENT_STATE_CONFLICT);
        as(() -> { cargo.correct(id, seen(id), null, List.of(new QtyFix(item, 45)), "잘못 셈"); return null; });
        assertThat(heard.calls).contains("선적 정정 1줄");
        clean();
    }

    @Test
    @DisplayName("매입 쪽이 거절하면 선적도 남지 않는다. 같은 예정을 두 배에 동시에 실어도 합계가 예정을 넘지 않는다")
    void shipTogether() throws Exception {
        String no = confirmed(100, 50);
        long pm = inbound(no, M);
        heard.fail = new IllegalStateException("매입 실패");
        assertThat(catchThrowableOfType(IllegalStateException.class, () -> as(() -> cargo.register(bl("HCM1", null, new Item(pm, 10)))))).isNotNull();
        heard.fail = null;
        assertThat(max("CARGO_SHIPMENT_ID", "SCM_CARGO_SHIPMENT")).isEqualTo(maxCargo);
        List<Object> r = both(() -> cargo.register(bl("HCM3", null, new Item(pm, 60))), () -> cargo.register(bl("HCM4", null, new Item(pm, 60))));
        assertThat(r).filteredOn(ErrorCode.CARGO_SHIPMENT_QTY_EXCEEDED::equals).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT SUM(SHIPPED_QTY) FROM SCM_CARGO_SHIPMENT_ITEM WHERE INBOUND_PLAN_ID = ?", Integer.class, pm)).isEqualTo(60);
        clean();
    }

    @Test
    @DisplayName("실은 물건이 있는 발주의 변경: 실은 수량보다 줄이지 못하고, 아직 들어오지 않았으면 단가도 바꾸지 못한다. 싣지 않은 줄의 소수 단가 변경은 된다")
    void changeAfterShipping() {
        String no = confirmed(100, 50);
        long pm = inbound(no, M);
        as(() -> cargo.register(bl("HCM1", null, new Item(pm, 60))));
        code(() -> changes.register(WRITER, no, change("REMAINDER_CANCELED", new LineChange(1, null, dec("41"), null))), ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);
        code(() -> changes.register(WRITER, no, change("PRICE_CHANGE", new LineChange(1, null, null, dec("13")))), ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);
        long c = as(() -> changes.register(WRITER, no, change("PRICE_CHANGE", new LineChange(2, null, null, dec("12.75")))));
        as(() -> { changes.putFile(WRITER, c, PDF); changes.agree(c, NOW); return null; });
        as(() -> { changes.approve(APPROVER, c); return null; });
        assertThat(jdbc.queryForObject("SELECT PLANNED_TOTAL_AMT FROM SCM_PURCHASE_ORDER WHERE PURCHASE_ORDER_NO = ?", BigDecimal.class, no)).as("1250 + 637.5").isEqualByComparingTo("1887.5");
        clean();
    }

    // ---------------------------------------------------------------- 통관

    @Test
    @DisplayName("4·5: 관세 13%와 0%를 따로 적는다. 근거가 없으면 거절, 상품 관세 합계가 신고필증과 1원 다르면 통관 완료 거절, 맞추면 끝나고 그 뒤에는 고치지 못한다")
    void customs() {
        String no = confirmed(100, 50);
        long id = as(() -> cargo.register(bl("HCM1", null, new Item(inbound(no, M), 100), new Item(inbound(no, L), 50))));
        List<Long> items = jdbc.queryForList("SELECT CARGO_SHIPMENT_ITEM_ID FROM SCM_CARGO_SHIPMENT_ITEM WHERE CARGO_SHIPMENT_ID = ? ORDER BY CARGO_SHIPMENT_ITEM_ID", Long.class, id);
        code(() -> { cargo.clear(id, seen(id), NOW.toLocalDate(), null); return null; }, ErrorCode.CARGO_SHIPMENT_STATE_CONFLICT);
        code(() -> { cargo.declare(id, seen(id), declaration("237381", item(items.get(0), "13", null, "1738125", "237380"))); return null; }, ErrorCode.CARGO_SHIPMENT_INPUT_INVALID);
        as(() -> { cargo.declare(id, seen(id), declaration("237381", item(items.get(0), "13", "신고필증 1란", "1738125", "237380"))); return null; });
        code(() -> { cargo.clear(id, seen(id), NOW.toLocalDate(), null); return null; }, ErrorCode.CARGO_SHIPMENT_STATE_CONFLICT);   // 둘째 상품이 비었다
        as(() -> { cargo.declare(id, seen(id), declaration("237381", item(items.get(1), "0", "원산지 증명서 VN-1", "869063", "0"))); return null; });
        assertThat(jdbc.queryForObject("SELECT CUSTOMS_EXCHANGE_RATE_VAL FROM SCM_CARGO_SHIPMENT WHERE CARGO_SHIPMENT_ID = ?", BigDecimal.class, id)).isEqualByComparingTo("1390.5");
        BusinessException e = catchThrowableOfType(BusinessException.class, () -> as(() -> { cargo.clear(id, seen(id), NOW.toLocalDate(), null); return null; }));
        assertThat(e.code()).isEqualTo(ErrorCode.CARGO_CUSTOMS_MISMATCH);
        assertThat(e.properties().toString()).contains("customsDutyAmt=-1");
        as(() -> { cargo.declare(id, seen(id), declaration("237380", item(items.get(0), "13", "신고필증 1란", "1738125", "237380"))); return null; });
        as(() -> { cargo.clear(id, seen(id), NOW.toLocalDate(), "TAX-1"); return null; });
        assertThat(heard.calls).contains("통관");
        assertThat(queries.shipment(id).get("stageCd")).isEqualTo("CLEARED");
        code(() -> { cargo.declare(id, seen(id), declaration("1")); return null; }, ErrorCode.CARGO_SHIPMENT_STATE_CONFLICT);
        clean();
        jdbc.update("UPDATE SCM_CARGO_SHIPMENT_ITEM SET CUSTOMS_DUTY_AMT = CUSTOMS_DUTY_AMT + 1 WHERE CARGO_SHIPMENT_ITEM_ID = ?", items.get(0));
        assertThat(checks.check("CUSTOMS_SUM", 10, NOW)).hasSize(1);
    }

    // ---------------------------------------------------------------- 부대비

    @Test
    @DisplayName("6: 같은 청구서를 두 사람이 동시에 넣으면 하나만. 앞뒤 빈칸과 소문자는 같은 번호다. 줄 번호 2는 되고, 취소하면 다시 넣을 수 있다. 원가를 확정한 뒤의 청구는 늦은 청구")
    void charges() throws Exception {
        String no = confirmed(100, 50);
        long id = as(() -> cargo.register(bl("HCM1", null, new Item(inbound(no, M), 100))));
        List<Object> r = both(() -> charges.register(charge(id, null, "INV-77", null)), () -> charges.register(charge(id, null, " inv-77 ", null)));
        assertThat(r).filteredOn(ErrorCode.LANDED_COST_CHARGE_DUPLICATE::equals).hasSize(1);
        Map<String, Object> c = jdbc.queryForMap("SELECT LANDED_COST_CHARGE_ID, CHARGE_KRW_AMT, LATE_CHARGE_YN, ROW_VER FROM SCM_LANDED_COST_CHARGE WHERE CARGO_SHIPMENT_ID = ?", id);
        assertThat((BigDecimal) c.get("CHARGE_KRW_AMT")).as("600.55달러 × 1400").isEqualByComparingTo("840770");
        assertThat(c.get("LATE_CHARGE_YN")).isEqualTo("N");
        as(() -> charges.register(charge(id, null, "INV-77", 2)));
        long first = ((Number) c.get("LANDED_COST_CHARGE_ID")).longValue();
        as(() -> { charges.cancel(first, ((Number) c.get("ROW_VER")).longValue(), "잘못 넣음"); return null; });
        as(() -> charges.register(charge(id, null, "INV-77", null)));
        code(() -> charges.register(charge(id, no, "INV-78", null)), ErrorCode.LANDED_COST_CHARGE_INPUT_INVALID);
        as(() -> charges.register(charge(null, no, "INV-78", null)));
        assertThat(heard.calls).contains("부대비 선적", "부대비 발주");
        long brand = jdbc.queryForObject("SELECT st.BRAND_ID FROM SCM_PURCHASE_ORDER o JOIN PRD_STYLE st ON st.STYLE_ID = o.STYLE_ID WHERE o.PURCHASE_ORDER_NO = ?", Long.class, no);
        assertThat(queries.charges(find(null, false, List.of(brand)), 1, 50).totalCnt()).as("줄 2, 다시 넣은 것, 발주, 취소한 것").isEqualTo(4);
        assertThat(queries.charges(find("CANCELED", false, null), 1, 50).items()).extracting(m -> m.get("landedCostChargeId")).containsExactly(first);
        assertThat(queries.charges(find("RECEIVED", false, null), 2, 2).items()).hasSize(1);
        assertThat(queries.charges(find(null, true, null), 1, 50).totalCnt()).isZero();
        assertThat(queries.charges(find(null, false, List.of(-1L)), 1, 50).totalCnt()).as("다른 브랜드").isZero();
        code(() -> queries.charges(find("DONE", false, null), 1, 50), ErrorCode.CARGO_SHIPMENT_INPUT_INVALID);
        clean();
    }

    // ---------------------------------------------------------------- 도우미

    private OrderForm form(Long planId, String price, int m, int l) {
        return new OrderForm(supplier, styleNo, "FOB", "KR", null, LocalDate.of(2026, 12, 20), ICH, null, null, List.of(new LineForm(M, null, new BigDecimal(m), dec(price)), new LineForm(L, null, new BigDecimal(l), dec(price))),
                new TermsForm(null, null, null, null, null, null, "EMAIL", "SEAL"), null, null, null, null, planId);
    }

    private String confirmed(int m, int l) {
        String no = as(() -> orders.create(WRITER, form(plan, "12.5", m, l)));
        as(() -> { orders.putFile(WRITER, no, PDF); return null; });
        as(() -> { orders.submit(WRITER, no, over(no)); return null; });
        as(() -> { orders.confirm(APPROVER, no, over(no)); return null; });
        return no;
    }

    private ChangeForm change(String reason, LineChange... lines) { return new ChangeForm(reason, "협의함", "COMPANY", NOW, null, null, List.of(lines)); }

    private CargoShipmentService.Form bl(String no, LocalDateTime eta, Item... items) {
        return new CargoShipmentService.Form(no, forwarder, "SEA", "Ho Chi Minh", "Busan", NOW.minusHours(2), eta, 1, 10, List.of(items));
    }

    private CustomsForm declaration(String duty, CustomsItem... items) { return new CustomsForm("12345-26-000001", NOW.toLocalDate(), broker, dec("2607188"), dec(duty), dec("284456"), List.of(items)); }

    /** 상품 대가만 있고 부가세는 두 상품에 절반씩 */
    private CustomsItem item(long id, String rt, String evidence, String goods, String duty) {
        return new CustomsItem(id, "6202.40-0000", dec(rt), evidence, dec(goods), dec("0"), dec("0"), dec("0"), dec("0"), dec(duty), dec("142228"));
    }

    private com.shop.importing.mapper.CargoShipmentMapper.ChargeFilter find(String status, boolean late, List<Long> brands) {
        return new com.shop.importing.mapper.CargoShipmentMapper.ChargeFilter(forwarder, null, status, late, null, null, brands);
    }

    private LandedCostChargeService.Form charge(Long shipmentId, String orderNo, String evidence, Integer line) {
        return new LandedCostChargeService.Form(forwarder, "SEA_FREIGHT", shipmentId, orderNo, "USD", dec("600.55"), null, evidence, line, NOW.toLocalDate(), null);
    }

    private void receive(long planId, int qty) {
        String rc = as(() -> receipts.register(ICH, List.of(planId), null, null, null));
        as(() -> { receipts.arrive(rc, rver(rc), NOW.minusHours(1), null, null); return null; });
        long line = jdbc.queryForObject("SELECT RECEIPT_LINE_ID FROM SCM_RECEIPT_LINE l JOIN SCM_RECEIPT r ON r.RECEIPT_ID = l.RECEIPT_ID WHERE r.RECEIPT_NO = ?", Long.class, rc);
        as(() -> { receipts.count(rc, rver(rc), List.of(new ReceiptService.Counted(line, qty)), null); return null; });
        as(() -> receipts.complete(rc, rver(rc), null, null));
    }

    /** 이 흐름 뒤에 매일 검증이 모두 0건 */
    private void clean() {
        for (String rule : SourcingDailyCheckService.RULES) assertThat(checks.check(rule, 10, NOW.minusDays(10))).as(rule).isEmpty();
    }

    private long vendor(String type) {
        jdbc.update("INSERT INTO SYS_EXTERNAL_VENDOR (VENDOR_CD, VENDOR_NM, VENDOR_TYPE_CD, USE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, ?, 'Y', 'SYSTEM', 'test')", "T" + rnd(12), type, type);
        return max("EXTERNAL_VENDOR_ID", "SYS_EXTERNAL_VENDOR");
    }

    private void rate(String currency, String type, LocalDate dt, String v) {
        long id = as(() -> rates.register(currency, type, dt, null, dt, dec(v)));
        as(() -> { rates.verify(APPROVER, id); return null; });
    }

    private long inbound(String no, long sku) {
        return jdbc.queryForObject("SELECT p.INBOUND_PLAN_ID FROM INV_INBOUND_PLAN p JOIN SCM_PURCHASE_ORDER_LINE l ON l.PURCHASE_ORDER_LINE_ID = p.PURCHASE_ORDER_LINE_ID JOIN SCM_PURCHASE_ORDER o ON o.PURCHASE_ORDER_ID = l.PURCHASE_ORDER_ID"
                + " WHERE o.PURCHASE_ORDER_NO = ? AND l.SKU_ID = ?", Long.class, no, sku);
    }

    private LocalDateTime seen(long id) { return jdbc.queryForObject("SELECT UPDATED_AT FROM SCM_CARGO_SHIPMENT WHERE CARGO_SHIPMENT_ID = ?", LocalDateTime.class, id); }

    private long over(String no) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_PURCHASE_ORDER WHERE PURCHASE_ORDER_NO = ?", Long.class, no); }

    private long rver(String no) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_RECEIPT WHERE RECEIPT_NO = ?", Long.class, no); }

    private long max(String col, String table) { return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class); }

    private static String rnd(int n) { return UUID.randomUUID().toString().replace("-", "").substring(0, n).toUpperCase(); }

    private static BigDecimal dec(String v) { return new BigDecimal(v); }

    private static <T> T as(Callable<T> c) {
        return ActorContext.callAs(Actor.admin(WRITER), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static void code(Callable<?> c, ErrorCode code) {
        try {
            as(c);
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return;
        }
        throw new AssertionError("거절되지 않음: " + code);
    }

    /** 둘을 동시에. 업무 거절은 오류 코드로, 교착 같은 다른 예외는 그대로 던진다 */
    private static List<Object> both(Callable<?> a, Callable<?> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> f = new ArrayList<>();
            for (Callable<?> c : List.of(a, b)) f.add(ex.submit(() -> {
                go.await();
                try {
                    return as(c);
                } catch (BusinessException e) {
                    return e.code();
                }
            }));
            go.countDown();
            List<Object> out = new ArrayList<>();
            for (Future<Object> x : f) out.add(x.get());
            return out;
        } finally {
            ex.shutdownNow();
        }
    }
}
