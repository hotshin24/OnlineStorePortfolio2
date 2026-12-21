package com.shop.delivery.service;

import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.order.domain.OrderShipmentOrder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * 배송 고객 안내 알림 (알림 정책명세 부록, 배송 세부 4-11, 구현 IM-258~IM-263).
 * <ul>
 *   <li>출고 안내 DLV_SHIPPED: 출발 확정 트랜잭션에서 출고 1건 = 알림 1건, 키 DLV_SHIPPED:{출고 ID}. 받는 사람은 그 출고에 든 주문의 주문 회원.
 *       회원이 둘 이상이면 회원마다 키 끝에 :{회원 ID} (IM-259 A).</li>
 *   <li>배송 완료 안내 DLV_DELIVERED: 운송장 배송 완료 입력 트랜잭션에서 운송장마다 1건, 키 DLV_DELIVERED:{운송장 ID}. 되돌린 뒤 다시 넣어도 같은 키라
 *       다시 보내지 않고, 되돌릴 때 보낸 알림을 취소하지 않는다 (IM-260 A).</li>
 * </ul>
 * 변수: 주문번호(대표 = 가장 작은 주문 ID, 여럿이면 "외 n건")·운송장번호(쉼표), 배송 완료는 배송완료일(M월 d일)도. 개인정보는 넣지 않는다 (NT-11 A, IM-263 A).
 * 비회원 주문은 1차에 받는 사람 처리가 없어 보내지 않는다 (IM-230 A와 같음).
 */
@Component
public class DeliveryNotices {

    private final NotificationService notifications;

    public DeliveryNotices(NotificationService notifications) {
        this.notifications = notifications;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void shipped(long shipmentId, Collection<OrderShipmentOrder> orders, List<String> trackingNos) {
        Map<Long, List<OrderShipmentOrder>> byMember = byMember(orders);
        String base = NotificationType.DLV_SHIPPED.name() + ":" + shipmentId;
        byMember.forEach((member, os) -> {
            Map<String, String> vars = new LinkedHashMap<>();
            vars.put("주문번호", orderText(os));
            vars.put("운송장번호", String.join(", ", trackingNos));
            notifications.request(NotificationType.DLV_SHIPPED, Recipient.member(member), byMember.size() == 1 ? base : base + ":" + member,
                    "DLV_SHIPMENT", shipmentId, vars);
        });
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void delivered(long waybillId, Collection<OrderShipmentOrder> orders, String trackingNo, LocalDateTime deliveredAt) {
        Map<Long, List<OrderShipmentOrder>> byMember = byMember(orders);
        String base = NotificationType.DLV_DELIVERED.name() + ":" + waybillId;
        byMember.forEach((member, os) -> {
            Map<String, String> vars = new LinkedHashMap<>();
            vars.put("주문번호", orderText(os));
            vars.put("운송장번호", trackingNo);
            vars.put("배송완료일", deliveredAt.getMonthValue() + "월 " + deliveredAt.getDayOfMonth() + "일");
            notifications.request(NotificationType.DLV_DELIVERED, Recipient.member(member), byMember.size() == 1 ? base : base + ":" + member,
                    "DLV_SHIPMENT_WAYBILL", waybillId, vars);
        });
    }

    /**
     * 출고 확정 무효 안내 (알림 NT-65 A, NT-66 A). 출고 안내가 이미 나간 회원에게만 되돌린 송장번호를 알린다.
     * 아직 대기 중이면 출고 안내를 취소하고, 남은 박스가 있으면 남은 송장번호로 다시 요청한다.
     *
     * @param orders 되돌리기 전 그 출고에 담긴 주문 전부. 출고 안내는 송장번호를 모두 적어 보내므로 남은 박스의 회원도 무효가 된 번호를 받았다
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void dispatchVoided(long shipmentId, Collection<OrderShipmentOrder> orders, long firstVoidedWaybillId, List<String> voided, List<String> remaining) {
        Map<Long, List<OrderShipmentOrder>> byMember = byMember(orders);
        byMember.forEach((member, os) -> {
            String tail = firstVoidedWaybillId + (byMember.size() == 1 ? "" : ":" + member);
            Map<String, String> vars = new LinkedHashMap<>();
            vars.put("주문번호", orderText(os));
            switch (notifications.withdraw(NotificationType.DLV_SHIPPED, "DLV_SHIPMENT", shipmentId, member)) {
                case ALREADY_SENT -> {
                    vars.put("운송장번호", String.join(", ", voided));
                    notifications.request(NotificationType.DLV_DISPATCH_VOIDED, Recipient.member(member),
                            NotificationType.DLV_DISPATCH_VOIDED.name() + ":" + shipmentId + ":" + tail, "DLV_SHIPMENT", shipmentId, vars);
                }
                case CANCELED -> {
                    if (remaining.isEmpty()) return;
                    vars.put("운송장번호", String.join(", ", remaining));
                    notifications.request(NotificationType.DLV_SHIPPED, Recipient.member(member),
                            NotificationType.DLV_SHIPPED.name() + ":" + shipmentId + ":AFTER_VOID:" + tail, "DLV_SHIPMENT", shipmentId, vars);
                }
                case NONE -> { }
            }
        });
    }

    private static Map<Long, List<OrderShipmentOrder>> byMember(Collection<OrderShipmentOrder> orders) {
        return orders.stream().filter(o -> o.memberId != null)
                .collect(Collectors.groupingBy(o -> o.memberId, TreeMap::new, Collectors.toList()));
    }

    /** 대표 주문번호 (가장 작은 주문 ID), 여럿이면 "외 n건" */
    static String orderText(List<OrderShipmentOrder> os) {
        List<OrderShipmentOrder> sorted = os.stream().sorted(java.util.Comparator.comparingLong(o -> o.orderId)).toList();
        return sorted.getFirst().orderNo + (sorted.size() > 1 ? " 외 " + (sorted.size() - 1) + "건" : "");
    }
}
