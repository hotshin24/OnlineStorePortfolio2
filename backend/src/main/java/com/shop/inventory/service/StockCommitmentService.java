package com.shop.inventory.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.InventoryPolicy;
import com.shop.inventory.domain.CommitmentChange;
import com.shop.inventory.domain.CommitmentEventRow;
import com.shop.inventory.domain.CommitmentRow;
import com.shop.inventory.domain.LedgerRow;
import com.shop.inventory.domain.StockChange;
import com.shop.inventory.domain.StockExceptionRow;
import com.shop.inventory.domain.StockRow;
import com.shop.inventory.mapper.StockMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 일반 주문의 재고 확보·결제 전 해제·결제 완료 할당 (IM-38 B). 주문·결제 모듈이 자기 트랜잭션 안에서 부른다(IM-39 A, MANDATORY):
 * 한 품목이라도 확보하지 못하면 예외로 호출자 트랜잭션 전체가 되돌아간다 (4-12 A).
 * <ul>
 *   <li>잠그는 순서: 현재고 행을 ID 오름차순으로 먼저 잠그고(4-12 A), 그다음 확보 행을 상태 조건부로 고친다(IC-158 A).</li>
 *   <li>창고: 출고 센터 행이 주문 상품 수량 전체를 채우면 거기서, 아니면 보관 센터 행에서 전체를 확보하고 나누지 않는다 (IC-356 A).</li>
 *   <li>일반 주문 조건: 일반 주문 가능 수량(판매 가능 − 안전 재고) ≥ 수량 (5-1 B). 안전 재고 사용 수량은 늘 0 (IC-190 A).</li>
 *   <li>같은 주문 상품을 다시 부르면 진행 중 확보가 같은 SKU·수량일 때 그 행을 돌려주고, 다르면 오류 (IM-40 A).</li>
 * </ul>
 * 출고 차감은 StockShipmentService (IM-68 A). 출고 누락 재발송 확보는 {@link #allocateDirect} (IM-134 A). 비주문 출고 확보는 {@link #allocateNonOrder} (IM-867 A). 입고 예정 예약은 그 뒤 범위다.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class StockCommitmentService {

    public record ReserveLine(long orderItemId, long skuId, int qty) {}

    /** 재발송 확보 줄: 대상 출고 요청 상품, SKU, 수량 (4-10 A) */
    public record DirectLine(long shipmentRequestItemId, long skuId, int qty) {}

    /** qty가 null이면 남은 확보 수량 전부. eventKey는 해제·전환 이력 요청 키(재시도 이중 반영 방지, 예: ORDER_CANCEL:{주문 ID}:{주문 상품 ID}) */
    /** @param shipmentRequestItemId 재발송 확보는 출고 요청 상품에 걸려 있어 이 값으로 찾는다(IC-483 A ①). 비면 주문 상품으로 찾는다 */
    public record ReleaseLine(long orderItemId, Integer qty, String eventKey, Long shipmentRequestItemId) {
        public ReleaseLine(long orderItemId, Integer qty, String eventKey) { this(orderItemId, qty, eventKey, null); }
    }

    /** 결제 전 해제 사유 (이번 범위). 재고 결정 4-3 A, IC-187 A */
    /**
     * OUT_OF_STOCK = 배송 피킹 결품 (IM-81 A): 예약·할당 모두 풀고, 같은 결품 처리 키는 해제 이력 UK로 막는다(조용히 건너뛰지 않음, IM-82 A).
     * 같은 트랜잭션에서 정상 −n 실사 조정 원장(세부 사유 PICK_SHORTAGE)과 현장 발견 재고 예외를 남긴다 (IC-518 B, IC-520 A, IM-84 A를 바꿈)
     */
    public enum ReleaseReason { PAYMENT_EXPIRED, PAYMENT_FAILED, ORDER_CANCELED, OUT_OF_STOCK }

    private static final String FULFILLMENT = "FULFILLMENT";
    private final StockMapper mapper;
    private final InventoryPolicy props;
    private final Clock clock;
    private final TransferHolds holds;

    public StockCommitmentService(StockMapper mapper, InventoryPolicy props, Clock clock, TransferHolds holds) {
        this.holds = holds;
        this.mapper = mapper;
        this.props = props;
        this.clock = clock;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    // ---------------- 확보 ----------------

    public List<CommitmentRow> reserve(List<ReserveLine> lines) {
        LocalDateTime now = now();
        Map<Long, CommitmentRow> result = new LinkedHashMap<>();
        List<ReserveLine> todo = new ArrayList<>();
        for (ReserveLine l : lines) {
            if (l.qty() < 1) throw new BusinessException(ErrorCode.INVALID_REQUEST, "확보 수량은 1 이상이어야 합니다.");
            if (result.containsKey(l.orderItemId()) || todo.stream().anyMatch(t -> t.orderItemId() == l.orderItemId()))
                throw new BusinessException(ErrorCode.INVALID_REQUEST, "같은 주문 상품이 두 번 있습니다: " + l.orderItemId());
            CommitmentRow c = mapper.findActiveByOrderItem(l.orderItemId());
            if (c == null) { todo.add(l); continue; }
            if (c.skuId != l.skuId() || c.committedQty != l.qty() || c.releasedQty != 0)
                throw new BusinessException(ErrorCode.COMMITMENT_MISMATCH, "주문 상품 " + l.orderItemId() + "에 다른 확보가 이미 있습니다.");
            result.put(l.orderItemId(), c);
        }
        if (todo.isEmpty()) return List.copyOf(result.values());

        Set<Long> skuIds = todo.stream().map(ReserveLine::skuId).collect(Collectors.toSet());
        Map<Long, List<StockRow>> bySku = new HashMap<>();
        Map<Long, Integer> left = new HashMap<>();
        List<Long> ids = mapper.findCandidateStockIds(skuIds);
        if (!ids.isEmpty()) {
            for (StockRow s : mapper.lockStocks(new TreeSet<>(ids))) {
                bySku.computeIfAbsent(s.skuId, k -> new ArrayList<>()).add(s);
                left.put(s.stockId, s.generalOrderableQty);
            }
        }
        // 창고 고르기 (IC-356 A): 출고 센터 먼저, 수량 전체를 채우는 행 하나
        Map<ReserveLine, StockRow> chosen = new LinkedHashMap<>();
        List<Long> soldOut = new ArrayList<>();
        for (ReserveLine l : todo) {
            StockRow pick = bySku.getOrDefault(l.skuId(), List.of()).stream()
                    .sorted(Comparator.comparing((StockRow s) -> !FULFILLMENT.equals(s.warehouseRoleCd)).thenComparing(s -> s.stockId))
                    .filter(s -> left.get(s.stockId) >= l.qty())
                    .findFirst().orElse(null);
            if (pick == null) { soldOut.add(l.skuId()); continue; }
            left.merge(pick.stockId, -l.qty(), Integer::sum);
            chosen.put(l, pick);
        }
        if (!soldOut.isEmpty())
            throw new BusinessException(ErrorCode.OUT_OF_STOCK, "재고가 부족한 상품이 있습니다. SKU " + soldOut);

        // 현재고 UPDATE는 ID 오름차순 (4-12 A), 같은 행의 여러 줄은 합쳐 한 번
        Map<Long, Integer> qtyByStock = new TreeMap<>();
        chosen.forEach((l, s) -> qtyByStock.merge(s.stockId, l.qty(), Integer::sum));
        qtyByStock.forEach((stockId, q) -> {
            if (mapper.updateStock(new StockChange(stockId, q, 0, q, now)) == 0)
                throw new BusinessException(ErrorCode.OUT_OF_STOCK, "재고가 부족한 상품이 있습니다. 현재고 " + stockId);
        });
        chosen.forEach((l, s) -> {
            CommitmentRow c = new CommitmentRow();
            c.stockId = s.stockId;
            c.skuId = l.skuId();
            c.orderItemId = l.orderItemId();
            c.stockCommitmentStatusCd = "RESERVED";
            c.committedQty = l.qty();
            c.remainingCommittedQty = l.qty();
            c.committedAt = now;
            mapper.insertCommitment(c);
            result.put(l.orderItemId(), c);
        });
        List<CommitmentRow> out = new ArrayList<>();
        for (ReserveLine l : lines) out.add(result.get(l.orderItemId()));
        return out;
    }

    // ---------------- 재발송 확보 (IM-134 A) ----------------

    /**
     * 출고 누락 재발송 요청 상품의 확보를 바로 할당으로 잡는다 (4-10 A, 예약 단계 없음). 출고 센터 현재고만 쓰고(IM-134 A),
     * 조건은 판매 가능(정상 − 예약 − 할당) ≥ 수량이라 안전 재고까지 쓴다 (5-1 B). 쓴 안전 재고는 갱신 후 값으로 계산해 확보 행에 남긴다 (IC-190 A).
     * 한 줄이라도 모자라면 {@code OUT_OF_STOCK}으로 호출자 트랜잭션 전체가 되돌아간다. 현재고는 ID 오름차순으로 잠근다 (4-12 A).
     */
    public List<CommitmentRow> allocateDirect(List<DirectLine> lines) {
        return allocate(lines, false);
    }

    /** allocateDirect로 지금 잡을 수 있는 수량. 잠그지 않은 값이라 안내와 판단에만 쓴다 */
    public int directlyAllocatableQty(long skuId) {
        Integer q = mapper.findDirectlyAllocatableQty(skuId);
        return q == null ? 0 : q;
    }

    /** 비주문 출고 요청 상품의 확보 (IM-867 A): 위와 같되 안전 재고를 뺀 일반 주문 가능 수량 안에서만 잡는다. 안전 재고 사용 수량은 늘 0 */
    public List<CommitmentRow> allocateNonOrder(List<DirectLine> lines) {
        return allocate(lines, true);
    }

    private List<CommitmentRow> allocate(List<DirectLine> lines, boolean keepSafetyStock) {
        LocalDateTime now = now();
        Map<DirectLine, Long> stockOf = new LinkedHashMap<>();
        List<Long> missing = new ArrayList<>();
        for (DirectLine l : lines) {
            if (l.qty() < 1) throw new BusinessException(ErrorCode.INVALID_REQUEST, "확보 수량은 1 이상이어야 합니다.");
            Long id = mapper.findFulfillmentStockId(l.skuId());
            if (id == null) missing.add(l.skuId()); else stockOf.put(l, id);
        }
        if (!missing.isEmpty()) throw new BusinessException(ErrorCode.OUT_OF_STOCK, "출고 센터에 재고가 없는 상품이 있습니다. SKU " + missing);
        mapper.lockStocks(new TreeSet<>(stockOf.values()));
        List<DirectLine> ordered = new ArrayList<>(lines);
        ordered.sort(Comparator.comparing((DirectLine l) -> stockOf.get(l)).thenComparing(DirectLine::shipmentRequestItemId));
        Map<Long, CommitmentRow> byItem = new HashMap<>();
        for (DirectLine l : ordered) {
            long stockId = stockOf.get(l);
            int changed = keepSafetyStock ? mapper.updateStock(new StockChange(stockId, 0, l.qty(), l.qty(), now))
                    : mapper.allocateDirect(new StockChange(stockId, 0, l.qty(), null, now));
            if (changed == 0)
                throw new BusinessException(ErrorCode.OUT_OF_STOCK, "출고 센터 재고가 부족합니다. SKU " + l.skuId());
            CommitmentRow c = new CommitmentRow();
            c.stockId = stockId;
            c.skuId = l.skuId();
            c.shipmentRequestItemId = l.shipmentRequestItemId();
            c.stockCommitmentStatusCd = "ALLOCATED";
            c.committedQty = l.qty();
            c.remainingCommittedQty = l.qty();
            c.safetyStockUsedQty = mapper.findSafetyStockUsed(stockId, l.qty());
            c.committedAt = now;
            mapper.insertDirectCommitment(c);
            byItem.put(l.shipmentRequestItemId(), c);
        }
        List<CommitmentRow> out = new ArrayList<>();
        for (DirectLine l : lines) out.add(byItem.get(l.shipmentRequestItemId()));
        return out;
    }

    /** 출고 요청 상품 확보를 전부 푼다: 비주문 출고 요청 취소 (재고 4-10 A, 해제 사유 SHIPMENT_REQUEST_CANCELED). 같은 요청 키가 이미 있으면 UK로 막힌다 */
    public void releaseByRequestItems(Map<Long, String> eventKeyByRequestItem) {
        LocalDateTime now = now();
        List<CommitmentRow> list = new ArrayList<>();
        for (Long id : eventKeyByRequestItem.keySet()) {
            CommitmentRow c = mapper.findActiveByRequestItem(id);
            if (c == null || !"ALLOCATED".equals(c.stockCommitmentStatusCd))
                throw new BusinessException(ErrorCode.COMMITMENT_NOT_FOUND, "출고 요청 상품 " + id + "의 할당된 재고 확보가 없습니다.");
            list.add(c);
        }
        list.sort(Comparator.comparing((CommitmentRow c) -> c.stockId).thenComparing(c -> c.stockCommitmentId));
        mapper.lockStocks(new TreeSet<>(list.stream().map(c -> c.stockId).toList()));
        for (CommitmentRow c : list) {
            int q = c.remainingCommittedQty;
            if (mapper.release(new CommitmentChange(c.stockCommitmentId, "ALLOCATED", q, "SHIPMENT_REQUEST_CANCELED", now)) == 0)
                throw new BusinessException(ErrorCode.COMMITMENT_CHANGED, "확보 " + c.stockCommitmentId + "이 다른 처리에서 바뀌었습니다.");
            CommitmentEventRow e = new CommitmentEventRow();
            e.stockCommitmentId = c.stockCommitmentId;
            e.eventKeyVal = eventKeyByRequestItem.get(c.shipmentRequestItemId);
            e.beforeStatusCd = "ALLOCATED";
            e.afterStatusCd = "CLOSED";
            e.eventQty = q;
            e.beforeRemainingCommittedQty = q;
            e.afterRemainingCommittedQty = 0;
            e.releaseReasonCd = "SHIPMENT_REQUEST_CANCELED";
            mapper.insertEvent(e);
            mapper.updateStock(new StockChange(c.stockId, 0, -q, null, now));
        }
    }

    // ---------------- 결제 완료 할당 ----------------

    /** 예약 → 할당 (4-5 A). 이미 할당된 줄은 그대로 둔다(재시도). 진행 중 확보가 없으면 오류. */
    public void allocate(List<Long> orderItemIds) {
        LocalDateTime now = now();
        Map<Long, CommitmentRow> byStock = new TreeMap<>();
        for (Long id : orderItemIds) {
            CommitmentRow c = mapper.findActiveByOrderItem(id);
            if (c == null) throw new BusinessException(ErrorCode.COMMITMENT_NOT_FOUND, "주문 상품 " + id + "의 재고 확보가 없습니다.");
            if ("ALLOCATED".equals(c.stockCommitmentStatusCd)) continue;
            if (!"RESERVED".equals(c.stockCommitmentStatusCd))
                throw new BusinessException(ErrorCode.COMMITMENT_MISMATCH, "주문 상품 " + id + "의 확보 상태가 " + c.stockCommitmentStatusCd + "입니다.");
            byStock.put(c.stockCommitmentId, c);
        }
        List<CommitmentRow> list = byStock.values().stream().sorted(Comparator.comparing((CommitmentRow c) -> c.stockId)).toList();
        if (list.isEmpty()) return;
        mapper.lockStocks(new TreeSet<>(list.stream().map(c -> c.stockId).toList()));
        Map<Long, Integer> qtyByStock = new TreeMap<>();
        for (CommitmentRow c : list) {
            if (mapper.allocate(new CommitmentChange(c.stockCommitmentId, "RESERVED", 0, null, now)) == 0)
                throw new BusinessException(ErrorCode.COMMITMENT_CHANGED, "확보 " + c.stockCommitmentId + "이 다른 처리에서 바뀌었습니다.");
            qtyByStock.merge(c.stockId, c.remainingCommittedQty, Integer::sum);
        }
        qtyByStock.forEach((stockId, q) -> mapper.updateStock(new StockChange(stockId, -q, q, null, now)));
    }

    // ---------------- 결제 전 해제 ----------------

    /**
     * 결제 만료·결제 실패·주문 취소로 확보를 푼다. 결제 만료·실패는 예약 상태만(이력 CHECK REASON_BEFORE), 주문 취소는 예약·할당.
     * 같은 요청 키로 다시 부르면 아무것도 하지 않는다. 해제 1건마다 해제·전환 이력 1행.
     */
    public void release(List<ReleaseLine> lines, ReleaseReason reason) {
        LocalDateTime now = now();
        record Work(ReleaseLine line, CommitmentRow c, int qty) {}
        List<Work> work = new ArrayList<>();
        for (ReleaseLine l : lines) {
            if (reason != ReleaseReason.OUT_OF_STOCK && mapper.existsEvent(l.orderItemId(), l.eventKey())) continue;
            CommitmentRow c = l.shipmentRequestItemId() == null ? mapper.findActiveByOrderItem(l.orderItemId()) : mapper.findActiveByRequestItem(l.shipmentRequestItemId());
            if (c == null) throw new BusinessException(ErrorCode.COMMITMENT_NOT_FOUND, (l.shipmentRequestItemId() == null ? "주문 상품 " + l.orderItemId() : "출고 요청 상품 " + l.shipmentRequestItemId()) + "의 진행 중 재고 확보가 없습니다.");
            boolean ok = "RESERVED".equals(c.stockCommitmentStatusCd)
                    || (reason == ReleaseReason.ORDER_CANCELED || reason == ReleaseReason.OUT_OF_STOCK) && "ALLOCATED".equals(c.stockCommitmentStatusCd)
                    // 재고 입고 대기 주문의 고객 취소 (구현 IM-389 B): 창고 이동 입고 대기 확보도 풀고 입고 예정 확보 수량을 줄인다
                    || reason == ReleaseReason.ORDER_CANCELED && "WAITING_INBOUND".equals(c.stockCommitmentStatusCd);
            if (!ok) throw new BusinessException(ErrorCode.COMMITMENT_MISMATCH,
                    "확보 상태 " + c.stockCommitmentStatusCd + "는 " + reason + "로 풀 수 없습니다.");
            int q = l.qty() == null ? c.remainingCommittedQty : l.qty();
            if (q < 1 || q > c.remainingCommittedQty)
                throw new BusinessException(ErrorCode.INVALID_REQUEST, "해제 수량 " + q + "이 남은 확보 수량 " + c.remainingCommittedQty + "을 넘습니다.");
            work.add(new Work(l, c, q));
        }
        if (work.isEmpty()) return;
        work.sort(Comparator.comparing((Work w) -> w.c().stockId).thenComparing(w -> w.c().stockCommitmentId));
        mapper.lockStocks(new TreeSet<>(work.stream().map(w -> w.c().stockId).toList()));
        boolean shortage = reason == ReleaseReason.OUT_OF_STOCK;
        Long admin = null;
        if (shortage) {   // 실사 조정 요청 관리자 = 결품을 등록한 관리자 (IC-521 A)
            var actor = ActorContext.current();
            if (actor.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "결품 실사 조정은 관리자만 등록합니다.");
            admin = Long.parseLong(actor.id());
        }
        Map<Long, int[]> deltaByStock = new TreeMap<>(); // [예약, 할당, 정상]
        for (Work w : work) {
            CommitmentRow c = w.c();
            if (mapper.release(new CommitmentChange(c.stockCommitmentId, c.stockCommitmentStatusCd, w.qty(), reason.name(), now)) == 0)
                throw new BusinessException(ErrorCode.COMMITMENT_CHANGED, "확보 " + c.stockCommitmentId + "이 다른 처리에서 바뀌었습니다.");
            int after = c.remainingCommittedQty - w.qty();
            CommitmentEventRow e = new CommitmentEventRow();
            e.stockCommitmentId = c.stockCommitmentId;
            e.eventKeyVal = w.line().eventKey();
            e.beforeStatusCd = c.stockCommitmentStatusCd;
            e.afterStatusCd = after == 0 ? "CLOSED" : c.stockCommitmentStatusCd;
            e.eventQty = w.qty();
            e.beforeRemainingCommittedQty = c.remainingCommittedQty;
            e.afterRemainingCommittedQty = after;
            e.releaseReasonCd = reason.name();
            if ("WAITING_INBOUND".equals(c.stockCommitmentStatusCd)) {
                // 입고 대기는 현재고 칸이 아니라 입고 예정 확보 수량에 잡혀 있다 (IC-362 B)
                e.fromInboundPlanId = c.inboundPlanId;
                mapper.insertEvent(e);
                if (mapper.subtractInboundCommitted(c.inboundPlanId, w.qty(), new com.shop.inventory.domain.AdjustStockRow()) == 0)
                    throw new BusinessException(ErrorCode.COMMITMENT_CHANGED, "입고 예정 " + c.inboundPlanId + "의 확보 수량이 맞지 않습니다.");
                holds.afterCancel(c.inboundPlanId, now);   // 고를 것이 없어진 도착분은 바로 팔 수 있게 (STB-109)
                continue;
            }
            mapper.insertEvent(e);
            int[] d = deltaByStock.computeIfAbsent(c.stockId, k -> new int[3]);
            if ("RESERVED".equals(c.stockCommitmentStatusCd)) d[0] -= w.qty(); else d[1] -= w.qty();
            if (shortage) d[2] -= w.qty();
        }
        deltaByStock.forEach((stockId, d) -> {
            StockChange ch = new StockChange(stockId, d[0], d[1], null, now);
            ch.normalDelta = d[2];
            mapper.updateStock(ch);
        });
        if (!shortage) return;
        // 현재고마다 현장 발견 예외 1건과 그 예외를 가리키는 실사 조정 원장 1행 (키 {결품 처리 키}:{현재고 ID}, IC-518 B)
        Map<String, LedgerRow> ledger = new LinkedHashMap<>();
        for (Work w : work) {
            long stockId = w.c().stockId;
            long exceptionId = fieldException(stockId, w.qty(), w.line().eventKey(), now);
            String key = w.line().eventKey() + ":" + stockId;
            Long requester = admin;
            LedgerRow r = ledger.computeIfAbsent(key, k -> {
                LedgerRow x = new LedgerRow();
                x.stockId = stockId;
                x.stockLedgerReasonCd = "STOCKTAKE_ADJUSTMENT";
                x.adjustmentDetailReasonCd = "PICK_SHORTAGE";
                x.ledgerKeyVal = k;
                x.businessDt = now.toLocalDate();
                x.stockExceptionId = exceptionId;
                x.requestedByAdminUserId = requester;
                x.approvalThresholdQty = props.stocktakeApprovalQty();   // 복사만, 승인 검사 없음 (IC-521 A, IM-97 A)
                return x;
            });
            r.normalDeltaQty -= w.qty();
        }
        for (LedgerRow r : ledger.values()) mapper.insertLedger(r);
    }

    /**
     * 결품을 현장 발견 예외로 남긴다 (IM-84 A, IC-518 B·IC-519 A: 결품 수량은 처리 내용 문장, 원본은 원장). 담당자가 다시 찾으면 초과 발견 조정(IC-522 A, 이번 범위 밖 IM-98 A).
     * 같은 현재고에 확인 중 현장 발견 행이 이미 있으면(UK_INV_STOCK_EXCEPTION_CHECKING) 그 행의 처리 내용에 덧붙인다. 원장이 가리킬 예외 ID를 돌려준다.
     */
    private long fieldException(long stockId, int qty, String key, LocalDateTime now) {
        String line = "결품 " + qty + "개 (" + key + ")";
        StockExceptionRow ex = mapper.lockCheckingFieldException(stockId);
        if (ex == null) {
            ex = new StockExceptionRow();
            ex.stockId = stockId;
            ex.detectedAt = now;
            ex.handlingCn = line;
            mapper.insertFieldException(ex);
            return ex.stockExceptionId;
        }
        String text = ex.handlingCn == null ? line : ex.handlingCn + "; " + line;
        ex.handlingCn = text.length() <= 667 ? text : text.substring(text.length() - 667);
        if (mapper.updateFieldException(ex) == 0)
            throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "재고 예외 " + ex.stockExceptionId + "이 다른 처리에서 바뀌었습니다.");
        return ex.stockExceptionId;
    }
}
