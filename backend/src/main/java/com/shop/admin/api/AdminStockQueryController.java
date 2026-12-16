package com.shop.admin.api;

import com.shop.admin.query.AdminStockQueryService;
import com.shop.admin.query.AdminStockQueryService.Export;
import com.shop.admin.query.AdminStockQueryService.More;
import com.shop.admin.query.AdminStockQueryService.Page;
import com.shop.admin.query.AdminStockQueryService.Search;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 관리자 재고 현황 API 6개 (구현 IM-504 A~IM-509 A, 선택 목록 IM-583 A, 관리자 재고 화면 ①). 조회 (INV_STOCK, READ), 엑셀 (INV_STOCK, EXPORT).
 * 목록·상세는 담당 창고 행만 (403 ADMIN_SCOPE_DENIED). 상세의 다른 창고 행은 수량만 보인다 (IM-507 A). 개인정보가 없어 조회 사유 머리글은 받지 않는다.
 */
@RestController
@RequestMapping("/api/admin/stocks")
public class AdminStockQueryController {

    private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final AdminStockQueryService stocks;
    private final AdminAuthorization authz;

    public AdminStockQueryController(AdminStockQueryService stocks, AdminAuthorization authz) {
        this.stocks = stocks;
        this.authz = authz;
    }

    @GetMapping
    @AdminPermission(menu = "INV_STOCK", action = "READ")
    public Page list(@AuthenticationPrincipal AdminPrincipal p, @ModelAttribute SearchParams q,
                     @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return stocks.list(q.search(), page, size, authz.warehouseScopes(p.adminUserId()));
    }

    /** 검색 칸 선택 목록 (구현 IM-583 A). 상품 마스터 권한이 없는 물류 역할도 재고 조회 권한으로 읽는다. 번호·이름만 */
    @GetMapping("/options")
    @AdminPermission(menu = "INV_STOCK", action = "READ")
    public AdminStockQueryService.Options options() {
        return stocks.options();
    }

    @GetMapping("/export")
    @AdminPermission(menu = "INV_STOCK", action = "EXPORT")
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal AdminPrincipal p, @ModelAttribute SearchParams q, HttpServletRequest req) {
        Export e = stocks.export(q.search(), authz.warehouseScopes(p.adminUserId()), p.adminUserId(), req.getRemoteAddr());
        return ResponseEntity.ok().contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(e.fileName(), StandardCharsets.UTF_8).build().toString())
                .body(e.body());
    }

    @GetMapping("/{stockId}")
    @AdminPermission(menu = "INV_STOCK", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long stockId) {
        Map<String, Object> st = scoped(p, stockId);
        return stocks.detail(st, authz.warehouseScopes(p.adminUserId()));
    }

    @GetMapping("/{stockId}/ledger")
    @AdminPermission(menu = "INV_STOCK", action = "READ")
    public More ledger(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long stockId, @RequestParam(required = false) Long before,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        scoped(p, stockId);
        return stocks.ledger(stockId, before, from, to);
    }

    @GetMapping("/{stockId}/commitments")
    @AdminPermission(menu = "INV_STOCK", action = "READ")
    public More commitments(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long stockId,
                            @RequestParam(required = false) String status, @RequestParam(required = false) Long before) {
        scoped(p, stockId);
        return stocks.commitments(stockId, status, before);
    }

    private Map<String, Object> scoped(AdminPrincipal p, long stockId) {
        Map<String, Object> st = stocks.stock(stockId);
        authz.requireWarehouses(p.adminUserId(), List.of(((Number) st.get("WAREHOUSE_ID")).longValue()));
        return st;
    }

    /** 화면 ① 검색 칸 (쿼리 문자열). saleStatus·grade는 여러 번 줄 수 있다 */
    public record SearchParams(Long warehouseId, Long brandId, Long seasonId, String category, String styleNo, String skuNo, String barcode,
                               List<String> saleStatus, List<String> grade, String composition, Boolean soldOut, Boolean availableZero,
                               Boolean manualSafety, Boolean inspectionPending, Boolean defective, Boolean hold, Boolean openException, String sort) {
        Search search() {
            return new Search(warehouseId, brandId, seasonId, category, styleNo, skuNo, barcode, saleStatus, grade, composition, t(soldOut),
                    t(availableZero), t(manualSafety), t(inspectionPending), t(defective), t(hold), t(openException), sort);
        }

        private static boolean t(Boolean b) {
            return Boolean.TRUE.equals(b);
        }
    }
}
