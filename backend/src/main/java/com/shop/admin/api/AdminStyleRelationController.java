package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.service.StyleAdminService;
import com.shop.product.service.StyleRelationService;
import com.shop.product.service.StyleRelationService.Input;
import com.shop.product.service.StyleRelationService.OrderLine;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 연관 상품 고르기 (PC-403 A, PC-406 A). 기준 상품의 브랜드가 담당 범위 안이어야 한다. 모두 고친 뒤의 목록을 돌려준다 */
@RestController
@RequestMapping("/api/admin/styles/{styleId}/relations")
public class AdminStyleRelationController {

    public record OnRequest(Integer rowVersion, Boolean on) {}
    public record OrderRequest(List<OrderLine> items) {}

    private final StyleRelationService service;
    private final StyleAdminService styles;
    private final AdminAuthorization authz;

    public AdminStyleRelationController(StyleRelationService service, StyleAdminService styles, AdminAuthorization authz) {
        this.service = service;
        this.styles = styles;
        this.authz = authz;
    }

    private void scope(AdminPrincipal p, long styleId) {
        Long brand = styles.brandOfStyle(styleId);
        if (brand == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "스타일이 없습니다: " + styleId);
        authz.requireBrands(p.adminUserId(), List.of(brand));
    }

    @GetMapping
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public Map<String, Object> list(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId) {
        scope(p, styleId);
        return service.list(styleId);
    }

    @PostMapping
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @RequestBody Input b) {
        scope(p, styleId);
        service.create(styleId, b, p.adminUserId());
        return service.list(styleId);
    }

    @PutMapping("/order")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> order(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @RequestBody OrderRequest b) {
        scope(p, styleId);
        service.order(styleId, b.items(), p.adminUserId());
        return service.list(styleId);
    }

    @PutMapping("/{id}")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @PathVariable long id, @RequestBody Input b) {
        scope(p, styleId);
        service.update(styleId, id, b, p.adminUserId());
        return service.list(styleId);
    }

    @PutMapping("/{id}/on")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> turn(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @PathVariable long id, @RequestBody OnRequest b) {
        scope(p, styleId);
        if (b.on() == null) throw new BusinessException(ErrorCode.STYLE_INPUT_INVALID, "보일지 숨길지 골라 주세요.");
        service.turn(styleId, id, b.rowVersion(), b.on(), p.adminUserId());
        return service.list(styleId);
    }

    @DeleteMapping("/{id}")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> delete(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @PathVariable long id, @RequestParam Integer rowVersion) {
        scope(p, styleId);
        service.delete(styleId, id, rowVersion, p.adminUserId());
        return service.list(styleId);
    }
}
