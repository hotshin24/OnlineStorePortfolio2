package com.shop.payable.service;

import com.shop.landedcost.service.ReceiptCostService;
import com.shop.warehouse.service.ReceiptOutcomeHandler;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 입고와 검수의 결과를 매입 원장과 입고 원가에 옮긴다. 입고와 같은 트랜잭션이라 여기서 실패하면 입고도 되돌려진다 */
@Component
public class PurchaseOutcomeHandler implements ReceiptOutcomeHandler {

    private final PurchaseLedgerService ledger;
    private final ReceiptCostService costs;

    public PurchaseOutcomeHandler(PurchaseLedgerService ledger, ReceiptCostService costs) {
        this.ledger = ledger;
        this.costs = costs;
    }

    @Override
    public void received(List<Line> lines, LocalDateTime arrivedAt, LocalDateTime now) {
        for (Line l : lines) take(l, arrivedAt, null);
    }

    @Override
    public void corrected(long reversedReceiptLineId, Line line, String reason, LocalDateTime arrivedAt, LocalDateTime now) {
        ledger.reverseReceiptLine(reversedReceiptLineId, now);
        costs.close(reversedReceiptLineId, now);
        if (line != null) take(line, arrivedAt, reversedReceiptLineId);
    }

    @Override
    public void inspectionChanged(long rootReceiptId, Map<Long, Integer> remaining, LocalDateTime now) {
        costs.inspectionChanged(rootReceiptId, remaining, now);
    }

    /** 대체 납품은 값을 이미 치른 물건이라 매입을 만들지 않는다 (2026-12-25 사용자 답) */
    private void take(Line l, LocalDateTime arrivedAt, Long replacedLineId) {
        if (!l.replacement()) ledger.confirm(l, arrivedAt);
        costs.open(l, arrivedAt, replacedLineId);
    }
}
