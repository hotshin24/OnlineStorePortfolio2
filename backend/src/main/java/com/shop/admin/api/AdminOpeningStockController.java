package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.excel.ExcelForm;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.mapper.StockSetupMapper;
import com.shop.inventory.service.OpeningStockService;
import com.shop.inventory.service.StockLocationService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * 기초 재고 입력·정정과 대표 로케이션 지정 (관리자 재고 입고 화면 ①, 구현 IM-619 A·IM-622 A·IM-623 A).
 * 조회 (INV_STOCK, READ), 저장 (INV_STOCK, WRITE) + 담당 창고. 승인 단계는 없고 작업 로그를 남긴다 (IM-622 A).
 */
@RestController
@RequestMapping("/api/admin")
public class AdminOpeningStockController {

    private static final String MENU = "INV_STOCK";
    private static final int TARGET_LIMIT = 200;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final OpeningStockService openings;
    private final StockLocationService locations;
    private final StockSetupMapper mapper;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminOpeningStockController(OpeningStockService openings, StockLocationService locations, StockSetupMapper mapper, AdminAuthorization authz,
                                       ActionLogWriter actionLog, Clock clock) {
        this.openings = openings;
        this.locations = locations;
        this.mapper = mapper;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    public record RegisterRequest(long warehouseId, List<OpeningStockService.Item> items, LocalDate businessDt, String reasonNoteCn) {}

    public record CorrectionRequest(int normalQty, int defectiveQty, String reasonNoteCn) {}

    public record LocationRequest(Long warehouseLocationId, Long seenLocationId) {}

    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items) {}

    /** 입력할 SKU 찾기: 품번·SKU 번호 앞부분 또는 바코드. 현재고 행이 없는 SKU도 나온다 */
    @GetMapping("/opening-stocks/targets")
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> targets(@AuthenticationPrincipal AdminPrincipal p, @RequestParam long warehouseId, @RequestParam String keyword) {
        authz.requireWarehouses(p.adminUserId(), List.of(warehouseId));
        if (keyword.trim().length() < 3) throw new BusinessException(ErrorCode.STOCK_QUERY_INVALID, "검색어는 3자 이상입니다.");
        return mapper.findTargets(warehouseId, keyword.trim(), TARGET_LIMIT);
    }

    /** 등록한 기초 재고. 기간은 등록한 날 기준, 기본 최근 30일·최대 366일 */
    @GetMapping("/opening-stocks")
    @AdminPermission(menu = MENU, action = "READ")
    public Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) Long warehouseId,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                     @RequestParam(required = false) String keyword, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        LocalDate t = to == null ? LocalDate.now(clock) : to, f = from == null ? t.minusDays(30) : from;
        if (f.isAfter(t) || f.plusDays(366).isBefore(t) || page < 1 || size < 1 || size > 200)
            throw new BusinessException(ErrorCode.STOCK_QUERY_INVALID, "기간은 366일까지, 한 쪽은 200행까지입니다.");
        List<Long> scopes = authz.warehouseScopes(p.adminUserId());
        if (warehouseId != null) {
            authz.requireWarehouses(p.adminUserId(), List.of(warehouseId));
            scopes = List.of(warehouseId);
        }
        if (scopes.isEmpty()) return new Page(page, size, 0, List.of());
        List<Long> ids = scopes.contains(-1L) ? null : scopes;
        String k = keyword == null || keyword.isBlank() ? null : keyword.trim();
        return new Page(page, size, mapper.countOpenings(ids, f, t, k), mapper.findOpenings(ids, f, t, k, (page - 1) * size, size));
    }

    @PostMapping("/opening-stocks")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<OpeningStockService.Saved> register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody RegisterRequest b) {
        authz.requireWarehouses(p.adminUserId(), List.of(b.warehouseId()));
        OpeningStockService.Saved s = openings.register(b.warehouseId(), b.items(), b.businessDt(), b.reasonNoteCn());
        log(p, req, "CREATE", null, null, Map.of("작업", "기초 재고 입력", "창고 ID", b.warehouseId(), "원장 건수", s.savedCnt()));
        return ResponseEntity.status(HttpStatus.CREATED).body(s);
    }

    @GetMapping("/opening-stocks/excel-template")
    @AdminPermission(menu = MENU, action = "READ")
    public ResponseEntity<byte[]> template() {
        return AdminWarehouseSetupController.excel("opening-stock-template.xlsx", ExcelForm.template("기초 재고", OpeningStockService.HEADERS));
    }

    @PostMapping("/opening-stocks/excel/check")
    @AdminPermission(menu = MENU, action = "WRITE")
    public OpeningStockService.Check check(@AuthenticationPrincipal AdminPrincipal p, @RequestPart("file") MultipartFile file) throws IOException {
        return openings.checkExcel(file.getBytes(), authz.warehouseScopes(p.adminUserId()));
    }

    @PostMapping("/opening-stocks/excel")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<OpeningStockService.Saved> save(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestPart("file") MultipartFile file) throws IOException {
        OpeningStockService.Saved s = openings.saveExcel(file.getBytes(), authz.warehouseScopes(p.adminUserId()));
        log(p, req, "CREATE", null, null, Map.of("작업", "기초 재고 엑셀 입력", "원장 건수", s.savedCnt()));
        return ResponseEntity.status(HttpStatus.CREATED).body(s);
    }

    @PostMapping("/opening-stocks/{ledgerId}/correction")
    @AdminPermission(menu = MENU, action = "WRITE")
    public OpeningStockService.Corrected correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long ledgerId, @RequestBody CorrectionRequest b) {
        authz.requireWarehouses(p.adminUserId(), List.of(openings.warehouseOf(ledgerId)));
        OpeningStockService.Corrected c = openings.correct(ledgerId, b.normalQty(), b.defectiveQty(), b.reasonNoteCn());
        log(p, req, "UPDATE", "INV_STOCK_LEDGER", ledgerId, Map.of("작업", "기초 재고 정정", "현재고 ID", c.stockId()));
        return c;
    }

    @Transactional
    @PutMapping("/stocks/{stockId}/location")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> assignLocation(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long stockId, @RequestBody LocationRequest b) {
        Long wh = mapper.findWarehouseOfStock(stockId);
        if (wh == null) throw new BusinessException(ErrorCode.STOCK_NOT_FOUND, "없는 현재고입니다: " + stockId);
        authz.requireWarehouses(p.adminUserId(), List.of(wh));
        Map<String, Object> r = locations.assign(stockId, b.warehouseLocationId(), b.seenLocationId());
        log(p, req, "UPDATE", "INV_STOCK", stockId, Map.of("작업", "대표 로케이션 변경"));
        return r;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String table, Long id, Map<String, Object> ref) {
        LocalDateTime at = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        String json = JSON.writeValueAsString(ref);
        if (id == null) actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), json, at);
        else actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), json, at, table, id);
    }
}
