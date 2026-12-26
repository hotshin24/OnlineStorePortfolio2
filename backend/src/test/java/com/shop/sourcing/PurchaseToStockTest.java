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
@Import({com.shop.fixtures.DomainEvidenceConfiguration.class, TestcontainersConfiguration.class, NotificationInsertHook.class, PurchaseToStockTest.FixedClock.class})
class PurchaseToStockTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long WRITER = 7, APPROVER = 1, M = 1, L = 2, ICH = 1;
    // 근거: C34-041·C34-049 — 정상 증빙은 공용 정제 고정점 자료로 올리고 재조회 바이트를 비교한다.
    static final byte[] PDF = com.shop.fixtures.DomainEvidenceConfiguration.document();
    static final byte[] JPG = com.shop.fixtures.DomainEvidenceConfiguration.photo();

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

    // ---------------------------------------------------------------- 처음부터 끝까지

    @Test
    @DisplayName("1·2·3·4: 100장과 80장 발주 → 100장·78장 도착 → 검수(불량 3) → 남은 2장 취소 → 발주 입고 완료. 정상 97·78, 검수 대기 0, 원장 = 현재고")
    void endToEnd() {
        long sp = supplier("SME");
        int[] m0 = stock(M), l0 = stock(L);
        String no = confirmed(sp, 100, 80);
        List<Long> plans = plans(no);
        assertThat(jdbc.queryForList("SELECT PLANNED_QTY FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID > ? ORDER BY INBOUND_PLAN_ID", Integer.class, maxPlan)).containsExactlyInAnyOrder(100, 80);

        String rc = as(() -> receipts.register(ICH, plans, LocalDate.of(2026, 12, 6), null, null));
        as(() -> { receipts.arrive(rc, ver(rc), NOW.minusHours(3), 9, "6812345"); return null; });
        count(rc, Map.of(M, 100, L, 78));
        // 하도급 적용 발주는 수령증명서가 없으면 완료되지 않는다
        code(() -> receipts.complete(rc, ver(rc), null, null), ErrorCode.RECEIPT_INPUT_INVALID);
        assertThat(as(() -> receipts.complete(rc, ver(rc), NOW.minusHours(2), PDF))).isTrue();
        assertThat(as(() -> receipts.complete(rc, 0, NOW.minusHours(2), PDF))).as("두 번 눌러도 한 번").isFalse();
        assertThat(stock(M)).containsExactly(m0[0], m0[1], m0[2] + 100);   // 검수 대기만 늘고 아직 팔리지 않는다
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_DELIVERY_RECEIPT WHERE RECEIPT_ID > ? AND SUBCONTRACT_ACT_APPLIED_YN = 'Y' AND RECEIPT_CERTIFICATE_ISSUED_AT IS NOT NULL", Integer.class, maxReceipt)).isEqualTo(2);

        String in = as(() -> inspections.register(rc, null, null));
        as(() -> {
            inspections.save(in, iver(in), List.of(new Checked(plan(no, M), "202611", 97, 3, Map.of("STAIN", 1, "HARDWARE", 2), 5, 0), new Checked(plan(no, L), "202611", 78, 0, null, 0, 0)));
            return null;
        });
        code(() -> inspections.complete(in, iver(in)), ErrorCode.RECEIPT_STATE_CONFLICT);   // 불량 사진이 없다
        long bad = jdbc.queryForObject("SELECT RECEIPT_INSPECTION_LINE_ID FROM SCM_RECEIPT_INSPECTION_LINE WHERE DEFECTIVE_QTY = 3 AND RECEIPT_INSPECTION_ID = (SELECT MAX(RECEIPT_INSPECTION_ID) FROM SCM_RECEIPT_INSPECTION)", Long.class);
        as(() -> inspections.addPhoto(21, in, bad, "STAIN", JPG));
        assertThat(as(() -> inspections.complete(in, iver(in)))).isTrue();
        assertThat(as(() -> inspections.complete(in, 0))).isFalse();
        assertThat(stock(M)).containsExactly(m0[0] + 97, m0[1] + 3, m0[2]);
        assertThat(stock(L)).containsExactly(l0[0] + 78, l0[1], l0[2]);

        // 검사 결과 통지 (하도급법 9조 2항)
        as(() -> { inspections.notifyResult(rc, NOW, PDF); return null; });
        assertThat(jdbc.queryForList("SELECT INSPECTION_RESULT_CD FROM SCM_DELIVERY_RECEIPT WHERE RECEIPT_ID > ? ORDER BY RECEIVED_QTY", String.class, maxReceipt)).containsExactly("PASSED", "PARTIAL_FAILED");
        assertThat(((Map<?, ?>) as(() -> receiptQueries.receipt(rc, true, true)).get("actions")).get("correct")).as("알린 뒤에는 정정 불가").isNotNull();

        assertThat(status(no)).isEqualTo("CONFIRMED");
        change(no, new ChangeForm("REMAINDER_CANCELED", "2장은 만들지 않기로 함", "SUPPLIER", NOW.minusHours(1), null, null, List.of(new LineChange(2, null, dec(2), null))));
        assertThat(status(no)).isEqualTo("RECEIVED");
        assertConsistent(no);
        assertThat(jdbc.queryForObject("SELECT PLANNED_TOTAL_AMT FROM SCM_PURCHASE_ORDER WHERE PURCHASE_ORDER_NO = ?", BigDecimal.class, no)).isEqualByComparingTo("6764000");   // 38,000 × 178
        Map<String, Object> d = queries.order(no, WRITER, true, false);
        assertThat(d).containsEntry("purchaseOrderStatusCd", "RECEIVED");
        assertThat((List<?>) d.get("documents")).hasSize(2);
    }

    // ---------------------------------------------------------------- 발주

    @Test
    @DisplayName("9·13·17: 내가 쓴 발주는 확정하지 못하고, 다른 사람은 고치지 못하며, 결재를 올리면 아무도 고치지 못한다. 돌려보내면 까닭이 남고 다시 고칠 수 있다")
    void approvalRules() {
        long sp = supplier("SME");
        String no = as(() -> orders.create(WRITER, form(sp, 100, 80, 38000)));
        code(() -> { orders.submit(WRITER, no, over(no)); return null; }, ErrorCode.PURCHASE_ORDER_TERMS_MISSING);   // 발주서 파일이 없다
        code(() -> { orders.edit(APPROVER, no, over(no), form(sp, 100, 80, 1)); return null; }, ErrorCode.PURCHASE_ORDER_NOT_WRITER);
        code(() -> { orders.putFile(APPROVER, no, PDF); return null; }, ErrorCode.PURCHASE_ORDER_NOT_WRITER);
        as(() -> { orders.putFile(WRITER, no, PDF); return null; });
        as(() -> { orders.submit(WRITER, no, over(no)); return null; });
        code(() -> { orders.edit(WRITER, no, over(no), form(sp, 100, 80, 1)); return null; }, ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);
        code(() -> { orders.putFile(WRITER, no, PDF); return null; }, ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);
        code(() -> { orders.confirm(WRITER, no, over(no)); return null; }, ErrorCode.PURCHASE_ORDER_SELF_APPROVAL);
        as(() -> { orders.sendBack(APPROVER, no, over(no), "납기를 다시 확인해 주세요"); return null; });
        assertThat(queries.order(no, WRITER, true, false)).containsEntry("returnedReasonCn", "납기를 다시 확인해 주세요");
        as(() -> { orders.edit(WRITER, no, over(no), form(sp, 90, 80, 38000)); return null; });
        as(() -> { orders.submit(WRITER, no, over(no)); return null; });
        as(() -> { orders.confirm(APPROVER, no, over(no)); return null; });
        assertThat(status(no)).isEqualTo("CONFIRMED");
        // 발급한 판의 조건은 고치지 못한다
        code(() -> { orders.edit(WRITER, no, over(no), form(sp, 1, 1, 1)); return null; }, ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);
        assertThat(jdbc.queryForObject("SELECT CREATED_BY FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID > ? LIMIT 1", String.class, maxPlan)).isNotNull();
    }

    @Test
    @DisplayName("11·12: 꺼 둔 값(자재 발주, 임가공, 선급)과 열리지 않은 생산 계획은 거절, 원화의 해외 인도와 계획 없는 외화도 거절. 고시에 없는 제조국, 거래 중이 아닌 협력사, 소수 수량, 다른 상품의 사이즈도 거절")
    void notOpened() {
        long sp = supplier("SME");
        OrderForm f = form(sp, 10, 10, 1000);
        for (OrderForm x : List.of(with(f, "MATERIAL", null, null, null, null), with(f, null, null, null, dec(10), null)))
            code(() -> orders.create(WRITER, x), ErrorCode.PURCHASE_ORDER_NOT_OPENED);
        code(() -> orders.create(WRITER, with(f, null, null, null, null, 5L)), ErrorCode.PRODUCTION_PLAN_INPUT_INVALID);   // 생산 계획은 28번이 열었다. 없는 계획은 거절
        for (OrderForm x : List.of(with(f, null, "USD", null, null, null), with(f, null, null, "FOB", null, null))) code(() -> orders.create(WRITER, x), ErrorCode.PURCHASE_ORDER_INPUT_INVALID);
        code(() -> orders.create(WRITER, new OrderForm(sp, styleNo, "CMT", "KR", null, f.dueDt(), ICH, null, null, f.lines(), f.terms(), null, null, null, null, null)), ErrorCode.PURCHASE_ORDER_NOT_OPENED);
        code(() -> orders.create(WRITER, lines(f, new LineForm(M, null, new BigDecimal("100.5"), dec(1000)))), ErrorCode.PURCHASE_ORDER_INPUT_INVALID);
        code(() -> orders.create(WRITER, lines(f, new LineForm(4L, null, dec(1), dec(1000)))), ErrorCode.PURCHASE_ORDER_INPUT_INVALID);
        code(() -> orders.create(WRITER, lines(f, new LineForm(M, null, dec(1), dec(1000)), new LineForm(M, null, dec(1), dec(1000)))), ErrorCode.PURCHASE_ORDER_INPUT_INVALID);

        OrderForm vn = new OrderForm(sp, styleNo, "FOB", "VN", null, f.dueDt(), ICH, null, null, f.lines(), f.terms(), null, null, null, null, null);
        String no = as(() -> orders.create(WRITER, vn));
        as(() -> { orders.putFile(WRITER, no, PDF); orders.submit(WRITER, no, over(no)); return null; });
        code(() -> { orders.confirm(APPROVER, no, over(no)); return null; }, ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);
        assertThat(max("INBOUND_PLAN_ID", "INV_INBOUND_PLAN")).as("막힌 확정은 아무것도 남기지 않는다").isEqualTo(maxPlan);

        as(() -> { suppliers.changeTradeStatus(sp, sver(sp), "NEW_ORDER_HOLD", "품질 문제", null); return null; });
        code(() -> orders.create(WRITER, f), ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);
    }

    @Test
    @DisplayName("14·16·17: 변경은 올린 사람이 결재하지 못하고 합의가 있어야 한다. 반영하면 새 판이 발급되고 앞 판의 조건은 그대로 남는다. 하도급 발주의 단가는 내리지 못한다")
    void changeKeepsOldTerms() {
        long sp = supplier("SME");
        String no = confirmed(sp, 100, 80);
        String before = jdbc.queryForObject("SELECT CAST(DEDUCTION_CONDITION_JSON AS CHAR) FROM SCM_PURCHASE_ORDER_DOCUMENT WHERE PURCHASE_ORDER_ID > ? AND DOCUMENT_VER = 1", String.class, maxOrder);
        code(() -> changes.register(WRITER, no, new ChangeForm("PRICE_CHANGE", "단가 인하", "COMPANY", NOW, null, null, List.of(new LineChange(1, null, null, dec(37000))))), ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);
        code(() -> changes.register(WRITER, no, new ChangeForm("DUE_CHANGE", "늦어짐", "SUPPLIER", NOW, LocalDate.of(2027, 2, 1), null, null)), ErrorCode.PURCHASE_ORDER_INPUT_INVALID);   // 지연 까닭이 없다

        long id = as(() -> changes.register(WRITER, no, new ChangeForm("PRICE_CHANGE", "원단값 인상", "SUPPLIER", NOW.minusDays(1), null, null, List.of(new LineChange(1, null, null, dec(41000))))));
        code(() -> { changes.edit(APPROVER, id, null, terms("단가의 90%")); return null; }, ErrorCode.PURCHASE_ORDER_NOT_WRITER);
        as(() -> { changes.edit(WRITER, id, null, terms("단가의 80%")); changes.putFile(WRITER, id, PDF); return null; });
        code(() -> { changes.approve(APPROVER, id); return null; }, ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);   // 합의 전
        as(() -> { changes.agree(id, NOW); return null; });
        code(() -> { changes.edit(WRITER, id, null, terms("단가의 10%")); return null; }, ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);   // 합의한 뒤에는 못 고친다
        code(() -> { changes.approve(WRITER, id); return null; }, ErrorCode.PURCHASE_ORDER_SELF_APPROVAL);
        as(() -> { changes.approve(APPROVER, id); return null; });

        assertThat(jdbc.queryForList("SELECT DOCUMENT_STATUS_CD FROM SCM_PURCHASE_ORDER_DOCUMENT WHERE PURCHASE_ORDER_ID > ? ORDER BY DOCUMENT_VER", String.class, maxOrder)).containsExactly("SUPERSEDED", "ISSUED");
        assertThat(jdbc.queryForObject("SELECT CAST(DEDUCTION_CONDITION_JSON AS CHAR) FROM SCM_PURCHASE_ORDER_DOCUMENT WHERE PURCHASE_ORDER_ID > ? AND DOCUMENT_VER = 1", String.class, maxOrder)).isEqualTo(before).doesNotContain("80%");
        assertThat(jdbc.queryForObject("SELECT CAST(DEDUCTION_CONDITION_JSON AS CHAR) FROM SCM_PURCHASE_ORDER_DOCUMENT WHERE PURCHASE_ORDER_ID > ? AND DOCUMENT_VER = 2", String.class, maxOrder)).contains("80%");
        assertThat(jdbc.queryForObject("SELECT AMOUNT_CHANGE_AMT FROM SCM_PURCHASE_ORDER_CHANGE WHERE PURCHASE_ORDER_CHANGE_ID = ?", BigDecimal.class, id)).isEqualByComparingTo("300000");
        // 앞 판에는 서명 일시도 더 적지 못한다
        code(() -> { orders.sign(no, 1, NOW, null, null, null); return null; }, ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);
        as(() -> { orders.sign(no, 2, NOW, NOW, null, null); return null; });
        code(() -> { orders.sign(no, 2, NOW.minusDays(1), NOW, null, null); return null; }, ErrorCode.PURCHASE_ORDER_INPUT_INVALID);   // 고치려면 까닭
    }

    @Test
    @DisplayName("15: 같은 발주의 두 변경을 동시에 반영하면 하나만 된다. 발급된 판은 하나, 수량은 한 번만 바뀐다")
    void concurrentChanges() throws Exception {
        long sp = supplier("LARGE");
        String no = confirmed(sp, 100, 80);
        long a = ready(no, new ChangeForm("QTY_CHANGE", "10장 더", "COMPANY", NOW, null, null, List.of(new LineChange(1, dec(110), null, null))));
        long b = ready(no, new ChangeForm("QTY_CHANGE", "20장 더", "COMPANY", NOW, null, null, List.of(new LineChange(1, dec(120), null, null))));
        List<Object> r = both(() -> { changes.approve(APPROVER, a); return "OK"; }, () -> { changes.approve(APPROVER, b); return "OK"; });
        assertThat(r).containsExactlyInAnyOrder("OK", ErrorCode.PURCHASE_ORDER_CHANGE_STALE);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_PURCHASE_ORDER_DOCUMENT WHERE PURCHASE_ORDER_ID > ? AND DOCUMENT_STATUS_CD = 'ISSUED'", Integer.class, maxOrder)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT PLANNED_QTY FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", Integer.class, plan(no, M))).isIn(110, 120);
        assertConsistent(no);
    }

    // ---------------------------------------------------------------- 입고

    @Test
    @DisplayName("18·19·5: 같은 예정의 입고 등록이 동시에 오면 하나만 되고, 40장 뒤에 60장이 또 와도 합계 100. 완료를 동시에 눌러도 한 번만 반영된다")
    void splitArrivals() throws Exception {
        long sp = supplier("LARGE");
        int[] m0 = stock(M);
        String no = confirmed(sp, 100, 80);
        List<Long> one = List.of(plan(no, M));
        List<Object> r = both(() -> receipts.register(ICH, one, null, null, null), () -> receipts.register(ICH, one, null, null, null));
        assertThat(r).filteredOn(x -> x == ErrorCode.RECEIPT_ALREADY_OPEN).hasSize(1);
        String first = (String) r.stream().filter(String.class::isInstance).findFirst().orElseThrow();
        as(() -> { receipts.arrive(first, ver(first), NOW.minusHours(5), null, null); return null; });
        count(first, Map.of(M, 40));
        long v = ver(first);
        List<Object> done = both(() -> receipts.complete(first, v, null, null), () -> receipts.complete(first, v, null, null));
        assertThat(done).containsExactlyInAnyOrder(true, false);
        assertThat(stock(M)[2]).isEqualTo(m0[2] + 40);
        receive(no, Map.of(M, 60));
        assertThat(stock(M)[2]).isEqualTo(m0[2] + 100);
        assertThat(jdbc.queryForObject("SELECT INBOUND_PLAN_STATUS_CD FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", String.class, plan(no, M))).isEqualTo("COMPLETED");
        assertConsistent(no);
    }

    @Test
    @DisplayName("더 온 물건: 105장이 오면 100장만 받고 5장은 처리 대기. 초과분 수락을 결재한 다음에만 받는다. 발주에 없는 상품은 돌려보내기만 된다")
    void overDelivery() {
        long sp = supplier("LARGE");
        int[] m0 = stock(M);
        String no = confirmed(sp, 100, 80);
        String rc = as(() -> receipts.register(ICH, plans(no), null, null, null));
        as(() -> { receipts.arrive(rc, ver(rc), NOW.minusHours(1), null, null); return null; });
        as(() -> { receipts.count(rc, ver(rc), List.of(new Counted(line(rc, M), 105), new Counted(line(rc, L), 80)), List.of(new Extra(3, 2))); return null; });
        as(() -> receipts.complete(rc, ver(rc), null, null));
        assertThat(stock(M)[2]).isEqualTo(m0[2] + 100);
        assertThat(status(no)).as("정하지 않은 물건이 있으면 끝나지 않는다").isEqualTo("CONFIRMED");
        long over = pending(rc, M), stranger = pending(rc, 3);
        code(() -> receipts.decide(WRITER, over, true), ErrorCode.RECEIPT_STATE_CONFLICT);
        code(() -> receipts.decide(WRITER, stranger, true), ErrorCode.RECEIPT_STATE_CONFLICT);
        as(() -> receipts.decide(WRITER, stranger, false));
        change(no, new ChangeForm("OVER_DELIVERY_ACCEPTED", "5장도 받음", "COMPANY", NOW, null, null, List.of(new LineChange(1, dec(105), null, null))));
        String rc2 = as(() -> receipts.decide(WRITER, over, true));
        assertThat(stock(M)[2]).as("받기로 해도 완료하기 전에는 늘지 않는다").isEqualTo(m0[2] + 100);
        as(() -> receipts.complete(rc2, ver(rc2), null, null));
        assertThat(stock(M)[2]).isEqualTo(m0[2] + 105);
        assertThat(status(no)).isEqualTo("RECEIVED");
        code(() -> receipts.decide(WRITER, over, false), ErrorCode.RECEIPT_STATE_CONFLICT);
        assertConsistent(no);
    }

    @Test
    @DisplayName("단가 변경을 올린 뒤 40장이 들어오면 금액 증감이 달라져 결재를 거절한다 (23번이 찾음). 새로 올리면 60장만 새 단가")
    void priceChangeStaleAfterReceipt() {
        long sp = supplier("LARGE");
        String no = confirmed(sp, 100, 80);
        long old = ready(no, new ChangeForm("PRICE_CHANGE", "원단값 인상", "SUPPLIER", NOW, null, null, List.of(new LineChange(1, null, null, dec(40000)))));
        receive(no, Map.of(M, 40));
        code(() -> { changes.approve(APPROVER, old); return null; }, ErrorCode.PURCHASE_ORDER_CHANGE_STALE);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_PURCHASE_ORDER_LINE l JOIN SCM_PURCHASE_ORDER o ON o.PURCHASE_ORDER_ID = l.PURCHASE_ORDER_ID WHERE o.PURCHASE_ORDER_NO = ?", Integer.class, no)).as("되돌려짐").isEqualTo(2);
        as(() -> { changes.reject(APPROVER, old, "수량이 달라짐"); return null; });
        change(no, new ChangeForm("PRICE_CHANGE", "원단값 인상", "SUPPLIER", NOW, null, null, List.of(new LineChange(1, null, null, dec(40000)))));
        assertThat(jdbc.queryForObject("SELECT AMOUNT_CHANGE_AMT FROM SCM_PURCHASE_ORDER_CHANGE WHERE PURCHASE_ORDER_CHANGE_ID > ?", BigDecimal.class, old)).isEqualByComparingTo("120000");
        assertConsistent(no);
    }

    @Test
    @DisplayName("일부를 받은 뒤 단가를 올리면 남은 수량만 새 단가의 새 줄로 옮겨진다. 받은 40장은 옛 단가 그대로이고 남은 60장은 새 줄로 받는다")
    void priceChangeAfterPartialReceipt() {
        long sp = supplier("LARGE");
        String no = confirmed(sp, 100, 80);
        receive(no, Map.of(M, 40));
        change(no, new ChangeForm("PRICE_CHANGE", "원단값 인상", "SUPPLIER", NOW, null, null, List.of(new LineChange(1, null, null, dec(40000)))));
        List<Map<String, Object>> ls = jdbc.queryForList("SELECT l.PURCHASE_ORDER_LINE_SN AS SN, l.SKU_ID, l.ORDER_QTY - l.CANCELED_QTY AS Q, l.RECEIVED_QTY, l.UNIT_PRICE_AMT, l.LINE_AMT, (SELECT MAX(p.INBOUND_PLAN_ID) FROM INV_INBOUND_PLAN p WHERE p.PURCHASE_ORDER_LINE_ID = l.PURCHASE_ORDER_LINE_ID) AS PLAN_ID"
                + " FROM SCM_PURCHASE_ORDER_LINE l JOIN SCM_PURCHASE_ORDER o ON o.PURCHASE_ORDER_ID = l.PURCHASE_ORDER_ID WHERE o.PURCHASE_ORDER_NO = ? AND l.SKU_ID = 1 ORDER BY SN", no);
        assertThat(ls).hasSize(2);
        assertThat(List.of(n(ls.get(0), "Q"), n(ls.get(0), "UNIT_PRICE_AMT"), n(ls.get(0), "LINE_AMT"))).containsExactly(40L, 38000L, 1520000L);
        assertThat(List.of(n(ls.get(1), "SN"), n(ls.get(1), "Q"), n(ls.get(1), "UNIT_PRICE_AMT"), n(ls.get(1), "LINE_AMT"))).containsExactly(3L, 60L, 40000L, 2400000L);
        assertThat(jdbc.queryForObject("SELECT AMOUNT_CHANGE_AMT FROM SCM_PURCHASE_ORDER_CHANGE WHERE PURCHASE_ORDER_ID > ?", BigDecimal.class, maxOrder)).isEqualByComparingTo("120000");
        String rc = as(() -> receipts.register(ICH, List.of(n(ls.get(1), "PLAN_ID")), null, null, null));
        as(() -> { receipts.arrive(rc, ver(rc), NOW.minusHours(1), null, null); return null; });
        count(rc, Map.of(M, 60));
        as(() -> receipts.complete(rc, ver(rc), null, null));
        assertThat(status(no)).isEqualTo("CONFIRMED");
        code(() -> changes.register(WRITER, no, new ChangeForm("PRICE_CHANGE", "또 인상", "SUPPLIER", NOW, null, null, List.of(new LineChange(3, null, null, dec(41000))))), ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);
        assertConsistent(no);
    }

    @Test
    @DisplayName("매입 쪽 연결: 입고·검수·정정이 끝날 때마다 같은 트랜잭션에서 알린다. 받는 쪽이 실패하면 입고도 되돌려진다. 갚을 돈이 남으면 거래를 끝내지 못한다")
    void outcomes() {
        long sp = supplier("LARGE");
        String no = confirmed(sp, 100, 80);
        long pm = plan(no, M);
        int[] m0 = stock(M);
        String bad = as(() -> receipts.register(ICH, List.of(pm), null, null, null));
        as(() -> { receipts.arrive(bad, ver(bad), NOW.minusHours(1), null, null); return null; });
        count(bad, Map.of(M, 40));
        outcomes.fail = new IllegalStateException("매입 원장 실패");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> as(() -> receipts.complete(bad, ver(bad), null, null))).hasMessageContaining("매입 원장 실패");
        assertThat(stock(M)).containsExactly(m0);
        outcomes.fail = null;
        outcomes.calls.clear();
        as(() -> receipts.complete(bad, ver(bad), null, null));
        as(() -> receipts.correct(bad, "잘못 셈", List.of(new Corrected(pm, 38))));
        String in = as(() -> inspections.register(bad, null, null));
        as(() -> { inspections.save(in, iver(in), List.of(new Checked(pm, "202611", 38, 0, null, 0, 0))); return null; });
        as(() -> inspections.complete(in, iver(in)));
        assertThat(outcomes.calls).containsExactly("받음 40 x 38000", "정정 38", "남음 [38]", "남음 [0]");
        assertConsistent(no);

        long idle = supplier("LARGE");
        outcomes.open = "SP2612-0001";
        BusinessException e = code(() -> { suppliers.changeTradeStatus(idle, sver(idle), "TERMINATED", "거래 끝", NOW.toLocalDate()); return null; }, ErrorCode.SUPPLIER_STATE_CONFLICT);
        assertThat(e.properties().toString()).contains("SP2612-0001");
    }

    @Test
    @DisplayName("대체 납품: 업체 반품을 승인한 뒤에만 받고, 발주 수량과 상태는 그대로다. 불량을 내보내면 원장이 줄고 같은 처분은 두 번 안 된다")
    void replacementAndCarryOut() {
        long sp = supplier("LARGE");
        String no = confirmed(sp, 100, 80);
        receive(no, Map.of(M, 100));
        receive(no, Map.of(L, 80));
        assertThat(status(no)).isEqualTo("RECEIVED");
        long pm = plan(no, M);
        String rc = jdbc.queryForObject("SELECT r.RECEIPT_NO FROM SCM_RECEIPT r JOIN SCM_RECEIPT_LINE l ON l.RECEIPT_ID = r.RECEIPT_ID WHERE l.INBOUND_PLAN_ID = ?", String.class, pm);
        String in = as(() -> inspections.register(rc, null, null));
        as(() -> { inspections.save(in, iver(in), List.of(new Checked(pm, "202611", 97, 3, Map.of("STAIN", 3), 0, 0))); return null; });
        long il = jdbc.queryForObject("SELECT MAX(RECEIPT_INSPECTION_LINE_ID) FROM SCM_RECEIPT_INSPECTION_LINE", Long.class);
        as(() -> inspections.addPhoto(21, in, il, null, JPG));
        as(() -> inspections.complete(in, iver(in)));
        long ol = jdbc.queryForObject("SELECT PURCHASE_ORDER_LINE_ID FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", Long.class, pm);

        long rep = as(() -> tx.execute(t -> inbound.createPlans(List.of(new com.shop.inventory.service.ProductionInboundService.NewPlan(ol, M, 3)), ICH, NOW.toLocalDate().plusDays(5), WRITER, NOW).getFirst()));
        jdbc.update("INSERT INTO SCM_VENDOR_RETURN (VENDOR_RETURN_NO, VENDOR_RETURN_STATUS_CD, SUPPLIER_VENDOR_ID, PURCHASE_ORDER_LINE_ID, VENDOR_RETURN_TYPE_CD, FAULT_CD, RETURN_REASON_CN, RETURN_QTY, CURRENCY_CD,"
                + " REPLACEMENT_INBOUND_PLAN_ID, PROCESSED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('VR2612-9001', 'DRAFT', ?, ?, 'RETURN_REPLACE', 'SUPPLIER', '오염', 3, 'KRW', ?, ?, 'ADMIN', '3')", sp, ol, rep, WRITER);
        code(() -> receipts.register(ICH, List.of(rep), null, null, null), ErrorCode.RECEIPT_STATE_CONFLICT);
        jdbc.update("UPDATE SCM_VENDOR_RETURN SET VENDOR_RETURN_STATUS_CD = 'APPROVED', APPROVED_BY_ADMIN_USER_ID = ?, APPROVED_AT = ? WHERE VENDOR_RETURN_NO = 'VR2612-9001'", APPROVER, NOW);

        int[] m0 = stock(M);
        as(() -> tx.execute(t -> inbound.carryOutToSupplier(999_001, M, ICH, 3, NOW)));
        assertThat(stock(M)).containsExactly(m0[0], m0[1] - 3, m0[2]);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> as(() -> tx.execute(t -> inbound.carryOutToSupplier(999_001, M, ICH, 1, NOW)))).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        code(() -> tx.execute(t -> inbound.carryOutToSupplier(999_002, M, ICH, 1_000_000, NOW)), ErrorCode.STOCK_NOT_ENOUGH);

        outcomes.calls.clear();
        String r2 = as(() -> receipts.register(ICH, List.of(rep), null, null, null));
        as(() -> { receipts.arrive(r2, ver(r2), NOW.minusHours(1), null, null); return null; });
        count(r2, Map.of(M, 3));
        as(() -> receipts.complete(r2, ver(r2), null, null));
        assertThat(outcomes.calls).containsExactly("받음 3 x 38000 대체");
        assertThat(status(no)).isEqualTo("RECEIVED");
        assertThat(jdbc.queryForObject("SELECT RECEIVED_QTY FROM SCM_PURCHASE_ORDER_LINE WHERE PURCHASE_ORDER_LINE_ID = ?", BigDecimal.class, ol)).isEqualByComparingTo("100");
        for (String rule : com.shop.sourcing.service.SourcingDailyCheckService.RULES) assertThat(checks.check(rule, 10, NOW.minusDays(10))).as(rule).isEmpty();
    }

    @Test
    @DisplayName("7: 받은 100장을 두 검수가 60장씩 동시에 완료하면 하나는 막힌다")
    void concurrentInspections() throws Exception {
        long sp = supplier("LARGE");
        String no = confirmed(sp, 100, 80);
        int[] m0 = stock(M);
        String rc = receive(no, Map.of(M, 100));
        String a = as(() -> inspections.register(rc, null, null)), b = as(() -> inspections.register(rc, null, null));
        for (String i : List.of(a, b)) as(() -> { inspections.save(i, iver(i), List.of(new Checked(plan(no, M), null, 60, 0, null, 0, 0))); return null; });
        long va = iver(a), vb = iver(b);
        assertThat(both(() -> inspections.complete(a, va), () -> inspections.complete(b, vb))).containsExactlyInAnyOrder(true, ErrorCode.RECEIPT_QTY_EXCEEDED);
        assertThat(stock(M)).containsExactly(m0[0] + 60, m0[1], m0[2] + 40);
        assertConsistent(no);
    }

    @Test
    @DisplayName("8: 발주 취소 반영과 입고 완료가 동시에 오면 하나만 된다. 받은 뒤에는 발주를 통째로 취소하지 못한다")
    void cancelMeetsReceipt() throws Exception {
        long sp = supplier("LARGE");
        String no = confirmed(sp, 100, 80);
        long c = ready(no, new ChangeForm("ORDER_CANCEL", "시즌 취소", "COMPANY", NOW, null, null, null));
        String rc = as(() -> receipts.register(ICH, plans(no), null, null, null));
        as(() -> { receipts.arrive(rc, ver(rc), NOW.minusHours(1), null, null); return null; });
        count(rc, Map.of(M, 100));
        long v = ver(rc);
        List<Object> r = both(() -> { changes.approve(APPROVER, c); return "CANCELED"; }, () -> receipts.complete(rc, v, null, null));
        assertThat(r).contains(true).doesNotContain("CANCELED");   // 끝나지 않은 입고가 있으면 취소가 막힌다
        code(() -> changes.register(WRITER, no, new ChangeForm("ORDER_CANCEL", "시즌 취소", "COMPANY", NOW, null, null, null)), ErrorCode.PURCHASE_ORDER_STATE_CONFLICT);
        assertConsistent(no);

        String none = confirmed(sp, 10, 10);
        change(none, new ChangeForm("ORDER_CANCEL", "시즌 취소", "COMPANY", NOW, null, null, null));
        assertThat(status(none)).isEqualTo("CANCELED");
        assertThat(jdbc.queryForList("SELECT DISTINCT INBOUND_PLAN_STATUS_CD FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID IN (" + plan(none, M) + "," + plan(none, L) + ")", String.class)).containsExactly("CANCELED");
        code(() -> receipts.register(ICH, plans(none), null, null, null), ErrorCode.RECEIPT_STATE_CONFLICT);
    }

    @Test
    @DisplayName("나눠 받은 입고의 정정 (23번이 찾음): 10장씩 두 번 받고 첫 입고만 검수했으면 첫 입고를 0장으로 못 고친다. 둘째 입고는 0장으로 고칠 수 있다")
    void correctionOfSplitReceipt() {
        long sp = supplier("LARGE");
        String no = confirmed(sp, 100, 80);
        long pm = plan(no, M);
        String first = receive(no, Map.of(M, 10)), second = receive(no, Map.of(M, 10));
        String in = as(() -> inspections.register(first, null, null));
        as(() -> { inspections.save(in, iver(in), List.of(new Checked(pm, "202611", 10, 0, null, 0, 0))); return null; });
        as(() -> inspections.complete(in, iver(in)));
        code(() -> receipts.correct(first, "0장", List.of(new Corrected(pm, 0))), ErrorCode.RECEIPT_STATE_CONFLICT);
        code(() -> receipts.correct(first, "9장", List.of(new Corrected(pm, 9))), ErrorCode.RECEIPT_STATE_CONFLICT);
        assertConsistent(no);
        as(() -> receipts.correct(second, "오지 않음", List.of(new Corrected(pm, 0))));
        assertThat(jdbc.queryForObject("SELECT RECEIVED_QTY FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", Integer.class, pm)).isEqualTo(10);
        assertConsistent(no);
    }

    @Test
    @DisplayName("정정: 100장을 98장으로 고치면 원장이 되돌리고 다시 적힌다. 검수한 수량보다 적게는 안 되고, 검수도 정정할 수 있다")
    void corrections() {
        long sp = supplier("LARGE");
        String no = confirmed(sp, 100, 80);
        int[] m0 = stock(M);
        String rc = receive(no, Map.of(M, 100));
        long pm = plan(no, M);
        as(() -> receipts.correct(rc, "2장을 더 셌음", List.of(new Corrected(pm, 98))));
        assertThat(stock(M)[2]).isEqualTo(m0[2] + 98);
        String in = as(() -> inspections.register(rc, null, null));
        as(() -> { inspections.save(in, iver(in), List.of(new Checked(pm, "202611", 98, 0, null, 0, 0))); return null; });
        as(() -> inspections.complete(in, iver(in)));
        code(() -> receipts.correct(rc, "다시", List.of(new Corrected(pm, 97))), ErrorCode.RECEIPT_STATE_CONFLICT);
        long il = jdbc.queryForObject("SELECT MAX(RECEIPT_INSPECTION_LINE_ID) FROM SCM_RECEIPT_INSPECTION_LINE", Long.class);
        as(() -> inspections.correct(in, "불량 1장을 놓침", List.of(new ReceiptInspectionService.Corrected(il, 97, 1, Map.of("SEWING", 1)))));
        assertThat(stock(M)).containsExactly(m0[0] + 97, m0[1] + 1, m0[2]);
        code(() -> { inspections.notifyResult(rc, NOW, PDF); return null; }, ErrorCode.RECEIPT_STATE_CONFLICT);   // 새 불량의 사진이 없다
        assertThat(checks.check("DEFECT_PHOTO", 10, NOW)).hasSize(1);
        Map<String, Object> fixed = jdbc.queryForMap("SELECT i.INSPECTION_NO, il.RECEIPT_INSPECTION_LINE_ID AS ID FROM SCM_RECEIPT_INSPECTION_LINE il JOIN SCM_RECEIPT_INSPECTION i ON i.RECEIPT_INSPECTION_ID = il.RECEIPT_INSPECTION_ID ORDER BY il.RECEIPT_INSPECTION_LINE_ID DESC LIMIT 1");
        as(() -> inspections.addPhoto(21, (String) fixed.get("INSPECTION_NO"), n(fixed, "ID"), "SEWING", JPG));
        code(() -> inspections.correct(in, "또", List.of(new ReceiptInspectionService.Corrected(il, 98, 0, null))), ErrorCode.RECEIPT_STATE_CONFLICT);   // 이미 정정한 줄
        assertConsistent(no);
    }

    @Test
    @DisplayName("10: 입고 완료와 고객 주문이 같은 SKU로 동시에 와도 교착 없이 둘 다 끝난다")
    void receiptMeetsSale() throws Exception {
        long sp = supplier("LARGE");
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 50, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?), SOLD_OUT_AT = NULL WHERE SKU_ID = 1 AND WAREHOUSE_ID = 1", NOW.minusDays(3));
        int[] m0 = stock(M);
        for (int n = 0; n < 5; n++) {
            String no = confirmed(sp, 10, 10);
            String rc = as(() -> receipts.register(ICH, plans(no), null, null, null));
            as(() -> { receipts.arrive(rc, ver(rc), NOW.minusHours(1), null, null); return null; });
            count(rc, Map.of(M, 10));
            long v = ver(rc);
            List<Object> r = both(() -> receipts.complete(rc, v, null, null), this::sell);
            assertThat(r).contains(true).noneMatch(x -> x instanceof ErrorCode);
        }
        assertThat(stock(M)[2]).isEqualTo(m0[2] + 50);
    }

    // ---------------------------------------------------------------- 협력사

    @Test
    @DisplayName("WC-437: 끝나지 않은 발주가 있으면 거래를 끝낼 수 없고 번호를 알려 준다. 보류는 진행 중인 발주를 막지 않는다. 끝나면 연락처의 보유 기산이 채워진다")
    void supplierTermination() {
        long sp = supplier("LARGE");
        String no = confirmed(sp, 100, 80);
        BusinessException e = code(() -> { suppliers.changeTradeStatus(sp, sver(sp), "TERMINATED", "거래 종료", LocalDate.of(2026, 12, 6)); return null; }, ErrorCode.SUPPLIER_STATE_CONFLICT);
        assertThat(e.properties().get("openWork").toString()).contains(no);
        as(() -> { suppliers.changeTradeStatus(sp, sver(sp), "NEW_ORDER_HOLD", "새 발주 멈춤", null); return null; });
        String rc = receive(no, Map.of(M, 100, L, 80));
        assertThat(status(no)).isEqualTo("RECEIVED");
        code(() -> { suppliers.changeTradeStatus(sp, sver(sp), "TERMINATED", "거래 종료", LocalDate.of(2026, 12, 6)); return null; }, ErrorCode.SUPPLIER_STATE_CONFLICT);   // 검수 전
        String in = as(() -> inspections.register(rc, null, null));
        as(() -> {
            inspections.save(in, iver(in), List.of(new Checked(plan(no, M), null, 100, 0, null, 0, 0), new Checked(plan(no, L), null, 80, 0, null, 0, 0)));
            return inspections.complete(in, iver(in));
        });
        code(() -> { suppliers.changeTradeStatus(sp, sver(sp), "TERMINATED", "거래 종료", LocalDate.of(2026, 12, 6)); return null; }, ErrorCode.SUPPLIER_STATE_CONFLICT);   // 아직 치르지 않은 대금이 있음 (28번)
        jdbc.update("DELETE FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? ORDER BY PURCHASE_LEDGER_ID DESC", sp);   // 대금을 모두 치른 뒤 (매입·지급은 PayableTest가 본다)
        as(() -> { suppliers.changeTradeStatus(sp, sver(sp), "TERMINATED", "거래 종료", LocalDate.of(2026, 12, 6)); return null; });
        Map<String, Object> s = jdbc.queryForMap("SELECT PII_RETENTION_REASON_CD, PII_RETENTION_END_DT, CONTACT_JSON_ENC FROM SCM_SUPPLIER WHERE EXTERNAL_VENDOR_ID = ?", sp);
        assertThat(s.get("PII_RETENTION_REASON_CD")).isEqualTo("SUPPLIER_CONTACT");
        assertThat(s.get("PII_RETENTION_END_DT").toString()).isEqualTo("2027-12-06");
        assertThat(new String((byte[]) s.get("CONTACT_JSON_ENC"), StandardCharsets.UTF_8)).doesNotContain("한빛");
        assertThat(suppliers.detail(sp).get("contacts").toString()).contains("*").doesNotContain("01012345678");
        assertThat(suppliers.contacts(sp).getFirst().phone()).isEqualTo("01012345678");
    }

    // ---------------------------------------------------------------- HTTP: 권한, 담당 범위, 기록

    @Test
    @DisplayName("HTTP: 생산 담당이 쓰고 결재자가 확정하고 물류가 받는다. 권한 없음·담당 브랜드 밖·담당 창고 밖은 403, 연락처를 열면 접속 기록 1행, 파일은 권한이 있어야 열린다")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{7, 9, 12, 21, 22})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt(phone(id)), id);
        for (long[] r : new long[][]{{7, 140}, {9, 141}, {12, 140}})
            jdbc.update("INSERT INTO SYS_ADMIN_USER_ROLE (ADMIN_USER_ID, ADMIN_ROLE_ID, VALID_FROM_AT, GRANTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, ?, '2026-10-01', 1, 'ADMIN', '1', '2026-10-01')", r[0], r[1]);
        Login writer = login("md.kim", 7), approver = login("qa.park", 9), other = login("md.choi", 12), ich = login("wh.ich", 21), bsn = login("wh.bsn", 22);

        // 협력사: 결재자는 등록하지 못한다. 상세의 연락처는 가린 값이고, 원문은 사유를 적어야 열린다
        String cd = "H" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        String sup = "{\"vendor\": {\"vendorCd\": \"" + cd + "\", \"vendorNm\": \"한빛어패럴\"}, \"terms\": {\"sewing\": true, \"productionCountryCd\": \"KR\", \"paymentTermCd\": \"RECEIPT_BASED\", \"paymentDayCnt\": 30,"
                + " \"defaultProductionMethodCd\": \"FOB\", \"companySizeCd\": \"SME\"}, \"contacts\": [{\"name\": \"한빛담당\", \"phone\": \"01012345678\"}]}";
        ok(approver.with(post("/api/admin/suppliers")), sup, 403);
        Map<?, ?> s = ok(writer.with(post("/api/admin/suppliers")), sup, 201);
        long sp = ((Number) s.get("externalVendorId")).longValue();
        assertThat(s.toString()).doesNotContain("01012345678");
        ok(writer.with(post("/api/admin/suppliers/" + sp + "/contacts/unmask")), null, 400);
        assertThat(raw(writer.with(post("/api/admin/suppliers/" + sp + "/contacts/unmask")).header("X-Access-Reason", "SYSTEM_OPERATION"), null, 200).getContentAsString(StandardCharsets.UTF_8)).contains("01012345678");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ? AND SUBJECT_TYPE_CD = 'SUPPLIER' AND SUBJECT_REF_VAL = ? AND RESULT_CD = 'SUCCESS'", Integer.class, maxAccess, String.valueOf(sp))).isEqualTo(1);
        ok(writer.with(post("/api/admin/suppliers/" + sp + "/trade-status")), "{\"rowVer\": " + s.get("rowVer") + ", \"tradeStatusCd\": \"ACTIVE\", \"reason\": \"검토 마침\"}", 200);
        assertThat(((Map<?, ?>) ok(writer.with(get("/api/admin/suppliers?q=" + cd)), null, 200)).get("totalCnt")).isEqualTo(1);

        // 발주: 담당 브랜드 밖이면 403
        String form = JSON.writeValueAsString(form(sp, 10, 5, 38000));
        assertThat(ok(other.with(post("/api/admin/purchase-orders")), form, 403).get("code")).isEqualTo("ADMIN_SCOPE_DENIED");
        ok(approver.with(post("/api/admin/purchase-orders")), form, 403);
        Map<?, ?> o = ok(writer.with(post("/api/admin/purchase-orders")), form, 201);
        String no = (String) o.get("purchaseOrderNo"), at = "/api/admin/purchase-orders/" + no;
        assertThat(((Map<?, ?>) o.get("actions")).get("submit")).as("파일이 없어 올릴 수 없다").isNotNull();
        assertThat(((Map<?, ?>) o.get("actions")).containsKey("confirm")).isFalse();
        ok(other.with(get(at)), null, 403);
        ok(writer.with(multipart(at + "/document").file(new MockMultipartFile("file", "a.pdf", "application/pdf", "<html>".getBytes()))), null, 400);
        o = ok(writer.with(multipart(at + "/document").file(new MockMultipartFile("file", "a.pdf", "application/pdf", PDF))), null, 200);
        ok(writer.with(post(at + "/submit")), "{\"rowVer\": " + o.get("rowVer") + "}", 200);
        ok(writer.with(post(at + "/confirm")), "{\"rowVer\": 0}", 403);
        Map<?, ?> q = ok(approver.with(get("/api/admin/purchase-orders?waitingForMe=true&orderNo=" + no)), null, 200);
        assertThat(q.get("totalCnt")).isEqualTo(1);
        o = ok(approver.with(get(at)), null, 200);
        assertThat(((Map<?, ?>) o.get("actions")).containsKey("confirm")).isTrue();
        assertThat(((Map<?, ?>) o.get("actions")).get("confirm")).isNull();
        o = ok(approver.with(post(at + "/confirm")), "{\"rowVer\": " + o.get("rowVer") + "}", 200);
        assertThat(o.get("purchaseOrderStatusCd")).isEqualTo("CONFIRMED");
        assertThat(raw(approver.with(get(at + "/documents/1/file")), null, 200).getContentAsByteArray()).isEqualTo(PDF);
        ok(ich.with(get(at + "/documents/1/file")), null, 403);

        // 입고: 부산 담당은 이천 입고를 못 한다
        String reg = "{\"warehouseId\": 1, \"inboundPlanIds\": [" + plan(no, M) + "]}";
        ok(writer.with(post("/api/admin/receipts")), reg, 403);
        assertThat(ok(bsn.with(post("/api/admin/receipts")), reg, 403).get("code")).isEqualTo("ADMIN_SCOPE_DENIED");
        assertThat(raw(ich.with(get("/api/admin/receipts/expected?orderNo=" + no)), null, 200).getContentAsString(StandardCharsets.UTF_8)).contains("\"remainingQty\":10");
        Map<?, ?> r = ok(ich.with(post("/api/admin/receipts")), reg, 201);
        String rc = (String) r.get("receiptNo"), rat = "/api/admin/receipts/" + rc;
        assertThat(ok(ich.with(post("/api/admin/receipts")), reg, 409).get("receiptNo")).isEqualTo(rc);
        ok(bsn.with(get(rat)), null, 403);
        String decide = "/api/admin/receipt-lines/" + jdbc.queryForObject("SELECT MAX(RECEIPT_LINE_ID) FROM SCM_RECEIPT_LINE WHERE RECEIPT_ID > ?", Long.class, maxReceipt) + "/decide";
        assertThat(ok(other.with(post(decide)), "{\"accept\": false}", 403).get("code")).as("담당 브랜드가 아니면 처리 대기 줄을 정하지 못한다 (23번이 찾음)").isEqualTo("ADMIN_SCOPE_DENIED");
        ok(writer.with(post(decide)), "{\"accept\": false}", 409);   // 처리 대기 줄이 아님
        r = ok(ich.with(post(rat + "/arrive")), "{\"rowVer\": " + r.get("rowVer") + ", \"arrivedAt\": \"2026-12-06T09:00:00\", \"arrivedBoxCnt\": 1}", 200);
        r = ok(ich.with(put(rat + "/count")), "{\"rowVer\": " + r.get("rowVer") + ", \"lines\": [{\"receiptLineId\": " + line(rc, M) + ", \"countedQty\": 10}]}", 200);
        assertThat(r.get("certificateRequired")).isEqualTo(true);
        ok(ich.with(multipart(rat + "/complete?rowVer=" + r.get("rowVer"))), null, 400);
        String done = rat + "/complete?rowVer=" + r.get("rowVer") + "&certificateIssuedAt=2026-12-06T10:00:00";
        r = ok(ich.with(multipart(done).file(new MockMultipartFile("certificate", "c.pdf", "application/pdf", PDF))), null, 200);
        assertThat(r.get("applied")).isEqualTo(true);
        assertThat(ok(ich.with(multipart(done).file(new MockMultipartFile("certificate", "c.pdf", "application/pdf", PDF))), null, 200).get("applied")).isEqualTo(false);
        assertThat(raw(ich.with(get(rat + "/certificate")), null, 200).getContentAsByteArray()).isEqualTo(PDF);
        for (String stage : List.of("OPEN", "INSPECTION", "ALL")) assertThat(ok(ich.with(get("/api/admin/receipts?receiptNo=" + rc + "&stage=" + stage)), null, 200).get("totalCnt")).as(stage).isEqualTo(1);
        for (String stage : List.of("COMPLETED", "WAITING", "CANCELED")) assertThat(ok(ich.with(get("/api/admin/receipts?receiptNo=" + rc + "&stage=" + stage)), null, 200).get("totalCnt")).as(stage).isEqualTo(0);
        assertThat(ok(bsn.with(get("/api/admin/receipts?stage=ALL&receiptNo=" + rc)), null, 200).get("totalCnt")).isEqualTo(0);

        // 검수
        Map<?, ?> i = ok(ich.with(post(rat + "/inspections")), "{}", 201);
        String iat = "/api/admin/receipt-inspections/" + i.get("inspectionNo");
        i = ok(ich.with(put(iat)), "{\"rowVer\": " + i.get("rowVer") + ", \"lines\": [{\"inboundPlanId\": " + plan(no, M) + ", \"manufacturedYm\": \"202611\", \"normalQty\": 9, \"defectiveQty\": 1, \"defectReasons\": {\"STAIN\": 1}}]}", 200);
        assertThat(((Map<?, ?>) i.get("actions")).get("complete")).as("사진이 없다").isNotNull();
        Object lineId = ((Map<?, ?>) ((List<?>) i.get("lines")).getFirst()).get("receiptInspectionLineId");
        i = ok(ich.with(multipart(iat + "/lines/" + lineId + "/photos").file(new MockMultipartFile("file", "a.jpg", "image/jpeg", JPG))), null, 200);
        assertThat(raw(ich.with(get(iat + "/lines/" + lineId + "/photos/1")), null, 200).getContentAsByteArray()).isEqualTo(JPG);
        ok(bsn.with(get(iat + "/lines/" + lineId + "/photos/1")), null, 403);
        i = ok(ich.with(post(iat + "/complete")), "{\"rowVer\": " + i.get("rowVer") + "}", 200);
        assertThat(i.get("applied")).isEqualTo(true);
        r = ok(ich.with(get(rat)), null, 200);
        assertThat(r.get("noticeDueAt").toString()).startsWith("2026-12-16T09:00");
        assertThat(((Map<?, ?>) r.get("actions")).containsKey("notifyResult")).isTrue();
        ok(ich.with(multipart(rat + "/inspection-notice?notifiedAt=2026-12-06T12:00:00").file(new MockMultipartFile("file", "n.pdf", "application/pdf", PDF))), null, 200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND TARGET_TABLE_NM LIKE 'SCM%'", Integer.class, maxAction)).as("성공한 작업마다 1행").isEqualTo(15);
    }

    record Login(Cookie session, Cookie csrf) {
        <T extends AbstractMockHttpServletRequestBuilder<T>> T with(T b) { return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue()); }
    }

    private Login login(String loginId, long adminId) throws Exception {
        MockHttpServletResponse r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + PW + "\"}")).andReturn().getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getCookie("SHOP_ADMIN_SESSION"), r.getCookie("SHOP_ADMIN_CSRF"));
        raw(l.with(post("/api/admin/auth/mfa")), "{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}", 204);
        return l;
    }

    private MockHttpServletResponse raw(AbstractMockHttpServletRequestBuilder<?> b, String body, int status) throws Exception {
        if (body != null) b.contentType(MediaType.APPLICATION_JSON).content(body);
        MockHttpServletResponse r = mvc.perform(b).andReturn().getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(status);
        return r;
    }

    private Map<?, ?> ok(AbstractMockHttpServletRequestBuilder<?> b, String body, int status) throws Exception {
        String s = raw(b, body, status).getContentAsString(StandardCharsets.UTF_8);
        return s.isEmpty() ? Map.of() : JSON.readValue(s, Map.class);
    }

    private static String phone(long adminId) { return "0109999" + String.format("%04d", adminId); }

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
