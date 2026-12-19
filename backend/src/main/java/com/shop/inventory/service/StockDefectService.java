package com.shop.inventory.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.AdjustStockRow;
import com.shop.inventory.domain.DefectLedger;
import com.shop.inventory.domain.LedgerRow;
import com.shop.inventory.mapper.StockMapper;
import com.shop.inventory.mapper.StocktakeMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * 불량 전환(정상 → 불량)·불량 해제(불량 → 정상)와 정정 (재고 IC-55 A·IC-85 A·IC-98 A·IC-103 A·IC-114 A, 구현 IM-855 A·IM-856 A).
 * <ul>
 *   <li>전환은 판매 가능 수량(정상 − 예약 − 할당) 안에서만, 불량 사유 코드 필수. 해제는 불량 수량 안에서만. 둘 다 사유 설명 필수이고 승인은 없다.</li>
 *   <li>상태 이동이라 실물 합계는 그대로다. 원장 1행, 키 {사유}:{요청 키}:{현재고 ID}. 같은 키·같은 내용이면 처음 결과를, 다른 내용이면 409.</li>
 *   <li>수량을 잘못 넣었으면 정정 행 REVERSAL:{원장 ID}와 재기록 행 REPOST:{원장 ID}을 넣는다(새 수량 0이면 재기록 없음). 한 번만 된다.</li>
 * </ul>
 * 현재고 행을 먼저 잠그고 모든 검사를 그 뒤에 한다. 권한·담당 창고는 컨트롤러가 검사한다.
 */
@Service
public class StockDefectService {

    public static final Set<String> DEFECT_REASONS = Set.of("STAIN", "DAMAGE", "SEWING", "FABRIC", "PRINT", "HARDWARE", "OTHER");
    private static final int QTY_MAX = 10_000;
    private static final int NOTE_MAX = 167;

    public enum Kind { DEFECT_TRANSFER, DEFECT_RELEASE }

    public record Result(long stockLedgerId, long stockId, String kindCd, int qty, int normalQty, int defectiveQty, boolean replayed) {}

    public record Corrected(long stockId, int beforeQty, int afterQty, long reversalLedgerId, Long repostLedgerId, int normalQty, int defectiveQty) {}

    private final StocktakeMapper mapper;
    private final StockMapper stocks;
    private final Clock clock;

    public StockDefectService(StocktakeMapper mapper, StockMapper stocks, Clock clock) {
        this.mapper = mapper;
        this.stocks = stocks;
        this.clock = clock;
    }

    /** defectReasonCd는 전환이면 필수, 해제면 받지 않는다 */
    @Transactional
    public Result move(Kind kind, long stockId, int qty, String defectReasonCd, String reason, String requestKey) {
        requireAdmin();
        if (requestKey == null || !SetConversionService.UUID_RE.matcher(requestKey).matches())
            throw new BusinessException(ErrorCode.STOCK_DEFECT_KEY_REQUIRED, "요청 키 머리글 Idempotency-Key에 UUID가 필요합니다.");
        if (qty < 1 || qty > QTY_MAX) throw invalid("수량은 1~" + QTY_MAX + "입니다.");
        boolean transfer = kind == Kind.DEFECT_TRANSFER;
        if (transfer && (defectReasonCd == null || !DEFECT_REASONS.contains(defectReasonCd))) throw invalid("불량 사유를 골라 주세요.");
        if (!transfer && defectReasonCd != null) throw invalid("불량 해제에는 불량 사유를 받지 않습니다.");
        String note = note(reason);
        String key = kind.name() + ":" + requestKey.toLowerCase(Locale.ROOT) + ":" + stockId;

        AdjustStockRow s = lock(stockId);
        DefectLedger done = mapper.findDefectLedger(key, null);
        if (done != null) {
            if (Math.abs(done.defectiveDeltaQty) != qty || !Objects.equals(done.defectReasonCd, defectReasonCd) || !note.equals(done.reasonNoteCn))
                throw new BusinessException(ErrorCode.STOCK_DEFECT_KEY_REUSED, "같은 요청 키로 다른 내용을 처리했습니다.");
            return new Result(done.stockLedgerId, stockId, kind.name(), qty, s.normalQty, s.defectiveQty, true);
        }
        apply(s, transfer ? qty : -qty);
        long id = ledger(s, kind.name(), key, transfer ? qty : -qty, defectReasonCd, null, null, note);
        return new Result(id, stockId, kind.name(), qty, s.normalQty + s.normalDelta, s.defectiveQty + s.defectiveDelta, false);
    }

    /** 수량 정정. newQty 0이면 취소 */
    @Transactional
    public Corrected correct(long ledgerId, int newQty, String reason) {
        requireAdmin();
        if (newQty < 0 || newQty > QTY_MAX) throw invalid("새 수량은 0~" + QTY_MAX + "입니다.");
        String note = note(reason);
        AdjustStockRow s = lock(find(ledgerId).stockId);
        DefectLedger l = find(ledgerId);   // 잠근 뒤 다시 읽음
        if (l.correctionRow || l.reversed)
            throw new BusinessException(ErrorCode.STOCK_DEFECT_CORRECTED, "이미 정정했거나 정정으로 생긴 원장입니다. 새 불량 전환·해제로 맞추세요.");
        int before = l.defectiveDeltaQty, after = before > 0 ? newQty : -newQty;
        if (before == after) throw invalid("지금 수량과 같습니다.");
        apply(s, after - before);
        long rev = ledger(s, l.stockLedgerReasonCd, "REVERSAL:" + ledgerId, -before, l.defectReasonCd, ledgerId, null, note);
        Long rep = after == 0 ? null : ledger(s, l.stockLedgerReasonCd, "REPOST:" + ledgerId, after, l.defectReasonCd, null, ledgerId, note);
        return new Corrected(s.stockId, Math.abs(before), newQty, rev, rep, s.normalQty + s.normalDelta, s.defectiveQty + s.defectiveDelta);
    }

    /** 정정 대상 원장의 창고 (담당 범위 검사용) */
    @Transactional(readOnly = true)
    public long warehouseOf(long ledgerId) {
        return find(ledgerId).warehouseId;
    }

    private DefectLedger find(long ledgerId) {
        DefectLedger l = mapper.findDefectLedger(null, ledgerId);
        if (l == null) throw new BusinessException(ErrorCode.STOCK_DEFECT_NOT_FOUND, "불량 전환·해제 원장이 아닙니다: " + ledgerId);
        return l;
    }

    private AdjustStockRow lock(long stockId) {
        AdjustStockRow s = mapper.lockStock(stockId);
        if (s == null) throw new BusinessException(ErrorCode.STOCK_NOT_FOUND, "없는 현재고입니다: " + stockId);
        return s;
    }

    /** 불량 +d, 정상 −d */
    private void apply(AdjustStockRow s, int d) {
        int sellable = s.normalQty - s.reservedQty - s.allocatedQty;
        if (d > 0 && sellable < d)
            throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "주문에 잡히지 않은 정상 재고가 " + Math.max(sellable, 0) + "개라 " + d + "개를 불량으로 옮길 수 없습니다.");
        if (d < 0 && s.defectiveQty < -d)
            throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "불량 재고가 " + s.defectiveQty + "개라 " + (-d) + "개를 정상으로 옮길 수 없습니다.");
        s.normalDelta = -d;
        s.defectiveDelta = d;
        s.now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        mapper.adjustStock(s);
    }

    private long ledger(AdjustStockRow s, String reasonCd, String key, int defectiveDelta, String defectReasonCd, Long reversed, Long reposted, String note) {
        LedgerRow r = new LedgerRow();
        r.stockId = s.stockId;
        r.stockLedgerReasonCd = reasonCd;
        r.ledgerKeyVal = key;
        r.businessDt = s.now.toLocalDate();
        r.normalDeltaQty = -defectiveDelta;
        r.defectiveDeltaQty = defectiveDelta;
        r.defectReasonCd = defectReasonCd;
        r.reversedStockLedgerId = reversed;
        r.repostedFromStockLedgerId = reposted;
        r.reasonNoteCn = note;
        stocks.insertLedger(r);
        return r.stockLedgerId;
    }

    private static String note(String reason) {
        String n = reason == null ? "" : reason.trim();
        if (n.isEmpty() || n.length() > NOTE_MAX) throw invalid("사유 설명은 1~" + NOTE_MAX + "자입니다.");
        return n;
    }

    private static void requireAdmin() {
        if (ActorContext.current().type() != ActorType.ADMIN)
            throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "불량 전환·해제는 관리자만 할 수 있습니다.");
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.STOCK_DEFECT_INVALID, m);
    }
}
