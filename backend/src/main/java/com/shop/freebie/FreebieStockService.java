package com.shop.freebie;

import com.shop.closing.ClosingLedgerGuard;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.freebie.FreebieStockMapper.*;
import com.shop.inventory.InventoryPolicy;
import com.shop.inventory.service.Signers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

@Service
public class FreebieStockService {
    public record Count(int seenNormalQty, int seenDefectiveQty, int normalQty, int defectiveQty, String reasonCd, String note, Long requestedByAdminUserId) {}
    private final FreebieStockMapper mapper;
    private final ClosingLedgerGuard closing;
    private final InventoryPolicy policy;
    private final Clock clock;
    public FreebieStockService(FreebieStockMapper mapper, ClosingLedgerGuard closing, InventoryPolicy policy, Clock clock) {
        this.mapper = mapper; this.closing = closing; this.policy = policy; this.clock = clock;
    }
    @Transactional(readOnly = true) public List<Stock> stocks(List<Long> warehouses) {
        return warehouses != null && warehouses.isEmpty() ? List.of() : mapper.findStocks(warehouses);
    }
    @Transactional(readOnly = true) public long warehouseOf(long id) {
        Long w = mapper.warehouseOf(id); if (w == null) throw FreebieItemService.invalid("사은품 현재고가 없습니다."); return w;
    }
    @Transactional public long open(long warehouseId, long itemId, int normalQty, int defectiveQty, LocalDate businessDt) {
        if (normalQty < 0 || defectiveQty < 0) throw FreebieItemService.invalid("기초 수량은 음수일 수 없습니다.");
        LocalDate date = businessDt == null ? now().toLocalDate() : businessDt;
        if (date.isAfter(now().toLocalDate())) throw FreebieItemService.invalid("업무 일자는 미래일 수 없습니다.");
        requireOpen(date, "OPENING_STOCK");
        Stock s = new Stock(); s.warehouseId = warehouseId; s.freebieItemId = itemId;
        if (mapper.insertStock(s) != 1) throw FreebieItemService.invalid("사용 중인 품목과 선반 재고 연결 전 창고를 확인하세요.");
        if (normalQty > 0 || defectiveQty > 0) {
            Ledger l = new Ledger(); l.freebieStockId = s.freebieStockId; l.freebieLedgerReasonCd = "OPENING_STOCK";
            l.ledgerKeyVal = "OPENING:" + s.freebieStockId; l.businessDt = date; l.normalDeltaQty = normalQty; l.defectiveDeltaQty = defectiveQty;
            post(s, l, 0);
        }
        return s.freebieStockId;
    }
    @Transactional public Long count(long id, Count f, long caller) {
        requireOpen(now().toLocalDate(), "STOCKTAKE_ADJUSTMENT");
        Stock s = mapper.lockStock(id);
        if (s == null) throw FreebieItemService.invalid("사은품 현재고가 없습니다.");
        if (mapper.usesShelf(id)) throw FreebieItemService.invalid("선반 재고를 쓰는 창고는 창고 실사 경로 연결이 필요합니다.");
        if (s.normalQty != f.seenNormalQty() || s.defectiveQty != f.seenDefectiveQty()) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "장부가 바뀌었습니다. 다시 확인하세요.");
        if (f.normalQty() < s.reservedQty) throw FreebieItemService.invalid("정상 수량은 예약 수량보다 작을 수 없습니다.");
        if (f.normalQty() < 0 || f.defectiveQty() < 0) throw FreebieItemService.invalid("재고는 음수일 수 없습니다.");
        int dn = f.normalQty() - s.normalQty, dd = f.defectiveQty() - s.defectiveQty;
        if (dn == 0 && dd == 0) return null;
        if (f.reasonCd() == null || !Set.of("LOSS", "DAMAGE", "FOUND", "INPUT_ERROR", "UNKNOWN").contains(f.reasonCd())) throw FreebieItemService.invalid("조정 사유를 확인하세요.");
        long total = (long) dn + dd;
        if (Set.of("LOSS", "DAMAGE").contains(f.reasonCd()) && total >= 0 || "FOUND".equals(f.reasonCd()) && total <= 0) throw FreebieItemService.invalid("조정 방향과 사유가 다릅니다.");
        String note = FreebieItemService.text(f.note(), 167, true);
        int threshold = policy.stocktakeApprovalQty();
        long comparison = Math.max(Math.max(dn, 0L) + Math.max(dd, 0L), Math.max(-dn, 0L) + Math.max(-dd, 0L));
        var signers = Signers.resolve(caller, f.requestedByAdminUserId(), comparison > threshold, ErrorCode.STOCK_APPROVAL_REQUIRED, "사은품 실사 조정");
        ExceptionRow e = new ExceptionRow(); e.freebieStockId = id; e.adminUserId = signers.requester(); e.at = now(); e.note = note;
        mapper.insertException(e);
        Ledger l = new Ledger(); l.freebieStockId = id; l.freebieLedgerReasonCd = "STOCKTAKE_ADJUSTMENT";
        l.ledgerKeyVal = "STOCKTAKE_ADJUSTMENT:EXC:" + e.stockExceptionId + ":" + id;
        l.businessDt = now().toLocalDate(); l.normalDeltaQty = dn; l.defectiveDeltaQty = dd;
        l.stockExceptionId = e.stockExceptionId; l.adjustmentDetailReasonCd = f.reasonCd(); l.requestedByAdminUserId = signers.requester();
        l.approvedByAdminUserId = signers.approver(); l.approvalThresholdQty = threshold; l.reasonNoteCn = note;
        post(s, l, 0);
        return l.freebieLedgerId;
    }
    /** 마감은 현재고 FK도 읽으므로 월 공유 잠금을 현재고 잠금보다 먼저 잡는다. */
    void requireOpen(LocalDate date, String reason) { closing.requireOpen(date, "FREEBIE_LEDGER_REASON", reason); }

    /** 현재고 잠금을 가진 호출자만 사용하며 모든 실패는 같은 트랜잭션을 되돌린다. */
    void post(Stock s, Ledger l, int reservedDelta) {
        closing.requireOpen(l.businessDt, "FREEBIE_LEDGER_REASON", l.freebieLedgerReasonCd);
        mapper.insertLedger(l);
        s.normalDelta = l.normalDeltaQty; s.defectiveDelta = l.defectiveDeltaQty; s.reservedDelta = reservedDelta;
        if (mapper.addQty(s) != 1) throw FreebieItemService.invalid("예약 또는 재고 수량이 모자랍니다.");
    }
    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
