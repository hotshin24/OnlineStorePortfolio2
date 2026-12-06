package com.shop.order.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 주문 상태 = 주문 상품 상태 요약 (7-1 A). 판정 순서 1부터 처음 맞는 값 (OC-60 C, OC-61 C, OC-62 B).
 * 판정 5의 진행 순서는 결제 완료 &lt; 출고 요청 &lt; 출고 &lt; 배송 완료.
 */
final class OrderStatusSummary {

    private static final List<String> TERMINAL = List.of("PAYMENT_EXPIRED", "CANCELED", "RETURNED", "PURCHASE_CONFIRMED");
    private static final Map<String, Integer> PROGRESS = Map.of("PAID", 1, "SHIPMENT_REQUESTED", 2, "SHIPPED", 3, "DELIVERED", 4);

    private OrderStatusSummary() {
    }

    static String of(Collection<String> items) {
        if (items.stream().allMatch("PAYMENT_PENDING"::equals)) return "PAYMENT_PENDING";                       // 판정 1
        if (items.stream().allMatch("PAYMENT_EXPIRED"::equals)) return "PAYMENT_EXPIRED";                       // 판정 2
        List<String> open = items.stream().filter(s -> !TERMINAL.contains(s)).toList();
        if (!open.isEmpty() && open.stream().allMatch("GIFT_ACCEPT_PENDING"::equals)) return "GIFT_ACCEPT_PENDING"; // 판정 3
        if (!open.isEmpty() && open.stream().allMatch(PROGRESS::containsKey)) {
            boolean before = open.stream().anyMatch(s -> PROGRESS.get(s) <= 2);
            boolean after = open.stream().anyMatch(s -> PROGRESS.get(s) >= 3);
            if (before && after) return "PARTIALLY_SHIPPED";                                                     // 판정 4
            return open.stream().min((a, b) -> PROGRESS.get(a) - PROGRESS.get(b)).orElseThrow();                 // 판정 5
        }
        if (!open.isEmpty()) throw new IllegalStateException("요약할 수 없는 주문 상품 상태 조합: " + items);
        if (items.contains("PURCHASE_CONFIRMED")) return "COMPLETED";                                           // 판정 6
        if (items.stream().allMatch("CANCELED"::equals)) return "ALL_CANCELED";                                 // 판정 7
        if (items.stream().allMatch("RETURNED"::equals)) return "ALL_RETURNED";                                 // 판정 8
        return "CANCELED_RETURNED";                                                                             // 판정 9
    }
}
