package com.shop.payable.service;

import com.shop.importing.service.CargoOutcomeHandler;
import com.shop.landedcost.service.ReceiptCostService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** 선적에서 일어난 일을 매입 원장과 입고 원가에 옮긴다 (4차 해외 조달). 선적과 같은 트랜잭션이라 여기서 거절하면 선적도 남지 않는다 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class ShipmentPurchaseHandler implements CargoOutcomeHandler {

    private final PurchaseLedgerService ledger;
    private final ReceiptCostService costs;

    public ShipmentPurchaseHandler(PurchaseLedgerService ledger, ReceiptCostService costs) {
        this.ledger = ledger;
        this.costs = costs;
    }

    @Override
    public void departed(List<Line> lines, LocalDateTime departedAt, LocalDateTime now) {
        for (Line l : lines) if (atDeparture(l)) ledger.confirmShipped(l, departedAt);
    }

    /** 출항일이 바뀌면 환율도 바뀌므로 아직 확정하지 않은 입고 원가를 새 환율로 다시 센다 */
    @Override
    public void corrected(List<Line> lines, LocalDateTime departedAt, String reason, LocalDateTime now) {
        for (Line l : lines) {
            if (atDeparture(l)) ledger.correctShipped(l, departedAt, now);
            costs.shipmentCorrected(l.cargoShipmentItemId(), departedAt.toLocalDate());
        }
    }

    /** 통관이 끝나면 관세를 알게 된다. 검수가 먼저 끝나 기다리던 원가가 있으면 확정한다 */
    @Override
    public void cleared(long cargoShipmentId, LocalDateTime now) { costs.costsArrived(cargoShipmentId, null, now); }

    @Override
    public void chargesChanged(Long cargoShipmentId, Long purchaseOrderId, LocalDateTime now) {
        costs.requireChargesUnused(cargoShipmentId, purchaseOrderId);
        costs.costsArrived(cargoShipmentId, purchaseOrderId, now);
    }

    /** 대체 납품은 값을 이미 치른 물건이고, DDP는 입고 때 확정한다 */
    private static boolean atDeparture(Line l) { return !l.replacement() && Set.of("FOB", "CIF").contains(l.incotermsCd()); }
}
