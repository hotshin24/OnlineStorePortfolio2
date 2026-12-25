package com.shop.supply.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.persistence.NamedLock;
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
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * 운영자재 창고 이동 (재고 IC-603 A). 표를 따로 두지 않고 원장의 이동 번호로 잇는다. 이동 중 수량 = 보낸 수 − 받은 수.
 * 받음, 분실 정리, 정정, 취소는 보낸 줄을 먼저 잠그고 그 트랜잭션 안에서 받은 합이 보낸 수를 넘지 않는지 본다. 매일 검증은 덧붙인 확인이다.
 * 잠금 순서: 보낸 줄 → 두 창고의 현재고(ID 순). 원장이 상대 현재고를 외래 키로 가리켜, 한쪽만 잠그면 반대 방향의 이동과 교착이 난다.
 * 젖거나 부서져 온 것은 받은 뒤 창고 처분 작업으로 폐기한다. 선반 재고를 켠 창고는 선반 기록까지 함께 고쳐야 해 아직 막는다 (WC-448 A).
 */
@Service
public class SupplyTransferService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyMMdd");

    /** seenQty는 화면에서 본 보내는 창고의 장부 수량. 같은 요청을 두 번 보내면 두 번째는 장부가 달라 거절된다 */
    public record Send(long fromSupplyStockId, long toWarehouseId, int qty, int seenQty, String note) {}

    /** replayed: 같은 요청 키로 이미 받은 것 */
    public record Received(Map<String, Object> transfer, boolean replayed) {}

    private final SupplyMapper mapper;
    private final SupplyStockService stocks;
    private final InventoryPolicy policy;
    private final NamedLock names;
    private final Clock clock;

    public SupplyTransferService(SupplyMapper mapper, SupplyStockService stocks, InventoryPolicy policy, NamedLock names, Clock clock) {
        this.mapper = mapper;
        this.stocks = stocks;
        this.policy = policy;
        this.names = names;
        this.clock = clock;
    }

    @Transactional
    public Map<String, Object> send(Send f) {
        admin();
        if (f.qty() < 1 || f.qty() > SupplyStockService.QTY_MAX) throw invalid("보낼 수량은 1~" + SupplyStockService.QTY_MAX + "입니다.");
        String note = f.note() == null || f.note().isBlank() ? null : SupplyStockService.note(f.note());
        LocalDateTime now = now();
        String prefix = "TF" + now.format(DAY) + "-";
        names.lock(List.of("SUPPLY_TRANSFER_NO:" + prefix));
        SupplyStockRow peek = stocks.find(f.fromSupplyStockId());
        if (peek.warehouseId == f.toWarehouseId()) throw invalid("다른 창고를 골라 주세요.");
        if (!mapper.usableWarehouse(f.toWarehouseId())) throw invalid("사용 중인 창고가 아닙니다.");
        SupplyItemRow item = mapper.shareItem(peek.supplyItemId);
        if (item == null) throw SupplyItemService.notFound(peek.supplyItemId);
        Long to = mapper.findStockId(f.toWarehouseId(), peek.supplyItemId);
        if (to == null) {   // 받는 창고에 없던 품목이면 0개로 시작한다
            SupplyStockRow n = new SupplyStockRow();
            n.warehouseId = f.toWarehouseId();
            n.supplyItemId = peek.supplyItemId;
            mapper.insertStock(n);
            to = n.supplyStockId;
        }
        SupplyStockRow from = lock(f.fromSupplyStockId(), to)[0];
        if (from.normalQty != f.seenQty()) throw new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "그 사이 장부가 " + from.normalQty + "로 바뀌었습니다. 다시 보고 넣어 주세요.", Map.of("normalQty", from.normalQty));
        String no = next(prefix, mapper.maxTransferNo(prefix));
        SupplyLedgerRow l = line(no, from.supplyStockId, to, "TRANSFER_OUT", "TRANSFER_OUT:" + no, now, -f.qty());
        l.reasonNoteCn = note;
        stocks.post(from, l, null, null);
        return detail(no);
    }

    @Transactional
    public Received receive(String transferNo, int qty, String requestKey, String note) {
        admin();
        String key = "TRANSFER_IN:" + transferNo + ":" + requestKey;
        Out o = open(transferNo);
        if (mapper.existsKey(key)) {
            if (mapper.findQtyByKey(key) != qty) throw conflict("같은 요청 키로 다른 수량을 이미 받았습니다.");
            return new Received(detail(transferNo), true);
        }
        within(o, qty);
        SupplyLedgerRow l = line(transferNo, o.to.supplyStockId, o.from.supplyStockId, "TRANSFER_IN", key, now(), qty);
        l.reasonNoteCn = note == null || note.isBlank() ? null : SupplyStockService.note(note);
        stocks.post(o.to, l, null, null);
        return new Received(detail(transferNo), false);
    }

    /** 잘못 적은 도착 수량을 고친다: 되돌리고 바른 수량으로 다시 적는다. 0이면 되돌리기만 한다 */
    @Transactional
    public Map<String, Object> correct(String transferNo, long ledgerId, int qty, String reason) {
        admin();
        String note = SupplyStockService.note(reason);
        Out o = open(transferNo);
        SupplyLedgerRow l = mapper.findLedger(ledgerId);
        if (l == null || l.supplyStockId != o.to.supplyStockId || !l.ledgerKeyVal.startsWith("TRANSFER_IN:" + transferNo + ":") && !l.ledgerKeyVal.startsWith("REPOST:")
                || !"TRANSFER_IN".equals(l.supplyLedgerReasonCd) || !transferNo.equals(l.stockTransferNo)) throw SupplyItemService.notFound(ledgerId);
        if (l.reversedSupplyLedgerId != null || l.reversed || l.ledgerKeyVal.endsWith(":LOSS")) throw conflict("고칠 수 있는 도착이 아닙니다. 이미 고쳤으면 다시 적은 행에서 고쳐 주세요.");
        if (qty < 0) throw invalid("바른 수량은 0 이상입니다.");
        if (qty == l.normalDeltaQty) throw invalid("바뀐 수량이 없습니다.");
        if (o.received - l.normalDeltaQty + qty > o.sent) throw over(o, qty - l.normalDeltaQty);
        LocalDateTime now = now();
        SupplyLedgerRow rev = line(transferNo, o.to.supplyStockId, o.from.supplyStockId, "TRANSFER_IN", "REVERSAL:" + ledgerId, now, -l.normalDeltaQty);
        rev.reversedSupplyLedgerId = ledgerId;
        rev.reasonNoteCn = note;
        mapper.insertLedger(rev);
        if (qty > 0) {
            SupplyLedgerRow rep = line(transferNo, o.to.supplyStockId, o.from.supplyStockId, "TRANSFER_IN", "REPOST:" + ledgerId, now, qty);
            rep.reasonNoteCn = note;
            mapper.insertLedger(rep);
        }
        o.to.delta = qty - l.normalDeltaQty;
        if (mapper.addQty(o.to) == 0) throw conflict("고치면 받은 창고의 재고가 0보다 작아집니다. 지금 " + o.to.normalQty + "개입니다.");
        return detail(transferNo);
    }

    /** 끝내 못 찾은 나머지를 정리한다: 받은 것으로 적고 같은 수량을 분실로 뺀다. 기준 수량을 넘으면 승인 관리자가 요청 관리자를 지정해 부른다 */
    @Transactional
    public Map<String, Object> settleLoss(String transferNo, int seenInTransitQty, String reason, Long requestedByAdminUserId, String requestKey) {
        long caller = admin();
        String note = SupplyStockService.note(reason);
        Out o = open(transferNo);
        int lost = o.sent - o.received;
        if (lost == 0) throw conflict("남은 이동 수량이 없습니다.");
        if (lost != seenInTransitQty) throw new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "그 사이 이동 중 수량이 " + lost + "로 바뀌었습니다.", Map.of("inTransitQty", lost));
        int threshold = policy.stocktakeApprovalQty();
        Signers who = Signers.resolve(caller, requestedByAdminUserId, lost > threshold, ErrorCode.STOCK_APPROVAL_REQUIRED, "승인 기준(" + threshold + ")을 넘는 이동 분실");
        LocalDateTime now = now();
        SupplyLedgerRow in = line(transferNo, o.to.supplyStockId, o.from.supplyStockId, "TRANSFER_IN", "TRANSFER_IN:" + transferNo + ":" + requestKey + ":LOSS", now, lost);
        in.reasonNoteCn = note;
        mapper.insertLedger(in);
        SupplyMapper.ExceptionRow e = new SupplyMapper.ExceptionRow();
        e.supplyStockId = o.to.supplyStockId;
        e.at = now;
        e.adminUserId = who.requester();
        e.note = "운영자재 이동 " + transferNo + " 분실 " + lost + ": " + note;
        mapper.insertException(e);
        SupplyLedgerRow l = line(transferNo, o.to.supplyStockId, null, "STOCKTAKE_ADJUSTMENT", "STOCKTAKE_ADJUSTMENT:EXC:" + e.stockExceptionId + ":" + o.to.supplyStockId, now, -lost);
        l.stockExceptionId = e.stockExceptionId;
        l.adjustmentDetailReasonCd = "TRANSFER_LOSS";
        l.requestedByAdminUserId = who.requester();
        l.approvedByAdminUserId = who.approver();
        l.approvalThresholdQty = threshold;
        l.reasonNoteCn = note;
        mapper.insertLedger(l);   // 두 줄의 합이 0이라 현재고 수량은 그대로다
        return detail(transferNo);
    }

    /** 받은 줄이 하나도 없을 때만. 보낸 줄의 정정 행 하나로 되돌린다 */
    @Transactional
    public Map<String, Object> cancel(String transferNo, String reason) {
        admin();
        String note = SupplyStockService.note(reason);
        Out o = open(transferNo);
        // 도착을 잘못 적어 0으로 고친 이동은 실제로 떠나지 않은 것일 수 있으니 취소를 받는다. 분실로만 남기지 않는다 (23번 지적)
        if (o.received != 0) throw conflict("받은 수량이 있는 이동은 취소할 수 없습니다. 잘못 적은 도착이면 먼저 0으로 고쳐 주세요.");
        SupplyLedgerRow l = line(transferNo, o.from.supplyStockId, o.to.supplyStockId, "TRANSFER_OUT", "REVERSAL:" + o.ledgerId, now(), o.sent);
        l.reversedSupplyLedgerId = o.ledgerId;
        l.reasonNoteCn = note;
        stocks.post(o.from, l, null, null);
        return detail(transferNo);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(List<Long> warehouses, boolean openOnly) {
        return warehouses != null && warehouses.isEmpty() ? List.of() : CamelRows.all(mapper.findTransfers(warehouses, openOnly));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(String transferNo) {
        Map<String, Object> t = mapper.findTransfer(transferNo);
        if (t == null) throw notFound(transferNo);
        t = CamelRows.one(t);
        t.put("lines", CamelRows.all(mapper.findTransferLines(transferNo)));
        return t;
    }

    // ---------------------------------------------------------------- 도우미

    private static final class Out {
        long ledgerId;
        int sent, received;
        SupplyStockRow from, to;
    }

    /** 보낸 줄을 잠그고, 취소하지 않은 이동인지와 지금까지 받은 합을 읽는다 */
    private Out open(String transferNo) {
        SupplyLedgerRow l = mapper.lockTransferOut(transferNo);
        if (l == null) throw notFound(transferNo);
        if (mapper.existsReversal(l.supplyLedgerId)) throw conflict("취소한 이동입니다.");
        Out o = new Out();
        o.ledgerId = l.supplyLedgerId;
        o.sent = -l.normalDeltaQty;
        SupplyStockRow[] s = lock(l.supplyStockId, l.counterpartSupplyStockId);
        o.from = s[0];
        o.to = s[1];
        o.received = mapper.sumReceived(transferNo);
        return o;
    }

    /** 두 현재고를 ID 순으로 잠근다 → [보낸 창고, 받는 창고] */
    private SupplyStockRow[] lock(long from, long to) {
        SupplyStockRow a = mapper.lockStock(Math.min(from, to)), b = mapper.lockStock(Math.max(from, to));
        if (a == null || b == null) throw SupplyItemService.notFound(from);
        if (mapper.usesShelf(from, to)) throw conflict("선반 재고를 쓰는 창고의 운영자재 이동은 아직 할 수 없습니다.");
        return from < to ? new SupplyStockRow[]{a, b} : new SupplyStockRow[]{b, a};
    }

    private static void within(Out o, int qty) {
        if (qty < 1) throw invalid("받은 수량은 1 이상입니다.");
        if (o.received + qty > o.sent) throw over(o, qty);
    }

    private static BusinessException over(Out o, int qty) {
        return new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "보낸 " + o.sent + "개 가운데 " + o.received + "개를 이미 받아 " + qty + "개를 더 받을 수 없습니다.", Map.of("inTransitQty", o.sent - o.received));
    }

    private static SupplyLedgerRow line(String no, long stockId, Long counterpart, String reasonCd, String key, LocalDateTime now, int delta) {
        SupplyLedgerRow l = SupplyStockService.ledger(stockId, reasonCd, key, now.toLocalDate(), delta);
        l.stockTransferNo = no;
        l.counterpartSupplyStockId = counterpart;
        return l;
    }

    private static String next(String prefix, String max) {
        int n = max == null ? 1 : Integer.parseInt(max.substring(prefix.length())) + 1;
        if (n > 9999) throw conflict("오늘 번호를 다 썼습니다.");
        return prefix + String.format("%04d", n);
    }

    private static long admin() {
        var a = ActorContext.current();
        if (a.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "운영자재 이동은 관리자만 합니다.");
        return Long.parseLong(a.id());
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static BusinessException notFound(String no) { return new BusinessException(ErrorCode.SUPPLY_NOT_FOUND, "없는 이동 번호입니다: " + no); }

    private static BusinessException invalid(String m) { return SupplyItemService.invalid(m); }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, m); }
}
