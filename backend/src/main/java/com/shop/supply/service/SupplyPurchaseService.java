package com.shop.supply.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.supply.domain.SupplyLedgerRow;
import com.shop.supply.domain.SupplyPurchaseRow;
import com.shop.supply.domain.SupplyStockRow;
import com.shop.supply.mapper.SupplyMapper;
import com.shop.warehouse.domain.ReceiptRow;
import com.shop.warehouse.mapper.ReceiptMapper;
import com.shop.warehouse.mapper.ReceiptRowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 운영자재 구매 입고 (재고 IC-49 C, IC-498 A). 급한 구매도 예정을 먼저 만들고, 검수 없이 받은 만큼 바로 쓸 수 있는 재고가 된다.
 * 받을 때마다 입고 1건(종류 SUPPLY_PURCHASE, 완료), 입고 줄 1행, 원장 1행, 예정의 받은 수량, 현재고가 한 트랜잭션이다.
 * 예정보다 많이 왔으면 예정 수량을 먼저 늘린다 (IC-444 A). 구매 금액과 대금은 여기서 다루지 않는다.
 * 선반 재고를 켠 창고는 받은 것을 선반에도 놓아야 하므로 그 기능이 생길 때까지 막는다 (이동·폐기와 같다).
 */
@Service
public class SupplyPurchaseService {

    static final Set<String> DELAYS = Set.of("PRODUCTION_DELAY", "CARGO_SHIPMENT_DELAY", "QUALITY_ISSUE", "OTHER");

    public record Plan(int qty, LocalDate plannedDt) {}

    public record Change(long rowVer, int plannedQty, LocalDate plannedDt, String delayReasonCd) {}

    /** seenReceivedQty는 화면에서 본 "지금까지 받은 수량". 다르면 거절하므로 같은 요청이 두 번 와도 한 번만 늘어난다 */
    public record Receipt(int seenReceivedQty, int qty, LocalDateTime arrivedAt, String incomingWaybillNo) {}

    private final SupplyMapper mapper;
    private final SupplyStockService stocks;
    private final ReceiptMapper receipts;
    private final ReceiptRowMapper receiptRows;
    private final NamedLock names;
    private final StatusHistory statusHistory;
    private final Clock clock;

    public SupplyPurchaseService(SupplyMapper mapper, SupplyStockService stocks, ReceiptMapper receipts, ReceiptRowMapper receiptRows, NamedLock names, StatusHistory statusHistory, Clock clock) {
        this.mapper = mapper;
        this.stocks = stocks;
        this.receipts = receipts;
        this.receiptRows = receiptRows;
        this.names = names;
        this.statusHistory = statusHistory;
        this.clock = clock;
    }

    @Transactional
    public Map<String, Object> plan(long supplyStockId, Plan f) {
        admin();
        qty(f.qty());
        LocalDateTime now = now();
        if (f.plannedDt() == null || f.plannedDt().isBefore(now.toLocalDate())) throw invalid("입고 예정일은 오늘부터 고릅니다.");
        SupplyStockRow s = lockStock(supplyStockId);
        if (!mapper.itemInUse(s.supplyItemId)) throw conflict("사용 중지한 품목은 새로 사지 않습니다.");
        if (mapper.sameOpenPurchase(supplyStockId, f.qty(), f.plannedDt())) throw conflict("같은 날짜와 수량의 예정이 이미 있습니다. 더 사는 것이면 그 예정의 수량을 늘려 주세요.");
        SupplyPurchaseRow p = new SupplyPurchaseRow();
        p.supplyStockId = supplyStockId;
        p.inboundRoundSn = mapper.maxPurchaseRound(supplyStockId) + 1;
        p.plannedDt = f.plannedDt();
        p.plannedQty = f.qty();
        mapper.insertPurchase(p);
        statusHistory.record("INV_INBOUND_PLAN", p.inboundPlanId, "INBOUND_PLAN_STATUS_CD", null, "PLANNED", null, now);
        return detail(p.inboundPlanId);
    }

    /** 예정 수량과 날짜를 바꾼다. 이미 받은 수량보다 적게는 못 바꾼다. 처음 예정일보다 늦추면 까닭을 고른다 */
    @Transactional
    public Map<String, Object> change(long planId, Change f) {
        admin();
        qty(f.plannedQty());
        SupplyPurchaseRow p = lock(planId);
        if (p.rowVer != f.rowVer()) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "그 사이 예정이 바뀌었습니다. 다시 불러 주세요.");
        if (f.plannedQty() <= p.receivedQty) throw invalid("이미 " + p.receivedQty + "개를 받았습니다. 더 받지 않으려면 예정을 닫으세요.");
        if (f.plannedDt() == null) throw invalid("입고 예정일을 적어 주세요.");
        boolean late = f.plannedDt().isAfter(p.initialPlannedDt);
        if (late && (f.delayReasonCd() == null || !DELAYS.contains(f.delayReasonCd()))) throw invalid("처음 예정일보다 늦어진 까닭을 골라 주세요.");
        if (!f.plannedDt().equals(p.plannedDt)) p.lastPlannedDtChangedAt = now();
        p.plannedDt = f.plannedDt();
        p.plannedQty = f.plannedQty();
        p.delayReasonCd = late ? f.delayReasonCd() : null;
        mapper.updatePurchase(p);
        return detail(planId);
    }

    @Transactional
    public Map<String, Object> receive(long planId, Receipt f) {
        admin();
        qty(f.qty());
        String waybill = f.incomingWaybillNo() == null || f.incomingWaybillNo().isBlank() ? null : f.incomingWaybillNo().strip();
        if (waybill != null && waybill.length() > 30) throw invalid("송장번호는 30자까지입니다.");
        String prefix = "RC" + now().format(DateTimeFormatter.ofPattern("yyMMdd")) + "-";
        names.lock(List.of("RECEIPT_NO:" + prefix));   // 생산 입고와 같은 번호를 쓴다
        SupplyPurchaseRow p = lock(planId);
        LocalDateTime now = now();   // 잠근 뒤에 읽는다: 기다리는 동안 다른 입고가 먼저 들어왔을 수 있다
        LocalDateTime at = f.arrivedAt() == null ? now : f.arrivedAt();
        SupplyStockRow s = mapper.lockStock(p.supplyStockId);
        if (mapper.usesShelf(p.supplyStockId, p.supplyStockId)) throw conflict("선반 재고를 쓰는 창고의 운영자재 입고는 아직 할 수 없습니다.");
        if (p.receivedQty != f.seenReceivedQty())
            throw new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "그 사이 받은 수량이 " + p.receivedQty + "로 바뀌었습니다. 다시 보고 넣어 주세요.", Map.of("receivedQty", p.receivedQty));
        if (at.isAfter(now) || at.toLocalDate().isBefore(now.toLocalDate().minusDays(31))) throw invalid("도착 일시는 지난 31일부터 지금까지여야 합니다.");
        if (p.receivedQty + f.qty() > p.plannedQty) throw conflict("예정 " + p.plannedQty + "개보다 많습니다. 더 왔으면 예정 수량을 먼저 늘려 주세요.");

        ReceiptRow r = new ReceiptRow();
        r.receiptNo = number(prefix, receipts.maxReceiptNo(prefix));
        r.warehouseId = s.warehouseId;
        r.receiptTypeCd = "SUPPLY_PURCHASE";
        r.workStatusCd = "COMPLETED";
        r.workPriorityCd = "NORMAL";
        r.incomingWaybillNo = waybill;
        r.expectedArrivalDt = p.plannedDt;
        r.arrivedAt = at;
        r.startedAt = r.completedAt = now;
        receiptRows.insertReceipt(r);
        mapper.insertReceiptLine(new SupplyMapper.SupplyReceiptLine(r.receiptId, s.supplyItemId, planId, p.plannedQty - p.receivedQty, f.qty()));
        statusHistory.record("SCM_RECEIPT", r.receiptId, "WORK_STATUS_CD", null, "COMPLETED", "운영자재 구매 입고", now);

        SupplyLedgerRow l = SupplyStockService.ledger(p.supplyStockId, "PURCHASE_INBOUND", "PURCHASE_INBOUND:" + r.receiptId + ":" + p.supplyStockId + ":" + planId, now.toLocalDate(), f.qty());
        l.receiptId = r.receiptId;
        l.inboundPlanId = planId;
        stocks.post(s, l, null, null);

        p.receivedQty += f.qty();
        if (p.firstReceivedAt == null || at.isBefore(p.firstReceivedAt)) p.firstReceivedAt = at;   // 먼저 온 것을 나중에 적을 수도 있다
        if (p.lastReceivedAt == null || at.isAfter(p.lastReceivedAt)) p.lastReceivedAt = at;
        String before = p.inboundPlanStatusCd;
        if (p.receivedQty == p.plannedQty) close(p, "COMPLETED", "FULL_RECEIPT", now);
        else p.inboundPlanStatusCd = "PARTIALLY_RECEIVED";
        save(p, before, now);
        return detail(planId);
    }

    /**
     * 잘못 센 입고를 바로잡는다 (WC-143 A와 같은 모양): 정정 입고 1건에 되돌린 줄과 바른 줄, 원장도 되돌림과 다시 적음.
     * 다 받아 끝난 예정이 모자라게 되면 다시 열린다. 이미 쓴 만큼보다 적게는 고칠 수 없다
     */
    @Transactional
    public Map<String, Object> correct(long planId, long receiptId, int qty, String reason) {
        admin();
        String note = SupplyStockService.note(reason);
        if (qty < 0 || qty > SupplyStockService.QTY_MAX) throw invalid("바른 수량은 0 이상입니다.");
        LocalDateTime now = now();
        String prefix = "RC" + now.format(DateTimeFormatter.ofPattern("yyMMdd")) + "-";
        names.lock(List.of("RECEIPT_NO:" + prefix));
        SupplyPurchaseRow p = mapper.lockPurchase(planId);
        if (p == null) throw SupplyItemService.notFound(planId);
        SupplyStockRow s = mapper.lockStock(p.supplyStockId);
        if (mapper.usesShelf(p.supplyStockId, p.supplyStockId)) throw conflict("선반 재고를 쓰는 창고의 운영자재 입고는 아직 고칠 수 없습니다.");   // 현재고만 바뀌고 선반은 그대로 남는다 (23번이 찾음)
        SupplyMapper.LiveReceipt o = mapper.findLiveReceipt(planId, receiptId);
        if (o == null) throw conflict("고칠 수 있는 입고가 아닙니다. 이미 고쳤으면 마지막 정정에서 고쳐 주세요.");
        if (qty == o.receivedQty) throw invalid("바뀐 수량이 없습니다.");
        int total = p.receivedQty - o.receivedQty + qty;
        if (total > p.plannedQty) throw conflict("예정 " + p.plannedQty + "개보다 많아집니다. 끝나지 않은 예정이면 수량을 먼저 늘려 주세요.");

        ReceiptRow r = new ReceiptRow();
        r.receiptNo = number(prefix, receipts.maxReceiptNo(prefix));
        r.warehouseId = s.warehouseId;
        r.receiptTypeCd = "SUPPLY_PURCHASE";
        r.workStatusCd = "COMPLETED";
        r.workPriorityCd = "NORMAL";
        r.originalReceiptId = o.originalReceiptId == null ? receiptId : o.originalReceiptId;
        r.arrivedAt = o.arrivedAt;
        r.startedAt = r.completedAt = now;
        receiptRows.insertReceipt(r);
        SupplyMapper.SupplyReceiptLine back = new SupplyMapper.SupplyReceiptLine(r.receiptId, s.supplyItemId, planId, 0, -o.receivedQty);
        back.reversedReceiptLineId = o.receiptLineId;
        mapper.insertReceiptLine(back);
        SupplyLedgerRow rev = SupplyStockService.ledger(p.supplyStockId, "PURCHASE_INBOUND", "REVERSAL:" + o.supplyLedgerId, now.toLocalDate(), -o.receivedQty);
        rev.reversedSupplyLedgerId = o.supplyLedgerId;
        List<SupplyLedgerRow> ledger = new java.util.ArrayList<>(List.of(rev));
        if (qty > 0) {
            SupplyMapper.SupplyReceiptLine line = new SupplyMapper.SupplyReceiptLine(r.receiptId, s.supplyItemId, planId, p.plannedQty - (total - qty), qty);
            line.receiptLineSn = 2;
            mapper.insertReceiptLine(line);
            ledger.add(SupplyStockService.ledger(p.supplyStockId, "PURCHASE_INBOUND", "REPOST:" + o.supplyLedgerId, now.toLocalDate(), qty));
        }
        for (SupplyLedgerRow l : ledger) {
            l.receiptId = r.receiptId;
            l.inboundPlanId = planId;
            l.reasonNoteCn = note;
            mapper.insertLedger(l);
        }
        s.delta = qty - o.receivedQty;
        if (mapper.addQty(s) == 0) throw conflict("고치면 재고가 0보다 작아집니다. 지금 " + s.normalQty + "개입니다.");
        statusHistory.record("SCM_RECEIPT", r.receiptId, "WORK_STATUS_CD", null, "COMPLETED", "운영자재 구매 입고 정정", now);

        String before = p.inboundPlanStatusCd;
        boolean stopped = "SUPPLY_SHORTAGE".equals(p.inboundPlanCloseReasonCd);   // 더 받지 않기로 한 예정은 닫힌 채로 둔다
        if (stopped && total == 0) throw conflict("더 받지 않기로 닫은 예정이라 받은 수량을 0으로 만들 수 없습니다.");
        p.receivedQty = total;
        SupplyMapper.ReceivedRange left = mapper.findReceivedRange(planId);   // 0으로 고친 입고의 도착 일시가 남지 않게 살아 있는 입고에서 다시 구한다 (23번이 찾음)
        p.firstReceivedAt = left.firstAt;
        p.lastReceivedAt = left.lastAt;
        if (total == p.plannedQty) close(p, "COMPLETED", "FULL_RECEIPT", now);
        else if (stopped) p.unreceivedCanceledQty = p.plannedQty - total;
        else {
            p.inboundPlanStatusCd = total == 0 ? "PLANNED" : "PARTIALLY_RECEIVED";
            p.inboundPlanCloseReasonCd = null;
            p.closedAt = null;
            p.unreceivedCanceledQty = null;
        }
        save(p, before, now);
        return detail(planId);
    }

    /** 더 받지 않는다. 받은 것이 없으면 예정을 취소하고, 있으면 못 받은 만큼을 취소로 정리하고 끝낸다 */
    @Transactional
    public Map<String, Object> stop(long planId, long rowVer, String reason) {
        admin();
        String note = SupplyStockService.note(reason);
        SupplyPurchaseRow p = lock(planId);
        if (p.rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "그 사이 예정이 바뀌었습니다. 다시 불러 주세요.");
        LocalDateTime now = now();
        String before = p.inboundPlanStatusCd;
        if (p.receivedQty == 0) close(p, "CANCELED", "PLAN_REVOKED", now); else close(p, "COMPLETED", "SUPPLY_SHORTAGE", now);
        mapper.updatePurchase(p);
        statusHistory.record("INV_INBOUND_PLAN", planId, "INBOUND_PLAN_STATUS_CD", before, p.inboundPlanStatusCd, note, now);
        return detail(planId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(List<Long> warehouses, boolean openOnly) {
        return warehouses != null && warehouses.isEmpty() ? List.of() : CamelRows.all(mapper.findPurchases(warehouses, openOnly, null));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(long planId) {
        List<Map<String, Object>> rows = mapper.findPurchases(null, false, planId);
        if (rows.isEmpty()) throw SupplyItemService.notFound(planId);
        Map<String, Object> p = CamelRows.one(rows.getFirst());
        p.put("receipts", CamelRows.all(mapper.findPurchaseReceipts(planId)));
        return p;
    }

    @Transactional(readOnly = true)
    public long warehouseOf(long planId) {
        Long w = mapper.findWarehouseOfPurchase(planId);
        if (w == null) throw SupplyItemService.notFound(planId);
        return w;
    }

    // ---------------------------------------------------------------- 도우미

    private static void close(SupplyPurchaseRow p, String status, String reason, LocalDateTime now) {
        p.inboundPlanStatusCd = status;
        p.inboundPlanCloseReasonCd = reason;
        p.closedAt = now;
        p.unreceivedCanceledQty = p.plannedQty - p.receivedQty;
    }

    private void save(SupplyPurchaseRow p, String before, LocalDateTime now) {
        mapper.updatePurchase(p);
        if (!before.equals(p.inboundPlanStatusCd)) statusHistory.record("INV_INBOUND_PLAN", p.inboundPlanId, "INBOUND_PLAN_STATUS_CD", before, p.inboundPlanStatusCd, null, now);
    }

    private SupplyPurchaseRow lock(long planId) {
        SupplyPurchaseRow p = mapper.lockPurchase(planId);
        if (p == null) throw SupplyItemService.notFound(planId);
        if (!p.open()) throw conflict("이미 끝난 예정입니다.");
        return p;
    }

    private SupplyStockRow lockStock(long id) {
        SupplyStockRow s = mapper.lockStock(id);
        if (s == null) throw SupplyItemService.notFound(id);
        return s;
    }

    private static String number(String prefix, String max) {
        int n = max == null ? 1 : Integer.parseInt(max.substring(prefix.length())) + 1;
        if (n > 9999) throw conflict("오늘 쓸 수 있는 입고 번호가 없습니다.");
        return prefix + String.format("%04d", n);
    }

    private static void qty(int q) { if (q < 1 || q > SupplyStockService.QTY_MAX) throw invalid("수량은 1~" + SupplyStockService.QTY_MAX + "입니다."); }

    private static void admin() {
        if (ActorContext.current().type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "운영자재 입고는 관리자만 합니다.");
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static BusinessException invalid(String m) { return SupplyItemService.invalid(m); }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, m); }
}
