package com.shop.settlement;

import com.shop.settlement.JournalBook.Amount;
import com.shop.settlement.JournalBook.Line;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/** 전기 자료의 셈 (WC-473 A). DB 없이 돈다 */
class JournalBookTest {

    final JournalPolicy policy = JournalPolicy.load(JournalPolicy.CURRENT);
    final List<Amount> in = new ArrayList<>();

    Amount put(String source, String kind, long amt) {
        Amount a = new Amount();
        a.sourceCd = source;
        a.kindCd = kind;
        a.amt = amt;
        a.rowCnt = 1;
        in.add(a);
        return a;
    }

    /** 계정마다 차변 +, 대변 − */
    static Map<String, Long> net(JournalBook b) {
        Map<String, Long> m = new TreeMap<>();
        for (Line l : b.lines()) m.merge(l.accountCd(), "DEBIT".equals(l.debitCreditCd()) ? l.amt() : -l.amt(), Long::sum);
        m.values().removeIf(v -> v == 0);
        return m;
    }

    @Test
    @DisplayName("S-9의 1월: 계정마다 순액이 손으로 적은 분개의 합과 같음 (tools/pdfgen/stl/month_test.py, 부가세 버림, 수수료는 거래한 달)")
    void januaryOfS9() {
        // 판 것과 돌아온 것의 합: 주문 1 3장, 주문 2 양말, 주문 3 1장(2장 가운데 1장 반품), 주문 6 니트(양말은 반품)
        long gross = 3 * 110000 + 33000 + 110000 + 110000, disc = 33000 + 11000, net = gross - disc, vat = 297000 / 11 + 33000 / 11 + 220000 / 11 - 110000 / 11 + 99000 / 11 + 29700 / 11 - 29700 / 11, cost = 5 * 22250 + 11000;
        put("REVENUE", "PRODUCT_SUPPLY", net - vat).taxationTypeCd = "TAXABLE";
        put("REVENUE", "PRODUCT_VAT", vat);
        put("REVENUE", "DELIVERY_SUPPLY", 3000 - 272);
        put("REVENUE", "FEE_VAT", 272);
        put("COST", "SOLD", cost);
        put("COST", "LOST_GOODS", 22250);
        long card = 247000 + 36000 + 220000 + 110000 + 110000 + 128700 - 110000 - 29700 - 110000;
        put("PAYMENT", "CUSTOMER_PAID", card);
        put("PAYMENT", "DEPOSIT_USED", 50000);
        put("PURCHASE", "CONFIRMED", 2025000);
        put("PURCHASE", "PURCHASE_VAT", 202500);
        put("PAYMENT", "SUPPLIER_PAYMENT", 2227500);
        put("FREIGHT", "SHIPPED", 15500);
        put("FREIGHT", "RECOGNIZED", 12400).accountCd = "FREIGHT_EXPENSE";
        put("FEE", "PG_FEE", 13244);   // 거래마다 2.2%를 반올림한 합
        put("FEE", "PG_FEE_VAT", 1324);
        put("PAYMENT", "PG_PAYOUT", 480094);
        Amount late = put("ADJUSTMENT", "CLOSED_MONTH_ADJUSTMENT", 5000);
        late.accountCd = "FREIGHT_EXPENSE";
        late.counterAccountCd = "OTHER_PAYABLE";
        late.originalYm = "202612";
        JournalBook b = JournalBook.of(policy, in);
        assertThat(b.problems()).isEmpty();
        assertThat(b.difference()).isZero();
        assertThat(net(b)).isEqualTo(new TreeMap<>(Map.ofEntries(Map.entry("ADVANCE_RECEIVED", net + 3000 - card - 50000), Map.entry("PRODUCT_SALES", -(net - vat)), Map.entry("DELIVERY_FEE_SALES", -2728L),
                Map.entry("VAT_PAYABLE", -(vat + 272)), Map.entry("COST_OF_GOODS_SOLD", cost), Map.entry("INVENTORY", 2025000 - cost - 22250), Map.entry("LOSS", 22250L), Map.entry("DEPOSIT_LIABILITY", 50000L),
                Map.entry("VAT_RECEIVABLE", 202500L + 1324), Map.entry("BANK_DEPOSIT", 480094L - 2227500), Map.entry("FREIGHT_EXPENSE", 17400L), Map.entry("PREPAID_EXPENSE", 3100L), Map.entry("OTHER_PAYABLE", -20500L),
                Map.entry("PAYMENT_FEE", 13244L), Map.entry("RECEIVABLE", card - 14568 - 480094))));   // 외상매입금은 같은 달에 다 줘서 남지 않는다
        assertThat(net(b).get("ADVANCE_RECEIVED")).as("아직 배송 완료 전인 주문 4의 110,000원").isEqualTo(-110000);
        assertThat(net(b).get("RECEIVABLE")).as("2월 2일에 들어올 돈").isEqualTo(107338);
        assertThat(b.lines()).filteredOn(l -> l.originalYm() != null).extracting(l -> l.accountCd() + l.originalYm()).containsExactlyInAnyOrder("FREIGHT_EXPENSE202612", "OTHER_PAYABLE202612");
    }

    @Test
    @DisplayName("반품, 협력사 차감, 손실 회수처럼 0보다 작은 금액은 차변과 대변이 바뀜")
    void negative() {
        put("PURCHASE", "DEDUCTED", -22500).externalVendorId = 5L;   // 한 벌을 돌려보내고 22,500원을 깎음
        put("COST", "VENDOR_RETURN", 22250);   // 그 한 벌의 장부가
        put("PURCHASE", "PREPAYMENT_OFFSET", -100000).externalVendorId = 5L;
        put("ADJUSTMENT", "LOSS_RECOVERY", -40000).accountCd = "LOSS";
        JournalBook b = JournalBook.of(policy, in);
        assertThat(net(b)).isEqualTo(Map.of("INVENTORY", -22250L, "COST_OF_GOODS_SOLD", -250L, "ACCOUNTS_PAYABLE", 122500L, "PREPAYMENT", -100000L, "LOSS", -40000L, "BANK_DEPOSIT", 40000L));
        assertThat(b.lines()).allMatch(l -> l.amt() > 0).filteredOn(l -> l.accountCd().equals("ACCOUNTS_PAYABLE")).allMatch(l -> l.externalVendorId() == 5);
    }

    @Test
    @DisplayName("짝을 모르는 종류, 계정이 비었거나 양쪽이 같은 줄은 넣지 않고 금액과 함께 알림. 0원은 알리지 않음")
    void unmapped() {
        put("COST", "EXCHANGE_UNSPLIT", 5000);
        put("COST", "NON_ORDER", 7000);
        put("ADJUSTMENT", "OTHER", 9000).accountCd = "LOSS";
        put("ADJUSTMENT", "INVENTORY_VALUATION", 1000).accountCd = "INVENTORY";
        put("COST", "NEW_KIND", 0);
        JournalBook b = JournalBook.of(policy, in);
        assertThat(b.lines()).isEmpty();
        assertThat(b.problems()).hasSize(4).anyMatch(p -> p.contains("EXCHANGE_UNSPLIT 5,000원")).anyMatch(p -> p.contains("같음"));
    }

    @Test
    @DisplayName("정책 파일: 검토 전이고 줄마다 근거가 있음. 아무 금액이나 넣어도 차변과 대변의 합이 같고, 같은 계정과 차원은 한 줄")
    void balancedAlways() {
        assertThat(List.of("TEMP-1", "V1", "V12", "V1-TEMP", "v1", "")).filteredOn(JournalPolicy::reviewed).containsExactly("V1", "V12");
        assertThat(JournalPolicy.reviewed(null)).isFalse();
        assertThat(policy.fingerprint()).as("기준 파일은 고치지 않는다. 바꾸려면 새 이름의 파일을 더한다").isEqualTo("b09f232f7e2975e6cccaec3df39963409f1bef914c9e3f919f80963734dc42d8");
        assertThat(policy.differentFrom(Map.of("VAT_ROUND_HALF_UP_YN", "Y", "OTHER_POINT_TAXABLE_YN", "Y", "BANK_MATCH_WAIT_DAYS", "3"))).as("정책값만 바꾸면 알린다").containsExactly("VAT_ROUND_HALF_UP_YN");
        assertThat(policy.pairs().values()).allMatch(p -> !p.basis().isBlank());
        Random r = new Random(7);
        List<String> kinds = List.copyOf(policy.pairs().keySet());
        for (int n = 0; n < 2000; n++) {
            in.clear();
            for (int i = 0; i < 30; i++) {
                String[] k = kinds.get(r.nextInt(kinds.size())).split(":");
                Amount a = put(k[0], k[1], r.nextInt(2000001) - 1000000);
                a.accountCd = "LOSS";
                a.counterAccountCd = "OTHER_PAYABLE";
                a.brandId = (long) r.nextInt(3);
                a.salesChannelCd = r.nextBoolean() ? "PC" : "APP";
                a.externalVendorId = (long) r.nextInt(3);
            }
            JournalBook b = JournalBook.of(policy, in);
            assertThat(b.difference()).isZero();
            assertThat(b.lines().stream().map(l -> List.of(l.sourceCd(), l.accountCd(), "" + l.salesChannelCd(), "" + l.brandId(), "" + l.taxationTypeCd(), "" + l.originalYm(), "" + l.externalVendorId())).distinct().count()).isEqualTo(b.lines().size());
        }
    }
}
