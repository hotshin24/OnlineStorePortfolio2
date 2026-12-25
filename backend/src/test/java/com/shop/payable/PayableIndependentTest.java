package com.shop.payable;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.service.PurchaseLedgerService;
import com.shop.payable.service.VendorReturnService.LotOut;
import com.shop.payable.service.VendorReturnService.Notice;
import com.shop.payable.service.VendorReturnService.ReturnForm;
import com.shop.warehouse.service.ReceiptInspectionService;
import com.shop.warehouse.service.ReceiptService.Corrected;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 23번의 독립 시험: 협력사 대금. 받은 수량, 검수한 수량, 처리를 정한 불량, 깎기로 한 금액을 서버와 따로 세어 두고, 걸음마다 원장과 지급을 견준다.
 * 약속: ① 원장 합계 = 38,000원 × 받은 수량 − 내보낸 반품의 차감 ② 돈을 보내는 순간 납품마다 담긴 수량 ≤ 검수 − 처리를 정하지 않은 불량 ③ 끝까지 치르면 치른 돈 = 줄 돈
 */
class PayableIndependentTest extends PayableTestSupport {

    static final long PRICE = 38_000, BAD_SPOT = 7;

    @Autowired PurchaseLedgerService ledgerService;

    static class In { String rc; int received, normal, defective, decided; boolean notified; final List<long[]> inspected = new ArrayList<>(); final List<String> nos = new ArrayList<>(); int payable() { return normal + defective - (defective - decided); } }
    static class Ret { String no; In in; int qty; String state; }

    final Map<String, Integer> did = new java.util.TreeMap<>();
    final StringBuilder log = new StringBuilder();
    final List<In> ins = new ArrayList<>();
    final List<Ret> rets = new ArrayList<>();
    final List<String> pays = new ArrayList<>();
    long sp, deducted;
    String order;
    boolean sub;

    @RepeatedTest(24)
    @DisplayName("[23] 무작위 흐름: 나눠 받기, 나눠 검수, 입고와 검수 정정, 나눠 치르기, 취소, 송금 실패와 재송금, 업체 반품을 섞어도 두 번 치르거나 덜 치르지 않는다")
    void walk(RepetitionInfo info) {
        int seed = info.getCurrentRepetition();
        Random r = new Random(23_028L * seed);
        sub = seed % 2 == 0;
        sp = supplier(sub ? "SME" : "LARGE");
        order = confirmed(sp);
        log.append("seed ").append(seed).append(sub ? " 하도급" : "");
        for (int step = 0; step < 22; step++) {
            step(r, r.nextInt(100));
            check();
        }
        finish();
        System.out.println("[23] seed " + seed + " " + did);
    }

    private void step(Random r, int dice) {
        int got = ins.stream().mapToInt(i -> i.received).sum();
        In in = ins.isEmpty() ? null : ins.get(r.nextInt(ins.size()));
        if (in == null || (dice < 15 && got < 90 && ins.size() < 3)) {
            In n = new In();
            n.received = 5 + r.nextInt(Math.min(50, 95 - got));
            n.rc = receive(order, n.received);
            ins.add(n);
            say("받음 " + n.received);
        } else if (dice < 32) {
            int left = in.received - in.normal - in.defective;
            if (left < 1 || in.notified) return;
            int q = 1 + r.nextInt(left), d = Math.min(q, r.nextInt(3));
            check(in, q - d, d);
        } else if (dice < 42) {
            int to = Math.max(1, in.received - 3 + r.nextInt(7));
            if (to == in.received) return;
            if (to < in.normal + in.defective) {   // 이 입고에서 검수한 것보다 적게는 고칠 수 없다. 다른 입고에 여유가 있어도 마찬가지 (D23-41)
                assertThat(tried("검수보다 적은 입고 정정", () -> as(CLERK, () -> receipts.correct(in.rc, "다시 세니 " + to, List.of(new Corrected(plan(order), to)))))).as(log + " | " + in.received + "개 받아 " + (in.normal + in.defective) + "개 검수했는데 " + to + "개로 고쳐짐").isFalse();
                return;
            }
            if (tried("입고 정정", () -> as(CLERK, () -> receipts.correct(in.rc, "다시 세니 " + to, List.of(new Corrected(plan(order), to)))))) { say("  " + in.received + "→" + to); in.received = to; }
        } else if (dice < 49) {
            if (in.nos.isEmpty()) return;
            int k = r.nextInt(in.nos.size());
            long[] c = in.inspected.get(k);
            if (c[1] < 2) return;
            int down = 1 + r.nextInt((int) c[1] - 1);
            if (tried("검수 정정", () -> as(CLERK, () -> inspections.correct(in.nos.get(k), "덜 봤음", List.of(new ReceiptInspectionService.Corrected(c[0], (int) c[1] - down, (int) c[2], c[2] == 0 ? null : Map.of("STAIN", (int) c[2]))))))) {
                say("  −" + down);
                in.normal -= down;
                in.nos.remove(k); in.inspected.remove(k);   // 정정한 검수는 다시 고르지 않는다
            }
        } else if (dice < 56) {
            if (in.normal + in.defective == in.received && !in.notified) notified(in);
        } else if (dice < 64) {
            int left = in.defective - in.decided - rets.stream().filter(x -> x.in == in && x.state.equals("APPROVED")).mapToInt(x -> x.qty).sum();
            if (in.notified && left > 0) returned(in, 1 + r.nextInt(left));
        } else if (dice < 72) {
            Ret x = rets.stream().filter(y -> y.state.equals("APPROVED")).findFirst().orElse(null);
            if (x == null) return;
            if (r.nextInt(3) == 0) { as(CLERK, () -> { returns.cancel(x.no, rv(x.no), "취소"); return null; }); x.state = "CANCELED"; say("반품 취소"); }
            else carry(x);
        } else if (dice < 88) {
            pay(in, r, 1 + r.nextInt(Math.max(1, in.received)));
        } else if (!pays.isEmpty()) {
            push(pays.get(r.nextInt(pays.size())), r);
        }
    }

    private void check(In in, int n, int d) {
        inspect(in.rc, order, n, d);
        in.normal += n; in.defective += d;
        Map<String, Object> m = jdbc.queryForMap("SELECT i.INSPECTION_NO n, il.RECEIPT_INSPECTION_LINE_ID l FROM SCM_RECEIPT_INSPECTION i JOIN SCM_RECEIPT_INSPECTION_LINE il ON il.RECEIPT_INSPECTION_ID = i.RECEIPT_INSPECTION_ID ORDER BY il.RECEIPT_INSPECTION_LINE_ID DESC LIMIT 1");
        in.nos.add((String) m.get("n"));
        in.inspected.add(new long[]{((Number) m.get("l")).longValue(), n, d});
        say("검수 " + n + "+" + d);
    }

    private void notified(In in) {
        as(CLERK, () -> { inspections.notifyResult(in.rc, NOW, PDF); return null; });
        in.notified = true;
        say("통지");
    }

    private void returned(In in, int q) {
        long d = jdbc.queryForObject("SELECT d.DELIVERY_RECEIPT_ID FROM SCM_DELIVERY_RECEIPT d JOIN SCM_RECEIPT r ON r.RECEIPT_ID = d.RECEIPT_ID WHERE r.RECEIPT_NO = ?", Long.class, in.rc);
        Ret x = new Ret();
        x.in = in; x.qty = q;
        x.no = as(CLERK, () -> returns.create(CLERK, new ReturnForm(d, "RETURN_DEDUCT", "SUPPLIER", "얼룩", q, dec(PRICE * q), null)));
        as(CLERK, () -> { returns.agree(x.no, rv(x.no), NOW.minusMinutes(10)); return null; });
        as(BOSS, () -> { returns.approve(BOSS, x.no, rv(x.no), sub ? new Notice(NOW.minusMinutes(5), "DEFECT", PDF) : null); return null; });
        x.state = "APPROVED";   // 내보내 차감이 적힐 때까지는 정하지 않은 불량이다 (28번, 12-25)
        rets.add(x);
        say("반품 승인 " + q);
    }

    private void carry(Ret x) {
        long lot = jdbc.queryForObject("SELECT MAX(il.STOCK_LOT_ID) FROM SCM_RECEIPT_INSPECTION_LINE il JOIN SCM_RECEIPT_INSPECTION i ON i.RECEIPT_INSPECTION_ID = il.RECEIPT_INSPECTION_ID JOIN SCM_RECEIPT r ON r.RECEIPT_ID = i.RECEIPT_ID"
                + " WHERE r.RECEIPT_NO = ? AND il.DEFECTIVE_QTY > 0", Long.class, x.in.rc);
        as(OTHER, () -> returns.carryOut(OTHER, x.no, rv(x.no), List.of(new LotOut(lot, BAD_SPOT, x.qty)), PDF));
        x.state = "CARRIED_OUT";
        x.in.decided += x.qty;
        deducted += PRICE * x.qty;
        say("반품 내보냄 " + x.qty);
    }

    /** 이 납품에서 want장을 치르려고 고른다. 서버가 요구하는 짝(되돌린 줄, 깎을 줄)은 모두 함께 담는다 */
    private void pay(In in, Random r, int want) {
        int room = in.payable() - inPayment(in);
        List<Map<String, Object>> open = jdbc.queryForList("SELECT g.PURCHASE_LEDGER_ID id, g.PURCHASE_LEDGER_EVENT_CD e, g.LEDGER_QTY q, COALESCE(q.ORIGINAL_RECEIPT_ID, q.RECEIPT_ID) = (SELECT RECEIPT_ID FROM SCM_RECEIPT WHERE RECEIPT_NO = ?) mine,"
                + " EXISTS (SELECT 1 FROM SCM_PURCHASE_LEDGER x WHERE x.ORIGINAL_PURCHASE_LEDGER_ID = g.PURCHASE_LEDGER_ID) dead, (SELECT o.SUPPLIER_PAYMENT_ID FROM SCM_PURCHASE_LEDGER o WHERE o.PURCHASE_LEDGER_ID = g.ORIGINAL_PURCHASE_LEDGER_ID) op"
                + " FROM SCM_PURCHASE_LEDGER g LEFT JOIN SCM_RECEIPT_LINE l ON l.RECEIPT_LINE_ID = g.RECEIPT_LINE_ID LEFT JOIN SCM_RECEIPT q ON q.RECEIPT_ID = l.RECEIPT_ID WHERE g.SUPPLIER_VENDOR_ID = ? AND g.SUPPLIER_PAYMENT_ID IS NULL ORDER BY g.PURCHASE_LEDGER_ID", in.rc, sp);
        List<Long> ids = new ArrayList<>();
        Long live = null; int liveQty = 0; long net = 0;
        for (Map<String, Object> m : open) {
            boolean mine = m.get("mine") != null && ((Number) m.get("mine")).intValue() == 1, dead = ((Number) m.get("dead")).intValue() == 1;
            long id = ((Number) m.get("id")).longValue();
            String e = (String) m.get("e");
            int q = (int) Double.parseDouble(m.get("q").toString());
            if (e.equals("DEDUCTION") || (e.equals("CORRECTION") && (mine || m.get("op") != null)) || (mine && dead)) { ids.add(id); if (mine && !e.equals("DEDUCTION")) net += q; }
            else if (mine && e.equals("CONFIRM") && (live == null || r.nextBoolean())) { live = id; liveQty = q; }
        }
        if (live == null) return;
        int take = Math.min(want, liveQty);
        long picked = live;
        boolean split = take < liveQty;
        // 나눌 때는 이 줄만으로 한도를 본다
        if (split) {
            List<Long> part;
            try {
                part = as(CLERK, () -> ledgerService.split(picked, take));
            } catch (BusinessException x) {
                assertThat(x.code()).isEqualTo(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
                assertThat(take).as(log + " | " + take + "장을 나누지 못함. 남은 " + room).isGreaterThan(room);
                count("나누기 거절");
                return;
            }
            assertThat(take).as(log + " | 한도를 넘겨 나눔. 남은 " + room).isLessThanOrEqualTo(room);
            ids.addAll(part);
        } else ids.add(picked);
        long sum = jdbc.queryForObject("SELECT SUM(KRW_AMT) FROM SCM_PURCHASE_LEDGER WHERE PURCHASE_LEDGER_ID IN (" + String.join(",", ids.stream().map(String::valueOf).toList()) + ")", Long.class);
        boolean ok = net + take <= room && sum > 0;
        try {
            String p = as(CLERK, () -> payments.create(form(sp, sum, ids)));
            assertThat(ok).as(log + " | 막혀야 할 지급이 만들어짐: 담을 " + (net + take) + "장, 남은 " + room + "장, " + sum + "원").isTrue();
            pays.add(p);
            say("지급 " + take + "장 " + sum);
        } catch (BusinessException x) {
            assertThat(ok).as(log + " | 막히지 않아야 할 지급이 막힘: " + x.getMessage() + " 담을 " + (net + take) + "장, 남은 " + room + "장, " + sum + "원").isFalse();
            count("지급 거절");
        }
    }

    /** 지급을 한 걸음 민다. 돈을 보내는 순간 약속 ②를 본다 */
    private void push(String p, Random r) {
        String s = state(p);
        long total = jdbc.queryForObject("SELECT LEDGER_TOTAL_KRW_AMT FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ?", Long.class, p);
        if (List.of("DRAFT", "SUPPLIER_CONFIRMED", "REQUESTED", "APPROVED").contains(s) && r != null && r.nextInt(7) == 0) {
            as(CLERK, () -> { payments.cancel(p, ver(p), "취소"); return null; });
            say("지급 취소");
            return;
        }
        boolean over = ins.stream().anyMatch(i -> held(i, p) > 0 && inPayment(i) > i.payable());
        switch (s) {
            case "DRAFT" -> confirm(p, total);
            case "SUPPLIER_CONFIRMED" -> gate(over, "요청", () -> as(CLERK, () -> { payments.request(CLERK, p, ver(p), null); return null; }));
            case "REQUESTED" -> gate(over, "승인", () -> as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); return null; }));
            case "APPROVED" -> gate(over, "송금", () -> as(BOSS, () -> { payments.startTransfer(BOSS, p, ver(p)); return null; }));
            case "SENDING", "RESULT_UNKNOWN" -> {
                int d = r == null ? 9 : r.nextInt(10);
                if (d < 2 && s.equals("SENDING")) as(BOSS, () -> { payments.markUnknown(BOSS, p, ver(p), "응답 없음"); return null; });
                else if (d < 4) { as(BOSS, () -> { payments.fail(BOSS, p, ver(p), "나가지 않음", true); return null; }); count("송금 실패"); }
                else { as(BOSS, () -> { payments.complete(BOSS, p, ver(p), true, PDF, null); return null; }); count("지급 완료"); }
            }
            case "PAID" -> { if (r != null && r.nextInt(8) == 0) { as(BOSS, () -> { payments.fail(BOSS, p, ver(p), "은행이 돌려보냄", true); return null; }); count("돌아온 송금"); } }
            case "FAILED" -> as(CLERK, () -> { payments.retryFromConfirmed(p, ver(p)); return null; });
            default -> { }
        }
        say(p.substring(7) + " " + s + "→" + state(p));
    }

    private void gate(boolean over, String what, Runnable go) {
        try {
            go.run();
            assertThat(over).as(log + " | 검수보다 많이 담긴 지급의 " + what + "이 통과함").isFalse();
        } catch (BusinessException e) {
            assertThat(over).as(log + " | 막히지 않아야 할 " + what + "이 막힘: " + e.getMessage()).isTrue();
            count(what + " 거절");
        }
    }

    private int inPayment(In in) { return held(in, null); }

    private int held(In in, String payment) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(g.LEDGER_QTY), 0) FROM SCM_PURCHASE_LEDGER g JOIN SCM_RECEIPT_LINE l ON l.RECEIPT_LINE_ID = g.RECEIPT_LINE_ID JOIN SCM_RECEIPT q ON q.RECEIPT_ID = l.RECEIPT_ID JOIN SCM_SUPPLIER_PAYMENT p ON p.SUPPLIER_PAYMENT_ID = g.SUPPLIER_PAYMENT_ID"
                + " WHERE COALESCE(q.ORIGINAL_RECEIPT_ID, q.RECEIPT_ID) = (SELECT RECEIPT_ID FROM SCM_RECEIPT WHERE RECEIPT_NO = ?) AND (? IS NULL OR p.SUPPLIER_PAYMENT_NO = ?)", Integer.class, in.rc, payment, payment);
    }

    private void check() {
        long owed = PRICE * ins.stream().mapToLong(i -> i.received).sum() - deducted;
        assertThat(sum("1 = 1")).as(log + " | 원장 합계").isEqualTo(owed);
        for (String p : pays) {
            Map<String, Object> m = jdbc.queryForMap("SELECT p.LEDGER_TOTAL_KRW_AMT t, p.SUPPLIER_PAYMENT_STATUS_CD s, (SELECT COALESCE(SUM(g.KRW_AMT), 0) FROM SCM_PURCHASE_LEDGER g WHERE g.SUPPLIER_PAYMENT_ID = p.SUPPLIER_PAYMENT_ID) l FROM SCM_SUPPLIER_PAYMENT p WHERE p.SUPPLIER_PAYMENT_NO = ?", p);
            assertThat(num(m, "l")).as(log + " | 지급 " + p + "에 담긴 합계").isEqualTo("CANCELED".equals(m.get("s")) ? 0 : num(m, "t"));
        }
    }

    private long sum(String where) { return jdbc.queryForObject("SELECT COALESCE(SUM(KRW_AMT), 0) FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? AND " + where, Long.class, sp); }

    /** 모두 검수하고 불량을 정하고 남은 돈을 치른다. 마지막에 치른 돈은 줄 돈과 같다 */
    private void finish() {
        for (In in : ins) {
            int left = in.received - in.normal - in.defective;
            if (left > 0) check(in, left, 0);
            if (!in.notified) notified(in);
            int bad = in.defective - in.decided - rets.stream().filter(x -> x.in == in && x.state.equals("APPROVED")).mapToInt(x -> x.qty).sum();
            if (bad > 0) returned(in, bad);
        }
        for (Ret x : rets) if (x.state.equals("APPROVED")) carry(x);
        check();
        List<Long> ids = jdbc.queryForList("SELECT PURCHASE_LEDGER_ID FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? AND SUPPLIER_PAYMENT_ID IS NULL ORDER BY PURCHASE_LEDGER_ID", Long.class, sp);
        long rest = sum("SUPPLIER_PAYMENT_ID IS NULL");
        if (rest > 0) {
            pays.add(as(CLERK, () -> payments.create(form(sp, rest, ids))));
            say("나머지 " + rest);
        } else if (!ids.isEmpty()) {
            code(CLERK, () -> payments.create(form(sp, rest, ids)), ErrorCode.SUPPLIER_PAYMENT_STATE_CONFLICT);
            count(rest == 0 ? "끝에 0원이 남음" : "끝에 돌려받을 돈이 남음");
        }
        for (String p : pays) for (int i = 0; i < 9 && !List.of("PAID", "CANCELED").contains(state(p)); i++) push(p, null);
        check();
        long paid = jdbc.queryForObject("SELECT COALESCE(SUM(SUPPLY_AMT), 0) FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_VENDOR_ID = ? AND SUPPLIER_PAYMENT_STATUS_CD = 'PAID'", Long.class, sp);
        assertThat(paid).as(log + " | 치른 돈").isEqualTo(PRICE * ins.stream().mapToLong(i -> i.received).sum() - deducted - Math.min(rest, 0));
    }

    @Test
    @DisplayName("[23] 같은 예정을 두 번에 나눠 받았을 때, 첫 입고의 받은 수량을 그 입고에서 검수한 수량보다 적게 고칠 수 없다")
    void receiptBelowInspected() {
        sp = supplier("LARGE");
        order = confirmed(sp);
        String first = receive(order, 30);
        inspect(first, order, 30);
        receive(order, 20);
        assertThatThrownBy(() -> as(CLERK, () -> receipts.correct(first, "다시 세니 25", List.of(new Corrected(plan(order), 25))))).isInstanceOf(BusinessException.class);
    }

    // ---------------------------------------------------------------- 겹치는 순간

    @RepeatedTest(4)
    @DisplayName("[23] 반품을 내보내는 순간과 남은 대금을 담는 순간이 겹쳐도: 깎을 돈을 뺀 채 100장 값을 담지 못하고, 합은 97장 값이다")
    void carryOutMeetsPayment() throws Exception {
        sp = supplier("LARGE"); order = confirmed(sp);
        In in = new In(); in.received = 100; in.rc = receive(order, 100); ins.add(in);
        check(in, 97, 3); notified(in); returned(in, 3);
        Ret x = rets.getFirst();
        long lot = jdbc.queryForObject("SELECT MAX(STOCK_LOT_ID) FROM SCM_RECEIPT_INSPECTION_LINE WHERE DEFECTIVE_QTY > 0", Long.class), v = rv(x.no), whole = ledgers(sp).getFirst();
        List<Object> o = both(OTHER, () -> returns.carryOut(OTHER, x.no, v, List.of(new LotOut(lot, BAD_SPOT, 3)), PDF), CLERK, () -> payments.create(form(sp, 3_800_000, List.of(whole))));
        assertThat(o.get(0)).asString().startsWith("DP");
        deducted = 3 * PRICE;
        // 내보내기 전이면 불량을 정하지 않아서, 뒤면 깎을 줄을 빼고 담아서 막힌다
        assertThat(o.get(1)).isEqualTo(ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        check();
        System.out.println("[23] 내보내기와 담기: " + o.get(1) + ", 담지 않은 줄 합계 " + sum("SUPPLIER_PAYMENT_ID IS NULL"));
    }

    @RepeatedTest(30)
    @DisplayName("[23] 입고 정정과 나누기, 정정과 지급 요청이 겹쳐도 원장 합계는 받은 수량의 값이고, 요청된 지급은 검수한 수량을 넘지 않는다")
    void correctionMeetsSplitAndRequest() throws Exception {
        sp = supplier("LARGE"); order = confirmed(sp);
        In in = new In(); in.received = 100; in.rc = receive(order, 100); ins.add(in);
        check(in, 60, 0);
        long first = ledgers(sp).getFirst();
        List<Object> o = both(CLERK, () -> ledgerService.split(first, 60), OTHER, () -> receipts.correct(in.rc, "90장", List.of(new Corrected(plan(order), 90))));
        assertThat(o).allMatch(z -> !(z instanceof ErrorCode) || z == ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        in.received = jdbc.queryForObject("SELECT RECEIVED_QTY FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = ?", Integer.class, plan(order));
        check();
        System.out.println("[23] 나누기와 정정: " + o + " 받은 " + in.received);
    }

    @Test
    @DisplayName("[23] 매일 검증: 정하지 않은 불량까지 담긴 지급, 하루 늦춘 법정 기한과 기산일을 저장해 두면 찾고, 되돌리면 0건이다")
    void rulesFindForcedRows() {
        sub = true;
        sp = supplier("SME"); order = confirmed(sp);
        In in = new In(); in.received = 100; in.rc = receive(order, 100); ins.add(in);
        check(in, 97, 3); notified(in); returned(in, 3);
        Ret x = rets.getFirst();
        carry(x);
        String p = as(CLERK, () -> payments.create(form(sp, 97 * PRICE, ledgers(sp))));
        confirm(p, 97 * PRICE);
        as(CLERK, () -> { payments.request(CLERK, p, ver(p), null); return null; });
        assertThat(found()).isEmpty();
        jdbc.update("UPDATE SCM_VENDOR_RETURN SET VENDOR_RETURN_STATUS_CD = 'APPROVED' WHERE VENDOR_RETURN_NO = ?", x.no);
        assertThat(found()).as("불량 3장이 정하지 않은 것이 됨").contains("PAYABLE_OVER_INSPECTED");
        jdbc.update("UPDATE SCM_VENDOR_RETURN SET VENDOR_RETURN_STATUS_CD = 'CARRIED_OUT' WHERE VENDOR_RETURN_NO = ?", x.no);
        assertThat(found()).isEmpty();
        jdbc.update("UPDATE SCM_SUPPLIER_PAYMENT SET LEGAL_DUE_DT = LEGAL_DUE_DT + INTERVAL 1 DAY WHERE SUPPLIER_PAYMENT_NO = ?", p);
        assertThat(found()).as("기한만 하루 늦춤").contains("PAYABLE_LEGAL_DUE");
        jdbc.update("UPDATE SCM_SUPPLIER_PAYMENT SET DUE_BASE_DT = DUE_BASE_DT + INTERVAL 1 DAY WHERE SUPPLIER_PAYMENT_NO = ?", p);
        assertThat(found()).as("기산일까지 하루 늦춤").contains("PAYABLE_LEGAL_DUE");
        jdbc.update("UPDATE SCM_SUPPLIER_PAYMENT SET LEGAL_DUE_DT = LEGAL_DUE_DT - INTERVAL 1 DAY, DUE_BASE_DT = DUE_BASE_DT - INTERVAL 1 DAY WHERE SUPPLIER_PAYMENT_NO = ?", p);
        assertThat(found()).isEmpty();
    }

    private List<String> found() { return checkRules.rules().stream().filter(k -> !checkRules.sample(k, 5).isEmpty()).toList(); }

    // ---------------------------------------------------------------- 도우미

    private long rv(String no) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_VENDOR_RETURN WHERE VENDOR_RETURN_NO = ?", Long.class, no); }

    private boolean tried(String what, Runnable go) {
        try {
            go.run();
            say(what);
            return true;
        } catch (BusinessException e) {
            count(what + " 거절");
            return false;
        }
    }

    private void say(String s) { log.append(" | ").append(s); count(s.strip().split(" [0-9A-Z+\\-−→]")[0]); }

    private void count(String s) { did.merge(s, 1, Integer::sum); }
}
