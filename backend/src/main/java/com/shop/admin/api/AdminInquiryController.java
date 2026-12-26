package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.query.PiiAccessLogger.Subject;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.ActionView;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.admin.web.PiiQuery;
import com.shop.inquiry.domain.InquiryRows.Attachment;
import com.shop.inquiry.service.InquiryAdminService;
import com.shop.inquiry.service.InquiryEvaluationService;
import com.shop.inquiry.service.InquiryQueryService;
import com.shop.inquiry.service.InquiryQueryService.*;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 관리자 1:1 문의 (확정표 4장 10). 목록과 상세, 사진은 열람 사유를 받고 접속 기록을 남긴 뒤에만 준다. 처리는 끝난 뒤 작업 로그 1행 */
@RestController
@RequestMapping("/api/admin/inquiries")
public class AdminInquiryController {

    static final String MENU = "CLM_INQUIRY", TABLE = "CLM_INQUIRY";

    public record AssignBody(Long adminUserId, Integer rowVersion) {}
    /** askBack이 true면 되묻기. correctedMessageId는 앞선 답변을 바로잡을 때만 */
    public record AnswerBody(String body, Boolean askBack, Long correctedMessageId, Integer rowVersion) {}
    public record MemoBody(String body) {}
    /** 종료 사유, 자동 종료 보류의 까닭(비우면 풂), 글을 숨기는 까닭 */
    public record ReasonBody(String reason, Integer rowVersion) {}

    public record AbuseBody(Long messageId, String reason, String detail, Integer rowVersion) {}

    private final InquiryQueryService queries;
    private final InquiryEvaluationService evaluations;
    private final InquiryAdminService commands;
    private final PiiAccessLogger access;
    private final AdminWorkLog workLog;
    private final AdminAuthorization auth;

    public AdminInquiryController(InquiryQueryService queries, InquiryEvaluationService evaluations, InquiryAdminService commands, PiiAccessLogger access, AdminWorkLog workLog, AdminAuthorization auth) {
        this.queries = queries;
        this.evaluations = evaluations;
        this.commands = commands;
        this.access = access;
        this.workLog = workLog;
        this.auth = auth;
    }

    @GetMapping
    @AdminPermission(menu = "CLM_INQUIRY", action = "READ")
    @PiiQuery(type = "BULK_VIEW")
    public AdminPage list(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestParam(required = false) String status, @RequestParam(required = false) String type,
                          @RequestParam(defaultValue = "false") boolean mine, @RequestParam(defaultValue = "false") boolean unassigned, @RequestParam(defaultValue = "false") boolean overdue,
                          @RequestParam(defaultValue = "false") boolean openOnly, @RequestParam(defaultValue = "false") boolean abuseOnly, @RequestParam(required = false) String inquiryNo, @RequestParam(required = false) String memberNo,
                          @RequestParam(required = false) String orderNo, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @RequestParam(required = false) String sort,
                          @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        AdminPage r = queries.search(blank(status), blank(type), mine ? p.adminUserId() : null, unassigned, overdue, openOnly, abuseOnly, blank(inquiryNo), blank(memberNo), blank(orderNo), from, to, blank(sort),
                page, size);
        String condition = "status=" + status + ", type=" + type + ", mine=" + mine + ", unassigned=" + unassigned + ", overdue=" + overdue + ", openOnly=" + openOnly + ", abuseOnly=" + abuseOnly + ", inquiry=" + inquiryNo
                + ", member=" + memberNo + ", order=" + orderNo + ", from=" + from + ", to=" + to;
        access.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", MENU, Subject.NONE, condition, r.totalCnt());
        return r;
    }

    @GetMapping("/counts")
    @AdminPermission(menu = "CLM_INQUIRY", action = "READ")
    public Map<String, Object> counts(@AuthenticationPrincipal AdminPrincipal p) {
        return queries.counts(p.adminUserId());
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "CLM_INQUIRY", action = "READ")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, HttpServletRequest req) {
        Detail d = queries.detail(id);
        access.success(req, p.adminUserId(), p.adminSessionId(), "VIEW", MENU, Subject.inquiry(d.memberId(), id), "inquiry=" + id, null);
        String write = auth.permissions(p.adminUserId()).contains(MENU + ":WRITE") ? null : "NO_PERMISSION";
        String open = InquiryQueryService.ended(d) ? "STATE" : null;
        boolean marked = d.body().get("abuse") != null;
        d.body().put("actions", List.of(ActionView.of("ASSIGN", write, open), ActionView.of("ANSWER", write, open), ActionView.of("ASK_BACK", write, open), ActionView.of("MEMO", write),
                ActionView.of("CLOSE", write, open), ActionView.of("AUTO_CLOSE_HOLD", write, open), ActionView.of("HIDE_MESSAGE", write), ActionView.of("DELETE_FILE", write),
                ActionView.of("ABUSE_MARK", write, marked ? "STATE" : null), ActionView.of("ABUSE_UNMARK", write, marked ? null : "STATE")));
        return d.body();
    }

    /** 담당으로 고를 사람: 문의를 처리할 권한이 있고 쓰는 중인 관리자 */
    @GetMapping("/assignees")
    @AdminPermission(menu = "CLM_INQUIRY", action = "READ")
    public List<Map<String, Object>> assignees() {
        return queries.assignees();
    }

    @GetMapping("/{id}/attachments/{attachmentId}")
    @AdminPermission(menu = "CLM_INQUIRY", action = "READ")
    @PiiQuery(type = "VIEW")
    public ResponseEntity<byte[]> photo(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @PathVariable long attachmentId, HttpServletRequest req) {
        Attachment a = queries.file(id, attachmentId);
        byte[] image = queries.read(a);
        access.success(req, p.adminUserId(), p.adminSessionId(), "VIEW", MENU, Subject.inquiry(queries.detail(id).memberId(), id), "inquiry=" + id + ", attachment=" + attachmentId, null);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff").header("Content-Disposition", "inline").body(image);
    }

    // ---- 처리. 모두 상세와 같은 모양을 돌려주므로 열람 사유 머리글도 함께 받는다

    /** 담당을 비우면 자기가 맡는다 */
    @Transactional
    @PostMapping("/{id}/assign")
    @AdminPermission(menu = "CLM_INQUIRY", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> assign(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody AssignBody b, HttpServletRequest req) {
        long to = b.adminUserId() == null ? p.adminUserId() : b.adminUserId();
        commands.assign(id, version(b.rowVersion()), to);
        return done(p, req, id, "문의 담당 지정", Map.of("담당", to));
    }

    @PostMapping("/{id}/answer")
    @AdminPermission(menu = "CLM_INQUIRY", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> answer(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody AnswerBody b, HttpServletRequest req) {
        commands.answer(id, version(b.rowVersion()), b.body(), Boolean.TRUE.equals(b.askBack()), b.correctedMessageId(), p.adminUserId());
        return done(p, req, id, Boolean.TRUE.equals(b.askBack()) ? "문의 되묻기" : "문의 답변", Map.of());
    }

    @PostMapping("/{id}/memos")
    @AdminPermission(menu = "CLM_INQUIRY", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> memo(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody MemoBody b, HttpServletRequest req) {
        commands.memo(id, b.body(), p.adminUserId());
        return done(p, req, id, "문의 내부 메모", Map.of());
    }

    @PostMapping("/{id}/close")
    @AdminPermission(menu = "CLM_INQUIRY", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> close(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b, HttpServletRequest req) {
        commands.close(id, version(b.rowVersion()), b.reason());
        return done(p, req, id, "문의 종료", Map.of("사유", b.reason()));
    }

    @PostMapping("/{id}/auto-close-hold")
    @AdminPermission(menu = "CLM_INQUIRY", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> hold(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b, HttpServletRequest req) {
        commands.hold(id, version(b.rowVersion()), b.reason());
        return done(p, req, id, blank(b.reason()) == null ? "문의 자동 종료 보류 풀기" : "문의 자동 종료 보류", Map.of());
    }

    @PostMapping("/{id}/messages/{messageId}/hide")
    @AdminPermission(menu = "CLM_INQUIRY", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> hide(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @PathVariable long messageId, @RequestBody ReasonBody b, HttpServletRequest req) {
        commands.hideMessage(id, version(b.rowVersion()), messageId, b.reason(), p.adminUserId());
        return done(p, req, id, "문의 글 숨김", Map.of("메시지", messageId));
    }

    /** 이 문의에만 남는 표시. 회원의 이용을 막지 않는다 (CL-224 A). 작업 로그는 서비스가 함께 커밋한다 */
    @PostMapping("/{id}/abuse")
    @AdminPermission(menu = "CLM_INQUIRY", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> markAbuse(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody AbuseBody b, HttpServletRequest req) {
        evaluations.mark(id, version(b.rowVersion()), b.messageId(), b.reason(), b.detail(), p.adminUserId());
        return detail(p, id, req);
    }

    @PostMapping("/{id}/abuse/remove")
    @AdminPermission(menu = "CLM_INQUIRY", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> unmarkAbuse(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReasonBody b, HttpServletRequest req) {
        evaluations.unmark(id, version(b.rowVersion()), b.reason(), p.adminUserId());
        return detail(p, id, req);
    }

    /** 신분증처럼 받지 않는 서류를 지운다. 되돌릴 수 없다 */
    @DeleteMapping("/{id}/attachments/{attachmentId}")
    @AdminPermission(menu = "CLM_INQUIRY", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> deleteFile(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @PathVariable long attachmentId, @RequestParam(required = false) Integer rowVersion,
                                          HttpServletRequest req) {
        commands.deleteFile(id, version(rowVersion), attachmentId);
        return done(p, req, id, "문의 첨부 파일 삭제", Map.of("첨부", attachmentId));
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, MENU, TABLE, id, work, more);
        return detail(p, id, req);
    }

    private static int version(Integer v) {
        if (v == null) throw new BusinessException(ErrorCode.INQUIRY_INPUT_INVALID, "화면을 다시 불러온 뒤 처리해 주세요.");
        return v;
    }

    static String blank(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }
}
