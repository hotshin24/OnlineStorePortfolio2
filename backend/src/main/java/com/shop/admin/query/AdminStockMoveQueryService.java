package com.shop.admin.query;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.mapper.StockMoveAdminMapper;
import com.shop.inventory.mapper.StockMoveAdminMapper.ConversionFilter;
import com.shop.inventory.mapper.StockMoveAdminMapper.TransferFilter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 관리자 창고 이동·세트 풀기·되묶기 조회 (관리자 06).
 * <ul>
 *   <li>이동 목록: 상품·창고 이름, 검색 조건, 쪽 번호 + 총건수. 출발·도착 중 하나라도 담당 창고인 이동만 (IM-589 A, AD-44 B).</li>
 *   <li>이동 상세: 이동, 걸린 주문 확보(주문번호), 원장(분실 정리의 실사 조정 행 포함) (IM-589 A).</li>
 *   <li>세트: 상품 메뉴 권한 없이 재고 조회 권한으로 세트 목록·구성품·판매 가능·최대 수량·작업 기준을 읽는다 (IM-590 A).</li>
 *   <li>세트 처리 목록: 원장을 요청 키로 모아 1건씩, 정정 여부와 정정 뒤 수량 (IM-591 A). 기간 기본 최근 30일, 최대 366일.</li>
 * </ul>
 * 개인정보가 없어 조회 사유·접속 기록은 받지 않는다.
 */
@Service
@Transactional(readOnly = true)
public class AdminStockMoveQueryService {

    public static final int PAGE_DEFAULT = 50;
    public static final int PAGE_MAX = 200;
    public static final int CONVERSION_DEFAULT_DAYS = 30;
    public static final int CONVERSION_MAX_DAYS = 366;
    static final Set<String> STATUSES = Set.of("PLANNED", "PARTIALLY_RECEIVED", "COMPLETED", "CANCELED");

    public record TransferSearch(String status, Long fromWarehouseId, Long toWarehouseId, LocalDate plannedFrom, LocalDate plannedTo,
                                 String styleNo, String skuNo, boolean overdue, boolean lossPending, boolean decisionPending) {
        public TransferSearch(String status, Long fromWarehouseId, Long toWarehouseId, LocalDate plannedFrom, LocalDate plannedTo, String styleNo, String skuNo, boolean overdue, boolean lossPending) {
            this(status, fromWarehouseId, toWarehouseId, plannedFrom, plannedTo, styleNo, skuNo, overdue, lossPending, false);
        }
    }

    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items) {}

    public record TransferDetail(Map<String, Object> transfer, List<Map<String, Object>> commitments, List<Map<String, Object>> ledgers) {}

    /** maxBreakdownQty·maxAssemblyQty: 지금 수량으로 할 수 있는 최대 세트 수. 현재고 행이 없거나 구성 확인 전이면 0이고 problem에 이유 */
    public record SetInfo(Map<String, Object> set, List<Map<String, Object>> components, int maxBreakdownQty, int maxAssemblyQty, String problem) {}

    private final StockMoveAdminMapper mapper;
    private final Clock clock;

    public AdminStockMoveQueryService(StockMoveAdminMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    /** scopes: 담당 창고 ID 목록, 전체 담당이면 -1 포함 */
    /** 주문 담당이 정해야 하는 이동 (STB-109). 창고 범위 없이 모두: 주문을 보는 권한이다 */
    public Page shortages(Integer page, Integer size) {
        return transfers(new TransferSearch(null, null, null, null, null, null, null, false, false, true), page, size, List.of(-1L));
    }

    public Map<String, Object> shortage(long planId, com.shop.inventory.service.StockTransferService.ShortagePreview v, java.util.function.Function<List<Long>, Map<Long, LocalDate>> dueDates, String blockedReason) {
        List<Long> ids = java.util.stream.Stream.concat(v.cancels().stream(), v.converts().stream()).map(x -> x.orderItemId()).distinct().toList();
        Map<Long, LocalDate> due = dueDates.apply(ids);
        Map<Long, Map<String, Object>> orders = new java.util.HashMap<>();
        if (!ids.isEmpty()) for (Map<String, Object> o : mapper.findShortageOrders(ids)) orders.put(((Number) o.get("orderItemId")).longValue(), o);
        java.util.function.Function<List<com.shop.inventory.service.StockTransferService.Allotted>, List<Map<String, Object>>> lines = list -> list.stream().map(x -> {
            Map<String, Object> m = new java.util.LinkedHashMap<>(orders.get(x.orderItemId()));
            m.put("qty", x.qty());
            m.put("shipDueDt", due.get(x.orderItemId()));
            return m;
        }).toList();
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("inboundPlanId", planId);
        out.put("heldQty", v.heldQty());
        out.put("cancelQty", v.cancelQty());
        out.put("blockedReason", blockedReason);
        out.put("cancels", lines.apply(v.cancels()));
        out.put("converts", lines.apply(v.converts()));
        return out;
    }

    public Page transfers(TransferSearch s, Integer page, Integer size, List<Long> scopes) {
        int pg = page(page), sz = size(size);
        if (s.status() != null && !STATUSES.contains(s.status())) throw invalid("이동 상태 " + s.status() + "은(는) 없습니다.");
        period(s.plannedFrom(), s.plannedTo());
        if (scopes.isEmpty()) return new Page(pg, sz, 0, List.of());
        TransferFilter f = new TransferFilter();
        f.scopeIds = scopes.contains(-1L) ? null : scopes;
        f.status = s.status();
        f.fromWarehouseId = s.fromWarehouseId();
        f.toWarehouseId = s.toWarehouseId();
        f.plannedFrom = s.plannedFrom();
        f.plannedTo = s.plannedTo();
        f.styleNo = blank(s.styleNo());
        f.skuNo = blank(s.skuNo());
        f.overdue = s.overdue();
        f.lossPending = s.lossPending();
        f.decisionPending = s.decisionPending();
        f.now = now();
        long total = mapper.countTransfers(f);
        return new Page(pg, sz, total, total == 0 ? List.of() : mapper.findTransfers(f, (pg - 1) * sz, sz));
    }

    /** 창고 범위 검사는 컨트롤러가 먼저 한다 */
    public TransferDetail transfer(long id) {
        Map<String, Object> t = mapper.findTransfer(id, now());
        if (t == null) throw new BusinessException(ErrorCode.TRANSFER_NOT_FOUND, "창고 이동이 없습니다: " + id);
        return new TransferDetail(t, mapper.findTransferCommitments(id), mapper.findTransferLedgers(id));
    }

    public List<Map<String, Object>> setSkus() {
        return mapper.findSetSkus();
    }

    public SetInfo setInfo(long skuId, long warehouseId) {
        Map<String, Object> set = mapper.findSetSku(skuId, warehouseId);
        if (set == null) throw new BusinessException(ErrorCode.SET_CONVERSION_INVALID, "세트 SKU가 아닙니다: " + skuId);
        List<Map<String, Object>> comps = mapper.findSetComponents(skuId, warehouseId);
        int pieces = num(set.get("PIECE_QTY"));
        boolean complete = comps.size() == pieces;
        for (int i = 0; complete && i < pieces; i++) complete = num(comps.get(i).get("PIECE_SN")) == i + 1;
        String problem = null;
        if (!complete) problem = "구성품이 다 등록되지 않은 세트입니다. 상품 담당자에게 세트 구성을 요청하세요.";
        else if (comps.stream().anyMatch(c -> c.get("VERIFIED_AT") == null)) problem = "다른 관리자의 구성 확인을 마치지 않은 세트입니다.";
        else if (set.get("STOCK_ID") == null || comps.stream().anyMatch(c -> c.get("STOCK_ID") == null)) problem = "이 창고에 세트나 구성품의 재고 행이 없습니다.";
        if (problem != null) return new SetInfo(set, comps, 0, 0, problem);
        int assembly = Integer.MAX_VALUE;
        for (Map<String, Object> c : comps) {
            int per = num(c.get("COMPONENT_QTY"));
            assembly = Math.min(assembly, Math.min(num(c.get("AVAILABLE_QTY")) / per,
                    (num(c.get("BREAKDOWN_COMPONENT_TOTAL_QTY")) - num(c.get("REPACK_COMPONENT_TOTAL_QTY"))) / per));
        }
        return new SetInfo(set, comps, Math.max(num(set.get("AVAILABLE_QTY")), 0), Math.max(assembly, 0), null);
    }

    public Page conversions(Long warehouseId, String kind, String skuNo, LocalDate from, LocalDate to, Integer page, Integer size, List<Long> scopes) {
        int pg = page(page), sz = size(size);
        LocalDate end = to == null ? LocalDate.now(clock) : to;
        LocalDate start = from == null ? end.minusDays(CONVERSION_DEFAULT_DAYS) : from;
        period(start, end);
        if (ChronoUnit.DAYS.between(start, end) > CONVERSION_MAX_DAYS) throw invalid("기간은 최대 " + CONVERSION_MAX_DAYS + "일입니다.");
        ConversionFilter f = new ConversionFilter();
        f.reasons = switch (kind == null ? "" : kind) {
            case "" -> List.of("SET_BREAKDOWN_OUT", "SET_ASSEMBLY_IN");
            case "BREAKDOWN" -> List.of("SET_BREAKDOWN_OUT");
            case "ASSEMBLY" -> List.of("SET_ASSEMBLY_IN");
            default -> throw invalid("종류는 BREAKDOWN, ASSEMBLY입니다.");
        };
        boolean all = scopes.contains(-1L);
        if (warehouseId != null) {
            if (!all && !scopes.contains(warehouseId)) throw new BusinessException(ErrorCode.ADMIN_SCOPE_DENIED, "담당 창고가 아닙니다.");
            f.warehouseIds = List.of(warehouseId);
        } else if (!all) {
            if (scopes.isEmpty()) return new Page(pg, sz, 0, List.of());
            f.warehouseIds = scopes;
        }
        f.skuNo = blank(skuNo);
        f.from = start;
        f.to = end;
        long total = mapper.countConversions(f);
        return new Page(pg, sz, total, total == 0 ? List.of() : mapper.findConversions(f, (pg - 1) * sz, sz));
    }

    // ------------------------------------------------------------------

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static int page(Integer page) {
        int pg = page == null ? 1 : page;
        if (pg < 1 || pg > 1_000_000) throw invalid("쪽 번호는 1부터입니다.");
        return pg;
    }

    private static int size(Integer size) {
        int sz = size == null ? PAGE_DEFAULT : size;
        if (sz < 1 || sz > PAGE_MAX) throw invalid("쪽 크기는 1~" + PAGE_MAX + "입니다.");
        return sz;
    }

    private static void period(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) throw invalid("기간 시작이 끝보다 늦습니다.");
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }

    private static int num(Object o) {
        return ((Number) o).intValue();
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.STOCK_QUERY_INVALID, m);
    }
}
