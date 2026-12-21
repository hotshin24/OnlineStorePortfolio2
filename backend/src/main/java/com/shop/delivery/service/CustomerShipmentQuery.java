package com.shop.delivery.service;

import com.shop.delivery.DeliveryProperties;
import com.shop.delivery.domain.CustomerWaybillLine;
import com.shop.delivery.mapper.CustomerDeliveryMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 고객 주문 상세의 배송 조회 (구현 IM-511 A)와 출고 전 취소 가능 판정 (IM-512 A). 읽기만 한다.
 * 택배사 이름과 조회 주소는 외부 업체 마스터가 1차 DDL 밖이라(IM-8 A) 설정값(데모 상수)이다.
 */
@Service
@Transactional(readOnly = true)
public class CustomerShipmentQuery {

    /** 출고 전 취소를 받는 출고 요청 상태 (주문 OC-370 A, 구현 IM-389 B, ShipmentRequestService.cancelForOrder와 같다) */
    public static final Set<String> CANCELABLE = Set.of("READY", "WAITING_STOCK");

    private final CustomerDeliveryMapper mapper;
    private final DeliveryProperties props;

    public CustomerShipmentQuery(CustomerDeliveryMapper mapper, DeliveryProperties props) {
        this.mapper = mapper;
        this.props = props;
    }

    /** 운송장 하나. orderItemIds는 그 운송장에 담긴 주문 상품 */
    public record Waybill(String trackingNo, String carrierNm, String trackingUrl, String shipmentWaybillStatusCd,
                          LocalDateTime shippedAt, LocalDate expectedDeliveryDt, LocalDateTime deliveredAt, List<Long> orderItemIds) {}

    public List<Waybill> waybillsOfOrder(long orderId) {
        Map<Long, List<CustomerWaybillLine>> byWaybill = new LinkedHashMap<>();
        for (CustomerWaybillLine l : mapper.findWaybillLines(orderId))
            byWaybill.computeIfAbsent(l.shipmentWaybillId, k -> new ArrayList<>()).add(l);
        List<Waybill> out = new ArrayList<>();
        for (List<CustomerWaybillLine> lines : byWaybill.values()) {
            CustomerWaybillLine w = lines.get(0);
            Set<Long> items = new LinkedHashSet<>();
            for (CustomerWaybillLine l : lines) if (l.orderItemId != null && l.packedQty > 0) items.add(l.orderItemId);
            out.add(new Waybill(w.trackingNo, props.carrierNm(), trackingUrl(w.trackingNo), w.shipmentWaybillStatusCd,
                    w.shippedAt, w.expectedDeliveryDt, w.deliveredAt, List.copyOf(items)));
        }
        return out;
    }

    /** 출고 요청이 하나 이상 있고 취소되지 않은 요청이 모두 출고 대기·재고 입고 대기 (보류 여부와 관계없이) */
    public boolean requestsCancelable(long orderId) {
        List<String> open = mapper.findRequestStatuses(orderId).stream().filter(s -> !"CANCELED".equals(s)).toList();
        return !open.isEmpty() && CANCELABLE.containsAll(open);
    }

    String trackingUrl(String trackingNo) {
        String t = props.carrierTrackingUrl();
        if (t == null || t.isBlank() || trackingNo == null) return null;
        return t.replace("{trackingNo}", URLEncoder.encode(trackingNo, StandardCharsets.UTF_8));
    }
}
