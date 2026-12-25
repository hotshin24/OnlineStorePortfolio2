package com.shop.payable;

import com.shop.common.web.ErrorCode;
import com.shop.payable.service.InspectionDecisionService;
import com.shop.payable.service.InspectionDecisionService.DecisionForm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 검수 대금 판단 기록 (WC-440 A). 100장 가운데 97장 합격, 3장 불량. 한 장 38,000원 */
class InspectionDecisionTest extends PayableTestSupport {

    @Autowired InspectionDecisionService decisions;

    @Test
    @DisplayName("불량 3장을 까닭과 증빙을 남기고 치르기로 하면 100장을 모두 담을 수 있다. 재고와 합격 수량은 그대로다. 담긴 뒤에는 그 판단을 바꾸지 못하고, 지급을 취소하면 바꿀 수 있다")
    void payDefects() {
        long sp = supplier("LARGE"), d = received(sp, 97, 3);
        String stock = stock();
        code(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        assertThat(code(BOSS, () -> decisions.record(BOSS, d, defect(4, "PAY"), PDF), ErrorCode.INSPECTION_DECISION_CONFLICT).properties()).containsEntry("availableQty", 3L);
        code(BOSS, () -> decisions.record(BOSS, d, new DecisionForm("DEFECT_PAYMENT", 3, "PAY", "OTHER", "까닭", null, BOSS), PDF), ErrorCode.SUPPLIER_PAYMENT_SELF_APPROVAL);
        code(BOSS, () -> decisions.record(BOSS, d, new DecisionForm("DEFECT_PAYMENT", 3, "PAY", "OTHER", " ", null, CLERK), PDF), ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);
        code(BOSS, () -> decisions.record(BOSS, d, defect(3, "PAY"), null), ErrorCode.INVALID_REQUEST);   // 증빙 없이는 안 됨
        assertThat(as(BOSS, () -> decisions.record(BOSS, d, defect(2, "PAY"), PDF))).isEqualTo(1);
        assertThat(as(BOSS, () -> decisions.record(BOSS, d, defect(1, "HOLD"), PDF))).isEqualTo(2);
        code(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);   // 1장은 보류
        as(BOSS, () -> decisions.record(BOSS, d, back(2), PDF));
        as(BOSS, () -> decisions.record(BOSS, d, defect(1, "PAY"), PDF));
        String p = as(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))));
        assertThat(code(BOSS, () -> decisions.record(BOSS, d, back(1), PDF), ErrorCode.INSPECTION_DECISION_CONFLICT).properties()).containsEntry("inPaymentQty", 100L);
        as(CLERK, () -> { payments.cancel(p, ver(p), "다시 봄"); return null; });
        String first = entry(d, 0);
        as(BOSS, () -> decisions.record(BOSS, d, back(1), PDF));
        code(BOSS, () -> decisions.record(BOSS, d, back(1), PDF), ErrorCode.INSPECTION_DECISION_CONFLICT);
        code(BOSS, () -> decisions.record(BOSS, d, back(3), PDF), ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);   // 바꾼 기록은 다시 바꾸지 않고 새로 정한다
        assertThat(entry(d, 0)).as("앞 판단은 그대로").isEqualTo(first);
        code(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        assertThat(stock()).isEqualTo(stock);
        Map<String, Object> l = decisions.list(d);
        assertThat(l.get("available")).isEqualTo(Map.of("DEFECT_PAYMENT", 2L, "DEEMED_PASSED", 0L, "NOTICE", 100L));
        assertThat(((List<?>) l.get("decisions")).stream().map(x -> (Object) ((Map<?, ?>) x).get("reversed")).toList()).isEqualTo(List.of(true, true, false, false, false));
        assertThat(decisions.evidence(d, 1)).isEqualTo(PDF);
    }

    @Test
    @DisplayName("합격 간주를 까닭을 남기고 보류하면 그 수량은 담을 수 없다. 이미 담긴 수량은 보류하지 못한다")
    void holdDeemed() {
        long sp = supplier("SME");
        String no = confirmed(sp), rc = receive(no, 100);
        long d = delivery(rc);
        jdbc.update("UPDATE SCM_RECEIPT SET ARRIVED_AT = ? WHERE RECEIPT_NO = ?", NOW.minusDays(11), rc);
        jdbc.update("UPDATE SCM_DELIVERY_RECEIPT SET RECEIVED_AT = ? WHERE DELIVERY_RECEIPT_ID = ?", NOW.minusDays(11), d);
        as(BOSS, () -> decisions.record(BOSS, d, new DecisionForm("DEEMED_PASSED", 40, "HOLD", null, "협력사가 검사에 필요한 자료를 주지 않음", null, CLERK), PDF));
        code(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        code(BOSS, () -> decisions.record(BOSS, d, new DecisionForm("DEEMED_PASSED", 61, "HOLD", null, "더", null, CLERK), PDF), ErrorCode.INSPECTION_DECISION_CONFLICT);
        as(BOSS, () -> decisions.record(BOSS, d, back(1), PDF));
        as(CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))));
        code(BOSS, () -> decisions.record(BOSS, d, new DecisionForm("DEEMED_PASSED", 1, "HOLD", null, "늦음", null, CLERK), PDF), ErrorCode.INSPECTION_DECISION_CONFLICT);
    }

    @Test
    @DisplayName("동시에: 같은 불량 3장을 두 번 정하면 하나만 되고, 판단을 바꾸는 것과 지급에 담는 것은 하나만 된다")
    void concurrent() throws Exception {
        for (int i = 0; i < 3; i++) {
            long sp = supplier("LARGE"), d = received(sp, 97, 3);
            assertThat(both(BOSS, () -> decisions.record(BOSS, d, defect(3, "PAY"), PDF), OTHER, () -> decisions.record(OTHER, d, defect(3, "PAY"), PDF))).containsOnlyOnce(ErrorCode.INSPECTION_DECISION_CONFLICT);
            List<Object> r = both(BOSS, () -> decisions.record(BOSS, d, back(1), PDF), CLERK, () -> payments.create(form(sp, 3_800_000, ledgers(sp))));
            assertThat(r.stream().filter(x -> x instanceof ErrorCode).toList()).hasSize(1).first().isIn(ErrorCode.INSPECTION_DECISION_CONFLICT, ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        }
    }

    // ---------------------------------------------------------------- 도우미

    private long received(long sp, int ok, int bad) {
        String no = confirmed(sp), rc = receive(no, ok + bad);
        inspect(rc, no, ok, bad);
        return delivery(rc);
    }

    private static DecisionForm defect(int qty, String decision) { return new DecisionForm("DEFECT_PAYMENT", qty, decision, "OTHER", "작은 얼룩이라 할인 판매하기로 함", null, CLERK); }

    private static DecisionForm back(int sn) { return new DecisionForm("REVERSAL", null, null, null, "판단을 바꿈", sn, CLERK); }

    private long delivery(String rc) { return jdbc.queryForObject("SELECT d.DELIVERY_RECEIPT_ID FROM SCM_DELIVERY_RECEIPT d JOIN SCM_RECEIPT r ON r.RECEIPT_ID = d.RECEIPT_ID WHERE r.RECEIPT_NO = ?", Long.class, rc); }

    private String entry(long d, int i) { return jdbc.queryForObject("SELECT JSON_EXTRACT(INSPECTION_DECISION_JSON, CONCAT('$[', ?, ']')) FROM SCM_DELIVERY_RECEIPT WHERE DELIVERY_RECEIPT_ID = ?", String.class, i, d); }

    private String stock() { return jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY, INSPECTION_PENDING_QTY FROM INV_STOCK ORDER BY STOCK_ID").toString(); }
}
