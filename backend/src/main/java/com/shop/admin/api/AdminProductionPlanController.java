package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.production.mapper.ProductionPlanMapper.Filter;
import com.shop.production.service.ProductionPlanService;
import com.shop.production.service.ProductionPlanService.PlanForm;
import com.shop.production.service.SeasonPlanService;
import com.shop.production.service.SeasonPlanService.CostForm;
import com.shop.production.service.SeasonPlanService.SeasonForm;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 생산 계획, 시즌 생산 계획, 목표 원가 관리자 API (4차, WC-415 A). 발주 메뉴 SCM_PURCHASE_ORDER를 함께 쓰고(AD-34 A) 담당 브랜드만 다룬다 */
@RestController
@RequestMapping("/api/admin")
public class AdminProductionPlanController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MENU = "SCM_PURCHASE_ORDER";
    private static final Set<String> STATUSES = Set.of("OPEN", "ALL", "DRAFT", "APPROVED", "ORDERED", "CLOSED", "CANCELED");

    public record NewPlan(String styleNo, PlanForm plan) {}

    public record EditPlan(long rowVer, PlanForm plan, String reason) {}

    public record NewSeason(long seasonId, long brandId, SeasonForm plan) {}

    public record EditSeason(long rowVer, SeasonForm plan, String reason) {}

    public record Ver(long rowVer) {}

    public record VerReason(long rowVer, String reason) {}

    private final ProductionPlanService plans;
    private final SeasonPlanService seasons;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminProductionPlanController(ProductionPlanService plans, SeasonPlanService seasons, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.plans = plans;
        this.seasons = seasons;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 생산 계획

    /** status: OPEN(처음 값) | ALL | 상태 값 */
    @GetMapping("/production-plans")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "READ")
    public Map<String, Object> list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String styleNo, @RequestParam(required = false) Long seasonId,
                                    @RequestParam(defaultValue = "OPEN") String status, @RequestParam(defaultValue = "false") boolean waitingForMe,
                                    @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        if (!STATUSES.contains(status) || page < 1 || size < 1 || size > 100) throw new BusinessException(ErrorCode.INVALID_REQUEST, "조회 조건이 틀렸습니다.");
        return plans.list(new Filter(styleNo, seasonId, status, waitingForMe ? p.adminUserId() : null, brands(p)), page, size);
    }

    @GetMapping("/production-plans/{id}")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        brand(p, plans.brandOf(id));
        return view(p, id);
    }

    @PostMapping("/production-plans")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public ResponseEntity<Map<String, Object>> create(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody NewPlan b) {
        brand(p, seasons.brandOfStyle(b.styleNo()));
        return ResponseEntity.status(HttpStatus.CREATED).body(done(p, req, "CREATE", plans.create(p.adminUserId(), b.styleNo(), b.plan()), "생산 계획 작성"));
    }

    @Transactional
    @PutMapping("/production-plans/{id}")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> edit(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody EditPlan b) {
        brand(p, plans.brandOf(id));
        plans.edit(p.adminUserId(), id, b.rowVer(), b.plan(), b.reason());
        return done(p, req, "UPDATE", id, "생산 계획 고침");
    }

    @PostMapping("/production-plans/{id}/approve")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "APPROVE")
    public Map<String, Object> approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Ver b) {
        brand(p, plans.brandOf(id));
        plans.approve(p.adminUserId(), id, b.rowVer());
        return done(p, req, "STATUS_CHANGE", id, "생산 계획 승인");
    }

    @PostMapping("/production-plans/{id}/cancel")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> cancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody VerReason b) {
        brand(p, plans.brandOf(id));
        plans.cancel(id, b.rowVer(), b.reason());
        return done(p, req, "STATUS_CHANGE", id, "생산 계획 취소");
    }

    @PostMapping("/production-plans/{id}/close")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> close(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Ver b) {
        brand(p, plans.brandOf(id));
        plans.close(id, b.rowVer());
        return done(p, req, "STATUS_CHANGE", id, "생산 계획 끝냄");
    }

    // ---------------------------------------------------------------- 시즌 계획

    @GetMapping("/season-plans")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "READ")
    public List<Map<String, Object>> seasonPlans(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) Long seasonId) {
        return seasons.list(seasonId, brands(p));
    }

    @PostMapping("/season-plans")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public ResponseEntity<Map<String, Object>> createSeason(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody NewSeason b) {
        brand(p, b.brandId());
        long id = seasons.create(p.adminUserId(), b.seasonId(), b.brandId(), b.plan());
        log(p, req, "CREATE", "SCM_SEASON_PLAN", id, "시즌 계획 작성");
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("seasonPlanId", id));
    }

    @Transactional
    @PutMapping("/season-plans/{id}")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public void editSeason(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody EditSeason b) {
        brand(p, seasons.brandOf(id));
        seasons.edit(p.adminUserId(), id, b.rowVer(), b.plan(), b.reason());
        log(p, req, "UPDATE", "SCM_SEASON_PLAN", id, "시즌 계획 고침");
    }

    @PostMapping("/season-plans/{id}/approve")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "APPROVE")
    public void approveSeason(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Ver b) {
        brand(p, seasons.brandOf(id));
        seasons.approve(p.adminUserId(), id, b.rowVer());
        log(p, req, "STATUS_CHANGE", "SCM_SEASON_PLAN", id, "시즌 예산 승인");
    }

    // ---------------------------------------------------------------- 목표 원가

    @GetMapping("/styles/{styleNo}/target-costs")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "READ")
    public List<Map<String, Object>> costs(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String styleNo) {
        brand(p, seasons.brandOfStyle(styleNo));
        return seasons.costs(styleNo);
    }

    /** 고치지 않고 새 버전을 만든다 */
    @PostMapping("/styles/{styleNo}/target-costs")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public ResponseEntity<Map<String, Object>> createCost(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String styleNo, @RequestBody CostForm b) {
        brand(p, seasons.brandOfStyle(styleNo));
        long id = seasons.createCost(p.adminUserId(), styleNo, b);
        log(p, req, "CREATE", "SCM_STYLE_TARGET_COST", id, "목표 원가 작성");
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("styleTargetCostId", id));
    }

    @PostMapping("/target-costs/{id}/approve")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "APPROVE")
    public void approveCost(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        brand(p, seasons.brandOfCost(id));
        seasons.approveCost(p.adminUserId(), id);
        log(p, req, "STATUS_CHANGE", "SCM_STYLE_TARGET_COST", id, "목표 원가 승인");
    }

    // ---------------------------------------------------------------- 안에서만

    /** 전체 담당이면 null. 담당이 없으면 아무것도 맞지 않는 번호라 목록이 빈다 */
    private List<Long> brands(AdminPrincipal p) {
        List<Long> b = authz.brandScopes(p.adminUserId());
        return b.contains(-1L) ? null : b.isEmpty() ? List.of(0L) : b;
    }

    private void brand(AdminPrincipal p, Long brandId) {
        if (brandId != null) authz.requireBrands(p.adminUserId(), List.of(brandId));
    }

    private Map<String, Object> view(AdminPrincipal p, long id) {
        List<String> can = authz.permissions(p.adminUserId());
        return plans.detail(id, p.adminUserId(), can.contains(MENU + ":WRITE"), can.contains(MENU + ":APPROVE"));
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, String type, long id, String what) {
        log(p, req, type, "SCM_PRODUCTION_PLAN", id, what);
        return view(p, id);
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String table, long id, String what) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("작업", what);
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(m), LocalDateTime.now(clock), table, id);
    }
}
