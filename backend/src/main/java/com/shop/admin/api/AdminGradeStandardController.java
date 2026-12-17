package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.service.GradeStandardService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 재고 등급 기준 관리자 API (메뉴 INV_GRADE_STANDARD, 관리자 AD-37 A·AD-40 B, 구현 IM-632 A~IM-637 A). 담당 범위 없음.
 * 조회·미리 보기는 READ, 발행과 취소는 APPROVE. 발행은 승인 관리자가 부르고 본문의 요청 관리자는 그 메뉴 WRITE 권한이 있어야 한다.
 */
@RestController
@RequestMapping("/api/admin/stock-grade-standards")
public class AdminGradeStandardController {

    private static final String MENU = "INV_GRADE_STANDARD", TABLE = "INV_STOCK_GRADE_STANDARD";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final GradeStandardService service;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminGradeStandardController(GradeStandardService service, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.service = service;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    public record RegisterRequest(LocalDate applyStartDt, int safetyQty, Integer reorderQty, int storageSafetyQty, Integer storageReorderQty,
                                  String reasonCd, String reasonCn, LocalDate reviewDueDt, Long previousId, Long requestedAdminId) {}

    public record CancelRequest(String reason) {}

    /** 등급·재검토 지난 기준 조건. 버전 상태는 CURRENT·SCHEDULED·ENDED·CANCELED */
    @GetMapping
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> list(@RequestParam(required = false) String grade, @RequestParam(defaultValue = "false") boolean reviewOverdue) {
        return service.list(grade, reviewOverdue);
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> detail(@PathVariable long id) {
        return service.detail(id);
    }

    /** 등급 없음 기본값을 바꿨을 때의 영향 (IM-637 A) */
    @GetMapping("/preview")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> preview(@RequestParam int safetyQty, @RequestParam(required = false) Integer reorderQty,
                                       @RequestParam int storageSafetyQty, @RequestParam(required = false) Integer storageReorderQty) {
        return service.preview(safetyQty, reorderQty, storageSafetyQty, storageReorderQty);
    }

    @PostMapping
    @AdminPermission(menu = MENU, action = "APPROVE")
    public ResponseEntity<Map<String, Object>> register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody RegisterRequest b) {
        if (b.requestedAdminId() == null) throw new BusinessException(ErrorCode.GRADE_STANDARD_INVALID, "요청 관리자가 필요합니다.");
        if (!authz.permissions(b.requestedAdminId()).contains(MENU + ":WRITE"))
            throw new BusinessException(ErrorCode.GRADE_STANDARD_INVALID, "요청 관리자에게 재고 등급 기준 작성 권한이 없습니다.");
        Map<String, Object> r = service.register(p.adminUserId(), b.requestedAdminId(), new GradeStandardService.Input(b.applyStartDt(), b.safetyQty(), b.reorderQty(),
                b.storageSafetyQty(), b.storageReorderQty(), b.reasonCd(), b.reasonCn(), b.reviewDueDt(), b.previousId()));
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", "재고 등급 기준 발행");
        ref.put("요청 관리자", b.requestedAdminId());
        ref.put("적용 시작일", String.valueOf(b.applyStartDt()));
        ref.put("바꾼 현재고 수", r.get("defaultsAppliedStockCnt"));   // 미래 버전이면 없음 (IM-636 A)
        log(p, req, "CREATE", ((Number) r.get("gradeStandardId")).longValue(), ref);
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    /** 시작 전 버전 취소 (IM-635 A). 사유는 작업 로그에 */
    @PostMapping("/{id}/cancel")
    @AdminPermission(menu = MENU, action = "APPROVE")
    public Map<String, Object> cancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody CancelRequest b) {
        String reason = b.reason() == null ? "" : b.reason().trim();
        if (reason.isEmpty() || reason.length() > 300) throw new BusinessException(ErrorCode.GRADE_STANDARD_INVALID, "취소 사유는 1~300자입니다.");
        Map<String, Object> r = service.cancel(id);
        log(p, req, "STATUS_CHANGE", id, Map.of("작업", "재고 등급 기준 시작 전 취소", "사유", reason));
        return r;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, long id, Map<String, Object> ref) {
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS), TABLE, id);
    }
}
