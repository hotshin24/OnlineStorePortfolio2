package com.shop.payable;

import com.shop.common.web.ErrorCode;
import com.shop.payable.service.SupplierPaymentService.Evidence;
import com.shop.payable.service.SupplierPaymentService.PaymentForm;
import com.shop.payable.service.SupplierRefundService;
import com.shop.payable.service.SupplierRefundService.RefundForm;
import com.shop.payable.service.VendorReturnService.ReturnForm;
import com.shop.warehouse.service.ReceiptInspectionService.Corrected;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 다 치른 뒤 불량이 나와 협력사가 돌려준 돈과 서로 지움 (WC-446 A, WC-452 A). 100장 3,800,000원을 치른 뒤 불량 3장, 114,000원을 깎기로 함 */
class SupplierRefundTest extends PayableTestSupport {

    @Autowired SupplierRefundService refunds;
    @Autowired com.shop.payable.service.PurchaseLedgerService ledger;

    @Test
    @DisplayName("두 번에 나눠 돌려받고 서로 지움으로 닫는다: 원래 지급과 차감은 그대로, 보낸 돈은 0원, 승인하면 바로 끝나고 계좌와 이체 번호가 없다")
    void refundTwiceAndNet() {
        long sp = overpaid();
        assertThat(refundable(sp)).isEqualTo(114_000);
        long a = as(CLERK, () -> refunds.record(form(sp, 50_000, 55_000, "TX-1"), PDF));
        assertThat(refundable(sp)).isEqualTo(64_000);
        code(CLERK, () -> payments.create(net(sp, left(sp))), ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);   // 아직 합이 0이 아님
        as(CLERK, () -> refunds.record(form(sp, 64_000, 70_400, "TX-2"), PDF));
        assertThat(refundable(sp)).isZero();
        code(CLERK, () -> payments.create(form(sp, 1, left(sp))), ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);   // 보내는 지급으로는 만들 수 없음

        String p = as(CLERK, () -> payments.create(net(sp, left(sp))));
        code(CLERK, () -> { payments.confirmBySupplier(p, ver(p), new Evidence("TAX_INVOICE", tax(), NOW.toLocalDate(), dec(10_000), null)); return null; }, ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);   // 돌려받은 세액은 11,400원
        as(CLERK, () -> { payments.confirmBySupplier(p, ver(p), new Evidence("TAX_INVOICE", tax(), NOW.toLocalDate(), dec(11_400), null)); return null; });
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), null); return null; });
        code(CLERK, () -> { payments.approve(CLERK, p, ver(p)); return null; }, ErrorCode.SUPPLIER_PAYMENT_SELF_APPROVAL);
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
        Map<String, Object> d = detail(p, BOSS);
        assertThat(d).containsEntry("supplierPaymentStatusCd", "PAID").containsEntry("supplierPaymentTypeCd", "NETTING");
        assertThat(List.of(num(d, "paymentKrwAmt"), num(d, "vatAmt"))).containsExactly(0L, 11_400L);
        assertThat(d.get("maskedAccountNo")).isNull();
        assertThat(((Map<?, ?>) d.get("actions")).containsKey("fail")).isFalse();
        code(BOSS, () -> { payments.fail(BOSS, p, ver(p), "돌아옴", true); return null; }, ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);
        code(CLERK, () -> { refunds.reverse(a); return null; }, ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);   // 닫힌 줄은 뒤집지 못함
        assertThat(left(sp)).as("남은 줄 없음").isEmpty();
        Map<String, Object> s = queries.settlement(sp, null).getFirst();
        assertThat(List.of(num(s, "netAmt"), num(s, "paidAmt"), num(s, "unpaidAmt"))).containsExactly(3_686_000L, 3_686_000L, 0L);
        assertThat(refunds.bankProof(a)).isEqualTo(PDF);
    }

    @Test
    @DisplayName("같은 입금은 두 번 적히지 않고, 돌려받을 돈보다 많이 적지 못한다. 잘못 적으면 뒤집고 같은 입금을 바르게 다시 적는다. 회사 계좌가 다르면 같은 거래번호도 다른 입금이다")
    void duplicateAndTooMuch() {
        long sp = overpaid();
        assertThat(code(CLERK, () -> refunds.record(form(sp, 114_001, 114_001, "TX-9"), PDF), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT).properties()).containsKey("refundableAmt");
        long a = as(CLERK, () -> refunds.record(form(sp, 40_000, 44_000, "tx-1"), PDF));
        code(CLERK, () -> refunds.record(form(sp, 40_000, 44_000, "TX-1"), PDF), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        code(CLERK, () -> refunds.record(form(sp, 74_001, 74_001, "TX-2"), PDF), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        as(CLERK, () -> { refunds.reverse(a); return null; });
        code(CLERK, () -> { refunds.reverse(a); return null; }, ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        assertThat(refundable(sp)).isEqualTo(114_000);
        as(CLERK, () -> refunds.record(form(sp, 60_000, 66_000, "TX-1"), PDF));
        code(CLERK, () -> refunds.record(form(sp, 1, 1, "TX-1"), PDF), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        as(CLERK, () -> refunds.record(new RefundForm(sp, "KRW", dec(54_000), dec(59_400), NOW.minusHours(1), "REFUND", "TX-1", "1234"), PDF));
        for (RefundForm f : List.of(form(sp, 0, 0, "X"), form(sp, 10, 9, "X"), form(sp, 10, 12, "X"), form(sp, 10, 10, "한글"), new RefundForm(sp, "USD", dec(1), dec(1), NOW, "OPERATING", "X", "1234"),
                new RefundForm(sp, "KRW", dec(1), dec(1), NOW.plusMinutes(1), "OPERATING", "X", "1234"), new RefundForm(sp, "KRW", dec(1), dec(1), NOW, "NOWHERE", "X", "1234"), new RefundForm(sp, "KRW", dec(1), dec(1), NOW, "OPERATING", "X", "110-1234")))
            code(CLERK, () -> refunds.record(f, PDF), ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);
    }

    @Test
    @DisplayName("동시에: 다른 입금 두 건이 합쳐서 돌려받을 돈을 넘으면 하나만, 같은 입금 두 건도 하나만 적힌다")
    void concurrent() throws Exception {
        long sp = overpaid();
        List<Object> r = both(CLERK, () -> refunds.record(form(sp, 60_000, 60_000, "A"), PDF), OTHER, () -> refunds.record(form(sp, 60_000, 60_000, "B"), PDF));
        assertThat(r).containsOnlyOnce(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        r = both(CLERK, () -> refunds.record(form(sp, 20_000, 20_000, "C"), PDF), OTHER, () -> refunds.record(form(sp, 20_000, 20_000, "C"), PDF));
        assertThat(r).containsOnlyOnce(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        assertThat(refundable(sp)).isEqualTo(34_000);
    }

    @Test
    @DisplayName("보관한 은행 증빙이 받을 때의 지문과 다르면 열지 않는다. PDF가 아니면 받지 않고 원장에도 남지 않는다")
    void evidence() {
        long sp = overpaid();
        int n = left(sp).size();
        code(CLERK, () -> refunds.record(form(sp, 10_000, 10_000, "E"), "hello".getBytes()), ErrorCode.INVALID_REQUEST);
        assertThat(left(sp)).hasSize(n);
        long a = as(CLERK, () -> refunds.record(form(sp, 10_000, 10_000, "E"), PDF));
        jdbc.update("UPDATE SCM_PURCHASE_LEDGER SET BANK_EVIDENCE_JSON = JSON_SET(BANK_EVIDENCE_JSON, '$.sha256', ?) WHERE PURCHASE_LEDGER_ID = ?", "00".repeat(32), a);
        code(CLERK, () -> refunds.bankProof(a), ErrorCode.PAYABLE_EVIDENCE_TAMPERED);
    }

    @Test
    @DisplayName("하도급 대금과 차감을 서로 지울 때 법정 기한이 지났으면 실제 합의일이 그대로 남고, 기한이 지났다는 사실이 조회와 이력에 보인다 (10번)")
    void netAfterDue() {
        long sp = supplier("SME");
        String no = confirmed(sp), rc = receive(no, 100);
        inspect(rc, no, 97, 3);
        as(CLERK, () -> { inspections.notifyResult(rc, NOW, PDF); return null; });
        String v = as(CLERK, () -> returns.create(CLERK, new ReturnForm(delivery(rc), "DEDUCT_ONLY", "SUPPLIER", "얼룩", 0, dec(114_000), null)));
        as(CLERK, () -> { returns.agree(v, rv(v), NOW.minusHours(1)); return null; });
        as(BOSS, () -> { returns.approve(BOSS, v, rv(v), new com.shop.payable.service.VendorReturnService.Notice(NOW.minusMinutes(5), "DEFECT", PDF)); return null; });
        List<Long> pick = new java.util.ArrayList<>(as(CLERK, () -> ledger.split(left(sp).getFirst(), 3)));
        pick.add(jdbc.queryForObject("SELECT PURCHASE_LEDGER_ID FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? AND PURCHASE_LEDGER_EVENT_CD = 'DEDUCTION'", Long.class, sp));
        java.time.LocalDateTime arrived = NOW.minusDays(70);
        jdbc.update("UPDATE SCM_RECEIPT SET ARRIVED_AT = ? WHERE RECEIPT_NO = ?", arrived, rc);
        jdbc.update("UPDATE SCM_DELIVERY_RECEIPT SET RECEIVED_AT = ? WHERE DELIVERY_RECEIPT_ID = ?", arrived, delivery(rc));
        LocalDate agreed = NOW.toLocalDate();
        String p = as(CLERK, () -> payments.create(new PaymentForm(sp, "NETTING", agreed, pick, BigDecimal.ZERO)));
        as(CLERK, () -> { payments.confirmBySupplier(p, ver(p), new Evidence("TAX_INVOICE", tax(), agreed, BigDecimal.ZERO, null)); return null; });
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), null); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
        Map<String, Object> row = jdbc.queryForMap("SELECT AGREED_PAYMENT_DT, SUBCONTRACT_ACT_APPLIED_YN, DUE_BASE_TYPE_CD, DUE_BASE_DT, LEGAL_DUE_DT, SUPPLIER_PAYMENT_STATUS_CD FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ?", p);
        assertThat(row.get("AGREED_PAYMENT_DT").toString()).isEqualTo(agreed.toString());
        assertThat(row).containsEntry("SUBCONTRACT_ACT_APPLIED_YN", "Y").containsEntry("DUE_BASE_TYPE_CD", null).containsEntry("DUE_BASE_DT", null).containsEntry("LEGAL_DUE_DT", null).containsEntry("SUPPLIER_PAYMENT_STATUS_CD", "PAID");
        Map<String, Object> d = detail(p, BOSS);
        String due = arrived.toLocalDate().plusDays(60).toString();
        assertThat(d.get("legalDueDt").toString()).isEqualTo(due);
        assertThat(d).containsEntry("lateInterestArisen", true);
        assertThat(jdbc.queryForList("SELECT STATUS_CHANGE_REASON_CN FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'SCM_SUPPLIER_PAYMENT' AND AFTER_STATUS_CD = 'PAID' ORDER BY STATUS_HIST_ID DESC LIMIT 1", String.class).getFirst()).contains(due).contains("지난 대금");
        assertThat(checkRules.sample("PAYABLE_LEGAL_OVERDUE", 10)).as("서로 지우고 남은 94장 값도 기한이 지났으므로 매일 검증이 알린다").hasSize(1);
        jdbc.update("UPDATE SCM_RECEIPT SET ARRIVED_AT = ? WHERE RECEIPT_NO = ?", NOW.minusHours(1), rc);   // 끝난 뒤의 전체 확인은 이 시험이 일부러 어긋낸 날짜를 되돌리고 본다
        jdbc.update("UPDATE SCM_DELIVERY_RECEIPT SET RECEIVED_AT = ? WHERE DELIVERY_RECEIPT_ID = ?", NOW.minusHours(1), delivery(rc));
    }

    // ---------------------------------------------------------------- 도우미

    /** 100장을 모두 정상으로 보고 다 치른 뒤, 불량 3장을 놓친 것을 정정하고 114,000원을 깎기로 합의한 협력사 */
    private long overpaid() {
        long sp = supplier("LARGE");
        String no = confirmed(sp), rc = receive(no, 100);
        inspect(rc, no, 100);
        String p = as(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))));
        confirm(p, 3_800_000);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), null); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; });
        as(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; });
        as(BOSS, () -> { payments.complete(BOSS, p, ver(p), true, PDF, null); return null; });
        Map<String, Object> il = jdbc.queryForMap("SELECT i.INSPECTION_NO, l.RECEIPT_INSPECTION_LINE_ID FROM SCM_RECEIPT_INSPECTION i JOIN SCM_RECEIPT_INSPECTION_LINE l ON l.RECEIPT_INSPECTION_ID = i.RECEIPT_INSPECTION_ID JOIN SCM_RECEIPT r ON r.RECEIPT_ID = i.RECEIPT_ID WHERE r.RECEIPT_NO = ?", rc);
        String fixed = as(CLERK, () -> inspections.correct((String) il.get("INSPECTION_NO"), "불량 3장을 놓침", List.of(new Corrected(((Number) il.get("RECEIPT_INSPECTION_LINE_ID")).longValue(), 97, 3, Map.of("STAIN", 3)))));
        long line = jdbc.queryForObject("SELECT MAX(l.RECEIPT_INSPECTION_LINE_ID) FROM SCM_RECEIPT_INSPECTION_LINE l JOIN SCM_RECEIPT_INSPECTION i ON i.RECEIPT_INSPECTION_ID = l.RECEIPT_INSPECTION_ID WHERE i.INSPECTION_NO = ? AND l.DEFECTIVE_QTY > 0", Long.class, fixed);
        // 근거: PM-412 A·PM-418 A — 정상 사진은 실제 디코딩 가능한 정제 JPEG여야 하며 잘린 머리글은 정상 자료가 아니다.
        as(CLERK, () -> inspections.addPhoto(CLERK, fixed, line, "STAIN", com.shop.fixtures.DomainEvidenceConfiguration.photo()));
        as(CLERK, () -> { inspections.notifyResult(rc, NOW, PDF); return null; });
        long d = jdbc.queryForObject("SELECT d.DELIVERY_RECEIPT_ID FROM SCM_DELIVERY_RECEIPT d JOIN SCM_RECEIPT r ON r.RECEIPT_ID = d.RECEIPT_ID WHERE r.RECEIPT_NO = ?", Long.class, rc);
        String v = as(CLERK, () -> returns.create(CLERK, new ReturnForm(d, "DEDUCT_ONLY", "SUPPLIER", "얼룩", 0, dec(114_000), null)));
        as(CLERK, () -> { returns.agree(v, rv(v), NOW.minusHours(1)); return null; });
        as(BOSS, () -> { returns.approve(BOSS, v, rv(v), null); return null; });
        return sp;
    }

    /** 아직 어느 지급에도 담기지 않은 줄 */
    private List<Long> left(long sp) { return jdbc.queryForList("SELECT PURCHASE_LEDGER_ID FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? AND SUPPLIER_PAYMENT_ID IS NULL ORDER BY PURCHASE_LEDGER_ID", Long.class, sp); }

    private static RefundForm form(long sp, long amt, long received, String tx) { return new RefundForm(sp, "KRW", dec(amt), dec(received), NOW.minusHours(1), "OPERATING", tx, "1234"); }

    private static PaymentForm net(long sp, List<Long> ids) { return new PaymentForm(sp, "NETTING", LocalDate.of(2027, 1, 5), ids, BigDecimal.ZERO); }

    private long refundable(long sp) {
        return ((List<?>) queries.payable(sp).get("amounts")).stream().map(x -> ((BigDecimal) ((Map<?, ?>) x).get("refundableAmt")).longValue()).findFirst().orElse(0L);
    }

    private long delivery(String rc) { return jdbc.queryForObject("SELECT d.DELIVERY_RECEIPT_ID FROM SCM_DELIVERY_RECEIPT d JOIN SCM_RECEIPT r ON r.RECEIPT_ID = d.RECEIPT_ID WHERE r.RECEIPT_NO = ?", Long.class, rc); }

    private long rv(String no) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_VENDOR_RETURN WHERE VENDOR_RETURN_NO = ?", Long.class, no); }
}
