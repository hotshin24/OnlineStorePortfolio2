package com.shop.landedcost.service;

import com.shop.landedcost.domain.ReceiptCostRow;
import com.shop.landedcost.mapper.ReceiptCostMapper;
import com.shop.landedcost.mapper.ReceiptCostRowMapper;
import com.shop.warehouse.service.ReceiptOutcomeHandler.Line;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 입고 원가 (WC-407 A). 도착 1번의 줄마다 1행이고, 검수가 모두 끝나면 임시에서 확정으로 바뀐다. 부가세는 원가에 넣지 않는다.
 * 부대비 배분은 끝수 규칙(WC-434)의 답을 기다려 만들지 않았다. 그동안 부대비와 사급 자재는 0이다.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ReceiptCostService {

    private final ReceiptCostMapper mapper;
    private final ReceiptCostRowMapper rows;

    public ReceiptCostService(ReceiptCostMapper mapper, ReceiptCostRowMapper rows) {
        this.mapper = mapper;
        this.rows = rows;
    }

    /** 임시 원가. 대체 납품도 원래 단가로 만든다 (값은 다시 치르지 않아도 물건의 원가는 있다) */
    public void open(Line l) {
        ReceiptCostRow c = new ReceiptCostRow();
        c.inboundPlanId = l.inboundPlanId();
        c.receiptLineId = l.receiptLineId();
        c.purchaseOrderLineId = l.purchaseOrderLineId();
        c.costStatusCd = "PROVISIONAL";
        c.receiptQty = BigDecimal.valueOf(l.receivedQty());
        c.currencyCd = "KRW";
        c.goodsKrwAmt = l.unitPriceAmt().multiply(c.receiptQty).setScale(0, RoundingMode.HALF_UP);
        c.goodsForeignAmt = c.goodsKrwAmt;
        c.providedMaterialCostAmt = BigDecimal.ZERO;
        c.landedCostAmt = BigDecimal.ZERO;
        c.totalCostAmt = c.goodsKrwAmt;
        c.confirmedUnitCostAmt = unitCost(c.totalCostAmt, c.receiptQty);
        rows.insertReceiptCost(c);
    }

    /** 되돌려진 줄: 금액과 수량은 그대로 두고 확정으로 닫는다. 합계를 낼 때 되돌린 줄을 따라가 뺀다 (확정_다음한줄6표.md 4장) */
    public void close(long reversedReceiptLineId, LocalDateTime now) {
        Long id = mapper.findIdOfLine(reversedReceiptLineId);
        if (id == null) throw new IllegalStateException("입고 원가가 없는 줄을 되돌림: " + reversedReceiptLineId);
        set(rows.lockReceiptCosts(List.of(id)).getFirst(), true, now);
    }

    public void inspectionChanged(long rootReceiptId, Map<Long, Integer> remaining, LocalDateTime now) {
        for (Map.Entry<Long, Integer> e : remaining.entrySet()) {
            List<Long> ids = mapper.findLiveIds(rootReceiptId, e.getKey());
            if (!ids.isEmpty()) for (ReceiptCostRow c : rows.lockReceiptCosts(ids)) set(c, e.getValue() == 0, now);
        }
    }

    private void set(ReceiptCostRow c, boolean confirmed, LocalDateTime now) {
        if (confirmed == "CONFIRMED".equals(c.costStatusCd)) return;
        c.costStatusCd = confirmed ? "CONFIRMED" : "PROVISIONAL";
        c.confirmedAt = confirmed ? now : null;
        rows.updateReceiptCost(c);
    }

    /** DB의 CHECK와 같은 식: ROUND(합계 / 수량, 4) */
    static BigDecimal unitCost(BigDecimal total, BigDecimal qty) {
        return total.divide(qty, 4, RoundingMode.HALF_UP);
    }
}
