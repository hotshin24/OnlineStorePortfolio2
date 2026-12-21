package com.shop.inventory.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.ReconExceptionWrite;
import com.shop.inventory.domain.ReconRunRow;
import com.shop.inventory.domain.StockExceptionView;
import com.shop.inventory.mapper.ReconMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 재고 예외 조회·종결과 대사 실행 조회 (구현 IM-300 A). 조정 없음은 대사·현장 발견 유형, 처리 완료는 감시 신호 유형만 (CK_INV_STOCK_EXCEPTION_STATUS_TYPE).
 * 처리 내용은 필수이고 기존 내용 뒤에 덧붙인다. 행 버전으로 저장해 그 사이 배치가 다시 찾아 고쳤으면 409 (IC-493 A). 조정 완료는 실사 조정 API 때.
 */
@Service
public class StockExceptionService {

    public static final Set<String> RECON_TYPES = Set.of("INV_WMS_RECONCILIATION", "INTERNAL_RECONCILIATION_PHYSICAL", "INTERNAL_RECONCILIATION_COMMITMENT",
            "INTERNAL_RECONCILIATION_INBOUND_PLAN", "INTERNAL_RECONCILIATION_HOLD", "INTERNAL_RECONCILIATION_TRANSFER", "INTERNAL_RECONCILIATION_MONTHLY");
    public static final Set<String> SIGNAL_TYPES = Set.of("EXPIRED_RESERVATION", "INSPECTION_BACKLOG", "OVERDUE_INBOUND_PLAN", "LONG_HOLD",
            "RESTOCK_DEMAND", "LOW_STOCK");
    public static final int HANDLING_MAX = 300;

    public enum Close { NO_ADJUSTMENT, RESOLVED }

    private final ReconMapper mapper;
    private final Clock clock;

    public StockExceptionService(ReconMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    /** warehouseIds가 null이면 전체 (전체 담당) */
    public List<StockExceptionView> list(String typeCd, String statusCd, List<Long> warehouseIds, LocalDateTime from, LocalDateTime to) {
        if (warehouseIds != null && warehouseIds.isEmpty()) return List.of();
        return mapper.listExceptions(typeCd, statusCd, warehouseIds, from, to);
    }

    public StockExceptionView detail(long id) {
        StockExceptionView v = mapper.findException(id);
        if (v == null) throw new BusinessException(ErrorCode.STOCK_EXCEPTION_NOT_FOUND, "재고 예외 " + id + "이 없습니다.");
        return v;
    }

    @Transactional
    public StockExceptionView close(long id, Close kind, String handlingCn, long rowVer) {
        var a = ActorContext.current();
        if (a.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "재고 예외는 관리자만 처리합니다.");
        String cn = handlingCn == null ? "" : handlingCn.strip();
        if (cn.isEmpty() || cn.length() > HANDLING_MAX)
            throw new BusinessException(ErrorCode.STOCK_EXCEPTION_INPUT_INVALID, "처리 내용은 1~" + HANDLING_MAX + "자입니다.");
        StockExceptionView v = detail(id);
        boolean allowed = kind == Close.NO_ADJUSTMENT
                ? RECON_TYPES.contains(v.stockExceptionTypeCd) || "FIELD_DISCOVERY".equals(v.stockExceptionTypeCd)
                : SIGNAL_TYPES.contains(v.stockExceptionTypeCd);
        if (!allowed || !"CHECKING".equals(v.stockExceptionStatusCd))
            throw new BusinessException(ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT, "재고 예외 " + id + "은(는) " + v.stockExceptionTypeCd + "·"
                    + v.stockExceptionStatusCd + "이라 " + kind + "로 처리할 수 없습니다.");
        ReconExceptionWrite w = new ReconExceptionWrite();
        w.stockExceptionId = id;
        w.statusCd = kind.name();
        w.processedByAdminUserId = Long.parseLong(a.id());
        w.handlingCn = cn;
        w.rowVer = rowVer;
        w.now = LocalDateTime.now(clock);
        int n = mapper.closeException(w);
        if (n == 0 && !"CHECKING".equals(mapper.findException(id).stockExceptionStatusCd))
            throw new BusinessException(ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT, "재고 예외 " + id + "이 이미 처리됐습니다.");
        RowVersions.requireUpdated(n, "INV_STOCK_EXCEPTION", id);
        return mapper.findException(id);
    }

    public List<ReconRunRow> runs(String typeCd, LocalDate from, LocalDate to) {
        return mapper.listRuns(typeCd, from, to);
    }
}
