package com.shop.warehouse.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.excel.ExcelForm;
import com.shop.common.excel.ExcelForm.Line;
import com.shop.common.excel.ExcelForm.RowError;
import com.shop.common.history.DataChangeLog;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.warehouse.domain.WarehouseLocationRow;
import com.shop.warehouse.domain.WarehouseRow;
import com.shop.warehouse.mapper.WarehouseMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 창고 정보 수정·사용 중지, 로케이션 등록·용도 변경·사용 중지·엑셀 (창고 WC-1~WC-12, 구현 IM-619 A·IM-623 A·IM-624 A).
 * <ul>
 *   <li>창고 행 추가와 코드·역할·고객 출고 여부는 Flyway로만 바꾼다 (WC-11 A). 출고 센터 교체는 아직 없다 (IM-619 A).</li>
 *   <li>창고 중지는 재고·확보·입고 예정·출고 요청이 모두 없을 때만. 창고 행을 FOR UPDATE로 잠그고 센다 (WC-6 A).</li>
 *   <li>로케이션 코드는 등록한 뒤 바꾸지 않는다. 대표 로케이션으로 쓰는 현재고가 있으면 중지도 용도 변경도 막는다 (WC-10 A, IM-624 A).</li>
 *   <li>행 버전이 없어 화면에서 본 수정 일시와 같은지 확인한다 (상품 마스터 IM-483 A와 같은 규칙).</li>
 * </ul>
 */
@Service
public class WarehouseSetupService {

    /** 1차에 쓰는 용도 (IC-354 A, WC-12 A). 보류·반품 입고는 2차, 포장 대기·고객 물품은 4차 */
    public static final Map<String, String> USAGES = orderedMap("STORAGE_PICKING", "보관·피킹", "INSPECTION_PENDING", "검수 대기", "DEFECTIVE", "불량");
    public static final Set<String> STOP_REASONS = Set.of("RACK_REMOVED", "LAYOUT_CHANGED", "DAMAGED_REPAIR", "OTHER");
    public static final List<String> HEADERS = List.of("창고 코드", "구역", "열", "단", "칸", "용도");
    public static final int EXCEL_MAX = 2_000;
    static final Pattern PART = Pattern.compile("[A-Z0-9]{1,5}");
    /** 응답 키 → 컬럼 (창고) */
    static final Map<String, String> COLUMNS = orderedMap("warehouseNm", "WAREHOUSE_NM", "waybillDisplayNm", "WAYBILL_DISPLAY_NM", "postalCodeVal", "POSTAL_CODE_VAL",
            "roadAddr", "ROAD_ADDR", "detailAddr", "DETAIL_ADDR", "representativePhoneNo", "REPRESENTATIVE_PHONE_NO",
            "courierCustomerCd", "COURIER_CUSTOMER_CD", "courierPickupBranchCd", "COURIER_PICKUP_BRANCH_CD", "responsibleAdminUserId", "RESPONSIBLE_ADMIN_USER_ID");

    public record WarehouseInput(String warehouseNm, String waybillDisplayNm, String postalCodeVal, String roadAddr, String detailAddr,
                                 String representativePhoneNo, String courierCustomerCd, String courierPickupBranchCd, Long responsibleAdminUserId,
                                 LocalDateTime expectUpdatedAt) {}

    public record LocationInput(String zoneCd, String aisleCd, String levelCd, String binCd, String locationUsageCd) {}

    public record LocationPage(int page, int size, long totalCnt, List<Map<String, Object>> items) {}

    public record LocationCheckRow(int rowNo, long warehouseId, String warehouseCd, String locationCd, String locationUsageCd) {}

    public record LocationCheck(int totalCnt, List<RowError> errors, List<LocationCheckRow> rows) {}

    private record Parsed(int total, List<LocationCheckRow> views, List<WarehouseLocationRow> rows, List<RowError> errors) {}

    private final WarehouseMapper mapper;
    private final DataChangeLog changes;
    private final Clock clock;

    public WarehouseSetupService(WarehouseMapper mapper, DataChangeLog changes, Clock clock) {
        this.mapper = mapper;
        this.changes = changes;
        this.clock = clock;
    }

    // ================================================================ 창고

    /** scopes에 -1이 있으면 전체 담당 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> warehouses(List<Long> scopes) {
        if (!scopes.contains(-1L) && scopes.isEmpty()) return List.of();
        return mapper.findWarehouses(scopes.contains(-1L) ? null : scopes).stream().map(WarehouseSetupService::norm).toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> activeAdmins() {
        return mapper.findActiveAdmins();
    }

    public Map<String, Object> warehouse(long id) {
        List<Map<String, Object>> r = mapper.findWarehouses(List.of(id));
        if (r.isEmpty()) throw new BusinessException(ErrorCode.WAREHOUSE_NOT_FOUND, "없는 창고입니다: " + id);
        Map<String, Object> o = norm(r.get(0));
        o.put("adminCandidates", mapper.findActiveAdmins());
        return o;
    }

    /** @return 바뀐 칸 이름 (컬럼) */
    @Transactional
    public List<String> update(long id, WarehouseInput in) {
        requireAdmin();
        Map<String, Object> cur = lock(id, in.expectUpdatedAt());
        WarehouseRow r = new WarehouseRow();
        r.warehouseId = id;
        r.warehouseNm = need(in.warehouseNm(), 34, "창고 이름");
        r.waybillDisplayNm = need(in.waybillDisplayNm(), 34, "송장 표시 이름");
        r.postalCodeVal = need(in.postalCodeVal(), 5, "우편번호");
        r.roadAddr = need(in.roadAddr(), 100, "도로명 주소");
        r.detailAddr = opt(in.detailAddr(), 100, "상세 주소");
        r.representativePhoneNo = need(in.representativePhoneNo(), 20, "대표 전화번호");
        r.courierCustomerCd = opt(in.courierCustomerCd(), 30, "택배사 고객 코드");
        r.courierPickupBranchCd = opt(in.courierPickupBranchCd(), 30, "집화 영업소 코드");
        r.responsibleAdminUserId = in.responsibleAdminUserId();
        if (!r.postalCodeVal.matches("[0-9]{5}")) throw invalid("우편번호는 숫자 5자리입니다.");
        if (!r.representativePhoneNo.matches("[0-9-]{8,20}")) throw invalid("대표 전화번호는 숫자와 하이픈 8~20자입니다.");
        if ("Y".equals(cur.get("customerShipmentYn")) && r.courierCustomerCd == null) throw invalid("고객 출고를 하는 창고는 택배사 고객 코드가 꼭 필요합니다 (WC-5 A).");
        Object curAdmin = cur.get("responsibleAdminUserId");
        if (r.responsibleAdminUserId != null && !Objects.equals(str(curAdmin), str(r.responsibleAdminUserId))
                && mapper.findActiveAdmins().stream().noneMatch(a -> ((Number) a.get("adminUserId")).longValue() == r.responsibleAdminUserId))
            throw invalid("담당자는 사용 중인 관리자여야 합니다.");
        Map<String, Object> next = new HashMap<>();
        next.put("warehouseNm", r.warehouseNm);
        next.put("waybillDisplayNm", r.waybillDisplayNm);
        next.put("postalCodeVal", r.postalCodeVal);
        next.put("roadAddr", r.roadAddr);
        next.put("detailAddr", r.detailAddr);
        next.put("representativePhoneNo", r.representativePhoneNo);
        next.put("courierCustomerCd", r.courierCustomerCd);
        next.put("courierPickupBranchCd", r.courierPickupBranchCd);
        next.put("responsibleAdminUserId", r.responsibleAdminUserId);
        List<String> changed = new ArrayList<>();
        Map<String, Object[]> logged = new LinkedHashMap<>();
        COLUMNS.forEach((k, col) -> {
            if (Objects.equals(str(cur.get(k)), str(next.get(k)))) return;
            changed.add(col);
            if (DataChangeLog.isTarget("SCM_WAREHOUSE", col)) logged.put(col, new Object[]{cur.get(k), next.get(k)});
        });
        if (changed.isEmpty()) return changed;
        mapper.updateWarehouse(r);
        if (!logged.isEmpty()) changes.record("SCM_WAREHOUSE", id, logged, "SCREEN", null, null, now());
        return changed;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void stop(long id, LocalDateTime expectUpdatedAt) {
        requireAdmin();
        Map<String, Object> cur = lock(id, expectUpdatedAt);
        if ("N".equals(cur.get("useYn"))) throw new BusinessException(ErrorCode.MASTER_CHANGED, "이미 사용 중지한 창고입니다.");
        Map<String, Object> blockers = new TreeMap<>(mapper.countBlockers(id));
        blockers.values().removeIf(v -> ((Number) v).longValue() == 0);
        if (!blockers.isEmpty())
            throw new BusinessException(ErrorCode.WAREHOUSE_IN_USE, "재고나 진행 중인 일이 남아 중지할 수 없습니다.", Map.of("blockers", blockers));
        use(id, "Y", "N");
    }

    @Transactional
    public void resume(long id, LocalDateTime expectUpdatedAt) {
        requireAdmin();
        Map<String, Object> cur = lock(id, expectUpdatedAt);
        if ("Y".equals(cur.get("useYn"))) throw new BusinessException(ErrorCode.MASTER_CHANGED, "이미 사용 중인 창고입니다.");
        use(id, "N", "Y");
    }

    private void use(long id, String before, String after) {
        WarehouseRow r = new WarehouseRow();
        r.warehouseId = id;
        r.useYn = after;
        r.useStatusChangedAt = now();
        mapper.updateWarehouseUse(r);
        changes.record("SCM_WAREHOUSE", id, Map.of("USE_YN", new Object[]{before, after}), "SCREEN", null, null, r.useStatusChangedAt);
    }

    private Map<String, Object> lock(long id, LocalDateTime expect) {
        Map<String, Object> m = mapper.lockWarehouse(id);
        if (m == null) throw new BusinessException(ErrorCode.WAREHOUSE_NOT_FOUND, "없는 창고입니다: " + id);
        return expect(norm(m), expect);
    }

    // ================================================================ 로케이션

    @Transactional(readOnly = true)
    public LocationPage locations(long warehouseId, String usageCd, String useYn, String keyword, Integer page, Integer size) {
        int p = page == null ? 1 : page, s = size == null ? 50 : size;
        if (p < 1 || s < 1 || s > 200) throw locInvalid("쪽 번호는 1부터, 한 쪽은 200행까지입니다.");
        String k = keyword == null || keyword.isBlank() ? null : keyword.trim().toUpperCase(Locale.ROOT);
        return new LocationPage(p, s, mapper.countLocations(warehouseId, blank(usageCd), blank(useYn), k),
                mapper.findLocations(warehouseId, blank(usageCd), blank(useYn), k, (p - 1) * s, s).stream().map(WarehouseSetupService::norm).toList());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> location(long id) {
        Map<String, Object> m = mapper.findLocation(id);
        if (m == null) throw new BusinessException(ErrorCode.LOCATION_NOT_FOUND, "없는 로케이션입니다: " + id);
        return norm(m);
    }

    @Transactional
    public long addLocation(long warehouseId, LocationInput in) {
        requireAdmin();
        if (mapper.findWarehouses(List.of(warehouseId)).isEmpty()) throw new BusinessException(ErrorCode.WAREHOUSE_NOT_FOUND, "없는 창고입니다: " + warehouseId);
        WarehouseLocationRow r;
        try {
            r = row(warehouseId, in.zoneCd(), in.aisleCd(), in.levelCd(), in.binCd(), in.locationUsageCd());
        } catch (IllegalArgumentException e) {
            throw locInvalid(e.getMessage());
        }
        if (!mapper.findCodes(warehouseId, List.of(r.code())).isEmpty()) throw duplicate(r.code());
        r.useStatusChangedAt = now();
        try {
            mapper.insertLocation(r);
        } catch (DuplicateKeyException e) {   // 같은 순간에 등록한 경우
            throw duplicate(r.code());
        }
        return r.warehouseLocationId;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean changeUsage(long id, String usageCd, LocalDateTime expectUpdatedAt) {
        requireAdmin();
        Map<String, Object> cur = lockLocation(id, expectUpdatedAt);
        if (!USAGES.containsKey(usageCd)) throw locInvalid("1차에 쓰는 용도는 " + USAGES.values() + "입니다.");
        if (usageCd.equals(cur.get("locationUsageCd"))) return false;
        requireNoStock(id, "용도를 바꿀");
        WarehouseLocationRow r = copy(cur);
        r.locationUsageCd = usageCd;
        mapper.updateLocation(r);
        return true;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void stopLocation(long id, String reasonCd, String reasonCn, LocalDateTime expectUpdatedAt) {
        requireAdmin();
        Map<String, Object> cur = lockLocation(id, expectUpdatedAt);
        if ("N".equals(cur.get("useYn"))) throw new BusinessException(ErrorCode.MASTER_CHANGED, "이미 사용 중지한 로케이션입니다.");
        if (reasonCd == null || !STOP_REASONS.contains(reasonCd)) throw locInvalid("중지 사유를 골라 주세요.");
        String cn = blank(reasonCn);
        if ("OTHER".equals(reasonCd) && cn == null) throw locInvalid("기타 사유는 상세 내용을 적어야 합니다.");
        if (cn != null && cn.length() > 334) throw locInvalid("상세 사유는 334자까지입니다.");
        requireNoStock(id, "중지할");
        WarehouseLocationRow r = copy(cur);
        r.useYn = "N";
        r.useStatusChangedAt = now();
        r.locationStopReasonCd = reasonCd;
        r.locationStopReasonCn = cn;
        mapper.updateLocation(r);
    }

    @Transactional
    public void resumeLocation(long id, LocalDateTime expectUpdatedAt) {
        requireAdmin();
        Map<String, Object> cur = lockLocation(id, expectUpdatedAt);
        if ("Y".equals(cur.get("useYn"))) throw new BusinessException(ErrorCode.MASTER_CHANGED, "이미 사용 중인 로케이션입니다.");
        WarehouseLocationRow r = copy(cur);
        r.useYn = "Y";
        r.useStatusChangedAt = now();
        r.locationStopReasonCd = null;
        r.locationStopReasonCn = null;
        mapper.updateLocation(r);
    }

    // ---------------------------------------------------------------- 엑셀

    @Transactional(readOnly = true)
    public LocationCheck checkExcel(byte[] file, List<Long> scopes) {
        requireAdmin();
        Parsed p = parse(file, scopes);
        return new LocationCheck(p.total, p.errors, p.views);
    }

    @Transactional
    public int saveExcel(byte[] file, List<Long> scopes) {
        requireAdmin();
        Parsed p = parse(file, scopes);
        ExcelForm.rejectIfAny(p.errors);
        LocalDateTime now = now();
        for (WarehouseLocationRow r : p.rows) {
            r.useStatusChangedAt = now;
            try {
                mapper.insertLocation(r);
            } catch (DuplicateKeyException e) {
                throw duplicate(r.code());
            }
        }
        return p.rows.size();
    }

    private Parsed parse(byte[] file, List<Long> scopes) {
        List<Line> lines = ExcelForm.read(file, HEADERS, EXCEL_MAX);
        Map<String, Long> whs = new HashMap<>();
        for (Map<String, Object> w : mapper.findWarehouses(null)) whs.put((String) w.get("warehouseCd"), ((Number) w.get("warehouseId")).longValue());
        List<RowError> errors = new ArrayList<>();
        LinkedHashMap<Integer, WarehouseLocationRow> ok = new LinkedHashMap<>();
        Map<Integer, String> cds = new HashMap<>();
        Map<String, Integer> seen = new HashMap<>();
        for (Line l : lines) {
            try {
                Long wid = whs.get(l.get(0));
                if (wid == null) throw new IllegalArgumentException("없는 창고 코드입니다: " + l.get(0));
                if (!scopes.contains(-1L) && !scopes.contains(wid)) throw new IllegalArgumentException("담당 창고가 아닙니다: " + l.get(0));
                String usage = l.get(5);
                for (Map.Entry<String, String> u : USAGES.entrySet()) if (u.getValue().equals(usage)) usage = u.getKey();   // 한글 이름도 받음
                WarehouseLocationRow r = row(wid, l.get(1), l.get(2), l.get(3), l.get(4), usage);
                Integer before = seen.putIfAbsent(wid + ":" + r.code(), l.rowNo());
                if (before != null) throw new IllegalArgumentException(before + "번째 줄과 같은 로케이션입니다: " + r.code());
                ok.put(l.rowNo(), r);
                cds.put(l.rowNo(), l.get(0));
            } catch (IllegalArgumentException e) {
                errors.add(new RowError(l.rowNo(), e.getMessage()));
            }
        }
        for (Long wid : new TreeSet<>(ok.values().stream().map(r -> r.warehouseId).toList())) {
            Set<String> exist = new HashSet<>(mapper.findCodes(wid, ok.values().stream().filter(r -> r.warehouseId == wid).map(WarehouseLocationRow::code).toList()));
            ok.entrySet().removeIf(x -> {
                if (x.getValue().warehouseId != wid || !exist.contains(x.getValue().code())) return false;
                errors.add(new RowError(x.getKey(), "이미 있는 로케이션입니다: " + x.getValue().code()));
                return true;
            });
        }
        errors.sort(Comparator.comparingInt(RowError::rowNo));
        List<LocationCheckRow> views = ok.entrySet().stream().map(x -> new LocationCheckRow(x.getKey(), x.getValue().warehouseId, cds.get(x.getKey()),
                x.getValue().code(), x.getValue().locationUsageCd)).toList();
        return new Parsed(lines.size(), views, List.copyOf(ok.values()), errors);
    }

    private static WarehouseLocationRow row(long warehouseId, String zone, String aisle, String level, String bin, String usage) {
        WarehouseLocationRow r = new WarehouseLocationRow();
        r.warehouseId = warehouseId;
        r.zoneCd = part(zone, "구역");
        r.aisleCd = part(aisle, "열");
        r.levelCd = part(level, "단");
        r.binCd = blank(bin) == null ? null : part(bin, "칸");
        if (usage == null || !USAGES.containsKey(usage)) throw new IllegalArgumentException("용도는 " + String.join(", ", USAGES.values()) + " 중 하나입니다.");
        r.locationUsageCd = usage;
        return r;
    }

    private static String part(String v, String name) {
        String s = blank(v);
        if (s == null || !PART.matcher(s).matches()) throw new IllegalArgumentException(name + "은(는) 영문 대문자·숫자 1~5자입니다: " + v);
        return s;
    }

    private Map<String, Object> lockLocation(long id, LocalDateTime expect) {
        Map<String, Object> m = mapper.lockLocation(id);
        if (m == null) throw new BusinessException(ErrorCode.LOCATION_NOT_FOUND, "없는 로케이션입니다: " + id);
        return expect(norm(m), expect);
    }

    /** 로케이션을 잠근 뒤 센다. 대표 지정은 로케이션을 공유 잠금으로 먼저 잡으므로 엇갈리지 않는다 */
    private void requireNoStock(long id, String what) {
        long n = mapper.countStocksAt(id);
        if (n > 0) throw new BusinessException(ErrorCode.LOCATION_IN_USE, "대표 로케이션으로 쓰는 현재고가 " + n + "건 있어 " + what + " 수 없습니다. 먼저 대표 로케이션을 바꾸세요.", Map.of("stockCnt", n));
    }

    private static WarehouseLocationRow copy(Map<String, Object> m) {
        WarehouseLocationRow r = new WarehouseLocationRow();
        r.warehouseLocationId = ((Number) m.get("warehouseLocationId")).longValue();
        r.warehouseId = ((Number) m.get("warehouseId")).longValue();
        r.locationUsageCd = (String) m.get("locationUsageCd");
        r.useYn = (String) m.get("useYn");
        r.useStatusChangedAt = (LocalDateTime) m.get("useStatusChangedAt");
        r.locationStopReasonCd = (String) m.get("locationStopReasonCd");
        r.locationStopReasonCn = (String) m.get("locationStopReasonCn");
        return r;
    }

    // ================================================================ 도우미

    private static Map<String, Object> expect(Map<String, Object> cur, LocalDateTime expect) {
        if (!Objects.equals(cur.get("updatedAt"), expect)) throw new BusinessException(ErrorCode.MASTER_CHANGED, "다른 관리자가 먼저 바꿨습니다. 다시 불러오세요.");
        return cur;
    }

    private static Map<String, Object> norm(Map<String, Object> r) {
        Map<String, Object> o = new LinkedHashMap<>();
        r.forEach((k, v) -> {
            if (v instanceof java.sql.Timestamp t) v = t.toLocalDateTime();
            o.put(k, v instanceof LocalDateTime t ? t.truncatedTo(ChronoUnit.MICROS) : v);
        });
        for (String k : List.of("updatedAt", "responsibleAdminUserId", "responsibleAdminNm", "detailAddr", "courierCustomerCd", "courierPickupBranchCd"))
            if (r.containsKey("warehouseCd")) o.putIfAbsent(k, null);
        for (String k : List.of("updatedAt", "binCd", "locationStopReasonCd", "locationStopReasonCn")) if (r.containsKey("locationCd")) o.putIfAbsent(k, null);
        return o;
    }

    private static String need(String v, int max, String name) {
        String s = opt(v, max, name);
        if (s == null) throw invalid(name + "은(는) 꼭 필요합니다.");
        return s;
    }

    private static String opt(String v, int max, String name) {
        String s = blank(v);
        if (s != null && s.length() > max) throw invalid(name + "은(는) " + max + "자까지입니다.");
        return s;
    }

    private static String blank(String v) { return v == null || v.isBlank() ? null : v.trim(); }

    private static String str(Object v) { return v == null ? null : v.toString(); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static Map<String, String> orderedMap(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return Collections.unmodifiableMap(m);
    }

    private static void requireAdmin() {
        if (ActorContext.current().type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "창고·로케이션은 관리자만 바꿀 수 있습니다.");
    }

    private static BusinessException duplicate(String code) { return new BusinessException(ErrorCode.LOCATION_DUPLICATE, "이미 있는 로케이션입니다: " + code); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.WAREHOUSE_INPUT_INVALID, m); }

    private static BusinessException locInvalid(String m) { return new BusinessException(ErrorCode.LOCATION_INPUT_INVALID, m); }
}
