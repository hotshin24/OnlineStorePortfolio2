package com.shop.admin.api;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.shop.admin.query.AdminAuditService;
import com.shop.admin.query.AdminAuditService.AccessPage;
import com.shop.admin.query.AdminAuditService.Detail;
import com.shop.admin.query.AdminAuditService.Page;
import com.shop.admin.query.AdminAuditService.Paging;
import com.shop.admin.query.AdminAuditService.Review;
import com.shop.admin.query.AdminAuditService.ReviewCompleted;
import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.PiiQuery;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 감사 기록 조회 API 8개 (구현 IM-522 A~IM-530 A, 관리자 시스템 화면 ①②).
 * <ul>
 *   <li>접속 기록·점검: 메뉴 SYS_PII_ACCESS_LOG (조회 READ, 점검 완료 WRITE). 작업·변경 로그: SYS_ADMIN_ACTION_LOG READ (AD-38 A).</li>
 *   <li>이 화면 조회도 접속 기록 1행: 목록·점검 요약 BULK_VIEW, 상세 VIEW. 사유는 묻지 않고 SYSTEM_OPERATION (SY-33 A, IM-523 A).
 *       권한이 없으면 실패 행 NO_PERMISSION (IM-320 A).</li>
 *   <li>점검 완료는 관리자 작업 로그 PII_ACCESS_REVIEW 1행 (SY-34 A, IM-529 A).</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin")
public class AdminAuditController {

    public record ReviewBody(LocalDate from, LocalDate to, String actionCn) {}

    private final AdminAuditService audit;
    private final PiiAccessLogger accessLog;
    private final com.shop.admin.service.AdminAuthorization auth;
    private final com.shop.admin.query.PurgeReviewService purges;

    public AdminAuditController(AdminAuditService audit, PiiAccessLogger accessLog, com.shop.admin.service.AdminAuthorization auth,
                                com.shop.admin.query.PurgeReviewService purges) {
        this.purges = purges;
        this.audit = audit;
        this.accessLog = accessLog;
        this.auth = auth;
    }

    /**
     * 감사 화면 고를 값: 관리자 ID·로그인 ID·이름·상태 (구현 IM-733 A). 두 감사 메뉴 중 하나의 조회 권한이면 된다(퇴사자도 기록에 남아 포함).
     * 메뉴가 둘이라 주석 대신 여기서 확인하고, 둘 다 없으면 접속 기록 메뉴 권한 부족으로 403. 개인정보가 없어 접속 기록은 남기지 않는다
     */
    @GetMapping("/audit-options")
    public AdminAuditService.Options options(@AuthenticationPrincipal AdminPrincipal p) {
        var perms = auth.permissions(p.adminUserId());
        if (!perms.contains("SYS_PII_ACCESS_LOG:READ") && !perms.contains("SYS_ADMIN_ACTION_LOG:READ"))
            auth.requirePermission(p.adminUserId(), "SYS_PII_ACCESS_LOG", "READ");
        return audit.options();
    }

    /** 접속 기록 목록 (화면 ①②). 정보주체 유형·참조 값을 함께 주면 회원별 열람 이력(typeCounts, 화면 ⑤)과 3년 기간 */
    @GetMapping("/pii-access-logs")
    @AdminPermission(menu = "SYS_PII_ACCESS_LOG", action = "READ")
    @PiiQuery(type = "BULK_VIEW", fixedReason = "SYSTEM_OPERATION")
    public AccessPage accessLogs(@AuthenticationPrincipal AdminPrincipal p,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                 @RequestParam(required = false) List<String> accessTypeCd, @RequestParam(required = false) Long adminUserId,
                                 @RequestParam(required = false) String subjectTypeCd, @RequestParam(required = false) String subjectRefVal,
                                 @RequestParam(required = false) String resultCd, @RequestParam(required = false) Integer page,
                                 @RequestParam(required = false) Integer size, HttpServletRequest req) {
        AccessPage r = audit.accessLogs(from, to, accessTypeCd, adminUserId, subjectTypeCd, subjectRefVal, resultCd, new Paging(page, size));
        bulk(req, p, "SYS_PII_ACCESS_LOG", r.page());
        return r;
    }

    @GetMapping("/pii-access-logs/{id}")
    @AdminPermission(menu = "SYS_PII_ACCESS_LOG", action = "READ")
    @PiiQuery(type = "VIEW", fixedReason = "SYSTEM_OPERATION")
    public Map<String, Object> accessLog(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, HttpServletRequest req) {
        return view(req, p, "SYS_PII_ACCESS_LOG", audit.accessLog(id));
    }

    /** 다운로드 1건의 대상 회원 목록 (화면 ③, IM-690 A) */
    @GetMapping("/pii-access-logs/{id}/subjects")
    @AdminPermission(menu = "SYS_PII_ACCESS_LOG", action = "READ")
    @PiiQuery(type = "BULK_VIEW", fixedReason = "SYSTEM_OPERATION")
    public AdminAuditService.Page accessSubjects(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestParam(required = false) Integer page,
                                                 @RequestParam(required = false) Integer size, HttpServletRequest req) {
        AdminAuditService.Page r = audit.accessSubjects(id, new Paging(page, size));
        bulk(req, p, "SYS_PII_ACCESS_LOG", r);
        return r;
    }

    /** 점검 요약 (화면 ④). 업무 시간 밖 조회·연속 로그인 실패 목록과 아이디가 들어 있어 대량 조회 1행 */
    @GetMapping("/pii-access-review")
    @AdminPermission(menu = "SYS_PII_ACCESS_LOG", action = "READ")
    @PiiQuery(type = "BULK_VIEW", fixedReason = "SYSTEM_OPERATION")
    public Review review(@AuthenticationPrincipal AdminPrincipal p,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, HttpServletRequest req) {
        Review r = audit.review(from, to);
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", "SYS_PII_ACCESS_LOG", PiiAccessLogger.Subject.NONE,
                "점검 요약, 기간=" + r.from() + "~" + r.to(), (int) Math.min(Integer.MAX_VALUE, r.offHours().size() + r.loginFailureStreaks().size()));
        return r;
    }

    /** 점검 완료 (화면 ⑥): 작업 로그 PII_ACCESS_REVIEW 1행, 201 */
    @PostMapping("/pii-access-review/complete")
    @AdminPermission(menu = "SYS_PII_ACCESS_LOG", action = "WRITE")
    public ResponseEntity<ReviewCompleted> complete(@AuthenticationPrincipal AdminPrincipal p, @RequestBody ReviewBody b, HttpServletRequest req) {
        ReviewCompleted r = audit.completeReview(p.adminUserId(), b == null ? null : b.from(), b == null ? null : b.to(), b == null ? null : b.actionCn(),
                req.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    /** 개인정보 파기 결과 확인 요약 (배치 BT-31 A): 파기 작업마다 실행·성공·실패·처리 건수. 개인정보가 없어 접속 기록 없음 */
    @GetMapping("/pii-purge-review")
    @AdminPermission(menu = "SYS_PII_ACCESS_LOG", action = "READ")
    public com.shop.admin.query.PurgeReviewService.Summary purgeReview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return purges.summary(from, to);
    }

    /** 파기 결과 확인 완료: 작업 로그 PII_PURGE_REVIEW 1행 (시스템 SY-42 A), 201 */
    @PostMapping("/pii-purge-review/complete")
    @AdminPermission(menu = "SYS_PII_ACCESS_LOG", action = "WRITE")
    public ResponseEntity<com.shop.admin.query.PurgeReviewService.Completed> completePurgeReview(@AuthenticationPrincipal AdminPrincipal p,
                                                                                               @RequestBody ReviewBody b, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(purges.complete(p.adminUserId(), b == null ? null : b.from(), b == null ? null : b.to(),
                b == null ? null : b.actionCn(), req.getRemoteAddr()));
    }

    /** 관리자 작업 로그 목록 (화면 ⑦) */
    @GetMapping("/admin-action-logs")
    @AdminPermission(menu = "SYS_ADMIN_ACTION_LOG", action = "READ")
    @PiiQuery(type = "BULK_VIEW", fixedReason = "SYSTEM_OPERATION")
    public Page actionLogs(@AuthenticationPrincipal AdminPrincipal p,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                           @RequestParam(required = false) Long adminUserId, @RequestParam(required = false) String actionTypeCd,
                           @RequestParam(required = false) String screenFunctionCd, @RequestParam(required = false) String targetTableNm,
                           @RequestParam(required = false) Long targetId, @RequestParam(required = false) String resultCd,
                           @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size, HttpServletRequest req) {
        Page r = audit.actionLogs(from, to, adminUserId, actionTypeCd, screenFunctionCd, targetTableNm, targetId, resultCd, new Paging(page, size));
        bulk(req, p, "SYS_ADMIN_ACTION_LOG", r);
        return r;
    }

    /** 작업 로그 상세 + 이 작업으로 바뀐 값 목록 (화면 ⑨) */
    @GetMapping("/admin-action-logs/{id}")
    @AdminPermission(menu = "SYS_ADMIN_ACTION_LOG", action = "READ")
    @PiiQuery(type = "VIEW", fixedReason = "SYSTEM_OPERATION")
    public Map<String, Object> actionLog(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, HttpServletRequest req) {
        return view(req, p, "SYS_ADMIN_ACTION_LOG", audit.actionLog(id));
    }

    /** 데이터 변경 로그 목록 (화면 ⑧). 값은 넣지 않는다 (IM-524 A) */
    @GetMapping("/data-change-logs")
    @AdminPermission(menu = "SYS_ADMIN_ACTION_LOG", action = "READ")
    @PiiQuery(type = "BULK_VIEW", fixedReason = "SYSTEM_OPERATION")
    public Page dataChanges(@AuthenticationPrincipal AdminPrincipal p,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                            @RequestParam(required = false) String targetTableNm, @RequestParam(required = false) Long targetId,
                            @RequestParam(required = false) String changedColumn, @RequestParam(required = false) Long adminActionLogId,
                            @RequestParam(required = false) String changeChannelCd, @RequestParam(required = false) Integer page,
                            @RequestParam(required = false) Integer size, HttpServletRequest req) {
        Page r = audit.dataChanges(from, to, targetTableNm, targetId, changedColumn, adminActionLogId, changeChannelCd, new Paging(page, size));
        bulk(req, p, "SYS_ADMIN_ACTION_LOG", r);
        return r;
    }

    /** 데이터 변경 로그 상세: 변경 전·후 값 + 관련 작업 로그. 접속 기록 VIEW, 회원 계열이면 정보주체 회원 (IM-524 A) */
    @GetMapping("/data-change-logs/{id}")
    @AdminPermission(menu = "SYS_ADMIN_ACTION_LOG", action = "READ")
    @PiiQuery(type = "VIEW", fixedReason = "SYSTEM_OPERATION")
    public Map<String, Object> dataChange(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, HttpServletRequest req) {
        return view(req, p, "SYS_ADMIN_ACTION_LOG", audit.dataChange(id));
    }

    private void bulk(HttpServletRequest req, AdminPrincipal p, String screen, Page r) {
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", screen, PiiAccessLogger.Subject.NONE, r.condition(),
                (int) Math.min(Integer.MAX_VALUE, r.totalCnt()));
    }

    private Map<String, Object> view(HttpServletRequest req, AdminPrincipal p, String screen, Detail d) {
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "VIEW", screen, d.subject(), null, null);
        return new LinkedHashMap<>(d.row());
    }
}
