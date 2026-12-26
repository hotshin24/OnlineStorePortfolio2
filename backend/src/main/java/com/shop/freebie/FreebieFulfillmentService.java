package com.shop.freebie;

import com.shop.common.persistence.Audited;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class FreebieFulfillmentService {
    private final FreebieFulfillmentMapper mapper;
    private final FreebieStockMapper stocks;
    private final FreebieStockService ledger;
    public FreebieFulfillmentService(FreebieFulfillmentMapper mapper, FreebieStockMapper stocks, FreebieStockService ledger) {
        this.mapper = mapper; this.stocks = stocks; this.ledger = ledger;
    }
    /** 주문 잠금을 가진 호출자가 판매 상품 현재고를 모두 처리한 뒤 부른다. */
    public void release(long orderId, LocalDateTime now) { release(orderId, now, false); }
    private void release(long orderId, LocalDateTime now, boolean allEnded) {
        var gift = mapper.findGift(orderId);
        if (gift == null || !"RESERVED".equals(gift.freebieReservationStatusCd)) return;
        if (allEnded ? mapper.giftPacked(orderId) : mapper.giftWorkStarted(orderId)) throw FreebieItemService.invalid("사은품 창고 작업을 먼저 취소한 뒤 주문의 취소·반품을 확인하세요.");
        mapper.cancelGiftLines(orderId, now, new Audited() {});
        mapper.canceledGiftHistory(orderId, now, new Audited() {});
        mapper.cancelGiftRequests(orderId, now, new Audited() {});
        var stock = stocks.lockStock(gift.freebieStockId);
        if (mapper.changeStatus(orderId, "RELEASED", now, new Audited() {}) != 1) return;
        stock.normalDelta = 0; stock.defectiveDelta = 0; stock.reservedDelta = -gift.freebieQty;
        if (stocks.addQty(stock) != 1) throw FreebieItemService.invalid("사은품 예약 해제 수량이 장부와 맞지 않습니다.");
    }
    public void releaseIfAllEnded(long orderId, LocalDateTime now) { if (mapper.allEnded(orderId)) release(orderId, now, true); }
    public void attach(long orderId, long requestId) { mapper.insertGiftLine(orderId, requestId, new Audited() {}); }
    public void ship(long orderId, long warehouseId, long shipmentId, long waybillId, int qty, LocalDateTime now) {
        var gift = mapper.findGift(orderId);
        if (gift == null || "RELEASED".equals(gift.freebieReservationStatusCd)) throw FreebieItemService.invalid("지급할 사은품 예약이 없습니다.");
        if ("SHIPPED".equals(gift.freebieReservationStatusCd)) return;
        if (qty != gift.freebieQty || warehouseId != gift.warehouseId) throw FreebieItemService.invalid("사은품은 예약 창고에서 전량 함께 출고해야 합니다.");
        ledger.requireOpen(now.toLocalDate(), "ORDER_SHIPMENT");
        var stock = stocks.lockStock(gift.freebieStockId);
        if (stock.normalQty < qty || stock.reservedQty < qty) throw FreebieItemService.invalid("사은품 정상·예약 재고가 모자랍니다.");
        if (mapper.changeStatus(orderId, "SHIPPED", now, new Audited() {}) != 1) return;
        var row = new FreebieStockMapper.Ledger(); row.freebieStockId = gift.freebieStockId; row.freebieLedgerReasonCd = "ORDER_SHIPMENT";
        row.ledgerKeyVal = "FREEBIE:SHIP:" + orderId + ":" + shipmentId; row.businessDt = now.toLocalDate(); row.normalDeltaQty = -qty; row.shipmentId = shipmentId;
        stock.lastOutboundAt = now; ledger.post(stock, row, -qty);
    }
    public boolean manualPackRequired(long waybillId) { return mapper.manualPackRequired(waybillId); }
    public long stockId(long orderId) { return mapper.findGift(orderId).freebieStockId; }
    public void markMissingAtProductDispatch(long orderId, LocalDateTime now) { mapper.markUnpackedShort(orderId, now, new Audited() {}); }
    public void reverse(long orderId, long shipmentId, int qty, LocalDateTime now) {
        var gift = mapper.findGift(orderId);
        if (gift == null || !"SHIPPED".equals(gift.freebieReservationStatusCd)) return;
        if (qty != gift.freebieQty) throw FreebieItemService.invalid("사은품 출고 무효는 전량을 함께 처리하세요.");
        Long original = mapper.originalLedger(gift.freebieStockId, shipmentId);
        if (original == null) throw FreebieItemService.invalid("사은품 출고 원장을 찾을 수 없습니다.");
        ledger.requireOpen(now.toLocalDate(), "ORDER_SHIPMENT");
        var stock = stocks.lockStock(gift.freebieStockId);
        if (mapper.undoStatus(orderId, now, new Audited() {}) != 1) return;
        var row = new FreebieStockMapper.Ledger(); row.freebieStockId = gift.freebieStockId; row.freebieLedgerReasonCd = "ORDER_SHIPMENT";
        row.ledgerKeyVal = "FREEBIE:VOID:" + orderId + ":" + shipmentId; row.businessDt = now.toLocalDate(); row.normalDeltaQty = qty;
        row.shipmentId = shipmentId; row.reversedFreebieLedgerId = original; stock.lastInboundAt = now; ledger.post(stock, row, qty);
    }

    /** 본품 첫 출고 뒤 미포장 사은품은 결품 표시하고 예약을 유지한 채 한 건의 후속 요청으로 옮긴다. */
    public void ensureFollowUp(long orderId, LocalDateTime now) {
        var gift = mapper.findGift(orderId);
        if (gift == null || !"RESERVED".equals(gift.freebieReservationStatusCd) || !mapper.firstProductShipped(orderId)) return;
        mapper.markUnpackedShort(orderId, now, new Audited() {});
        if (mapper.findOpenGiftRequest(orderId) != null) return;
        String key = "FREEBIE:" + orderId + ":1";
        int created = mapper.insertFollowUp(orderId, key, now, new Audited() {});
        Long id = mapper.followUpId(key);
        if (id != null) { attach(orderId, id); if (created == 1) mapper.followUpHistory(id, now, new Audited() {}); }
    }
}
