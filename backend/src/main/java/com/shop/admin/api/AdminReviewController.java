package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.query.PiiAccessLogger.Subject;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.admin.web.PiiQuery;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.review.service.ReviewAdminQueryService;
import com.shop.review.service.ReviewAdminQueryService.*;
import com.shop.review.service.ReviewAdminService;
import com.shop.review.service.ReviewHelpfulService;
import com.shop.review.service.ReviewReplyService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 관리자 상품평 (AD-56 A, IM-1400 A, IM-1401 A). 조회·변경·승인 3단계이고, 담당 브랜드의 상품평만 보고 처리한다 (AD-44 B).
 * 목록은 회원 정보가 없어 열람 사유 없이, 상세와 가린 사진은 사유를 받고 접속 기록을 남긴 뒤에만 준다. 처리는 끝난 뒤 작업 로그 1행.
 */
@RestController
@RequestMapping("/api/admin/reviews")
public class AdminReviewController {

    static final String MENU = "PRM_REVIEW", TABLE = "PRM_REVIEW";
    private static final Set<String> NOTIFY_METHODS = Set.of("PHONE", "EMAIL");

    public record HideBody(String reason, String detail, Integer rowVersion) {}
    public record VersionBody(String comment, Integer rowVersion) {}
    public record AcceptBody(String target, Long mediaId, List<Long> seenReportIds, String reason, String detail, Integer rowVersion) {}
    public record DismissBody(String target, Long mediaId, List<Long> seenReportIds, List<Long> falseReportIds, String comment, Integer rowVersion) {}
    public record ObjectionBody(String resultReason, Long moderationId, Integer moderationRowVersion, List<Long> seenReportIds, Integer rowVersion) {}
    public record RightsBody(Long mediaId, LocalDateTime receivedAt, String detail, Integer rowVersion) {}
    /** result: REMOVE(지우기) 또는 RESTORE(다시 보이기) */
    public record RightsJudgeBody(Long moderationId, String result, String resultReason, Integer rowVersion) {}
    /** memberNo가 없으면 이 상품평에서 거른 것 모두 */
    public record RestoreBody(String memberNo, String reason) {}
    /** 처음 쓸 때는 content만, 고치거나 내릴 때는 reason. 답글 신고가 있으면 화면에서 본 신고의 번호 */
    public record ReplyBody(String content, String reason, List<Long> seenReportIds, Integer rowVersion) {}
    public record ReplyDismissBody(List<Long> seenReportIds, List<Long> falseReportIds, String comment, Integer rowVersion) {}
    public record NotifiedBody(Long moderationId, String method) {}

    private final ReviewAdminQueryService queries;
    private final ReviewAdminService commands;
    private final ReviewHelpfulService helpful;
    private final ReviewReplyService replies;
    private final AdminAuthorization auth;
    private final PiiAccessLogger access;
    private final AdminWorkLog workLog;

    public AdminReviewController(ReviewAdminQueryService queries, ReviewAdminService commands, ReviewHelpfulService helpful, ReviewReplyService replies, AdminAuthorization auth, PiiAccessLogger access, AdminWorkLog workLog) {
        this.queries = queries;
        this.commands = commands;
        this.helpful = helpful;
        this.replies = replies;
        this.auth = auth;
        this.access = access;
        this.workLog = workLog;
    }

    @GetMapping
    @AdminPermission(menu = "PRM_REVIEW", action = "READ")
    public Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String status, @RequestParam(required = false) String hiddenReason,
                     @RequestParam(required = false) Integer rating, @RequestParam(required = false) String styleNo,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                     @RequestParam(defaultValue = "false") boolean reported, @RequestParam(required = false) String reportTarget,
                     @RequestParam(defaultValue = "false") boolean objectionPending, @RequestParam(defaultValue = "false") boolean rightsOpen,
                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate tempMeasureEndBefore,
                     @RequestParam(required = false) String sort, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return queries.list(new Search(blank(status), blank(hiddenReason), rating, blank(styleNo), from, to, reported, blank(reportTarget), objectionPending, rightsOpen,
                tempMeasureEndBefore, blank(sort), page, size), auth.brandScopes(p.adminUserId()));
    }

    @GetMapping("/counts")
    @AdminPermission(menu = "PRM_REVIEW", action = "READ")
    public Map<String, Object> counts(@AuthenticationPrincipal AdminPrincipal p) {
        return queries.counts(auth.brandScopes(p.adminUserId()));
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = "PRM_REVIEW", action = "READ")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, HttpServletRequest req) {
        scope(p, id);
        Detail d = queries.detail(id, p.adminUserId(), auth.permissions(p.adminUserId()));
        access.success(req, p.adminUserId(), p.adminSessionId(), "VIEW", MENU, subject(d.writerMemberId()), "review=" + id, null);
        return d.body();
    }

    /** 사진 한 장. 가렸거나 고객이 뺀 사진도 이 주소로만 본다. 접속 기록을 남기지 못하면 주지 않는다 (PM-434 A). 내려받기는 없다 */
    @GetMapping("/{id}/media/{mediaId}")
    @AdminPermission(menu = "PRM_REVIEW", action = "READ")
    @PiiQuery(type = "VIEW")
    public ResponseEntity<byte[]> photo(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @PathVariable long mediaId, HttpServletRequest req) {
        scope(p, id);
        PhotoAccess a = queries.photo(id, mediaId);
        if (!a.open()) {
            List<String> mine = auth.permissions(p.adminUserId());
            if (!mine.contains("PRM_REVIEW:APPROVE") && !(a.pendingReport() && mine.contains("PRM_REVIEW:WRITE"))) {
                access.denied(req, p.adminUserId(), p.adminSessionId(), "VIEW", MENU);
                throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "가린 사진을 볼 권한이 없습니다.");
            }
        }
        byte[] image = queries.read(a.media());
        access.success(req, p.adminUserId(), p.adminSessionId(), "VIEW", MENU, subject(a.writerMemberId()), "review=" + id + ", media=" + mediaId, null);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff")
                .header("Content-Disposition", "inline").body(image);
    }

    // ---- 처리. 모두 상세와 같은 모양을 돌려주므로 열람 사유 머리글도 함께 받는다

    @PostMapping("/{id}/hide")
    @AdminPermission(menu = "PRM_REVIEW", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> hide(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody HideBody b, HttpServletRequest req) {
        scope(p, id);
        commands.hide(id, version(b.rowVersion()), b.reason(), b.detail(), p.adminUserId());
        return done(p, req, id, "상품평 숨김", Map.of("사유", b.reason()));
    }

    @PostMapping("/{id}/republish")
    @AdminPermission(menu = "PRM_REVIEW", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> republish(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody VersionBody b, HttpServletRequest req) {
        scope(p, id);
        commands.republish(id, version(b.rowVersion()));
        return done(p, req, id, "상품평 다시 보이기", Map.of());
    }

    @PostMapping("/{id}/delete")
    @AdminPermission(menu = "PRM_REVIEW", action = "APPROVE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> delete(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody HideBody b, HttpServletRequest req) {
        scope(p, id);
        commands.delete(id, version(b.rowVersion()), b.reason(), b.detail(), p.adminUserId());
        return done(p, req, id, "상품평 삭제", Map.of("사유", b.reason()));
    }

    @PostMapping("/{id}/reports/accept")
    @AdminPermission(menu = "PRM_REVIEW", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> accept(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody AcceptBody b, HttpServletRequest req) {
        scope(p, id);
        commands.acceptReports(id, version(b.rowVersion()), b.target(), b.mediaId(), b.seenReportIds(), b.reason(), b.detail(), p.adminUserId());
        return done(p, req, id, "신고 인정", Map.of("신고", b.seenReportIds(), "사유", b.reason()));
    }

    @PostMapping("/{id}/reports/dismiss")
    @AdminPermission(menu = "PRM_REVIEW", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> dismiss(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody DismissBody b, HttpServletRequest req) {
        scope(p, id);
        commands.dismissReports(id, version(b.rowVersion()), b.target(), b.mediaId(), b.seenReportIds(), b.falseReportIds(), b.comment(), p.adminUserId());
        return done(p, req, id, "신고 기각", Map.of("신고", b.seenReportIds(), "허위", b.falseReportIds() == null ? List.of() : b.falseReportIds()));
    }

    @PostMapping("/{id}/objection/{result}")
    @AdminPermission(menu = "PRM_REVIEW", action = "APPROVE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> objection(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @PathVariable String result, @RequestBody ObjectionBody b,
                                         HttpServletRequest req) {
        boolean accept = "accept".equals(result);
        if (!accept && !"reject".equals(result) || b.moderationId() == null) throw invalid("판단할 이의를 골라 주세요.");
        scope(p, id);
        commands.judgeObjection(id, version(b.rowVersion()), b.moderationId(), version(b.moderationRowVersion()), accept, b.resultReason(), b.seenReportIds(), p.adminUserId());
        return done(p, req, id, accept ? "이의 인정" : "이의 기각", Map.of("노출제한", b.moderationId()));
    }

    @PostMapping("/{id}/media/{mediaId}/hide")
    @AdminPermission(menu = "PRM_REVIEW", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> hidePhoto(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @PathVariable long mediaId, @RequestBody HideBody b, HttpServletRequest req) {
        scope(p, id);
        commands.hidePhoto(id, mediaId, version(b.rowVersion()), b.reason(), b.detail(), p.adminUserId());
        return done(p, req, id, "사진 숨김", Map.of("사진", mediaId, "사유", b.reason()));
    }

    @PostMapping("/{id}/media/{mediaId}/show")
    @AdminPermission(menu = "PRM_REVIEW", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> showPhoto(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @PathVariable long mediaId, @RequestBody VersionBody b, HttpServletRequest req) {
        scope(p, id);
        commands.showPhoto(id, mediaId, version(b.rowVersion()));
        return done(p, req, id, "사진 다시 보이기", Map.of("사진", mediaId));
    }

    /** 전화나 이메일로 받은 권리침해 요청을 적고 가린다. 이름과 연락처 칸은 없다 (PM-416 A) */
    @PostMapping("/{id}/rights")
    @AdminPermission(menu = "PRM_REVIEW", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> rights(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody RightsBody b, HttpServletRequest req) {
        scope(p, id);
        commands.startRights(id, b.mediaId(), version(b.rowVersion()), b.receivedAt(), b.detail(), p.adminUserId());
        return done(p, req, id, "권리침해로 가림", b.mediaId() == null ? Map.of() : Map.of("사진", b.mediaId()));
    }

    @PostMapping("/{id}/rights/judge")
    @AdminPermission(menu = "PRM_REVIEW", action = "APPROVE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> judgeRights(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody RightsJudgeBody b, HttpServletRequest req) {
        if (b.moderationId() == null || !"REMOVE".equals(b.result()) && !"RESTORE".equals(b.result())) throw invalid("심사 결과를 골라 주세요.");
        scope(p, id);
        commands.judgeRights(id, version(b.rowVersion()), b.moderationId(), "REMOVE".equals(b.result()), b.resultReason(), p.adminUserId());
        return done(p, req, id, "권리침해 심사", Map.of("노출제한", b.moderationId(), "결과", b.result()));
    }

    @PostMapping("/{id}/rights/applicant-notified")
    @AdminPermission(menu = "PRM_REVIEW", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> applicantNotified(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody NotifiedBody b, HttpServletRequest req) {
        if (b.moderationId() == null || b.method() == null || !NOTIFY_METHODS.contains(b.method())) throw invalid("알린 방법을 골라 주세요.");
        scope(p, id);
        commands.applicantNotified(id, b.moderationId());
        return done(p, req, id, "권리침해 신청인에게 알림", Map.of("노출제한", b.moderationId(), "방법", b.method()));
    }

    /** 잘못 거른 도움돼요를 되돌린다 (PM-435 A) */
    @PostMapping("/{id}/helpful/restore")
    @AdminPermission(menu = "PRM_REVIEW", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> restoreHelpful(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody RestoreBody b, HttpServletRequest req) {
        if (blank(b.reason()) == null || b.reason().length() > 167) throw invalid("되돌리는 까닭을 167자까지 적어 주세요.");
        scope(p, id);
        int n = helpful.restore(id, blank(b.memberNo()), p.adminUserId());
        return done(p, req, id, "도움돼요 되돌림", Map.of("수", n, "모두", blank(b.memberNo()) == null, "까닭", b.reason()));
    }

    // ---- 판매자 답글 (PM-431 A)

    @Transactional
    @PutMapping("/{id}/reply")
    @AdminPermission(menu = "PRM_REVIEW", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> reply(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReplyBody b, HttpServletRequest req) {
        scope(p, id);
        replies.write(id, version(b.rowVersion()), b.content(), b.reason(), b.seenReportIds(), p.adminUserId());
        return done(p, req, id, "판매자 답글 저장", Map.of());
    }

    @Transactional
    @PostMapping("/{id}/reply/remove")
    @AdminPermission(menu = "PRM_REVIEW", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> removeReply(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReplyBody b, HttpServletRequest req) {
        scope(p, id);
        replies.remove(id, version(b.rowVersion()), b.reason(), b.seenReportIds(), p.adminUserId());
        return done(p, req, id, "판매자 답글 내림", Map.of());
    }

    @PostMapping("/{id}/reply/reports/dismiss")
    @AdminPermission(menu = "PRM_REVIEW", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> dismissReplyReports(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody ReplyDismissBody b, HttpServletRequest req) {
        scope(p, id);
        replies.dismiss(id, version(b.rowVersion()), b.seenReportIds(), b.falseReportIds(), b.comment(), p.adminUserId());
        return done(p, req, id, "답글 신고 기각", Map.of("신고", b.seenReportIds()));
    }

    // ----------------------------------------------------------------

    private void scope(AdminPrincipal p, long reviewId) {
        Long brand = queries.brandId(reviewId);
        if (brand != null) auth.requireBrands(p.adminUserId(), List.of(brand));
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, MENU, TABLE, id, work, more);
        return detail(p, id, req);
    }

    private static Subject subject(Long memberId) {
        return memberId == null ? Subject.NONE : Subject.member(memberId);
    }

    private static int version(Integer v) {
        if (v == null) throw invalid("화면을 다시 불러온 뒤 처리해 주세요.");
        return v;
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.strip();
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.REVIEW_INPUT_INVALID, message);
    }
}
