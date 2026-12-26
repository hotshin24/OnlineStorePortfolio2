package com.shop.payable;

import com.shop.common.web.ErrorCode;
import com.shop.importing.service.CargoShipmentService;
import com.shop.importing.service.CargoShipmentService.Item;
import com.shop.importing.service.CargoShipmentService.QtyFix;
import com.shop.importing.service.ExchangeRateService;
import com.shop.importing.service.LandedCostChargeService;
import com.shop.landedcost.service.FreightEstimateService;
import com.shop.payable.service.SupplierPaymentService.Evidence;
import com.shop.payable.service.SupplierPaymentService.PaymentForm;
import com.shop.production.service.ProductionPlanService;
import com.shop.production.service.ProductionPlanService.PlanForm;
import com.shop.sourcing.service.PurchaseOrderService.LineForm;
import com.shop.sourcing.service.PurchaseOrderService.OrderForm;
import com.shop.sourcing.service.PurchaseOrderService.TermsForm;
import com.shop.sourcing.service.SupplierService.NewVendor;
import com.shop.sourcing.service.SupplierService.Terms;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.shop.payable.service.VendorReturnService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 외화 발주의 매입 확정과 입고 원가 (4차 해외 조달, WC-407 A, WC-413 A, WC-240 A). 12.5달러, 12-04 1,400원, 12-03 1,385원 */
class ForeignPurchaseTest extends PayableTestSupport {

    @Autowired ExchangeRateService rates;
    @Autowired CargoShipmentService cargo;
    @Autowired ProductionPlanService plans;
    @Autowired LandedCostChargeService charges;
    @Autowired FreightEstimateService estimates;
    @Autowired com.shop.cargoloss.CargoLossClaimService claims;
    @Autowired com.shop.payable.service.PurchaseLedgerService ledgerService;

    @Test
    @DisplayName("FOB: 출항 때 그날 환율로 한 번만 매입이 확정되고 입고 때는 원가만 생긴다. 출항일과 수량을 고치면 앞 확정을 그대로 뒤집고 다시 적는다. 고시를 고쳐도 확정한 값은 그대로다")
    void fob() {
        long sp = overseas("FOB"), rate = rate("USD", LocalDate.of(2026, 12, 4), "1400");
        rate("USD", LocalDate.of(2026, 12, 3), "1385");
        String no = order(sp, "FOB");
        long plan = plan(no);
        long ship = as(CLERK, () -> cargo.register(bl(plan, 60)));
        assertThat(ledger(sp)).containsExactly("CONFIRM 60 750.0000 1400.000000 1050000");
        long item = jdbc.queryForObject("SELECT CARGO_SHIPMENT_ITEM_ID FROM SCM_CARGO_SHIPMENT_ITEM WHERE CARGO_SHIPMENT_ID = ?", Long.class, ship);
        as(CLERK, () -> { cargo.correct(ship, seen(ship), LocalDateTime.of(2026, 12, 3, 9, 0), List.of(new QtyFix(item, 50)), "B/L과 다르게 적음"); return null; });
        assertThat(ledger(sp)).containsExactly("CONFIRM 60 750.0000 1400.000000 1050000", "CORRECTION -60 -750.0000 1400.000000 -1050000", "CONFIRM 50 625.0000 1385.000000 865625");
        String rc = receive(no, 50);
        assertThat(ledger(sp)).as("입고 때 또 확정하지 않는다").hasSize(3);
        assertThat(costs()).containsExactly("PROVISIONAL 50 865625 17312.5000");
        long fixed = as(CLERK, () -> rates.correct(rate, new BigDecimal("1410"), LocalDate.of(2026, 12, 4), "고시를 잘못 봄"));
        as(OTHER, () -> { rates.verify(OTHER, fixed); return null; });
        assertThat(ledger(sp).getLast()).isEqualTo("CONFIRM 50 625.0000 1385.000000 865625");
        assertThat(rc).isNotNull();
    }

    @Test
    @DisplayName("DDP: 출항 때는 확정하지 않고 입고한 날의 환율로 확정한다. 입고를 정정하면 외화와 원화를 처음 값 그대로 뒤집는다")
    void ddp() {
        long sp = overseas("DDP");
        rate("USD", LocalDate.of(2026, 12, 4), "1400");
        String no = order(sp, "DDP"), rc = receive(no, 60);
        assertThat(ledger(sp)).containsExactly("CONFIRM 60 750.0000 1400.000000 1050000");
        as(CLERK, () -> receipts.correct(rc, "잘못 셈", List.of(new com.shop.warehouse.service.ReceiptService.Corrected(plan(no), 58))));
        assertThat(ledger(sp)).containsExactly("CONFIRM 60 750.0000 1400.000000 1050000", "CORRECTION -60 -750.0000 1400.000000 -1050000", "CONFIRM 58 725.0000 1400.000000 1015000");
        assertThat(costs()).containsExactly("CONFIRMED 60 1050000 17500.0000", "PROVISIONAL 58 1015000 17500.0000");
    }

    @Test
    @DisplayName("두 배에 나눠 실으면 배마다 제 환율로 확정된다. 한 번에 받으면 거절하고, 배마다 나눠 받으면 원가의 환율이 원장과 같다. 뒤 배의 입고를 정정해도 그 배의 환율이다")
    void twoShips() {
        long sp = overseas("FOB");
        rate("USD", LocalDate.of(2026, 12, 3), "1385");
        rate("USD", LocalDate.of(2026, 12, 4), "1400");
        String no = order(sp, "FOB");
        long plan = plan(no);
        var first = bl(plan, 60);
        as(CLERK, () -> cargo.register(new CargoShipmentService.Form(first.billOfLadingNo(), first.forwarderVendorId(), "SEA", "Ho Chi Minh", "Busan", LocalDateTime.of(2026, 12, 3, 9, 0), null, 1, 10, first.items())));
        as(CLERK, () -> cargo.register(bl(plan, 40)));
        assertThat(ledger(sp)).containsExactly("CONFIRM 60 750.0000 1385.000000 1038750", "CONFIRM 40 500.0000 1400.000000 700000");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> receive(no, 100)).hasMessageContaining("배마다 입고를 따로");
        jdbc.update("UPDATE SCM_RECEIPT SET WORK_STATUS_CD = 'CANCELED', CANCELED_AT = ?, CANCEL_REASON_CN = '시험' WHERE RECEIPT_ID = (SELECT m FROM (SELECT MAX(RECEIPT_ID) m FROM SCM_RECEIPT) t)", java.sql.Timestamp.valueOf(NOW));
        receive(no, 60);
        String second = receive(no, 40);
        assertThat(costs()).containsExactly("PROVISIONAL 60 1038750 17312.5000", "PROVISIONAL 40 700000 17500.0000");
        as(CLERK, () -> receipts.correct(second, "잘못 셈", List.of(new com.shop.warehouse.service.ReceiptService.Corrected(plan, 38))));
        assertThat(costs().getLast()).isEqualTo("PROVISIONAL 38 665000 17500.0000");
    }

    @Test
    @DisplayName("부대비: 100장을 실은 배의 운임 100,001원을 40장과 60장이 도착한 만큼 나누면 합이 1원까지 같고, 다 나눈 뒤에야 배분 완료다. 일부라도 나눈 청구는 취소할 수 없다")
    void landedCost() {
        long sp = overseas("FOB");
        rate("USD", LocalDate.of(2026, 12, 4), "1400");
        long cr = as(CLERK, () -> rates.register("USD", "CUSTOMS_RATE", NOW.toLocalDate(), null, NOW.toLocalDate(), new BigDecimal("1390")));
        as(OTHER, () -> { rates.verify(OTHER, cr); return null; });
        String no = order(sp, "FOB");
        long plan = plan(no);
        var f = bl(plan, 100);
        long ship = as(CLERK, () -> cargo.register(f));
        long item = jdbc.queryForObject("SELECT CARGO_SHIPMENT_ITEM_ID FROM SCM_CARGO_SHIPMENT_ITEM WHERE CARGO_SHIPMENT_ID = ?", Long.class, ship);
        as(CLERK, () -> { cargo.declare(ship, seen(ship), new CargoShipmentService.CustomsForm("12345-26-000009", NOW.toLocalDate(), broker(), dec(1_737_500), dec(0), dec(173_750), List.of(
                new CargoShipmentService.CustomsItem(item, "6202.40-0000", dec(0), "원산지 증명서", dec(1_737_500), dec(0), dec(0), dec(0), dec(0), dec(0), dec(173_750))))); return null; });
        as(CLERK, () -> { cargo.clear(ship, seen(ship), NOW.toLocalDate(), null); return null; });
        long charge = as(CLERK, () -> charges.register(new LandedCostChargeService.Form(f.forwarderVendorId(), "SEA_FREIGHT", ship, null, "KRW", dec(100_001), null, "INV-LC-" + item, null, NOW.toLocalDate(), null)));

        inspect(receive(no, 40), no, 40);
        assertThat(costs()).containsExactly("CONFIRMED 40 740000 18500.0000");   // 700,000 + 40,000
        assertThat(status(charge)).isEqualTo("RECEIVED");
        long v = jdbc.queryForObject("SELECT ROW_VER FROM SCM_LANDED_COST_CHARGE WHERE LANDED_COST_CHARGE_ID = ?", Long.class, charge);
        code(CLERK, () -> { charges.cancel(charge, v, "잘못 넣음"); return null; }, ErrorCode.LANDED_COST_CHARGE_STATE_CONFLICT);
        assertThat(status(charge)).as("거절하면 취소도 남지 않는다").isEqualTo("RECEIVED");

        inspect(receive(no, 60), no, 60);
        assertThat(costs().getLast()).isEqualTo("CONFIRMED 60 1110001 18500.0167");   // 1,050,000 + 60,001
        assertThat(status(charge)).isEqualTo("ALLOCATED");
        assertThat(jdbc.queryForObject("SELECT SUM(LANDED_COST_AMT) FROM SCM_RECEIPT_COST WHERE CARGO_SHIPMENT_ITEM_ID = ?", BigDecimal.class, item)).isEqualByComparingTo("100001");
    }

    @Test
    @DisplayName("꼭 와야 할 비용 (WC-454): FOB 60벌은 검수가 끝나도 임시다. 운임만 와도, 통관만 끝나도 임시이고 관세 청구까지 오면 확정된다. 운임을 취소했으면 온 것이 아니다")
    void waitsForCharges() {
        long sp = overseas("FOB");
        long[] s = shipped(sp, "FOB", 60);
        inspect(receive(last, 60), last, 60);
        assertThat(costs()).as("운임이 0원으로 확정되면 안 된다").containsExactly("PROVISIONAL 60 1050000 17500.0000");
        long wrong = charge(s[0], "SEA_FREIGHT", 90_000);
        long v = jdbc.queryForObject("SELECT ROW_VER FROM SCM_LANDED_COST_CHARGE WHERE LANDED_COST_CHARGE_ID = ?", Long.class, wrong);
        as(CLERK, () -> { charges.cancel(wrong, v, "다른 배의 청구"); return null; });
        clear(s, 104_250);
        charge(s[0], "CUSTOMS_DUTY", 104_250);
        assertThat(costs()).as("운임을 취소했으므로 아직 임시").containsExactly("PROVISIONAL 60 1050000 17500.0000");
        charge(s[0], "SEA_FREIGHT", 60_000);
        assertThat(costs()).containsExactly("CONFIRMED 60 1214250 20237.5000");   // 1,050,000 + 104,250 + 60,000
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_LANDED_COST_CHARGE WHERE CARGO_SHIPMENT_ID = ? AND CHARGE_STATUS_CD = 'ALLOCATED'", Integer.class, s[0])).isEqualTo(2);
    }

    @Test
    @DisplayName("운임 추정 (WC-454): 100벌을 실은 배의 견적 828,000원에서 도착한 60벌에는 496,800원만 넣는다. 승인 전과 자기 승인으로는 원가에 들어가지 않고, 승인해도 임시다. 청구서가 오면 금액만 바뀌고 기록은 남는다")
    void freightEstimate() {
        long[] s = shipped(overseas("FOB"), "FOB", 100);
        String no = last;
        var quote = new FreightEstimateService.Form("SEA_FREIGHT", "QUOTE", "q-1201", dec(828_000));
        code(CLERK, () -> estimates.request(CLERK, s[0], quote, PDF), ErrorCode.LANDED_COST_CHARGE_STATE_CONFLICT);   // 도착한 물건이 없음
        inspect(receive(no, 60), no, 60);
        code(CLERK, () -> estimates.request(CLERK, s[0], quote, null), ErrorCode.LANDED_COST_CHARGE_INPUT_INVALID);
        assertThat(as(CLERK, () -> estimates.request(CLERK, s[0], quote, PDF)).get("proposedAmt").toString()).isEqualTo("496800");
        assertThat(costs()).as("승인 전").containsExactly("PROVISIONAL 60 1050000 17500.0000");
        code(CLERK, () -> estimates.approve(CLERK, s[0], "Q-1201", dec(496_800)), ErrorCode.LANDED_COST_CHARGE_STATE_CONFLICT);
        code(OTHER, () -> estimates.approve(OTHER, s[0], "Q-1201", dec(500_000)), ErrorCode.LANDED_COST_CHARGE_STATE_CONFLICT);
        as(OTHER, () -> estimates.approve(OTHER, s[0], "Q-1201", dec(496_800)));
        assertThat(costs()).as("승인해도 임시").containsExactly("PROVISIONAL 60 1546800 25780.0000");
        clear(s, 0);
        assertThat(costs()).as("추정은 온 것으로 치지 않는다").containsExactly("PROVISIONAL 60 1546800 25780.0000");

        inspect(receive(no, 40), no, 40);
        code(CLERK, () -> estimates.request(CLERK, s[0], new FreightEstimateService.Form("SEA_FREIGHT", "QUOTE", "Q-9999", dec(700_000)), PDF), ErrorCode.LANDED_COST_CHARGE_STATE_CONFLICT);
        assertThat(as(CLERK, () -> estimates.request(CLERK, s[0], quote, PDF)).get("proposedAmt").toString()).as("나중에 온 40벌은 남은 몫").isEqualTo("331200");
        as(OTHER, () -> estimates.approve(OTHER, s[0], "Q-1201", dec(331_200)));

        charge(s[0], "SEA_FREIGHT", 861_000);
        assertThat(costs()).containsExactly("CONFIRMED 60 1566600 26110.0000", "CONFIRMED 40 1044400 26110.0000");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_RECEIPT_COST WHERE CARGO_SHIPMENT_ITEM_ID = ? AND JSON_UNQUOTE(JSON_EXTRACT(LANDED_COST_JSON, '$.SEA_FREIGHT.\"추정\".\"문서번호\"')) = 'Q-1201'", Integer.class, s[1])).isEqualTo(2);
        code(CLERK, () -> estimates.request(CLERK, s[0], quote, PDF), ErrorCode.LANDED_COST_CHARGE_STATE_CONFLICT);
    }

    @Test
    @DisplayName("추정을 거두면 원가도 처음으로 돌아가고 다른 견적서로 다시 넣을 수 있다. 두 사람이 함께 승인해도 한 번이다")
    void withdrawEstimate() throws Exception {
        long[] s = shipped(overseas("FOB"), "FOB", 60);
        receive(last, 60);
        as(CLERK, () -> estimates.request(CLERK, s[0], new FreightEstimateService.Form("SEA_FREIGHT", "QUOTE", "Q-1", dec(60_000)), PDF));
        assertThat(both(OTHER, () -> estimates.approve(OTHER, s[0], "Q-1", dec(60_000)), BOSS, () -> estimates.approve(BOSS, s[0], "Q-1", dec(60_000)))).filteredOn(x -> x == ErrorCode.LANDED_COST_CHARGE_STATE_CONFLICT).hasSize(1);
        assertThat(costs()).containsExactly("PROVISIONAL 60 1110000 18500.0000");
        as(CLERK, () -> estimates.remove(CLERK, s[0], false, "견적서를 잘못 골랐다"));
        assertThat(costs()).containsExactly("PROVISIONAL 60 1050000 17500.0000");
        as(CLERK, () -> estimates.request(CLERK, s[0], new FreightEstimateService.Form("AIR_FREIGHT", "CONTRACT", "C-2", dec(90_000)), PDF));
        as(BOSS, () -> estimates.remove(BOSS, s[0], true, "계약서의 금액과 다르다"));
        assertThat(jdbc.queryForObject("SELECT CONCAT(JSON_UNQUOTE(JSON_EXTRACT(LANDED_COST_JSON, '$.SEA_FREIGHT.\"지난추정\"[0].\"까닭\"')), ' / ', JSON_UNQUOTE(JSON_EXTRACT(LANDED_COST_JSON, '$.AIR_FREIGHT.\"지난추정\"[0].\"판단\"')), ' ',"
                + " JSON_EXTRACT(LANDED_COST_JSON, '$.AIR_FREIGHT.\"지난추정\"[0].\"판단관리자\"')) FROM SCM_RECEIPT_COST WHERE CARGO_SHIPMENT_ITEM_ID = ?", String.class, s[1])).isEqualTo("견적서를 잘못 골랐다 / 반려 " + BOSS);
        // 승인 권한이 있는 사람도 자기가 넣은 것은 승인하지 못한다
        as(BOSS, () -> estimates.request(BOSS, s[0], new FreightEstimateService.Form("AIR_FREIGHT", "CONTRACT", "C-3", dec(80_000)), PDF));
        code(BOSS, () -> estimates.approve(BOSS, s[0], "C-3", dec(80_000)), ErrorCode.LANDED_COST_CHARGE_STATE_CONFLICT);
        as(CLERK, () -> estimates.remove(CLERK, s[0], false, "다시 넣음"));
        as(CLERK, () -> estimates.request(CLERK, s[0], new FreightEstimateService.Form("AIR_FREIGHT", "CONTRACT", "C-2", dec(90_000)), PDF));
        assertThat(estimates.view(s[0], CLERK)).containsEntry("approvable", false).containsEntry("documentNo", "C-2");
        assertThat(estimates.view(s[0], OTHER)).containsEntry("approvable", true);
    }

    @Test
    @DisplayName("CIF는 운임이 물건값에 들어 있다: 통관 전에는 임시이고, 신고필증의 관세가 0원이면 통관을 끝내는 순간 확정된다")
    void cifWithoutDuty() {
        long[] s = shipped(overseas("CIF"), "CIF", 60);
        inspect(receive(last, 60), last, 60);
        assertThat(costs()).containsExactly("PROVISIONAL 60 1050000 17500.0000");
        clear(s, 0);
        assertThat(costs()).containsExactly("CONFIRMED 60 1050000 17500.0000");
    }

    @Test
    @DisplayName("마지막 검수와 마지막 청구가 동시에 와도 한 번만 확정되고, 어느 쪽도 확정하지 않는 일이 없다")
    void lastInspectionAndLastCharge() throws Exception {
        for (int i = 0; i < 4; i++) {
            long[] s = shipped(overseas("FOB"), "FOB", 60);
            clear(s, 0);
            String no = last, rc = receive(no, 60);
            assertThat(both(CLERK, () -> { inspect(rc, no, 60); return "검수"; }, CLERK, () -> charge(s[0], "SEA_FREIGHT", 60_000))).noneMatch(x -> x instanceof ErrorCode);
            assertThat(costs().getLast()).isEqualTo("CONFIRMED 60 1110000 18500.0000");
            assertThat(jdbc.queryForObject("SELECT CHARGE_STATUS_CD FROM SCM_LANDED_COST_CHARGE WHERE CARGO_SHIPMENT_ID = ?", String.class, s[0])).isEqualTo("ALLOCATED");
        }
    }

    @Test
    @DisplayName("외화 지급 (WC-439 A): 계약이 선적 기준이면 도착 전에도 750달러를 치른다. 인보이스에는 세액이 없고, 완료에는 은행에서 나간 실제 원화가 있어야 하며, 돌아오면 비운다")
    void payOnShipment() {
        long sp = overseas("FOB");
        rate("USD", LocalDate.of(2026, 12, 4), "1400");
        String no = order(sp, "FOB");
        as(CLERK, () -> cargo.register(bl(plan(no), 60)));
        var q = as(CLERK, () -> payments.quote(usd(sp, "0", ledgers(sp)), null));
        assertThat(List.of(q.currencyCd(), q.paymentAmt().stripTrailingZeros().toPlainString(), q.suggestedVatAmt().toPlainString(), q.ledgerTotalKrwAmt().toPlainString())).containsExactly("USD", "750", "0", "1050000");
        String p = as(CLERK, () -> payments.create(usd(sp, "750", ledgers(sp))));
        code(CLERK, () -> { payments.confirmBySupplier(p, ver(p), new Evidence("INVOICE_EXEMPT", "INV-1", NOW.toLocalDate(), BigDecimal.ZERO, null)); return null; }, ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);
        as(CLERK, () -> { payments.confirmBySupplier(p, ver(p), new Evidence("FOREIGN_INVOICE", "HCM/2026-1", NOW.toLocalDate(), null, null)); payments.request(CLERK, p, ver(p), null); return null; });
        as(BOSS, () -> { payments.approve(BOSS, p, ver(p)); payments.startTransfer(BOSS, p, ver(p)); return null; });
        code(BOSS, () -> { payments.complete(BOSS, p, ver(p), true, PDF, null); return null; }, ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID);   // 실제로 나간 원화가 없음
        as(BOSS, () -> { payments.complete(BOSS, p, ver(p), true, PDF, dec(1_053_750)); return null; });
        assertThat(num(detail(p, BOSS), "paymentKrwAmt")).isEqualTo(1_053_750);
        as(BOSS, () -> { payments.fail(BOSS, p, ver(p), "은행이 돌려보냄", true); return null; });
        assertThat(detail(p, BOSS).get("paymentKrwAmt")).isNull();
    }

    @Test
    @DisplayName("계약이 선적 기준이 아니면 출항만으로는 치르지 못하고 검수한 40장만 나눠 치른다. 나눈 두 줄의 외화와 원화 합은 처음과 같다. 원화 대금과 섞지 못한다")
    void payAfterInspection() {
        long sp = overseas("FOB");
        rate("USD", LocalDate.of(2026, 12, 4), "1385.37");
        String no = order(sp, "FOB");
        jdbc.update("UPDATE SCM_PURCHASE_ORDER SET PAYMENT_TERM_CD = 'RECEIPT_BASED' WHERE PURCHASE_ORDER_NO = ?", no);
        as(CLERK, () -> cargo.register(bl(plan(no), 60)));
        long g = ledgers(sp).getFirst();
        code(CLERK, () -> payments.create(usd(sp, "750", List.of(g))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        inspect(receive(no, 40), no, 40);
        code(CLERK, () -> payments.create(usd(sp, "750", List.of(g))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        List<Long> part = as(CLERK, () -> ledgerService.split(g, 40));
        String p = as(CLERK, () -> payments.create(usd(sp, "500", part)));
        assertThat(num(detail(p, CLERK), "ledgerTotalKrwAmt")).isEqualTo(692_685);   // 500 x 1385.37
        assertThat(jdbc.queryForObject("SELECT SUM(KRW_AMT) FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ?", BigDecimal.class, sp)).as("750 x 1385.37 = 1,039,027.5").isEqualByComparingTo("1039028");
        long rest = jdbc.queryForObject("SELECT PURCHASE_LEDGER_ID FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? AND SUPPLIER_PAYMENT_ID IS NULL", Long.class, sp);
        code(CLERK, () -> payments.create(usd(sp, "250", List.of(rest))), ErrorCode.PURCHASE_LEDGER_STATE_CONFLICT);
        inspect(receive(no, 20), no, 20);
        as(CLERK, () -> payments.create(usd(sp, "250", List.of(rest))));
        assertThat(((List<?>) queries.payable(sp).get("ledgers"))).isEmpty();
    }

    @Test
    @DisplayName("외화 불량 차감(WC-451): 산 날의 환율로 빼고, 온 물건의 대금보다 많이 못 깎는다. 받은 수량이 달라 다시 깎아도 같은 환율이다. 합의한 날과 보낸 날의 환율도 보인다")
    void deductAtPurchaseRate() {
        long sp = overseas("FOB");
        rate("USD", LocalDate.of(2026, 12, 4), "1385.37");
        String no = order(sp, "FOB");
        as(CLERK, () -> cargo.register(bl(plan(no), 60)));
        String rc = receive(no, 60);
        inspect(rc, no, 57, 3);
        as(CLERK, () -> { inspections.notifyResult(rc, NOW, PDF); return null; });
        rate("USD", LocalDate.of(2026, 12, 6), "1450");
        long d = jdbc.queryForObject("SELECT d.DELIVERY_RECEIPT_ID FROM SCM_DELIVERY_RECEIPT d JOIN SCM_RECEIPT r ON r.RECEIPT_ID = d.RECEIPT_ID WHERE r.RECEIPT_NO = ?", Long.class, rc);
        code(CLERK, () -> returns.create(CLERK, cut(d, "750.01")), ErrorCode.VENDOR_RETURN_STATE_CONFLICT);
        code(CLERK, () -> returns.create(CLERK, cut(d, "37.505")), ErrorCode.VENDOR_RETURN_INPUT_INVALID);
        String v = as(CLERK, () -> returns.create(CLERK, cut(d, "37.5")));
        as(CLERK, () -> { returns.agree(v, rv(v), NOW.minusHours(1)); return null; });
        as(BOSS, () -> { returns.approve(BOSS, v, rv(v), null); return null; });
        assertThat(ledger(sp)).containsExactly("CONFIRM 60 750.0000 1385.370000 1039028", "DEDUCTION 0 -37.5000 1385.370000 -51951");
        Map<String, Object> x = returns.detail(v, BOSS, true, true, true);
        assertThat(List.of((BigDecimal) x.get("purchaseRateVal"), (BigDecimal) x.get("agreedRateVal"))).usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("1385.37"), new BigDecimal("1450"));
        String p = as(CLERK, () -> payments.create(usd(sp, "712.5", ledgers(sp))));
        assertThat(num(detail(p, CLERK), "ledgerTotalKrwAmt")).isEqualTo(987_077);
        assertThat(detail(p, CLERK)).containsEntry("lateInterestArisen", false);
    }

    // ---------------------------------------------------------------- 도우미

    private PaymentForm usd(long sp, String amt, List<Long> ids) { return new PaymentForm(sp, "BALANCE", LocalDate.of(2027, 1, 5), ids, new BigDecimal(amt)); }

    private static VendorReturnService.ReturnForm cut(long delivery, String amt) { return new VendorReturnService.ReturnForm(delivery, "DEDUCT_ONLY", "SUPPLIER", "얼룩", 0, new BigDecimal(amt), null); }

    private long rv(String no) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_VENDOR_RETURN WHERE VENDOR_RETURN_NO = ?", Long.class, no); }

    private String last;

    /** 확정한 발주를 실은 배: 선적 번호, 상품 줄 번호, 물건의 원화 */
    @Test
    @DisplayName("운송 손실 청구 (WC-453): 60벌 중 3벌 37.5달러를 보험사에 청구한다. 증빙과 다른 사람의 승인이 있어야 낼 수 있고, 덜 인정하면 까닭이 있어야 하며, 낸 뒤에는 취소하지 못한다")
    void cargoLossClaim() {
        long[] s = shipped(overseas("FOB"), "FOB", 60);
        long insurer = vendor("CARGO_INSURER");
        code(CLERK, () -> claims.create(loss(s, "INSURANCE", s[2], 3, "37.5")), ErrorCode.CARGO_LOSS_CLAIM_INPUT_INVALID);   // 포워더에게 보험금
        code(CLERK, () -> claims.create(loss(s, "INSURANCE", insurer, 61, "37.5")), ErrorCode.CARGO_LOSS_CLAIM_INPUT_INVALID);
        String no = as(CLERK, () -> claims.create(loss(s, "INSURANCE", insurer, 3, "37.5")));
        assertThat(no).matches("LC2612-\\d{4}");
        assertThat(claim(no)).isEqualTo("DRAFT 37.5000 1400.000000 52500");
        code(CLERK, () -> claims.create(loss(s, "INSURANCE", insurer, 5, "10")), ErrorCode.CARGO_LOSS_CLAIM_STATE_CONFLICT);   // 같은 상품을 같은 유형으로 두 번
        as(CLERK, () -> claims.create(loss(s, "CARRIER_COMPENSATION", s[2], 60, "10")));   // 유형이 다르면 함께 청구할 수 있다

        code(CLERK, () -> { claims.request(CLERK, no, cv(no)); return null; }, ErrorCode.CARGO_LOSS_CLAIM_STATE_CONFLICT);   // 증빙 없음
        as(CLERK, () -> claims.addEvidence(CLERK, no, cv(no), "LOSS_REPORT", PDF));
        code(OTHER, () -> { claims.approve(OTHER, no, cv(no)); return null; }, ErrorCode.CARGO_LOSS_CLAIM_STATE_CONFLICT);   // 요청 전
        as(CLERK, () -> { claims.request(CLERK, no, cv(no)); return null; });
        jdbc.update("UPDATE SCM_CARGO_SHIPMENT SET DEPARTED_AT = ? WHERE CARGO_SHIPMENT_ID = ?", NOW.plusDays(1), s[0]);
        code(CLERK, () -> claims.create(loss(s, "CARRIER_COMPENSATION", s[2], 3, "10")), ErrorCode.CARGO_LOSS_CLAIM_INPUT_INVALID);   // 떠나기 전에 잃었다고 함
        jdbc.update("UPDATE SCM_CARGO_SHIPMENT SET DEPARTED_AT = ? WHERE CARGO_SHIPMENT_ID = ?", NOW.minusHours(2), s[0]);
        code(CLERK, () -> { claims.change(no, cv(no), loss(s, "INSURANCE", insurer, 3, "9999")); return null; }, ErrorCode.CARGO_LOSS_CLAIM_STATE_CONFLICT);
        code(CLERK, () -> { claims.approve(CLERK, no, cv(no)); return null; }, ErrorCode.CARGO_LOSS_CLAIM_STATE_CONFLICT);   // 자기 승인
        code(BOSS, () -> { claims.sendBack(BOSS, no, cv(no), "내 요청이 아님", true); return null; }, ErrorCode.CARGO_LOSS_CLAIM_STATE_CONFLICT);
        as(OTHER, () -> { claims.sendBack(OTHER, no, cv(no), "금액을 다시 보세요", false); return null; });
        as(CLERK, () -> { claims.change(no, cv(no), loss(s, "INSURANCE", insurer, 4, "50")); return null; });
        as(CLERK, () -> { claims.request(CLERK, no, cv(no)); return null; });
        code(CLERK, () -> { claims.submit(no, cv(no), NOW.toLocalDate(), null); return null; }, ErrorCode.CARGO_LOSS_CLAIM_STATE_CONFLICT);   // 승인 전
        as(OTHER, () -> { claims.approve(OTHER, no, cv(no)); return null; });
        as(CLERK, () -> { claims.submit(no, cv(no), NOW.toLocalDate(), "INS-1"); return null; });
        assertThat(claim(no)).isEqualTo("SUBMITTED 50.0000 1400.000000 70000");
        code(CLERK, () -> { claims.cancel(no, cv(no), "잘못 냄"); return null; }, ErrorCode.CARGO_LOSS_CLAIM_STATE_CONFLICT);
        code(CLERK, () -> { claims.decide(no, cv(no), new BigDecimal("30"), NOW.toLocalDate(), " ", null); return null; }, ErrorCode.CARGO_LOSS_CLAIM_INPUT_INVALID);
        as(CLERK, () -> { claims.decide(no, cv(no), new BigDecimal("30"), NOW.toLocalDate(), "자기부담금 20달러", null); return null; });
        code(CLERK, () -> { claims.decide(no, cv(no), new BigDecimal("350"), NOW.toLocalDate(), "더 인정함", null); return null; }, ErrorCode.CARGO_LOSS_CLAIM_INPUT_INVALID);   // 상대의 답이 증빙에 없음
        as(CLERK, () -> claims.addEvidence(CLERK, no, cv(no), "DECISION", PDF));
        code(CLERK, () -> { claims.decide(no, cv(no), new BigDecimal("350"), NOW.toLocalDate(), " ", null); return null; }, ErrorCode.CARGO_LOSS_CLAIM_INPUT_INVALID);   // 까닭이 없음
        as(CLERK, () -> { claims.decide(no, cv(no), new BigDecimal("55"), NOW.toLocalDate(), "운임까지 인정함", null); return null; });
        as(CLERK, () -> { claims.decide(no, cv(no), new BigDecimal("35"), NOW.toLocalDate(), "다시 심사", null); return null; });
        assertThat(jdbc.queryForList("SELECT COALESCE(STATUS_CHANGE_REASON_CN, '-') FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'SCM_CARGO_LOSS_CLAIM' AND TARGET_ROW_ID = (SELECT CARGO_LOSS_CLAIM_ID FROM SCM_CARGO_LOSS_CLAIM WHERE CARGO_LOSS_CLAIM_NO = ?) ORDER BY STATUS_HIST_ID", String.class, no))
                .as("앞의 답과 누가 무엇을 했는지가 남는다").containsExactly("-", "승인 요청 (관리자 21)", "반려 (관리자 22): 금액을 다시 보세요", "승인 요청 (관리자 21)", "승인 (관리자 22)", "-", "-", "앞의 답 30 (2026-12-06)", "앞의 답 55 (2026-12-06)");
        Map<String, Object> d = claims.detail(no, OTHER, true, true);
        assertThat(d).containsEntry("requestedByMe", false).doesNotContainKeys("lossItem", "lossItemJson", "evidence", "evidenceJson", "requestedByAdminUserId");
        assertThat(((List<?>) d.get("items")).getFirst().toString()).as("승인하는 사람이 견줄 수량").contains("lostQty=4", "shippedQty=60", "planReceivedQty=0");
        long brand = jdbc.queryForObject("SELECT st.BRAND_ID FROM SCM_CARGO_SHIPMENT_ITEM i JOIN SCM_PURCHASE_ORDER_LINE l ON l.PURCHASE_ORDER_LINE_ID = i.PURCHASE_ORDER_LINE_ID JOIN SCM_PURCHASE_ORDER o ON o.PURCHASE_ORDER_ID = l.PURCHASE_ORDER_ID JOIN PRD_STYLE st ON st.STYLE_ID = o.STYLE_ID WHERE i.CARGO_SHIPMENT_ITEM_ID = ?", Long.class, s[1]);
        assertThat(((List<?>) claims.list(null, null, s[0], null, List.of(brand), 1, 50).get("items"))).as("담당 브랜드의 배만").isNotEmpty();
        assertThat(((List<?>) claims.list(null, null, s[0], null, List.of(0L), 1, 50).get("items"))).isEmpty();
        assertThat(List.of(d.toString(), claims.list(null, null, s[0], null, null, 1, 50).toString())).as("파일이 놓인 자리는 나가지 않는다").noneMatch(x -> x.contains("fileRef") || x.contains("sha256") || x.contains(".pdf"));
        assertThat((List<?>) d.get("otherClaims")).hasSize(1);
        assertThat(claims.evidenceFile(no, 1)).isEqualTo(PDF);
        assertThat(((List<?>) claims.list("DRAFT", null, s[0], 60, null, 1, 50).get("items"))).hasSize(1);

        assertThat(((List<?>) claims.options().get("counterparties")).toString()).contains("CARGO_INSURER", "FORWARDER");

        // 덜 받고 종결한 청구는 살아 있는 청구가 아니다. 종결의 API는 정산 서버 뒤에 생기므로 여기서는 행을 바꾼다
        jdbc.update("UPDATE SCM_CARGO_LOSS_CLAIM SET LOSS_CLAIM_STATUS_CD = 'CLOSED_SHORT', CLOSED_AT = ?, CLOSE_REASON_CN = '잘못 청구함', CLOSE_APPROVED_BY_ADMIN_USER_ID = ? WHERE CARGO_LOSS_CLAIM_NO = ?", NOW, BOSS, no);
        assertThat(as(CLERK, () -> claims.create(loss(s, "INSURANCE", insurer, 60, "900")))).isNotEqualTo(no);
    }

    @Test
    @DisplayName("운송 손실 청구의 동시 처리: 같은 손실을 두 사람이 함께 청구하면 하나만 되고, 취소하면 다시 청구할 수 있다. 두 사람이 함께 승인해도 한 번이다")
    void cargoLossClaimTogether() throws Exception {
        long[] s = shipped(overseas("FOB"), "FOB", 60);
        long insurer = vendor("CARGO_INSURER");
        assertThat(both(CLERK, () -> claims.create(loss(s, "INSURANCE", insurer, 40, "500")), OTHER, () -> claims.create(loss(s, "INSURANCE", insurer, 40, "500")))).containsOnlyOnce(ErrorCode.CARGO_LOSS_CLAIM_STATE_CONFLICT);
        String first = jdbc.queryForObject("SELECT MAX(CARGO_LOSS_CLAIM_NO) FROM SCM_CARGO_LOSS_CLAIM WHERE CARGO_SHIPMENT_ID = ?", String.class, s[0]);
        as(CLERK, () -> { claims.cancel(first, cv(first), "다시 씀"); return null; });
        String no = as(CLERK, () -> claims.create(loss(s, "INSURANCE", insurer, 40, "500")));
        as(CLERK, () -> claims.addEvidence(CLERK, no, cv(no), "LOSS_REPORT", PDF));
        as(CLERK, () -> { claims.request(CLERK, no, cv(no)); return null; });
        long v = cv(no);
        assertThat(both(OTHER, () -> { claims.approve(OTHER, no, v); return "ok"; }, BOSS, () -> { claims.approve(BOSS, no, v); return "ok"; })).containsExactlyInAnyOrder("ok", ErrorCode.ROW_VERSION_CONFLICT);
    }

    private com.shop.cargoloss.CargoLossClaimService.Form loss(long[] s, String type, long vendor, int qty, String usd) {
        return new com.shop.cargoloss.CargoLossClaimService.Form(s[0], type, vendor, NOW.toLocalDate(), "USD", LocalDate.of(2027, 1, 5), "보험 약관 12조", CLERK,
                List.of(new com.shop.cargoloss.CargoLossClaimService.Item(s[1], qty, new BigDecimal(usd))));
    }

    private long vendor(String type) {
        jdbc.update("INSERT INTO SYS_EXTERNAL_VENDOR (VENDOR_CD, VENDOR_NM, VENDOR_TYPE_CD, USE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, '시험 업체', ?, 'Y', 'SYSTEM', 'test')", "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(), type);
        return jdbc.queryForObject("SELECT MAX(EXTERNAL_VENDOR_ID) FROM SYS_EXTERNAL_VENDOR", Long.class);
    }

    private long cv(String no) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_CARGO_LOSS_CLAIM WHERE CARGO_LOSS_CLAIM_NO = ?", Long.class, no); }

    private String claim(String no) {
        return jdbc.queryForObject("SELECT CONCAT(LOSS_CLAIM_STATUS_CD, ' ', CLAIM_FOREIGN_AMT, ' ', CLAIM_EXCHANGE_RATE_VAL, ' ', CLAIM_KRW_AMT) FROM SCM_CARGO_LOSS_CLAIM WHERE CARGO_LOSS_CLAIM_NO = ?", String.class, no);
    }

    private long[] shipped(long sp, String incoterms, int qty) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM SCM_EXCHANGE_RATE WHERE CURRENCY_CD = 'USD' AND APPLY_START_DT = '2026-12-04' AND EXCHANGE_RATE_TYPE_CD = 'BASE_RATE'", Integer.class) == 0) rate("USD", LocalDate.of(2026, 12, 4), "1400");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM SCM_EXCHANGE_RATE WHERE CURRENCY_CD = 'USD' AND EXCHANGE_RATE_TYPE_CD = 'CUSTOMS_RATE' AND APPLY_START_DT = '2026-12-06'", Integer.class) == 0) {
            long cr = as(CLERK, () -> rates.register("USD", "CUSTOMS_RATE", NOW.toLocalDate(), null, NOW.toLocalDate(), new BigDecimal("1390")));
            as(OTHER, () -> { rates.verify(OTHER, cr); return null; });
        }
        last = order(sp, incoterms);
        var f = bl(plan(last), qty);
        long ship = as(CLERK, () -> cargo.register(f));
        return new long[] {ship, jdbc.queryForObject("SELECT CARGO_SHIPMENT_ITEM_ID FROM SCM_CARGO_SHIPMENT_ITEM WHERE CARGO_SHIPMENT_ID = ?", Long.class, ship), f.forwarderVendorId()};
    }

    private void clear(long[] s, long duty) {
        as(CLERK, () -> { cargo.declare(s[0], seen(s[0]), new CargoShipmentService.CustomsForm("12345-26-" + s[1], NOW.toLocalDate(), broker(), dec(1_042_500), dec(duty), dec(114_675), List.of(
                new CargoShipmentService.CustomsItem(s[1], "6202.40-0000", dec(duty == 0 ? 0 : 10), "세번 확인", dec(1_042_500), dec(0), dec(0), dec(0), dec(0), dec(duty), dec(114_675))))); return null; });
        as(CLERK, () -> { cargo.clear(s[0], seen(s[0]), NOW.toLocalDate(), null); return null; });
    }

    private long charge(long ship, String type, long won) {
        long vendor = jdbc.queryForObject("SELECT " + ("CUSTOMS_DUTY".equals(type) ? "CUSTOMS_BROKER_VENDOR_ID" : "FORWARDER_VENDOR_ID") + " FROM SCM_CARGO_SHIPMENT WHERE CARGO_SHIPMENT_ID = ?", Long.class, ship);
        return as(CLERK, () -> charges.register(new LandedCostChargeService.Form(vendor, type, ship, null, "KRW", dec(won), null, "INV-" + System.nanoTime(), null, NOW.toLocalDate(), null)));
    }

    private long broker() {
        jdbc.update("INSERT INTO SYS_EXTERNAL_VENDOR (VENDOR_CD, VENDOR_NM, VENDOR_TYPE_CD, USE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, '관세사', 'CUSTOMS_BROKER', 'Y', 'SYSTEM', 'test')", "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
        return jdbc.queryForObject("SELECT MAX(EXTERNAL_VENDOR_ID) FROM SYS_EXTERNAL_VENDOR", Long.class);
    }

    private String status(long charge) { return jdbc.queryForObject("SELECT CHARGE_STATUS_CD FROM SCM_LANDED_COST_CHARGE WHERE LANDED_COST_CHARGE_ID = ?", String.class, charge); }

    private long overseas(String incoterms) {
        String cd = "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        long id = as(BUYER, () -> suppliers.create(BUYER, null, new NewVendor(cd, "호찌민의류 " + cd, null, null, null, null), new Terms(true, false, false, true, "VN", "SHIPMENT_BASED", 30, "FOB", null, null, "OVERSEAS",
                LocalDate.of(2026, 11, 1), null, 60, 50, 100, "USD", incoterms, null), null));
        as(BUYER, () -> { suppliers.changeTradeStatus(id, sver(id), "ACTIVE", "검토를 마침", null); return null; });
        account(id, null, "USD", "DEMOUSD00010001");
        return id;
    }

    private String order(long sp, String incoterms) {
        long plan = as(BUYER, () -> plans.create(BUYER, styleNo, new PlanForm(100, LocalDate.of(2027, 3, 1), null, "해외 생산")));
        long v = jdbc.queryForObject("SELECT ROW_VER FROM SCM_PRODUCTION_PLAN WHERE PRODUCTION_PLAN_ID = ?", Long.class, plan);
        as(BOSS, () -> { plans.approve(BOSS, plan, v); return null; });
        String no = as(BUYER, () -> orders.create(BUYER, new OrderForm(sp, styleNo, "FOB", "KR", null, LocalDate.of(2026, 12, 20), ICH, null, null, List.of(new LineForm(M, null, dec(100), new BigDecimal("12.5"))),
                new TermsForm(null, null, null, null, null, null, "EMAIL", "SEAL"), null, "USD", incoterms, null, plan)));
        as(BUYER, () -> { orders.putFile(BUYER, no, PDF); return null; });
        as(BUYER, () -> { orders.submit(BUYER, no, over(no)); return null; });
        as(BOSS, () -> { orders.confirm(BOSS, no, over(no)); return null; });
        jdbc.update("UPDATE SCM_PURCHASE_ORDER SET CONFIRMED_AT = ? WHERE PURCHASE_ORDER_NO = ?", java.sql.Timestamp.valueOf(NOW.minusDays(5)), no);   // 며칠 전에 확정한 발주. 출항은 확정 뒤여야 한다
        assertThat(jdbc.queryForObject("SELECT PRODUCTION_PLAN_STATUS_CD FROM SCM_PRODUCTION_PLAN WHERE PRODUCTION_PLAN_ID = ?", String.class, plan)).isEqualTo("ORDERED");
        return no;
    }

    private CargoShipmentService.Form bl(long plan, int qty) {
        jdbc.update("INSERT INTO SYS_EXTERNAL_VENDOR (VENDOR_CD, VENDOR_NM, VENDOR_TYPE_CD, USE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, '포워더', 'FORWARDER', 'Y', 'SYSTEM', 'test')", "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
        long forwarder = jdbc.queryForObject("SELECT MAX(EXTERNAL_VENDOR_ID) FROM SYS_EXTERNAL_VENDOR", Long.class);
        return new CargoShipmentService.Form("HCM" + System.nanoTime() % 1_000_000, forwarder, "SEA", "Ho Chi Minh", "Busan", NOW.minusHours(2), null, 1, 10, List.of(new Item(plan, qty)));
    }

    private long rate(String currency, LocalDate dt, String v) {
        long id = as(CLERK, () -> rates.register(currency, "BASE_RATE", dt, null, dt, new BigDecimal(v)));
        as(OTHER, () -> { rates.verify(OTHER, id); return null; });
        return id;
    }

    private LocalDateTime seen(long id) { return jdbc.queryForObject("SELECT UPDATED_AT FROM SCM_CARGO_SHIPMENT WHERE CARGO_SHIPMENT_ID = ?", LocalDateTime.class, id); }

    private List<String> ledger(long sp) {
        return jdbc.queryForList("SELECT CONCAT(PURCHASE_LEDGER_EVENT_CD, ' ', CAST(LEDGER_QTY AS SIGNED), ' ', FOREIGN_AMT, ' ', EXCHANGE_RATE_VAL, ' ', KRW_AMT) FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? ORDER BY PURCHASE_LEDGER_ID", String.class, sp);
    }
}
