package com.shop.admin.api;

import com.shop.admin.query.AdminStockMoveQueryService;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.service.SetConversionService;
import com.shop.inventory.service.SetConversionService.Kind;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 세트 풀기·되묶기 관리자 API (구현 IM-281 A, 조회 3개는 관리자 06 IM-590 A·IM-591 A). 재고 조정 권한 (INV_STOCK, WRITE)과 대상 창고 담당 범위(403 ADMIN_SCOPE_DENIED)가 필요하다.
 * 요청 키는 머리글 Idempotency-Key(UUID). 새 처리는 201, 같은 키 재요청은 200.
 */
@RestController
@RequestMapping("/api/admin/stocks")
public class AdminStockController {

    private final SetConversionService conversions;
    private final AdminStockMoveQueryService queries;
    private final AdminAuthorization authz;
    private final AdminWorkLog workLog;

    public AdminStockController(SetConversionService conversions, AdminStockMoveQueryService queries, AdminAuthorization authz, AdminWorkLog workLog) {
        this.workLog = workLog;
        this.conversions = conversions;
        this.queries = queries;
        this.authz = authz;
    }

    public record ConversionRequest(@NotNull Long setSkuId, @NotNull Long warehouseId, @Min(1) int setQty) {}

    public record CorrectionRequest(@Min(0) int setQty, @NotBlank String reasonCn) {}

    @PostMapping("/set-breakdowns")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public ResponseEntity<SetConversionService.Result> breakdown(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                                 @Valid @RequestBody ConversionRequest body) {
        return run(p, req, Kind.BREAKDOWN, key, body);
    }

    @PostMapping("/set-assemblies")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public ResponseEntity<SetConversionService.Result> assemble(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                                @Valid @RequestBody ConversionRequest body) {
        return run(p, req, Kind.ASSEMBLY, key, body);
    }

    @PostMapping("/set-conversions/{requestKey}/correction")
    @AdminPermission(menu = "INV_STOCK", action = "WRITE")
    public SetConversionService.Corrected correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String requestKey, @Valid @RequestBody CorrectionRequest body) {
        Long warehouse = conversions.warehouseOf(requestKey);
        if (warehouse == null) throw new BusinessException(ErrorCode.SET_CONVERSION_NOT_FOUND, "이 요청 키의 풀기·되묶기가 없습니다: " + requestKey);
        authz.requireWarehouses(p.adminUserId(), List.of(warehouse));
        SetConversionService.Corrected r = conversions.correct(requestKey, body.setQty(), body.reasonCn());
        for (long id : r.reversalLedgerIds().stream().limit(1).toList())   // 대상은 되돌린 첫 원장 행. 나머지는 같은 요청 키로 찾는다
            workLog.done(p, req, "INV_STOCK", "INV_STOCK_LEDGER", id, "세트 처리 정정", Map.of("요청키", requestKey, "전", r.beforeSetQty(), "후", r.afterSetQty()));
        return r;
    }

    /** 세트 SKU 선택 목록 (관리자 06, 구현 IM-590 A): 상품 메뉴 권한이 없어도 재고 조회 권한으로 읽는다 */
    @GetMapping("/set-skus")
    @AdminPermission(menu = "INV_STOCK", action = "READ")
    public List<Map<String, Object>> setSkus() {
        return queries.setSkus();
    }

    /** 한 창고에서 본 세트: 구성품·판매 가능·최대 수량·작업 기준 (IM-590 A) */
    @GetMapping("/set-skus/{skuId}")
    @AdminPermission(menu = "INV_STOCK", action = "READ")
    public AdminStockMoveQueryService.SetInfo setInfo(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long skuId, @RequestParam long warehouseId) {
        authz.requireWarehouses(p.adminUserId(), List.of(warehouseId));
        return queries.setInfo(skuId, warehouseId);
    }

    /** 세트 처리 목록 (IM-591 A): 요청 키마다 1건, 기간 기본 최근 30일. 담당 창고만 */
    @GetMapping("/set-conversions")
    @AdminPermission(menu = "INV_STOCK", action = "READ")
    public AdminStockMoveQueryService.Page setConversions(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) Long warehouseId,
                                                          @RequestParam(required = false) String kind, @RequestParam(required = false) String skuNo,
                                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                          @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return queries.conversions(warehouseId, kind, skuNo, from, to, page, size, authz.warehouseScopes(p.adminUserId()));
    }

    private ResponseEntity<SetConversionService.Result> run(AdminPrincipal p, HttpServletRequest req, Kind kind, String key, ConversionRequest body) {
        authz.requireWarehouses(p.adminUserId(), List.of(body.warehouseId()));
        SetConversionService.Result r = conversions.convert(kind, body.setSkuId(), body.warehouseId(), body.setQty(), key);
        if (!r.replayed()) workLog.done(p, req, "INV_STOCK", "PRD_SKU", body.setSkuId(), kind == Kind.BREAKDOWN ? "세트 풀기" : "세트 되묶기",
                Map.of("요청키", r.requestKey(), "창고ID", body.warehouseId(), "세트수량", body.setQty()));
        return ResponseEntity.status(r.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(r);
    }
}
