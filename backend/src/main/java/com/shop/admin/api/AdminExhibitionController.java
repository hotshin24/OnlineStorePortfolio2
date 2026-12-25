package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.display.service.ExhibitionService.Page;
import com.shop.display.service.ExhibitionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** 기획전 관리 (확정표 3장). 쓰기는 작성·검수 요청·예약 거두기·긴급 숨김·철회, 승인은 승인·반려. 개인정보가 없어 열람 사유를 받지 않는다 */
@RestController
@RequestMapping("/api/admin/exhibitions")
public class AdminExhibitionController {

    static final String MENU = "PRM_EXHIBITION";

    public record VersionBody(Integer rowVersion) {}
    public record ReasonBody(String reason, Integer rowVersion) {}
    /** publishReason은 이미 공개한 것을 고친 승인에만 */
    public record ApproveBody(String publishReason, String publishDetail, Integer rowVersion) {}

    private final ExhibitionService service;
    private final AdminAuthorization auth;
    private final AdminWorkLog workLog;

    public AdminExhibitionController(ExhibitionService service, AdminAuthorization auth, AdminWorkLog workLog) {
        this.service = service;
        this.auth = auth;
        this.workLog = workLog;
    }

    @GetMapping
    @AdminPermission(menu = "PRM_EXHIBITION", action = "READ")
    public Page list(@RequestParam(required = false) String status, @RequestParam(required = false) String type, @RequestParam(required = false) String keyword,
                     @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.search(blank(status), blank(type), blank(keyword), page, size);
    }

    /** 넣을 상품 찾기: 품번 앞부분이나 이름, 두 글자부터 */
    @GetMapping("/products")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "READ")
    public List<Map<String, Object>> products(@RequestParam(required = false) String keyword) {
        return service.products(keyword);
    }

    @PostMapping(value = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @AdminPermission(menu = "PRM_EXHIBITION", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> image(@RequestPart("image") MultipartFile image) throws IOException {
        if (image.getSize() > com.shop.common.photo.PhotoSanitizer.MAX_BYTES) throw new BusinessException(ErrorCode.DISPLAY_IMAGE_INVALID, "이미지는 10MB까지입니다.");
        String path = service.image(image.getBytes());
        return Map.of("path", path, "url", "/media/" + path);
    }

    public record LookupBody(List<String> styleNos) {}

    @PostMapping("/products/lookup")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "READ")
    public ExhibitionService.Lookup lookup(@RequestBody LookupBody b) {
        return service.lookup(b.styleNos());
    }

    @GetMapping("/campaigns")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "READ")
    public List<Map<String, Object>> campaigns() {
        return service.campaigns();
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        return service.detail(id, p.adminUserId(), auth.permissions(p.adminUserId()));
    }

    @GetMapping("/{id}/versions")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "READ")
    public List<Map<String, Object>> versions(@PathVariable long id) {
        return service.versions(id);
    }

    @PostMapping
    @AdminPermission(menu = "PRM_EXHIBITION", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody ExhibitionService.Input b, HttpServletRequest req) {
        return detail(p, service.create(b, p.adminUserId()));
    }

    @PutMapping("/{id}")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "WRITE")
    public Map<String, Object> update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ExhibitionService.Input b, HttpServletRequest req) {
        service.update(id, b, p.adminUserId());
        return detail(p, id);
    }

    public record TargetsBody(List<com.shop.display.audience.AudienceService.TargetInput> targets, Integer rowVersion) {}

    /** 누구에게 보일지. 빈 목록이면 모두에게 */
    @PutMapping("/{id}/targets")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "WRITE")
    public Map<String, Object> targets(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody TargetsBody b) {
        service.targets(id, b.targets(), b.rowVersion(), p.adminUserId());
        return detail(p, id);
    }

    @DeleteMapping("/{id}")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "WRITE")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestParam(required = false) Integer rowVersion, HttpServletRequest req) {
        service.delete(id, rowVersion, p.adminUserId());
        workLog.done(p, req, MENU, MENU, id, "기획전 삭제", Map.of());
    }

    @PostMapping("/{id}/request-review")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "WRITE")
    public Map<String, Object> requestReview(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody VersionBody b, HttpServletRequest req) {
        service.requestReview(id, b.rowVersion(), p.adminUserId());
        return done(p, req, id, "기획전 검수 요청", Map.of());
    }

    @PostMapping("/{id}/approve")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "APPROVE")
    public Map<String, Object> approve(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ApproveBody b, HttpServletRequest req) {
        service.approve(id, b.rowVersion(), b.publishReason(), b.publishDetail(), p.adminUserId());
        return done(p, req, id, "기획전 승인", Map.of());
    }

    @PostMapping("/{id}/reject")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "APPROVE")
    public Map<String, Object> reject(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b, HttpServletRequest req) {
        service.reject(id, b.rowVersion(), b.reason());
        return done(p, req, id, "기획전 반려", Map.of("사유", b.reason()));
    }

    @PostMapping("/{id}/unschedule")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "WRITE")
    public Map<String, Object> unschedule(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody VersionBody b, HttpServletRequest req) {
        service.unschedule(id, b.rowVersion());
        return done(p, req, id, "기획전 예약 거두기", Map.of());
    }

    @PostMapping("/{id}/emergency-hide")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "WRITE")
    public Map<String, Object> emergencyHide(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b, HttpServletRequest req) {
        service.emergencyHide(id, b.rowVersion(), b.reason());
        return done(p, req, id, "기획전 긴급 숨김", Map.of("사유", b.reason()));
    }

    @PostMapping("/{id}/revoke")
    @AdminPermission(menu = "PRM_EXHIBITION", action = "WRITE")
    public Map<String, Object> revoke(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b, HttpServletRequest req) {
        service.revoke(id, b.rowVersion(), b.reason());
        return done(p, req, id, "기획전 철회", Map.of("사유", b.reason()));
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, MENU, MENU, id, work, more);
        return detail(p, id);
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }
}
