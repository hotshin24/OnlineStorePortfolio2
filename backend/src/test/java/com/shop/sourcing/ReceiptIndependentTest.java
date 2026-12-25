package com.shop.sourcing;

import com.shop.NotificationInsertHook;
import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.sourcing.service.PurchaseOrderChangeService;
import com.shop.sourcing.service.PurchaseOrderChangeService.ChangeForm;
import com.shop.sourcing.service.PurchaseOrderChangeService.LineChange;
import com.shop.sourcing.service.PurchaseOrderService;
import com.shop.sourcing.service.PurchaseOrderService.Deduction;
import com.shop.sourcing.service.PurchaseOrderService.LineForm;
import com.shop.sourcing.service.PurchaseOrderService.OrderForm;
import com.shop.sourcing.service.PurchaseOrderService.TermsForm;
import com.shop.sourcing.service.SourcingQueryService;
import com.shop.sourcing.service.SupplierService;
import com.shop.sourcing.service.SupplierService.Contact;
import com.shop.sourcing.service.SupplierService.NewVendor;
import com.shop.sourcing.service.SupplierService.Terms;
import com.shop.warehouse.service.ReceiptInspectionService;
import com.shop.warehouse.service.ReceiptInspectionService.Checked;
import com.shop.warehouse.service.ReceiptQueryService;
import com.shop.warehouse.service.ReceiptService;
import com.shop.warehouse.service.ReceiptService.Corrected;
import com.shop.warehouse.service.ReceiptService.Counted;
import com.shop.warehouse.service.ReceiptService.Extra;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 발주에서 팔 수 있는 재고까지 (4차 핵심 11개 표, 확정_핵심11표.md 6장, 핵심한줄 8장). 번호는 그 시험 목록이다.
 * 스타일 1(고시 제조국 KR)의 SKU 1·2를 이천(창고 1)으로 받는다. 관리자 7이 쓰고 1이 결재한다. 모두 커밋되므로 끝나면 이번 행을 지우고 현재고를 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, NotificationInsertHook.class, ReceiptIndependentTest.FixedClock.class})
class ReceiptIndependentTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long WRITER = 7, APPROVER = 1, M = 1, L = 2, ICH = 1;
    static final byte[] PDF = "%PDF-1.4 test".getBytes(StandardCharsets.US_ASCII);
    static final byte[] JPG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3};

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(kst).toInstant(), kst);
        }

        @Bean
        Outcomes outcomes() { return new Outcomes(); }
    }

    /** 매입 쪽이 받을 알림을 적어 두기만 하는 시험용 구현 */
    static class Outcomes implements com.shop.warehouse.service.ReceiptOutcomeHandler, com.shop.sourcing.service.SupplierOpenWork {
        final List<String> calls = java.util.Collections.synchronizedList(new ArrayList<>());
        RuntimeException fail;
        String open;

        @Override
        public void received(List<Line> lines, LocalDateTime arrivedAt, LocalDateTime now) {
            for (Line l : lines) calls.add("받음 " + l.receivedQty() + " x " + l.unitPriceAmt().stripTrailingZeros().toPlainString() + (l.replacement() ? " 대체" : ""));
            if (fail != null) throw fail;
        }

        @Override
        public void corrected(long reversedReceiptLineId, Line line, String reason, LocalDateTime arrivedAt, LocalDateTime now) { calls.add("정정 " + (line == null ? 0 : line.receivedQty())); }

        @Override
        public void inspectionChanged(long rootReceiptId, Map<Long, Integer> remaining, LocalDateTime now) { calls.add("남음 " + remaining.values()); }

        @Override
        public List<Item> find(long supplierVendorId) { return open == null ? List.of() : List.of(new Item("SUPPLIER_PAYMENT", open)); }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired Outcomes outcomes;
    @Autowired com.shop.inventory.service.ProductionInboundService inbound;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    @Autowired SupplierService suppliers;
    @Autowired PurchaseOrderService orders;
    @Autowired PurchaseOrderChangeService changes;
    @Autowired SourcingQueryService queries;
    @Autowired ReceiptService receipts;
    @Autowired ReceiptInspectionService inspections;
    @Autowired ReceiptQueryService receiptQueries;
    @Autowired OrderCreateService sales;
    @Autowired com.shop.sourcing.mapper.SourcingCheckMapper checks;

    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder passwords;
    @Autowired com.shop.common.crypto.FieldCipher cipher;
    @Autowired com.shop.notification.vendor.FakeNotificationVendorClient sms;

    static final String PW = "Shop!Pass2026";
    static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();

    long maxSession, maxCode, maxSend, maxAccess, maxAction, maxRole;
    List<Map<String, Object>> savedAdmins;
    long maxPurchaseLedger, maxCost;
    long maxVendor, maxOrder, maxPlan, maxLedger, maxReceipt, maxLot, maxHist, maxChangeLog, maxSale;
    List<Map<String, Object>> savedStocks;
    String styleNo;

    @BeforeEach
    void save() {
        maxVendor = max("EXTERNAL_VENDOR_ID", "SYS_EXTERNAL_VENDOR");
        maxOrder = max("PURCHASE_ORDER_ID", "SCM_PURCHASE_ORDER");
        maxPlan = max("INBOUND_PLAN_ID", "INV_INBOUND_PLAN");
        maxLedger = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxReceipt = max("RECEIPT_ID", "SCM_RECEIPT");
        maxLot = max("STOCK_LOT_ID", "SCM_STOCK_LOT");
        maxHist = max("STATUS_HIST_ID", "SYS_STATUS_HIST");
        maxChangeLog = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        maxSale = max("ORDER_ID", "ORD_ORDER");
        maxPurchaseLedger = max("PURCHASE_LEDGER_ID", "SCM_PURCHASE_LEDGER");
        maxCost = max("RECEIPT_COST_ID", "SCM_RECEIPT_COST");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxAccess = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxRole = max("ADMIN_USER_ROLE_ID", "SYS_ADMIN_USER_ROLE");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER");
        savedStocks = jdbc.queryForList("SELECT * FROM INV_STOCK");
        styleNo = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 1", String.class);
    }

    @AfterEach
    void restore() {
        outcomes.calls.clear();
        outcomes.fail = null;
        outcomes.open = null;
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSend);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxAccess);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("DELETE FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ROLE_ID > ?", maxRole);
        for (Map<String, Object> a : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_LOGIN_AT = ?, UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = ?",
                    a.get("PASSWORD_HASH"), a.get("MOBILE_PHONE_NUMBER_ENC"), a.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), a.get("LAST_LOGIN_AT"), a.get("UPDATED_BY_TYPE_CD"), a.get("UPDATED_BY"), a.get("UPDATED_AT"), a.get("ADMIN_USER_ID"));
        jdbc.update("DELETE FROM SCM_DELIVERY_RECEIPT WHERE RECEIPT_ID > ?", maxReceipt);
        jdbc.update("DELETE FROM SCM_RECEIPT_INSPECTION_LINE WHERE REVERSED_RECEIPT_INSPECTION_LINE_ID IS NOT NULL AND RECEIPT_INSPECTION_ID IN (SELECT RECEIPT_INSPECTION_ID FROM SCM_RECEIPT_INSPECTION WHERE RECEIPT_ID > ?)", maxReceipt);
        jdbc.update("DELETE FROM SCM_RECEIPT_INSPECTION_LINE WHERE RECEIPT_INSPECTION_ID IN (SELECT RECEIPT_INSPECTION_ID FROM SCM_RECEIPT_INSPECTION WHERE RECEIPT_ID > ?)", maxReceipt);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? AND (REVERSED_STOCK_LEDGER_ID IS NOT NULL OR REPOSTED_FROM_STOCK_LEDGER_ID IS NOT NULL) ORDER BY STOCK_LEDGER_ID DESC", maxLedger);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? ORDER BY STOCK_LEDGER_ID DESC", maxLedger);
        jdbc.update("DELETE FROM SCM_RECEIPT_INSPECTION WHERE RECEIPT_ID > ? AND ORIGINAL_RECEIPT_INSPECTION_ID IS NOT NULL", maxReceipt);
        jdbc.update("DELETE FROM SCM_RECEIPT_INSPECTION WHERE RECEIPT_ID > ?", maxReceipt);
        jdbc.update("DELETE FROM SCM_STOCK_LOT WHERE STOCK_LOT_ID > ?", maxLot);
        jdbc.update("DELETE FROM SCM_PURCHASE_LEDGER WHERE PURCHASE_LEDGER_ID > ? ORDER BY PURCHASE_LEDGER_ID DESC", maxPurchaseLedger);
        jdbc.update("DELETE FROM SCM_RECEIPT_COST WHERE RECEIPT_COST_ID > ?", maxCost);
        jdbc.update("DELETE FROM SCM_RECEIPT_LINE WHERE RECEIPT_ID > ? AND REVERSED_RECEIPT_LINE_ID IS NOT NULL", maxReceipt);
        jdbc.update("DELETE FROM SCM_RECEIPT_LINE WHERE RECEIPT_ID > ?", maxReceipt);
        jdbc.update("DELETE FROM SCM_RECEIPT WHERE RECEIPT_ID > ? AND ORIGINAL_RECEIPT_ID IS NOT NULL", maxReceipt);
        jdbc.update("DELETE FROM SCM_RECEIPT WHERE RECEIPT_ID > ?", maxReceipt);
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxSale;
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        for (String t : List.of("ORD_ORDER_ITEM", "ORD_MEMBER_ORDER_DETAIL", "ORD_ORDER_DETAIL", "ORD_ORDER")) jdbc.update("DELETE FROM " + t + " WHERE ORDER_ID > ?", maxSale);
        jdbc.update("DELETE FROM SCM_VENDOR_RETURN WHERE SUPPLIER_VENDOR_ID > ?", maxVendor);
        jdbc.update("DELETE FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID > ?", maxPlan);
        for (String t : List.of("SCM_PURCHASE_ORDER_DOCUMENT", "SCM_PURCHASE_ORDER_CHANGE", "SCM_PURCHASE_ORDER_LINE", "SCM_PURCHASE_ORDER")) jdbc.update("DELETE FROM " + t + " WHERE PURCHASE_ORDER_ID > ?", maxOrder);
        jdbc.update("DELETE FROM SCM_SUPPLIER WHERE EXTERNAL_VENDOR_ID > ?", maxVendor);
        jdbc.update("DELETE FROM SYS_EXTERNAL_VENDOR WHERE EXTERNAL_VENDOR_ID > ?", maxVendor);
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE STATUS_HIST_ID > ?", maxHist);
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChangeLog);
        for (Map<String, Object> r : savedStocks)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, DEFECTIVE_QTY = ?, INSPECTION_PENDING_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?, STOCK_QUANTITY_CHANGED_AT = ?,"
                            + " LAST_PRODUCTION_INBOUND_AT = ?, UPDATED_AT = ? WHERE STOCK_ID = ?", r.get("NORMAL_QTY"), r.get("DEFECTIVE_QTY"), r.get("INSPECTION_PENDING_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"),
                    r.get("FIRST_GENERAL_ORDERABLE_AT"), r.get("SOLD_OUT_AT"), r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("LAST_PRODUCTION_INBOUND_AT"), r.get("UPDATED_AT"), r.get("STOCK_ID"));
    }


    // ---------------------------------------------------------------- 23번의 독립 시험

    /** 따로 만든 모형. 상품마다 예정 하나 */
    static class P { int planned, received, normal, bad; boolean canceled; }

    @Test
    @DisplayName("[23] 입고(모자람·초과), 검수(나눠서), 입고 정정, 검수 정정, 잔량 취소를 240번 아무렇게나 해도: 받은 수, 정상, 불량, 검수 대기가 따로 만든 모형과 같고 원장과 매일 검증이 맞는다")
    void randomWalk() {
        for (int seed = 1; seed <= 6; seed++) {
            java.util.Random r = new java.util.Random(19_000 + seed);
            long sp = supplier("LARGE");
            String no = confirmed(sp, 60 + r.nextInt(60), 40 + r.nextInt(60));
            java.util.TreeMap<Long, P> m = new java.util.TreeMap<>();
            for (long sku : List.of(M, L)) { P p = new P(); p.planned = jdbc.queryForObject("SELECT PLANNED_QTY FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", Integer.class, plan(no, sku)); m.put(sku, p); }
            List<String> done = new ArrayList<>();
            java.util.Map<String, java.util.TreeMap<Long, int[]>> got = new java.util.HashMap<>();   // 입고마다 상품의 [받음, 정상, 불량]
            java.util.Map<String, Object[]> insp = new java.util.LinkedHashMap<>();                    // 끝난 검수 → [입고, 상품, 정상, 불량]
            java.util.Map<Long, int[]> base = new java.util.HashMap<>();
            for (long sku : List.of(M, L)) { int[] st = stock(sku); base.put(sku, new int[]{st[0], st[1], st[2]}); }
            boolean over = false;   // 예정보다 많이 온 물건은 처리를 정할 때까지 잔량 취소를 막는다
            for (int i = 0; i < 40; i++) {
                String at = "seed " + seed + " 단계 " + i;
                long sku = r.nextBoolean() ? M : L;
                P p = m.get(sku);
                int op = r.nextInt(10);
                boolean failed = false;
                try {
                    if (op <= 3) {                                             // 새 입고: 예정보다 많이 세기도 한다
                        int left = p.planned - p.received;
                        if (left == 0 || p.canceled) { int q = 1; code(() -> receipts.register(ICH, List.of(plan(no, sku)), null, null, null), ErrorCode.RECEIPT_STATE_CONFLICT); continue; }
                        int q = 1 + r.nextInt(Math.max(1, Math.min(30, left + 5)));
                        String rc = receive(no, Map.of(sku, q));
                        int take = Math.min(q, left);
                        if (q > left) over = true;
                        p.received += take;
                        java.util.TreeMap<Long, int[]> g = new java.util.TreeMap<>(); g.put(sku, new int[]{take, 0, 0});
                        got.put(rc, g); done.add(rc);
                    } else if (done.isEmpty()) continue;
                    else {
                        String rc = done.get(r.nextInt(done.size()));
                        long s = got.get(rc).firstKey(); int[] g = got.get(rc).get(s); P x = m.get(s);
                        int wait = g[0] - g[1] - g[2];
                        if (op <= 6) {                                         // 검수
                            if (wait == 0) { code(() -> inspections.register(rc, null, null), ErrorCode.RECEIPT_STATE_CONFLICT); continue; }
                            int n = r.nextInt(wait + 1), b = Math.min(wait - n, r.nextInt(4));
                            if (n + b == 0) continue;
                            String in = inspect(no, rc, s, n, b);
                            g[1] += n; g[2] += b; x.normal += n; x.bad += b;
                            insp.put(in, new Object[]{rc, s, n, b});
                        } else if (op == 7) {                                  // 입고 정정
                            int q = r.nextInt(g[0] + 6);
                            boolean ok = g[0] > 0 && q != g[0] && q >= g[1] + g[2] && x.received - g[0] + q <= x.planned && !x.canceled;
                            boolean did = attempt(at, ok, () -> receipts.correct(rc, "잘못 셈", List.of(new ReceiptService.Corrected(plan(no, s), q))));
                            if (did) { x.received += q - g[0]; g[0] = q; if (q == 0) { done.remove(rc); } }
                        } else if (op == 8 && !insp.isEmpty()) {               // 검수 정정
                            String in = new ArrayList<>(insp.keySet()).get(r.nextInt(insp.size()));
                            Object[] v = insp.get(in); String rr = (String) v[0]; long ss = (Long) v[1]; int n0 = (Integer) v[2], b0 = (Integer) v[3]; int[] gg = got.get(rr).get(ss); P xx = m.get(ss);
                            int n = r.nextInt(n0 + 4), b = b0 == 0 ? 0 : r.nextInt(b0 + 2);
                            List<Long> live = jdbc.queryForList(LIVE, Long.class, in, in);
                            if (live.size() != 1) continue;
                            boolean ok = gg[1] + gg[2] - n0 - b0 + n + b <= gg[0];
                            if (n == n0 && b == b0) continue;
                            boolean did = attempt(at, ok, () -> inspections.correct(in, "다시 봄", List.of(new ReceiptInspectionService.Corrected(live.getFirst(), n, b, b == 0 ? null : Map.of("STAIN", b)))));
                            if (did) { gg[1] += n - n0; gg[2] += b - b0; xx.normal += n - n0; xx.bad += b - b0; v[2] = n; v[3] = b; if (n + b == 0) insp.remove(in); }
                        } else if (op == 9 && r.nextInt(4) == 0 && p.planned > p.received && p.received > 0) {   // 남은 수량 취소
                            int cut = p.planned - p.received;
                            if (attempt(at + " 잔량 취소", !over, () -> { change(no, new ChangeForm("REMAINDER_CANCELED", "남은 수량은 만들지 않음", "SUPPLIER", NOW.minusHours(1), null, null, List.of(new LineChange(sku == M ? 1 : 2, null, dec(cut), null)))); return null; })) p.planned = p.received;
                        }
                    }
                } catch (AssertionError | RuntimeException x) {
                    failed = true;
                    throw x;
                } finally {
                    if (!failed) for (long k : List.of(M, L)) {
                        P z = m.get(k); int[] st = stock(k), b0 = base.get(k);
                        assertThat(List.of(st[0] - b0[0], st[1] - b0[1], st[2] - b0[2])).as(at + " 재고(정상, 불량, 검수 대기) 상품 " + k).isEqualTo(List.of(z.normal, z.bad, z.received - z.normal - z.bad));
                        assertThat(jdbc.queryForObject("SELECT RECEIVED_QTY FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", Integer.class, plan(no, k))).as(at + " 받은 수").isEqualTo(z.received);
                    }
                    if (!failed) assertConsistent(no);
                }
            }
        }
    }

    /** 이 검수와 그 정정 가운데 되돌리지 않은 줄 */
    static final String LIVE = "SELECT l.RECEIPT_INSPECTION_LINE_ID FROM SCM_RECEIPT_INSPECTION_LINE l JOIN SCM_RECEIPT_INSPECTION i ON i.RECEIPT_INSPECTION_ID = l.RECEIPT_INSPECTION_ID"
            + " WHERE (i.INSPECTION_NO = ? OR i.ORIGINAL_RECEIPT_INSPECTION_ID = (SELECT o.RECEIPT_INSPECTION_ID FROM SCM_RECEIPT_INSPECTION o WHERE o.INSPECTION_NO = ?)) AND l.REVERSED_RECEIPT_INSPECTION_LINE_ID IS NULL"
            + " AND NOT EXISTS (SELECT 1 FROM SCM_RECEIPT_INSPECTION_LINE z WHERE z.REVERSED_RECEIPT_INSPECTION_LINE_ID = l.RECEIPT_INSPECTION_LINE_ID)";

    private boolean attempt(String at, boolean ok, Callable<?> c) {
        try { as(c); assertThat(ok).as(at + " 되면 안 되는데 됨").isTrue(); return true; }
        catch (BusinessException e) { assertThat(ok).as(at + " 돼야 하는데 거절: " + e.getMessage()).isFalse(); return false; }
    }

    private String inspect(String no, String rc, long sku, int normal, int bad) {
        String in = as(() -> inspections.register(rc, null, null));
        as(() -> { inspections.save(in, iver(in), List.of(new Checked(plan(no, sku), "202611", normal, bad, bad == 0 ? null : Map.of("STAIN", bad), 0, 0))); return null; });
        if (bad > 0) {
            long line = jdbc.queryForObject("SELECT l.RECEIPT_INSPECTION_LINE_ID FROM SCM_RECEIPT_INSPECTION_LINE l JOIN SCM_RECEIPT_INSPECTION i ON i.RECEIPT_INSPECTION_ID = l.RECEIPT_INSPECTION_ID WHERE i.INSPECTION_NO = ?", Long.class, in);
            as(() -> inspections.addPhoto(21, in, line, "STAIN", JPG));
        }
        as(() -> inspections.complete(in, iver(in)));
        return in;
    }

    @Test
    @DisplayName("[23] 정정으로 새로 생긴 불량은 사진을 올리기 전에는 매일 검증에 나오고, 결과 통지가 막힌다")
    void correctionNeedsPhoto() {
        String no = confirmed(supplier("LARGE"), 20, 20);
        String rc = receive(no, Map.of(M, 10));
        String in = inspect(no, rc, M, 10, 0);
        long line = jdbc.queryForList(LIVE, Long.class, in, in).getFirst();
        as(() -> inspections.correct(in, "불량을 놓침", List.of(new ReceiptInspectionService.Corrected(line, 7, 3, Map.of("STAIN", 3)))));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_RECEIPT_INSPECTION_LINE l WHERE l.DEFECTIVE_QTY > 0 AND l.DEFECT_PHOTO_JSON IS NULL AND l.RECEIPT_INSPECTION_LINE_ID > ?", Integer.class, line)).isEqualTo(1);
    }

    @Test
    @DisplayName("[23] 두 번에 나눠 받아 처음 입고만 다 검수했을 때, 처음 입고를 검수한 수보다 적게 고치지 못한다 (둘째 입고의 검수 전 수량으로 메워지면 안 됨)")
    void correctBelowInspected() {
        String no = confirmed(supplier("LARGE"), 40, 20);
        String a = receive(no, Map.of(M, 10)), b = receive(no, Map.of(M, 10));
        inspect(no, a, M, 10, 0);
        try {
            as(() -> receipts.correct(a, "잘못 셈", List.of(new ReceiptService.Corrected(plan(no, M), 0))));
        } catch (BusinessException e) { return; }
        String then;
        try { inspect(no, b, M, 10, 0); then = "둘째 입고는 검수됨"; } catch (BusinessException e) { then = "둘째 입고의 10개를 검수할 수 없음: " + e.getMessage(); }
        throw new AssertionError("검수를 마친 10개 입고가 0개로 정정됨. 그 뒤 " + then);
    }

    @Test
    @DisplayName("[23] 취소 까닭이 빈칸뿐이면 입고, 검수, 발주 변경 모두 받지 않는다")
    void blankReasons() {
        String no = confirmed(supplier("LARGE"), 20, 20);
        String rc = as(() -> receipts.register(ICH, plans(no), null, null, null));
        code(() -> { receipts.cancel(rc, ver(rc), "  "); return null; }, ErrorCode.RECEIPT_INPUT_INVALID);
        assertThatRejected(() -> changes.register(WRITER, no, new ChangeForm("ORDER_CANCELED", " ", "SUPPLIER", NOW.minusHours(1), null, null, List.of())));
    }

    private static void assertThatRejected(Callable<?> c) {
        try { as(c); } catch (BusinessException e) { return; }
        throw new AssertionError("거절되지 않음");
    }

    @Test
    @DisplayName("[23] 한 발주에서 입고 등록·완료, 두 검수의 저장·완료, 입고 정정, 잔량 취소의 결재를 여섯이 함께 해도 교착이 없고 끝난 뒤 수가 맞는다 (8번)")
    void storm() throws Exception {
        for (int round = 0; round < 8; round++) {
            String no = confirmed(supplier("LARGE"), 60, 60);
            String a = receive(no, Map.of(M, 20)), b = receive(no, Map.of(L, 20));
            String ia = as(() -> inspections.register(a, null, null)), ib = as(() -> inspections.register(a, null, null));
            long cut = ready(no, new ChangeForm("REMAINDER_CANCELED", "남은 수량은 만들지 않음", "SUPPLIER", NOW.minusHours(1), null, null, List.of(new LineChange(2, null, dec(30), null))));
            ExecutorService ex = Executors.newFixedThreadPool(6);
            java.util.Queue<String> bad = new java.util.concurrent.ConcurrentLinkedQueue<>();
            java.util.concurrent.CyclicBarrier go = new java.util.concurrent.CyclicBarrier(6);
            List<Callable<?>> work = List.of(
                    () -> receive(no, Map.of(M, 25)),
                    () -> receive(no, Map.of(L, 25)),
                    () -> { inspections.save(ia, iver(ia), List.of(new Checked(plan(no, M), "202611", 12, 0, null, 0, 0))); return inspections.complete(ia, iver(ia)); },
                    () -> { inspections.save(ib, iver(ib), List.of(new Checked(plan(no, M), "202610", 12, 0, null, 0, 0))); return inspections.complete(ib, iver(ib)); },
                    () -> receipts.correct(b, "잘못 셈", List.of(new ReceiptService.Corrected(plan(no, L), 18))),
                    () -> { changes.approve(APPROVER, cut); return null; });
            try {
                List<Future<?>> fs = new ArrayList<>();
                for (Callable<?> w : work) fs.add(ex.submit(() -> {
                    go.await(10, TimeUnit.SECONDS);
                    try { as(w); } catch (BusinessException e) { /* 겹쳐서 거절되는 것은 정상 */ } catch (RuntimeException e) { bad.add(String.valueOf(e)); }
                    return null;
                }));
                for (Future<?> f : fs) f.get(60, TimeUnit.SECONDS);
            } finally { ex.shutdownNow(); }
            assertThat(bad).as(round + "번째").isEmpty();
            assertThat(jdbc.queryForObject("SELECT INSPECTED_NORMAL_QTY FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", Integer.class, plan(no, M))).as("12개씩 두 검수 가운데 하나만").isEqualTo(12);
            assertConsistent(no);
        }
    }

    // ---------------------------------------------------------------- 도우미

    private long supplier(String size) {
        String cd = "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        long id = as(() -> suppliers.create(WRITER, null, new NewVendor(cd, "한빛어패럴 " + cd, null, null, null, null), new Terms(true, false, false, true, "KR", "RECEIPT_BASED", 30, "FOB", "한빛나", null, size,
                LocalDate.of(2026, 11, 1), null, 30, 50, 100, null, null, null), List.of(new Contact("한빛담당", "영업", "01012345678", "a@example.com"))));
        as(() -> { suppliers.changeTradeStatus(id, sver(id), "ACTIVE", "검토를 마침", null); return null; });
        return id;
    }

    private OrderForm form(long sp, int m, int l, long price) {
        return new OrderForm(sp, styleNo, "FOB", "KR", null, LocalDate.of(2026, 12, 20), ICH, null, null, List.of(new LineForm(M, null, dec(m), dec(price)), new LineForm(L, null, dec(l), dec(price))),
                terms("불량 1장당 단가"), null, null, null, null, null);
    }

    private static TermsForm terms(String deduction) {
        return new TermsForm("도착 뒤 10일 안에 전수 검사", "검수 완료 뒤 30일 안에 계좌 이체", List.of(new Deduction("DEFECT", deduction)), "NOT_LINKED_AGREED", "단기 발주", null, "EMAIL", "SEAL");
    }

    private static OrderForm with(OrderForm f, String type, String currency, String incoterms, BigDecimal prepay, Long plan) {
        return new OrderForm(f.supplierVendorId(), f.styleNo(), f.productionMethodCd(), f.manufacturingCountryCd(), null, f.dueDt(), f.deliveryWarehouseId(), null, null, f.lines(), f.terms(), type, currency, incoterms, prepay, plan);
    }

    private static OrderForm lines(OrderForm f, LineForm... l) {
        return new OrderForm(f.supplierVendorId(), f.styleNo(), f.productionMethodCd(), f.manufacturingCountryCd(), null, f.dueDt(), f.deliveryWarehouseId(), null, null, Arrays.asList(l), f.terms(), null, null, null, null, null);
    }

    private String confirmed(long sp, int m, int l) {
        String no = as(() -> orders.create(WRITER, form(sp, m, l, 38000)));
        as(() -> { orders.putFile(WRITER, no, PDF); return null; });
        as(() -> { orders.submit(WRITER, no, over(no)); return null; });
        as(() -> { orders.confirm(APPROVER, no, over(no)); return null; });
        return no;
    }

    /** 합의까지 마친 변경 */
    private long ready(String no, ChangeForm f) {
        long id = as(() -> changes.register(WRITER, no, f));
        as(() -> { changes.putFile(WRITER, id, PDF); changes.agree(id, NOW); return null; });
        return id;
    }

    private void change(String no, ChangeForm f) {
        long id = ready(no, f);
        as(() -> { changes.approve(APPROVER, id); return null; });
    }

    /** 등록부터 완료까지 */
    private String receive(String no, Map<Long, Integer> qty) {
        String rc = as(() -> receipts.register(ICH, qty.keySet().stream().map(s -> plan(no, s)).toList(), null, null, null));
        as(() -> { receipts.arrive(rc, ver(rc), NOW.minusHours(1), null, null); return null; });
        count(rc, qty);
        as(() -> receipts.complete(rc, ver(rc), null, null));
        return rc;
    }

    private void count(String rc, Map<Long, Integer> qty) {
        as(() -> { receipts.count(rc, ver(rc), qty.entrySet().stream().map(e -> new Counted(line(rc, e.getKey()), e.getValue())).toList(), null); return null; });
    }

    private Object sell() {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("이서연", "01055556666", "06236", "서울특별시 강남구 테헤란로 152", null, "101동 1001호", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> ls = List.of(new OrderCreateRequest.Line(M, 1));
        long amt = sales.quote(1, SalesChannel.APP, new OrderCreateService.QuoteRequest("BUY_NOW", ls)).paymentAmt();
        return sales.create(1, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", ls, amt, ad, "TERMS-2026-11")).orderNo();
    }

    /** 발주 = 예정 + 취소, 예정의 입고 = 입고 줄 = 원장, 발주 줄의 입고 = 예정의 입고, 현재고의 변화 = 이번 원장 합계 */
    private void assertConsistent(String no) {
        for (String rule : com.shop.sourcing.service.SourcingDailyCheckService.RULES)
            assertThat(checks.check(rule, 10, NOW.minusDays(10))).as("매일 검증 %s", rule).isEmpty();
        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT l.ORDER_QTY - l.CANCELED_QTY AS EFFECTIVE, l.RECEIVED_QTY AS LINE_RECEIVED, p.PLANNED_QTY, p.INBOUND_PLAN_STATUS_CD, p.RECEIVED_QTY, p.INSPECTED_NORMAL_QTY + p.INSPECTED_DEFECTIVE_QTY AS INSPECTED,
                       (SELECT COALESCE(SUM(x.RECEIVED_QTY), 0) FROM SCM_RECEIPT_LINE x JOIN SCM_RECEIPT r ON r.RECEIPT_ID = x.RECEIPT_ID WHERE x.INBOUND_PLAN_ID = p.INBOUND_PLAN_ID AND r.WORK_STATUS_CD = 'COMPLETED') AS RECEIPT_LINES,
                       (SELECT COALESCE(SUM(g.INSPECTION_PENDING_DELTA_QTY), 0) FROM INV_STOCK_LEDGER g WHERE g.INBOUND_PLAN_ID = p.INBOUND_PLAN_ID AND g.STOCK_LEDGER_REASON_CD = 'PRODUCTION_INBOUND') AS LEDGER_IN,
                       (SELECT COALESCE(SUM(g.NORMAL_DELTA_QTY + g.DEFECTIVE_DELTA_QTY), 0) FROM INV_STOCK_LEDGER g WHERE g.INBOUND_PLAN_ID = p.INBOUND_PLAN_ID AND g.STOCK_LEDGER_REASON_CD = 'INBOUND_INSPECTION') AS LEDGER_INSPECTED,
                       (SELECT COALESCE(SUM(d.RECEIVED_QTY), 0) FROM SCM_DELIVERY_RECEIPT d WHERE d.INBOUND_PLAN_ID = p.INBOUND_PLAN_ID) AS DELIVERY_RECEIPTS
                  FROM SCM_PURCHASE_ORDER o JOIN SCM_PURCHASE_ORDER_LINE l ON l.PURCHASE_ORDER_ID = o.PURCHASE_ORDER_ID JOIN INV_INBOUND_PLAN p ON p.PURCHASE_ORDER_LINE_ID = l.PURCHASE_ORDER_LINE_ID
                 WHERE o.PURCHASE_ORDER_NO = ?""", no)) {
            if (!"CANCELED".equals(r.get("INBOUND_PLAN_STATUS_CD"))) assertThat(n(r, "PLANNED_QTY")).as("발주 = 예정 + 취소 %s", r).isEqualTo(n(r, "EFFECTIVE"));
            assertThat(List.of(n(r, "LINE_RECEIVED"), n(r, "RECEIPT_LINES"), n(r, "LEDGER_IN"), n(r, "DELIVERY_RECEIPTS"))).as("받은 수량 %s", r).containsOnly(n(r, "RECEIVED_QTY"));
            assertThat(n(r, "LEDGER_INSPECTED")).as("검수 수량 %s", r).isEqualTo(n(r, "INSPECTED"));
        }
        for (Map<String, Object> s : savedStocks) {
            Map<String, Object> d = jdbc.queryForMap("SELECT s.NORMAL_QTY, s.DEFECTIVE_QTY, s.INSPECTION_PENDING_QTY, COALESCE(SUM(g.NORMAL_DELTA_QTY), 0) AS N, COALESCE(SUM(g.DEFECTIVE_DELTA_QTY), 0) AS D, COALESCE(SUM(g.INSPECTION_PENDING_DELTA_QTY), 0) AS P"
                    + " FROM INV_STOCK s LEFT JOIN INV_STOCK_LEDGER g ON g.STOCK_ID = s.STOCK_ID AND g.STOCK_LEDGER_ID > ? WHERE s.STOCK_ID = ? GROUP BY s.STOCK_ID", maxLedger, s.get("STOCK_ID"));
            assertThat(List.of(n(d, "NORMAL_QTY") - n(s, "NORMAL_QTY"), n(d, "DEFECTIVE_QTY") - n(s, "DEFECTIVE_QTY"), n(d, "INSPECTION_PENDING_QTY") - n(s, "INSPECTION_PENDING_QTY")))
                    .as("현재고 = 원장 %s", s.get("STOCK_ID")).isEqualTo(List.of(n(d, "N"), n(d, "D"), n(d, "P")));
        }
    }

    private static long n(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    private static BigDecimal dec(long v) { return BigDecimal.valueOf(v); }

    private int[] stock(long sku) {
        Map<String, Object> s = jdbc.queryForMap("SELECT NORMAL_QTY, DEFECTIVE_QTY, INSPECTION_PENDING_QTY FROM INV_STOCK WHERE SKU_ID = ? AND WAREHOUSE_ID = 1", sku);
        return new int[]{(int) n(s, "NORMAL_QTY"), (int) n(s, "DEFECTIVE_QTY"), (int) n(s, "INSPECTION_PENDING_QTY")};
    }

    private long plan(String no, long sku) {
        return jdbc.queryForObject("SELECT p.INBOUND_PLAN_ID FROM INV_INBOUND_PLAN p JOIN SCM_PURCHASE_ORDER_LINE l ON l.PURCHASE_ORDER_LINE_ID = p.PURCHASE_ORDER_LINE_ID JOIN SCM_PURCHASE_ORDER o ON o.PURCHASE_ORDER_ID = l.PURCHASE_ORDER_ID"
                + " WHERE o.PURCHASE_ORDER_NO = ? AND l.SKU_ID = ?", Long.class, no, sku);
    }

    private List<Long> plans(String no) { return new ArrayList<>(List.of(plan(no, M), plan(no, L))); }

    private long line(String rc, long sku) {
        return jdbc.queryForObject("SELECT l.RECEIPT_LINE_ID FROM SCM_RECEIPT_LINE l JOIN SCM_RECEIPT r ON r.RECEIPT_ID = l.RECEIPT_ID WHERE r.RECEIPT_NO = ? AND l.SKU_ID = ? AND l.RECEIPT_LINE_HANDLING_CD = 'RECEIVE'", Long.class, rc, sku);
    }

    private long pending(String rc, long sku) {
        return jdbc.queryForObject("SELECT l.RECEIPT_LINE_ID FROM SCM_RECEIPT_LINE l JOIN SCM_RECEIPT r ON r.RECEIPT_ID = l.RECEIPT_ID WHERE r.RECEIPT_NO = ? AND l.SKU_ID = ? AND l.RECEIPT_LINE_HANDLING_CD = 'PENDING'", Long.class, rc, sku);
    }

    private String status(String no) { return jdbc.queryForObject("SELECT PURCHASE_ORDER_STATUS_CD FROM SCM_PURCHASE_ORDER WHERE PURCHASE_ORDER_NO = ?", String.class, no); }

    private long over(String no) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_PURCHASE_ORDER WHERE PURCHASE_ORDER_NO = ?", Long.class, no); }

    private long ver(String rc) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_RECEIPT WHERE RECEIPT_NO = ?", Long.class, rc); }

    private long iver(String in) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_RECEIPT_INSPECTION WHERE INSPECTION_NO = ?", Long.class, in); }

    private long sver(long sp) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_SUPPLIER WHERE EXTERNAL_VENDOR_ID = ?", Long.class, sp); }

    private long max(String col, String table) { return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class); }

    private static <T> T as(Callable<T> c) {
        return ActorContext.callAs(Actor.admin(21), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static BusinessException code(Callable<?> c, ErrorCode code) {
        try {
            as(c);
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return e;
        }
        throw new AssertionError("거절되지 않음: " + code);
    }

    /** 둘을 동시에. 업무 거절은 오류 코드로 돌려주고, 교착 같은 다른 예외는 그대로 던진다 */
    private static List<Object> both(Callable<?> a, Callable<?> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> f = new ArrayList<>();
            for (Callable<?> c : List.of(a, b)) f.add(ex.submit(() -> {
                go.await();
                try {
                    Object v = as(c);
                    return v == null ? "NULL" : v;
                } catch (BusinessException e) {
                    return e.code();
                }
            }));
            go.countDown();
            return List.of(f.get(0).get(60, TimeUnit.SECONDS), f.get(1).get(60, TimeUnit.SECONDS));
        } finally {
            ex.shutdownNow();
        }
    }
}
