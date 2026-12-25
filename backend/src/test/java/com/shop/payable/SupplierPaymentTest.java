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
    @org.springframework.beans.factory.annotation.Autowired com.shop.payable.service.PurchaseLedgerService ledgerService;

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

        SupplierPaymentService.Quote q = as(CLERK, () -> payments.quote(form(sp, 0, ids.subList(0, 1)), null));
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
    @DisplayName("지급에 담은 뒤 입고를 정정하면 그 지급은 그대로이고, 되돌린 줄과 새 줄은 다음 지급에 담긴다. 검수한 20장의 지급은 늘어난 5장을 기다리지 않는다")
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
        as(CLERK, () -> { payments.request(CLERK, p2, ver(p2), null); return null; });
        code(CLERK, () -> payments.create(form(sp, 190_000, unpaidIds(sp))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);   // 5장이 검수 전
        assertThat(state(p)).isEqualTo("DRAFT");
    }

    // ---------------------------------------------------------------- 지급

    @Test
    @DisplayName("8·9·11·12: 세액을 넣어야 요청하고, 요청한 사람은 승인도 결과 기록도 못 한다. 결과를 모르면 완료나 실패뿐이다. 돌아온 돈은 승인을 새로 받아 -2 번호로 보낸다")
    void transferAndResend() {
        long sp = supplier("LARGE");
        String p = ready(sp);
        code(CLERK, () -> { payments.request(CLERK, p, ver(p), null); return null; }, ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);   // 협력사 확인과 세액이 먼저
        code(CLERK, () -> { payments.confirmBySupplier(p, ver(p), new Evidence("TAX_INVOICE", tax(), NOW.toLocalDate(), null, null)); return null; }, ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);
        code(CLERK, () -> { payments.confirmBySupplier(p, ver(p), new Evidence("TAX_INVOICE", tax(), NOW.toLocalDate(), dec(1), null)); return null; }, ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);   // 10%와 다른데 까닭 없음
        confirm(p, 3_800_000);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), null); return null; });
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
        code(BOSS, () -> { payments.complete(BOSS, p, ver(p), false, PDF, null); return null; }, ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);   // 은행 내역을 봤다는 표시
        code(BOSS, () -> { payments.complete(BOSS, p, ver(p), true, null, null); return null; }, ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);   // 은행 증거 파일이 없음
        code(CLERK, () -> { payments.complete(CLERK, p, ver(p), true, PDF, null); return null; }, ErrorCode.SUPPLIER_PAYMENT_SELF_APPROVAL);
        as(BOSS, () -> { payments.complete(BOSS, p, ver(p), true, PDF, null); return null; });
        assertThat(state(p)).as("사람이 확인한 완료일 뿐 은행 대사 완료가 아니다").isEqualTo("PAID");

        as(BOSS, () -> { payments.fail(BOSS, p, ver(p), "계좌번호 오류로 돌아옴", true); return null; });
        assertThat(unpaid(sp)).as("실패해도 대금은 이 지급에 담겨 있다").isEmpty();
        code(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; }, ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);
        as(CLERK, () -> { payments.retryFromConfirmed(p, ver(p)); payments.request(CLERK, p, ver(p), null); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); payments.startTransfer(BOSS, p, ver(p)); return null; });
        Map<String, Object> d = detail(p, BOSS);
        assertThat(d).containsEntry("transferReferenceNo", p + "-2");
        assertThat(d.get("transferAttempt").toString()).contains("\"transferReferenceNo\":\"" + p + "\"", "RETURNED", "계좌번호 오류", "\"startedByAdminUserId\":1", "startedByAdminNm", "confirmedByAdminNm");
        assertThat(d.get("statusHistory").toString()).contains("증거 파일 SHA-256").doesNotContain("payment-evidence");
        assertThat(d.get("transferAttempt").toString()).as("성공, 반송 두 기록이 같은 이체 번호이고 다음 번호는 -2").contains("\"result\":\"PAID\"", "\"result\":\"RETURNED\"", "evidenceSha256").doesNotContain("payment-evidence");
        assertThat(payments.bankProof(p)).isEqualTo(PDF);
        as(BOSS, () -> { payments.complete(BOSS, p, ver(p), true, PDF, null); return null; });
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
        as(CLERK, () -> { payments.request(CLERK, p1, ver(p1), null); return null; });
        as(BOSS, () -> { payments.sendBack(BOSS, p1, ver(p1), "약정일을 다시 보세요"); return null; });
        assertThat(detail(p1, CLERK).get("requestedByAdminUserId")).isNull();
        assertThat(detail(p1, CLERK).get("statusHistory").toString()).contains("약정일을 다시 보세요");
        as(CLERK, () -> { payments.cancel(p1, ver(p1), "다시 작성"); return null; });
        assertThat(unpaid(sp)).containsExactly(1_520_000L);
        as(CLERK, () -> { payments.confirmBySupplier(p2, ver(p2), new Evidence("TAX_INVOICE", t, NOW.toLocalDate(), dec(228_000), null)); return null; });
        as(CLERK, () -> { payments.reopen(p2, ver(p2), "40장도 함께"); return null; });
        long v2 = ver(p2);
        code(CLERK, () -> payments.quote(form(sp, 0, ids), null), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);   // 새 지급이라면 이미 담긴 대금
        assertThat(as(CLERK, () -> payments.quote(form(sp, 0, ids), p2)).supplyAmt()).as("고치는 지급에 담긴 것은 담기지 않은 것으로").isEqualByComparingTo("3800000");
        assertThat(ver(p2)).as("미리 계산은 아무것도 남기지 않는다").isEqualTo(v2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_PURCHASE_LEDGER l JOIN SCM_SUPPLIER_PAYMENT p ON p.SUPPLIER_PAYMENT_ID = l.SUPPLIER_PAYMENT_ID WHERE p.SUPPLIER_PAYMENT_NO = ?", Integer.class, p2)).isPositive();
        as(CLERK, () -> { payments.edit(p2, ver(p2), form(sp, 3_800_000, ids)); return null; });
        assertThat(num(detail(p2, CLERK), "ledgerTotalKrwAmt")).isEqualTo(3_800_000);
        assertThat(unpaid(sp)).isEmpty();
    }

    @Test
    @DisplayName("부분 지급: 100장 가운데 검수한 60장만 먼저 치르고 나머지 40장을 뒤에 치른다. 두 지급의 합이 처음 금액과 1원까지 같고, 법정 기한은 둘 다 받은 날부터다")
    void partialPayment() {
        long sp = supplier("SME");
        String no = confirmed(sp), rc = receive(no, 100);
        long first = ledgers(sp).getFirst();
        jdbc.update("UPDATE SCM_PURCHASE_ORDER_LINE SET UNIT_PRICE_AMT = 37999.99, OTHER_COST_AMT = OTHER_COST_AMT + 37999.99 - (FABRIC_COST_AMT + TRIM_COST_AMT + LABOR_COST_AMT + OTHER_COST_AMT) WHERE PURCHASE_ORDER_LINE_ID = (SELECT PURCHASE_ORDER_LINE_ID FROM SCM_PURCHASE_LEDGER WHERE PURCHASE_LEDGER_ID = ?)", first);
        jdbc.update("UPDATE SCM_PURCHASE_LEDGER SET KRW_AMT = 3799999, FOREIGN_AMT = 3799999 WHERE PURCHASE_LEDGER_ID = ?", first);   // 나누어떨어지지 않는 금액
        code(CLERK, () -> ledgerService.split(first, 60), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);   // 검수 전
        inspect(rc, no, 60);
        code(CLERK, () -> payments.create(form(sp, 3_799_999, List.of(first))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        Map<?, ?> row = (Map<?, ?>) ((List<?>) queries.payable(sp).get("ledgers")).getFirst();
        assertThat(((Number) row.get("payableQty")).intValue()).isEqualTo(60);
        assertThat(row.get("legalDueDt")).as("검수가 늦어도 받은 12-06부터 60일").isEqualTo(LocalDate.of(2027, 2, 4));
        code(CLERK, () -> ledgerService.split(first, 61), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        code(CLERK, () -> ledgerService.split(first, 100), ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);
        assertThat(amounts(sp)).as("막힌 나누기는 아무것도 남기지 않는다").containsExactly(3_799_999L);

        List<Long> now = as(CLERK, () -> ledgerService.split(first, 60));
        assertThat(amounts(sp)).containsExactly(3_799_999L, -3_799_999L, 2_279_999L, 1_520_000L);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT OCCURRED_AT) FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ?", Integer.class, sp)).as("산 날은 그대로").isEqualTo(1);
        code(CLERK, () -> ledgerService.split(first, 60), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        String p1 = as(CLERK, () -> payments.create(form(sp, 2_279_999, now)));
        List<Long> rest = unpaidIds(sp);
        code(CLERK, () -> payments.create(form(sp, 1_520_000, rest)), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);   // 40장은 검수 전
        Map<String, Object> s = queries.settlement(sp, no).getFirst();
        assertThat(List.of(num(s, "receivedQty"), num(s, "inspectedQty"), num(s, "uninspectedQty"), num(s, "defectiveQty"), num(s, "netAmt"), num(s, "inProgressAmt"), num(s, "paidAmt"), num(s, "unpaidAmt")))
                .containsExactly(100L, 60L, 40L, 0L, 3_799_999L, 2_279_999L, 0L, 3_799_999L);
        inspect(rc, no, 40);
        String p2 = as(CLERK, () -> payments.create(form(sp, 1_520_000, rest)));
        assertThat(num(detail(p1, CLERK), "ledgerTotalKrwAmt") + num(detail(p2, CLERK), "ledgerTotalKrwAmt")).isEqualTo(3_799_999);
        assertThat(List.of(detail(p1, CLERK).get("legalDueDt"), detail(p2, CLERK).get("legalDueDt")).toString()).isEqualTo("[2027-02-04, 2027-02-04]");
        assertThat(unpaid(sp)).isEmpty();
        // 한 장으로 받은 세금계산서를 나눈 두 지급이 함께 쓴다. 다른 납품의 지급은 쓰지 못한다
        String bill = tax();
        as(CLERK, () -> { payments.confirmBySupplier(p1, ver(p1), new Evidence("TAX_INVOICE", bill, NOW.toLocalDate(), dec(227_999), null)); return null; });
        as(CLERK, () -> { payments.confirmBySupplier(p2, ver(p2), new Evidence("TAX_INVOICE", bill, NOW.toLocalDate(), dec(152_000), null)); return null; });
        long other = supplier("LARGE");
        String p3 = ready(other);
        code(CLERK, () -> { payments.confirmBySupplier(p3, ver(p3), new Evidence("TAX_INVOICE", bill, NOW.toLocalDate(), dec(380_000), null)); return null; }, ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);
    }

    @Test
    @DisplayName("나눈 뒤 입고를 정정하면 나눈 행을 모두 처음 금액 그대로 뒤집고 맞는 수량을 한 번 적는다. 이미 담은 60장 값은 그대로이고 35장 값만 더 치른다")
    void correctionAfterSplit() {
        long sp = supplier("LARGE");
        String no = confirmed(sp), rc = receive(no, 100);
        inspect(rc, no, 60);
        List<Long> now = as(CLERK, () -> ledgerService.split(ledgers(sp).getFirst(), 60));
        String p1 = as(CLERK, () -> payments.create(form(sp, 2_280_000, now)));
        as(CLERK, () -> receipts.correct(rc, "95장이었음", List.of(new Corrected(plan(no), 95))));
        assertThat(amounts(sp)).containsExactly(3_800_000L, -3_800_000L, 2_280_000L, 1_520_000L, -2_280_000L, -1_520_000L, 3_610_000L);
        List<Long> rest = unpaidIds(sp);
        code(CLERK, () -> payments.create(form(sp, 3_610_000, rest.subList(3, 4))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);   // 새 줄만 골라 더 치를 수 없다
        inspect(rc, no, 35);
        code(CLERK, () -> payments.create(form(sp, 3_610_000, rest.subList(3, 4))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        String p2 = as(CLERK, () -> payments.create(form(sp, 1_330_000, rest)));
        assertThat(num(detail(p1, CLERK), "ledgerTotalKrwAmt") + num(detail(p2, CLERK), "ledgerTotalKrwAmt")).isEqualTo(95 * 38_000);
    }

    @Test
    @DisplayName("부분 지급 동시에: 같은 대금을 두 사람이 나누면 하나만. 나눈 두 줄을 두 사람이 따로 담아도 검수한 수량을 넘지 못한다. 검수 정정과 겹치면 송금 전에 막힌다")
    void concurrentPartial() throws Exception {
        long sp = supplier("LARGE");
        String no = confirmed(sp), rc = receive(no, 100);
        inspect(rc, no, 60);
        long first = ledgers(sp).getFirst();
        List<Object> r = both(CLERK, () -> ledgerService.split(first, 60), OTHER, () -> ledgerService.split(first, 50));
        assertThat(r).filteredOn(x -> x == ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT).hasSize(1);
        assertThat(amounts(sp).stream().mapToLong(Long::longValue).sum()).isEqualTo(3_800_000);
        List<Long> ids = ledgers(sp);
        long a = amounts(sp).get(2), b = amounts(sp).get(3);
        r = both(CLERK, () -> payments.create(form(sp, a, ids.subList(0, 3))), OTHER, () -> payments.create(form(sp, b, ids.subList(3, 4))));
        assertThat(r).filteredOn(x -> x == ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT).as("60장만 검수했는데 두 지급의 합은 100장").hasSize(1);

        // 담는 순간 검수가 60장에서 30장으로 줄어든다. 어느 쪽이 먼저든 30장보다 많은 지급은 요청할 수 없다
        long sp2 = supplier("LARGE");
        String no2 = confirmed(sp2), rc2 = receive(no2, 60);
        inspect(rc2, no2, 60);
        String in = jdbc.queryForObject("SELECT i.INSPECTION_NO FROM SCM_RECEIPT_INSPECTION i JOIN SCM_RECEIPT q ON q.RECEIPT_ID = i.RECEIPT_ID WHERE q.RECEIPT_NO = ?", String.class, rc2);
        long line = jdbc.queryForObject("SELECT il.RECEIPT_INSPECTION_LINE_ID FROM SCM_RECEIPT_INSPECTION_LINE il JOIN SCM_RECEIPT_INSPECTION i ON i.RECEIPT_INSPECTION_ID = il.RECEIPT_INSPECTION_ID WHERE i.INSPECTION_NO = ?", Long.class, in);
        both(CLERK, () -> payments.create(form(sp2, 2_280_000, ledgers(sp2))), OTHER, () -> inspections.correct(in, "30장만 봤음", List.of(new com.shop.warehouse.service.ReceiptInspectionService.Corrected(line, 30, 0, null))));
        List<String> made = jdbc.queryForList("SELECT SUPPLIER_PAYMENT_NO FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_VENDOR_ID = ?", String.class, sp2);
        for (String p : made) {
            confirm(p, 2_280_000);
            code(CLERK, () -> { payments.request(CLERK, p, ver(p), null); return null; }, ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        }
        if (made.isEmpty()) code(CLERK, () -> payments.create(form(sp2, 2_280_000, ledgers(sp2))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
    }

    @Test
    @DisplayName("매일 검증: 금액, 수량, 묶음, 사본, 기한을 하나씩 어긋나게 하면 그 규칙이 찾고, 되돌리면 0건이다")
    void dailyCheck() {
        long sp = supplier("SME");
        String no = confirmed(sp), rc = receive(no, 100);
        inspect(rc, no, 100);
        String p = as(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))));
        long g = ledgers(sp).getFirst();
        broken("PAYABLE_LEDGER_CONFIRM", "UPDATE SCM_PURCHASE_LEDGER SET LEDGER_QTY = ? WHERE PURCHASE_LEDGER_ID = " + g, 99, 100);
        broken("PAYABLE_LEDGER_COPY", "UPDATE SCM_PURCHASE_LEDGER SET SUBCONTRACT_ACT_APPLIED_YN = ? WHERE PURCHASE_LEDGER_ID = " + g, "N", "Y");
        broken("PAYABLE_PAYMENT_SUM", "UPDATE SCM_SUPPLIER_PAYMENT SET LEDGER_TOTAL_KRW_AMT = ? WHERE SUPPLIER_PAYMENT_NO = '" + p + "'", 3_799_999, 3_800_000);
        broken("PAYABLE_RECEIPT_COST", "UPDATE SCM_RECEIPT_COST SET RECEIPT_QTY = ?, CONFIRMED_UNIT_COST_AMT = ROUND(TOTAL_COST_AMT / RECEIPT_QTY, 4) WHERE RECEIPT_LINE_ID = (SELECT RECEIPT_LINE_ID FROM SCM_PURCHASE_LEDGER WHERE PURCHASE_LEDGER_ID = " + g + ")", 99, 100);
        broken("PAYABLE_LEGAL_DUE", "UPDATE SCM_SUPPLIER_PAYMENT SET DUE_BASE_DT = ?, LEGAL_DUE_DT = DATE_ADD(DUE_BASE_DT, INTERVAL 60 DAY) WHERE SUPPLIER_PAYMENT_NO = '" + p + "'", LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 6));
        broken("PAYABLE_LEGAL_OVERDUE", "UPDATE SCM_SUPPLIER_PAYMENT SET LEGAL_DUE_DT = ?, AGREED_PAYMENT_DT = LEAST(AGREED_PAYMENT_DT, LEGAL_DUE_DT) WHERE SUPPLIER_PAYMENT_NO = '" + p + "'", LocalDate.of(2026, 12, 5), LocalDate.of(2027, 2, 4));
    }

    @Test
    @DisplayName("합격 간주: 하도급 물건을 받고 10일이 지나도 결과를 알리지 않으면 검수 전 40장도 담을 수 있다. 실제 합격과 구분되고 미리 골라 두지 않으며, 재고는 검수 대기 그대로다. 하도급이 아니면 열리지 않는다")
    void deemedPassed() {
        for (String size : List.of("SME", "LARGE")) {
            long sp = supplier(size);
            String no = confirmed(sp), rc = receive(no, 100);
            inspect(rc, no, 60);
            long late = jdbc.queryForObject("SELECT RECEIPT_ID FROM SCM_RECEIPT WHERE RECEIPT_NO = ?", Long.class, rc);
            java.sql.Timestamp at = java.sql.Timestamp.valueOf(NOW.minusDays(10));
            jdbc.update("UPDATE SCM_RECEIPT SET ARRIVED_AT = ? WHERE RECEIPT_ID = ?", at, late);
            jdbc.update("UPDATE SCM_DELIVERY_RECEIPT SET RECEIVED_AT = ? WHERE RECEIPT_ID = ?", at, late);
            code(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);   // 10일째까지는 기한 안
            at = java.sql.Timestamp.valueOf(NOW.minusDays(11));
            jdbc.update("UPDATE SCM_RECEIPT SET ARRIVED_AT = ? WHERE RECEIPT_ID = ?", at, late);
            jdbc.update("UPDATE SCM_DELIVERY_RECEIPT SET RECEIVED_AT = ? WHERE RECEIPT_ID = ?", at, late);
            if (size.equals("LARGE")) {
                code(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
                continue;
            }
            Map<?, ?> row = (Map<?, ?>) ((List<?>) queries.payable(sp).get("ledgers")).getFirst();
            assertThat(List.of(((Number) row.get("payableQty")).intValue(), ((Number) row.get("deemedQty")).intValue(), row.get("preselect"))).containsExactly(100, 40, false);
            Map<String, Object> stock = jdbc.queryForMap("SELECT NORMAL_QTY, INSPECTION_PENDING_QTY FROM INV_STOCK WHERE SKU_ID = ? AND WAREHOUSE_ID = ?", M, ICH);
            SupplierPaymentService.Quote q = as(CLERK, () -> payments.quote(form(sp, 0, ledgers(sp)), null));
            assertThat(List.of(q.deemedQty(), q.paymentAmt().longValue(), q.items().size())).containsExactly(40L, 4_180_000L, 1);
            String p = as(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))));
            assertThat(detail(p, CLERK).get("statusHistory").toString()).contains("검수 전 합격 간주 40장");
            assertThat(jdbc.queryForMap("SELECT NORMAL_QTY, INSPECTION_PENDING_QTY FROM INV_STOCK WHERE SKU_ID = ? AND WAREHOUSE_ID = ?", M, ICH)).as("팔 수 있는 재고로 바뀌지 않는다").isEqualTo(stock);
        }
    }

    private void broken(String rule, String sql, Object wrong, Object right) {
        assertThat(checkRules.sample(rule, 10)).as(rule).isEmpty();
        jdbc.update(sql, wrong);
        assertThat(checkRules.sample(rule, 10)).as(rule).hasSize(1);
        jdbc.update(sql, right);
        assertThat(checkRules.count(rule)).as(rule).isZero();
    }

    private List<Long> unpaidIds(long sp) { return jdbc.queryForList("SELECT PURCHASE_LEDGER_ID FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? AND SUPPLIER_PAYMENT_ID IS NULL ORDER BY PURCHASE_LEDGER_ID", Long.class, sp); }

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

    @Test
    @DisplayName("대금 나누기와 입고 정정이 겹쳐도 교착이 나지 않는다 (D23-43). 먼저 온 쪽이 이기고 갚을 돈은 받은 수량과 같다")
    void splitWhileCorrecting() throws Exception {
        for (int i = 0; i < 8; i++) {
            long sp = supplier("LARGE");
            String no = confirmed(sp), rc = receive(no, 60);
            long g = ledgers(sp).getFirst();
            inspect(rc, no, 40);
            List<Object> r = both(CLERK, () -> ledgerService.split(g, 40), OTHER, () -> receipts.correct(rc, "58장이었음", List.of(new Corrected(plan(no), 58))));   // 교착이면 both가 던진다
            assertThat(r.get(1)).isInstanceOf(String.class);
            assertThat(r.get(0)).satisfiesAnyOf(x -> assertThat(x).isInstanceOf(List.class), x -> assertThat(x).isEqualTo(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT));
            assertThat(jdbc.queryForObject("SELECT SUM(KRW_AMT) FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ?", Long.class, sp)).isEqualTo(58 * 38_000L);
        }
    }
}
