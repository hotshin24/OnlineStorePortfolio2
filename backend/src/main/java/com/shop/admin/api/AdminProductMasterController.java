package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.product.service.ProductMasterService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 관리자 상품 마스터 API (상품 PC-353 A·PC-354 A, 관리자 상품마스터 화면 ①~③, 구현 IM-481 A~IM-489 A). 26개.
 * <ul>
 *   <li>권한 (IM-482 A): 조회 (PRD_MASTER, READ), 컬러 승인·반려 (PRD_MASTER, APPROVE), 나머지 (PRD_MASTER, WRITE). 브랜드 담당 범위는 서비스.</li>
 *   <li>변경 본문에는 화면에서 본 수정 일시 expectUpdatedAt(새 행은 null)이 필요하다 (IM-483 A). 응답은 그 행 전체.</li>
 *   <li>작업 로그: 만들기 CREATE, 사용 중지·재개·시즌 상태 전이 STATUS_CHANGE, 컬러 승인 APPROVE·반려 REJECT (IM-489 A).</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin/product-masters")
public class AdminProductMasterController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MENU = "PRD_MASTER";

    private final ProductMasterService masters;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminProductMasterController(ProductMasterService masters, ActionLogWriter actionLog, Clock clock) {
        this.masters = masters;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    /** 고를 값 (관리자 10, IM-641 A): 코드 그룹, 담당 관리자 후보, 이 관리자의 브랜드 범위 */
    @GetMapping("/options")
    @AdminPermission(menu = MENU, action = "READ")
    public ProductMasterService.Options options(@AuthenticationPrincipal AdminPrincipal p) {
        return masters.options(p.adminUserId());
    }

    // ---------------------------------------------------------------- 브랜드·라인 (화면 ①)

    @GetMapping("/brands")
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> brands(@RequestParam(required = false) String useYn) {
        return masters.brands(useYn);
    }

    @GetMapping("/brands/{id}")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> brand(@PathVariable long id) {
        return masters.brand(id);
    }

    @PostMapping("/brands")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<Map<String, Object>> createBrand(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody Map<String, Object> b) {
        long id = masters.createBrand(p.adminUserId(), b);
        log(p, req, "CREATE", "PRD_BRAND", id, "브랜드·라인 만들기", Map.of("brandCd", String.valueOf(b.get("brandCd"))));
        return ResponseEntity.status(HttpStatus.CREATED).body(masters.brand(id));
    }

    @Transactional
    @PutMapping("/brands/{id}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> updateBrand(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.updateBrand(p.adminUserId(), id, b);
        return masters.brand(id);
    }

    @Transactional
    @PostMapping("/brands/{id}/stop")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> stopBrand(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.stopBrand(p.adminUserId(), id, b);
        log(p, req, "STATUS_CHANGE", "PRD_BRAND", id, "브랜드 사용 중지", reason(b));
        return masters.brand(id);
    }

    @Transactional
    @PostMapping("/brands/{id}/resume")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> resumeBrand(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.resumeBrand(p.adminUserId(), id, b);
        log(p, req, "STATUS_CHANGE", "PRD_BRAND", id, "브랜드 사용 재개", Map.of());
        return masters.brand(id);
    }

    // ---------------------------------------------------------------- 시즌 (화면 ②)

    @GetMapping("/seasons")
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> seasons(@RequestParam(required = false) String statusCd) {
        return masters.seasons(statusCd);
    }

    @GetMapping("/seasons/{id}")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> season(@PathVariable long id) {
        return masters.season(id);
    }

    @PostMapping("/seasons")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<Map<String, Object>> createSeason(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody Map<String, Object> b) {
        long id = masters.createSeason(p.adminUserId(), b);
        log(p, req, "CREATE", "PRD_SEASON", id, "시즌 만들기", Map.of());
        return ResponseEntity.status(HttpStatus.CREATED).body(masters.season(id));
    }

    @Transactional
    @PutMapping("/seasons/{id}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> updateSeason(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.updateSeason(p.adminUserId(), id, b);
        return masters.season(id);
    }

    @Transactional
    @PostMapping("/seasons/{id}/status")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> transitSeason(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Map<String, Object> b) {
        String to = masters.transitSeason(p.adminUserId(), id, b);
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("toStatusCd", to);
        if (b.get("endReasonCd") != null) ref.put("endReasonCd", b.get("endReasonCd"));
        log(p, req, "STATUS_CHANGE", "PRD_SEASON", id, "시즌 상태 전이", ref);
        return masters.season(id);
    }

    @Transactional
    @PostMapping("/seasons/{id}/plan-confirmation")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> confirmSeasonPlan(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.confirmSeasonPlan(p.adminUserId(), id, b);
        return masters.season(id);
    }

    // ---------------------------------------------------------------- 관리 분류 (화면 ②)

    @GetMapping("/categories")
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> categories(@RequestParam(required = false, defaultValue = "false") boolean reviewDue) {
        return masters.categories(reviewDue);
    }

    @GetMapping("/categories/{id}")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> category(@PathVariable long id) {
        return masters.category(id);
    }

    @Transactional
    @PutMapping("/categories/{id}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> updateCategory(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.updateCategory(p.adminUserId(), id, b);
        return masters.category(id);
    }

    @Transactional
    @PostMapping("/categories/{id}/stop")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> stopCategory(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.stopCategory(p.adminUserId(), id, b);
        log(p, req, "STATUS_CHANGE", "PRD_CATEGORY", id, "관리 분류 사용 중지", reason(b));
        return masters.category(id);
    }

    @Transactional
    @PostMapping("/categories/{id}/resume")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> resumeCategory(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.resumeCategory(p.adminUserId(), id, b);
        log(p, req, "STATUS_CHANGE", "PRD_CATEGORY", id, "관리 분류 사용 재개", Map.of());
        return masters.category(id);
    }

    @Transactional
    @PostMapping("/categories/{id}/review")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> reviewCategory(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.reviewCategory(p.adminUserId(), id, b);
        return masters.category(id);
    }

    // ---------------------------------------------------------------- 컬러 (화면 ③)

    @GetMapping("/colors")
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> colors(@RequestParam(required = false) String useYn, @RequestParam(required = false) String familyCd,
                                            @RequestParam(required = false) String q) {
        return masters.colors(useYn, familyCd, q);
    }

    @GetMapping("/colors/{id}")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> color(@PathVariable long id) {
        return masters.color(id);
    }

    @PostMapping("/colors")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<Map<String, Object>> createColor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody Map<String, Object> b) {
        long id = masters.createColor(p.adminUserId(), b);
        log(p, req, "CREATE", "PRD_COLOR", id, "컬러 초안", Map.of("colorCd", String.valueOf(b.get("colorCd"))));
        return ResponseEntity.status(HttpStatus.CREATED).body(masters.color(id));
    }

    @Transactional
    @PutMapping("/colors/{id}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> updateColor(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.updateColor(p.adminUserId(), id, b);
        return masters.color(id);
    }

    @Transactional
    @PostMapping("/colors/{id}/approve")
    @AdminPermission(menu = MENU, action = "APPROVE")
    public Map<String, Object> approveColor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.approveColor(p.adminUserId(), id, b);
        log(p, req, "APPROVE", "PRD_COLOR", id, "컬러 승인", Map.of());
        return masters.color(id);
    }

    @PostMapping("/colors/{id}/reject")
    @AdminPermission(menu = MENU, action = "APPROVE")
    public ResponseEntity<Void> rejectColor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Map<String, Object> b) {
        String code = masters.rejectColor(p.adminUserId(), id, b);
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("colorCd", code);
        if (b.get("rejectReasonCn") != null) ref.put("rejectReasonCn", b.get("rejectReasonCn"));
        log(p, req, "REJECT", "PRD_COLOR", id, "컬러 반려(초안 삭제)", ref);
        return ResponseEntity.noContent().build();
    }

    @Transactional
    @PostMapping("/colors/{id}/stop")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> stopColor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.stopColor(p.adminUserId(), id, b);
        log(p, req, "STATUS_CHANGE", "PRD_COLOR", id, "컬러 사용 중지", reason(b));
        return masters.color(id);
    }

    @Transactional
    @PostMapping("/colors/{id}/resume")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> resumeColor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Map<String, Object> b) {
        masters.resumeColor(p.adminUserId(), id, b);
        log(p, req, "STATUS_CHANGE", "PRD_COLOR", id, "컬러 사용 재개", Map.of());
        return masters.color(id);
    }

    // ----------------------------------------------------------------

    private static Map<String, Object> reason(Map<String, Object> b) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (b.get("stopReasonCd") != null) m.put("stopReasonCd", b.get("stopReasonCd"));
        if (b.get("stopReasonCn") != null) m.put("stopReasonCn", b.get("stopReasonCn"));
        return m;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String table, long id, String what, Map<String, Object> extra) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", what);
        ref.putAll(extra);
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(ref),
                LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS), table, id);
    }
}
