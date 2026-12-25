package com.shop.settlement;

import com.shop.settlement.RevenueMapper.SettlementMonth;
import com.shop.settlement.RevenueRows.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 매출 인식 (WC-18 B~WC-22 A, WC-62 A). 주문 하나의 배송 완료, 되돌림, 반품을 기록한 차례로 읽어, 원장에 없는 것만 넣는다.
 * 주문과 배송 행은 잠그지 않는다. 고객 업무가 정산을 기다리지 않게 하기 위해서다. 읽은 뒤에 생긴 일은 다음 실행이 넣는다.
 * 넣는 달은 일이 생긴 달이고, 그 달이 이미 가마감됐으면 다음 열린 달에 원래 달을 적어 넣는다. 달을 공유로 잠가 넣는 동안 가마감할 수 없다.
 */
@Service
public class RevenueService {

    private static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyyMM");

    private final RevenueMapper mapper;
    private final SettlementRules rules;
    private final Clock clock;

    public RevenueService(RevenueMapper mapper, SettlementRules rules, Clock clock) {
        this.mapper = mapper;
        this.rules = rules;
        this.clock = clock;
    }

    /** 사람이 봐야 하는 자료. 짐작해서 넣지 않고 그 주문을 통째로 되돌린다 */
    public static class UnclearException extends RuntimeException {
        public UnclearException(String m) { super(m); }
    }

    /**
     * 장부를 시작한 달부터 이번 달까지 정산 달을 연다. 첫 달은 처음 값을 승인한 뒤 사람이 열어야 하므로 여기서 만들지 않는다.
     * @return 첫 달. 아직 시작하지 않았으면 null
     */
    @Transactional
    public YearMonth openMonths() {
        List<Month> have = mapper.findMonths();
        if (have.isEmpty()) return null;
        YearMonth now = YearMonth.now(clock);
        for (YearMonth m = YearMonth.parse(have.getLast().closingYm, YM).plusMonths(1); !m.isAfter(now); m = m.plusMonths(1)) {
            SettlementMonth row = new SettlementMonth();
            row.closingYm = m.format(YM);
            mapper.insertMonth(row);
        }
        return YearMonth.parse(have.getFirst().closingYm, YM);
    }

    @Transactional(readOnly = true)
    public List<Long> pendingOrders(LocalDateTime from, YearMonth first, long after, int limit) {
        return mapper.findPendingOrders(from, first.atDay(1).atStartOfDay(), after, limit);
    }

    /** 주문 하나 = 트랜잭션 하나. @return 넣은 줄 수 */
    @Transactional
    public int recognize(long orderId, YearMonth first) {
        Order o = mapper.findOrder(orderId);
        if (o == null || !countable(o)) return 0;
        Map<Long, Item> items = mapper.findItems(orderId).stream().collect(Collectors.toMap(i -> i.orderItemId, i -> i));
        Book book = new Book(o, mapper.findLines(orderId));
        LocalDateTime start = first.atDay(1).atStartOfDay();
        for (Event e : mapper.findEvents(orderId)) {
            Item it = items.get(e.orderItemId);
            if (it == null) throw new UnclearException("주문 상품이 없음: " + e.orderItemId);
            // 장부를 열기 전에 끝난 일. 열기 전 날짜라도 연 뒤에 적은 것은 열 때 몰랐던 것이라 열린 달에 넣는다
            if (e.occurredAt.isBefore(start) && e.recordedAt.isBefore(start)) {
                book.beforeBooks(it, e);
                continue;
            }
            switch (e.kind) {
                case "DELIVERED" -> delivered(book, it, e);
                case "REVERTED" -> reverted(book, it, e);
                default -> returned(book, it, e);
            }
        }
        return book.added;
    }

    /**
     * 정산에 넣을 주문인가. 가짜 결제사의 거래는 넣지 않는다 (WC-459 B). 매출 원장에 들어가는 모든 줄이 여기를 지난다.
     * 결제 표에 그것을 확실히 가르는 칸이 아직 없어 지금은 거르지 못한다. 그 칸이 정해질 때까지 배치를 켜지 않는다
     */
    static boolean countable(Order o) { return true; }

    private void delivered(Book b, Item it, Event e) {
        String key = "RECOGNIZE:" + e.sourceId;
        if (b.has(key)) return;
        int required = e.qty > 0 ? e.qty : it.orderQty - it.canceledQty, qty = required - b.returned(it.orderItemId);
        if (b.held(it.orderItemId) != 0) throw new UnclearException("이미 매출로 넣은 상품이 다시 배송 완료됨: 주문 상품 " + it.orderItemId);
        if (qty < 1) return;
        Line l = b.line(key, "RECOGNITION", e, monthOf(e.occurredAt));
        l.orderItemStatusHistId = e.sourceId;
        fill(l, it, RevenueAmounts.recognized(sold(it), qty), qty);
        b.insert(l);
        if (!b.feeLive() && b.old.isEmpty()) deliveryFee(b, e);   // 장부를 열기 전에 배송 완료된 상품이 있으면 배송비도 그때의 것이다
    }

    /** 고객이 낸 배송비를 첫 배송 완료 때 한 번. 할인은 기본 배송비에서 먼저 뺀다 */
    private void deliveryFee(Book b, Event e) {
        Order o = b.order;
        long offBase = Math.min(o.deliveryFeeDiscountAmt, o.baseDeliveryFeeAmt);
        fee(b, "DELIVERY_FEE:BASE:" + o.orderId + ":" + e.sourceId, "BASE", o.baseDeliveryFeeAmt - offBase, e, null);
        fee(b, "DELIVERY_FEE:REMOTE_AREA:" + o.orderId + ":" + e.sourceId, "REMOTE_AREA", o.remoteAreaDeliveryFeeAmt - (o.deliveryFeeDiscountAmt - offBase), e, null);
    }

    private void fee(Book b, String key, String type, long amt, Event e, Line original) {
        if (amt == 0 || b.has(key)) return;
        Line l = b.line(key, "DELIVERY_FEE", e, original == null ? monthOf(e.occurredAt) : original.originalRecognitionYm);
        l.feeTypeCd = type;
        l.taxationTypeCd = "TAXABLE";
        l.originalRevenueLedgerId = original == null ? null : original.revenueLedgerId;
        l.grossSalesAmt = l.netRevenueAmt = amt;
        l.vatAmt = original == null ? rules.vat(amt) : -original.vatAmt;
        l.supplyRevenueAmt = amt - l.vatAmt;
        b.insert(l);
    }

    private void reverted(Book b, Item it, Event e) {
        String key = "REVERSE:" + e.sourceId;
        if (b.has(key)) return;
        requireInBooks(b, it);
        int held = b.held(it.orderItemId);
        if (held == 0) return;   // 이미 다 반품된 것
        Line original = b.lastRecognition(it.orderItemId);
        // 다시 배송 완료된 것을 앞의 되돌림으로 지우지 않는다. 되돌림은 그 전의 인식만 되돌린다
        if (original.orderItemStatusHistId != null && original.orderItemStatusHistId > e.sourceId) throw new UnclearException("되돌림이 나중 배송 완료보다 늦게 들어옴: 주문 상품 " + it.orderItemId);
        Line l = b.line(key, "RECOGNITION_REVERSAL", e, original.originalRecognitionYm);
        l.orderItemStatusHistId = e.sourceId;
        minus(b, l, it, original, held, held);
        b.insert(l);
        if (b.nothingDelivered()) for (Line f : b.liveFees()) fee(b, "REVERSE_FEE:" + f.revenueLedgerId + ":" + e.sourceId, f.feeTypeCd, -f.netRevenueAmt, e, f);
    }

    private void returned(Book b, Item it, Event e) {
        String key = "RETURN:" + e.sourceId;
        if (b.has(key)) return;
        requireInBooks(b, it);
        int held = b.held(it.orderItemId);
        Line original = b.lastRecognition(it.orderItemId);
        if (original == null) throw new UnclearException("매출로 넣은 적이 없는 상품의 반품: 주문 상품 " + it.orderItemId);
        if (e.qty > held) throw new UnclearException("갖고 있는 수량보다 많은 반품: 주문 상품 " + it.orderItemId + " " + e.qty + "/" + held);
        Line l = b.line(key, "RETURN", e, original.originalRecognitionYm);
        l.claimItemId = e.sourceId;
        minus(b, l, it, original, held, e.qty);
        b.insert(l);
        waivedFee(b, e);
    }

    /** 장부를 열기 전의 매출은 지어내지 않는다 (WC-459 B). 적는 방법이 정해질 때까지 그 주문을 넣지 않고 배치 결과에 남긴다 */
    private static void requireInBooks(Book b, Item it) {
        if (b.lastRecognition(it.orderItemId) == null && b.old.contains(it.orderItemId))
            throw new UnclearException("장부를 열기 전에 배송 완료된 상품의 반품이나 되돌림: 주문 상품 " + it.orderItemId);
    }

    /** 무료배송 조건이 깨져 환불에서 뺀 배송비. 주문마다 한 번. 구한 금액이 기본 배송비를 넘거나 0보다 작으면 다른 까닭의 차이라 넣지 않고 알린다 */
    private void waivedFee(Book b, Event e) {
        String key = "DELIVERY_FEE:WAIVED:" + b.order.orderId;
        if (b.has(key) || !"FREE_THRESHOLD".equals(b.order.deliveryFeeDiscountReasonCd)) return;
        long amt = mapper.findRebilledDeliveryFee(b.order.orderId);
        if (amt < 0 || amt > b.order.baseDeliveryFeeAmt) throw new UnclearException("반품 환불에서 덜 돌려준 금액이 배송비와 맞지 않음: 주문 " + b.order.orderNo + " " + amt);
        fee(b, key, "WAIVED_REBILL", amt, e, null);
    }

    private RevenueAmounts.Sold sold(Item i) { return new RevenueAmounts.Sold(i.unitPriceAmt, i.discountAmt, i.pointAmt, i.orderQty, "TAXABLE".equals(i.taxationTypeCd) ? rules.vatRounding() : null); }

    private void minus(Book b, Line l, Item it, Line original, int held, int qty) {
        l.originalRevenueLedgerId = original.revenueLedgerId;
        l.unitCostAmt = original.unitCostAmt;   // 처음 인식한 단가로 되돌린다 (WC-46 A). 아직 모르면 월 준비가 함께 채운다
        if (original.unitCostAmt != null) l.costAmt = original.unitCostAmt.multiply(BigDecimal.valueOf(-qty)).setScale(0, RoundingMode.HALF_UP).longValueExact();
        fill(l, it, RevenueAmounts.taken(sold(it), b.left(it.orderItemId), held, qty), -qty);
    }

    private static void fill(Line l, Item it, RevenueAmounts a, int qty) {
        l.recognizedQty = qty;
        l.grossSalesAmt = a.gross();
        l.discountAmt = a.discount();
        l.pointUsedAmt = a.point();
        l.netRevenueAmt = a.net();
        l.vatAmt = a.vat();
        l.supplyRevenueAmt = a.net() - a.vat();
        l.taxationTypeCd = it.taxationTypeCd;
        l.brandId = it.brandId;
        l.styleId = it.styleId;
        l.skuId = it.skuId;
        l.affiliateId = it.affiliateId;
        l.orderItemId = it.orderItemId;
    }

    private static String monthOf(LocalDateTime at) { return at.format(YM); }

    /** 주문 하나의 원장. 지금까지의 줄에 이번에 넣은 줄을 이어 센다 */
    private class Book {
        final Order order;
        final List<Line> lines;
        final Map<String, String> months = new HashMap<>();
        /** 장부를 열기 전에 배송 완료되고 되돌리지 않은 주문 상품 */
        final Set<Long> old = new HashSet<>();
        int added;

        Book(Order order, List<Line> lines) {
            this.order = order;
            this.lines = new ArrayList<>(lines);
        }

        void beforeBooks(Item it, Event e) {
            if ("DELIVERED".equals(e.kind)) old.add(it.orderItemId);
            else if ("REVERTED".equals(e.kind)) old.remove(it.orderItemId);
        }

        boolean has(String key) { return lines.stream().anyMatch(l -> l.ledgerKeyVal.equals(key)); }

        int held(long itemId) { return lines.stream().filter(l -> l.orderItemId != null && l.orderItemId == itemId).mapToInt(l -> l.recognizedQty).sum(); }

        RevenueAmounts left(long itemId) {
            return lines.stream().filter(l -> l.orderItemId != null && l.orderItemId == itemId)
                    .map(l -> new RevenueAmounts(l.grossSalesAmt, l.discountAmt, l.pointUsedAmt, l.netRevenueAmt, l.vatAmt)).reduce(RevenueAmounts.ZERO, RevenueAmounts::plus);
        }

        int returned(long itemId) { return -lines.stream().filter(l -> "RETURN".equals(l.revenueEventCd) && l.orderItemId == itemId).mapToInt(l -> l.recognizedQty).sum(); }

        Line lastRecognition(long itemId) { return lines.stream().filter(l -> "RECOGNITION".equals(l.revenueEventCd) && l.orderItemId == itemId).reduce((a, x) -> x).orElse(null); }

        /** 되돌리지 않은 첫 배송비 줄. 환불로 줄어든 배송비는 살아 있는 것으로 본다. 다시 넣지 않기 위해서다 */
        List<Line> liveFees() {
            return lines.stream().filter(l -> "DELIVERY_FEE".equals(l.revenueEventCd) && l.originalRevenueLedgerId == null && !"WAIVED_REBILL".equals(l.feeTypeCd))
                    .filter(l -> lines.stream().noneMatch(r -> r.ledgerKeyVal.startsWith("REVERSE_FEE:" + l.revenueLedgerId + ":"))).toList();
        }

        boolean feeLive() { return !liveFees().isEmpty(); }

        /** 배송 완료가 모두 되돌려졌나. 배송된 뒤 반품된 상품은 배송된 것이라 배송비를 되돌리지 않는다 */
        boolean nothingDelivered() {
            Set<Long> live = new HashSet<>();
            for (Line l : lines) {
                if ("RECOGNITION".equals(l.revenueEventCd)) live.add(l.orderItemId);
                else if ("RECOGNITION_REVERSAL".equals(l.revenueEventCd)) live.remove(l.orderItemId);
            }
            return live.isEmpty();
        }

        Line line(String key, String event, Event e, String originalYm) {
            Line l = new Line();
            l.ledgerKeyVal = key;
            l.revenueEventCd = event;
            l.occurredAt = e.occurredAt;
            l.recognitionYm = months.computeIfAbsent(monthOf(e.occurredAt), m -> {
                String open = mapper.lockOpenMonthFrom(m);
                if (open == null) throw new UnclearException("넣을 수 있는 열린 달이 없음: " + m);
                return open;
            });
            l.originalRecognitionYm = originalYm;
            l.orderId = order.orderId;
            l.orderNo = order.orderNo;
            l.salesChannelCd = order.salesChannelCd;
            return l;
        }

        void insert(Line l) {
            mapper.insertLine(l);
            lines.add(l);
            added++;
        }
    }

    /** 열린 달의 월 매출을 원장에서 다시 만든다. 가마감한 달은 건드리지 않는다 (WC-19 C) */
    @Transactional
    public int aggregateOpenMonths() {
        int n = 0;
        for (Month m : mapper.findMonths()) {
            if (!m.closingYm.equals(mapper.lockOpenMonthFrom(m.closingYm))) continue;
            aggregate(m.closingYm);
            n++;
        }
        return n;
    }

    /** 부르는 쪽이 그 달을 잠그고 미마감인 것을 확인한 뒤에 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void aggregate(String ym) {
        SettlementMonth row = new SettlementMonth();
        row.closingYm = ym;
        row.at = LocalDateTime.now(clock);
        mapper.deleteMonthlyRevenue(ym);
        mapper.insertMonthlyRevenue(row);
    }
}
