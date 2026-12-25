package com.shop.payable;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.service.SupplierPaymentService;
import com.shop.payable.service.SupplierPaymentService.Evidence;
import com.shop.payable.service.SupplierPaymentService.PaymentForm;
import com.shop.warehouse.service.ReceiptService.Corrected;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 받은 물건이 갚을 돈과 원가가 되고, 지급이 끝나기까지 (4차, 확정_다음한줄6표.md 8장. 번호는 그 시험 목록).
 * 스타일 1의 SKU 1을 한 장 38,000원에 100장 발주해 이천(창고 1)으로 받는다. 모두 커밋되므로 끝나면 이번 행을 지우고 현재고를 되돌린다. 실제 송금은 없다.
 */
class SupplierPaymentTest extends PayableTestSupport {

    @org.springframework.beans.factory.annotation.Autowired com.shop.landedcost.service.ReceiptCostQueryService costQueries;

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
        Map<String, Object> sum = costQueries.summary(no).getFirst();   // 되돌린 60장은 세지 않는다
        assertThat(List.of(num(sum, "receiptQty"), num(sum, "totalCostAmt"), num(sum, "averageUnitCostAmt"))).containsExactly(58L, 2_204_000L, 38_000L);
        assertThat(costQueries.list(new com.shop.landedcost.mapper.ReceiptCostMapper.Filter(no, null, null, null, null), 1, 50).get("items").toString()).contains("reversedYn=Y", "reversedYn=N");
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
}
