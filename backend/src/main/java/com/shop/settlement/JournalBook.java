package com.shop.settlement;

import com.shop.settlement.JournalPolicy.Pair;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 한 달의 원천 금액을 두 계정에 나눠 적고 계정마다 순액으로 모은다. DB를 부르지 않는다.
 * 짝이 정해지지 않은 금액은 어느 계정에도 넣지 않고 problems로 알린다. 그런 달은 가마감할 수 없다.
 */
public record JournalBook(List<Line> lines, List<String> problems) {

    /** 채널과 브랜드로 나눠 적는 계정. 과세 구분은 매출만 */
    private static final Set<String> SALES = Set.of("PRODUCT_SALES", "DELIVERY_FEE_SALES"), BY_BRAND = Set.of("PRODUCT_SALES", "DELIVERY_FEE_SALES", "COST_OF_GOODS_SOLD");

    /** 원천 하나의 합. accountCd와 counterAccountCd는 원천 줄에 적힌 계정(정책이 ROW일 때만). originalYm은 다른 달의 일을 이 달에 넣은 조정만 */
    public static class Amount {
        public String sourceCd, kindCd, accountCd, counterAccountCd, salesChannelCd, taxationTypeCd, originalYm;
        public Long brandId, externalVendorId;
        public long amt;
        public int rowCnt;
    }

    /** amt는 언제나 0보다 크다 */
    public record Line(String sourceCd, String accountCd, String debitCreditCd, long amt, String salesChannelCd, Long brandId, String taxationTypeCd, String originalYm, Long externalVendorId, int rowCnt) {}

    private record Key(String source, String account, String channel, long brand, String taxation, String originalYm, long vendor) {}

    public static JournalBook of(JournalPolicy policy, List<Amount> amounts) {
        Map<Key, long[]> sum = new TreeMap<>(Comparator.comparing(Key::source).thenComparing(Key::account).thenComparing(Key::originalYm).thenComparing(Key::channel).thenComparing(Key::brand)
                .thenComparing(Key::taxation).thenComparing(Key::vendor));
        List<String> problems = new ArrayList<>();
        for (Amount a : amounts) {
            if (a.amt == 0) continue;
            Pair p = policy.pair(a.sourceCd, a.kindCd);
            String debit = p == null ? null : account(p.debit(), a), credit = p == null ? null : account(p.credit(), a);
            if (debit == null || credit == null) {
                problems.add(a.sourceCd + " " + a.kindCd + " " + String.format("%,d", a.amt) + "원(" + a.rowCnt + "건)");
                continue;
            }
            if (debit.equals(credit)) {
                problems.add(a.sourceCd + " " + a.kindCd + " " + String.format("%,d", a.amt) + "원은 차변과 대변의 계정이 같음");
                continue;
            }
            add(sum, a, debit, a.amt);
            add(sum, a, credit, -a.amt);
        }
        List<Line> lines = new ArrayList<>();
        sum.forEach((k, v) -> {
            if (v[0] != 0) lines.add(new Line(k.source, k.account, v[0] > 0 ? "DEBIT" : "CREDIT", Math.abs(v[0]), none(k.channel), k.brand == 0 ? null : k.brand, none(k.taxation), none(k.originalYm), k.vendor == 0 ? null : k.vendor, (int) v[1]));
        });
        return new JournalBook(List.copyOf(lines), List.copyOf(problems));
    }

    private static String account(String side, Amount a) {
        String s = JournalPolicy.ROW.equals(side) ? a.accountCd : JournalPolicy.ROW_COUNTER.equals(side) ? a.counterAccountCd : side;
        return s == null || s.isBlank() ? null : s;
    }

    private static void add(Map<Key, long[]> sum, Amount a, String account, long amt) {
        boolean brand = BY_BRAND.contains(account);
        Key k = new Key(a.sourceCd, account, brand ? text(a.salesChannelCd) : "", brand && a.brandId != null ? a.brandId : 0, SALES.contains(account) ? text(a.taxationTypeCd) : "", text(a.originalYm),
                "ACCOUNTS_PAYABLE".equals(account) && a.externalVendorId != null ? a.externalVendorId : 0);   // 외상매입금은 거래처마다 잔액을 맞춘다
        long[] v = sum.computeIfAbsent(k, x -> new long[2]);
        v[0] = Math.addExact(v[0], amt);
        v[1] += a.rowCnt;
    }

    private static String text(String s) { return s == null ? "" : s; }

    private static String none(String s) { return s.isEmpty() ? null : s; }

    /** 차변 합 − 대변 합. 늘 0이어야 한다 */
    public long difference() { return lines.stream().mapToLong(l -> "DEBIT".equals(l.debitCreditCd) ? l.amt : -l.amt).sum(); }
}
