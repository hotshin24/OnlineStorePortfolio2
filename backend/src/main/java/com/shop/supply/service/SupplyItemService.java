package com.shop.supply.service;

import com.shop.common.history.DataChangeLog;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.supply.domain.SupplyItemRow;
import com.shop.supply.mapper.SupplyMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 운영자재 품목 (창고 WC-101~WC-128 A). 포장재와 수선 부자재. 코드는 SP + 4자리로 서버가 매기고 다시 쓰지 않는다.
 * 새 품목은 준비 중(USE_YN = N)이고 사용 시작을 눌러야 창고에 놓을 수 있다. 종류, 단위, 박스 규격은 등록한 뒤 바꾸지 않는다(원장의 수량이 다른 뜻이 된다).
 * 같은 규격의 박스는 하나만 사용 중일 수 있다. 하루 사용량을 그 품목에서 빼기 때문이다 (WC-116 A).
 */
@Service
public class SupplyItemService {

    static final Set<String> REPAIR = Set.of("BUTTON", "THREAD", "ZIPPER", "OTHER_REPAIR_MATERIAL");
    static final Set<String> TYPES = Set.of("BOX", "POLY_BAG", "CUSHIONING", "TAPE", "LABEL", "BUTTON", "THREAD", "ZIPPER", "OTHER_REPAIR_MATERIAL");
    static final Set<String> UNITS = Set.of("PIECE", "ROLL", "SHEET");
    static final Set<String> SIZES = Set.of("SMALL", "MEDIUM", "LARGE", "EXTRA_LARGE");
    static final Set<String> STOPS = Set.of("OPERATION_ENDED", "REPLACED", "OTHER");

    public record NewItem(String supplyItemNm, String supplyItemTypeCd, String stockUnitCd, Integer inboundPackQty, String boxSizeCd, Long defaultVendorId) {}

    public record EditItem(long rowVer, String supplyItemNm, Integer inboundPackQty, Long defaultVendorId) {}

    private final SupplyMapper mapper;
    private final NamedLock names;
    private final DataChangeLog changeLog;
    private final Clock clock;

    public SupplyItemService(SupplyMapper mapper, NamedLock names, DataChangeLog changeLog, Clock clock) {
        this.mapper = mapper;
        this.names = names;
        this.changeLog = changeLog;
        this.clock = clock;
    }

    @Transactional
    public long register(NewItem f) {
        if (f.supplyItemTypeCd() == null || !TYPES.contains(f.supplyItemTypeCd())) throw invalid("운영자재 종류를 골라 주세요.");
        if (f.stockUnitCd() == null || !UNITS.contains(f.stockUnitCd())) throw invalid("재고 단위는 개, 롤, 장입니다.");
        boolean box = "BOX".equals(f.supplyItemTypeCd());
        if (box != (f.boxSizeCd() != null) || box && !SIZES.contains(f.boxSizeCd())) throw invalid("박스면 규격을 고르고, 박스가 아니면 비워 주세요.");
        SupplyItemRow r = new SupplyItemRow();
        r.supplyItemTypeCd = f.supplyItemTypeCd();
        r.stockUnitCd = f.stockUnitCd();
        r.boxSizeCd = f.boxSizeCd();
        common(r, f.supplyItemNm(), f.inboundPackQty(), f.defaultVendorId());
        r.useYn = "N";
        r.itemStopReasonCd = "PREPARING";
        r.useStatusChangedAt = now();
        names.lock(List.of("SUPPLY_ITEM_CD"));
        String max = mapper.maxItemCd();
        int n = max == null ? 1 : Integer.parseInt(max.substring(2)) + 1;
        if (n > 9999) throw new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "운영자재 코드를 모두 썼습니다.");
        r.supplyItemCd = "SP%04d".formatted(n);
        mapper.insertItem(r);
        return r.supplyItemId;
    }

    @Transactional
    public void edit(long id, EditItem f) {
        SupplyItemRow r = lock(id, f.rowVer());
        common(r, f.supplyItemNm(), f.inboundPackQty(), f.defaultVendorId());
        save(r);
    }

    @Transactional
    public void start(long id, long rowVer) {
        SupplyItemRow r = lock(id, rowVer);
        if ("Y".equals(r.useYn)) throw new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "이미 사용 중입니다.");
        if (r.boxSizeCd != null) {
            names.lock(List.of("SUPPLY_BOX:" + r.boxSizeCd));
            String other = mapper.findActiveBoxItem(r.boxSizeCd, id);
            if (other != null) throw new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "같은 규격의 박스 " + other + "이(가) 사용 중입니다. 먼저 사용 중지해 주세요.", Map.of("supplyItemCd", other));
        }
        change(r, "Y", null, null);
    }

    /** 사용 중지. 이미 놓인 재고와 원장은 그대로 쓴다 (WC-123 A) */
    @Transactional
    public void stop(long id, long rowVer, String reasonCd, String reason) {
        SupplyItemRow r = lock(id, rowVer);
        if ("N".equals(r.useYn)) throw new BusinessException(ErrorCode.SUPPLY_STATE_CONFLICT, "사용 중인 품목이 아닙니다.");
        if (reasonCd == null || !STOPS.contains(reasonCd)) throw invalid("사용 중지 사유를 골라 주세요.");
        String cn = reason == null || reason.isBlank() ? null : reason.strip();
        if ("OTHER".equals(reasonCd) && cn == null || cn != null && cn.length() > 334) throw invalid("상세 사유는 1~334자입니다.");
        change(r, "N", reasonCd, cn);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String typeCd, String useYn, String q) {
        return CamelRows.all(mapper.findItems(typeCd, useYn, q == null || q.isBlank() ? null : q.strip()));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> item(long id) {
        Map<String, Object> r = mapper.findItem(id);
        if (r == null) throw notFound(id);
        return CamelRows.one(r);
    }

    private void change(SupplyItemRow r, String useYn, String reasonCd, String reason) {
        Map<String, Object[]> c = new LinkedHashMap<>();
        c.put("USE_YN", new Object[]{r.useYn, useYn});
        if (!Objects.equals(r.itemStopReasonCd, reasonCd)) c.put("ITEM_STOP_REASON_CD", new Object[]{r.itemStopReasonCd, reasonCd});
        r.useYn = useYn;
        r.itemStopReasonCd = reasonCd;
        r.itemStopReasonCn = reason;
        r.useStatusChangedAt = now();
        save(r);
        changeLog.record("SCM_SUPPLY_ITEM", r.supplyItemId, c, "SCREEN", null, null, r.useStatusChangedAt);
    }

    private void common(SupplyItemRow r, String name, Integer pack, Long vendor) {
        String n = name == null ? "" : name.strip();
        if (n.isEmpty() || n.length() > 34) throw invalid("이름은 1~34자입니다.");
        if (pack != null && pack < 1) throw invalid("입고 묶음 수량은 1 이상입니다.");
        if (vendor != null && !vendor.equals(r.defaultVendorId) && !mapper.usableVendor(vendor)) throw invalid("사용 중인 외부 업체가 아닙니다.");
        r.supplyItemNm = n;
        r.inboundPackQty = pack;
        r.defaultVendorId = vendor;
    }

    private SupplyItemRow lock(long id, long rowVer) {
        SupplyItemRow r = mapper.lockItem(id);
        if (r == null) throw notFound(id);
        if (r.rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 관리자가 먼저 고쳤습니다. 다시 불러와 주세요.");
        return r;
    }

    private void save(SupplyItemRow r) {
        if (mapper.updateItem(r) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 관리자가 먼저 고쳤습니다. 다시 불러와 주세요.");
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    static BusinessException notFound(long id) { return new BusinessException(ErrorCode.SUPPLY_NOT_FOUND, "운영자재가 없습니다: " + id); }

    static BusinessException invalid(String m) { return new BusinessException(ErrorCode.SUPPLY_INPUT_INVALID, m); }
}
