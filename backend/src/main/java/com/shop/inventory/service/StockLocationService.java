package com.shop.inventory.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.history.DataChangeLog;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.StockLocationRow;
import com.shop.inventory.mapper.StockSetupMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;

/**
 * 현재고 대표 로케이션 지정·변경 (재고 IC-353 재확인 A·IC-354 A·IC-357 C, 구현 IM-619 A).
 * 같은 창고의, 보관·피킹 용도의, 사용 중인 로케이션만. 로케이션을 먼저 공유 잠금으로 잡아 사용 중지와 엇갈리지 않게 한다 (창고 WC-10 A).
 */
@Service
public class StockLocationService {

    private final StockSetupMapper mapper;
    private final DataChangeLog changes;
    private final Clock clock;

    public StockLocationService(StockSetupMapper mapper, DataChangeLog changes, Clock clock) {
        this.mapper = mapper;
        this.changes = changes;
        this.clock = clock;
    }

    /** @param seenLocationId 화면에서 본 대표 로케이션 (없었으면 null). 다르면 409 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> assign(long stockId, Long warehouseLocationId, Long seenLocationId) {
        if (ActorContext.current().type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "대표 로케이션은 관리자만 바꿀 수 있습니다.");
        Map<String, Object> loc = warehouseLocationId == null ? null : mapper.lockLocationShare(warehouseLocationId);
        if (warehouseLocationId != null && loc == null) throw new BusinessException(ErrorCode.LOCATION_NOT_FOUND, "없는 로케이션입니다: " + warehouseLocationId);
        Map<String, Object> st = mapper.lockStockLocation(stockId);
        if (st == null) throw new BusinessException(ErrorCode.STOCK_NOT_FOUND, "없는 현재고입니다: " + stockId);
        Long cur = st.get("warehouseLocationId") == null ? null : ((Number) st.get("warehouseLocationId")).longValue();
        if (!Objects.equals(cur, seenLocationId)) throw new BusinessException(ErrorCode.MASTER_CHANGED, "다른 관리자가 먼저 바꿨습니다. 다시 불러오세요.");
        if (loc != null) {
            if (((Number) loc.get("warehouseId")).longValue() != ((Number) st.get("warehouseId")).longValue()) throw invalid("다른 창고의 로케이션입니다.");
            if (!"STORAGE_PICKING".equals(loc.get("usageCd"))) throw invalid("보관·피킹 용도의 로케이션만 지정할 수 있습니다.");
            if (!"Y".equals(loc.get("useYn"))) throw invalid("사용 중지한 로케이션입니다.");
        }
        if (!Objects.equals(cur, warehouseLocationId)) {
            StockLocationRow r = new StockLocationRow();
            r.stockId = stockId;
            r.warehouseLocationId = warehouseLocationId;
            mapper.updateLocation(r);
            changes.record("INV_STOCK", stockId, Map.of("WAREHOUSE_LOCATION_ID", new Object[]{cur, warehouseLocationId}), "SCREEN", null, null,
                    LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
        }
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("stockId", stockId);
        out.put("warehouseLocationId", warehouseLocationId);
        out.put("locationCd", loc == null ? null : loc.get("locationCd"));
        return out;
    }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.LOCATION_INPUT_INVALID, m); }
}
