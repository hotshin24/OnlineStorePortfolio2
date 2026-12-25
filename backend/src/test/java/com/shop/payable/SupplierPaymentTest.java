package com.shop.payable;

import com.shop.NotificationInsertHook;
import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.service.PayableQueryService;
import com.shop.payable.service.SupplierPaymentService;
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

/**
 * 받은 물건이 갚을 돈과 원가가 되고, 지급이 끝나기까지 (4차, 확정_다음한줄6표.md 8장. 번호는 그 시험 목록).
 * 스타일 1의 SKU 1을 한 장 38,000원에 100장 발주해 이천(창고 1)으로 받는다. 모두 커밋되므로 끝나면 이번 행을 지우고 현재고를 되돌린다. 실제 송금은 없다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, NotificationInsertHook.class, SupplierPaymentTest.FixedClock.class})
class SupplierPaymentTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long BUYER = 7, BOSS = 1, CLERK = 21, OTHER = 22, M = 1, ICH = 1;
    static final byte[] PDF = "%PDF-1.4 test".getBytes(StandardCharsets.US_ASCII);

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(kst).toInstant(), kst);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired SupplierService suppliers;
    @Autowired PurchaseOrderService orders;
    @Autowired ReceiptService receipts;
    @Autowired ReceiptInspectionService inspections;
    @Autowired SupplierPaymentService payments;
    @Autowired PayableQueryService queries;
    @Autowired tools.jackson.databind.json.JsonMapper json;

    static final String[][] KEYS = {{"PURCHASE_LEDGER_ID", "SCM_PURCHASE_LEDGER"}, {"SUPPLIER_PAYMENT_ID", "SCM_SUPPLIER_PAYMENT"}, {"RECEIPT_COST_ID", "SCM_RECEIPT_COST"},
            {"DELIVERY_RECEIPT_ID", "SCM_DELIVERY_RECEIPT"}, {"RECEIPT_INSPECTION_LINE_ID", "SCM_RECEIPT_INSPECTION_LINE"}, {"RECEIPT_INSPECTION_ID", "SCM_RECEIPT_INSPECTION"},
            {"STOCK_LEDGER_ID", "INV_STOCK_LEDGER"}, {"RECEIPT_LINE_ID", "SCM_RECEIPT_LINE"}, {"RECEIPT_ID", "SCM_RECEIPT"}, {"STOCK_LOT_ID", "SCM_STOCK_LOT"},
            {"INBOUND_PLAN_ID", "INV_INBOUND_PLAN"}, {"PURCHASE_ORDER_DOCUMENT_ID", "SCM_PURCHASE_ORDER_DOCUMENT"}, {"PURCHASE_ORDER_CHANGE_ID", "SCM_PURCHASE_ORDER_CHANGE"},
            {"PURCHASE_ORDER_LINE_ID", "SCM_PURCHASE_ORDER_LINE"}, {"PURCHASE_ORDER_ID", "SCM_PURCHASE_ORDER"}, {"EXTERNAL_VENDOR_ID", "SCM_SUPPLIER"}, {"EXTERNAL_VENDOR_ID", "SYS_EXTERNAL_VENDOR"},
            {"STATUS_HIST_ID", "SYS_STATUS_HIST"}, {"DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG"}};
    final long[] max = new long[KEYS.length];
    List<Map<String, Object>> stocks;
    String styleNo;

    @BeforeEach
    void save() {
        for (int i = 0; i < KEYS.length; i++) max[i] = jdbc.queryForObject("SELECT COALESCE(MAX(" + KEYS[i][0] + "), 0) FROM " + KEYS[i][1], Long.class);
        stocks = jdbc.queryForList("SELECT * FROM INV_STOCK");
        styleNo = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 1", String.class);
    }

    @AfterEach
    void restore() {
        // 자기 자신을 가리키는 표가 있어 뒤 번호부터 지운다
        for (int i = 0; i < KEYS.length; i++) jdbc.update("DELETE FROM " + KEYS[i][1] + " WHERE " + KEYS[i][0] + " > ? ORDER BY " + KEYS[i][0] + " DESC", max[i]);
        for (Map<String, Object> s : stocks)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, DEFECTIVE_QTY = ?, INSPECTION_PENDING_QTY = ?, SOLD_OUT_AT = ?, FIRST_GENERAL_ORDERABLE_AT = ?, LAST_PRODUCTION_INBOUND_AT = ?, STOCK_QUANTITY_CHANGED_AT = ? WHERE STOCK_ID = ?",
                    s.get("NORMAL_QTY"), s.get("DEFECTIVE_QTY"), s.get("INSPECTION_PENDING_QTY"), s.get("SOLD_OUT_AT"), s.get("FIRST_GENERAL_ORDERABLE_AT"), s.get("LAST_PRODUCTION_INBOUND_AT"), s.get("STOCK_QUANTITY_CHANGED_AT"), s.get("STOCK_ID"));
    }

    // ---------------------------------------------------------------- 원가와 갚을 돈

    @Test
    @DisplayName("1·14-1: 40장과 60장으로 나눠 받으면 원장과 원가가 2행씩. 검수한 40장만 지급에 담을 수 있고, 검수가 끝나면 원가가 확정된다")
    void splitReceipt() {
        long sp = supplier("SME");
        String no = confirmed(sp);
        String a = receive(no, 40), b = receive(no, 60);
        assertThat(amounts(sp)).containsExactly(1_520_000L, 2_280_000L);
        assertThat(costs()).containsExactly("PROVISIONAL 40 1520000 38000.0000", "PROVISIONAL 60 2280000 38000.0000");
        List<Long> ids = ledgers(sp);
        inspect(a, no, 40);
        assertThat(costs()).containsExactly("CONFIRMED 40 1520000 38000.0000", "PROVISIONAL 60 2280000 38000.0000");

        BusinessException e = code(CLERK, () -> payments.create(form(sp, 3_800_000, ids)), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        assertThat(e.getMessage()).contains("60장");
        assertThat(((List<?>) queries.payable(sp).get("ledgers")).stream().map(l -> ((Map<?, ?>) l).get("blockedReason") == null)).containsExactly(true, false);
        Map<String, Object> s = queries.payableSuppliers().stream().filter(x -> ((Number) x.get("supplierVendorId")).longValue() == sp).findFirst().orElseThrow();
        assertThat(List.of(num(s, "payableAmt"), num(s, "uninspectedAmt"))).containsExactly(1_520_000L, 2_280_000L);

        SupplierPaymentService.Quote q = as(CLERK, () -> payments.quote(form(sp, 0, ids.subList(0, 1))));
        assertThat(q.supplyAmt()).isEqualByComparingTo("1520000");
        assertThat(q.suggestedVatAmt()).isEqualByComparingTo("152000");
        assertThat(q.legalDueDt()).as("받은 12-06부터 60일").isEqualTo(LocalDate.of(2027, 2, 4));
        code(CLERK, () -> payments.create(form(sp, 1_500_000, ids.subList(0, 1))), ErrorCode.SUPPLIER_PAYMENT_AMOUNT_CHANGED);
        code(CLERK, () -> payments.create(new PaymentForm(sp, "MONTHLY", LocalDate.of(2027, 2, 5), ids.subList(0, 1), dec(1_520_000))), ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);   // 법정 기한 뒤
        String p = as(CLERK, () -> payments.create(form(sp, 1_520_000, ids.subList(0, 1))));
        assertThat(p).matches("SP2612-\\d{4}");
        inspect(b, no, 60);
        assertThat(costs()).allMatch(c -> c.startsWith("CONFIRMED"));
        code(CLERK, () -> payments.create(form(sp, 3_800_000, ids)), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);   // 40장은 이미 담겼다
        as(CLERK, () -> payments.create(form(sp, 2_280_000, ids.subList(1, 2))));
    }

    @Test
    @DisplayName("입고 정정: 60장을 58장으로 고치면 원장은 +, -, + 세 행이고 갚을 돈은 58장 값. 짝을 빼고는 담지 못한다. 원가는 옛 행을 닫고 새 행을 만든다")
    void correction() {
        long sp = supplier("LARGE");
        String no = confirmed(sp), rc = receive(no, 60);
        as(CLERK, () -> receipts.correct(rc, "잘못 셈", List.of(new Corrected(plan(no), 58))));
        assertThat(amounts(sp)).containsExactly(2_280_000L, -2_280_000L, 2_204_000L);
        assertThat(costs()).containsExactly("CONFIRMED 60 2280000 38000.0000", "PROVISIONAL 58 2204000 38000.0000");
        inspect(rc, no, 58);
        assertThat(costs()).containsExactly("CONFIRMED 60 2280000 38000.0000", "CONFIRMED 58 2204000 38000.0000");
        List<Long> ids = ledgers(sp);
        code(CLERK, () -> payments.create(form(sp, 4_484_000, List.of(ids.get(0), ids.get(2)))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        code(CLERK, () -> payments.create(form(sp, 0, List.of(ids.get(0), ids.get(1)))), ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);   // 합계 0원
        String p = as(CLERK, () -> payments.create(form(sp, 2_204_000, ids)));
        assertThat(num(detail(p, CLERK), "ledgerTotalKrwAmt")).isEqualTo(2_204_000);
    }

    @Test
    @DisplayName("지급에 담은 뒤 입고를 정정하면 그 지급은 그대로이고, 되돌린 줄과 새 줄은 다음 지급에 담긴다. 검수가 다시 남으면 요청하지 못한다")
    void correctionAfterAttach() {
        long sp = supplier("LARGE");
        String no = confirmed(sp), rc = receive(no, 60);
        inspect(rc, no, 58);   // 2장이 남아 담지 못한다
        List<Long> first = ledgers(sp);
        code(CLERK, () -> payments.create(form(sp, 2_280_000, first)), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        as(CLERK, () -> receipts.correct(rc, "2장은 없었음", List.of(new Corrected(plan(no), 58))));
        String p = as(CLERK, () -> payments.create(form(sp, 2_204_000, ledgers(sp))));
        String rc2 = receive(no, 20);
        inspect(rc2, no, 20);
        String p2 = as(CLERK, () -> payments.create(form(sp, 760_000, ledgers(sp).subList(3, 4))));
        as(CLERK, () -> receipts.correct(rc2, "25장이었음", List.of(new Corrected(plan(no), 25))));
        Map<String, Object> d = detail(p2, CLERK);
        assertThat(num(d, "ledgerTotalKrwAmt")).as("담은 금액은 저절로 바뀌지 않는다").isEqualTo(760_000);
        assertThat(d.get("correctedLedgerCnt")).isEqualTo(1L);
        assertThat(unpaid(sp)).containsExactly(-760_000L, 950_000L);
        confirm(p2, 760_000);
        code(CLERK, () -> { payments.request(CLERK, p2, ver(p2)); return null; }, ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);   // 5장이 검수 전
        assertThat(state(p)).isEqualTo("DRAFT");
    }

    // ---------------------------------------------------------------- 지급

    @Test
    @DisplayName("8·9·11·12: 세액을 넣어야 요청하고, 요청한 사람은 승인도 결과 기록도 못 한다. 결과를 모르면 완료나 실패뿐이다. 돌아온 돈은 승인을 새로 받아 -2 번호로 보낸다")
    void transferAndResend() {
        long sp = supplier("LARGE");
        String p = ready(sp);
        code(CLERK, () -> { payments.request(CLERK, p, ver(p)); return null; }, ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);   // 협력사 확인과 세액이 먼저
        code(CLERK, () -> { payments.confirmBySupplier(p, ver(p), new Evidence("TAX_INVOICE", tax(), NOW.toLocalDate(), null, null)); return null; }, ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);
        code(CLERK, () -> { payments.confirmBySupplier(p, ver(p), new Evidence("TAX_INVOICE", tax(), NOW.toLocalDate(), dec(1), null)); return null; }, ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);   // 10%와 다른데 까닭 없음
        confirm(p, 3_800_000);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p)); return null; });
        code(CLERK, () -> { payments.approve(CLERK, p, ver(p)); return null; }, ErrorCode.SUPPLIER_PAYMENT_SELF_APPROVAL);
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
        code(CLERK, () -> { payments.startTransfer(CLERK, p, ver(p)); return null; }, ErrorCode.SUPPLIER_PAYMENT_SELF_APPROVAL);
        as(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; });
        assertThat(detail(p, BOSS)).containsEntry("transferReferenceNo", p).containsEntry("transferStartedByMe", true);
        assertThat(detail(p, OTHER)).as("시작하지 않은 사람에게는 번호가 없다").doesNotContainKey("transferReferenceNo");

        as(BOSS, () -> { payments.markUnknown(BOSS, p, ver(p), "은행 화면이 멈춤"); return null; });
        assertThat(actions(p, BOSS)).containsOnlyKeys("complete", "fail");
        assertThat(json.writeValueAsString(detail(p, BOSS))).as("null이 할 수 있다는 뜻이라 응답에서 빠지면 단추가 사라진다").contains("\"actions\":{\"complete\":null,\"fail\":null}");
        code(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; }, ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);
        code(BOSS, () -> { payments.cancel(p, ver(p), "취소"); return null; }, ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);
        code(BOSS, () -> { payments.complete(BOSS, p, ver(p), false); return null; }, ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);   // 은행 내역을 봤다는 표시
        code(CLERK, () -> { payments.complete(CLERK, p, ver(p), true); return null; }, ErrorCode.SUPPLIER_PAYMENT_SELF_APPROVAL);
        as(BOSS, () -> { payments.complete(BOSS, p, ver(p), true); return null; });
        assertThat(state(p)).as("사람이 확인한 완료일 뿐 은행 대사 완료가 아니다").isEqualTo("PAID");

        as(BOSS, () -> { payments.fail(BOSS, p, ver(p), "계좌번호 오류로 돌아옴", true); return null; });
        assertThat(unpaid(sp)).as("실패해도 대금은 이 지급에 담겨 있다").isEmpty();
        code(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; }, ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);
        as(CLERK, () -> { payments.retryFromConfirmed(p, ver(p)); payments.request(CLERK, p, ver(p)); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); payments.startTransfer(BOSS, p, ver(p)); return null; });
        Map<String, Object> d = detail(p, BOSS);
        assertThat(d).containsEntry("transferReferenceNo", p + "-2");
        assertThat(d.get("transferAttempt").toString()).contains("\"transferReferenceNo\":\"" + p + "\"", "RETURNED", "계좌번호 오류", "\"startedByAdminUserId\":1");
        as(BOSS, () -> { payments.complete(BOSS, p, ver(p), true); return null; });
        assertThat(num(d, "paymentKrwAmt")).isEqualTo(4_180_000);
    }

    @Test
    @DisplayName("같은 세금계산서는 한 지급에만. 취소하면 대금과 세금계산서가 풀려 다시 쓸 수 있다. 돌려보내면 요청자 칸이 비고 까닭이 이력에 남는다")
    void cancelReleases() {
        long sp = supplier("LARGE");
        String no = confirmed(sp), a = receive(no, 40), b = receive(no, 60);
        inspect(a, no, 40);
        inspect(b, no, 60);
        List<Long> ids = ledgers(sp);
        String p1 = as(CLERK, () -> payments.create(form(sp, 1_520_000, ids.subList(0, 1)))), p2 = as(CLERK, () -> payments.create(form(sp, 2_280_000, ids.subList(1, 2))));
        String t = tax();
        as(CLERK, () -> { payments.confirmBySupplier(p1, ver(p1), new Evidence("TAX_INVOICE", t, NOW.toLocalDate(), dec(152_000), null)); return null; });
        code(CLERK, () -> { payments.confirmBySupplier(p2, ver(p2), new Evidence("TAX_INVOICE", t, NOW.toLocalDate(), dec(228_000), null)); return null; }, ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);
        as(CLERK, () -> { payments.request(CLERK, p1, ver(p1)); return null; });
        as(BOSS, () -> { payments.sendBack(BOSS, p1, ver(p1), "약정일을 다시 보세요"); return null; });
        assertThat(detail(p1, CLERK).get("requestedByAdminUserId")).isNull();
        assertThat(detail(p1, CLERK).get("statusHistory").toString()).contains("약정일을 다시 보세요");
        as(CLERK, () -> { payments.cancel(p1, ver(p1), "다시 작성"); return null; });
        assertThat(unpaid(sp)).containsExactly(1_520_000L);
        as(CLERK, () -> { payments.confirmBySupplier(p2, ver(p2), new Evidence("TAX_INVOICE", t, NOW.toLocalDate(), dec(228_000), null)); return null; });
        as(CLERK, () -> { payments.reopen(p2, ver(p2), "40장도 함께"); payments.edit(p2, ver(p2), form(sp, 3_800_000, ids)); return null; });
        assertThat(num(detail(p2, CLERK), "ledgerTotalKrwAmt")).isEqualTo(3_800_000);
        assertThat(unpaid(sp)).isEmpty();
    }

    @Test
    @DisplayName("7: 같은 대금을 두 지급에 동시에 담으면 하나만 된다")
    void concurrentAttach() throws Exception {
        long sp = supplier("LARGE");
        String no = confirmed(sp), rc = receive(no, 100);
        inspect(rc, no, 100);
        List<Long> ids = ledgers(sp);
        List<Object> r = both(CLERK, () -> payments.create(form(sp, 3_800_000, ids)), OTHER, () -> payments.create(form(sp, 3_800_000, ids)));
        assertThat(r).filteredOn(x -> x == ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_VENDOR_ID = ?", Integer.class, sp)).isEqualTo(1);
    }

    @Test
    @DisplayName("10·13: 두 승인자가 동시에 송금을 시작하면 한 사람만. 송금 시작과 취소가 겹쳐도 하나만 된다")
    void concurrentTransfer() throws Exception {
        String p = approved(supplier("LARGE"));
        long v = ver(p);
        assertThat(both(BOSS, () -> { payments.startTransfer(BOSS, p, v); return "OK"; }, OTHER, () -> { payments.startTransfer(OTHER, p, v); return "OK"; }))
                .containsExactlyInAnyOrder("OK", ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);

        long sp = supplier("LARGE");
        String q = approved(sp);
        long w = ver(q);
        List<Object> r = both(BOSS, () -> { payments.startTransfer(BOSS, q, w); return "OK"; }, CLERK, () -> { payments.cancel(q, w, "취소"); return "OK"; });
        assertThat(r).containsExactlyInAnyOrder("OK", ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);
        if ("CANCELED".equals(state(q))) assertThat(unpaid(sp)).containsExactly(3_800_000L);
        else assertThat(unpaid(sp)).isEmpty();
    }

    @Test
    @DisplayName("15: 담지 않은 대금이나 끝나지 않은 지급이 있으면 협력사와 거래를 끝내지 못한다")
    void terminate() {
        long sp = supplier("LARGE");
        String p = ready(sp);
        BusinessException e = code(BUYER, () -> { suppliers.changeTradeStatus(sp, sver(sp), "TERMINATED", "끝", NOW.toLocalDate()); return null; }, ErrorCode.SUPPLIER_STATE_CONFLICT);
        assertThat(e.properties().toString()).contains("SUPPLIER_PAYMENT", p);
        as(CLERK, () -> { payments.cancel(p, ver(p), "취소"); return null; });
        assertThat(code(BUYER, () -> { suppliers.changeTradeStatus(sp, sver(sp), "TERMINATED", "끝", NOW.toLocalDate()); return null; }, ErrorCode.SUPPLIER_STATE_CONFLICT).properties().toString()).contains("UNPAID_LEDGER");
    }

    // ---------------------------------------------------------------- 도우미

    private long supplier(String size) {
        String cd = "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        long id = as(BUYER, () -> suppliers.create(BUYER, null, new NewVendor(cd, "한빛어패럴 " + cd, null, null, null, null), new Terms(true, false, false, true, "KR", "RECEIPT_BASED", 30, "FOB", "한빛나", null, size,
                LocalDate.of(2026, 11, 1), null, 30, 50, 100, null, null, null), List.of(new Contact("한빛담당", "영업", "01012345678", "a@example.com"))));
        as(BUYER, () -> { suppliers.changeTradeStatus(id, sver(id), "ACTIVE", "검토를 마침", null); return null; });
        return id;
    }

    /** 100장, 한 장 38,000원 */
    private String confirmed(long sp) {
        TermsForm t = new TermsForm("도착 뒤 10일 안에 전수 검사", "검수 완료 뒤 30일 안에 계좌 이체", List.of(new Deduction("DEFECT", "불량 1장당 단가")), "NOT_LINKED_AGREED", "단기 발주", null, "EMAIL", "SEAL");
        String no = as(BUYER, () -> orders.create(BUYER, new OrderForm(sp, styleNo, "FOB", "KR", null, LocalDate.of(2026, 12, 20), ICH, null, null, List.of(new LineForm(M, null, dec(100), dec(38000))), t, null, null, null, null, null)));
        as(BUYER, () -> { orders.putFile(BUYER, no, PDF); return null; });
        as(BUYER, () -> { orders.submit(BUYER, no, over(no)); return null; });
        as(BOSS, () -> { orders.confirm(BOSS, no, over(no)); return null; });
        return no;
    }

    private String receive(String no, int qty) {
        String rc = as(CLERK, () -> receipts.register(ICH, List.of(plan(no)), null, null, null));
        as(CLERK, () -> { receipts.arrive(rc, rver(rc), NOW.minusHours(1), null, null); return null; });
        long line = jdbc.queryForObject("SELECT l.RECEIPT_LINE_ID FROM SCM_RECEIPT_LINE l JOIN SCM_RECEIPT r ON r.RECEIPT_ID = l.RECEIPT_ID WHERE r.RECEIPT_NO = ?", Long.class, rc);
        as(CLERK, () -> { receipts.count(rc, rver(rc), List.of(new Counted(line, qty)), null); return null; });
        as(CLERK, () -> receipts.complete(rc, rver(rc), NOW.minusMinutes(30), PDF));
        return rc;
    }

    private void inspect(String rc, String no, int normal) {
        String in = as(CLERK, () -> inspections.register(rc, null, null));
        as(CLERK, () -> { inspections.save(in, iver(in), List.of(new Checked(plan(no), "202611", normal, 0, null, 0, 0))); return null; });
        as(CLERK, () -> inspections.complete(in, iver(in)));
    }

    /** 100장을 받고 검수해 작성한 지급 */
    private String ready(long sp) {
        String no = confirmed(sp), rc = receive(no, 100);
        inspect(rc, no, 100);
        return as(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))));
    }

    private String approved(long sp) {
        String p = ready(sp);
        confirm(p, 3_800_000);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p)); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
        return p;
    }

    private void confirm(String p, long supply) {
        as(CLERK, () -> { payments.confirmBySupplier(p, ver(p), new Evidence("TAX_INVOICE", tax(), NOW.toLocalDate(), dec(supply / 10), null)); return null; });
    }

    private static PaymentForm form(long sp, long seen, List<Long> ids) { return new PaymentForm(sp, "MONTHLY", LocalDate.of(2027, 1, 5), ids, dec(seen)); }

    /** 24자리 승인번호 */
    private static String tax() { return UUID.randomUUID().toString().replace("-", "").substring(0, 24); }

    private Map<String, Object> detail(String p, long me) { return queries.payment(p, me, true, true); }

    @SuppressWarnings("unchecked")
    private Map<String, String> actions(String p, long me) { return (Map<String, String>) detail(p, me).get("actions"); }

    private List<Long> ledgers(long sp) { return jdbc.queryForList("SELECT PURCHASE_LEDGER_ID FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? ORDER BY PURCHASE_LEDGER_ID", Long.class, sp); }

    private List<Long> amounts(long sp) { return jdbc.queryForList("SELECT KRW_AMT FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? ORDER BY PURCHASE_LEDGER_ID", Long.class, sp); }

    private List<Long> unpaid(long sp) { return jdbc.queryForList("SELECT KRW_AMT FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? AND SUPPLIER_PAYMENT_ID IS NULL ORDER BY PURCHASE_LEDGER_ID", Long.class, sp); }

    private List<String> costs() {
        return jdbc.queryForList("SELECT CONCAT(COST_STATUS_CD, ' ', CAST(RECEIPT_QTY AS SIGNED), ' ', TOTAL_COST_AMT, ' ', CONFIRMED_UNIT_COST_AMT) FROM SCM_RECEIPT_COST WHERE RECEIPT_COST_ID > ? ORDER BY RECEIPT_COST_ID", String.class, max[2]);
    }

    private String state(String p) { return jdbc.queryForObject("SELECT SUPPLIER_PAYMENT_STATUS_CD FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ?", String.class, p); }

    private long ver(String p) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ?", Long.class, p); }

    private long plan(String no) {
        return jdbc.queryForObject("SELECT p.INBOUND_PLAN_ID FROM INV_INBOUND_PLAN p JOIN SCM_PURCHASE_ORDER_LINE l ON l.PURCHASE_ORDER_LINE_ID = p.PURCHASE_ORDER_LINE_ID JOIN SCM_PURCHASE_ORDER o ON o.PURCHASE_ORDER_ID = l.PURCHASE_ORDER_ID"
                + " WHERE o.PURCHASE_ORDER_NO = ?", Long.class, no);
    }

    private long over(String no) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_PURCHASE_ORDER WHERE PURCHASE_ORDER_NO = ?", Long.class, no); }

    private long rver(String rc) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_RECEIPT WHERE RECEIPT_NO = ?", Long.class, rc); }

    private long iver(String in) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_RECEIPT_INSPECTION WHERE INSPECTION_NO = ?", Long.class, in); }

    private long sver(long sp) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_SUPPLIER WHERE EXTERNAL_VENDOR_ID = ?", Long.class, sp); }

    private static long num(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    private static BigDecimal dec(long v) { return BigDecimal.valueOf(v); }

    private static <T> T as(long admin, Callable<T> c) {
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

    private static BusinessException code(long admin, Callable<?> c, ErrorCode code) {
        try {
            as(admin, c);
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return e;
        }
        throw new AssertionError("거절되지 않음: " + code);
    }

    /** 둘을 동시에. 업무 거절은 오류 코드로 돌려주고, 교착 같은 다른 예외는 그대로 던진다 */
    private static List<Object> both(long who1, Callable<?> a, long who2, Callable<?> b) throws Exception {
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
