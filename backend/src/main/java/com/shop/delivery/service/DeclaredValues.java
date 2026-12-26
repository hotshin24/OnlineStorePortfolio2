package com.shop.delivery.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.DeliveryPolicy;
import com.shop.order.service.OrderShipmentSupport;
import com.shop.product.service.ProductOrderService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 박스의 신고 가액 (배송 DC-10 B, DC-80 B, 구현 IM-836 A). 박스에 담긴 상품 값 합계가 기준 금액을 넘을 때만 적고, 아니면 NULL(택배사 기본 한도).
 * 주문 줄은 주문 당시 1개 값, 비주문 줄은 송장을 받는 지금의 1개 값 × 담은 수량.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class DeclaredValues {

    /** 택배사가 받지 않을 수 있는 금액 (택배 표준약관 12조) */
    static final long CARRIER_LIMIT = 3_000_000;

    /** 박스 한 줄. orderItemId가 NULL이면 비주문 출고 */
    public record Line(Long orderItemId, Long skuId, int qty, Long freebieOrderId) {
        public Line(Long orderItemId, long skuId, int qty) { this(orderItemId, skuId, qty, null); }
    }
    @org.springframework.beans.factory.annotation.Autowired private com.shop.freebie.FreebieFulfillmentMapper gifts;

    private final OrderShipmentSupport orders;
    private final ProductOrderService products;
    private final DeliveryPolicy policy;

    public DeclaredValues(OrderShipmentSupport orders, ProductOrderService products, DeliveryPolicy policy) {
        this.orders = orders;
        this.products = products;
        this.policy = policy;
    }

    /** 300만 원을 넘는 박스는 막는다. 상품 1개만 담은 박스는 더 나눌 수 없어 받는다 (구현 IM-872 A) */
    public Long forNewBox(List<Line> lines) {
        long total = total(lines);
        if (total > CARRIER_LIMIT && lines.stream().mapToInt(Line::qty).sum() > 1)
            throw new BusinessException(ErrorCode.DECLARED_VALUE_EXCEEDED,
                    "이 박스의 상품 값이 " + String.format("%,d", total) + "원입니다. 300만 원을 넘으면 택배사가 받지 않을 수 있으니 나눠 담으세요.",
                    Map.of("totalAmt", total, "limitAmt", CARRIER_LIMIT));
        return declared(total);
    }

    /** 재발번: 이미 포장한 박스라 한도로 막지 않는다 */
    public Long forReissue(List<Line> lines) {
        return declared(total(lines));
    }

    private Long declared(long total) {
        return total > policy.declaredValueThreshold() ? total : null;
    }

    private long total(List<Line> lines) {
        Map<Long, Long> ordered = orders.unitPrices(lines.stream().map(Line::orderItemId).filter(Objects::nonNull).distinct().toList());
        List<Long> skus = lines.stream().filter(l -> l.orderItemId() == null && l.freebieOrderId() == null).map(Line::skuId).distinct().toList();
        Map<Long, Long> now = skus.isEmpty() ? Map.of() : products.unitPrices(skus);
        return lines.stream().mapToLong(l -> l.qty() * (l.orderItemId() != null ? ordered.get(l.orderItemId()) : l.freebieOrderId() != null ? gifts.findGift(l.freebieOrderId()).freebieUnitValueAmt : now.getOrDefault(l.skuId(), 0L))).sum();
    }
}
