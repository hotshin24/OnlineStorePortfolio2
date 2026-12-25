package com.shop.inventory.service;

import com.shop.common.persistence.IdRow;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.ProductionPlanRow;
import com.shop.inventory.domain.ReceiptLedgerRow;
import com.shop.inventory.mapper.ProductionInboundMapper;
import com.shop.inventory.mapper.StockMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 생산 입고의 재고 쪽 (4차 핵심 11표, 재고 IC-436 A·IC-444 A·IC-474 A·IC-531 A). 발주 확정이 예정을 만들고, 입고 완료가 검수 대기를 늘리고, 검수 완료가 정상과 불량으로 옮긴다.
 * <ul>
 *   <li>부르는 트랜잭션 안에서만 돈다. 발주와 입고 작업은 부르는 쪽이 먼저 잠그고, 여기서는 입고 예정(번호 순) → 현재고(번호 순) → 원장 순으로 잠근다.</li>
 *   <li>생산 입고 원장 키 PRODUCTION_INBOUND:{입고 작업}:{현재고}:{입고 예정}, 검수 원장 키 INBOUND_INSPECTION:{검수}:{현재고}:{입고 예정} (UK라 두 번 쓰이지 않는다).</li>
 *   <li>입고는 예정을 넘지 못하고(IC-444 A), 검수는 입고를 넘지 못한다. 회원 번호가 든 표에는 쓰지 않으므로 회원 잠금은 필요 없다.</li>
 * </ul>
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ProductionInboundService {

    /** 새 예정 1건: 발주 줄, SKU, 수량 */
    public record NewPlan(long purchaseOrderLineId, long skuId, int qty) {}

    /** 예정 1건에 들어온(또는 고쳐진) 수량 */
    public record Received(long inboundPlanId, int qty) {}

    public record Inspected(long inboundPlanId, int normalQty, int defectiveQty) {}

    private final ProductionInboundMapper mapper;
    private final StockMapper stocks;
    private final StockRowService rows;

    public ProductionInboundService(ProductionInboundMapper mapper, StockMapper stocks, StockRowService rows) {
        this.mapper = mapper;
        this.stocks = stocks;
        this.rows = rows;
    }

    // ---------------------------------------------------------------- 발주 확정과 변경

    public List<Long> createPlans(Collection<NewPlan> plans, long warehouseId, LocalDate plannedDt, long ownerAdminUserId, LocalDateTime now) {
        TreeMap<Long, NewPlan> byStock = new TreeMap<>();
        for (NewPlan p : plans) {
            Long stockId = rows.ensure(p.skuId(), warehouseId);
            if (stockId == null) throw new BusinessException(ErrorCode.PURCHASE_ORDER_STATE_CONFLICT, "납품 창고에 상품 " + p.skuId() + "의 재고 행을 만들 수 없습니다.");
            byStock.put(stockId, p);
        }
        stocks.lockStocks(byStock.keySet());
        List<Long> ids = new ArrayList<>();
        byStock.forEach((stockId, p) -> {
            ProductionPlanRow r = new ProductionPlanRow();
            r.stockId = stockId;
            r.skuId = p.skuId();
            r.inboundRoundSn = mapper.maxRoundNo(stockId) + 1;
            r.purchaseOrderLineId = p.purchaseOrderLineId();
            r.plannedDt = plannedDt;
            r.plannedQty = p.qty();
            r.ownerAdminUserId = ownerAdminUserId;
            r.ownerAssignedAt = now;
            mapper.insertPlan(r);
            ids.add(r.inboundPlanId);
        });
        return ids;
    }

    public List<ProductionPlanRow> lockPlansOfLines(Collection<Long> lineIds) {
        List<Long> ids = lineIds.isEmpty() ? List.of() : mapper.findPlanIdsOfLines(lineIds);
        return ids.isEmpty() ? List.of() : mapper.lockPlans(ids);
    }

    public List<ProductionPlanRow> lockPlans(Collection<Long> planIds) {
        return planIds.isEmpty() ? List.of() : mapper.lockPlans(new TreeSet<>(planIds));
    }

    /**
     * 예정 수량을 새 값으로 맞춘다. 0이면 받은 것이 없는 예정을 취소하고, 이미 받은 수량과 같으면 닫고, 그보다 크면 (닫혔던 예정도) 다시 연다.
     * 잔량 취소로 닫을 때의 종료 사유는 공급 부족이다 (IC-435 A)
     */
    public void changeQty(ProductionPlanRow p, int newQty, boolean remainderCanceled, LocalDateTime now) {
        if (newQty < p.receivedQty)
            throw new BusinessException(ErrorCode.PURCHASE_ORDER_STATE_CONFLICT, "이미 받은 " + p.receivedQty + "개보다 적게 줄일 수 없습니다.");
        if (newQty == 0) {   // 예정 수량은 1 이상이라 처음 값을 두고 취소한다
            p.inboundPlanStatusCd = "CANCELED";
            p.inboundPlanCloseReasonCd = "PLAN_REVOKED";
            settle(p, p.plannedQty, now);
        } else {
            p.plannedQty = newQty;
            closeOrOpen(p, remainderCanceled, now);
        }
        mapper.updatePlan(p);
    }

    /** 예정일 변경. 처음 예정일보다 늦으면 지연 사유가 있어야 한다 (IC-441 A) */
    public void changeDate(ProductionPlanRow p, LocalDate dt, String delayReasonCd, LocalDateTime now) {
        if (!p.open()) return;
        p.plannedDt = dt;
        p.lastPlannedDtChangedAt = now;
        p.delayReasonCd = dt.isAfter(p.initialPlannedDt) ? delayReasonCd : null;
        mapper.updatePlan(p);
    }

    // ---------------------------------------------------------------- 입고 완료와 정정

    /** 입고 예정마다 원장 1행. 돌려주는 값은 원장 행이다 */
    public List<ReceiptLedgerRow> receive(long receiptId, Collection<Received> lines, LocalDateTime arrivedAt, LocalDateTime now) {
        TreeMap<Long, Integer> qty = new TreeMap<>();
        for (Received l : lines) if (l.qty() > 0) qty.merge(l.inboundPlanId(), l.qty(), Integer::sum);
        List<ProductionPlanRow> plans = lockPlans(qty.keySet());
        if (plans.size() != qty.size()) throw new BusinessException(ErrorCode.RECEIPT_INPUT_INVALID, "생산 입고 예정이 아닙니다.");
        for (ProductionPlanRow p : plans) {
            int q = qty.get(p.inboundPlanId);
            if (!p.open()) throw new BusinessException(ErrorCode.RECEIPT_STATE_CONFLICT, "입고 예정 " + p.inboundPlanId + "이 이미 닫혔습니다.");
            if (p.receivedQty + q > p.plannedQty)
                throw new BusinessException(ErrorCode.RECEIPT_QTY_EXCEEDED, "예정 " + p.plannedQty + "개 가운데 " + p.receivedQty + "개를 이미 받아 " + q + "개를 받을 수 없습니다. 수량을 다시 저장해 주세요.");
        }
        stocks.lockStocks(new TreeSet<>(plans.stream().map(p -> p.stockId).toList()));
        List<ReceiptLedgerRow> out = new ArrayList<>();
        for (ProductionPlanRow p : plans) {
            int q = qty.get(p.inboundPlanId);
            ReceiptLedgerRow l = ledger(p, "PRODUCTION_INBOUND", "PRODUCTION_INBOUND:" + receiptId + ":" + p.stockId + ":" + p.inboundPlanId, now);
            l.receiptId = receiptId;
            l.inspectionPendingDeltaQty = q;
            mapper.insertLedger(l);
            stock(p.stockId, q, 0, 0, true, now);
            p.receivedQty += q;
            if (p.firstReceivedAt == null || arrivedAt.isBefore(p.firstReceivedAt)) p.firstReceivedAt = arrivedAt;
            if (p.lastReceivedAt == null || arrivedAt.isAfter(p.lastReceivedAt)) p.lastReceivedAt = arrivedAt;
            p.inspectionCompletedAt = null;
            closeOrOpen(p, false, now);
            mapper.updatePlan(p);
            out.add(l);
        }
        return out;
    }

    /** 받은 수량을 고친다 (WC-143 A, IC-474 A): 처음 원장을 되돌리고 맞는 수량을 다시 적는다. 검수한 수량보다 적게는 못 고친다. 0으로 고치면 다시 적은 행이 없어 null */
    public ReceiptLedgerRow correctReceived(ProductionPlanRow p, long originalReceiptId, long correctionReceiptId, int newQty, String reason, LocalDateTime now) {
        ReceiptLedgerRow live = mapper.findLiveLedger("PRODUCTION_INBOUND", p.inboundPlanId, originalReceiptId, null);
        if (live == null) throw new BusinessException(ErrorCode.RECEIPT_STATE_CONFLICT, "이미 정정한 입고입니다. 마지막 정정 작업에서 고쳐 주세요.");
        int d = newQty - live.inspectionPendingDeltaQty;
        int received = p.receivedQty + d;
        if (received > p.plannedQty) throw new BusinessException(ErrorCode.RECEIPT_QTY_EXCEEDED, "예정 " + p.plannedQty + "개보다 많이 받을 수 없습니다.");
        if (received < p.inspectedNormalQty + p.inspectedDefectiveQty)
            throw new BusinessException(ErrorCode.RECEIPT_STATE_CONFLICT, "이미 검수한 " + (p.inspectedNormalQty + p.inspectedDefectiveQty) + "개보다 적게 고칠 수 없습니다. 검수를 먼저 정정해 주세요.");
        stocks.lockStocks(List.of(p.stockId));
        ReceiptLedgerRow rev = reversal(p, live, reason, now);
        rev.receiptId = correctionReceiptId;
        mapper.insertLedger(rev);
        ReceiptLedgerRow rep = null;
        if (newQty > 0) {
            rep = ledger(p, live.stockLedgerReasonCd, "REPOST:" + live.stockLedgerId, now);
            rep.repostedFromStockLedgerId = live.stockLedgerId;
            rep.receiptId = correctionReceiptId;
            rep.inspectionPendingDeltaQty = newQty;
            rep.reasonNoteCn = reason;
            mapper.insertLedger(rep);
        }
        stock(p.stockId, d, 0, 0, false, now);
        p.receivedQty = received;
        if (received == 0) { p.firstReceivedAt = null; p.lastReceivedAt = null; }
        p.inspectionCompletedAt = inspected(p) ? now : null;
        closeOrOpen(p, false, now);
        mapper.updatePlan(p);
        return rep;
    }

    // ---------------------------------------------------------------- 검수 완료와 정정

    public void inspect(long inspectionId, Collection<Inspected> lines, LocalDateTime now) {
        TreeMap<Long, int[]> qty = new TreeMap<>();
        for (Inspected l : lines) {
            int[] q = qty.computeIfAbsent(l.inboundPlanId(), k -> new int[2]);
            q[0] += l.normalQty();
            q[1] += l.defectiveQty();
        }
        qty.values().removeIf(q -> q[0] + q[1] == 0);
        List<ProductionPlanRow> plans = lockPlans(qty.keySet());
        for (ProductionPlanRow p : plans) {
            int[] q = qty.get(p.inboundPlanId);
            if (p.inspectedNormalQty + p.inspectedDefectiveQty + q[0] + q[1] > p.receivedQty)
                throw new BusinessException(ErrorCode.RECEIPT_QTY_EXCEEDED, "받은 " + p.receivedQty + "개 가운데 " + (p.inspectedNormalQty + p.inspectedDefectiveQty) + "개를 이미 검수했습니다.");
        }
        stocks.lockStocks(new TreeSet<>(plans.stream().map(p -> p.stockId).toList()));
        for (ProductionPlanRow p : plans) {
            int[] q = qty.get(p.inboundPlanId);
            ReceiptLedgerRow l = ledger(p, "INBOUND_INSPECTION", "INBOUND_INSPECTION:" + inspectionId + ":" + p.stockId + ":" + p.inboundPlanId, now);
            l.receiptInspectionId = inspectionId;
            l.inspectionPendingDeltaQty = -(q[0] + q[1]);
            l.normalDeltaQty = q[0];
            l.defectiveDeltaQty = q[1];
            mapper.insertLedger(l);
            stock(p.stockId, -(q[0] + q[1]), q[0], q[1], false, now);
            addInspected(p, q[0], q[1], now);
        }
    }

    /** 검수 결과를 고친다. 이미 주문에 잡힌 정상 수량 아래로는 줄이지 못한다 */
    public void correctInspected(ProductionPlanRow p, long originalInspectionId, long correctionInspectionId, int normalQty, int defectiveQty, String reason, LocalDateTime now) {
        ReceiptLedgerRow live = mapper.findLiveLedger("INBOUND_INSPECTION", p.inboundPlanId, null, originalInspectionId);
        if (live == null) throw new BusinessException(ErrorCode.RECEIPT_STATE_CONFLICT, "이미 정정한 검수입니다. 마지막 정정 작업에서 고쳐 주세요.");
        int dN = normalQty - live.normalDeltaQty, dD = defectiveQty - live.defectiveDeltaQty;
        if (p.inspectedNormalQty + p.inspectedDefectiveQty + dN + dD > p.receivedQty)
            throw new BusinessException(ErrorCode.RECEIPT_QTY_EXCEEDED, "받은 " + p.receivedQty + "개보다 많이 검수할 수 없습니다.");
        stocks.lockStocks(List.of(p.stockId));
        ReceiptLedgerRow rev = reversal(p, live, reason, now);
        rev.receiptInspectionId = correctionInspectionId;
        mapper.insertLedger(rev);
        if (normalQty + defectiveQty > 0) {
            ReceiptLedgerRow rep = ledger(p, live.stockLedgerReasonCd, "REPOST:" + live.stockLedgerId, now);
            rep.repostedFromStockLedgerId = live.stockLedgerId;
            rep.receiptInspectionId = correctionInspectionId;
            rep.inspectionPendingDeltaQty = -(normalQty + defectiveQty);
            rep.normalDeltaQty = normalQty;
            rep.defectiveDeltaQty = defectiveQty;
            rep.reasonNoteCn = reason;
            mapper.insertLedger(rep);
        }
        stock(p.stockId, -(dN + dD), dN, dD, false, now);
        addInspected(p, dN, dD, now);
    }

    // ---------------------------------------------------------------- 업체 반품 반출

    /**
     * 창고가 불량을 협력사에 내보냄: 불량을 줄이고 원장 "업체 반품" 1행을 남긴다. 키가 하나뿐이라 같은 처분 작업을 두 번 반출하지 못한다.
     * 부르기 전에 업체 반품과 처분 작업을 잠근다. 불량이 모자라면 409 STOCK_NOT_ENOUGH
     *
     * @return 재고 원장 키 (VENDOR_RETURN:{처분 작업}:{현재고})
     */
    public String carryOutToSupplier(long disposalWorkId, long skuId, long warehouseId, int qty, LocalDateTime now) {
        if (qty < 1) throw new IllegalArgumentException("반출 수량은 1 이상");
        Long stockId = rows.ensure(skuId, warehouseId);
        if (stockId == null) throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "이 창고에 그 상품의 재고가 없습니다.");
        stocks.lockStocks(List.of(stockId));
        ReceiptLedgerRow l = new ReceiptLedgerRow();
        l.stockId = stockId;
        l.stockLedgerReasonCd = "VENDOR_RETURN";
        l.ledgerKeyVal = "VENDOR_RETURN:" + disposalWorkId + ":" + stockId;
        l.businessDt = now.toLocalDate();
        l.disposalWorkId = disposalWorkId;
        l.defectiveDeltaQty = -qty;
        mapper.insertLedger(l);
        stock(stockId, 0, 0, -qty, false, now);
        return l.ledgerKeyVal;
    }

    // ---------------------------------------------------------------- 도우미

    private void addInspected(ProductionPlanRow p, int normal, int defective, LocalDateTime now) {
        p.inspectedNormalQty += normal;
        p.inspectedDefectiveQty += defective;
        p.inspectionCompletedAt = inspected(p) ? now : null;
        mapper.updatePlan(p);
    }

    private static boolean inspected(ProductionPlanRow p) {
        return p.receivedQty >= 1 && p.receivedQty == p.inspectedNormalQty + p.inspectedDefectiveQty;
    }

    private static void closeOrOpen(ProductionPlanRow p, boolean remainderCanceled, LocalDateTime now) {
        if (p.receivedQty == p.plannedQty) {
            if (p.open()) {
                p.inboundPlanStatusCd = "COMPLETED";
                p.inboundPlanCloseReasonCd = remainderCanceled ? "SUPPLY_SHORTAGE" : "FULL_RECEIPT";
                settle(p, 0, now);
            }
            return;
        }
        p.inboundPlanStatusCd = p.receivedQty == 0 ? "PLANNED" : "PARTIALLY_RECEIVED";
        p.inboundPlanCloseReasonCd = null;
        p.closedAt = null;
        p.unreceivedCanceledQty = null;
        p.rolledOverQty = null;
        p.transferLostQty = null;
        p.qtySettledAt = null;
    }

    private static void settle(ProductionPlanRow p, int canceled, LocalDateTime now) {
        p.closedAt = now;
        p.unreceivedCanceledQty = canceled;
        p.rolledOverQty = 0;
        p.transferLostQty = 0;
        p.qtySettledAt = now;
    }

    private void stock(long stockId, int pending, int normal, int defective, boolean received, LocalDateTime now) {
        if (pending == 0 && normal == 0 && defective == 0) return;
        if (mapper.updateStock(stockId, pending, normal, defective, received, now, new IdRow(stockId)) == 0)
            throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "이미 주문에 잡혔거나 다른 처리에 쓰인 수량이라 줄일 수 없습니다.");
    }

    private static ReceiptLedgerRow ledger(ProductionPlanRow p, String reasonCd, String key, LocalDateTime now) {
        ReceiptLedgerRow l = new ReceiptLedgerRow();
        l.stockId = p.stockId;
        l.stockLedgerReasonCd = reasonCd;
        l.ledgerKeyVal = key;
        l.businessDt = now.toLocalDate();
        l.inboundPlanId = p.inboundPlanId;
        return l;
    }

    private static ReceiptLedgerRow reversal(ProductionPlanRow p, ReceiptLedgerRow live, String reason, LocalDateTime now) {
        ReceiptLedgerRow r = ledger(p, live.stockLedgerReasonCd, "REVERSAL:" + live.stockLedgerId, now);
        r.reversedStockLedgerId = live.stockLedgerId;
        r.normalDeltaQty = -live.normalDeltaQty;
        r.inspectionPendingDeltaQty = -live.inspectionPendingDeltaQty;
        r.defectiveDeltaQty = -live.defectiveDeltaQty;
        r.reasonNoteCn = reason;
        return r;
    }
}
