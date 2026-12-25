package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.service.MediaUsageService;
import com.shop.product.service.MediaUsageService.*;
import com.shop.product.service.StyleAdminService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 사진을 쇼핑몰 밖에 쓴 기록 (PC-405 A, IM-1420 A). 상품 등록과 같은 권한이고, 그 상품의 브랜드가 담당 범위 안이어야 한다 */
@RestController
@RequestMapping("/api/admin/media-usages")
public class AdminMediaUsageController {

    public record ReasonBody(String reason, Integer rowVersion) {}

    private final MediaUsageService service;
    private final StyleAdminService styles;
    private final AdminAuthorization authz;

    public AdminMediaUsageController(MediaUsageService service, StyleAdminService styles, AdminAuthorization authz) {
        this.service = service;
        this.styles = styles;
        this.authz = authz;
    }

    @GetMapping
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) Long styleId, @RequestParam(required = false) String styleNo, @RequestParam(required = false) String status,
                     @RequestParam(required = false) String channel, @RequestParam(required = false) String source, @RequestParam(required = false) String due,
                     @RequestParam(required = false) LocalDate rightsFrom, @RequestParam(required = false) LocalDate rightsTo, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.search(new Search(styleId, blank(styleNo), blank(status), blank(channel), blank(source), blank(due), rightsFrom, rightsTo, page, size), authz.brandScopes(p.adminUserId()));
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        scope(p, id);
        return service.detail(id);
    }

    @PostMapping
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody Input b) {
        Long styleId = service.styleOf(b.styleMediaId(), b.reviewMediaId());
        if (styleId == null) throw new BusinessException(ErrorCode.MEDIA_USAGE_NOT_ALLOWED, "사진이 없습니다.");
        authz.requireBrands(p.adminUserId(), List.of(styles.brandOfStyle(styleId)));
        return service.detail(service.create(b, p.adminUserId()));
    }

    @PutMapping("/{id}")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody Input b) {
        scope(p, id);
        service.update(id, b, p.adminUserId());
        return service.detail(id);
    }

    @PostMapping("/{id}/post")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> post(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody PostInput b) {
        scope(p, id);
        service.post(id, b, p.adminUserId());
        return service.detail(id);
    }

    @PostMapping("/{id}/cancel")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> cancel(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b) {
        scope(p, id);
        service.cancel(id, b.rowVersion(), b.reason(), p.adminUserId());
        return service.detail(id);
    }

    @PostMapping("/{id}/takedown-request")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> requestTakedown(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b) {
        scope(p, id);
        service.requestTakedown(id, b.rowVersion(), b.reason(), p.adminUserId());
        return service.detail(id);
    }

    @PostMapping("/{id}/taken-down")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Map<String, Object> takenDown(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody TakenDownInput b) {
        scope(p, id);
        service.confirmTakenDown(id, b, p.adminUserId());
        return service.detail(id);
    }

    /** 고객이 사진을 지워 상품을 모르는 기록은 모든 브랜드를 맡은 관리자만 */
    private void scope(AdminPrincipal p, long id) {
        Long brand = service.brandOf(id);
        if (brand != null) authz.requireBrands(p.adminUserId(), List.of(brand));
        else if (!authz.brandScopes(p.adminUserId()).contains(-1L)) throw new BusinessException(ErrorCode.ADMIN_SCOPE_DENIED, "담당 브랜드가 아닙니다.");
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }
}
