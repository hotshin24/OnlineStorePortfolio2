package com.shop.inventory.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.persistence.IdRow;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.InventoryPolicy;
import com.shop.inventory.domain.LedgerRow;
import com.shop.inventory.domain.StockChange;
import com.shop.inventory.domain.StockExceptionRow;
import com.shop.inventory.domain.TransferCommitment;
import com.shop.inventory.domain.TransferCommitmentChange;
import com.shop.inventory.domain.TransferEventRow;
import com.shop.inventory.domain.TransferPlanRow;
import com.shop.inventory.mapper.StockMapper;
import com.shop.inventory.mapper.TransferMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * 창고 이동 (구현 결정 IM-283 A~IM-292 A, 재고 정책명세 "창고 이동"·"입고 예정", IC-358 C·IC-359 A·IC-361 B·IC-362 B·IC-436 A·IC-438 B·IC-466 B·IC-471 A·IC-473 A·IC-476 A).
 * <ul>
 *   <li>이동 1건 = 도착 창고 행의 입고 예정(유형 TRANSFER) 1행. 출발은 한 번(원장 키 TRANSFER_OUT:{입고 예정 ID}:{현재고 ID}), 도착 검수는 여러 번(요청 키마다 1행).</li>
 *   <li>도착 기록과 주문 취소 결정은 따로다 (대기-58 B, 대기-61 A, STB-109). 도착은 언제나 그대로 적는다. 더 올 물건이 있는데 어떤 차례로도 취소를 피할 수 없으면,
 *       모자라는 만큼의 도착 양품을 "검수 대기"로 두고(팔리지 않음) 주문은 그대로 기다린다. 담당자가 나머지를 기다리거나 {@link #confirmShortage}로 취소를 확정한다.
 *       이동의 검수 대기 = 입고 − 검수 누계. 다음 도착, 정정, 확정, 접수 종료 때 다시 셈한다. 불량이나 출발 부족처럼 끝내 올 수 없는 수량도 저절로 풀지 않고 주문 담당의 확정을 기다린다(이동불량 B).</li>
 *   <li>출발: 부산 행의 결제 끝난 확보(할당)만 넘긴다(IM-292 A). 확보는 통째로만 넘기므로(활성 확보 UK, 전환 해제는 종결) 출발 수량 안에 들어가는 확보를
 *       출고 기한 → 확보 일시 순으로 고르고, 안 들어가면 건너뛴다(IM-285 A 반영 해석). 넘긴 확보는 도착 행의 입고 대기 대체 확보가 된다.</li>
 *   <li>도착 검수: 이동 입고 원장, 입고·검수 누계, 양품이 확보 전체를 채우면 실물 전환(입고 대기 → 할당, IM-286 A). 주문 취소는 만들지 않는다
 *       (취소 확정에서만 검수 양품 부족 해제·결품, IC-471 A, IM-288 A).</li>
 *   <li>접수 종료: 기다리는 주문이 모두 정해진 뒤에만. 종료 사유. 입고 = 출발이면 수량 정리까지 한 번에. 분실 정리는 따로 (IM-287 A).</li>
 *   <li>잠금 순서: 주문 → 출고 요청(배송 모듈) → 입고 예정 → 현재고 ID 순 → 확보 (DC-148 A, IC-503 A). 격리 READ COMMITTED (피킹 결품과 같은 이유: 잠근 뒤 읽기가 앞 트랜잭션 결과를 보게).</li>
 * </ul>
 * 권한·창고 범위는 컨트롤러가 검사한다 (IM-290 A).
 */
@Service
public class StockTransferService {

    private static final java.util.regex.Pattern UUID_RE = SetConversionService.UUID_RE;
    private static final Set<String> OPEN = Set.of("PLANNED", "PARTIALLY_RECEIVED");
    private static final Set<String> DELAY_REASONS = Set.of("PRODUCTION_DELAY", "CARGO_SHIPMENT_DELAY", "QUALITY_ISSUE", "OTHER");

    public record TransferView(long inboundPlanId, long skuId, long fromWarehouseId, long toWarehouseId, long fromStockId, long toStockId, int roundNo,
                               String statusCd, String closeReasonCd, LocalDate plannedDt, LocalDate initialPlannedDt, String delayReasonCd,
                               int plannedQty, int shippedQty, int receivedQty, int inspectedNormalQty, int inspectedDefectiveQty, int committedQty,
                               Integer canceledQty, Integer lostQty, LocalDateTime shippedAt, LocalDateTime arrivalDueAt, LocalDateTime closedAt,
                               LocalDateTime settledAt, long rowVer, int inspectionPendingQty, int shortageQty) {}

    public record Moved(long orderItemId, long fromCommitmentId, long replacementCommitmentId, int qty) {}

    public record Converted(long orderItemId, long stockCommitmentId, int qty) {}

    public record Short(long orderItemId, long stockCommitmentId, int qty, String eventKey) {}

    public record DispatchResult(TransferView transfer, long ledgerId, List<Moved> moved) {}

    public record ArrivalResult(TransferView transfer, long ledgerId, List<Converted> converted, List<Short> shortages, boolean replayed) {}

    /** 취소 확정이나 접수 종료를 하면 풀릴 주문과 바로 나갈 주문 (저장하지 않음). heldQty = 지금 검수 대기로 둔 수량 */
    public record ShortagePreview(int heldQty, int cancelQty, List<Allotted> cancels, List<Allotted> converts) {}

    public record Allotted(long orderItemId, long stockCommitmentId, int qty) {}

    public record ShortageResult(TransferView transfer, List<Converted> converted, List<Short> shortages) {}

    public record CloseResult(TransferView transfer, List<Converted> converted, List<Short> shortages) {}

    public record CorrectionResult(TransferView transfer, long reversalLedgerId, Long repostLedgerId, int normalDelta, int defectiveDelta) {}

    public record LossResult(TransferView transfer, long stockExceptionId, List<Long> ledgerIds) {}

    public record Detail(TransferView transfer, List<Map<String, Object>> ledgers, List<Map<String, Object>> events) {}

    private final TransferMapper mapper;
    private final StockMapper stocks;
    private final TransferOutcomeHandler outcome;
    private final InventoryPolicy props;
    private final Clock clock;
    private final StockRowService stockRows;
    private final TransferHolds holds;

    public StockTransferService(TransferMapper mapper, StockMapper stocks, TransferOutcomeHandler outcome, InventoryPolicy props, Clock clock,
                                StockRowService stockRows, TransferHolds holds) {
        this.holds = holds;
        this.stockRows = stockRows;
        this.mapper = mapper;
        this.stocks = stocks;
        this.outcome = outcome;
        this.props = props;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 등록·수정

    /** 등록 (IC-358 C): 도착 창고 행의 입고 예정, 차수 = 그 행의 마지막 + 1, 담당 = 등록한 관리자 (IC-446 A) */
    @Transactional
    public TransferView register(long skuId, long fromWarehouseId, long toWarehouseId, int plannedQty, LocalDate plannedDt) {
        long admin = requireAdmin();
        if (fromWarehouseId == toWarehouseId) throw invalid("출발 창고와 도착 창고가 같습니다.");
        if (plannedQty < 1 || plannedQty > 100_000) throw invalid("예정 수량은 1~100000입니다.");
        if (plannedDt == null) throw invalid("예정일을 넣어야 합니다.");
        for (long w : List.of(fromWarehouseId, toWarehouseId)) {
            Map<String, Object> wh = mapper.findWarehouse(w);
            if (wh == null || !"Y".equals(wh.get("USE_YN")) || wh.get("DELETED_AT") != null) throw invalid("사용 중인 창고가 아닙니다: " + w);
        }
        Long from = stocks.findStockId(skuId, fromWarehouseId);
        Long to = from == null ? null : stockRows.ensure(skuId, toWarehouseId);   // 도착 쪽 행이 빠졌으면 만든다 (구현 IM-620 A)
        if (from == null || to == null)
            throw new BusinessException(ErrorCode.TRANSFER_STOCK_ROW_MISSING, "출발 창고에 SKU " + skuId + "의 현재고 행이 없습니다.");
        LocalDateTime now = now();
        stocks.lockStocks(new TreeSet<>(List.of(from, to)));
        if (mapper.existsOpenTransfer(to, from))
            throw new BusinessException(ErrorCode.TRANSFER_DUPLICATE, "같은 경로에 아직 출발하지 않은 이동이 있습니다.");
        TransferPlanRow p = new TransferPlanRow();
        p.stockId = to;
        p.fromStockId = from;
        p.skuId = skuId;
        p.inboundRoundSn = mapper.maxRoundNo(to) + 1;
        p.plannedDt = plannedDt;
        p.plannedQty = plannedQty;
        p.ownerAdminUserId = admin;
        p.ownerAssignedAt = now;
        mapper.insertPlan(p);
        return view(mapper.findPlan(p.inboundPlanId));
    }

    /** 수정: 출발 전만 예정 수량·예정일. 처음 예정일보다 늦추면 지연 사유 필수 (CK_INV_INBOUND_PLAN_DELAY_REASON, IC-441 A). 읽은 행 버전 조건 (IC-445 A) */
    @Transactional
    public TransferView edit(long id, int plannedQty, LocalDate plannedDt, String delayReasonCd, long rowVer) {
        requireAdmin();
        TransferPlanRow p = locked(id);
        if (!"PLANNED".equals(p.inboundPlanStatusCd) || p.transferShippedQty > 0)
            throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "출발 전 이동만 고칠 수 있습니다.");
        if (plannedQty < 1 || plannedQty > 100_000 || plannedDt == null) throw invalid("예정 수량 1~100000과 예정일이 필요합니다.");
        if (delayReasonCd != null && !DELAY_REASONS.contains(delayReasonCd)) throw invalid("지연 사유 값이 아닙니다: " + delayReasonCd);
        if (plannedDt.isAfter(p.initialPlannedDt) && delayReasonCd == null) throw invalid("처음 예정일보다 늦추면 지연 사유가 필요합니다.");
        p.plannedQty = plannedQty;
        p.plannedDt = plannedDt;
        p.delayReasonCd = delayReasonCd;
        p.expectRowVer = rowVer;
        if (mapper.updatePlanEdit(p) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "이동이 다른 처리에서 바뀌었습니다.");
        return view(mapper.findPlan(id));
    }

    // ---------------------------------------------------------------- 출발

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DispatchResult dispatch(long id, int shippedQty) {
        requireAdmin();
        TransferPlanRow p0 = found(id);
        List<TransferCommitment> candidates = mapper.findMovable(p0.fromStockId);
        outcome.lock(orderItemIds(candidates));
        TransferPlanRow p = locked(id);
        if (!"PLANNED".equals(p.inboundPlanStatusCd) || p.transferShippedQty > 0)
            throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "이미 출발했거나 닫힌 이동입니다.");
        if (shippedQty < 1 || shippedQty > p.plannedQty) throw invalid("출발 수량은 1~예정 수량 " + p.plannedQty + "입니다.");
        LocalDateTime now = now();
        stocks.lockStocks(new TreeSet<>(List.of(p.fromStockId, p.stockId)));
        List<TransferCommitment> locked = candidates.isEmpty() ? List.of() : mapper.lockCommitments(ids(candidates)).stream()
                .filter(c -> "ALLOCATED".equals(c.stockCommitmentStatusCd) && c.stockId == p.fromStockId && c.orderItemId != null).toList();

        // 넘길 확보: 출고 기한 → 확보 일시 순, 출발 수량 안에 통째로 들어가는 것만 (IM-285 A, IM-292 A)
        List<TransferCommitment> pick = new ArrayList<>();
        int left = shippedQty;
        for (TransferCommitment c : prioritized(locked)) {
            if (c.remainingCommittedQty <= left) { pick.add(c); left -= c.remainingCommittedQty; }
        }
        int moved = shippedQty - left;
        IdRow audit = new IdRow(p.fromStockId);
        if (mapper.transferOutStock(p.fromStockId, shippedQty, moved, now, audit) == 0)
            throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "출발 창고 판매 가능 수량이 출발 수량보다 적습니다.");
        LedgerRow out = new LedgerRow();
        out.stockId = p.fromStockId;
        out.stockLedgerReasonCd = "TRANSFER_OUT";
        out.ledgerKeyVal = "TRANSFER_OUT:" + id + ":" + p.fromStockId;
        out.businessDt = now.toLocalDate();
        out.normalDeltaQty = -shippedQty;
        out.transferInboundPlanId = id;
        stocks.insertLedger(out);

        List<Moved> result = new ArrayList<>();
        for (TransferCommitment c : pick) {
            // 원래 확보를 먼저 종결해야 대체 확보를 넣을 수 있다 (주문 상품당 진행 중 확보 하나, UK_INV_STOCK_COMMITMENT_ACTIVE_ORDER_ITEM)
            TransferCommitmentChange x = new TransferCommitmentChange();
            x.stockCommitmentId = c.stockCommitmentId;
            x.qty = c.remainingCommittedQty;
            x.now = now;
            if (mapper.closeByTransfer(x) == 0)
                throw new BusinessException(ErrorCode.COMMITMENT_CHANGED, "확보 " + c.stockCommitmentId + "이 다른 처리에서 바뀌었습니다.");
            TransferCommitmentChange w = new TransferCommitmentChange();
            w.stockId = p.stockId;
            w.orderItemId = c.orderItemId;
            w.inboundPlanId = id;
            w.qty = c.remainingCommittedQty;
            w.now = now;
            mapper.insertWaiting(w);
            TransferEventRow e = event(c.stockCommitmentId, "RELEASE", "TRANSFER:" + id, "ALLOCATED", "CLOSED", c.remainingCommittedQty, c.remainingCommittedQty, 0);
            e.releaseReasonCd = "WAREHOUSE_TRANSFER";
            e.relatedStockCommitmentId = w.stockCommitmentId;
            mapper.insertEvent(e);
            result.add(new Moved(c.orderItemId, c.stockCommitmentId, w.stockCommitmentId, c.remainingCommittedQty));
        }
        p.transferShippedQty = shippedQty;
        p.committedDelta = moved;
        p.transferArrivalDueAt = now.plusHours(props.transferArrivalDueHours());   // 출발 일시 + 정책값 (IC-438 B, IM-289 A)
        if (mapper.updatePlanDispatch(p) == 0) throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "이동이 다른 처리에서 바뀌었습니다.");
        return new DispatchResult(view(mapper.findPlan(id)), out.stockLedgerId, result);
    }

    // ---------------------------------------------------------------- 도착 검수

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ArrivalResult arrive(long id, int good, int defective, String requestKey) {
        requireAdmin();
        String key = requireKey(requestKey);
        if (good < 0 || defective < 0 || good + defective < 1 || good + defective > 100_000) throw invalid("양품·불량 수는 0 이상이고 합계 1 이상입니다.");
        TransferPlanRow p0 = found(id);
        String ledgerKey = "TRANSFER_IN:" + key + ":" + p0.stockId;
        LedgerRow done = mapper.findLedgerByKey(ledgerKey);
        if (done != null) return replay(id, good, defective, done);
        List<TransferCommitment> waiting0 = mapper.findWaiting(id);
        outcome.lock(orderItemIds(waiting0));
        TransferPlanRow p = locked(id);
        done = mapper.findLedgerByKey(ledgerKey);
        if (done != null) return replay(id, good, defective, done);
        if (!OPEN.contains(p.inboundPlanStatusCd) || p.transferShippedQty == 0)
            throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "출발했고 닫히지 않은 이동만 도착을 받습니다.");
        int lost = p.transferLostQty == null ? 0 : p.transferLostQty;
        if (p.receivedQty + good + defective + lost > p.transferShippedQty)
            throw new BusinessException(ErrorCode.TRANSFER_QTY_EXCEEDED, "입고 " + (p.receivedQty + good + defective) + "이 출발 수량 " + p.transferShippedQty + "을 넘습니다.",
                    Map.of("availableQty", p.transferShippedQty - lost - p.receivedQty));
        LocalDateTime now = now();
        stocks.lockStocks(List.of(p.stockId));

        // 도착한 양품을 주문에 나눈다 (IM-286 A, STB-104, STB-109). 불량으로 끝내 모자라도 여기서는 취소하지 않고, 주문 담당이 정할 때까지 기다리는 주문 몫을 검수 대기로 둔다 (이동불량 B)
        List<TransferCommitment> waiting = lockedWaiting(id, waiting0);
        int held = TransferHolds.held(p), capacity = p.transferShippedQty - lost - (p.receivedQty + good + defective);
        List<Share> shares = share(prioritized(waiting), freeNormal(p) + held + good, capacity, urgent(waiting, p, now.toLocalDate()), true);
        int converting = shares.stream().mapToInt(x -> x.convert).sum();
        int hold = Math.min(Math.max(waiting(shares) - capacity, 0), freeNormal(p) + held + good - converting);

        int here = Math.min(Math.max(hold - held, 0), good);
        LedgerRow in = TransferHolds.arrivalLedger(p, ledgerKey, good - here, here, defective, now, null);
        stocks.insertLedger(in);
        holds.moveHold(p, hold, now, "창고 이동 " + id + " 도착 " + (good + defective) + "장: 기다리는 주문 몫 다시 나눔");
        mapper.transferInStock(p.stockId, held + good - hold, hold - held, defective, now, new IdRow(p.stockId));
        List<Converted> converted = convert(p, shares, String.valueOf(in.stockLedgerId), now);
        if (mapper.updatePlanArrival(id, good + defective, held + good - hold, defective, -moved(converted, List.of()), now, new IdRow(id)) == 0)
            throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "이동이 다른 처리에서 바뀌었습니다.");
        outcome.stockSecured(converted.stream().map(Converted::orderItemId).toList(), now);
        return new ArrivalResult(view(mapper.findPlan(id)), in.stockLedgerId, converted, List.of(), false);
    }

    // ---------------------------------------------------------------- 도착 수량 정정

    /**
     * 도착 수량 정정 (재고 IC-474 A, IC-482 A, 구현 IM-895 A). 도착 검수 원장 1행을 되돌리고(REVERSAL:) 올바른 수량으로 다시 넣는다(REPOST:).
     * 출발 수량은 고치지 않는다(틀렸으면 실사 조정). 입고 예정을 먼저 잠그고 현재고, 입고·검수 누계와 정리 전 종료 사유를 한 문장으로 고친다.
     * 막는 것: 수량 정리를 마친 이동(실사 조정으로), 이미 주문에 전환한 양품보다 적게, 판매 가능 수량보다 많이 줄이기, 입고 + 분실 > 출발, 입고 누계 0.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CorrectionResult correctArrival(long id, long ledgerId, int good, int defective, String note) {
        requireAdmin();
        String n = note == null ? "" : note.strip();
        if (n.isEmpty() || n.length() > 334) throw invalid("정정 사유는 1~334자입니다.");
        if (good < 0 || defective < 0 || good + defective > 100_000) throw invalid("양품·불량 수는 0 이상입니다.");
        found(id);
        outcome.lock(orderItemIds(mapper.findWaiting(id)));   // 기다리는 주문 먼저: 고객 취소(주문 → 현재고 → 입고 예정)와 엇갈리지 않게 (STB-50, 도착 처리와 같은 순서)
        TransferPlanRow p = locked(id);
        if (p.qtySettledAt != null)
            throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "수량 정리를 마친 이동은 도착 수량을 고치지 않습니다. 차이는 실사 조정으로 맞춥니다.");
        if (!"PARTIALLY_RECEIVED".equals(p.inboundPlanStatusCd) && !"COMPLETED".equals(p.inboundPlanStatusCd))
            throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "도착을 받은 이동만 고칩니다.");
        LedgerRow live = mapper.findLiveArrivalLedger(id, ledgerId);
        if (live == null) throw invalid("이 이동의 살아 있는 도착 원장이 아닙니다: " + ledgerId);
        int dN = good - live.normalDeltaQty - live.inspectionPendingDeltaQty, dD = defective - live.defectiveDeltaQty;
        if (dN == 0 && dD == 0) throw invalid("바뀐 수량이 없습니다.");
        int lost = p.transferLostQty == null ? 0 : p.transferLostQty;
        int received = p.receivedQty + dN + dD;
        if (received < 1) throw invalid("정정 뒤 입고 누계가 1 이상이어야 합니다. 도착을 잘못 넣었으면 실사 조정으로 맞춥니다.");
        if (received + lost > p.transferShippedQty)
            throw new BusinessException(ErrorCode.TRANSFER_QTY_EXCEEDED, "입고 " + received + "이 출발 수량 " + p.transferShippedQty + "을 넘습니다.");
        int converted = mapper.sumConverted(id), held = TransferHolds.held(p);
        if (p.inspectedNormalQty + held + dN < converted)
            throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "이미 주문에 넘긴 양품 " + converted + "개보다 적게 고칠 수 없습니다.");
        LocalDateTime now = now();
        stocks.lockStocks(List.of(p.stockId));
        // 기다리는 확보가 더 올 수량을 넘으면 그만큼을 검수 대기로 둔다 (STB-109). 불량으로 고쳐 양품이 모자라면 모자란 채로 주문 담당의 결정을 기다린다 (이동불량 B)
        int capacity = p.transferShippedQty - lost - received, free = freeNormal(p) + held + dN;
        if (free < 0) throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "도착 창고의 판매 가능 수량보다 많이 줄일 수 없습니다.");
        int hold = Math.min(Math.max(p.committedQty - capacity, 0), free);
        if (mapper.correctTransferStock(p.stockId, held + dN - hold, hold - held, dD, now, new IdRow(p.stockId)) == 0)
            throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "도착 창고의 판매 가능 수량(또는 불량 수량)보다 많이 줄일 수 없습니다.");
        int here = Math.min(Math.max(hold - (held - live.inspectionPendingDeltaQty), 0), good);
        LedgerRow[] w = holds.repost(p, live, good - here, here, defective, now, n);
        holds.moveHold(p, hold, now, n);
        if (mapper.correctPlanArrival(id, dN + dD, held + dN - hold, dD, now, new IdRow(id)) == 0)
            throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "이동이 다른 처리에서 바뀌었습니다.");
        return new CorrectionResult(view(mapper.findPlan(id)), w[0].stockLedgerId, w[1] == null ? null : w[1].stockLedgerId, dN, dD);
    }

    // ---------------------------------------------------------------- 검수 대기로 둔 도착분 (STB-109)

    /** 이 이동으로 들어온 정상 가운데 아직 주문에 넘기지 않았고 팔리지도 않은 수량. 현재고를 잠근 뒤 읽는다 */
    private int freeNormal(TransferPlanRow p) {
        return Math.max(Math.min(p.inspectedNormalQty - mapper.sumConverted(p.inboundPlanId), mapper.sellableQty(p.stockId)), 0);
    }

    private List<TransferCommitment> lockedWaiting(long id, List<TransferCommitment> seen) {
        return seen.isEmpty() ? List.of() : mapper.lockCommitments(ids(seen)).stream()
                .filter(c -> "WAITING_INBOUND".equals(c.stockCommitmentStatusCd) && Objects.equals(c.inboundPlanId, id)).toList();
    }

    private static int moved(List<Converted> converted, List<Short> shortages) {
        return converted.stream().mapToInt(Converted::qty).sum() + shortages.stream().mapToInt(Short::qty).sum();
    }

    /** 취소 확정(closing = false)이나 접수 종료(true)를 지금 하면 어떻게 나뉘는지. 저장하지 않는다 */
    @Transactional(readOnly = true)
    public ShortagePreview previewShortage(long id, boolean closing) {
        TransferPlanRow p = found(id);
        if (!OPEN.contains(p.inboundPlanStatusCd) || p.transferShippedQty == 0) throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "출발했고 닫히지 않은 이동만 정합니다.");
        List<Share> shares = decide(p, mapper.findWaiting(id), closing, now().toLocalDate());
        List<Allotted> cancels = new ArrayList<>(), converts = new ArrayList<>();
        for (Share x : shares) {
            if (x.release > 0) cancels.add(new Allotted(x.commitment.orderItemId, x.commitment.stockCommitmentId, x.release));
            if (x.convert > 0) converts.add(new Allotted(x.commitment.orderItemId, x.commitment.stockCommitmentId, x.convert));
        }
        return new ShortagePreview(TransferHolds.held(p), cancels.stream().mapToInt(Allotted::qty).sum(), cancels, converts);
    }

    /** 이 관리자가 취소를 확정할 수 없는 까닭. 확정할 수 있으면 null */
    @Transactional(readOnly = true)
    public String confirmBlockedReason(long id, long adminUserId) {
        return mapper.wroteArrival(id, String.valueOf(adminUserId)) ? "도착을 적은 관리자는 주문 취소를 확정할 수 없습니다. 다른 담당자가 확정해 주세요." : null;
    }

    /** 주문 상품의 출고 기한 (화면용) */
    @Transactional(readOnly = true)
    public Map<Long, LocalDate> shipDueDates(List<Long> orderItemIds) {
        return orderItemIds.isEmpty() ? Map.of() : outcome.dueDates(orderItemIds);
    }

    private List<Share> decide(TransferPlanRow p, List<TransferCommitment> waiting, boolean closing, LocalDate today) {
        int lost = p.transferLostQty == null ? 0 : p.transferLostQty;
        return share(prioritized(waiting), freeNormal(p) + TransferHolds.held(p), closing ? 0 : p.transferShippedQty - lost - p.receivedQty, closing ? Set.of() : urgent(waiting, p, today), false);
    }

    /**
     * 주문 담당의 취소 확정 (대기-58 B, 이동불량 B, STB-109): 검수 대기로 둔 물건을 정상으로 바꿔 주문에 나누고, 채우지 못하는 만큼만 취소·환불한다.
     * closing이면 나머지가 더 오지 않는다고 보고 센다. 도착을 적거나 정정한 관리자는 확정하지 못한다(입고 기록과 취소 결정을 나눔).
     * 화면에서 본 취소 수량이 지금과 다르면(그 사이 고객이 취소했거나 더 도착함) 아무것도 하지 않고 409와 지금 수량을 돌려준다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ShortageResult confirmShortage(long id, int cancelQty, boolean closing, String reason) {
        long admin = requireAdmin();
        String note = reason == null ? "" : reason.strip();
        if (note.isEmpty() || note.length() > 334) throw invalid("사유는 1~334자입니다.");
        found(id);
        List<TransferCommitment> waiting0 = mapper.findWaiting(id);
        outcome.lock(orderItemIds(waiting0));
        TransferPlanRow p = locked(id);
        if (!OPEN.contains(p.inboundPlanStatusCd) || p.transferShippedQty == 0) throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "출발했고 닫히지 않은 이동만 정합니다.");
        String blocked = confirmBlockedReason(id, admin);
        if (blocked != null) throw new BusinessException(ErrorCode.TRANSFER_SHORTAGE_SELF_CONFIRM, blocked);
        LocalDateTime now = now();
        stocks.lockStocks(List.of(p.stockId));
        int held = TransferHolds.held(p);
        List<Share> shares = decide(p, lockedWaiting(id, waiting0), closing, now.toLocalDate());
        int cancel = shares.stream().mapToInt(x -> x.release).sum();
        if (held == 0 && cancel == 0) throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "정할 부족 수량이 없습니다.");
        if (cancel != cancelQty)
            throw new BusinessException(ErrorCode.TRANSFER_SHORTAGE_UNCONFIRMED, "그 사이 바뀌어 지금 취소될 수량은 " + cancel + "장입니다. 다시 보고 정해 주세요.", Map.of("cancelQty", cancel));
        String suffix = "CONFIRM:" + now.format(java.time.format.DateTimeFormatter.ofPattern("yyMMddHHmmssSSSSSS"));
        if (held > 0) {
            holds.moveHold(p, 0, now, note);
            if (mapper.correctTransferStock(p.stockId, held, -held, 0, now, new IdRow(p.stockId)) == 0)
                throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "도착 창고 수량이 바뀌었습니다.");
        }
        List<Short> shortages = releaseShort(id, shares, suffix, now);
        List<Converted> converted = convert(p, shares, suffix, now);
        if (mapper.releaseHold(id, held, -moved(converted, shortages), now, new IdRow(id)) == 0)
            throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "이동이 다른 처리에서 바뀌었습니다.");
        outcome.stockSecured(converted.stream().map(Converted::orderItemId).toList(), now);
        return new ShortageResult(view(mapper.findPlan(id)), converted, shortages);
    }

    // ---------------------------------------------------------------- 고객 취소 뒤 다시 나누기 (STB-146)

    /** 함께 기다리는 확보: 이동과 주문 상품 */
    public record Waiting(long inboundPlanId, long orderItemId) {}

    /** 이 주문 상품들을 취소하면 다시 나눌 이동과, 그 이동을 기다리는 주문 상품 전부. 잠그지 않고 읽으므로 부르는 쪽이 주문을 잠근 뒤 다시 읽어 견준다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Waiting> waitingWith(Collection<Long> orderItemIds) {
        return orderItemIds.isEmpty() ? List.of() : mapper.findWaitingOnHeld(orderItemIds).stream().map(c -> new Waiting(c.inboundPlanId, c.orderItemId)).toList();
    }

    /**
     * 기다리던 주문이 취소된 뒤, 검수 대기로 둔 양품을 남은 주문에 도착 때와 같은 규칙으로 다시 나눈다 (IC-471 A, 대기-31 B, 대기-58 B).
     * 채울 수 있게 된 주문은 할당하고 출고 요청의 재고 대기를 푼다. 여전히 모자란 주문은 취소하지 않고 그대로 기다린다.
     * 부르는 쪽은 {@link #waitingWith}가 준 주문 행과 출고 요청, 도착 창고 현재고를 이미 잠갔어야 한다. 회원 행을 가리키는 행은 넣지 않아 회원은 잠그지 않는다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reassignAfterCancel(Collection<Long> inboundPlanIds) {
        LocalDateTime now = now();
        for (Long id : new TreeSet<>(inboundPlanIds)) {
            TransferPlanRow p = locked(id);
            int held = TransferHolds.held(p);
            if (!OPEN.contains(p.inboundPlanStatusCd)) continue;   // 검수 대기가 이미 모두 정상으로 돌아갔어도, 그 양품으로 채울 주문이 있는지 본다
            int lost = p.transferLostQty == null ? 0 : p.transferLostQty, capacity = p.transferShippedQty - lost - p.receivedQty;
            List<TransferCommitment> waiting = lockedWaiting(id, mapper.findWaiting(id));
            int goods = freeNormal(p) + held;
            List<Share> shares = share(prioritized(waiting), goods, capacity, urgent(waiting, p, now.toLocalDate()), true);
            int converting = shares.stream().mapToInt(x -> x.convert).sum();
            if (converting == 0) continue;
            int hold = Math.min(Math.max(waiting(shares) - capacity, 0), goods - converting);
            holds.moveHold(p, hold, now, "기다리던 주문이 취소되어 남은 주문에 다시 나눔");
            if (mapper.correctTransferStock(p.stockId, held - hold, hold - held, 0, now, new IdRow(p.stockId)) == 0)
                throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "도착 창고 수량이 바뀌었습니다.");
            List<Converted> converted = convert(p, shares, "CANCEL", now);
            if (mapper.reassignPlan(id, held - hold, -moved(converted, List.of()), now, new IdRow(id)) == 0)
                throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "이동이 다른 처리에서 바뀌었습니다.");
            outcome.stockSecured(converted.stream().map(Converted::orderItemId).toList(), now);
        }
    }

    // ---------------------------------------------------------------- 접수 종료

    /**
     * 취소될 주문이 남아 있으면 닫지 않는다. 주문 담당이 먼저 confirmShortage(closing)로 확정한다 (이동불량 B, STB-109). 409에 지금 수량을 준다.
     * 접수 종료 (IM-287 A ①): 남은 양품만큼 주문에 넘기고 상태·종료 사유(IC-435 A, IC-477 A)를 정한다. 출발 전이면 등록 취소(입고 계획 철회).
     * 입고 = 출발이면 수량 정리까지 한 번에(취소 = 예정 − 출발, 분실 0). 아니면 분실 정리를 기다린다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CloseResult close(long id) {
        requireAdmin();
        TransferPlanRow p0 = found(id);
        List<TransferCommitment> waiting0 = mapper.findWaiting(id);
        outcome.lock(orderItemIds(waiting0));
        TransferPlanRow p = locked(id);
        if (!OPEN.contains(p.inboundPlanStatusCd)) throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "이미 닫힌 이동입니다.");
        LocalDateTime now = now();
        List<TransferCommitment> waiting = lockedWaiting(id, waiting0);
        // 검수 대기로 둔 것을 정상으로 돌리고(STB-109), 남은 양품이 있으면 주문에 넘긴다. 더 올 수량은 0
        stocks.lockStocks(List.of(p.stockId));
        List<Share> shares = decide(p, waiting, true, now.toLocalDate());
        int cancel = shares.stream().mapToInt(x -> x.release).sum();
        if (cancel > 0)
            throw new BusinessException(ErrorCode.TRANSFER_SHORTAGE_UNCONFIRMED, "지금 닫으면 주문 " + cancel + "장을 채울 수 없습니다. 주문 담당이 취소를 확정한 뒤 닫아 주세요.", Map.of("cancelQty", cancel));
        int held = TransferHolds.held(p);
        if (held > 0) {
            holds.moveHold(p, 0, now, "창고 이동 " + id + " 접수 종료");
            if (mapper.correctTransferStock(p.stockId, held, -held, 0, now, new IdRow(p.stockId)) == 0)
                throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "도착 창고 수량이 바뀌었습니다.");
            p.inspectedNormalDelta = held;
        }
        List<Converted> converted = convert(p, shares, "CLOSE", now);
        boolean received = p.receivedQty > 0;
        p.inboundPlanStatusCd = received ? "COMPLETED" : "CANCELED";
        p.inboundPlanCloseReasonCd = !received ? "PLAN_REVOKED" : p.receivedQty == p.transferShippedQty ? "FULL_RECEIPT" : "TRANSFER_SHORTAGE";
        p.closedAt = now;
        p.committedDelta = -moved(converted, List.of());
        if (p.receivedQty == p.transferShippedQty) {   // 출발 전 취소 포함: 분실 없음
            p.unreceivedCanceledQty = p.plannedQty - p.transferShippedQty;
            p.rolledOverQty = 0;
            p.transferLostQty = 0;
            p.qtySettledAt = now;
        }
        if (mapper.updatePlanClose(p) == 0) throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "이동이 다른 처리에서 바뀌었습니다.");
        outcome.stockSecured(converted.stream().map(Converted::orderItemId).toList(), now);
        return new CloseResult(view(mapper.findPlan(id)), converted, List.of());
    }

    // ---------------------------------------------------------------- 분실 정리

    /**
     * 분실 정리 (IM-287 A ②, IC-361 B·IC-362 B·IC-436 A): 분실 = 출발 − 입고. 도착 행에 현장 발견 예외(조정 완료) 1건과 원장 2행
     * (이동 입고 +n 분실 정리 행, 실사 조정 −n 세부 사유 TRANSFER_LOSS)을 남기고 분실 확정·취소·정리 완료 일시를 채운다. 실물은 그대로다.
     * 분실이 실사 조정 승인 기준 수량을 넘으면 승인 관리자가 필요하다(CK_INV_STOCK_LEDGER_APPROVAL_THRESHOLD, 자기 승인 금지). 그때는 승인 관리자가 요청 관리자를 지정해 넣는다 (구현 IM-310 A).
     */
    @Transactional
    public LossResult settleLoss(long id, String reason) {
        return settleLoss(id, reason, null);
    }

    /** 분실이 승인 기준을 넘으면 승인 관리자가 요청 관리자를 지정해 넣는다 (구현 IM-310 A, IM-303 A와 같은 규칙) */
    @Transactional
    public LossResult settleLoss(long id, String reason, Long requestedByAdminUserId) {
        long caller = requireAdmin();
        String note = reason == null ? "" : reason.trim();
        if (note.isEmpty() || note.length() > 334) throw invalid("분실 정리 사유는 1~334자입니다.");
        TransferPlanRow p = locked(id);
        if (OPEN.contains(p.inboundPlanStatusCd) || p.qtySettledAt != null)
            throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "접수를 닫았고 아직 정리하지 않은 이동만 분실을 정리합니다.");
        int lost = p.transferShippedQty - p.receivedQty;
        if (lost < 1) throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "분실할 수량이 없습니다.");
        Signers who = Signers.resolve(caller, requestedByAdminUserId, lost > props.stocktakeApprovalQty(), ErrorCode.TRANSFER_LOSS_APPROVAL_REQUIRED,
                "실사 조정 승인 기준 " + props.stocktakeApprovalQty() + "개를 넘는 분실 " + lost + "개 정리");
        long admin = who.requester();
        LocalDateTime now = now();
        stocks.lockStocks(List.of(p.stockId));
        StockExceptionRow ex = new StockExceptionRow();
        ex.stockId = p.stockId;
        ex.detectedAt = now;
        ex.handlingCn = cut("창고 이동 " + id + " 출발 " + p.transferShippedQty + ", 도착 " + p.receivedQty + ". 분실 " + lost + " 정리: " + note, 667);
        ex.processedByAdminUserId = admin;
        mapper.insertAdjustedException(ex);
        LedgerRow in = new LedgerRow();
        in.stockId = p.stockId;
        in.stockLedgerReasonCd = "TRANSFER_IN";
        in.ledgerKeyVal = "TRANSFER_IN:EXC:" + ex.stockExceptionId + ":" + p.stockId;
        in.businessDt = now.toLocalDate();
        in.normalDeltaQty = lost;
        in.stockExceptionId = ex.stockExceptionId;
        in.inboundPlanId = id;
        stocks.insertLedger(in);
        LedgerRow adj = new LedgerRow();
        adj.stockId = p.stockId;
        adj.stockLedgerReasonCd = "STOCKTAKE_ADJUSTMENT";
        adj.adjustmentDetailReasonCd = "TRANSFER_LOSS";
        adj.ledgerKeyVal = "STOCKTAKE_ADJUSTMENT:EXC:" + ex.stockExceptionId + ":" + p.stockId;
        adj.businessDt = now.toLocalDate();
        adj.normalDeltaQty = -lost;
        adj.stockExceptionId = ex.stockExceptionId;
        adj.requestedByAdminUserId = admin;
        adj.approvedByAdminUserId = who.approver();
        adj.approvalThresholdQty = props.stocktakeApprovalQty();
        adj.reasonNoteCn = note;
        stocks.insertLedger(adj);
        p.transferLostQty = lost;
        p.unreceivedCanceledQty = p.plannedQty - p.transferShippedQty;
        p.qtySettledAt = now;
        if (mapper.updatePlanSettle(p) == 0) throw new BusinessException(ErrorCode.TRANSFER_STATE_CONFLICT, "이동이 다른 처리에서 바뀌었습니다.");
        return new LossResult(view(mapper.findPlan(id)), ex.stockExceptionId, List.of(in.stockLedgerId, adj.stockLedgerId));
    }

    // ---------------------------------------------------------------- 조회

    @Transactional(readOnly = true)
    public Detail detail(long id) {
        return new Detail(view(found(id)), mapper.ledgersOf(id), mapper.eventsOf(id));
    }

    /** 컨트롤러 범위 검사용 (출발 창고, 도착 창고) */
    @Transactional(readOnly = true)
    public long[] warehousesOf(long id) {
        TransferPlanRow p = found(id);
        return new long[]{p.fromWarehouseId, p.toWarehouseId};
    }

    // ---------------------------------------------------------------- 도우미

    /** 검수 결과를 확보 하나에 나눈 몫: 공급 곤란으로 풀 수량, 실물로 바꿀 수량, 그 확보 차례에 남아 있던 양품 */
    static final class Share {
        final TransferCommitment commitment;
        int release, convert, normalLeft;

        Share(TransferCommitment commitment) {
            this.commitment = commitment;
        }

        int waiting() {
            return commitment.remainingCommittedQty - release - convert;
        }
    }

    /**
     * 검수 결과 나누기 (IC-471 A, IC-473 A). 줄은 출고 기한이 이른 순이고, 확보 하나는 나눠 바꿀 수 없다(대상마다 진행 중 확보 1행, 실물 전환은 남은 수량 전체).
     * ① 기다리는 수량이 양품 + 더 올 수량을 넘으면 넘는 만큼 뒤에서부터 푼다 (정말 모자란 수량).
     * ② 아무도 취소되지 않는 차례가 있으면 그 차례로 바꾼다 (대기-31 B, STB-104). 여럿이면 기한이 이른 주문을 먼저. 나머지를 기다리다 기한을 넘길 주문은 뒤로 미루지 않는다.
     *    없으면 앞에서부터 양품에 통째로 들어가는 확보를 바꾼다.
     * ③ ②로도 양품이 남았는데 어느 확보에도 모자라 기다리는 수량이 더 올 수량을 넘으면(CK_INV_INBOUND_PLAN_TRANSFER_COMMITTED가 막음) 푸는 수량이 적은 쪽을 고른다:
     *    한 확보를 남은 양품에 맞춰 줄여 바꾸거나, 넘는 만큼만 풀고 계속 기다리거나. 같으면 바로 보낼 수 있는 앞쪽.
     *
     * hold이면 아무것도 풀지 않는다(STB-109, 이동불량 B). ①에서 모자란 몫이 걸린 확보는 바꾸지도 않고 기다리게 두고, 부르는 쪽이 기다리는 수량 − 더 올 수량만큼(남은 양품 안에서)을 검수 대기로 둔다.
     *
     * @param normal   아직 주문에 넘기지 않은 검수 양품
     * @param capacity 더 올 수량 (접수 종료면 0)
     * @param urgent   나머지를 기다리면 출고 기한을 넘기는 확보 ID
     */
    static List<Share> share(List<TransferCommitment> order, int normal, int capacity, Set<Long> urgent) {
        return share(order, normal, capacity, urgent, false);
    }

    static List<Share> share(List<TransferCommitment> order, int normal, int capacity, Set<Long> urgent, boolean hold) {
        List<Share> out = order.stream().map(Share::new).toList();
        releaseBack(out, waiting(out) - normal - capacity);
        List<Share> first = withoutCancel(out, normal, capacity, urgent);
        int left = normal;
        for (Share x : first == null ? out : first) {
            if (x.waiting() > left || hold && x.release > 0) continue;
            left -= x.waiting();
            x.convert = x.waiting();
        }
        int over = hold ? 0 : waiting(out) - capacity;
        if (over > 0) {
            Share small = null;
            for (Share x : out) if (x.waiting() > 0 && (small == null || x.waiting() <= small.waiting())) small = x;
            int cut = small.waiting() - left;
            if (cut <= over) {
                small.release += cut;
                small.convert = left;
            } else releaseBack(out, over);
        }
        int n = normal;
        for (Share x : out) {
            if (hold) x.release = 0;
            x.normalLeft = n;
            n -= x.convert;
        }
        return out;
    }

    /**
     * 지금 바꿀 확보의 묶음: 합이 양품을 넘지 않고, 남는 확보가 더 올 수량을 넘지 않는다. 그런 묶음이 없으면 null.
     * 급한 확보 가운데 기한 순으로 양품에 들어가는 것은 반드시 넣고, 나머지는 기한 순으로 넣을 수 있으면 넣는다.
     */
    private static List<Share> withoutCancel(List<Share> shares, int normal, int capacity, Set<Long> urgent) {
        List<Share> chosen = new ArrayList<>(), rest = new ArrayList<>();
        int left = normal;
        for (Share x : shares) {
            if (x.waiting() == 0) continue;
            if (urgent.contains(x.commitment.stockCommitmentId) && x.waiting() <= left) {
                chosen.add(x);
                left -= x.waiting();
            } else rest.add(x);
        }
        int need = Math.max(waiting(rest) - capacity, 0);   // 나머지에서 지금 적어도 이만큼은 바꿔야 남는 것이 더 올 수량을 넘지 않는다
        java.util.BitSet[] sums = new java.util.BitSet[rest.size() + 1];   // sums[i]: i번째부터의 확보로 만들 수 있는 합
        sums[rest.size()] = new java.util.BitSet();
        sums[rest.size()].set(0);
        for (int i = rest.size() - 1; i >= 0; i--) {
            int w = rest.get(i).waiting();
            java.util.BitSet b = (java.util.BitSet) sums[i + 1].clone();
            for (int v = sums[i + 1].nextSetBit(0); v >= 0 && v + w <= left; v = sums[i + 1].nextSetBit(v + 1)) b.set(v + w);
            sums[i] = b;
        }
        if (!within(sums[0], need, left)) return null;
        for (int i = 0; i < rest.size(); i++) {
            int w = rest.get(i).waiting();
            if (w > left || !within(sums[i + 1], need - w, left - w)) continue;
            chosen.add(rest.get(i));
            left -= w;
            need -= w;
        }
        return chosen;
    }

    private static boolean within(java.util.BitSet sums, int min, int max) {
        int v = sums.nextSetBit(Math.max(min, 0));
        return v >= 0 && v <= max;
    }

    /** 나머지가 도착 확인 기한에 온다고 보고, 그날보다 출고 기한이 이른 확보. 도착 기한이 이미 지났으면 다음 날로 본다 */
    private Set<Long> urgent(List<TransferCommitment> list, TransferPlanRow p, LocalDate today) {
        if (list.isEmpty()) return Set.of();
        LocalDate next = p.transferArrivalDueAt != null && p.transferArrivalDueAt.toLocalDate().isAfter(today) ? p.transferArrivalDueAt.toLocalDate() : today.plusDays(1);
        Map<Long, LocalDate> due = outcome.dueDates(orderItemIds(list));
        Set<Long> out = new java.util.HashSet<>();
        for (TransferCommitment c : list) if (due.get(c.orderItemId) != null && due.get(c.orderItemId).isBefore(next)) out.add(c.stockCommitmentId);
        return out;
    }

    static int waiting(List<Share> shares) {
        return shares.stream().mapToInt(Share::waiting).sum();
    }

    private static void releaseBack(List<Share> shares, int qty) {
        for (int i = shares.size() - 1; i >= 0 && qty > 0; i--) {
            int q = Math.min(shares.get(i).waiting(), qty);
            shares.get(i).release += q;
            qty -= q;
        }
    }

    /**
     * 검수 양품 부족 해제 (IC-471 A): 공급 곤란으로 일부 또는 전부 풀고 배송 결품·주문 취소·환불 요청을 함께 남긴다 (IM-288 A).
     * 키 INSPECT_SHORT:{입고 예정 ID}: (IC-481 A). 같은 확보가 이 이동에서 이미 한 번 풀렸으면 키 끝에 suffix(도착 원장 ID, 접수 종료면 CLOSE)를 붙인다 (해제 이력 UK, 반영 해석)
     */
    private List<Short> releaseShort(long planId, List<Share> shares, String suffix, LocalDateTime now) {
        List<Short> out = new ArrayList<>();
        for (int i = shares.size() - 1; i >= 0; i--) {
            Share share = shares.get(i);
            TransferCommitment c = share.commitment;
            int q = share.release;
            if (q == 0) continue;
            String base = "INSPECT_SHORT:" + planId + ":";
            String key = mapper.existsEvent(c.stockCommitmentId, base) ? base + suffix : base;
            int after = c.remainingCommittedQty - q;
            TransferCommitmentChange x = new TransferCommitmentChange();
            x.stockCommitmentId = c.stockCommitmentId;
            x.inboundPlanId = planId;
            x.qty = q;
            x.now = now;
            if (mapper.releaseInbound(x) == 0) throw new BusinessException(ErrorCode.COMMITMENT_CHANGED, "확보 " + c.stockCommitmentId + "이 다른 처리에서 바뀌었습니다.");
            TransferEventRow e = event(c.stockCommitmentId, "RELEASE", key, "WAITING_INBOUND", after == 0 ? "CLOSED" : "WAITING_INBOUND", q, c.remainingCommittedQty, after);
            e.releaseReasonCd = "SUPPLY_UNAVAILABLE";
            e.fromInboundPlanId = planId;
            e.beforeRemainingInspectedNormalQty = share.normalLeft;
            mapper.insertEvent(e);
            outcome.inspectionShortage(c.orderItemId, q, key, now);
            out.add(new Short(c.orderItemId, c.stockCommitmentId, q, key));
        }
        return out;
    }

    /** 실물 전환 (IM-286 A): 입고 대기 → 할당, 도착 행 할당 +n. 키 WMS_INSPECT:{입고 예정 ID}:{도착 원장 ID, 접수 종료면 CLOSE, 고객 취소 뒤면 CANCEL} */
    private List<Converted> convert(TransferPlanRow p, List<Share> shares, String suffix, LocalDateTime now) {
        List<Converted> out = new ArrayList<>();
        for (Share share : shares) {
            int q = share.convert;
            if (q == 0) continue;
            TransferCommitment c = share.commitment;
            TransferEventRow e = event(c.stockCommitmentId, "TO_ON_HAND", "WMS_INSPECT:" + p.inboundPlanId + ":" + suffix, "WAITING_INBOUND", "ALLOCATED", q, q, q);
            e.fromInboundPlanId = p.inboundPlanId;
            e.beforeRemainingInspectedNormalQty = share.normalLeft;
            mapper.insertEvent(e);
            TransferCommitmentChange x = new TransferCommitmentChange();
            x.stockCommitmentId = c.stockCommitmentId;
            x.inboundPlanId = p.inboundPlanId;
            x.qty = q;
            x.now = now;
            if (mapper.toOnHand(x) == 0) throw new BusinessException(ErrorCode.COMMITMENT_CHANGED, "확보 " + c.stockCommitmentId + "이 다른 처리에서 바뀌었습니다.");
            if (stocks.allocateDirect(new StockChange(p.stockId, 0, q, null, now)) == 0)
                throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "도착 창고 판매 가능 수량이 모자랍니다.");
            out.add(new Converted(c.orderItemId, c.stockCommitmentId, q));
        }
        return out;
    }

    /** 출고 기한 → 확보 일시 → 확보 ID 순 (출고 요청이 없는 확보는 뒤, IM-285 A) */
    private List<TransferCommitment> prioritized(List<TransferCommitment> list) {
        Map<Long, LocalDate> due = list.isEmpty() ? Map.of() : outcome.dueDates(orderItemIds(list));
        return list.stream().sorted(Comparator.comparing((TransferCommitment c) -> due.get(c.orderItemId), Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(c -> c.committedAt).thenComparing(c -> c.stockCommitmentId)).toList();
    }

    private ArrivalResult replay(long id, int good, int defective, LedgerRow done) {
        if (!Objects.equals(done.inboundPlanId, id) || done.normalDeltaQty + done.inspectionPendingDeltaQty != good || done.defectiveDeltaQty != defective)
            throw new BusinessException(ErrorCode.TRANSFER_REQUEST_KEY_REUSED, "같은 요청 키로 다른 도착 검수가 이미 있습니다.");
        return new ArrivalResult(view(mapper.findPlan(id)), done.stockLedgerId, List.of(), List.of(), true);
    }

    private static TransferEventRow event(long commitmentId, String type, String key, String before, String after, int qty, int beforeRemaining, int afterRemaining) {
        TransferEventRow e = new TransferEventRow();
        e.stockCommitmentId = commitmentId;
        e.eventTypeCd = type;
        e.eventKeyVal = key;
        e.beforeStatusCd = before;
        e.afterStatusCd = after;
        e.eventQty = qty;
        e.beforeRemainingCommittedQty = beforeRemaining;
        e.afterRemainingCommittedQty = afterRemaining;
        return e;
    }

    private TransferPlanRow found(long id) {
        TransferPlanRow p = mapper.findPlan(id);
        if (p == null) throw new BusinessException(ErrorCode.TRANSFER_NOT_FOUND, "창고 이동이 없습니다: " + id);
        return p;
    }

    private TransferPlanRow locked(long id) {
        TransferPlanRow p = mapper.lockPlan(id);
        if (p == null) throw new BusinessException(ErrorCode.TRANSFER_NOT_FOUND, "창고 이동이 없습니다: " + id);
        return p;
    }

    private static List<Long> orderItemIds(List<TransferCommitment> list) {
        return list.stream().map(c -> c.orderItemId).filter(Objects::nonNull).distinct().toList();
    }

    private static List<Long> ids(List<TransferCommitment> list) {
        return list.stream().map(c -> c.stockCommitmentId).toList();
    }

    static TransferView view(TransferPlanRow p) {
        return new TransferView(p.inboundPlanId, p.skuId, p.fromWarehouseId, p.toWarehouseId, p.fromStockId, p.stockId, p.inboundRoundSn,
                p.inboundPlanStatusCd, p.inboundPlanCloseReasonCd, p.plannedDt, p.initialPlannedDt, p.delayReasonCd, p.plannedQty, p.transferShippedQty,
                p.receivedQty, p.inspectedNormalQty, p.inspectedDefectiveQty, p.committedQty, p.unreceivedCanceledQty, p.transferLostQty,
                p.shippedAt, p.transferArrivalDueAt, p.closedAt, p.qtySettledAt, p.rowVer, TransferHolds.held(p), TransferHolds.missing(p));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static long requireAdmin() {
        var a = ActorContext.current();
        if (a.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "창고 이동은 관리자만 처리합니다.");
        return Long.parseLong(a.id());
    }

    private static String requireKey(String key) {
        if (key == null || !UUID_RE.matcher(key).matches())
            throw new BusinessException(ErrorCode.TRANSFER_REQUEST_KEY_REQUIRED, "요청 키 머리글 Idempotency-Key에 UUID가 필요합니다.");
        return key.toLowerCase(Locale.ROOT);
    }

    private static String cut(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n);
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.TRANSFER_INPUT_INVALID, m);
    }
}
