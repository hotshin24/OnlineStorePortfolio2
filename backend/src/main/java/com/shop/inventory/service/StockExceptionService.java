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
 * 처리 내용은 필수이고 기존 내용 뒤에 덧붙인다. 행 버전으로 저장해 그 사이 배치가 다시 찾아 고쳤으면 409 (IC-493 A). 조정 완료는 실사 조정 API가 닫거나,
 * 피킹 결품을 다시 찾아도 없을 때 재고를 건드리지 않고 닫는다. 결품 때 이미 정상 수량을 뺀 원장이 있어야 한다 (STB-121, IC-522 A).
 */
@Service
public class StockExceptionService {

    public static final Set<String> RECON_TYPES = Set.of("INV_WMS_RECONCILIATION", "INTERNAL_RECONCILIATION_PHYSICAL", "INTERNAL_RECONCILIATION_COMMITMENT",
            "INTERNAL_RECONCILIATION_INBOUND_PLAN", "INTERNAL_RECONCILIATION_HOLD", "INTERNAL_RECONCILIATION_TRANSFER", "INTERNAL_RECONCILIATION_MONTHLY");
    public static final Set<String> SIGNAL_TYPES = Set.of("EXPIRED_RESERVATION", "INSPECTION_BACKLOG", "OVERDUE_INBOUND_PLAN", "LONG_HOLD",
            "RESTOCK_DEMAND", "LOW_STOCK");
    public static final int HANDLING_MAX = 300, LOCATION_MAX = 10, LOCATION_LEN = 20;

    public enum Close { NO_ADJUSTMENT, RESOLVED, ADJUSTED }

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

    /**
     * 피킹 결품을 다시 찾아도 없을 때 조정 완료로 닫는다 (STB-121, IM-1601 A). 다시 찾아본 위치를 하나 이상 받아 처리 내용에 "[위치 A-01-02, A-01-03]" 모양으로 남긴다.
     */
    @Transactional
    public StockExceptionView closePickShortage(long id, List<String> locations, String handlingCn, long rowVer) {
        return close(id, Close.ADJUSTED, handlingCn, rowVer, checkedLocations(locations));
    }

    /** 다시 찾아본 위치: 앞뒤 빈칸을 빼고 겹친 것을 지워 이어 적는다. 비었거나 너무 길면 거절 */
    public static String checkedLocations(List<String> locations) {
        if (locations == null || locations.isEmpty() || locations.size() > LOCATION_MAX) throw invalid("다시 찾아본 위치를 1~" + LOCATION_MAX + "곳 적어 주세요.");
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (String l : locations) {
            String x = l == null ? "" : l.strip();
            if (x.isEmpty() || x.length() > LOCATION_LEN || x.chars().anyMatch(c -> c == '[' || c == ']' || Character.isISOControl(c)))
                throw invalid("위치는 한 곳에 1~" + LOCATION_LEN + "자이고 대괄호와 줄바꿈은 쓸 수 없습니다.");
            out.add(x);
        }
        return String.join(", ", out);
    }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.STOCK_EXCEPTION_INPUT_INVALID, m); }

    @Transactional
    public StockExceptionView close(long id, Close kind, String handlingCn, long rowVer) {
        if (kind == Close.ADJUSTED) throw new IllegalArgumentException("조정 완료는 closePickShortage로 닫는다");
        return close(id, kind, handlingCn, rowVer, null);
    }

    private StockExceptionView close(long id, Close kind, String handlingCn, long rowVer, String locations) {
        var a = ActorContext.current();
        if (a.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "재고 예외는 관리자만 처리합니다.");
        String cn = handlingCn == null ? "" : handlingCn.strip();
        if (cn.isEmpty() || cn.length() > HANDLING_MAX)
            throw new BusinessException(ErrorCode.STOCK_EXCEPTION_INPUT_INVALID, "처리 내용은 1~" + HANDLING_MAX + "자입니다.");
        StockExceptionView v = detail(id);
        boolean allowed = switch (kind) {
            case NO_ADJUSTMENT -> RECON_TYPES.contains(v.stockExceptionTypeCd) || "FIELD_DISCOVERY".equals(v.stockExceptionTypeCd);
            case RESOLVED -> SIGNAL_TYPES.contains(v.stockExceptionTypeCd);
            case ADJUSTED -> "FIELD_DISCOVERY".equals(v.stockExceptionTypeCd);
        };
        if (!allowed || !"CHECKING".equals(v.stockExceptionStatusCd))
            throw new BusinessException(ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT, "재고 예외 " + id + "은(는) " + v.stockExceptionTypeCd + "·"
                    + v.stockExceptionStatusCd + "이라 " + kind + "로 처리할 수 없습니다.");
        int missing = "FIELD_DISCOVERY".equals(v.stockExceptionTypeCd) ? -mapper.sumPickShortage(id) : 0;
        if (kind == Close.NO_ADJUSTMENT && missing > 0) throw new BusinessException(ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT,
                "피킹 결품으로 이미 재고를 " + missing + "개 뺀 예외라 조정 없음으로 닫을 수 없습니다. 다시 찾아도 없으면 피킹 결품 조정 완료로, 찾았으면 실사 조정으로 처리해 주세요.");
        if (kind == Close.ADJUSTED) {
            // 결품 때 이미 뺀 수량. 여기서는 재고도 원장도 바꾸지 않는다
            if (missing <= 0) throw new BusinessException(ErrorCode.STOCK_EXCEPTION_STATE_CONFLICT,
                    "이 예외에는 피킹 결품으로 재고를 뺀 원장이 없습니다. 실사 조정이나 조정 없음으로 처리해 주세요.");
            cn = "[피킹 결품 " + missing + "개, 다시 찾아도 없음. 결품 때 이미 뺌] [위치 " + locations + "] " + cn;
        }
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
