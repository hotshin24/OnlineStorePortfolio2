package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.display.service.ExhibitionService;
import com.shop.display.service.MenuAdminService;
import com.shop.display.service.MenuAdminService.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 고객 메뉴 (PM-401 A). 승인 없이 바로 바뀌고 앞뒤 값은 작업 로그에 남는다. 지우기는 없다: 중지한다 */
@RestController
@RequestMapping("/api/admin/display-menus")
public class AdminDisplayMenuController {

    public record VersionBody(Integer rowVersion) {}

    private final MenuAdminService service;
    private final ExhibitionService exhibitions;

    public AdminDisplayMenuController(MenuAdminService service, ExhibitionService exhibitions) {
        this.service = service;
        this.exhibitions = exhibitions;
    }

    @GetMapping
    @AdminPermission(menu = "PRM_DISPLAY_CATEGORY", action = "READ")
    public List<Map<String, Object>> list() {
        return service.list();
    }

    @GetMapping("/options")
    @AdminPermission(menu = "PRM_DISPLAY_CATEGORY", action = "READ")
    public Map<String, Object> options() {
        return service.options();
    }

    @GetMapping("/products")
    @AdminPermission(menu = "PRM_DISPLAY_CATEGORY", action = "READ")
    public List<Map<String, Object>> products(@RequestParam(required = false) String keyword) {
        return exhibitions.products(keyword);
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "PRM_DISPLAY_CATEGORY", action = "READ")
    public Map<String, Object> detail(@PathVariable long id) {
        return service.detail(id);
    }

    @PostMapping
    @AdminPermission(menu = "PRM_DISPLAY_CATEGORY", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody MenuInput b) {
        return detail(service.create(b, p.adminUserId()));
    }

    @PutMapping("/{id}")
    @AdminPermission(menu = "PRM_DISPLAY_CATEGORY", action = "WRITE")
    public Map<String, Object> update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody MenuInput b) {
        service.update(id, b, p.adminUserId());
        return detail(id);
    }

    @PutMapping("/{id}/rules")
    @AdminPermission(menu = "PRM_DISPLAY_CATEGORY", action = "WRITE")
    public Map<String, Object> rules(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody RulesInput b) {
        service.rules(id, b, p.adminUserId());
        return detail(id);
    }

    /** 저장하지 않고 이 조건이면 상품이 몇 개인지 */
    @PostMapping("/{id}/rules/preview")
    @AdminPermission(menu = "PRM_DISPLAY_CATEGORY", action = "READ")
    public Map<String, Object> preview(@PathVariable long id, @RequestBody RulesInput b) {
        return service.preview(id, b.rules());
    }

    @PutMapping("/{id}/items")
    @AdminPermission(menu = "PRM_DISPLAY_CATEGORY", action = "WRITE")
    public Map<String, Object> items(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ItemsInput b) {
        service.items(id, b, p.adminUserId());
        return detail(id);
    }

    @PostMapping("/{id}/stop")
    @AdminPermission(menu = "PRM_DISPLAY_CATEGORY", action = "WRITE")
    public Map<String, Object> stop(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody StopInput b) {
        service.stop(id, b, p.adminUserId());
        return detail(id);
    }

    @PostMapping("/{id}/resume")
    @AdminPermission(menu = "PRM_DISPLAY_CATEGORY", action = "WRITE")
    public Map<String, Object> resume(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody VersionBody b) {
        service.resume(id, b.rowVersion(), p.adminUserId());
        return detail(id);
    }
}
