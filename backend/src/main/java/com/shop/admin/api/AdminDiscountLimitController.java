package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.service.DiscountLimitService;
import com.shop.product.service.DiscountLimitService.ChangeInput;
import com.shop.product.service.DiscountLimitService.Changed;
import com.shop.product.service.PriceChangeService;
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

/**
 * 상품별 할인 한도 (STB-123). 보기는 가격 변경 조회 권한, 늘리는 요청은 작성 또는 결재 권한, 줄이기와 승인·반려는 결재 권한.
 * 담당 브랜드 밖의 상품은 403이다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminDiscountLimitController {

    private static final String MENU = "PRD_PRICE_CHANGE";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final DiscountLimitService limits;
    private final PriceChangeService prices;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminDiscountLimitController(DiscountLimitService limits, PriceChangeService prices, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.limits = limits;
        this.prices = prices;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    public record DecisionRequest(String comment) {}

    @GetMapping("/styles/{styleId}/discount-limit")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "READ")
    public DiscountLimitService.State state(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId) {
        brand(p, styleId);
        return limits.state(styleId);
    }

    @PostMapping("/styles/{styleId}/discount-limit/preview")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "READ")
    public DiscountLimitService.Impact preview(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId, @RequestBody ChangeInput body) {
        writer(p, styleId);
        return limits.preview(styleId, body);
    }

    /** 늘리면 201과 승인 대기, 줄이면 201과 적용 */
    @Transactional
    @PostMapping("/styles/{styleId}/discount-limit")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "READ")
    public ResponseEntity<Changed> change(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @RequestBody ChangeInput body) {
        boolean decide = writer(p, styleId);
        Changed c = limits.change(p.adminUserId(), decide, styleId, body);
        log(p, req, "APPLIED".equals(c.statusCd()) ? "UPDATE" : "CREATE", c.id(), "APPLIED".equals(c.statusCd()) ? "할인 한도 줄임" : "할인 한도 늘림 요청", styleId);
        return ResponseEntity.status(HttpStatus.CREATED).body(c);
    }

    /** 승인을 기다리는 요청. 담당 브랜드 것만 */
    @GetMapping("/discount-limit-changes/pending")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "READ")
    public List<Map<String, Object>> pending(@AuthenticationPrincipal AdminPrincipal p) { return limits.pending(p.adminUserId()); }

    @Transactional
    @PostMapping("/discount-limit-changes/{id}/approve")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "APPROVE")
    public Changed approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody(required = false) DecisionRequest body) {
        long styleId = brandOf(p, id);
        Changed c = limits.approve(p.adminUserId(), id, body == null ? null : body.comment());
        log(p, req, "APPROVE", id, "할인 한도 늘림 승인", styleId);
        return c;
    }

    @PostMapping("/discount-limit-changes/{id}/reject")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "APPROVE")
    public ResponseEntity<Void> reject(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody DecisionRequest body) {
        long styleId = brandOf(p, id);
        limits.reject(p.adminUserId(), id, body.comment());
        log(p, req, "REJECT", id, "할인 한도 늘림 반려", styleId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/discount-limit-changes/{id}/revoke")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "READ")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        long styleId = brandOf(p, id);
        limits.revoke(p.adminUserId(), id);
        log(p, req, "STATUS_CHANGE", id, "할인 한도 늘림 요청 철회", styleId);
        return ResponseEntity.noContent().build();
    }

    /** 작성이나 결재 권한이 있어야 한다. 결재 권한이 있으면 true */
    private boolean writer(AdminPrincipal p, long styleId) {
        List<String> has = authz.permissions(p.adminUserId());
        boolean decide = has.contains(MENU + ":APPROVE");
        if (!decide && !has.contains(MENU + ":WRITE")) throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "할인 한도를 바꿀 권한이 없습니다.");
        brand(p, styleId);
        return decide;
    }

    private void brand(AdminPrincipal p, long styleId) { authz.requireBrands(p.adminUserId(), prices.brandsOfStyles(List.of(styleId))); }

    private long brandOf(AdminPrincipal p, long id) {
        long styleId = limits.styleOf(id);
        brand(p, styleId);
        return styleId;
    }

    /** 상세 사유와 의견은 개인정보가 섞일 수 있어 로그에 넣지 않는다 */
    private void log(AdminPrincipal p, HttpServletRequest req, String type, long id, String work, long styleId) {
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(Map.of("작업", work, "스타일ID", styleId)), LocalDateTime.now(clock),
                "PRD_DISCOUNT_LIMIT_CHANGE_REQUEST", id);
    }
}
