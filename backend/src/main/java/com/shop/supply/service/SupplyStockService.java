package com.shop.supply.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.InventoryPolicy;
import com.shop.inventory.service.Signers;
import com.shop.supply.domain.SupplyItemRow;
import com.shop.supply.domain.SupplyLedgerRow;
import com.shop.supply.domain.SupplyStockRow;
import com.shop.supply.mapper.SupplyMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 창고별 운영자재 현재고와 원장 (재고 IC-40 B~IC-49 C, IC-495~IC-499 A, IC-601 A). 판매 상품과 달리 예약과 불량이 없다.
 * 수량은 언제나 원장 한 행과 함께 바뀌고, 원장은 고치지 않는다. 틀린 기초 재고와 포장재 사용은 되돌린 뒤 다시 적고, 실사는 다시 세어 맞춘다.
 */
@Service
public class SupplyStockService {

    static final int QTY_MAX = 10_000_000;
    static final Set<String> COUNT_REASONS = Set.of("LOSS", "DAMAGE", "FOUND", "INPUT_ERROR", "UNKNOWN");

    public record Settings(long rowVer, Integer reorderPointQty, Integer orderLotQty, Long warehouseLocationId) {}

    /** seenQty는 화면에서 본 장부 수량, countedQty는 실제로 센 수량 */
    public record Count(int seenQty, int countedQty, String reasonCd, String note, Long requestedByAdminUserId) {}

    public record Counted(int diff, Long supplyLedgerId, boolean approved) {}

    private final SupplyMapper mapper;
    private final InventoryPolicy policy;
    private final Clock clock;

    public SupplyStockService(SupplyMapper mapper, InventoryPolicy policy, Clock clock) {
        this.mapper = mapper;
        this.policy = policy;
        this.clock = clock;
    }

    /** 창고에 품목을 놓는다. 처음 있던 수량이 있으면 기초 재고로 적는다 */
    @Transactional
    public long open(long warehouseId, long supplyItemId, int openingQty, LocalDate businessDt, Integer reorderPointQty, Integer orderLotQty, Long locationId) {
        SupplyItemRow item = mapper.shareItem(supplyItemId);
        if (item == null) throw SupplyItemService.notFound(supplyItemId);
        if (!"Y".equals(item.useYn)) throw conflict("사용 중인 품목만 창고에 놓을 수 있습니다: " + item.supplyItemCd);
        if (!mapper.usableWarehouse(warehouseId)) throw invalid("사용 중인 창고가 아닙니다.");
        if (openingQty < 0 || openingQty > QTY_MAX) throw invalid("수량은 0~" + QTY_MAX + "입니다.");
        if (mapper.findStockId(warehouseId, supplyItemId) != null) throw conflict("이 창고에 이미 있는 품목입니다.");
        SupplyStockRow s = new SupplyStockRow();
        s.warehouseId = warehouseId;
        s.supplyItemId = supplyItemId;
        settings(s, reorderPointQty, orderLotQty, locationId);
        mapper.insertStock(s);
        if (openingQty > 0) {
            SupplyLedgerRow l = ledger(s.supplyStockId, "OPENING_STOCK", "OPENING:" + s.supplyStockId, businessDt(businessDt), openingQty);
            post(s, l, null, null);
        }
        return s.supplyStockId;
    }

    @Transactional
    public void edit(long supplyStockId, Settings f) {
        SupplyStockRow s = lock(supplyStockId);
        settings(s, f.reorderPointQty(), f.orderLotQty(), f.warehouseLocationId());
        s.rowVer = f.rowVer();
        if (mapper.updateSettings(s) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 관리자가 먼저 고쳤습니다. 다시 불러와 주세요.");
    }

    /** 실사. 맞으면 센 일시만 남긴다. 다르면 예외 1건(조정 완료)과 원장 1행. 기준 수량을 넘으면 승인 관리자가 요청 관리자를 지정해 넣는다 (재고 IC-111 A와 같은 방식) */
    @Transactional
    public Counted count(long supplyStockId, Count f) {
        long caller = admin();
        if (f.countedQty() < 0 || f.countedQty() > QTY_MAX) throw invalid("센 수량은 0~" + QTY_MAX + "입니다.");
        SupplyStockRow s = lock(supplyStockId);
        if (s.normalQty != f.seenQty()) throw new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "그 사이 장부가 " + s.normalQty + "로 바뀌었습니다. 다시 보고 넣어 주세요.", Map.of("normalQty", s.normalQty));
        LocalDateTime now = now();
        int diff = f.countedQty() - s.normalQty;
        s.countedAt = now;
        if (diff == 0) {
            mapper.touchCounted(s);
            return new Counted(0, null, false);
        }
        if (f.reasonCd() == null || !COUNT_REASONS.contains(f.reasonCd())) throw invalid("다른 까닭을 골라 주세요.");
        if (Set.of("LOSS", "DAMAGE").contains(f.reasonCd()) && diff > 0 || "FOUND".equals(f.reasonCd()) && diff < 0) throw invalid("분실·파손은 줄 때, 더 찾음은 늘 때만 고릅니다.");
        String note = note(f.note());
        int threshold = policy.stocktakeApprovalQty();
        Signers who = Signers.resolve(caller, f.requestedByAdminUserId(), Math.abs(diff) > threshold, ErrorCode.STOCK_APPROVAL_REQUIRED, "승인 기준(" + threshold + ")을 넘는 실사 조정");
        SupplyMapper.ExceptionRow e = new SupplyMapper.ExceptionRow();
        e.supplyStockId = supplyStockId;
        e.at = now;
        e.adminUserId = who.requester();
        e.note = "운영자재 실사 " + s.normalQty + " → " + f.countedQty() + ": " + note;
        mapper.insertException(e);
        SupplyLedgerRow l = ledger(supplyStockId, "STOCKTAKE_ADJUSTMENT", "STOCKTAKE_ADJUSTMENT:EXC:" + e.stockExceptionId + ":" + supplyStockId, now.toLocalDate(), diff);
        l.stockExceptionId = e.stockExceptionId;
        l.adjustmentDetailReasonCd = f.reasonCd();
        l.requestedByAdminUserId = who.requester();
        l.approvedByAdminUserId = who.approver();
        l.approvalThresholdQty = threshold;
        l.reasonNoteCn = note;
        post(s, l, null, now);
        return new Counted(diff, l.supplyLedgerId, who.approver() != null);
    }

    /** 기초 재고나 포장재 사용을 잘못 적었을 때: 되돌리고 바른 수량(양수)으로 다시 적는다. 0이면 되돌리기만 한다. 새 원장 ID, 0이면 null */
    @Transactional
    public Long correct(long supplyStockId, long ledgerId, int qty, String reason) {
        admin();
        String note = note(reason);
        if (qty < 0 || qty > QTY_MAX) throw invalid("바른 수량은 0~" + QTY_MAX + "입니다.");
        SupplyStockRow s = lock(supplyStockId);
        SupplyLedgerRow o = mapper.findLedger(ledgerId);
        if (o == null || o.supplyStockId != supplyStockId) throw SupplyItemService.notFound(ledgerId);
        if (!Set.of("OPENING_STOCK", "PACKAGING_USE").contains(o.supplyLedgerReasonCd) || o.reversedSupplyLedgerId != null || o.reversed) throw conflict("고칠 수 있는 원장이 아닙니다. 이미 고쳤으면 다시 적은 행에서 고쳐 주세요.");
        int right = "PACKAGING_USE".equals(o.supplyLedgerReasonCd) ? -qty : qty;
        if (right == o.normalDeltaQty) throw invalid("바뀐 수량이 없습니다.");
        LocalDate today = now().toLocalDate();
        SupplyLedgerRow rev = ledger(supplyStockId, o.supplyLedgerReasonCd, "REVERSAL:" + ledgerId, today, -o.normalDeltaQty);
        rev.reversedSupplyLedgerId = ledgerId;
        rev.reasonNoteCn = note;
        mapper.insertLedger(rev);
        SupplyLedgerRow rep = null;
        if (right != 0) {
            rep = ledger(supplyStockId, o.supplyLedgerReasonCd, "REPOST:" + ledgerId, today, right);
            rep.reasonNoteCn = note;
            mapper.insertLedger(rep);
        }
        s.delta = right - o.normalDeltaQty;
        if (mapper.addQty(s) == 0) throw conflict("고치면 재고가 0보다 작아집니다. 지금 " + s.normalQty + "개입니다.");
        return rep == null ? null : rep.supplyLedgerId;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> stocks(List<Long> warehouses, String typeCd, boolean lowOnly) {
        return warehouses != null && warehouses.isEmpty() ? List.of() : CamelRows.all(mapper.findStocks(warehouses, typeCd, lowOnly));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> ledgers(long supplyStockId, Long beforeId) {
        return CamelRows.all(mapper.findLedgers(supplyStockId, beforeId, 100));
    }

    @Transactional(readOnly = true)
    public long warehouseOf(long supplyStockId) {
        Long w = mapper.findWarehouseOfStock(supplyStockId);
        if (w == null) throw SupplyItemService.notFound(supplyStockId);
        return w;
    }

    /** 원장 1행과 수량을 함께. 잠근 현재고로만 부른다 */
    void post(SupplyStockRow s, SupplyLedgerRow l, LocalDateTime usedAt, LocalDateTime countedAt) {
        mapper.insertLedger(l);
        s.delta = l.normalDeltaQty;
        s.usedAt = usedAt;
        s.countedAt = countedAt;
        if (mapper.addQty(s) == 0) throw conflict("재고가 0보다 작아집니다. 지금 " + s.normalQty + "개입니다.");
    }

    static SupplyLedgerRow ledger(long stockId, String reasonCd, String key, LocalDate dt, int delta) {
        SupplyLedgerRow l = new SupplyLedgerRow();
        l.supplyStockId = stockId;
        l.supplyLedgerReasonCd = reasonCd;
        l.ledgerKeyVal = key;
        l.businessDt = dt;
        l.normalDeltaQty = delta;
        return l;
    }

    private void settings(SupplyStockRow s, Integer reorder, Integer lot, Long locationId) {
        if (reorder != null && reorder < 0 || lot != null && lot < 1) throw invalid("리오더 기준은 0 이상, 한 번에 살 수량은 1 이상입니다.");
        if (locationId != null && !mapper.usableLocation(s.warehouseId, locationId)) throw invalid("이 창고에서 사용 중인 선반이 아닙니다.");
        s.reorderPointQty = reorder;
        s.orderLotQty = lot;
        s.warehouseLocationId = locationId;
    }

    /** 잠그지 않고 창고와 품목만 읽는다 (둘은 바뀌지 않는다) */
    SupplyStockRow find(long id) {
        SupplyStockRow s = mapper.findStock(id);
        if (s == null) throw SupplyItemService.notFound(id);
        return s;
    }

    private SupplyStockRow lock(long id) {
        SupplyStockRow s = mapper.lockStock(id);
        if (s == null) throw SupplyItemService.notFound(id);
        return s;
    }

    private LocalDate businessDt(LocalDate dt) {
        LocalDate today = now().toLocalDate();
        if (dt == null) return today;
        if (dt.isAfter(today)) throw invalid("업무 일자는 오늘까지입니다.");
        return dt;
    }

    static String note(String s) {
        String n = s == null ? "" : s.strip();
        if (n.isEmpty() || n.length() > 167) throw invalid("사유는 1~167자입니다.");
        return n;
    }

    private static long admin() {
        var a = ActorContext.current();
        if (a.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "운영자재 재고는 관리자만 고칩니다.");
        return Long.parseLong(a.id());
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static BusinessException invalid(String m) { return SupplyItemService.invalid(m); }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, m); }
}
