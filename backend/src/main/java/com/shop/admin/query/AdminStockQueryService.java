package com.shop.admin.query;

import com.shop.admin.service.ActionLogWriter;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.InventoryPolicy;
import com.shop.inventory.mapper.StockAdminMapper;
import com.shop.inventory.mapper.StockAdminMapper.Filter;
import com.shop.stat.service.StatExcel;
import com.shop.stat.service.StatExcel.Col;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 관리자 재고 현황 조회와 엑셀 (구현 IM-504 A~IM-509 A, 관리자 재고 화면 ①).
 * <ul>
 *   <li>목록(①~⑩, ⑬ 이동 중, ⑮ 합계)·상세(⑯ 1차)·엑셀(⑪). 2차 ⑫ 안전 재고 일괄 변경·⑭ 보류 건은 없음 (IM-504 A).</li>
 *   <li>상품 조건 없이 재고 조건만으로도 찾는다 (IM-505 A). 쪽 번호 + 총건수, 기본 100행·최대 500, 합계는 조건 전체 SUM (IM-506 A).</li>
 *   <li>목록·상세는 담당 창고 행만. 상세의 다른 창고 행은 범위 밖이어도 수량 칸만 보인다 (IM-507 A, AD-44 B).</li>
 *   <li>상세는 원장 최근 50행·진행 중 확보·진행 중 이동·확인 중 예외. 더 거슬러 보는 원장·끝난 확보는 따로 100행씩 (IM-508 A).</li>
 *   <li>엑셀은 최대 10,000행, 관리자 작업 로그 DATA_EXPORT 1행 (IM-509 A). 개인정보가 없어 조회 사유·접속 기록은 받지 않는다.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class AdminStockQueryService {

    public static final int PAGE_DEFAULT = 100;
    public static final int PAGE_MAX = 500;
    public static final int DETAIL_LEDGER = 50;
    public static final int MORE_LIMIT = 100;
    public static final int EXPORT_MAX = 10_000;
    static final Set<String> SORTS = Set.of("ORDERABLE", "SOLD_OUT", "LAST_OUTBOUND", "LAST_INBOUND");
    static final Set<String> GRADES = Set.of("A", "B", "C");
    static final List<String> ACTIVE_COMMITMENTS = List.of("RESERVED", "RESERVED_INBOUND", "ALLOCATED", "WAITING_INBOUND", "WAITING_INBOUND_PLAN");
    static final Set<String> COMMITMENT_STATUSES = Set.of("RESERVED", "RESERVED_INBOUND", "ALLOCATED", "WAITING_INBOUND", "WAITING_INBOUND_PLAN", "CLOSED");

    /** 화면 ① 검색 조건. grades에 A·B·C와 미산정 UNRATED */
    public record Search(Long warehouseId, Long brandId, Long seasonId, String categoryPath, String styleNo, String skuNo, String barcodeNo,
                         List<String> saleStatuses, List<String> grades, String compositionTypeCd, boolean soldOut, boolean availableZero,
                         boolean manualSafety, boolean inspectionPending, boolean defective, boolean hold, boolean openException, String sort) {}

    public record Page(int page, int size, long totalCnt, Map<String, Object> totals, List<Map<String, Object>> items) {}

    public record More(List<Map<String, Object>> items, Long nextBefore) {}

    /** 화면이 처음 읽는 값 (관리자 05, 구현 IM-583 A·IM-586 A): 브랜드·시즌·관리 분류 선택 목록과 실사 조정 승인 기준 수량 */
    public record Options(List<Map<String, Object>> brands, List<Map<String, Object>> seasons, List<Map<String, Object>> categories,
                          int stocktakeApprovalQty) {}

    public record Export(String fileName, byte[] body) {}

    static final List<Col> EXCEL = List.of(new Col("WAREHOUSE_NM", "창고"), new Col("STYLE_NO", "품번"), new Col("STYLE_NM", "상품명"),
            new Col("COLOR_DISPLAY_NM", "컬러"), new Col("SIZE_CD", "사이즈"), new Col("SKU_NO", "SKU 번호"), new Col("BARCODE_NO", "바코드"),
            new Col("SKU_SALE_STATUS_CD", "판매 상태"), new Col("STYLE_COMPOSITION_TYPE_CD", "구성"), new Col("STOCK_GRADE_CD", "등급"),
            new Col("AVAILABLE_QTY", "판매 가능"), new Col("GENERAL_ORDERABLE_QTY", "일반 주문 가능"), new Col("SAFETY_STOCK_QTY", "안전 재고"),
            new Col("SAFETY_STOCK_MANUAL_YN", "안전 재고 수동"), new Col("NORMAL_QTY", "정상"), new Col("RESERVED_QTY", "예약"),
            new Col("ALLOCATED_QTY", "할당"), new Col("INSPECTION_PENDING_QTY", "검수 대기"), new Col("DEFECTIVE_QTY", "불량"),
            new Col("HOLD_QTY", "보류"), new Col("PHYSICAL_TOTAL_QTY", "실물 합계"), new Col("TRANSFER_IN_TRANSIT_QTY", "이동 중 (들어옴)"),
            new Col("OPEN_EXCEPTION_CNT", "확인 중 예외"), new Col("SOLD_OUT_AT", "일반 주문 품절 시작"), new Col("LAST_PRODUCTION_INBOUND_AT", "마지막 생산 입고"),
            new Col("LAST_OUTBOUND_AT", "마지막 출고"));

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final StockAdminMapper mapper;
    private final ActionLogWriter actionLog;
    private final InventoryPolicy policy;
    private final Clock clock;

    public AdminStockQueryService(StockAdminMapper mapper, ActionLogWriter actionLog, InventoryPolicy policy, Clock clock) {
        this.mapper = mapper;
        this.actionLog = actionLog;
        this.policy = policy;
        this.clock = clock;
    }

    /** scopes: 담당 창고 ID 목록, 전체 담당이면 -1 포함 */
    public Page list(Search s, Integer page, Integer size, List<Long> scopes) {
        int pg = page == null ? 1 : page;
        int sz = size == null ? PAGE_DEFAULT : size;
        if (pg < 1 || sz < 1 || sz > PAGE_MAX)
            throw new BusinessException(ErrorCode.STOCK_QUERY_INVALID, "쪽 번호는 1부터, 쪽 크기는 1~" + PAGE_MAX + "입니다.");
        Filter f = filter(s, scopes);
        if (f == null) return new Page(pg, sz, 0, zeroTotals(), List.of());
        long total = mapper.countStocks(f);
        if (total == 0) return new Page(pg, sz, 0, zeroTotals(), List.of());
        return new Page(pg, sz, total, mapper.sumStocks(f), mapper.findStocks(f, (pg - 1) * sz, sz));
    }

    public Options options() {
        return new Options(mapper.findBrandOptions(), mapper.findSeasonOptions(), mapper.findCategoryOptions(), policy.stocktakeApprovalQty());
    }

    /** 엑셀 (IM-504 A, IM-509 A). 작업 로그를 넣으므로 쓰기 가능한 트랜잭션을 쓴다. */
    @Transactional(readOnly = false)
    public Export export(Search s, List<Long> scopes, long adminUserId, String ip) {
        Filter f = filter(s, scopes);
        long total = f == null ? 0 : mapper.countStocks(f);
        if (total > EXPORT_MAX)
            throw new BusinessException(ErrorCode.STOCK_EXPORT_TOO_LARGE, "엑셀은 " + EXPORT_MAX + "행까지입니다. 지금 조건은 " + total + "행입니다.");
        List<Map<String, Object>> rows = total == 0 ? List.of() : mapper.findStocks(f, 0, (int) total);
        byte[] body = StatExcel.write("stock", EXCEL, rows);
        LocalDateTime now = LocalDateTime.now(clock);
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("screen", "INV_STOCK");
        ref.put("condition", s);
        ref.put("rows", rows.size());
        actionLog.write(adminUserId, "DATA_EXPORT", "INV_STOCK", ip, JSON.writeValueAsString(ref), now);
        return new Export("stock_" + now.format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")) + ".xlsx", body);
    }

    /** 상세 (IM-508 A). 창고 범위 검사는 컨트롤러가 이 행의 창고로 한다 */
    public Map<String, Object> stock(long stockId) {
        Map<String, Object> st = mapper.findStock(stockId);
        if (st == null) throw new BusinessException(ErrorCode.STOCK_NOT_FOUND, "현재고 " + stockId + "이 없습니다.");
        return st;
    }

    public Map<String, Object> detail(Map<String, Object> st, List<Long> scopes) {
        long stockId = num(st.get("STOCK_ID"));
        boolean all = scopes.contains(-1L);
        List<Map<String, Object>> others = new ArrayList<>();
        for (Map<String, Object> o : mapper.findSkuStocks(num(st.get("SKU_ID")), stockId)) {
            o.put("IN_SCOPE", all || scopes.contains(num(o.get("WAREHOUSE_ID"))));
            others.add(o);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("stock", st);
        body.put("ledger", mapper.findLedger(stockId, null, null, null, DETAIL_LEDGER));
        body.put("commitments", mapper.findCommitments(stockId, ACTIVE_COMMITMENTS, null, MORE_LIMIT));
        body.put("transfers", mapper.findOpenTransfers(stockId));
        body.put("exceptions", mapper.findCheckingExceptions(stockId));
        body.put("otherWarehouses", others);
        return body;
    }

    public More ledger(long stockId, Long before, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to))
            throw new BusinessException(ErrorCode.STOCK_QUERY_INVALID, "기간 시작이 끝보다 늦습니다.");
        return more(mapper.findLedger(stockId, before, from, to, MORE_LIMIT), "STOCK_LEDGER_ID");
    }

    public More commitments(long stockId, String status, Long before) {
        if (status != null && !COMMITMENT_STATUSES.contains(status))
            throw new BusinessException(ErrorCode.STOCK_QUERY_INVALID, "확보 상태 " + status + "은(는) 없습니다.");
        return more(mapper.findCommitments(stockId, status == null ? null : List.of(status), before, MORE_LIMIT), "STOCK_COMMITMENT_ID");
    }

    // ------------------------------------------------------------------

    /** 담당 창고가 없으면 null (빈 결과) */
    private Filter filter(Search s, List<Long> scopes) {
        Filter f = new Filter();
        boolean all = scopes.contains(-1L);
        if (s.warehouseId() != null) {
            if (!all && !scopes.contains(s.warehouseId())) throw new BusinessException(ErrorCode.ADMIN_SCOPE_DENIED, "담당 창고가 아닙니다.");
            f.warehouseIds = List.of(s.warehouseId());
        } else if (!all) {
            if (scopes.isEmpty()) return null;
            f.warehouseIds = scopes;
        }
        f.brandId = s.brandId();
        f.seasonId = s.seasonId();
        f.categoryPath = blank(s.categoryPath());
        f.styleNo = blank(s.styleNo());
        f.skuNo = blank(s.skuNo());
        f.barcodeNo = blank(s.barcodeNo());
        f.saleStatuses = empty(s.saleStatuses());
        if (s.grades() != null && !s.grades().isEmpty()) {
            List<String> g = new ArrayList<>();
            for (String v : s.grades()) {
                if ("UNRATED".equals(v)) f.gradeUnrated = true;
                else if (GRADES.contains(v)) g.add(v);
                else throw new BusinessException(ErrorCode.STOCK_QUERY_INVALID, "등급은 A, B, C, UNRATED입니다.");
            }
            f.grades = g.isEmpty() ? null : g;
        }
        f.compositionTypeCd = blank(s.compositionTypeCd());
        f.soldOut = s.soldOut();
        f.availableZero = s.availableZero();
        f.manualSafety = s.manualSafety();
        f.inspectionPending = s.inspectionPending();
        f.defective = s.defective();
        f.hold = s.hold();
        f.openException = s.openException();
        f.sort = s.sort() == null ? "ORDERABLE" : s.sort();
        if (!SORTS.contains(f.sort))
            throw new BusinessException(ErrorCode.STOCK_QUERY_INVALID, "정렬은 ORDERABLE, SOLD_OUT, LAST_OUTBOUND, LAST_INBOUND입니다.");
        return f;
    }

    private static More more(List<Map<String, Object>> rows, String idCol) {
        Long next = rows.size() < MORE_LIMIT ? null : num(rows.get(rows.size() - 1).get(idCol));
        return new More(rows, next);
    }

    private static Map<String, Object> zeroTotals() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String k : List.of("AVAILABLE_QTY", "GENERAL_ORDERABLE_QTY", "SAFETY_STOCK_QTY", "NORMAL_QTY", "RESERVED_QTY", "ALLOCATED_QTY",
                "INSPECTION_PENDING_QTY", "DEFECTIVE_QTY", "HOLD_QTY", "PHYSICAL_TOTAL_QTY")) m.put(k, 0);
        return m;
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }

    private static List<String> empty(Collection<String> v) {
        return v == null || v.isEmpty() ? null : List.copyOf(v);
    }

    static long num(Object o) {
        return ((Number) o).longValue();
    }
}
