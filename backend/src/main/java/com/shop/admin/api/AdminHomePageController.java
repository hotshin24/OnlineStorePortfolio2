package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.display.service.ExhibitionService.Page;
import com.shop.common.web.SalesChannel;
import com.shop.display.service.ContentService;
import com.shop.display.service.HomePageService;
import com.shop.display.service.HomeQueryService;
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
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 메인 화면의 판 (PM-199 A). 승인은 쓴 사람이 아닌 관리자가 한다 */
@RestController
@RequestMapping("/api/admin/home-pages")
public class AdminHomePageController {

    static final String MENU = "PRM_DISPLAY_PAGE";

    public record CreateBody(Long copyOf) {}
    public record VersionBody(Integer rowVersion) {}
    public record ReasonBody(String reason, Integer rowVersion) {}

    private final HomePageService service;
    private final HomeQueryService homes;
    private final ContentService contents;
    private final ExhibitionService exhibitions;
    private final AdminAuthorization auth;
    private final AdminWorkLog workLog;

    public AdminHomePageController(HomePageService service, HomeQueryService homes, ContentService contents, ExhibitionService exhibitions, AdminAuthorization auth, AdminWorkLog workLog) {
        this.service = service;
        this.homes = homes;
        this.contents = contents;
        this.exhibitions = exhibitions;
        this.auth = auth;
        this.workLog = workLog;
    }

    @GetMapping
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "READ")
    public Page list(@RequestParam(required = false) String status, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.search(status == null || status.isBlank() ? null : status, page, size);
    }

    /** 칸이 여는 곳 찾기. 상품은 두 글자부터 */
    @GetMapping("/targets")
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "READ")
    public Object targets(@RequestParam String type, @RequestParam(required = false) String keyword) {
        String k = keyword == null || keyword.isBlank() ? null : keyword.strip();
        return switch (type) {
            case "PRODUCT" -> exhibitions.products(k);
            case "EXHIBITION" -> exhibitions.search(null, null, k, 1, 50).items();
            case "CONTENT" -> contents.search(null, null, k, 1, 50).items();
            default -> throw new BusinessException(ErrorCode.INVALID_REQUEST, "찾을 종류를 골라 주세요.");
        };
    }

    @PostMapping(value = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> image(@RequestPart("image") MultipartFile image) throws IOException {
        if (image.getSize() > com.shop.common.photo.PhotoSanitizer.MAX_BYTES) throw new BusinessException(ErrorCode.DISPLAY_IMAGE_INVALID, "이미지는 10MB까지입니다.");
        String path = contents.upload(image.getBytes());
        return Map.of("path", path, "url", "/media/" + path);
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        return service.detail(id, p.adminUserId(), auth.permissions(p.adminUserId()));
    }

    /** 고객이 볼 모양 그대로. at을 빼면 이 판이 시작하는 시각 */
    @GetMapping("/{id}/preview")
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "READ")
    public HomeQueryService.Home preview(@PathVariable long id, @RequestParam(defaultValue = "PC") SalesChannel channel, @RequestParam(required = false) LocalDateTime at) {
        return homes.preview(id, channel, at);
    }

    /** copyOf를 빼면 지금 보이는 판을 베낀다. 되돌리기는 예전 판을 베끼는 것이다 */
    @PostMapping
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody CreateBody b) {
        return detail(p, service.create(b.copyOf(), p.adminUserId()));
    }

    @PutMapping("/{id}")
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "WRITE")
    public Map<String, Object> update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody HomePageService.Input b) {
        service.update(id, b, p.adminUserId());
        return detail(p, id);
    }

    @DeleteMapping("/{id}")
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "WRITE")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestParam(required = false) Integer rowVersion, HttpServletRequest req) {
        service.delete(id, rowVersion, p.adminUserId());
        workLog.done(p, req, MENU, MENU, id, "메인 삭제", Map.of());
    }

    @PostMapping("/{id}/request-review")
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "WRITE")
    public Map<String, Object> requestReview(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody VersionBody b, HttpServletRequest req) {
        service.requestReview(id, b.rowVersion());
        return done(p, req, id, "메인 검수 요청", Map.of());
    }

    @PostMapping("/{id}/approve")
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "APPROVE")
    public Map<String, Object> approve(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody VersionBody b, HttpServletRequest req) {
        service.approve(id, b.rowVersion(), p.adminUserId());
        return done(p, req, id, "메인 승인", Map.of());
    }

    @PostMapping("/{id}/reject")
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "APPROVE")
    public Map<String, Object> reject(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b, HttpServletRequest req) {
        service.reject(id, b.rowVersion(), b.reason());
        return done(p, req, id, "메인 반려", Map.of("사유", b.reason()));
    }

    @PostMapping("/{id}/unschedule")
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "WRITE")
    public Map<String, Object> unschedule(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody VersionBody b, HttpServletRequest req) {
        service.unschedule(id, b.rowVersion());
        return done(p, req, id, "메인 예약 거두기", Map.of());
    }

    @PostMapping("/{id}/emergency-hide")
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "WRITE")
    public Map<String, Object> emergencyHide(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b, HttpServletRequest req) {
        service.emergencyHide(id, b.rowVersion(), b.reason());
        return done(p, req, id, "메인 긴급 숨김", Map.of("사유", b.reason()));
    }

    @PostMapping("/{id}/revoke")
    @AdminPermission(menu = "PRM_DISPLAY_PAGE", action = "WRITE")
    public Map<String, Object> revoke(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b, HttpServletRequest req) {
        service.revoke(id, b.rowVersion(), b.reason());
        return done(p, req, id, "메인 철회", Map.of("사유", b.reason()));
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, MENU, MENU, id, work, more);
        return detail(p, id);
    }
}
