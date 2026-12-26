package com.shop.landedcost.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.importing.service.ExchangeRateService;
import com.shop.landedcost.domain.ReceiptCostRow;
import com.shop.landedcost.mapper.LandedCostMapper;
import com.shop.landedcost.mapper.ReceiptCostMapper;
import com.shop.landedcost.mapper.ReceiptCostRowMapper;
import com.shop.warehouse.mapper.ReceiptMapper;
import com.shop.warehouse.service.ReceiptOutcomeHandler.Line;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 입고 원가 (WC-407 A). 도착 1번의 줄마다 1행이고, 검수가 모두 끝나고 꼭 와야 할 비용이 다 오면 임시에서 확정으로 바뀐다. 둘 가운데 늦은 쪽의 트랜잭션이 확정한다. 부가세는 원가에 넣지 않는다.
 * 배로 온 물건은 운임이나 관세가 오지 않은 채 0원으로 확정되지 않는다 (WC-454, LandedCostMapper.findMissing).
 * 부대비는 확정할 때 도착한 만큼 나눠 넣는다({@link LandedCostAllocator}). 사급 자재는 임가공을 열기 전이라 0이다.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ReceiptCostService {

    private final ReceiptCostMapper mapper;
    private final ReceiptCostRowMapper rows;
    private final ExchangeRateService rates;
    private final LandedCostAllocator allocator;
    private final LandedCostMapper landed;
    private final ReceiptMapper receipts;

    public ReceiptCostService(ReceiptCostMapper mapper, ReceiptCostRowMapper rows, ExchangeRateService rates, LandedCostAllocator allocator, LandedCostMapper landed, ReceiptMapper receipts) {
        this.landed = landed;
        this.receipts = receipts;
        this.allocator = allocator;
        this.rates = rates;
        this.mapper = mapper;
        this.rows = rows;
    }

    /** 임시 원가. 대체 납품도 원래 단가로 만든다 (값은 다시 치르지 않아도 물건의 원가는 있다). 환율 기준일은 FOB·CIF면 출항일, 아니면 도착일 (WC-236 A).
     * 매입 원장이 배마다 제 환율로 적히므로 입고 줄 하나가 두 배에 걸치면 받지 않는다. replacedLineId: 정정이면 되돌린 줄 (같은 배로 본다) */
    public void open(Line l, LocalDateTime arrivedAt, Long replacedLineId) {
        ReceiptCostRow c = new ReceiptCostRow();
        c.inboundPlanId = l.inboundPlanId();
        c.receiptLineId = l.receiptLineId();
        c.purchaseOrderLineId = l.purchaseOrderLineId();
        c.costStatusCd = "PROVISIONAL";
        c.receiptQty = BigDecimal.valueOf(l.receivedQty());
        c.currencyCd = l.currencyCd();
        c.goodsForeignAmt = ExchangeRateService.amount(l.currencyCd(), l.unitPriceAmt(), c.receiptQty);
        c.providedMaterialCostAmt = BigDecimal.ZERO;
        c.landedCostAmt = BigDecimal.ZERO;
        LocalDate base = arrivedAt.toLocalDate();
        if (Set.of("FOB", "CIF").contains(l.incotermsCd())) {
            Map<String, Object> s = mapper.findShipmentOf(l.inboundPlanId(), l.receivedQty(), replacedLineId);
            if (s == null) throw new BusinessException(ErrorCode.RECEIPT_STATE_CONFLICT, "두 배에 나눠 실은 물건을 한 번에 받을 수 없습니다. 배마다 입고를 따로 등록해 주세요.");
            c.cargoShipmentItemId = ((Number) s.get("CARGO_SHIPMENT_ITEM_ID")).longValue();
            base = ((LocalDateTime) s.get("DEPARTED_AT")).toLocalDate();
        }
        price(c, base);
        rows.insertReceiptCost(c);
    }

    /** 출항일을 고친 선적의 원가 가운데 아직 확정하지 않은 것을 새 환율로 다시 센다. 확정한 원가는 고치지 않는다 (WC-407 A) */
    public void shipmentCorrected(long shipmentItemId, LocalDate departedDt) {
        List<Long> ids = mapper.findProvisionalIdsOfShipmentItem(shipmentItemId);
        if (!ids.isEmpty()) for (ReceiptCostRow c : rows.lockReceiptCosts(ids)) if ("PROVISIONAL".equals(c.costStatusCd)) {
            price(c, departedDt);
            rows.updateReceiptCost(c);
        }
    }

    private void price(ReceiptCostRow c, LocalDate base) {
        boolean krw = "KRW".equals(c.currencyCd);
        c.goodsExchangeRateVal = krw ? null : rates.base(c.currencyCd, base).perUnit();
        c.goodsRateBaseDt = krw ? null : base;
        c.goodsKrwAmt = krw ? c.goodsForeignAmt : ExchangeRateService.krw(c.goodsForeignAmt, c.goodsExchangeRateVal);
        c.totalCostAmt = c.goodsKrwAmt.add(c.providedMaterialCostAmt).add(c.landedCostAmt);
        c.confirmedUnitCostAmt = unitCost(c.totalCostAmt, c.receiptQty);
    }

    /** 청구를 취소한 뒤 부른다: 원가에 이미 넣은 청구면 거절해 취소도 되돌린다 */
    public void requireChargesUnused(Long shipmentId, Long orderId) { allocator.requireUnused(shipmentId, orderId); }

    /** 되돌려진 줄: 금액과 수량은 그대로 두고 확정으로 닫는다. 합계를 낼 때 되돌린 줄을 따라가 뺀다 (확정_다음한줄6표.md 4장) */
    public void close(long reversedReceiptLineId, LocalDateTime now) {
        Long id = mapper.findIdOfLine(reversedReceiptLineId);
        if (id == null) throw new IllegalStateException("입고 원가가 없는 줄을 되돌림: " + reversedReceiptLineId);
        ReceiptCostRow c = rows.lockReceiptCosts(List.of(id)).getFirst();
        if ("PROVISIONAL".equals(c.costStatusCd)) {   // 되돌린 줄에는 새로 나누지 않는다
            c.costStatusCd = "CONFIRMED";
            c.confirmedAt = now;
            rows.updateReceiptCost(c);
        }
        allocator.refresh(c, now);   // 이 줄에 넣었던 몫이 빠져 청구가 다시 모자라진다
    }

    public void inspectionChanged(long rootReceiptId, Map<Long, Integer> remaining, LocalDateTime now) {
        for (Map.Entry<Long, Integer> e : remaining.entrySet()) {
            List<Long> ids = mapper.findLiveIds(rootReceiptId, e.getKey());
            if (!ids.isEmpty()) for (ReceiptCostRow c : rows.lockReceiptCosts(ids)) set(c, e.getValue() == 0 && ("CONFIRMED".equals(c.costStatusCd) || complete(c)), now);
        }
    }

    /** 통관을 끝내거나 청구를 받은 뒤: 검수가 이미 끝났고 이제 다 모인 원가를 확정한다. 검수와 겹치면 원가 행에서 줄을 서고, 뒤에 온 쪽이 확정한다 */
    public void costsArrived(Long shipmentId, Long orderId, LocalDateTime now) {
        List<Map<String, Object>> found = landed.findProvisional(shipmentId, orderId);
        if (found.isEmpty()) return;
        Map<Long, ReceiptCostRow> locked = new java.util.HashMap<>();
        for (ReceiptCostRow c : rows.lockReceiptCosts(found.stream().map(m -> num(m, "RECEIPT_COST_ID")).toList())) locked.put(c.receiptCostId, c);
        for (Map<String, Object> m : found) {
            ReceiptCostRow c = locked.get(num(m, "RECEIPT_COST_ID"));
            if ("PROVISIONAL".equals(c.costStatusCd) && inspected(num(m, "ROOT_ID"), c.inboundPlanId) && complete(c)) set(c, true, now);
        }
    }

    private boolean complete(ReceiptCostRow c) { return c.cargoShipmentItemId == null || landed.findMissing(c.cargoShipmentItemId).isEmpty(); }

    private boolean inspected(long rootReceiptId, long planId) {
        return receipts.findProgress(rootReceiptId).stream().anyMatch(p -> num(p, "INBOUND_PLAN_ID") == planId && num(p, "RECEIVED_QTY") == num(p, "NORMAL_QTY") + num(p, "DEFECTIVE_QTY"));
    }

    private static long num(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    private void set(ReceiptCostRow c, boolean confirmed, LocalDateTime now) {
        if (confirmed == "CONFIRMED".equals(c.costStatusCd)) return;
        c.costStatusCd = confirmed ? "CONFIRMED" : "PROVISIONAL";
        c.confirmedAt = confirmed ? now : null;
        if (confirmed) {
            allocator.fill(c);
            c.totalCostAmt = c.goodsKrwAmt.add(c.providedMaterialCostAmt).add(c.landedCostAmt);
            c.confirmedUnitCostAmt = unitCost(c.totalCostAmt, c.receiptQty);
        }
        rows.updateReceiptCost(c);
        if (confirmed) allocator.refresh(c, now);
    }

    /** DB의 CHECK와 같은 식: ROUND(합계 / 수량, 4) */
    static BigDecimal unitCost(BigDecimal total, BigDecimal qty) {
        return total.divide(qty, 4, RoundingMode.HALF_UP);
    }
}
