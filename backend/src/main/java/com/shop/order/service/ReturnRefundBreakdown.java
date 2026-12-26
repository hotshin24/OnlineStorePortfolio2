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
 *   <li>판매자 잘못이 섞이면({@link DeliveryFeeRefundRule}) 면제 배송비를 빼지 않고, 앞 반품에서 이미 뺐으면 그 잘못이 확정된 환불(결품, 못 받은 수량, 불량 반품)에
 *       한 번 더해 돌려준다 (배송비-2 B, 배송비-3 A). 더한 금액은 그 상품의 상품 몫이 아니다.</li>
 *   <li>회수 중 택배사가 잃어버려 환불한 수량도 한 회차다. 재고 원장에는 없으므로 신청 상품과 환불 요청에서 읽고 순번은 0이다 (CL-219 A).</li>
 * </ul>
 */
@Service
public class ReturnRefundBreakdown {

    /** 매일 검증 규칙 이름. 주문 매일 검증이 함께 본다 */
    public static final String RULE = "WAIVED_FEE_REFUND";
    private static final int SINCE_DAYS = 8;

    /** 나눗셈 끝수로 설명되는 차이의 한계(원). 상품 몫과 배송비를 이것으로 가른다 */
    private static final long ROUNDING = 100;

    /**
     * waivedDeliveryFeeReturnedAmt = 이 반품에서 뺀 면제 배송비 가운데 뒤에 돌려준 금액. deliveryFeeRefundedAmt = 이 반품에 더해 돌려준 배송비(처음 낸 배송비 또는 앞 반품에서 뺀 면제 배송비).
     * consistent = 뺀 금액과 돌려준 금액이 그 주문의 배송비 규칙으로 설명된다
     */
    public record Line(long orderItemId, int seq, int qty, LocalDateTime confirmedAt, long productRefundAmt, long waivedDeliveryFeeDeductedAmt,
                       long waivedDeliveryFeeReturnedAmt, long deliveryFeeRefundedAmt, long refundAmt, Long refundRequestId, boolean consistent, long returnShippingFeeDeductedAmt, long pointShortageDeductedAmt, long freebieUnreturnedDeductedAmt) {
        public Line(long orderItemId, int seq, int qty, LocalDateTime confirmedAt, long productRefundAmt, long waivedDeliveryFeeDeductedAmt,
                    long waivedDeliveryFeeReturnedAmt, long deliveryFeeRefundedAmt, long refundAmt, Long refundRequestId, boolean consistent,
                    long returnShippingFeeDeductedAmt, long pointShortageDeductedAmt) {
            this(orderItemId, seq, qty, confirmedAt, productRefundAmt, waivedDeliveryFeeDeductedAmt, waivedDeliveryFeeReturnedAmt,
                 deliveryFeeRefundedAmt, refundAmt, refundRequestId, consistent, returnShippingFeeDeductedAmt, pointShortageDeductedAmt, 0);
        }
    }

    /**
     * 이번 환불을 만들기 직전의 상태. productRefundedAmt = 이 주문 상품에서 이미 돌려준 상품 값(배송비는 뺌).
     * waivedFeeToReturn = 앞 반품에서 뺐고 아직 돌려주지 않은 면제 배송비. 판매자 잘못이 확정되는 환불에만 더한다
     */
    public record Before(long productRefundedAmt, long waivedFeeToReturn) {}

    /** 한 주문의 계산. canceledItemId = 면제 배송비를 취소(결품, 못 받은 수량) 환불에 더해 돌려준 상품, 없으면 null */
    private record Calc(List<Line> lines, Map<Long, Long> othersProduct, boolean waivable, long deducted, long returned, Long canceledItemId, long extra, long net, long canceledQty) {}

    private final ReturnRefundMapper mapper;
    private final Clock clock;
    private final DeliveryFeeRefundRule rule;

    public ReturnRefundBreakdown(ReturnRefundMapper mapper, Clock clock, DeliveryFeeRefundRule rule) {
        this.rule = rule;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** 읽는 동안 새 반품이 끼어들어 어긋나 보이지 않게 한 순간의 자료로 읽는다 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Line> ofOrder(long orderId) {
        Calc c = calc(mapper.findItems(orderId));
        List<Line> out = c.lines();
        long deducts = out.stream().filter(l -> l.waivedDeliveryFeeDeductedAmt() > 0).count(), fees = out.stream().filter(l -> l.deliveryFeeRefundedAmt() > 0).count();
        // 면제 배송비와 처음 배송비는 주문에 하나라 한 번만 빼고 한 번만 돌려준다
        boolean ok = deducts <= 1 && fees <= 1;
        if (!c.waivable()) ok &= deducts + fees <= 1;
        else {
            // 판매자 잘못이 있으면 뺀 금액이 모두 돌아갔고, 없으면 돌려준 것이 없다. 상품 값 밖으로 나간 금액은 돌려준 면제 배송비와 처음 낸 추가 배송비로만 설명된다
            ok &= c.returned() == (rule.sellerFault(orderId, c.canceledQty()) ? c.deducted() : 0);
            ok &= near(c.extra(), c.returned()) || c.net() > 0 && near(c.extra(), c.returned() + c.net());
        }
        if (ok) return out;
        boolean marked = deducts + fees > 0;
        return out.stream().map(l -> marked && l.waivedDeliveryFeeDeductedAmt() + l.deliveryFeeRefundedAmt() == 0 ? l
                : new Line(l.orderItemId(), l.seq(), l.qty(), l.confirmedAt(), l.productRefundAmt(), l.waivedDeliveryFeeDeductedAmt(), l.waivedDeliveryFeeReturnedAmt(), l.deliveryFeeRefundedAmt(), l.refundAmt(),
                        l.refundRequestId(), false, l.returnShippingFeeDeductedAmt(), l.pointShortageDeductedAmt(), l.freebieUnreturnedDeductedAmt())).toList();
    }

    private static boolean near(long a, long b) { return Math.abs(a - b) < ROUNDING; }

    /**
     * 반품, 결품, 못 받은 수량의 환불을 만드는 트랜잭션이 주문 행을 잠근 뒤 부른다.
     *
     * @param countedQty 취소 수량에는 이미 적었지만 환불 요청은 아직 없는 이번 수량 (결품). 아직 적지 않았으면 0
     */
    @Transactional(readOnly = true)
    public Before before(long orderId, long orderItemId, int countedQty) {
        List<Map<String, Object>> items = mapper.findItems(orderId);
        for (Map<String, Object> it : items) if (num(it.get("ORDER_ITEM_ID")) == orderItemId) it.put("CANCELED_QTY", num(it.get("CANCELED_QTY")) - countedQty);
        Calc c = calc(items);
        long returned = c.lines().stream().filter(l -> l.orderItemId() == orderItemId).mapToLong(Line::productRefundAmt).sum();
        return new Before(returned + c.othersProduct().getOrDefault(orderItemId, 0L), c.waivable() ? c.deducted() - c.returned() : 0);
    }

    private record Item(Map<String, Object> row, List<Map<String, Object>> returns, Map<Long, Map<String, Object>> refunds, long others, LocalDateTime lastOther, long lastOtherId) {
        long id() { return num(row.get("ORDER_ITEM_ID")); }

        /** 취소 수량의 환불이 그 수량의 상품 값보다 많은 만큼. 상품 몫은 버림이라 끝수 몇 원을 넘지 않는다 */
        long excess() { return others - Math.floorDiv(num(row.get("ITEM_PAYMENT_AMT")) * num(row.get("CANCELED_QTY")), num(row.get("ORDER_QTY"))); }
    }

    private Calc calc(List<Map<String, Object>> rows) {
        List<Item> items = rows.stream().map(this::read).toList();
        boolean waivable = !rows.isEmpty() && "FREE_THRESHOLD".equals(rows.getFirst().get("DELIVERY_FEE_DISCOUNT_REASON_CD"));
        long net = rows.isEmpty() ? 0 : Math.max(0, num(rows.getFirst().get("NET_DELIVERY_FEE_AMT")));
        long deducted = items.stream().flatMap(i -> lines(i, 0, 0).stream()).mapToLong(Line::waivedDeliveryFeeDeductedAmt).sum();
        // 취소 환불이 상품 값보다 뺀 금액만큼 많으면 거기에 더해 돌려준 것이다
        Long canceledItem = !waivable || deducted == 0 ? null : items.stream().filter(i -> i.excess() * 2 >= deducted).map(Item::id).findFirst().orElse(null);
        List<Line> raw = new ArrayList<>();
        Map<Long, Long> others = new HashMap<>();
        for (Item i : items) {
            long back = canceledItem != null && canceledItem == i.id() ? deducted : 0;
            others.put(i.id(), i.others() - back);
            raw.addAll(lines(i, back, deducted));
        }
        long fees = raw.stream().mapToLong(Line::deliveryFeeRefundedAmt).sum();
        long returned = canceledItem != null || waivable && deducted > 0 && fees >= deducted ? deducted : 0;
        long extra = fees + items.stream().mapToLong(i -> Math.max(0, i.excess())).sum();
        List<Line> out = returned == 0 ? raw : raw.stream().map(l -> l.waivedDeliveryFeeDeductedAmt() == 0 ? l : new Line(l.orderItemId(), l.seq(), l.qty(), l.confirmedAt(), l.productRefundAmt(),
                l.waivedDeliveryFeeDeductedAmt(), l.waivedDeliveryFeeDeductedAmt(), l.deliveryFeeRefundedAmt(), l.refundAmt(), l.refundRequestId(), l.consistent(), l.returnShippingFeeDeductedAmt(), l.pointShortageDeductedAmt(), l.freebieUnreturnedDeductedAmt())).toList();
        return new Calc(out, others, waivable, deducted, returned, canceledItem, extra, net, items.stream().mapToLong(i -> num(i.row().get("CANCELED_QTY"))).sum());
    }

    private Item read(Map<String, Object> it) {
        long id = num(it.get("ORDER_ITEM_ID"));
        Map<Long, Map<String, Object>> refunds = new HashMap<>();
        long others = 0;   // 결품과 미수령으로 돌려준 금액
        LocalDateTime lastOther = LocalDateTime.MIN;
        long lastOtherId = 0;
        String own = "WITHDRAW:" + id + ":";
        for (Map<String, Object> r : mapper.findRefunds(id)) {
            String key = (String) r.get("REFUND_REQUEST_KEY_VAL");
            if (key.startsWith(own)) refunds.put(Long.parseLong(key.substring(own.length())), r);
            else {
                others += num(r.get("REFUND_TOTAL_AMT"));
                if (at(r.get("REQUESTED_AT")).isAfter(lastOther)) lastOther = at(r.get("REQUESTED_AT"));
                lastOtherId = Math.max(lastOtherId, num(r.get("REFUND_REQUEST_ID")));
            }
        }
        List<Map<String, Object>> returns = new ArrayList<>(mapper.findReturns(id));
        returns.addAll(mapper.findLostReturns(id));
        returns.sort(java.util.Comparator.comparing(r -> at(r.get("CREATED_AT"))));
        return new Item(it, returns, refunds, others, lastOther, lastOtherId);
    }

    /** @param back 취소 환불에 들어 있는 면제 배송비, waived 이 주문에서 뺀 면제 배송비 */
    private List<Line> lines(Item i, long back, long waived) {
        Map<String, Object> it = i.row();
        long pay = num(it.get("ITEM_PAYMENT_AMT")), qty = num(it.get("ORDER_QTY")), base = num(it.get("BASE_DELIVERY_FEE_AMT")), net = Math.max(0, num(it.get("NET_DELIVERY_FEE_AMT")));
        boolean waivable = "FREE_THRESHOLD".equals(it.get("DELIVERY_FEE_DISCOUNT_REASON_CD"));
        List<Line> out = new ArrayList<>();
        long others = i.others() - back, before = 0;
        for (int k = 0; k < i.returns().size(); k++) {
            Map<String, Object> ret = i.returns().get(k);
            int n = (int) num(ret.get("QTY"));
            LocalDateTime when = at(ret.get("CREATED_AT"));
            boolean lost = ret.get("SEQ") == null;
            Map<String, Object> r = lost ? ret.get("REFUND_REQUEST_ID") == null ? null : ret : i.refunds().get(num(ret.get("SEQ")));
            // 앞뒤는 환불 요청 번호로 본다: 주문 행을 잠그고 만들어 처리한 차례와 같고, 같은 시각이어도 갈린다. 이 반품의 환불이 0원이라 요청이 없으면 시각으로 본다
            boolean after = r == null ? i.lastOther().isAfter(when) : i.lastOtherId() > num(r.get("REFUND_REQUEST_ID"));
            boolean last = k == i.returns().size() - 1 && num(it.get("CANCELED_QTY")) + num(it.get("RETURNED_QTY")) == qty && !after;
            long gross = last ? Math.max(0, pay - others - before) : Math.floorDiv(pay * n, qty);
            before += gross;
            long refund = r == null ? 0 : num(r.get("REFUND_TOTAL_AMT"));
            String own = "WITHDRAW:" + i.id() + ":";
            long returnFee = lost ? 0 : r == null ? num(mapper.findReturnFee(own + num(ret.get("SEQ")))) : num(r.get("RETURN_FEE"));
            long shortage = lost ? 0 : num(mapper.findPointShortage(own + num(ret.get("SEQ"))));
            String giftKey = lost ? r == null ? null : (String) r.get("REFUND_REQUEST_KEY_VAL") : own + num(ret.get("SEQ"));
            long gift = giftKey == null ? 0 : num(mapper.findFreebieDeduction(giftKey));
            long deducted = Math.max(0, gross - returnFee - shortage - gift - refund), fee = Math.max(0, refund - gross + returnFee + shortage + gift);
            boolean ok = (deducted == 0 || waivable && deducted == Math.min(base, gross)) && returnFee + shortage + gift <= gross
                    && (fee == 0 || fee == net || waivable && (fee == waived || fee == net + waived));
            out.add(new Line(i.id(), (int) num(ret.get("SEQ")), n, when, gross, deducted, 0, fee, refund,
                    r == null ? null : num(r.get("REFUND_REQUEST_ID")), ok, returnFee, shortage, gift));
        }
        return out;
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
