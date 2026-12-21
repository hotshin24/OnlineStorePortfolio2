package com.shop.delivery.service;

import com.shop.delivery.domain.DeliveredLine;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.order.service.OrderShipmentSupport.DeliveryJudgment;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 주문 상품 배송 완료 판정 (DC-68 A, DC-72 A, IM-105 A). 그 주문 상품을 가리키는 요청 상품(주문, 재발송)의 배송 완료 운송장 상품을 더한다.
 * <ul>
 *   <li>실제 인도 수량 = 담은 수량 − 확정 미수령 수량. 재발송 근거가 훼손 대체인 줄은 빼고 따로 센다 (DC-106 A).</li>
 *   <li>판정 근거 운송장 = 배송 완료 일시(같으면 운송장 ID) 순으로 더해 필요 수량에 처음 닿은 운송장, 그 배송 완료 일시가 주문 상품의 배송 완료 일시.
 *       결품으로 다시 판정할 때도 같아 "판정에 든 마지막 운송장"이 된다 (DC-160 A, OC-256 A).</li>
 *   <li>판정 수량 4개(인도, 기여 운송장 수, 차감 미수령, 재발송 인도, 제외 훼손 대체)는 판정 때 배송 완료인 줄 전부로 센다.</li>
 * </ul>
 * 호출자가 주문 행·주문 상품 상세를 잠근 트랜잭션 안에서 부른다.
 */
@Component
class DeliveryJudge {

    private final DeliveryMapper mapper;

    DeliveryJudge(DeliveryMapper mapper) {
        this.mapper = mapper;
    }

    /** 필요 수량에 닿으면 판정 값, 못 닿으면 빈 값 */
    Optional<DeliveryJudgment> judge(long orderItemId, int requiredQty, String triggerCd) {
        if (requiredQty < 1) return Optional.empty();
        List<DeliveredLine> lines = mapper.findDeliveredLines(orderItemId);
        int delivered = 0, shortage = 0, reship = 0, damageExcluded = 0, running = 0;
        Set<Long> contributing = new HashSet<>();
        DeliveredLine basis = null;
        for (DeliveredLine l : lines) {
            if ("DAMAGE_REPLACEMENT".equals(l.reshipmentBasisCd)) {
                damageExcluded += l.netDeliveredQty;
                continue;
            }
            delivered += l.netDeliveredQty;
            shortage += l.confirmedShortageQty;
            if (l.reshipmentBasisCd != null) reship += l.netDeliveredQty;
            if (l.netDeliveredQty >= 1) contributing.add(l.shipmentWaybillId);
            running += l.netDeliveredQty;
            if (basis == null && running >= requiredQty) basis = l;
        }
        if (basis == null) return Optional.empty();
        return Optional.of(new DeliveryJudgment(triggerCd, basis.shipmentWaybillId, basis.shipmentId, basis.deliveredAt,
                delivered, contributing.size(), shortage, reship, damageExcluded));
    }
}
