package com.shop.payable;

import com.shop.NotificationInsertHook;
import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.service.PayableQueryService;
import com.shop.payable.service.SupplierBankAccountService.AccountForm;
import com.shop.payable.service.SupplierBankAccountService.VerifyForm;
import com.shop.payable.service.SupplierPaymentService;
import com.shop.payable.service.VendorReturnService;
import com.shop.payable.service.SupplierPaymentService.Evidence;
import com.shop.payable.service.SupplierPaymentService.PaymentForm;
import com.shop.sourcing.service.PurchaseOrderService;
import com.shop.sourcing.service.PurchaseOrderService.Deduction;
import com.shop.sourcing.service.PurchaseOrderService.LineForm;
import com.shop.sourcing.service.PurchaseOrderService.OrderForm;
import com.shop.sourcing.service.PurchaseOrderService.TermsForm;
import com.shop.sourcing.service.SupplierService;
import com.shop.sourcing.service.SupplierService.Contact;
import com.shop.sourcing.service.SupplierService.NewVendor;
import com.shop.sourcing.service.SupplierService.Terms;
import com.shop.warehouse.service.ReceiptInspectionService;
import com.shop.warehouse.service.ReceiptInspectionService.Checked;
import com.shop.warehouse.service.ReceiptService;
import com.shop.warehouse.service.ReceiptService.Corrected;
import com.shop.warehouse.service.ReceiptService.Counted;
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
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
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

/** 대금 시험의 바탕: 스타일 1의 SKU 1을 한 장 38,000원에 100장 발주해 이천(창고 1)으로 받는다. 모두 커밋되므로 끝나면 이번 행을 지우고 현재고를 되돌린다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({com.shop.fixtures.DomainEvidenceConfiguration.class, TestcontainersConfiguration.class, NotificationInsertHook.class, PayableTestSupport.FixedClock.class})
abstract class PayableTestSupport {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long BUYER = 7, BOSS = 1, CLERK = 21, OTHER = 22, M = 1, ICH = 1;
    static final byte[] PDF = com.shop.fixtures.DomainEvidenceConfiguration.document();

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(kst).toInstant(), kst);
        }
    }

    @Autowired com.shop.payable.service.PayableCheckRules checkRules;
    @Autowired com.shop.payable.service.AccountProofCheckRules daily;
    @Autowired com.shop.payable.service.AccountProof proof;
    @Autowired com.shop.payable.mapper.SupplierBankAccountMapper accountRows;
    @Autowired com.shop.common.crypto.FieldCipher cipher;
    @Autowired com.shop.common.crypto.Hasher hasher;
    @Autowired org.springframework.transaction.PlatformTransactionManager tm;
    @Autowired JdbcTemplate jdbc;
    @Autowired SupplierService suppliers;
    @Autowired PurchaseOrderService orders;
    @Autowired ReceiptService receipts;
    @Autowired ReceiptInspectionService inspections;
    @Autowired SupplierPaymentService payments;
    @Autowired PayableQueryService queries;
    @Autowired VendorReturnService returns;
    @Autowired com.shop.payable.service.SupplierBankAccountService accounts;
    @Autowired tools.jackson.databind.json.JsonMapper json;

    static final String[][] KEYS = {{"PURCHASE_LEDGER_ID", "SCM_PURCHASE_LEDGER"}, {"SUPPLIER_PAYMENT_ID", "SCM_SUPPLIER_PAYMENT"}, {"SUPPLIER_BANK_ACCOUNT_ID", "SCM_SUPPLIER_BANK_ACCOUNT"}, {"DISPOSAL_WORK_LINE_ID", "SCM_DISPOSAL_WORK_LINE"}, {"DISPOSAL_WORK_ID", "SCM_DISPOSAL_WORK"}, {"VENDOR_RETURN_ID", "SCM_VENDOR_RETURN"}, {"RECEIPT_COST_ID", "SCM_RECEIPT_COST"},
            {"CARGO_LOSS_CLAIM_ID", "SCM_CARGO_LOSS_CLAIM"}, {"LANDED_COST_CHARGE_ID", "SCM_LANDED_COST_CHARGE"},
            {"CARGO_SHIPMENT_ITEM_ID", "SCM_CARGO_SHIPMENT_ITEM"}, {"CARGO_SHIPMENT_ID", "SCM_CARGO_SHIPMENT"}, {"EXCHANGE_RATE_ID", "SCM_EXCHANGE_RATE"},
            {"DELIVERY_RECEIPT_ID", "SCM_DELIVERY_RECEIPT"}, {"RECEIPT_INSPECTION_LINE_ID", "SCM_RECEIPT_INSPECTION_LINE"}, {"RECEIPT_INSPECTION_ID", "SCM_RECEIPT_INSPECTION"},
            {"STOCK_LEDGER_ID", "INV_STOCK_LEDGER"}, {"RECEIPT_LINE_ID", "SCM_RECEIPT_LINE"}, {"RECEIPT_ID", "SCM_RECEIPT"}, {"STOCK_LOT_ID", "SCM_STOCK_LOT"},
            {"INBOUND_PLAN_ID", "INV_INBOUND_PLAN"}, {"PURCHASE_ORDER_DOCUMENT_ID", "SCM_PURCHASE_ORDER_DOCUMENT"}, {"PURCHASE_ORDER_CHANGE_ID", "SCM_PURCHASE_ORDER_CHANGE"},
            {"PURCHASE_ORDER_LINE_ID", "SCM_PURCHASE_ORDER_LINE"}, {"PURCHASE_ORDER_ID", "SCM_PURCHASE_ORDER"}, {"PRODUCTION_PLAN_ID", "SCM_PRODUCTION_PLAN"}, {"EXTERNAL_VENDOR_ID", "SCM_SUPPLIER"}, {"EXTERNAL_VENDOR_ID", "SYS_EXTERNAL_VENDOR"},
            {"STATUS_HIST_ID", "SYS_STATUS_HIST"}, {"DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG"}};
    final long[] max = new long[KEYS.length];
    List<Map<String, Object>> stocks;
    String styleNo;

    /** 승인한 계좌를 DB에서 일부러 바꾸는 시험인가 */
    boolean tampers() { return false; }

    @BeforeEach
    void save() {
        com.shop.payable.service.AccountProofTestData.seal(jdbc, accountRows, proof, cipher, hasher, tm);
        for (int i = 0; i < KEYS.length; i++) max[i] = jdbc.queryForObject("SELECT COALESCE(MAX(" + KEYS[i][0] + "), 0) FROM " + KEYS[i][1], Long.class);
        stocks = jdbc.queryForList("SELECT * FROM INV_STOCK");
        styleNo = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 1", String.class);
    }

    @AfterEach
    void restore() {
        // 시험이 만든 자료가 매일 검증의 약속을 모두 지키는지 지우기 전에 본다
        Map<String, List<String>> broken = new java.util.LinkedHashMap<>();
        for (String r : checkRules.rules()) { List<String> x = checkRules.sample(r, 10); if (!x.isEmpty()) broken.put(r, x); }
        if (!tampers()) for (String r : daily.rules()) { List<String> x = daily.sample(r, 10); if (!x.isEmpty()) broken.put(r, x); }
        // 자기 자신을 가리키는 표가 있어 뒤 번호부터 지운다
        for (int i = 0; i < KEYS.length; i++) jdbc.update("DELETE FROM " + KEYS[i][1] + " WHERE " + KEYS[i][0] + " > ? ORDER BY " + KEYS[i][0] + " DESC", max[i]);
        for (Map<String, Object> s : stocks)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, DEFECTIVE_QTY = ?, INSPECTION_PENDING_QTY = ?, SOLD_OUT_AT = ?, FIRST_GENERAL_ORDERABLE_AT = ?, LAST_PRODUCTION_INBOUND_AT = ?, STOCK_QUANTITY_CHANGED_AT = ? WHERE STOCK_ID = ?",
                    s.get("NORMAL_QTY"), s.get("DEFECTIVE_QTY"), s.get("INSPECTION_PENDING_QTY"), s.get("SOLD_OUT_AT"), s.get("FIRST_GENERAL_ORDERABLE_AT"), s.get("LAST_PRODUCTION_INBOUND_AT"), s.get("STOCK_QUANTITY_CHANGED_AT"), s.get("STOCK_ID"));
        assertThat(broken).as("매일 검증 위반").isEmpty();
    }

    // ---------------------------------------------------------------- 도우미

    long supplier(String size) {
        String cd = "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        long id = as(BUYER, () -> suppliers.create(BUYER, null, new NewVendor(cd, "한빛어패럴 " + cd, null, null, null, null), terms(size), List.of(new Contact("한빛담당", "영업", "01012345678", "a@example.com"))));
        as(BUYER, () -> { suppliers.changeTradeStatus(id, sver(id), "ACTIVE", "검토를 마침", null); return null; });
        account(id, null, "KRW", "00000000101234");
        return id;
    }

    static Terms terms(String size) {
        return new Terms(true, false, false, true, "KR", "RECEIPT_BASED", 30, "FOB", "한빛나", null, size,
                LocalDate.of(2026, 11, 1), null, 30, 50, 100, null, null, null);
    }

    /** 등록, 확인, 승인을 세 사람이 마친 계좌 */
    long account(long sp, Integer sn, String currency, String no) {
        long a = as(CLERK, () -> accounts.register(CLERK, accountForm(sp, sn, currency, no)));
        as(BUYER, () -> accounts.verify(BUYER, a, aver(a), heard(no), null));
        as(BOSS, () -> { accounts.approve(BOSS, a, aver(a)); return null; });
        return a;
    }

    static AccountForm accountForm(long sp, Integer sn, String currency, String no) {
        return new AccountForm(sp, sn, currency, "KRW".equals(currency) ? "002" : null, "KRW".equals(currency) ? null : "DEMOVNVX", no, "시험 예금주", "법인 이름이 상호와 다름", NOW.minusDays(1), "거래 은행을 바꿨다는 메일");
    }

    static VerifyForm heard(String no) { return new VerifyForm(no, "PHONE", "CONTRACT", null, "02-1234-5678", NOW.minusDays(60), "재무 팀장과 통화함"); }

    long aver(long id) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_SUPPLIER_BANK_ACCOUNT WHERE SUPPLIER_BANK_ACCOUNT_ID = ?", Long.class, id); }

    /** 100장, 한 장 38,000원 */
    String confirmed(long sp) {
        TermsForm t = new TermsForm("도착 뒤 10일 안에 전수 검사", "검수 완료 뒤 30일 안에 계좌 이체", List.of(new Deduction("DEFECT", "불량 1장당 단가")), "NOT_LINKED_AGREED", "단기 발주", null, "EMAIL", "SEAL");
        String no = as(BUYER, () -> orders.create(BUYER, new OrderForm(sp, styleNo, "FOB", "KR", null, LocalDate.of(2026, 12, 20), ICH, null, null, List.of(new LineForm(M, null, dec(100), dec(38000))), t, null, null, null, null, null)));
        as(BUYER, () -> { orders.putFile(BUYER, no, PDF); return null; });
        as(BUYER, () -> { orders.submit(BUYER, no, over(no)); return null; });
        as(BOSS, () -> { orders.confirm(BOSS, no, over(no)); return null; });
        return no;
    }

    String receive(String no, int qty) { return receivePlan(plan(no), qty); }

    String receivePlan(long planId, int qty) {
        String rc = as(CLERK, () -> receipts.register(ICH, List.of(planId), null, null, null));
        as(CLERK, () -> { receipts.arrive(rc, rver(rc), NOW.minusHours(1), null, null); return null; });
        long line = jdbc.queryForObject("SELECT l.RECEIPT_LINE_ID FROM SCM_RECEIPT_LINE l JOIN SCM_RECEIPT r ON r.RECEIPT_ID = l.RECEIPT_ID WHERE r.RECEIPT_NO = ?", Long.class, rc);
        as(CLERK, () -> { receipts.count(rc, rver(rc), List.of(new Counted(line, qty)), null); return null; });
        as(CLERK, () -> receipts.complete(rc, rver(rc), NOW.minusMinutes(30), PDF));
        return rc;
    }

    void inspect(String rc, String no, int normal) { inspect(rc, no, normal, 0); }

    void inspect(String rc, String no, int normal, int defective) {
        String in = as(CLERK, () -> inspections.register(rc, null, null));
        as(CLERK, () -> { inspections.save(in, iver(in), List.of(new Checked(plan(no), "202611", normal, defective, defective == 0 ? null : Map.of("STAIN", defective), 0, 0))); return null; });
        if (defective > 0) {
            long line = jdbc.queryForObject("SELECT il.RECEIPT_INSPECTION_LINE_ID FROM SCM_RECEIPT_INSPECTION_LINE il JOIN SCM_RECEIPT_INSPECTION i ON i.RECEIPT_INSPECTION_ID = il.RECEIPT_INSPECTION_ID WHERE i.INSPECTION_NO = ?", Long.class, in);
            as(CLERK, () -> inspections.addPhoto(CLERK, in, line, "STAIN", com.shop.fixtures.DomainEvidenceConfiguration.photo()));
        }
        as(CLERK, () -> inspections.complete(in, iver(in)));
    }

    /** 100장을 받고 검수해 작성한 지급 */
    String ready(long sp) {
        String no = confirmed(sp), rc = receive(no, 100);
        inspect(rc, no, 100);
        return as(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))));
    }

    String approved(long sp) {
        String p = ready(sp);
        confirm(p, 3_800_000);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), null); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
        return p;
    }

    void confirm(String p, long supply) {
        as(CLERK, () -> { payments.confirmBySupplier(p, ver(p), new Evidence("TAX_INVOICE", tax(), NOW.toLocalDate(), dec(supply / 10), null)); return null; });
    }

    static PaymentForm form(long sp, long seen, List<Long> ids) { return new PaymentForm(sp, "MONTHLY", LocalDate.of(2027, 1, 5), ids, dec(seen)); }

    /** 24자리 승인번호 */
    static String tax() { return UUID.randomUUID().toString().replace("-", "").substring(0, 24); }

    Map<String, Object> detail(String p, long me) { return queries.payment(p, me, true, true); }

    @SuppressWarnings("unchecked")
    Map<String, String> actions(String p, long me) { return (Map<String, String>) detail(p, me).get("actions"); }

    List<Long> ledgers(long sp) { return jdbc.queryForList("SELECT PURCHASE_LEDGER_ID FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? ORDER BY PURCHASE_LEDGER_ID", Long.class, sp); }

    List<Long> amounts(long sp) { return jdbc.queryForList("SELECT KRW_AMT FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? ORDER BY PURCHASE_LEDGER_ID", Long.class, sp); }

    List<Long> unpaid(long sp) { return jdbc.queryForList("SELECT KRW_AMT FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? AND SUPPLIER_PAYMENT_ID IS NULL ORDER BY PURCHASE_LEDGER_ID", Long.class, sp); }

    List<String> costs() {
        return jdbc.queryForList("SELECT CONCAT(COST_STATUS_CD, ' ', CAST(RECEIPT_QTY AS SIGNED), ' ', TOTAL_COST_AMT, ' ', CONFIRMED_UNIT_COST_AMT) FROM SCM_RECEIPT_COST WHERE RECEIPT_COST_ID > ? ORDER BY RECEIPT_COST_ID", String.class, before("SCM_RECEIPT_COST"));
    }

    /** 시험을 시작할 때 그 표의 마지막 번호. 시험 자료의 행을 빼고 센다 */
    long before(String table) {
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i][1].equals(table)) return max[i];
        throw new IllegalArgumentException(table);
    }

    String state(String p) { return jdbc.queryForObject("SELECT SUPPLIER_PAYMENT_STATUS_CD FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ?", String.class, p); }

    long ver(String p) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ?", Long.class, p); }

    long plan(String no) {
        return jdbc.queryForObject("SELECT p.INBOUND_PLAN_ID FROM INV_INBOUND_PLAN p JOIN SCM_PURCHASE_ORDER_LINE l ON l.PURCHASE_ORDER_LINE_ID = p.PURCHASE_ORDER_LINE_ID JOIN SCM_PURCHASE_ORDER o ON o.PURCHASE_ORDER_ID = l.PURCHASE_ORDER_ID"
                + " WHERE o.PURCHASE_ORDER_NO = ?", Long.class, no);
    }

    long over(String no) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_PURCHASE_ORDER WHERE PURCHASE_ORDER_NO = ?", Long.class, no); }

    long rver(String rc) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_RECEIPT WHERE RECEIPT_NO = ?", Long.class, rc); }

    long iver(String in) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_RECEIPT_INSPECTION WHERE INSPECTION_NO = ?", Long.class, in); }

    long sver(long sp) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_SUPPLIER WHERE EXTERNAL_VENDOR_ID = ?", Long.class, sp); }

    static long num(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    static BigDecimal dec(long v) { return BigDecimal.valueOf(v); }

    static <T> T as(long admin, Callable<T> c) {
        return ActorContext.callAs(Actor.admin(admin), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    static BusinessException code(long admin, Callable<?> c, ErrorCode code) {
        try {
            as(admin, c);
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return e;
        }
        throw new AssertionError("거절되지 않음: " + code);
    }

    /** 둘을 동시에. 업무 거절은 오류 코드로 돌려주고, 교착 같은 다른 예외는 그대로 던진다 */
    static List<Object> both(long who1, Callable<?> a, long who2, Callable<?> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> f = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                long who = i == 0 ? who1 : who2;
                Callable<?> c = i == 0 ? a : b;
                f.add(ex.submit(() -> {
                    go.await();
                    try {
                        return as(who, c);
                    } catch (BusinessException e) {
                        return e.code();
                    }
                }));
            }
            go.countDown();
            return List.of(f.get(0).get(60, TimeUnit.SECONDS), f.get(1).get(60, TimeUnit.SECONDS));
        } finally {
            ex.shutdownNow();
        }
    }
}
