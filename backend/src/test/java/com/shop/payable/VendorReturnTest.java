package com.shop.payable;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.service.VendorReturnService.LotOut;
import com.shop.payable.service.VendorReturnService.Notice;
import com.shop.payable.service.VendorReturnService.ReturnForm;
import com.shop.warehouse.service.ReceiptService.Corrected;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 불량을 협력사에 돌려보내고 값을 깎는 일 (4차, WC-411 A, 확정_다음한줄6표.md 8장 4~6번). 100장을 받아 3장이 불량이다 */
class VendorReturnTest extends PayableTestSupport {

    /** 이천 창고의 불량 로케이션 */
    static final long BAD_SPOT = 7;

    /** @param receiptNo 입고 번호, delivery 납품 수령 기록 */
    record Setup(long supplier, String orderNo, String receiptNo, long delivery) {}

    @Test
    @DisplayName("4·5: 승인 전에는 재고도 대금도 그대로. 승인 뒤 내보내면 불량 3장과 114,000원이 한 번에 줄고, 두 번 내보낼 수 없다")
    void returnAndDeduct() {
        Setup s = setup("LARGE");
        int bad = defective();
        String v = draft(s, 3, 114_000);
        assertThat(v).matches("VR2612-\\d{4}");
        code(BOSS, () -> { returns.approve(BOSS, v, rv(v), null); return null; }, ErrorCode.VENDOR_RETURN_STATE_CONFLICT);   // 협력사 합의가 먼저
        as(CLERK, () -> { returns.agree(v, rv(v), NOW.minusHours(1)); return null; });
        code(CLERK, () -> { returns.approve(CLERK, v, rv(v), null); return null; }, ErrorCode.VENDOR_RETURN_SELF_APPROVAL);
        code(OTHER, () -> returns.carryOut(OTHER, v, rv(v), lots(s, 3), PDF), ErrorCode.VENDOR_RETURN_STATE_CONFLICT);
        as(BOSS, () -> { returns.approve(BOSS, v, rv(v), null); return null; });
        assertThat(defective()).isEqualTo(bad);
        assertThat(amounts(s.supplier)).containsExactly(3_800_000L);
        code(CLERK, () -> payments.create(form(s.supplier, 3_800_000, ledgers(s.supplier))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);   // 승인만 하고 내보내기 전에 다 치르면 나중의 차감을 돌려받을 길이 없다

        code(OTHER, () -> returns.carryOut(OTHER, v, rv(v), lots(s, 2), PDF), ErrorCode.VENDOR_RETURN_INPUT_INVALID);
        code(OTHER, () -> returns.carryOut(OTHER, v, rv(v), List.of(new LotOut(lot(s), 1, 3)), PDF), ErrorCode.VENDOR_RETURN_INPUT_INVALID);   // 불량 로케이션이 아님
        assertThat(as(OTHER, () -> returns.carryOut(OTHER, v, rv(v), lots(s, 3), PDF))).matches("DP261206-\\d{4}");
        assertThat(defective()).isEqualTo(bad - 3);
        assertThat(amounts(s.supplier)).containsExactly(3_800_000L, -114_000L);
        code(OTHER, () -> returns.carryOut(OTHER, v, rv(v), lots(s, 3), PDF), ErrorCode.VENDOR_RETURN_STATE_CONFLICT);
        code(CLERK, () -> { returns.cancel(v, rv(v), "취소"); return null; }, ErrorCode.VENDOR_RETURN_STATE_CONFLICT);
        as(CLERK, () -> { returns.received(v, rv(v), 3, NOW, null); return null; });
        Map<String, Object> d = returns.detail(v, CLERK, true, false, true);
        assertThat(d).containsEntry("vendorReturnStatusCd", "COMPLETED");
        assertThat(d.get("disposal").toString()).contains("VENDOR_RETURN:");
        // 차감이 지급에 그대로 들어간다
        String p = as(CLERK, () -> payments.create(form(s.supplier, 3_686_000, ledgers(s.supplier))));
        assertThat(num(detail(p, CLERK), "ledgerTotalKrwAmt")).isEqualTo(3_686_000);
    }

    @Test
    @DisplayName("6: 3장을 보냈는데 2장만 받으면 두 수량이 모두 남고, 다른 사람의 승인 뒤 차감이 76,000원이 된다. 재고는 건드리지 않는다")
    void quantityDiffers() {
        Setup s = setup("LARGE");
        String v = approved(s, 3, 114_000);
        as(OTHER, () -> returns.carryOut(OTHER, v, rv(v), lots(s, 3), PDF));
        int bad = defective();
        code(CLERK, () -> { returns.received(v, rv(v), 4, NOW, "더 받음"); return null; }, ErrorCode.VENDOR_RETURN_INPUT_INVALID);
        code(CLERK, () -> { returns.received(v, rv(v), 2, NOW, "  "); return null; }, ErrorCode.VENDOR_RETURN_INPUT_INVALID);
        code(CLERK, () -> { returns.received(v, rv(v), 2, NOW.minusDays(1), "운송 중 1장 분실"); return null; }, ErrorCode.VENDOR_RETURN_INPUT_INVALID);   // 내보내기 전
        code(BOSS, () -> { returns.settle(BOSS, v, rv(v), dec(76_000), null); return null; }, ErrorCode.VENDOR_RETURN_STATE_CONFLICT);
        as(CLERK, () -> { returns.received(v, rv(v), 2, NOW, "운송 중 1장 분실, 2장 값만 깎기로 합의"); return null; });
        assertThat(returns.detail(v, CLERK, true, false, true)).containsEntry("vendorReturnStatusCd", "CARRIED_OUT");
        code(CLERK, () -> { returns.settle(CLERK, v, rv(v), dec(76_000), null); return null; }, ErrorCode.VENDOR_RETURN_SELF_APPROVAL);
        as(BOSS, () -> { returns.settle(BOSS, v, rv(v), dec(76_000), null); return null; });
        Map<String, Object> d = returns.detail(v, BOSS, true, true, true);
        assertThat(List.of(num(d, "returnQty"), num(d, "supplierReceivedQty"), num(d, "agreedDeductionAmt"))).containsExactly(3L, 2L, 76_000L);
        assertThat(d).containsEntry("vendorReturnStatusCd", "COMPLETED");
        assertThat(amounts(s.supplier)).containsExactly(3_800_000L, -114_000L, 114_000L, -76_000L);
        assertThat(defective()).isEqualTo(bad);
    }

    @Test
    @DisplayName("불량보다 많이 돌려보내거나 대금보다 많이 깎을 수 없다. 취소하면 수량이 풀린다. 반품이 살아 있으면 입고 정정과 거래 종료가 막힌다")
    void limits() {
        Setup s = setup("LARGE");
        assertThat(code(CLERK, () -> returns.create(CLERK, form(s, 4, 152_000)), ErrorCode.VENDOR_RETURN_STATE_CONFLICT).properties()).containsEntry("returnableQty", 3L);
        code(CLERK, () -> returns.create(CLERK, form(s, 3, 3_800_001)), ErrorCode.VENDOR_RETURN_STATE_CONFLICT);
        String v = draft(s, 2, 76_000);
        assertThat(num(returns.returnable(s.orderNo).getFirst(), "returnableQty")).isEqualTo(1);
        code(CLERK, () -> returns.create(CLERK, form(s, 2, 76_000)), ErrorCode.VENDOR_RETURN_STATE_CONFLICT);
        BusinessException e = code(BUYER, () -> { suppliers.changeTradeStatus(s.supplier, sver(s.supplier), "TERMINATED", "끝", NOW.toLocalDate()); return null; }, ErrorCode.SUPPLIER_STATE_CONFLICT);
        assertThat(e.properties().toString()).contains("VENDOR_RETURN", v);
        code(CLERK, () -> receipts.correct(s.receiptNo, "99장이었음", List.of(new Corrected(plan(s.orderNo), 99))), ErrorCode.RECEIPT_STATE_CONFLICT);   // 검사 결과를 알린 입고
        assertThat(amounts(s.supplier)).as("막힌 정정은 아무것도 남기지 않는다").containsExactly(3_800_000L);
        as(CLERK, () -> { returns.cancel(v, rv(v), "다시 작성"); return null; });
        assertThat(num(returns.returnable(s.orderNo).getFirst(), "returnableQty")).isEqualTo(3);
    }

    @Test
    @DisplayName("하도급 발주: 우리 원재료 탓이면 만들 수 없고, 반품 없이 차감은 발주서의 조건과 미리 준 감액 서면이 있어야 승인된다. 금액이 늘면 서면을 다시 준다")
    void subcontract() {
        Setup s = setup("SME");
        code(CLERK, () -> returns.create(CLERK, new ReturnForm(s.delivery, "DEDUCT_ONLY", "COMPANY_MATERIAL_DEFECT", "원단 얼룩", 0, dec(38_000), null)), ErrorCode.VENDOR_RETURN_INPUT_INVALID);
        String v = as(CLERK, () -> returns.create(CLERK, new ReturnForm(s.delivery, "DEDUCT_ONLY", "SUPPLIER", "봉제 불량 1장", 0, dec(38_000), null)));
        as(CLERK, () -> { returns.agree(v, rv(v), NOW.minusHours(1)); return null; });
        code(BOSS, () -> { returns.approve(BOSS, v, rv(v), null); return null; }, ErrorCode.VENDOR_RETURN_INPUT_INVALID);
        code(BOSS, () -> { returns.approve(BOSS, v, rv(v), new Notice(NOW.minusMinutes(5), "NOT_AGREED", PDF)); return null; }, ErrorCode.VENDOR_RETURN_INPUT_INVALID);
        as(BOSS, () -> { returns.approve(BOSS, v, rv(v), new Notice(NOW.minusMinutes(5), "DEFECT", PDF)); return null; });
        assertThat(returns.detail(v, BOSS, true, true, true)).containsEntry("vendorReturnStatusCd", "COMPLETED");
        assertThat(amounts(s.supplier)).containsExactly(3_800_000L, -38_000L);

        // 반품 후 차감: 승인할 때 받은 서면이 내보낼 때 차감 행에 복사된다. 물류는 서면을 다루지 않는다
        String w = draft(s, 2, 76_000);
        as(CLERK, () -> { returns.agree(w, rv(w), NOW.minusHours(1)); return null; });
        code(BOSS, () -> { returns.approve(BOSS, w, rv(w), null); return null; }, ErrorCode.VENDOR_RETURN_INPUT_INVALID);
        code(BOSS, () -> { returns.approve(BOSS, w, rv(w), new Notice(NOW, "DEFECT", PDF)); return null; }, ErrorCode.VENDOR_RETURN_INPUT_INVALID);   // 지금과 같으면 미리 준 것이 아니다
        as(BOSS, () -> { returns.approve(BOSS, w, rv(w), new Notice(NOW.minusMinutes(5), "DEFECT", PDF)); return null; });
        assertThat(returns.noticeFile(w)).isEqualTo(PDF);
        assertThat(returns.detail(w, BOSS, true, true, true).get("statusHistory").toString()).contains("감액 서면 SHA-256 ");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'SCM_VENDOR_RETURN' AND TARGET_ROW_ID = ?", Integer.class, returns.returnId(w))).isEqualTo(1);
        assertThat(returns.detail(w, OTHER, true, false, false)).as("서면을 볼 수 없는 사람의 응답에는 칸이 없다").doesNotContainKeys("deductionNoticeIssuedAt", "deductionConditionKeyVal", "deductionNoticeFileYn");
        as(OTHER, () -> returns.carryOut(OTHER, w, rv(w), lots(s, 2), PDF));
        as(CLERK, () -> { returns.received(w, rv(w), 1, NOW, "1장은 못 받았고 다시 만드는 값까지 깎기로 합의"); return null; });
        // 금액이 늘면 새 서면이 필요하고, 처음 서면은 처음 차감 행에 남는다
        code(BOSS, () -> { returns.settle(BOSS, w, rv(w), dec(90_000), null); return null; }, ErrorCode.VENDOR_RETURN_INPUT_INVALID);
        code(BOSS, () -> { returns.settle(BOSS, w, rv(w), dec(3_800_000), new Notice(NOW.minusMinutes(1), "DEFECT", PDF)); return null; }, ErrorCode.VENDOR_RETURN_STATE_CONFLICT);
        as(BOSS, () -> { returns.settle(BOSS, w, rv(w), dec(90_000), new Notice(NOW.minusMinutes(1), "DEFECT", PDF)); return null; });
        assertThat(amounts(s.supplier)).containsExactly(3_800_000L, -38_000L, -76_000L, 76_000L, -90_000L);
        assertThat(jdbc.queryForList("SELECT g.DEDUCTION_NOTICE_ISSUED_AT FROM SCM_PURCHASE_LEDGER g JOIN SCM_VENDOR_RETURN v ON v.VENDOR_RETURN_ID = g.VENDOR_RETURN_ID WHERE v.VENDOR_RETURN_NO = ? ORDER BY g.PURCHASE_LEDGER_ID", java.time.LocalDateTime.class, w))
                .containsExactly(NOW.minusMinutes(5), NOW.minusMinutes(1));
    }

    @Test
    @DisplayName("동시에: 같은 불량으로 반품 둘을 만들면 하나만, 두 사람이 함께 내보내면 한 번만, 내보내기와 취소가 겹치면 하나만")
    void concurrent() throws Exception {
        Setup s = setup("LARGE");
        List<Object> r = both(CLERK, () -> returns.create(CLERK, form(s, 3, 114_000)), BUYER, () -> returns.create(BUYER, form(s, 3, 114_000)));
        assertThat(r).filteredOn(x -> x == ErrorCode.VENDOR_RETURN_STATE_CONFLICT).hasSize(1);
        String v = r.stream().filter(String.class::isInstance).map(String.class::cast).findFirst().orElseThrow();
        as(CLERK, () -> { returns.agree(v, rv(v), NOW.minusHours(1)); return null; });
        as(BOSS, () -> { returns.approve(BOSS, v, rv(v), null); return null; });
        int bad = defective();
        long ver = rv(v);
        List<LotOut> lots = lots(s, 3);
        assertThat(both(OTHER, () -> returns.carryOut(OTHER, v, ver, lots, PDF), CLERK, () -> returns.carryOut(CLERK, v, ver, lots, PDF)))
                .filteredOn(x -> x == ErrorCode.VENDOR_RETURN_STATE_CONFLICT).hasSize(1);
        assertThat(defective()).isEqualTo(bad - 3);
        assertThat(amounts(s.supplier)).containsExactly(3_800_000L, -114_000L);

        Setup t = setup("LARGE");
        String w = approved(t, 3, 114_000);
        int before = defective();
        long wv = rv(w);
        List<LotOut> tl = lots(t, 3);
        assertThat(both(OTHER, () -> returns.carryOut(OTHER, w, wv, tl, PDF), CLERK, () -> { returns.cancel(w, wv, "취소"); return "CANCEL"; }))
                .filteredOn(x -> x == ErrorCode.VENDOR_RETURN_STATE_CONFLICT).hasSize(1);
        boolean out = "CARRIED_OUT".equals(returns.detail(w, CLERK, true, true, true).get("vendorReturnStatusCd"));
        assertThat(defective()).isEqualTo(out ? before - 3 : before);
        assertThat(amounts(t.supplier)).hasSize(out ? 2 : 1);
    }

    // ---------------------------------------------------------------- 도우미

    private Setup setup(String size) {
        long sp = supplier(size);
        String no = confirmed(sp), rc = receive(no, 100);
        inspect(rc, no, 97, 3);
        long d = jdbc.queryForObject("SELECT d.DELIVERY_RECEIPT_ID FROM SCM_DELIVERY_RECEIPT d JOIN SCM_RECEIPT r ON r.RECEIPT_ID = d.RECEIPT_ID WHERE r.RECEIPT_NO = ?", Long.class, rc);
        code(CLERK, () -> returns.create(CLERK, new ReturnForm(d, "RETURN_DEDUCT", "SUPPLIER", "얼룩", 1, dec(38_000), null)), ErrorCode.VENDOR_RETURN_STATE_CONFLICT);   // 검사 결과를 알리기 전
        as(CLERK, () -> { inspections.notifyResult(rc, NOW, PDF); return null; });
        return new Setup(sp, no, rc, d);
    }

    @Test
    @DisplayName("대체 납품: 불량 3장을 돌려보내고 3장을 다시 받으면 재고와 입고 이력은 남지만 대금은 한 번뿐이다. 승인 전에는 받을 수 없고, 받은 뒤에는 취소할 수 없다")
    void replacement() {
        Setup s = setup("LARGE");
        code(CLERK, () -> returns.create(CLERK, new ReturnForm(s.delivery, "RETURN_REPLACE", "SUPPLIER", "얼룩", 3, dec(1), NOW.toLocalDate().plusDays(5))), ErrorCode.VENDOR_RETURN_INPUT_INVALID);
        code(CLERK, () -> returns.create(CLERK, new ReturnForm(s.delivery, "RETURN_REPLACE", "SUPPLIER", "얼룩", 3, dec(0), null)), ErrorCode.VENDOR_RETURN_INPUT_INVALID);
        ReturnForm f = new ReturnForm(s.delivery, "RETURN_REPLACE", "SUPPLIER", "얼룩", 3, dec(0), NOW.toLocalDate().plusDays(5));
        String x = as(CLERK, () -> returns.create(CLERK, f));
        as(CLERK, () -> { returns.cancel(x, rv(x), "다시 작성"); return null; });   // 다시 받을 예정도 함께 취소된다
        assertThat(jdbc.queryForObject("SELECT INBOUND_PLAN_STATUS_CD FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", String.class, again(x))).isEqualTo("CANCELED");
        String v = as(CLERK, () -> returns.create(CLERK, f));
        long plan = again(v);
        code(OTHER, () -> receipts.register(ICH, List.of(plan), null, null, null), ErrorCode.RECEIPT_STATE_CONFLICT);
        code(CLERK, () -> payments.create(form(s.supplier, 3_800_000, ledgers(s.supplier))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);   // 불량을 어떻게 할지 아직 정하지 않음
        as(CLERK, () -> { returns.agree(v, rv(v), NOW.minusHours(1)); return null; });
        as(BOSS, () -> { returns.approve(BOSS, v, rv(v), null); return null; });
        as(OTHER, () -> returns.carryOut(OTHER, v, rv(v), lots(s, 3), PDF));
        String rc = receivePlan(plan, 3);
        assertThat(rc).isNotNull();
        assertThat(amounts(s.supplier)).as("다시 받은 3장의 대금은 생기지 않는다").containsExactly(3_800_000L);
        Map<String, Object> d = queries.settlement(s.supplier, s.orderNo).getFirst();
        assertThat(List.of(num(d, "receivedQty"), num(d, "replacementQty"), num(d, "defectiveQty"), num(d, "netAmt"), num(d, "paidAmt"), num(d, "unpaidAmt"))).containsExactly(100L, 3L, 3L, 3_800_000L, 0L, 3_800_000L);
        as(CLERK, () -> payments.create(form(s.supplier, 3_800_000, ledgers(s.supplier))));
        code(CLERK, () -> { returns.cancel(v, rv(v), "취소"); return null; }, ErrorCode.VENDOR_RETURN_STATE_CONFLICT);
    }

    private long again(String v) { return jdbc.queryForObject("SELECT REPLACEMENT_INBOUND_PLAN_ID FROM SCM_VENDOR_RETURN WHERE VENDOR_RETURN_NO = ?", Long.class, v); }

    private static ReturnForm form(Setup s, int qty, long amt) { return new ReturnForm(s.delivery, "RETURN_DEDUCT", "SUPPLIER", "얼룩", qty, dec(amt), null); }

    private String draft(Setup s, int qty, long amt) { return as(CLERK, () -> returns.create(CLERK, form(s, qty, amt))); }

    private String approved(Setup s, int qty, long amt) {
        String v = draft(s, qty, amt);
        as(CLERK, () -> { returns.agree(v, rv(v), NOW.minusHours(1)); return null; });
        as(BOSS, () -> { returns.approve(BOSS, v, rv(v), null); return null; });
        return v;
    }

    private long lot(Setup s) {
        return jdbc.queryForObject("SELECT MAX(il.STOCK_LOT_ID) FROM SCM_RECEIPT_INSPECTION_LINE il JOIN SCM_RECEIPT_INSPECTION i ON i.RECEIPT_INSPECTION_ID = il.RECEIPT_INSPECTION_ID JOIN SCM_RECEIPT r ON r.RECEIPT_ID = i.RECEIPT_ID WHERE r.RECEIPT_NO = ?", Long.class, s.receiptNo);
    }

    private List<LotOut> lots(Setup s, int qty) { return List.of(new LotOut(lot(s), BAD_SPOT, qty)); }

    private int defective() { return jdbc.queryForObject("SELECT DEFECTIVE_QTY FROM INV_STOCK WHERE SKU_ID = ? AND WAREHOUSE_ID = ?", Integer.class, M, ICH); }

    private long rv(String no) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_VENDOR_RETURN WHERE VENDOR_RETURN_NO = ?", Long.class, no); }

    @Test
    @DisplayName("반품을 내보내는 사이 같은 발주의 다른 입고를 검수해도 교착이 나지 않고 둘 다 된다")
    void carryOutWhileInspecting() throws Exception {
        for (int i = 0; i < 6; i++) {
            long sp = supplier("LARGE");
            String no = confirmed(sp), first = receive(no, 60);
            inspect(first, no, 57, 3);
            as(CLERK, () -> { inspections.notifyResult(first, NOW, PDF); return null; });
            Setup s = new Setup(sp, no, first, jdbc.queryForObject("SELECT d.DELIVERY_RECEIPT_ID FROM SCM_DELIVERY_RECEIPT d JOIN SCM_RECEIPT r ON r.RECEIPT_ID = d.RECEIPT_ID WHERE r.RECEIPT_NO = ?", Long.class, first));
            String second = receive(no, 40), v = approved(s, 3, 114_000);
            long ver = rv(v);
            List<LotOut> l = lots(s, 3);
            List<Object> r = both(OTHER, () -> returns.carryOut(OTHER, v, ver, l, PDF), CLERK, () -> { inspect(second, no, 40); return "OK"; });
            assertThat(r).allMatch(x -> x instanceof String);
        }
    }
}
