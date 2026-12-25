package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.relation.RelationMapper;
import com.shop.product.relation.RelationService;
import com.shop.product.service.StyleAdminService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 연관 상품 고르기 (PC-403 A, PC-406 A). 권한은 상품과 같고, 기준 상품의 브랜드를 담당해야 한다 */
@RestController
@RequestMapping("/api/admin")
public class AdminStyleRelationController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RelationService relations;
    private final StyleAdminService styles;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminStyleRelationController(RelationService relations, StyleAdminService styles, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.relations = relations;
        this.styles = styles;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping("/styles/{styleId}/relations")
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public List<RelationMapper.AdminRow> list(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId) {
        scope(p, styleId);
        return relations.list(styleId);
    }

    @PostMapping("/styles/{styleId}/relations")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public ResponseEntity<List<RelationMapper.AdminRow>> add(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @RequestBody RelationService.Input b) {
        scope(p, styleId);
        long id = relations.add(p.adminUserId(), styleId, b);
        log(p, req, "CREATE", id, "연관 상품 추가", b.relatedStyleNo());
        return ResponseEntity.status(HttpStatus.CREATED).body(relations.list(styleId));
    }

    @PutMapping("/style-relations/{id}")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public List<RelationMapper.AdminRow> change(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody RelationService.Input b) {
        long styleId = relations.styleOf(id);
        scope(p, styleId);
        relations.change(p.adminUserId(), id, b);
        log(p, req, "UPDATE", id, "연관 상품 수정", b.relatedStyleNo());
        return relations.list(styleId);
    }

    @DeleteMapping("/style-relations/{id}")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public List<RelationMapper.AdminRow> remove(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestParam int rowVer) {
        long styleId = relations.styleOf(id);
        scope(p, styleId);
        relations.remove(id, rowVer);
        log(p, req, "DELETE", id, "연관 상품 삭제", null);
        return relations.list(styleId);
    }

    private void scope(AdminPrincipal p, long styleId) {
        Long brand = styles.brandOfStyle(styleId);
        if (brand == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "상품을 찾을 수 없습니다.");
        authz.requireBrands(p.adminUserId(), List.of(brand));
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, long id, String work, String relatedNo) {
        actionLog.write(p.adminUserId(), type, "PRD_STYLE", req.getRemoteAddr(), JSON.writeValueAsString(relatedNo == null ? Map.of("작업", work) : Map.of("작업", work, "이은 품번", relatedNo)),
                LocalDateTime.now(clock), "PRD_STYLE_RELATION", id);
    }
}
