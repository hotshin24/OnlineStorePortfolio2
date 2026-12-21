package com.shop.delivery.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.domain.FoundItemRow;
import com.shop.delivery.domain.ShipmentWaybillRow;
import com.shop.delivery.domain.WaybillShortageLine;
import com.shop.delivery.mapper.DeliveryMapper;
import com.shop.inventory.service.StockShipmentService;
import com.shop.inventory.service.StockShipmentService.ReverseLine;
import com.shop.order.service.OrderShipmentSupport;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TreeSet;

/**
 * 창고에서 나중에 찾은 상품 (배송 DC-126 A, 재고 IC-286 A 변경, 구현 IM-896 A).
 * 창고 포장 누락으로 미수령을 확정한 줄에서 빠뜨렸던 상품을 창고가 찾으면, 한 트랜잭션에서 운송장 상품 출고 되돌림 수량을 늘리고
 * 재고 출고 원장을 되돌려 바로 팔 수 있는 정상 재고로 돌린다. 담은 수량, 요청 상품 출고 수량, 확정 미수령, 이미 만든 재발송은 그대로다.
 * 잠금: 주문 → 주문 상품 상세 → 출고 → 운송장 → 운송장 상품 → 현재고 (IM-132 A).
 */
@Service
public class FoundItemService {

    public record Result(long waybillId, long shipmentRequestItemId, int qty, int shipmentReversedQty, LocalDateTime reversedAt) {}

    private static final int NOTE_MAX = 167;

    private final DeliveryMapper mapper;
    private final OrderShipmentSupport orders;
    private final StockShipmentService stock;
    private final Clock clock;

    public FoundItemService(DeliveryMapper mapper, OrderShipmentSupport orders, StockShipmentService stock, Clock clock) {
        this.mapper = mapper;
        this.orders = orders;
        this.stock = stock;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result returnFound(long waybillId, long shipmentRequestItemId, int qty, String note, long seenRowVer) {
        if (ActorContext.current().type() != ActorType.ADMIN)
            throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "찾은 상품 되돌리기는 관리자만 할 수 있습니다.");
        String n = note == null ? "" : note.strip();
        if (n.isEmpty() || n.codePointCount(0, n.length()) > NOTE_MAX) throw invalid("찾은 내용은 1~" + NOTE_MAX + "자로 적어야 합니다.");
        if (qty < 1) throw invalid("수량은 1 이상입니다.");
        ShipmentWaybillRow w0 = mapper.findWaybill(waybillId);
        if (w0 == null) throw new BusinessException(ErrorCode.WAYBILL_NOT_FOUND, "운송장이 없습니다. " + waybillId);
        TreeSet<Long> orderIds = new TreeSet<>(mapper.findWaybillOrderLines(waybillId).stream().map(l -> l.orderId).toList());
        for (Long id : orderIds) orders.lockOrder(id);
        for (Long id : orderIds) orders.lockItems(id);
        mapper.lockShipment(w0.shipmentId);
        mapper.lockWaybill(waybillId);
        WaybillShortageLine l = mapper.lockWaybillShortageLines(waybillId).stream()
                .filter(x -> x.shipmentRequestItemId == shipmentRequestItemId).findFirst()
                .orElseThrow(() -> invalid("이 운송장에 없는 줄입니다: " + shipmentRequestItemId));
        if (l.rowVer != seenRowVer)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 읽어 주세요.");
        if (!"WAREHOUSE_OMISSION".equals(l.shortageCauseCd))
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT, "창고 포장 누락으로 미수령을 확정한 줄만 되돌립니다. 지금 원인 " + l.shortageCauseCd);
        if (l.shipmentReversedQty + qty > l.confirmedShortageQty)
            throw new BusinessException(ErrorCode.SHIPMENT_STATE_CONFLICT,
                    "되돌림 누계가 확정 미수령 " + l.confirmedShortageQty + "개를 넘습니다. 이미 되돌림 " + l.shipmentReversedQty);
        if (l.stockCommitmentId == null) throw new BusinessException(ErrorCode.COMMITMENT_MISMATCH, "이 줄의 재고 확보를 찾지 못했습니다.");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);

        stock.returnFound(w0.shipmentId, List.of(new ReverseLine(waybillId, l.shipmentRequestId, shipmentRequestItemId, qty,
                WarehouseWorkService.ledgerReason(l.shipmentRequestReasonCd), l.stockCommitmentId)), "창고에서 찾은 상품: " + n, now);
        FoundItemRow r = new FoundItemRow();
        r.waybillId = waybillId;
        r.shipmentRequestItemId = shipmentRequestItemId;
        r.qty = qty;
        r.now = now;
        r.expectRowVer = l.rowVer;
        if (mapper.addShipmentReversed(r) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다.");
        return new Result(waybillId, shipmentRequestItemId, qty, l.shipmentReversedQty + qty, now);
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.SHORTAGE_INPUT_INVALID, m);
    }
}
