package com.shop.inventory.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.InventoryPolicy;
import com.shop.inventory.domain.*;
import com.shop.inventory.mapper.ReconMapper;
import com.shop.inventory.mapper.StockMapper;
import com.shop.inventory.mapper.StocktakeMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Set;

/**
 * 현장 발견 등록, 실사 조정, 관리자 정정 해제 (구현 IM-302 A~IM-309 A).
 * <ul>
 *   <li>현장 발견 등록: 같은 현재고에 확인 중 현장 발견 행이 있으면 처리 내용에 덧붙여 그 행을 돌려준다 (확인 중 UK, IM-307 A).</li>
 *   <li>실사 조정: 1차 대상은 확인 중 현장 발견 예외만. 정상·불량 증감 + 세부 사유 + 화면에서 본 수량(다르면 409). 조정 뒤 정상 &lt; 예약 + 할당이면 409 (확보 정리 연쇄는 뒤로, IM-305 A).
 *       원장 키 STOCKTAKE_ADJUSTMENT:EXC:{예외 ID}:{현재고 ID}, 같은 트랜잭션에서 예외를 조정 완료로 닫는다 (한 예외당 1번, IM-308 A).
 *       비교 수량(늘어난 합·줄어든 합 중 큰 값)이 승인 기준을 넘으면 승인 관리자가 요청 관리자를 지정해 넣는다 (IM-303 A, IC-111 A).</li>
 *   <li>관리자 정정 해제: 확인 중 대사 ②③ 예외 + 그 대상의 확보 1행. 이 행 포함 합계가 장부와 같으면 반영 Y(현재고 칸·입고 예정 확보 수량도 줄임), 뺀 합계와 같으면 반영 N(확보 행만),
 *       둘 다 아니면 409. 반영 Y는 승인 필요(이력 CHECK). 이력의 생성 행위자 = 정정한(요청) 관리자, 승인 관리자 = 호출자 (CK_..._SELF_APPROVAL).
 *       키 RECON:{예외 ID}:{확보 ID}. 정정 뒤 그 구분이 맞으면 예외를 조정 완료로, 아니면 처리 내용에 덧붙임 (IM-309 A). 주문·출고 쪽은 바꾸지 않는다.</li>
 * </ul>
 * 잠금 순서는 현재고(또는 입고 예정) → 재고 예외 → 확보 (피킹 결품과 같음). 격리 수준 READ COMMITTED (잠근 뒤 합계를 다시 읽는다).
 */
@Service
public class StocktakeService {

    public static final Set<String> ADJUST_REASONS = Set.of("LOSS", "DAMAGE", "FOUND", "INPUT_ERROR", "UNKNOWN");
    public static final int NOTE_MAX = 300;

    public record RegisterResult(StockExceptionView exception, boolean created) {}

    public record AdjustRequest(int normalDelta, int defectiveDelta, String reasonCd, int expectedNormalQty, int expectedDefectiveQty,
                                String noteCn, Long requestedByAdminUserId) {}

    public record AdjustResult(StockExceptionView exception, long stockLedgerId, boolean approved) {}

    public record CorrectionResult(StockExceptionView exception, String bucketQtyReducedYn, boolean exceptionClosed) {}

    private final StocktakeMapper mapper;
    private final StockMapper stocks;
    private final ReconMapper recon;
    private final InventoryPolicy props;
    private final Clock clock;

    public StocktakeService(StocktakeMapper mapper, StockMapper stocks, ReconMapper recon, InventoryPolicy props, Clock clock) {
        this.mapper = mapper;
        this.stocks = stocks;
        this.recon = recon;
        this.props = props;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 현장 발견 등록

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RegisterResult registerFieldDiscovery(long stockId, long warehouseId, String handlingCn) {
        requireAdmin();
        String cn = note(handlingCn);
        AdjustStockRow st = mapper.lockStock(stockId);
        if (st == null || st.warehouseId != warehouseId)
            throw new BusinessException(ErrorCode.STOCK_ADJUST_INPUT_INVALID, "현재고 " + stockId + "은(는) 창고 " + warehouseId + "의 행이 아닙니다.");
        StockExceptionRow ex = stocks.lockCheckingFieldException(stockId);
        if (ex != null) {
            ReconExceptionWrite w = new ReconExceptionWrite();
            w.stockExceptionId = ex.stockExceptionId;
            w.handlingCn = cn;
            mapper.appendNote(w);
            return new RegisterResult(recon.findException(ex.stockExceptionId), false);
        }
        StockExceptionRow n = new StockExceptionRow();
        n.stockId = stockId;
        n.detectedAt = now();
        n.handlingCn = cn;
        stocks.insertFieldException(n);
        return new RegisterResult(recon.findException(n.stockExceptionId), true);
    }

    // ---------------------------------------------------------------- 실사 조정

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdjustResult adjust(long exceptionId, AdjustRequest r) {
        long caller = requireAdmin();
        String cn = note(r.noteCn());
        if (!ADJUST_REASONS.contains(r.reasonCd()))
            throw new BusinessException(ErrorCode.STOCK_ADJUST_INPUT_INVALID, "세부 사유는 " + ADJUST_REASONS + " 중 하나입니다.");
        int total = r.normalDelta() + r.defectiveDelta();
        if (r.normalDelta() == 0 && r.defectiveDelta() == 0) throw new BusinessException(ErrorCode.STOCK_ADJUST_INPUT_INVALID, "증감이 없습니다.");
        if (Set.of("LOSS", "DAMAGE").contains(r.reasonCd()) && total >= 0 || "FOUND".equals(r.reasonCd()) && total <= 0)
            throw new BusinessException(ErrorCode.STOCK_ADJUST_INPUT_INVALID, "분실·파손은 실물을 줄이고 초과 발견은 늘려야 합니다 (IC-113 A).");
        StockExceptionView peek = recon.findException(exceptionId);
        if (peek == null) throw new BusinessException(ErrorCode.STOCK_EXCEPTION_NOT_FOUND, "재고 예외 " + exceptionId + "이 없습니다.");
        if (peek.stockId == null || !"FIELD_DISCOVERY".equals(peek.stockExceptionTypeCd))
            throw new BusinessException(ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT, "1차 실사 조정은 현장 발견 예외만 받습니다.");
        AdjustStockRow s = mapper.lockStock(peek.stockId);
        StockExceptionView ex = mapper.lockException(exceptionId);
        if (!"CHECKING".equals(ex.stockExceptionStatusCd))
            throw new BusinessException(ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT, "재고 예외 " + exceptionId + "이 이미 처리됐습니다.");
        if (total < 0 && recon.sumPickShortage(exceptionId) < 0)   // 결품 때 이미 뺀 재고를 또 빼지 않는다 (STB-121)
            throw new BusinessException(ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT, "피킹 결품으로 이미 재고를 뺀 예외라 여기서 더 줄일 수 없습니다."
                    + " 못 찾았으면 피킹 결품 조정 완료로 닫고, 다른 상품의 분실이나 파손이면 현장 발견을 새로 등록해 주세요.");
        if (s.normalQty != r.expectedNormalQty() || s.defectiveQty != r.expectedDefectiveQty())
            throw new BusinessException(ErrorCode.STOCK_ADJUST_QTY_CHANGED, "지금 정상 " + s.normalQty + "·불량 " + s.defectiveQty + "입니다. 다시 보고 넣어 주세요.");
        if (s.defectiveQty + r.defectiveDelta() < 0 || s.normalQty + r.normalDelta() < 0)
            throw new BusinessException(ErrorCode.STOCK_ADJUST_INPUT_INVALID, "조정 뒤 수량이 0보다 작습니다.");
        if (s.normalQty + r.normalDelta() < s.reservedQty + s.allocatedQty)
            throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "조정 뒤 정상 수량이 예약 + 할당(" + (s.reservedQty + s.allocatedQty)
                    + ")보다 적습니다. 확보를 먼저 정리해 주세요 (IM-305 A).");
        int up = Math.max(r.normalDelta(), 0) + Math.max(r.defectiveDelta(), 0);
        int down = -(Math.min(r.normalDelta(), 0) + Math.min(r.defectiveDelta(), 0));
        Signers who = Signers.resolve(caller, r.requestedByAdminUserId(), Math.max(up, down) > props.stocktakeApprovalQty(),
                ErrorCode.STOCK_APPROVAL_REQUIRED, "승인 기준(" + props.stocktakeApprovalQty() + ")을 넘는 실사 조정");
        LocalDateTime now = now();
        s.normalDelta = r.normalDelta();
        s.defectiveDelta = r.defectiveDelta();
        s.now = now;
        mapper.adjustStock(s);
        LedgerRow l = new LedgerRow();
        l.stockId = s.stockId;
        l.stockLedgerReasonCd = "STOCKTAKE_ADJUSTMENT";
        l.adjustmentDetailReasonCd = r.reasonCd();
        l.ledgerKeyVal = "STOCKTAKE_ADJUSTMENT:EXC:" + exceptionId + ":" + s.stockId;
        l.businessDt = now.toLocalDate();
        l.normalDeltaQty = r.normalDelta();
        l.defectiveDeltaQty = r.defectiveDelta();
        l.stockExceptionId = exceptionId;
        l.requestedByAdminUserId = who.requester();
        l.approvedByAdminUserId = who.approver();
        l.approvalThresholdQty = props.stocktakeApprovalQty();
        l.reasonNoteCn = cn;
        stocks.insertLedger(l);
        close(ex, who.requester(), "[실사 조정 " + r.reasonCd() + " 정상 " + signed(r.normalDelta()) + "·불량 " + signed(r.defectiveDelta())
                + (who.approver() == null ? "" : ", 승인 " + who.approver()) + "] " + cn, now);
        return new AdjustResult(recon.findException(exceptionId), l.stockLedgerId, who.approver() != null);
    }

    // ---------------------------------------------------------------- 관리자 정정 해제

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CorrectionResult correct(long exceptionId, long commitmentId, String noteCn, Long requestedByAdminUserId) {
        long caller = requireAdmin();
        String cn = note(noteCn);
        StockExceptionView peek = recon.findException(exceptionId);
        if (peek == null) throw new BusinessException(ErrorCode.STOCK_EXCEPTION_NOT_FOUND, "재고 예외 " + exceptionId + "이 없습니다.");
        boolean byStock = "INTERNAL_RECONCILIATION_COMMITMENT".equals(peek.stockExceptionTypeCd);
        if (!byStock && !"INTERNAL_RECONCILIATION_INBOUND_PLAN".equals(peek.stockExceptionTypeCd))
            throw new BusinessException(ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT, "관리자 정정은 확보 대사(②③) 예외만 받습니다.");
        int book = byStock ? bucket(mapper.lockStock(peek.stockId), peek.reconciliationBucketCd) : mapper.lockPlanCommitted(peek.inboundPlanId);
        StockExceptionView ex = mapper.lockException(exceptionId);
        if (!"CHECKING".equals(ex.stockExceptionStatusCd))
            throw new BusinessException(ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT, "재고 예외 " + exceptionId + "이 이미 처리됐습니다.");
        CorrectionRow c = mapper.lockCommitment(commitmentId);
        boolean belongs = c != null && (byStock
                ? c.stockId.equals(peek.stockId) && c.stockCommitmentStatusCd.equals(peek.reconciliationBucketCd)
                : peek.inboundPlanId.equals(c.inboundPlanId) && Set.of("RESERVED_INBOUND", "WAITING_INBOUND").contains(c.stockCommitmentStatusCd));
        if (!belongs || c.remainingCommittedQty < 1)
            throw new BusinessException(ErrorCode.STOCK_ADJUST_INPUT_INVALID, "확보 " + commitmentId + "은(는) 이 예외의 대상·구분에 속한 진행 중 확보가 아닙니다.");
        int other = byStock ? mapper.sumStockActive(peek.stockId, peek.reconciliationBucketCd, commitmentId) : mapper.sumPlanActive(peek.inboundPlanId, commitmentId);
        String applied;
        if (book == other + c.remainingCommittedQty) applied = "Y";
        else if (book == other) applied = "N";
        else throw new BusinessException(ErrorCode.STOCK_CORRECTION_MISMATCH, "장부 " + book + "이 이 확보를 뺀 합계 " + other + ", 포함한 합계 "
                + (other + c.remainingCommittedQty) + " 어느 쪽과도 같지 않아 정정할 수 없습니다 (IC-215 A).");
        Signers who = Signers.resolve(caller, requestedByAdminUserId, "Y".equals(applied), ErrorCode.STOCK_APPROVAL_REQUIRED, "현재고에 반영되는 관리자 정정");
        String key = "RECON:" + exceptionId + ":" + commitmentId;
        if (mapper.existsEventKey(commitmentId, key)) throw new BusinessException(ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT, "이미 정정한 확보입니다.");
        LocalDateTime now = now();
        c.eventKeyVal = key;
        c.bucketQtyReducedYn = applied;
        c.eventNoteCn = cn;
        c.checkedBucketQty = book;
        c.otherActiveCommittedQty = other;
        c.approvedByAdminUserId = who.approver();
        c.now = now;
        ActorContext.callAs(Actor.admin(who.requester()), () -> {   // 이력의 생성 행위자 = 정정한 관리자 (CK_INV_STOCK_COMMITMENT_EVENT_SELF_APPROVAL)
            mapper.insertCorrectionEvent(c);
            if (mapper.releaseForCorrection(c) != 1) throw new BusinessException(ErrorCode.COMMITMENT_CHANGED, "확보가 다른 처리에서 바뀌었습니다.");
            if ("Y".equals(applied)) {
                if (byStock) {
                    boolean reserved = "RESERVED".equals(c.stockCommitmentStatusCd);
                    stocks.updateStock(new StockChange(peek.stockId, reserved ? -c.remainingCommittedQty : 0, reserved ? 0 : -c.remainingCommittedQty, null, now));
                } else if (mapper.reducePlanCommitted(peek.inboundPlanId, c.remainingCommittedQty, c) != 1)
                    throw new BusinessException(ErrorCode.COMMITMENT_CHANGED, "입고 예정이 다른 처리에서 바뀌었습니다.");
            }
            return null;
        });
        int afterBook = "Y".equals(applied) ? book - c.remainingCommittedQty : book;
        boolean matched = afterBook == other;
        String line = "[관리자 정정 확보 " + commitmentId + " " + c.remainingCommittedQty + "개 해제, 반영 " + applied
                + (who.approver() == null ? "" : ", 승인 " + who.approver()) + (matched ? "" : ", 장부 " + afterBook + "·확보 합계 " + other + " 아직 다름") + "] " + cn;
        if (matched) close(ex, who.requester(), line, now);
        else {
            ReconExceptionWrite w = new ReconExceptionWrite();
            w.stockExceptionId = exceptionId;
            w.handlingCn = line;
            mapper.appendNote(w);
        }
        return new CorrectionResult(recon.findException(exceptionId), applied, matched);
    }

    // ---------------------------------------------------------------- 도우미

    private void close(StockExceptionView ex, long processedByAdminUserId, String line, LocalDateTime now) {
        ReconExceptionWrite w = new ReconExceptionWrite();
        w.stockExceptionId = ex.stockExceptionId;
        w.statusCd = "ADJUSTED";
        w.processedByAdminUserId = processedByAdminUserId;
        w.handlingCn = line;
        w.rowVer = ex.rowVer;
        w.now = now;
        if (recon.closeException(w) != 1) throw new BusinessException(ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT, "재고 예외가 다른 처리에서 바뀌었습니다.");
    }

    private static int bucket(AdjustStockRow s, String bucketCd) {
        return "RESERVED".equals(bucketCd) ? s.reservedQty : s.allocatedQty;
    }

    private static String signed(int n) {
        return n > 0 ? "+" + n : Integer.toString(n);
    }

    private static String note(String s) {
        String cn = s == null ? "" : s.strip();
        if (cn.isEmpty() || cn.length() > NOTE_MAX) throw new BusinessException(ErrorCode.STOCK_ADJUST_INPUT_INVALID, "처리 내용은 1~" + NOTE_MAX + "자입니다.");
        return cn;
    }

    private static long requireAdmin() {
        var a = ActorContext.current();
        if (a.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "실사 조정·관리자 정정은 관리자만 합니다.");
        return Long.parseLong(a.id());
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
