package com.shop.order.service;

import com.shop.order.mapper.ReturnRefundMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 고객 철회 반품의 환불을 상품 몫, 뺀 면제 배송비, 돌려준 처음 배송비로 나눈다 (STB-53, 구현 IM-981).
 * 메모를 읽지 않고 주문 금액, 반품 원장 수량, 환불 요청 금액으로 다시 계산하므로 예전 반품도 같은 값이 나온다.
 * <ul>
 *   <li>상품 몫 = 낸 금액 × 반품 수량 ÷ 주문 수량(버림). 그 반품으로 상품이 모두 끝났으면 낸 금액 − 다른 회차의 상품 몫(끝수를 마지막이 갖는다).</li>
 *   <li>상품 몫이 환불보다 크면 그 차이가 뺀 면제 배송비, 작으면 돌려준 처음 배송비다. 한 반품에 둘이 함께 생기지 않는다: 돌려주는 것은 주문 전체가 판매자 잘못일 때뿐이다.</li>
 *   <li>결품이 섞이면 면제 배송비를 빼지 않고, 앞 반품에서 이미 뺐으면 결품 환불에 한 번 더해 돌려준다 (배송비-2 B). 더한 금액은 그 상품의 상품 몫이 아니다.</li>
 * </ul>
 */
@Service
public class ReturnRefundBreakdown {

    /** 매일 검증 규칙 이름. 주문 매일 검증이 함께 본다 */
    public static final String RULE = "WAIVED_FEE_REFUND";
    private static final int SINCE_DAYS = 8;

    /** 결품 환불에서 나눗셈 끝수로 설명되는 차이의 한계(원). 상품 몫과 배송비를 이것으로 가른다 */
    private static final long ROUNDING = 100;

    /**
     * waivedDeliveryFeeReturnedAmt = 이 반품에서 뺀 면제 배송비 가운데 뒤의 결품 환불로 돌려준 금액.
     * consistent = 뺀 금액과 돌려준 금액이 그 주문의 배송비 규칙으로 설명된다
     */
    public record Line(long orderItemId, int seq, int qty, LocalDateTime confirmedAt, long productRefundAmt, long waivedDeliveryFeeDeductedAmt,
                       long waivedDeliveryFeeReturnedAmt, long deliveryFeeRefundedAmt, long refundAmt, Long refundRequestId, boolean consistent) {}

    /**
     * 면제 배송비의 지금 상태 (배송비-2 B). hasShortage = 결품이 섞인 주문이라 면제 배송비를 빼지 않는다. returnedAmt = 결품 환불로 이미 돌려준 금액, returnedItemId = 그 환불의 주문 상품.
     */
    public record WaivedFee(boolean hasShortage, long deductedAmt, long returnedAmt, Long returnedItemId) {
        /** 결품이 확정될 때 돌려줄 금액. 이미 돌려줬으면 0 */
        public long toReturn() { return returnedItemId == null ? deductedAmt : 0; }

        /** 그 주문 상품의 결품 환불 합계에 들어 있는, 상품 값이 아닌 금액 */
        public long inShortageRefund(long orderItemId) { return returnedItemId != null && returnedItemId == orderItemId ? returnedAmt : 0; }
    }

    private final ReturnRefundMapper mapper;
    private final Clock clock;

    public ReturnRefundBreakdown(ReturnRefundMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    /** 읽는 동안 새 반품이 끼어들어 어긋나 보이지 않게 한 순간의 자료로 읽는다 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Line> ofOrder(long orderId) {
        List<Map<String, Object>> shortages = mapper.findShortages(orderId);
        WaivedFee w = waived(orderId, shortages);
        List<Line> out = new ArrayList<>();
        for (Map<String, Object> it : mapper.findItems(orderId)) item(it, w, out);
        // 면제 배송비와 처음 배송비는 주문에 하나라 한 번만 빼고 한 번만 돌려준다
        boolean once = out.stream().filter(l -> l.waivedDeliveryFeeDeductedAmt() > 0 || l.deliveryFeeRefundedAmt() > 0).count() <= 1;
        // 결품이 섞였는데 뺀 채로 남았거나, 돌려준 금액이 뺀 금액과 다르거나, 뺀 적 없이 돌려줬으면 어긋남
        boolean back = !w.hasShortage() || w.returnedAmt() == w.deductedAmt() && Math.abs(shortages.stream().mapToLong(s -> Math.max(0, excess(s))).sum() - w.returnedAmt()) < ROUNDING;
        if (once && back) return out;
        boolean marked = out.stream().anyMatch(l -> l.waivedDeliveryFeeDeductedAmt() + l.deliveryFeeRefundedAmt() > 0);
        return out.stream().map(l -> marked && l.waivedDeliveryFeeDeductedAmt() + l.deliveryFeeRefundedAmt() == 0 ? l
                : new Line(l.orderItemId(), l.seq(), l.qty(), l.confirmedAt(), l.productRefundAmt(), l.waivedDeliveryFeeDeductedAmt(), l.waivedDeliveryFeeReturnedAmt(), l.deliveryFeeRefundedAmt(), l.refundAmt(),
                        l.refundRequestId(), false)).toList();
    }

    /** 반품과 결품을 처리하는 트랜잭션이 주문 행을 잠근 뒤 부른다 */
    @Transactional(readOnly = true)
    public WaivedFee waivedFee(long orderId) { return waived(orderId, mapper.findShortages(orderId)); }

    /** 결품 수량은 이미 적었고 그 환불 요청은 아직 만들지 않은 때 부른다. 이번 결품을 뺀 앞의 결품으로만 이미 돌려줬는지 가린다 */
    @Transactional(readOnly = true)
    public WaivedFee waivedFeeBeforeRefund(long orderId, long orderItemId, int qty) {
        List<Map<String, Object>> rows = mapper.findShortages(orderId);
        for (Map<String, Object> s : rows) if (num(s.get("ORDER_ITEM_ID")) == orderItemId) s.put("QTY", num(s.get("QTY")) - qty);
        return waived(orderId, rows);
    }

    private WaivedFee waived(long orderId, List<Map<String, Object>> shortages) {
        List<Line> raw = new ArrayList<>();
        for (Map<String, Object> it : mapper.findItems(orderId)) item(it, new WaivedFee(false, 0, 0, null), raw);
        long deducted = raw.stream().mapToLong(Line::waivedDeliveryFeeDeductedAmt).sum();
        if (deducted > 0)
            for (Map<String, Object> s : shortages)   // 상품 몫은 낸 금액 × 결품 수량 ÷ 주문 수량을 거의 넘지 않으므로, 뺀 금액만큼 많으면 함께 돌려준 것이다
                if (excess(s) * 2 >= deducted) return new WaivedFee(true, deducted, deducted, num(s.get("ORDER_ITEM_ID")));
        return new WaivedFee(!shortages.isEmpty(), deducted, 0, null);
    }

    /** 결품 환불이 그 수량의 상품 값보다 많은 만큼 */
    private static long excess(Map<String, Object> s) {
        return num(s.get("REFUND_AMT")) - Math.floorDiv(num(s.get("ITEM_PAYMENT_AMT")) * num(s.get("QTY")), num(s.get("ORDER_QTY")));
    }

    private void item(Map<String, Object> it, WaivedFee w, List<Line> out) {
        long id = num(it.get("ORDER_ITEM_ID")), pay = num(it.get("ITEM_PAYMENT_AMT")), qty = num(it.get("ORDER_QTY"));
        long base = num(it.get("BASE_DELIVERY_FEE_AMT")), net = Math.max(0, num(it.get("NET_DELIVERY_FEE_AMT")));
        boolean waivable = "FREE_THRESHOLD".equals(it.get("DELIVERY_FEE_DISCOUNT_REASON_CD"));
        List<Map<String, Object>> returns = mapper.findReturns(id);
        Map<Long, Map<String, Object>> refunds = new HashMap<>();
        long others = 0;   // 결품과 미수령으로 돌려준 상품 금액
        LocalDateTime lastOther = LocalDateTime.MIN;
        String own = "WITHDRAW:" + id + ":";
        for (Map<String, Object> r : mapper.findRefunds(id)) {
            String key = (String) r.get("REFUND_REQUEST_KEY_VAL");
            if (key.startsWith(own)) refunds.put(Long.parseLong(key.substring(own.length())), r);
            else {
                others += num(r.get("REFUND_TOTAL_AMT"));
                if (at(r.get("REQUESTED_AT")).isAfter(lastOther)) lastOther = at(r.get("REQUESTED_AT"));
            }
        }
        others -= w.inShortageRefund(id);
        long before = 0;
        for (int k = 0; k < returns.size(); k++) {
            Map<String, Object> ret = returns.get(k);
            int n = (int) num(ret.get("QTY"));
            LocalDateTime when = at(ret.get("CREATED_AT"));
            boolean last = k == returns.size() - 1 && num(it.get("CANCELED_QTY")) + num(it.get("RETURNED_QTY")) == qty && !lastOther.isAfter(when);
            long gross = last ? Math.max(0, pay - others - before) : Math.floorDiv(pay * n, qty);
            before += gross;
            Map<String, Object> r = refunds.get(num(ret.get("SEQ")));
            long refund = r == null ? 0 : num(r.get("REFUND_TOTAL_AMT"));
            long deducted = Math.max(0, gross - refund), fee = Math.max(0, refund - gross);
            boolean ok = (deducted == 0 || waivable && deducted == Math.min(base, gross)) && (fee == 0 || fee == net);
            out.add(new Line(id, (int) num(ret.get("SEQ")), n, when, gross, deducted, deducted > 0 ? w.returnedAmt() : 0, fee, refund, r == null ? null : num(r.get("REFUND_REQUEST_ID")), ok));
        }
    }

    /** 최근 8일 안에 확인한 반품의 주문 가운데 환불 금액이 설명되지 않는 것 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<String> violations() {
        LocalDate since = LocalDate.now(clock).minusDays(SINCE_DAYS);
        List<String> out = new ArrayList<>();
        for (long orderId : mapper.findOrdersReturnedSince(since))
            for (Line l : ofOrder(orderId))
                if (!l.consistent()) out.add(l.refundRequestId() == null ? "ORD_ORDER_ITEM:" + l.orderItemId() : "PAY_REFUND_REQUEST:" + l.refundRequestId());
        return out;
    }

    private static long num(Object o) { return o == null ? 0 : ((Number) o).longValue(); }

    private static LocalDateTime at(Object o) { return o instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (LocalDateTime) o; }
}
