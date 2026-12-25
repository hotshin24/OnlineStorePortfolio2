package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.display.service.ExhibitionService.Page;
import com.shop.display.service.NoticeService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 공지 관리 (확정표 3장). 쓰기는 작성·검수 요청·예약 거두기·긴급 숨김·철회, 승인은 승인·반려. 개인정보가 없어 열람 사유를 받지 않는다 */
@RestController
@RequestMapping("/api/admin/notices")
public class AdminNoticeController {

    static final String MENU = "PRM_NOTICE";

    public record VersionBody(Integer rowVersion) {}
    public record ReasonBody(String reason, Integer rowVersion) {}
    /** publishReason은 이미 공개한 것을 고친 승인에만 */
    public record ApproveBody(String publishReason, String publishDetail, Integer rowVersion) {}

    private final NoticeService service;
    private final AdminAuthorization auth;
    private final AdminWorkLog workLog;

    public AdminNoticeController(NoticeService service, AdminAuthorization auth, AdminWorkLog workLog) {
        this.service = service;
        this.auth = auth;
        this.workLog = workLog;
    }

    @GetMapping
    @AdminPermission(menu = "PRM_NOTICE", action = "READ")
    public Page list(@RequestParam(required = false) String status, @RequestParam(required = false) String type, @RequestParam(required = false) String keyword,
                     @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.search(blank(status), blank(type), blank(keyword), page, size);
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "PRM_NOTICE", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        return service.detail(id, p.adminUserId(), auth.permissions(p.adminUserId()));
    }

    @GetMapping("/{id}/versions")
    @AdminPermission(menu = "PRM_NOTICE", action = "READ")
    public List<Map<String, Object>> versions(@PathVariable long id) {
        return service.versions(id);
    }

    @PostMapping
    @AdminPermission(menu = "PRM_NOTICE", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody NoticeService.Input b, HttpServletRequest req) {
        return done(p, req, service.create(b, p.adminUserId()), "공지 등록", Map.of());
    }

    @PutMapping("/{id}")
    @AdminPermission(menu = "PRM_NOTICE", action = "WRITE")
    public Map<String, Object> update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody NoticeService.Input b, HttpServletRequest req) {
        service.update(id, b, p.adminUserId());
        return done(p, req, id, "공지 수정", Map.of());
    }

    @DeleteMapping("/{id}")
    @AdminPermission(menu = "PRM_NOTICE", action = "WRITE")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestParam(required = false) Integer rowVersion, HttpServletRequest req) {
        service.delete(id, rowVersion, p.adminUserId());
        workLog.done(p, req, MENU, MENU, id, "공지 삭제", Map.of());
    }

    @PostMapping("/{id}/request-review")
    @AdminPermission(menu = "PRM_NOTICE", action = "WRITE")
    public Map<String, Object> requestReview(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody VersionBody b, HttpServletRequest req) {
        service.requestReview(id, b.rowVersion(), p.adminUserId());
        return done(p, req, id, "공지 검수 요청", Map.of());
    }

    @PostMapping("/{id}/approve")
    @AdminPermission(menu = "PRM_NOTICE", action = "APPROVE")
    public Map<String, Object> approve(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ApproveBody b, HttpServletRequest req) {
        service.approve(id, b.rowVersion(), b.publishReason(), b.publishDetail(), p.adminUserId());
        return done(p, req, id, "공지 승인", Map.of());
    }

    @PostMapping("/{id}/reject")
    @AdminPermission(menu = "PRM_NOTICE", action = "APPROVE")
    public Map<String, Object> reject(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b, HttpServletRequest req) {
        service.reject(id, b.rowVersion(), b.reason());
        return done(p, req, id, "공지 반려", Map.of("사유", b.reason()));
    }

    @PostMapping("/{id}/unschedule")
    @AdminPermission(menu = "PRM_NOTICE", action = "WRITE")
    public Map<String, Object> unschedule(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody VersionBody b, HttpServletRequest req) {
        service.unschedule(id, b.rowVersion());
        return done(p, req, id, "공지 예약 거두기", Map.of());
    }

    @PostMapping("/{id}/emergency-hide")
    @AdminPermission(menu = "PRM_NOTICE", action = "WRITE")
    public Map<String, Object> emergencyHide(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b, HttpServletRequest req) {
        service.emergencyHide(id, b.rowVersion(), b.reason());
        return done(p, req, id, "공지 긴급 숨김", Map.of("사유", b.reason()));
    }

    @PostMapping("/{id}/revoke")
    @AdminPermission(menu = "PRM_NOTICE", action = "WRITE")
    public Map<String, Object> revoke(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b, HttpServletRequest req) {
        service.revoke(id, b.rowVersion(), b.reason());
        return done(p, req, id, "공지 철회", Map.of("사유", b.reason()));
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, MENU, MENU, id, work, more);
        return detail(p, id);
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }
}
