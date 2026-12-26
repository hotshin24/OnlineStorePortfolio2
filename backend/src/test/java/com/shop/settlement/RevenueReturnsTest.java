package com.shop.settlement;

import com.shop.settlement.RevenueRows.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 반품 금액 상세에서 매출 원장 줄이 나오는 셈 (WC-466 A~WC-468 A). DB 없이 돈다. 원장 CHECK 가운데 금액에 관한 것은 가짜 매퍼가 함께 본다 */
class RevenueReturnsTest {

    static final YearMonth START = YearMonth.of(2027, 1);
    static final LocalDateTime DAY = LocalDateTime.of(2027, 1, 5, 10, 0);

    boolean undetailedRefund;
    final Order order = new Order();
    final List<Item> items = new ArrayList<>();
    final List<Event> events = new ArrayList<>();
    final List<ReturnDetail> details = new ArrayList<>();
    final List<Line> ledger = new ArrayList<>();
    final List<String> notices = new ArrayList<>();
    final TreeSet<String> open = new TreeSet<>(List.of("202701", "202702", "202703"));

    RevenueReturnsTest() {
        order.orderId = 7;
        order.pgEnvironmentCd = "LIVE";
        order.orderNo = "20270101-AAAAAA";
        order.salesChannelCd = "PC";
    }

    int run(boolean onRefund) {
        RevenueMapper mapper = (RevenueMapper) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{RevenueMapper.class}, (p, m, a) -> switch (m.getName()) {
            case "findOrder" -> order;
            case "hasUndetailedRefund" -> undetailedRefund;
            case "findItems" -> items;
            case "findEvents" -> events;
            case "findReturns" -> details;
            case "findLines" -> List.copyOf(ledger);
            case "lockOpenMonthFrom" -> open.ceiling((String) a[0]);
            case "insertLine" -> insert((Line) a[0]);
            default -> throw new UnsupportedOperationException(m.getName());
        });
        return new RevenueService(mapper, new SettlementRules(RoundingMode.DOWN, RoundingMode.DOWN, onRefund), Clock.systemUTC()).recognize(7, START, notices::add);
    }

    int run() { return run(false); }

    @Test
    @DisplayName("상세를 적지 못한 판매 후 환불이 있으면 일부 원장도 적지 않고 정산을 멈춘다")
    void undetailedPostSaleRefundStopsSettlement() {
        event("DELIVERED", 1, item(8, 10000, 0, 0, 1), DAY);
        undetailedRefund = true;
        assertThatThrownBy(this::run).isInstanceOf(RevenueService.UnclearException.class)
                .hasMessageContaining("판매 후 환불 상세");
        assertThat(ledger).isEmpty();
    }

    @Test
    @DisplayName("실제 정산은 승인한 결제의 연결만 본다. 가짜와 시험 상점은 빼고 구분이 섞이거나 없으면 알린다")
    void paymentEnvironment() {
        event("DELIVERED", 1, item(8, 10000, 0, 0, 1), DAY);
        order.paymentCount = 1;
        order.approvedAmt = 10000;
        for (String code : List.of("FAKE", "PG_TEST")) {
            order.pgEnvironmentCd = code;
            assertThat(run()).isZero();
        }
        assertThat(notices).hasSize(2).allMatch(n -> n.contains("1건 10000원"));
        order.pgEnvironmentCd = "MIXED";
        assertThatThrownBy(this::run).hasMessageContaining("승인 결제 구분");
        order.pgEnvironmentCd = null;
        assertThatThrownBy(this::run).hasMessageContaining("승인 결제 구분");
        order.pgEnvironmentCd = "LIVE";
        assertThat(run()).isOne();
        assertThat(run()).isZero();
    }

    @Test
    @DisplayName("개장 전에 배송한 상품의 미수령 환불은 신청 상품 없이 이행 조정으로 한 번만 적는다")
    void missingBeforeOpening() {
        Item i = item(8, 10000, 0, 0, 1);
        event("DELIVERED", 1, i, DAY.minusMonths(1));
        ReturnDetail d = back(i, 1, DAY);
        d.claimItemId = null;
        d.processKeyVal = "MISSING_REFUND:1:1:1";
        i.returnedQty = 0;
        i.canceledQty = 1;   // 미수령 환불은 취소 수량으로 남는다.
        assertThat(run()).isOne();
        assertThat(run()).isZero();
        assertThat(rows(0)).containsExactly("PRE_OPENING_RETURN:MISSING:1 -1 -10000");
    }

    int insert(Line l) {
        assertThat(ledger).as("키가 겹침").noneMatch(x -> x.ledgerKeyVal.equals(l.ledgerKeyVal));
        assertThat(l.netRevenueAmt).as(l.ledgerKeyVal).isEqualTo(l.grossSalesAmt - l.discountAmt - l.pointUsedAmt);
        assertThat(l.supplyRevenueAmt).isEqualTo(l.netRevenueAmt - l.vatAmt);
        assertThat(l.originalRecognitionYm).isLessThanOrEqualTo(l.recognitionYm);
        if (List.of("RETURN", "RECOGNITION_REVERSAL", "PRE_OPENING_RETURN").contains(l.revenueEventCd)) {
            assertThat(l.recognizedQty).isNegative();
            assertThat(List.of(l.grossSalesAmt, l.pointUsedAmt, l.netRevenueAmt, l.vatAmt)).as(l.ledgerKeyVal).allMatch(v -> v <= 0);
            assertThat(l.discountAmt).isLessThanOrEqualTo("RECOGNITION_REVERSAL".equals(l.revenueEventCd) ? 0 : 1000);   // 끝수가 음수면 할인 칸이 몇 원 양수가 된다. DB의 CHECK는 아직 0이다 (10번에 알림)
        }
        if ("PRE_OPENING_RETURN".equals(l.revenueEventCd)) assertThat(l.originalRevenueLedgerId == null && l.orderItemStatusHistId != null && (l.refundRequestId == null || l.claimItemId != null || l.ledgerKeyVal.startsWith("PRE_OPENING_RETURN:MISSING:"))).isTrue();
        if (List.of("RETURN", "CORRECTION").contains(l.revenueEventCd)) assertThat(l.originalRevenueLedgerId).isNotNull();
        if (List.of("DELIVERY_FEE", "CLAIM_FEE").contains(l.revenueEventCd) && l.netRevenueAmt < 0) assertThat(l.originalRevenueLedgerId).isNotNull();
        l.revenueLedgerId = 100L + ledger.size();
        ledger.add(l);
        return 1;
    }

    Item item(long id, long price, long off, long point, int qty) {
        Item i = new Item();
        i.orderItemId = id;
        i.unitPriceAmt = price;
        i.discountAmt = off;
        i.pointAmt = point;
        i.orderQty = qty;
        i.brandId = 1L;
        i.skuId = i.styleId = id;
        i.taxationTypeCd = "TAXABLE";
        items.add(i);
        return i;
    }

    void event(String kind, long id, Item i, LocalDateTime at) {
        Event e = new Event();
        e.kind = kind;
        if ("DELIVERED".equals(kind)) e.qty = i.orderQty - i.canceledQty;   // 배송 완료를 판정한 그때의 수량
        e.sourceId = id;
        e.orderItemId = i.orderItemId;
        e.occurredAt = e.recordedAt = at;
        events.add(e);
    }

    /** 서버가 적는 셈: 할인과 적립금은 끝난 수량까지의 누계 차이, 환불은 회차마다 버리고 마지막에 나머지, 끝수는 할인에 더함 */
    ReturnDetail back(Item i, int qty, LocalDateTime at) {
        int done = i.canceledQty + i.returnedQty, now = done + qty;
        long pay = i.unitPriceAmt * i.orderQty - i.discountAmt - i.pointAmt, before = pay * i.canceledQty / i.orderQty + details.stream().filter(d -> d.orderItemId == i.orderItemId && d.correctionSn == 0).mapToLong(ReturnDetail::netAmt).sum();
        long refund = now == i.orderQty ? pay - before : pay * qty / i.orderQty, point = i.pointAmt * now / i.orderQty - i.pointAmt * done / i.orderQty;
        ReturnDetail d = new ReturnDetail();
        d.returnDetailId = 1 + details.size();
        d.processKeyVal = "WITHDRAW:" + i.orderItemId + ":" + d.returnDetailId;
        d.orderItemId = i.orderItemId;
        d.claimItemId = 50 + d.returnDetailId;
        d.refundRequestId = 90 + d.returnDetailId;
        d.qty = qty;
        d.grossSalesAmt = i.unitPriceAmt * qty;
        d.pointAmt = point;
        d.discountAmt = d.grossSalesAmt - point - refund;
        d.confirmedAt = d.recordedAt = d.refundedAt = at;
        i.returnedQty += qty;
        details.add(d);
        return d;
    }

    ReturnDetail correct(ReturnDetail p, LocalDateTime at) {
        ReturnDetail d = new ReturnDetail();
        d.returnDetailId = 1 + details.size();
        d.processKeyVal = p.processKeyVal;
        d.correctionSn = p.correctionSn + 1;
        d.orderItemId = p.orderItemId;
        d.claimItemId = p.claimItemId;
        d.refundRequestId = p.refundRequestId;
        d.qty = p.qty;
        d.grossSalesAmt = p.grossSalesAmt;
        d.discountAmt = p.discountAmt;
        d.pointAmt = p.pointAmt;
        d.returnFeeAmt = p.returnFeeAmt;
        d.pointShortageAmt = p.pointShortageAmt;
        d.waivedDeliveryFeeAmt = p.waivedDeliveryFeeAmt;
        d.deliveryFeeRefundAmt = p.deliveryFeeRefundAmt;
        d.confirmedAt = p.confirmedAt;
        d.refundedAt = p.refundedAt;
        d.recordedAt = at;
        details.add(d);
        return d;
    }

    long net() { return ledger.stream().mapToLong(l -> l.netRevenueAmt).sum(); }

    List<String> rows(int from) { return ledger.stream().skip(from).map(l -> l.ledgerKeyVal + " " + l.recognizedQty + " " + l.netRevenueAmt).toList(); }

    @Test
    @DisplayName("10,000원 3벌, 적립금 1,000원을 한 벌씩 반품: 9,666, 9,666, 9,668원이 빠지고 부가세까지 합이 0원. 마지막 회차의 할인 칸은 +2원")
    void oneByOne() {
        Item i = item(8, 10000, 0, 1000, 3);
        event("DELIVERED", 1, i, DAY);
        for (int n = 1; n <= 3; n++) back(i, 1, DAY.plusDays(n));
        assertThat(run()).isEqualTo(4);
        assertThat(rows(1)).containsExactly("RETURN:1 -1 -9666", "RETURN:2 -1 -9666", "RETURN:3 -1 -9668");
        assertThat(ledger.getLast().discountAmt).isEqualTo(2);
        assertThat(net()).isZero();
        assertThat(ledger.stream().mapToLong(l -> l.vatAmt).sum()).isZero();
        assertThat(run()).as("다시 돌려도 늘지 않음").isZero();
    }

    @Test
    @DisplayName("39,000원 반품에서 무료배송비 3,000, 반품 배송비 3,000, 적립 부족분 1,100원을 뺌: 상품 매출은 39,000원 그대로 빠지고 합은 실제 환불 31,900원")
    void fees() {
        Item i = item(8, 39000, 0, 0, 1);
        event("DELIVERED", 1, i, DAY);
        ReturnDetail d = back(i, 1, DAY.plusDays(2));
        d.waivedDeliveryFeeAmt = 3000;
        d.returnFeeAmt = 3000;
        d.pointShortageAmt = 1100;
        run();
        assertThat(rows(1)).containsExactly("RETURN:1 -1 -39000", "CLAIM_FEE:RETURN_DELIVERY:1 0 3000", "CLAIM_FEE:POINT_SHORTAGE:1 0 1100", "DELIVERY_FEE:WAIVED:7 0 3000");
        assertThat(net() - 39000).isEqualTo(-31900);
    }

    @Test
    @DisplayName("돌려준 처음 배송비는 기본, 도서산간 줄에서 차례로 빼고, 매출로 넣은 배송비보다 많으면 넣지 않고 알림")
    void deliveryFeeRefund() {
        order.baseDeliveryFeeAmt = 3000;
        order.remoteAreaDeliveryFeeAmt = 4000;
        Item i = item(8, 10000, 0, 0, 1);
        event("DELIVERED", 1, i, DAY);
        ReturnDetail d = back(i, 1, DAY.plusDays(2));
        d.deliveryFeeRefundAmt = 7000;
        run();
        assertThat(rows(3)).containsExactly("RETURN:1 -1 -10000", "FEE_REFUND:101:91 0 -3000", "FEE_REFUND:102:91 0 -4000");
        assertThat(net()).isZero();
        assertThat(ledger.stream().mapToLong(l -> l.vatAmt).sum()).isZero();
        ledger.clear();
        d.deliveryFeeRefundAmt = 7001;
        assertThatThrownBy(this::run).isInstanceOf(RevenueService.UnclearException.class).hasMessageContaining("배송비보다 많음");
    }

    @Test
    @DisplayName("두 달에 나눠 도착하면 도착마다 그 달에 한 줄. 가마감한 달이면 다음 열린 달에 원래 달을 적음")
    void twoMonths() {
        Item i = item(8, 10000, 0, 0, 2);
        event("DELIVERED", 1, i, DAY);
        back(i, 1, LocalDateTime.of(2027, 1, 31, 23, 0));
        back(i, 1, LocalDateTime.of(2027, 2, 3, 9, 0));
        run();
        assertThat(ledger).extracting(l -> l.recognitionYm).containsExactly("202701", "202701", "202702");
        ledger.clear();
        open.remove("202701");
        run();
        assertThat(ledger).extracting(l -> l.recognitionYm + "/" + l.originalRecognitionYm).containsExactly("202702/202701", "202702/202701", "202702/202701");
    }

    @Test
    @DisplayName("정책이 환불일이면 환불이 끝난 뒤에 그날로 넣음. 환불 전에 정정돼도 처음 줄 다음에 차이를 넣음")
    void onRefundDay() {
        Item i = item(8, 10000, 0, 0, 1);
        event("DELIVERED", 1, i, DAY);
        ReturnDetail d = back(i, 1, DAY.plusDays(2));
        d.refundedAt = null;
        ReturnDetail c = correct(d, DAY.plusDays(3));
        c.discountAmt = 1000;
        assertThat(run(true)).isEqualTo(1);
        d.refundedAt = c.refundedAt = LocalDateTime.of(2027, 2, 1, 9, 0);
        assertThat(run(true)).isEqualTo(2);
        assertThat(rows(1)).containsExactly("RETURN:1 -1 -10000", "CORRECT:101:1 0 1000");
        assertThat(ledger.get(1).recognitionYm).isEqualTo("202702");
    }

    @Test
    @DisplayName("정정: 차이만 들어가고, 두 번 정정해도 합이 마지막 값. 0원이던 반품 배송비는 새 줄, 그 뒤 정정은 그 줄을 가리킴. 할인 칸 안에서만 바뀌면 줄이 없음")
    void corrections() {
        Item i = item(8, 39000, 0, 0, 1);
        event("DELIVERED", 1, i, DAY);
        ReturnDetail d = back(i, 1, DAY.plusDays(1));
        run();
        ReturnDetail c1 = correct(d, DAY.plusDays(2));
        c1.discountAmt = 3000;
        c1.returnFeeAmt = 3000;
        assertThat(run()).isEqualTo(2);
        ReturnDetail c2 = correct(c1, DAY.plusDays(3));
        c2.discountAmt = 2000;
        c2.returnFeeAmt = 2500;
        c2.waivedDeliveryFeeAmt = 3000;
        assertThat(run()).isEqualTo(3);
        correct(c2, DAY.plusDays(4));
        assertThat(run()).isZero();
        assertThat(rows(1)).containsExactly("RETURN:1 -1 -39000", "CORRECT:101:1 0 3000", "CLAIM_FEE:RETURN_DELIVERY:2 0 3000", "CORRECT:101:2 0 -1000", "CORRECT:103:2 0 -500", "DELIVERY_FEE:WAIVED:7 0 3000");
        assertThat(net()).isEqualTo(39000 - 37000 + 2500 + 3000);
    }

    @Test
    @DisplayName("한 번에 정정까지 들어와도 따로 돌린 것과 같음. 순매출이 그대로이고 판매 금액과 할인만 바뀐 정정은 0원 줄")
    void lateRunAndZero() {
        Item i = item(8, 39000, 4000, 0, 1);
        event("DELIVERED", 1, i, DAY);
        ReturnDetail c = correct(back(i, 1, DAY.plusDays(1)), DAY.plusDays(2));
        c.grossSalesAmt += 1000;
        c.discountAmt += 1000;
        run();
        assertThat(rows(1)).containsExactly("RETURN:1 -1 -35000", "CORRECT:101:1 0 0");
        assertThat(ledger.getLast().grossSalesAmt).isEqualTo(-1000);
    }

    @Test
    @DisplayName("장부를 열기 전에 판 상품: 반품은 이행 조정으로 따로, 배송비 등은 그대로. 되돌림도 따로. 다시 배송되면 새 매출")
    void preOpening() {
        LocalDateTime old = LocalDateTime.of(2026, 12, 20, 9, 0);
        Item i = item(8, 10000, 0, 0, 2), j = item(9, 5000, 0, 0, 1);
        event("DELIVERED", 1, i, old);
        event("DELIVERED", 2, j, old);
        ReturnDetail d = back(i, 1, DAY);
        d.returnFeeAmt = 3000;
        event("REVERTED", 3, j, DAY.plusDays(1));
        event("DELIVERED", 4, j, DAY.plusDays(2));
        back(j, 1, DAY.plusDays(3));
        run();
        assertThat(rows(0)).containsExactly("PRE_OPENING_RETURN:1 -1 -10000", "CLAIM_FEE:RETURN_DELIVERY:1 0 3000", "PRE_OPENING_REVERSAL:3 -1 -5000", "RECOGNIZE:4 1 5000", "RETURN:2 -1 -5000");
        assertThat(ledger.getFirst().originalRecognitionYm).isEqualTo("202612");
        assertThat(run()).isZero();
        correct(d, DAY.plusDays(5)).discountAmt = 500;
        run();
        assertThat(rows(5)).containsExactly("CORRECT:100:1 0 500");
        back(i, 2, DAY.plusDays(6));
        assertThatThrownBy(this::run).hasMessageContaining("판 수량보다 많은");
    }

    @Test
    @DisplayName("멈추지 않고 알리는 것: 열기 전에 받은 배송비를 돌려줌(상품 줄은 남음), 열기 전에 끝난 반품의 정정. 수량을 줄인 정정은 멈추지 않음 (23번이 찾음)")
    void noticesOnly() {
        LocalDateTime old = LocalDateTime.of(2026, 12, 20, 9, 0);
        Item i = item(8, 10000, 0, 0, 2), j = item(9, 5000, 0, 0, 1);
        event("DELIVERED", 1, i, old);
        event("DELIVERED", 2, j, old);
        ReturnDetail before = back(j, 1, old.plusDays(2));
        correct(before, DAY).discountAmt = 1000;
        back(i, 2, DAY).deliveryFeeRefundAmt = 3000;
        run();
        assertThat(rows(0)).containsExactly("PRE_OPENING_RETURN:3 -2 -20000");
        assertThat(notices).hasSize(2).anyMatch(n -> n.contains("배송비를 돌려줌")).anyMatch(n -> n.contains("끝난 반품의 정정"));
        items.clear();
        events.clear();
        details.clear();
        ledger.clear();
        Item k = item(8, 10000, 0, 0, 2);
        event("DELIVERED", 1, k, DAY);
        ReturnDetail c = correct(back(k, 2, DAY.plusDays(1)), DAY.plusDays(2));
        c.qty = 1;
        c.grossSalesAmt = 10000;
        run();
        assertThat(rows(1)).containsExactly("RETURN:1 -2 -20000", "CORRECT:101:1 1 10000");
    }

    @Test
    @DisplayName("알리고 멈추는 것: 상세가 없는 반품, 남은 수량이나 매출보다 많은 반품, 돌려준 배송비의 정정")
    void unclear() {
        Item i = item(8, 10000, 0, 0, 2);
        event("DELIVERED", 1, i, DAY);
        run();
        i.returnedQty = 1;
        assertThatThrownBy(this::run).hasMessageContaining("금액 상세가 없는 반품");
        i.returnedQty = 0;
        ReturnDetail d = back(i, 1, DAY.plusDays(1));
        d.discountAmt = -15000;
        assertThatThrownBy(this::run).hasMessageContaining("남은 매출보다 많은");
        d.discountAmt = 0;
        d.qty = 3;
        assertThatThrownBy(this::run).hasMessageContaining("갖고 있는 수량보다");
        d.qty = 1;
        run();
        correct(d, DAY.plusDays(2)).deliveryFeeRefundAmt = 100;
        assertThatThrownBy(this::run).hasMessageContaining("돌려준 배송비의 정정");
    }

    @Test
    @DisplayName("무작위 2만 주문: 줄마다 실제 환불과 같고, 다 반품하면 순매출과 부가세의 합이 0원")
    void random() {
        Random r = new Random(20261225);
        for (int n = 0; n < 20000; n++) {
            items.clear();
            events.clear();
            details.clear();
            ledger.clear();
            int qty = 1 + r.nextInt(12);
            long unit = 100 + r.nextInt(300000);
            Item i = item(8, unit, r.nextInt(3) == 0 ? 0 : (long) (r.nextDouble() * unit * qty * 0.6), r.nextBoolean() ? 0 : (long) (r.nextDouble() * unit * qty * 0.3), qty);
            i.canceledQty = r.nextInt(3) == 0 ? r.nextInt(qty) : 0;
            if (n % 5 == 0) i.taxationTypeCd = "TAX_EXEMPT";
            event("DELIVERED", 1, i, DAY);
            for (int held = qty - i.canceledQty, k = 1, q; held > 0; held -= q, k++) back(i, q = 1 + r.nextInt(held), DAY.plusHours(k));
            run();
            for (ReturnDetail d : details) assertThat(ledger.stream().filter(l -> l.ledgerKeyVal.equals("RETURN:" + d.returnDetailId)).findFirst().orElseThrow().netRevenueAmt).isEqualTo(-d.netAmt());
            assertThat(net()).as("%d원 %d벌 취소 %d", unit, qty, i.canceledQty).isZero();
            assertThat(ledger.stream().mapToLong(l -> l.vatAmt).sum()).isZero();
            assertThat(ledger).noneMatch(l -> Objects.isNull(l.originalRecognitionYm));
        }
    }
}
