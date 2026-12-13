package com.shop.admin.api;

import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.PiiQuery;
import com.shop.notification.domain.TemplateAdminRow;
import com.shop.notification.service.NotificationSendQueryService;
import com.shop.notification.service.NotificationSendQueryService.Detail;
import com.shop.notification.service.NotificationSendQueryService.Page;
import com.shop.notification.service.NotificationTemplateService;
import com.shop.notification.service.NotificationTemplateService.Draft;
import com.shop.notification.service.NotificationTemplateService.Expect;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 관리자 알림 템플릿·발송 조회 API (알림 NT-10 A, NT-58 A, NT-59 A, 구현 IM-479 A).
 * <ul>
 *   <li>템플릿 9개: 조회 (SYS_NOTIFICATION, READ), 새 버전·수정·검수 요청·삭제 WRITE, 승인·반려·사용 시작 APPROVE(1차 최고 관리자만).</li>
 *   <li>템플릿 변경은 본문에 화면에서 본 상태(expectStatusCd)와 수정 일시(expectUpdatedAt, 수정 전 행은 비움)를 받아 다르면 409.</li>
 *   <li>승인·반려·사용 시작은 관리자 작업 로그 1행 (STATUS_CHANGE, 대상 SYS_NOTIFICATION_TEMPLATE).</li>
 *   <li>발송 2개: READ + 조회 사유 머리글 필수(@PiiQuery), 목록 BULK_VIEW, 상세 VIEW 정보주체 회원 또는 비회원 주문 (IM-478 A).</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin")
public class AdminNotificationController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record DraftBody(String typeCd, String channelCd, Long sourceTemplateId, @Size(max = 100) String titleCn, String bodyCn,
                            String variableKeyJson, String buttonJson, @Size(max = 500) String changeReasonCn,
                            String expectStatusCd, LocalDateTime expectUpdatedAt) {}

    public record ExpectBody(@NotBlank String expectStatusCd, LocalDateTime expectUpdatedAt) {}

    public record ApproveBody(@NotBlank String expectStatusCd, LocalDateTime expectUpdatedAt, @Size(max = 100) String vendorTemplateCd) {}

    public record RejectBody(@NotBlank String expectStatusCd, LocalDateTime expectUpdatedAt, @NotBlank @Size(max = 500) String rejectReasonCn) {}

    public record StartBody(@NotBlank String expectStatusCd, LocalDateTime expectUpdatedAt, LocalDateTime startAt) {}

    private final NotificationTemplateService templates;
    private final NotificationSendQueryService sends;
    private final PiiAccessLogger accessLog;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminNotificationController(NotificationTemplateService templates, NotificationSendQueryService sends, PiiAccessLogger accessLog,
                                       ActionLogWriter actionLog, Clock clock) {
        this.templates = templates;
        this.sends = sends;
        this.accessLog = accessLog;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 템플릿

    @GetMapping("/notification-templates")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "READ")
    public List<TemplateAdminRow> templates(@RequestParam(required = false) String typeCd, @RequestParam(required = false) String channelCd,
                                            @RequestParam(required = false) String statusCd) {
        return templates.list(typeCd, channelCd, statusCd);
    }

    @GetMapping("/notification-templates/{id}")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "READ")
    public Map<String, Object> template(@PathVariable long id) {
        return templates.detail(id);
    }

    @PostMapping("/notification-templates")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "WRITE")
    public ResponseEntity<TemplateAdminRow> create(@AuthenticationPrincipal AdminPrincipal p, @Valid @RequestBody DraftBody b) {
        return ResponseEntity.status(HttpStatus.CREATED).body(templates.create(p.adminUserId(), draft(b)));
    }

    @PutMapping("/notification-templates/{id}")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "WRITE")
    public TemplateAdminRow update(@PathVariable long id, @Valid @RequestBody DraftBody b) {
        return templates.update(id, draft(b), new Expect(b.expectStatusCd(), b.expectUpdatedAt()));
    }

    @PostMapping("/notification-templates/{id}/review-request")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "WRITE")
    public TemplateAdminRow requestReview(@PathVariable long id, @Valid @RequestBody ExpectBody b) {
        return templates.requestReview(id, new Expect(b.expectStatusCd(), b.expectUpdatedAt()));
    }

    @DeleteMapping("/notification-templates/{id}")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "WRITE")
    public ResponseEntity<Void> delete(@PathVariable long id, @RequestParam String expectStatusCd,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime expectUpdatedAt) {
        templates.delete(id, new Expect(expectStatusCd, expectUpdatedAt));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/notification-templates/{id}/approve")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "APPROVE")
    public TemplateAdminRow approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ApproveBody b) {
        TemplateAdminRow t = templates.approve(id, p.adminUserId(), b.vendorTemplateCd(), new Expect(b.expectStatusCd(), b.expectUpdatedAt()));
        log(p, req, "템플릿 승인", t, Map.of());
        return t;
    }

    @PostMapping("/notification-templates/{id}/reject")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "APPROVE")
    public TemplateAdminRow reject(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody RejectBody b) {
        TemplateAdminRow t = templates.reject(id, p.adminUserId(), b.rejectReasonCn(), new Expect(b.expectStatusCd(), b.expectUpdatedAt()));
        log(p, req, "템플릿 반려", t, Map.of("rejectReasonCn", b.rejectReasonCn()));
        return t;
    }

    @PostMapping("/notification-templates/{id}/start")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "APPROVE")
    public TemplateAdminRow start(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody StartBody b) {
        TemplateAdminRow t = templates.start(id, b.startAt(), new Expect(b.expectStatusCd(), b.expectUpdatedAt()));
        log(p, req, "템플릿 사용 시작", t, Map.of("useStartAt", String.valueOf(t.useStartAt)));
        return t;
    }

    // ---------------------------------------------------------------- 발송 조회 (NT-59 A)

    @GetMapping("/notification-sends")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "READ")
    @PiiQuery(type = "BULK_VIEW")
    public Page sendList(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                         @RequestParam(required = false) String memberNo, @RequestParam(required = false) String orderNo,
                         @RequestParam(required = false) String typeCd, @RequestParam(required = false) String channelCd,
                         @RequestParam(required = false) String statusCd,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                         @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        Page r = sends.sends(new NotificationSendQueryService.Search(memberNo, orderNo, typeCd, channelCd, statusCd, from, to), page, size);
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", "SYS_NOTIFICATION", PiiAccessLogger.Subject.NONE, r.condition(), (int) r.totalCnt());
        return r;
    }

    @GetMapping("/notification-sends/{id}")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "READ")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> send(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        Detail d = sends.send(id);
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "VIEW", "SYS_NOTIFICATION",
                PiiAccessLogger.Subject.order(d.memberId(), d.guestOrderNo()), null, null);
        return d.body();
    }

    // ---------------------------------------------------------------- 도우미

    private static Draft draft(DraftBody b) {
        return new Draft(b.typeCd(), b.channelCd(), b.sourceTemplateId(), b.titleCn(), b.bodyCn(), b.variableKeyJson(), b.buttonJson(), b.changeReasonCn());
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String what, TemplateAdminRow t, Map<String, Object> extra) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", what);
        ref.put("notificationTypeCd", t.notificationTypeCd);
        ref.put("notificationChannelCd", t.notificationChannelCd);
        ref.put("templateVersionNo", t.templateVersionNo);
        ref.putAll(extra);
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", "SYS_NOTIFICATION", req.getRemoteAddr(), JSON.writeValueAsString(ref),
                LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS), "SYS_NOTIFICATION_TEMPLATE", t.notificationTemplateId);
    }
}
