package com.shop.freebie;

import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.freebie.FreebiePurchaseMapper.Plan;
import com.shop.freebie.FreebieStockMapper.Ledger;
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

@Service
public class FreebiePurchaseService {
    public record NewPlan(int qty, LocalDate plannedDt) {}
    public record Receive(int seenReceivedQty, int qty, LocalDateTime arrivedAt, String incomingWaybillNo) {}
    private final FreebiePurchaseMapper mapper;
    private final FreebieStockMapper stockMapper;
    private final FreebieStockService stocks;
    private final FreebieMapper items;
    private final ReceiptMapper receipts;
    private final ReceiptRowMapper receiptRows;
    private final NamedLock names;
    private final StatusHistory history;
    private final Clock clock;
    public FreebiePurchaseService(FreebiePurchaseMapper mapper, FreebieStockMapper stockMapper, FreebieStockService stocks, FreebieMapper items,
                                 ReceiptMapper receipts, ReceiptRowMapper receiptRows, NamedLock names, StatusHistory history, Clock clock) {
        this.mapper = mapper; this.stockMapper = stockMapper; this.stocks = stocks; this.items = items; this.receipts = receipts;
        this.receiptRows = receiptRows; this.names = names; this.history = history; this.clock = clock;
    }
    @Transactional public Plan plan(long stockId, NewPlan f) {
        if (f.qty() < 1 || f.plannedDt() == null || f.plannedDt().isBefore(now().toLocalDate())) throw FreebieItemService.invalid("수량과 입고 예정일을 확인하세요.");
        // 품목을 먼저 공유로 잠가 사용 중지와 새 구매가 서로 기다리게 한다.
        Long itemId = stockMapper.findItemId(stockId);
        if (itemId == null) throw FreebieItemService.invalid("사은품 현재고가 없습니다.");
        var item = items.shareItem(itemId);
        if (item == null || !"Y".equals(item.useYn)) throw FreebieItemService.invalid("사용 중인 사은품만 새로 구매할 수 있습니다.");
        stockMapper.lockStock(stockId);
        Plan p = new Plan(); p.freebieStockId = stockId; p.plannedQty = f.qty(); p.plannedDt = f.plannedDt(); p.inboundPlanStatusCd = "PLANNED";
        p.inboundRoundSn = mapper.maxRound(stockId) + 1;
        mapper.insertPlan(p);
        history.record("INV_INBOUND_PLAN", p.inboundPlanId, "INBOUND_PLAN_STATUS_CD", null, "PLANNED", null, now());
        return p;
    }
    @Transactional public Plan receive(long id, Receive f) {
        if (f.qty() < 1) throw FreebieItemService.invalid("입고 수량은 1 이상입니다.");
        LocalDateTime now = now();
        String prefix = "RC" + now.format(DateTimeFormatter.ofPattern("yyMMdd")) + "-";
        names.lock(List.of("RECEIPT_NO:" + prefix));
        Plan p = mapper.lockPlan(id);
        if (p == null || !List.of("PLANNED", "PARTIALLY_RECEIVED").contains(p.inboundPlanStatusCd)) throw FreebieItemService.invalid("진행 중인 구매 예정이 없습니다.");
        if (p.receivedQty != f.seenReceivedQty()) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "받은 수량을 다시 확인하세요.");
        if ((long) p.receivedQty + f.qty() > p.plannedQty) throw FreebieItemService.invalid("예정 수량보다 많이 받을 수 없습니다.");
        stocks.requireOpen(now.toLocalDate(), "PURCHASE_INBOUND");
        var s = stockMapper.lockStock(p.freebieStockId);
        if (mapper.usesShelf(p.freebieStockId)) throw FreebieItemService.invalid("선반 재고를 쓰는 창고는 창고 입고 경로 연결이 필요합니다.");
        LocalDateTime at = f.arrivedAt() == null ? now : f.arrivedAt();
        if (at.isAfter(now)) throw FreebieItemService.invalid("도착 일시는 미래일 수 없습니다.");
        String max = receipts.maxReceiptNo(prefix);
        int serial = max == null ? 1 : Integer.parseInt(max.substring(prefix.length())) + 1;
        if (serial > 9999) throw FreebieItemService.invalid("오늘 입고 번호를 모두 썼습니다.");
        ReceiptRow r = new ReceiptRow(); r.receiptNo = prefix + "%04d".formatted(serial); r.warehouseId = s.warehouseId;
        r.receiptTypeCd = "SUPPLY_PURCHASE"; r.workStatusCd = "COMPLETED"; r.workPriorityCd = "NORMAL";
        r.arrivedAt = at; r.startedAt = r.completedAt = now; r.expectedArrivalDt = p.plannedDt;
        r.incomingWaybillNo = FreebieItemService.text(f.incomingWaybillNo(), 30, false);
        receiptRows.insertReceipt(r);
        FreebiePurchaseMapper.Line line = new FreebiePurchaseMapper.Line(); line.receiptId = r.receiptId; line.freebieItemId = s.freebieItemId;
        line.inboundPlanId = id; line.plannedQty = p.plannedQty - p.receivedQty; line.receivedQty = f.qty(); mapper.insertReceiptLine(line);
        Ledger l = new Ledger(); l.freebieStockId = p.freebieStockId; l.freebieLedgerReasonCd = "PURCHASE_INBOUND";
        l.ledgerKeyVal = "PURCHASE_INBOUND:" + r.receiptId + ":" + p.freebieStockId + ":" + id;
        l.businessDt = now.toLocalDate(); l.normalDeltaQty = f.qty(); l.receiptId = r.receiptId; l.inboundPlanId = id;
        s.lastInboundAt = at; stocks.post(s, l, 0);
        p.receivedQty += f.qty();
        if (p.firstReceivedAt == null || at.isBefore(p.firstReceivedAt)) p.firstReceivedAt = at;
        if (p.lastReceivedAt == null || at.isAfter(p.lastReceivedAt)) p.lastReceivedAt = at;
        String before = p.inboundPlanStatusCd;
        p.inboundPlanStatusCd = p.receivedQty == p.plannedQty ? "COMPLETED" : "PARTIALLY_RECEIVED";
        if (p.receivedQty == p.plannedQty) p.closedAt = now;
        if (mapper.updatePlan(p) != 1) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "구매 예정이 바뀌었습니다.");
        history.record("SCM_RECEIPT", r.receiptId, "WORK_STATUS_CD", null, "COMPLETED", "사은품 구매 입고", now);
        history.record("INV_INBOUND_PLAN", id, "INBOUND_PLAN_STATUS_CD", before, p.inboundPlanStatusCd, null, now);
        return p;
    }
    @Transactional(readOnly = true) public List<Plan> plans(List<Long> warehouses) { return warehouses != null && warehouses.isEmpty() ? List.of() : mapper.findPlans(warehouses); }
    @Transactional(readOnly = true) public long warehouseOf(long id) { Long w = mapper.warehouseOfPlan(id); if (w == null) throw FreebieItemService.invalid("구매 예정이 없습니다."); return w; }
    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
