package com.shop.settlement;

import java.math.RoundingMode;

/**
 * 주문 상품 한 줄의 매출을 수량으로 나눈다. 원장의 줄이 고객에게 실제로 돌려준 돈과 건마다 같게, 환불을 만드는 식(RefundRequestService, IM-392 A)을 그대로 따른다.
 * 한 번에 돌려주는 상품 금액 = 줄 순매출 × 수량 ÷ 주문 수량(버림), 마지막 수량이면 남은 금액 전부. 그래서 다 반품하면 모든 칸의 합이 정확히 0이다.
 * 부가세는 고객에게 남은 순매출 ÷ 11의 앞뒤 차이다. 원 미만은 SettlementRules가 정한다. 줄마다 따로 버리면 합이 0이 되지 않는다.
 */
record RevenueAmounts(long gross, long discount, long point, long net, long vat) {

    static final RevenueAmounts ZERO = new RevenueAmounts(0, 0, 0, 0, 0);

    /** 주문 당시의 줄. discount와 point는 줄 합계, vat는 부가세의 끝수이고 면세면 null */
    record Sold(long unitPrice, long discount, long point, int orderQty, RoundingMode vat) {
        long net() { return Math.multiplyExact(unitPrice, orderQty) - discount - point; }

        private long refund(int qty) { return Math.multiplyExact(net(), qty) / orderQty; }
    }

    /** 배송 완료된 수량의 매출. 앞서 취소하고 환불한 수량을 뺀 나머지다 */
    static RevenueAmounts recognized(Sold s, int qty) {
        if (qty < 1 || qty > s.orderQty) throw new IllegalArgumentException("수량이 주문 수량을 벗어남: " + qty + "/" + s.orderQty);
        long net = s.net() - s.refund(s.orderQty - qty);
        return split(s, s.unitPrice * qty, net, s.point * qty / s.orderQty, vat(s, net));
    }

    /**
     * 반품이나 되돌림으로 빠지는 금액. 모두 0 이하로 돌려준다
     * @param left 지금 고객에게 남아 있는 매출(원장의 합), held 그 수량
     */
    static RevenueAmounts taken(Sold s, RevenueAmounts left, int held, int qty) {
        if (qty < 1 || qty > held) throw new IllegalArgumentException("갖고 있는 수량을 벗어남: " + qty + "/" + held);
        RevenueAmounts t;
        if (qty == held) t = left;
        else {
            long gross = s.unitPrice * qty;
            RevenueAmounts w = split(s, gross, s.refund(qty), s.point * qty / s.orderQty, 0);
            // 할인이 수량보다도 작으면(예: 9장에 10원) 버린 끝수가 남은 할인을 넘을 수 있다. 원장은 그것을 받지 않으므로 남은 것까지만 뺀다
            long d = Math.min(w.discount, left.discount), p = Math.min(w.point, left.point), n = Math.min(gross - d - p, left.net);
            t = new RevenueAmounts(gross, d, gross - d - n, n, left.vat - vat(s, left.net - n));
        }
        return new RevenueAmounts(-t.gross, -t.discount, -t.point, -t.net, -t.vat);
    }

    private static long vat(Sold s, long net) { return s.vat == null ? 0 : SettlementRules.vat(net, s.vat); }

    /** 판매 금액과 순매출의 차이를 할인과 적립금으로 가른다. 하나만 썼으면 모두 그쪽이다 */
    private static RevenueAmounts split(Sold s, long gross, long net, long point, long vat) {
        long p = s.point == 0 ? 0 : s.discount == 0 ? gross - net : point;
        return new RevenueAmounts(gross, gross - net - p, p, net, vat);
    }

    RevenueAmounts plus(RevenueAmounts o) { return new RevenueAmounts(gross + o.gross, discount + o.discount, point + o.point, net + o.net, vat + o.vat); }
}
