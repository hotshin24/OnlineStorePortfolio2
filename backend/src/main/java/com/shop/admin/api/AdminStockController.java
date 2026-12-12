package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.service.SetConversionService;
import com.shop.inventory.service.SetConversionService.Kind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 세트 풀기·되묶기 관리자 API (구현 IM-281 A). 재고 조정 권한 (STOCK_ADJUST, WRITE)과 대상 창고 담당 범위(403 ADMIN_SCOPE_DENIED)가 필요하다.
 * 요청 키는 머리글 Idempotency-Key(UUID). 새 처리는 201, 같은 키 재요청은 200.
 */
@RestController
@RequestMapping("/api/admin/stocks")
public class AdminStockController {

    private final SetConversionService conversions;
    private final AdminAuthorization authz;

    public AdminStockController(SetConversionService conversions, AdminAuthorization authz) {
        this.conversions = conversions;
        this.authz = authz;
    }

    public record ConversionRequest(@NotNull Long setSkuId, @NotNull Long warehouseId, @Min(1) int setQty) {}

    public record CorrectionRequest(@Min(0) int setQty, @NotBlank String reasonCn) {}

    @PostMapping("/set-breakdowns")
    @AdminPermission(menu = "STOCK_ADJUST", action = "WRITE")
    public ResponseEntity<SetConversionService.Result> breakdown(@AuthenticationPrincipal AdminPrincipal p, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                                 @Valid @RequestBody ConversionRequest body) {
        return run(p, Kind.BREAKDOWN, key, body);
    }

    @PostMapping("/set-assemblies")
    @AdminPermission(menu = "STOCK_ADJUST", action = "WRITE")
    public ResponseEntity<SetConversionService.Result> assemble(@AuthenticationPrincipal AdminPrincipal p, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                                @Valid @RequestBody ConversionRequest body) {
        return run(p, Kind.ASSEMBLY, key, body);
    }

    @PostMapping("/set-conversions/{requestKey}/correction")
    @AdminPermission(menu = "STOCK_ADJUST", action = "WRITE")
    public SetConversionService.Corrected correct(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String requestKey, @Valid @RequestBody CorrectionRequest body) {
        Long warehouse = conversions.warehouseOf(requestKey);
        if (warehouse == null) throw new BusinessException(ErrorCode.SET_CONVERSION_NOT_FOUND, "이 요청 키의 풀기·되묶기가 없습니다: " + requestKey);
        authz.requireWarehouses(p.adminUserId(), List.of(warehouse));
        return conversions.correct(requestKey, body.setQty(), body.reasonCn());
    }

    private ResponseEntity<SetConversionService.Result> run(AdminPrincipal p, Kind kind, String key, ConversionRequest body) {
        authz.requireWarehouses(p.adminUserId(), List.of(body.warehouseId()));
        SetConversionService.Result r = conversions.convert(kind, body.setSkuId(), body.warehouseId(), body.setQty(), key);
        return ResponseEntity.status(r.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(r);
    }
}
