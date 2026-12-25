package com.shop.review.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.review.ReviewPolicy;
import com.shop.review.domain.DetailRatings;
import com.shop.review.domain.ReviewRows;
import com.shop.review.domain.ReviewRows.*;
import com.shop.review.mapper.ReviewAdminMapper;
import com.shop.review.mapper.ReviewAdminMapper.Filter;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static com.shop.review.service.ReviewStateService.*;

/** 관리자 상품평 목록·상세 (IM-1400 A, IM-1401 A). 목록에는 회원번호와 이름을 넣지 않는다. 모양은 18번_상품평/04_관리자_응답예시.md */
@Service
@Transactional(readOnly = true)
public class ReviewAdminQueryService {

    static final int SIZE = 50, SIZE_MAX = 100, DAYS = 30;
    private static final Set<String> SORTS = Set.of("NEW", "OLDEST_REPORT", "OLDEST_OBJECTION", "TEMP_MEASURE_END");
    private static final Set<String> STATUSES = Set.of(ReviewRows.PUBLISHED, ReviewRows.HIDDEN, ReviewRows.DELETED_BY_WRITER, ReviewRows.DELETED_BY_ADMIN);

    public record Search(String status, String hiddenReason, Integer rating, String styleNo, LocalDate from, LocalDate to, boolean reported, String reportTarget,
                         boolean objectionPending, boolean rightsOpen, LocalDate tempMeasureEndBefore, String sort, Integer page, Integer size) {}
    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items) {}
    /** 상세와 함께 접속 기록에 쓸 작성자 (탈퇴했으면 null) */
    public record Detail(Long writerMemberId, Map<String, Object> body) {}
    /** 사진을 보려 할 때 필요한 권한 */
    public record PhotoAccess(Media media, Long writerMemberId, boolean open, boolean pendingReport) {}

    private final ReviewAdminMapper admin;
    private final ReviewMapper mapper;
    private final com.shop.review.mapper.ReviewJobMapper jobs;
    private final ReviewStateService states;
    private final ReviewAdminService commands;
    private final ReviewReplyService replies;
    private final ReviewPolicy policy;
    private final DetailRatings details;
    private final ReviewPhotoStore photos;
    private final Clock clock;

    public ReviewAdminQueryService(ReviewAdminMapper admin, ReviewMapper mapper, com.shop.review.mapper.ReviewJobMapper jobs, ReviewStateService states, ReviewAdminService commands, ReviewPolicy policy,
                                   DetailRatings details, ReviewPhotoStore photos, Clock clock, ReviewReplyService replies) {
        this.replies = replies;
        this.admin = admin;
        this.mapper = mapper;
        this.jobs = jobs;
        this.states = states;
        this.commands = commands;
        this.policy = policy;
        this.details = details;
        this.photos = photos;
        this.clock = clock;
    }

    /** @param brandIds 담당 브랜드. 전체 담당이면 -1이 들어 있다 */
    public Page list(Search q, List<Long> brandIds) {
        int page = q.page == null ? 1 : q.page, size = q.size == null ? SIZE : q.size;
        String sort = q.sort == null ? "NEW" : q.sort;
        if (page < 1 || size < 1 || size > SIZE_MAX || !SORTS.contains(sort) || q.status != null && !STATUSES.contains(q.status)) throw bad("조건이 올바르지 않습니다.");
        List<Long> brands = brandIds.contains(-1L) ? null : brandIds;
        if (brands != null && brands.isEmpty()) return new Page(page, size, 0, List.of());
        // 처리할 것을 찾거나 품번을 알 때는 오래된 상품평도 나와야 하므로 쓴 날로 자르지 않는다
        boolean anyDate = q.from == null && q.to == null && (q.reported || q.objectionPending || q.rightsOpen || q.tempMeasureEndBefore != null || q.styleNo != null);
        LocalDate to = q.to == null ? LocalDate.now(clock) : q.to, from = q.from == null ? to.minusDays(DAYS) : q.from;
        if (from.isAfter(to)) throw bad("시작한 날이 끝난 날보다 뒤입니다.");
        Filter f = new Filter(q.status, q.hiddenReason, q.rating, q.styleNo, anyDate ? null : from.atStartOfDay(), anyDate ? null : to.plusDays(1).atStartOfDay(),
                q.reported, q.reportTarget, q.objectionPending, q.rightsOpen, q.tempMeasureEndBefore == null ? null : q.tempMeasureEndBefore.plusDays(1).atStartOfDay(),
                brands, sort, (page - 1) * size, size);
        LocalDateTime now = LocalDateTime.now(clock);
        return new Page(page, size, admin.count(f), admin.findPage(f).stream().map(r -> row(r, now)).toList());
    }

    private static Map<String, Object> row(Map<String, Object> r, LocalDateTime now) {
        Map<String, Object> out = pick(r, "reviewId", "rowVersion", "styleId", "styleNo", "productName", "colorName", "sizeName", "rating", "bodyPreview", "photoCount",
                "status", "hiddenReason", "hiddenAt", "countedMembers");
        out.put("priorityReview", yes(r.get("priorityReview")));
        out.put("openReports", map("body", r.get("reportsBody"), "media", r.get("reportsMedia"), "sellerReply", r.get("reportsReply"), "oldestAt", r.get("oldestReportAt")));
        out.put("objection", r.get("objectionAt") == null ? null : map("at", r.get("objectionAt"), "hiddenByAdminName", r.get("hiddenByAdminName")));
        out.put("tempMeasureEndAt", r.get("tempMeasureEndAt"));
        out.put("tempMeasureOverdue", r.get("tempMeasureEndAt") instanceof LocalDateTime t && !t.isAfter(now));
        out.put("createdAt", r.get("createdAt"));
        out.put("editedAt", r.get("editedAt"));
        return out;
    }

    /** 첫 화면과 탭의 건수. 상품평 수로 센다 */
    public Map<String, Object> counts(List<Long> brandIds) {
        List<Long> brands = brandIds.contains(-1L) ? null : brandIds;
        LocalDate soon = LocalDate.now(clock).plusDays(policy.tempMeasureFirstAlertDays());
        return map("reportPending", count(brands, true, false, false, null), "objectionPending", count(brands, false, true, false, null),
                "rightsOpen", count(brands, false, false, true, null), "tempMeasureEndingSoon", count(brands, false, false, true, soon.plusDays(1).atStartOfDay()),
                "tempMeasureOverdue", count(brands, false, false, true, LocalDateTime.now(clock)));
    }

    private long count(List<Long> brands, boolean reported, boolean objection, boolean rights, LocalDateTime endBefore) {
        if (brands != null && brands.isEmpty()) return 0;
        return admin.count(new Filter(null, null, null, null, null, null, reported, null, objection, rights, endBefore, brands, "NEW", 0, 1));
    }

    public Long brandId(long reviewId) {
        return admin.findBrandId(reviewId);
    }

    /** @param permissions "메뉴:동작" 목록. 단추를 켤지 정한다. 저장할 때는 다시 검사한다 */
    public Detail detail(long reviewId, long adminUserId, Collection<String> permissions) {
        Review r = mapper.find(reviewId);
        Map<String, Object> d = r == null ? null : admin.findDetail(reviewId);
        if (d == null) throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "상품평이 없습니다.");
        LocalDateTime now = LocalDateTime.now(clock);
        Purchase p = mapper.findPurchaseById(r.orderItemId);
        List<Moderation> mods = mapper.findModerations(reviewId);
        List<Media> media = mapper.findAllMedia(reviewId);
        List<Map<String, Object>> reports = admin.findReports(reviewId, policy.falseReportsSince(now), policy.falseReportLimit());
        boolean alive = ReviewRows.PUBLISHED.equals(r.reviewStatusCd) || ReviewRows.HIDDEN.equals(r.reviewStatusCd);
        Moderation current = r.currentReviewModerationId == null ? null : mods.stream().filter(m -> m.reviewModerationId.equals(r.currentReviewModerationId)).findFirst().orElse(null);
        List<String> holds = alive ? states.remainingHolds(r, p, now) : List.of();

        Map<String, Object> out = map("reviewId", reviewId, "rowVersion", r.rowVer, "status", r.reviewStatusCd, "statusChangedAt", r.statusChangedAt);
        out.put("product", pick(d, "styleId", "styleNo", "productName", "colorName", "sizeName"));
        out.put("order", map("orderNo", d.get("orderNo"), "orderItemNo", d.get("orderItemNo"), "deliveredAt", p.deliveredAt, "remainingQty", p.remainingQty, "receivedQty", p.receivedQty));
        out.put("writer", map("memberNo", d.get("memberNo"), "displayName", d.get("displayName"), "withdrawn", r.memberId == null));
        out.put("rating", r.ratingVal);
        out.put("sizeFeedback", r.sizeFeedbackCd);
        out.put("detailRatings", details.read(r.detailRatingJson));
        out.put("body", r.reviewBodyCn);
        out.put("compensationText", r.compensationDisclosureDesc);
        out.put("gradeName", d.get("gradeName"));
        out.put("helpfulCount", d.get("helpfulCount"));
        List<Map<String, Object>> excluded = jobs.findExcludedHelpful(reviewId);
        excluded.forEach(x -> x.put("restorable", yes(x.get("restorable"))));
        out.put("helpful", map("count", d.get("helpfulCount"), "excludedCount", excluded.stream().filter(x -> yes(x.get("restorable"))).count(), "filterEnabled", policy.helpfulGuard(), "excluded", excluded));
        out.put("createdAt", d.get("createdAt"));
        out.put("editedAt", r.lastEditedAt);
        out.put("editCount", r.editCnt);
        out.put("countedMembers", r.openReportCnt);
        out.put("priorityReview", reports.stream().filter(x -> pending(x) && "BODY".equals(x.get("target"))).map(x -> x.get("reportedEditCount")).distinct().count() > 1);
        out.put("photos", media.stream().map(m -> photo(r, m, mods, reports, now)).toList());
        out.put("moderations", mods.stream().sorted(Comparator.comparing((Moderation m) -> -m.moderationSn)).map(this::moderation).toList());
        out.put("rightsRequests", mods.stream().filter(m -> m.rightsRequestReceivedAt != null).map(m -> rights(m, now)).toList());
        Set<String> counted = new HashSet<>();
        List<Map<String, Object>> oldestFirst = new ArrayList<>(reports);
        Collections.reverse(oldestFirst);
        oldestFirst.forEach(x -> x.put("notCountedReason", notCounted(x, r, counted, now)));
        out.put("reports", reports.stream().map(x -> report(x, r)).toList());
        out.put("sellerReply", r.sellerReplyCn == null ? null : map("text", r.sellerReplyCn, "writerName", name(r.sellerRepliedByAdminUserId), "repliedAt", r.sellerRepliedAt, "editedAt", r.sellerReplyUpdatedAt,
                "hiddenAt", replyHiddenAt(reviewId)));
        out.put("replyHistory", admin.findReplyHistory(reviewId));
        out.put("history", admin.findHistory(reviewId).stream().map(this::history).toList());
        out.put("preservedViews", r.memberId == null ? List.of() : preservedViews(r, media));
        out.put("remainingHoldReasons", holds);
        out.put("actions", actions(r, current, holds, mods, reports, media, adminUserId, permissions, alive));
        return new Detail(r.memberId, out);
    }

    private LocalDateTime replyHiddenAt(long reviewId) {
        Long open = mapper.findActiveReplyModeration(reviewId);
        return open == null ? null : mapper.findModeration(open).hiddenAt;
    }

    private Map<String, Object> photo(Review r, Media m, List<Moderation> mods, List<Map<String, Object>> reports, LocalDateTime now) {
        boolean removed = "REMOVED_BY_WRITER".equals(m.mediaDisplayStatusCd), hidden = "HIDDEN".equals(m.mediaDisplayStatusCd);
        Moderation open = mods.stream().filter(x -> m.reviewMediaId.equals(x.reviewMediaId) && "ACTIVE".equals(x.moderationStatusCd)).findFirst().orElse(null);
        Map<String, Object> out = map("mediaId", m.reviewMediaId, "width", m.widthPixelVal, "height", m.heightPixelVal, "status", m.mediaDisplayStatusCd, "inspection", m.scanStatusCd,
                "hiddenReason", m.hiddenReasonCd, "hiddenAt", m.hiddenAt, "hiddenByAdminName", name(m.hiddenByAdminUserId),
                "openReportMembers", reports.stream().filter(x -> pending(x) && m.reviewMediaId.equals(x.get("mediaId"))).map(x -> x.get("reporterMemberId")).distinct().count());
        String blocked = !hidden ? null : open == null ? "지우기로 확정한 사진입니다." : openObjection(open) ? "처리하지 않은 이의가 있습니다."
                : RIGHTS.equals(open.hiddenReasonCd) ? "권리침해 심사로 처리합니다."
                : states.reporters(r, m.reviewMediaId, now) >= policy.reportHideMembers() ? "신고를 먼저 처리해 주세요." : null;
        out.put("showBlockedReason", blocked);
        out.put("fileDeleteDueAt", m.fileDeleteDueAt);
        out.put("preserved", !removed ? null : map("purpose", m.hiddenReasonCd != null && RIGHTS.equals(m.hiddenReasonCd) ? "RIGHTS_REQUEST" : "REPORT_OR_OBJECTION", "until", m.fileDeleteDueAt));
        return out;
    }

    private Map<String, Object> moderation(Moderation m) {
        Map<String, Object> out = map("moderationId", m.reviewModerationId, "rowVersion", m.rowVer, "sequence", m.moderationSn, "mediaId", m.reviewMediaId,
                "trigger", m.moderationTriggerCd, "reason", m.hiddenReasonCd, "detail", m.hiddenReasonCn, "hiddenAt", m.hiddenAt, "hiddenByAdminName", name(m.hiddenByAdminUserId),
                "reportMembersWhenHidden", m.reportCnt, "tempMeasureEndAt", m.tempMeasureEndAt);
        out.put("objection", m.objectionAt == null ? null : map("at", m.objectionAt, "content", m.objectionCn, "result", m.objectionResultCd, "resultReason", m.objectionResultCn,
                "processedAt", m.objectionProcessedAt, "processedByAdminName", name(m.objectionProcessedByAdminUserId)));
        out.put("state", m.moderationStatusCd);
        out.put("closedAt", m.closedAt);
        return out;
    }

    /** 신청인의 이름과 연락처는 어디에도 없다 (PM-416 A) */
    private Map<String, Object> rights(Moderation m, LocalDateTime now) {
        boolean open = "ACTIVE".equals(m.moderationStatusCd);
        return map("moderationId", m.reviewModerationId, "rowVersion", m.rowVer, "mediaId", m.reviewMediaId, "receivedAt", m.rightsRequestReceivedAt,
                "ownerName", name(m.hiddenByAdminUserId), "reason", m.hiddenReasonCn, "dueAt", m.tempMeasureEndAt, "overdue", open && !m.tempMeasureEndAt.isAfter(now),
                "escalatedAt", open ? m.tempMeasureEndAt.minusDays(policy.tempMeasureEscalationDays()) : null, "state", m.moderationStatusCd, "closedAt", m.closedAt,
                "applicantNotifiedAt", m.rightsApplicantNotifiedAt, "writerNotifiedAt", m.writerNotifiedAt);
    }

    /** 자동 숨김에 세지 않은 까닭. 센 것은 null. 매퍼의 countReporters, countReplyReporters와 같은 규칙이다 */
    private String notCounted(Map<String, Object> x, Review r, Set<String> counted, LocalDateTime now) {
        if (!pending(x)) return "PROCESSED";
        if (old(x, r)) return "OLD_VERSION";
        if (reply(x) && time(x.get("joinedAt")).isAfter(now.minusDays(policy.replyReportMinJoinDays()))) return "NEW_MEMBER";
        if (yes(x.get("restricted"))) return "FALSE_REPORTER";
        return counted.add(x.get("target") + "/" + x.get("mediaId") + "/" + x.get("reporterMemberId")) ? null : "DUPLICATE";
    }

    /** 신고한 뒤에 글이나 답글이 바뀌었는가. 사진은 바뀌지 않는다 */
    private static boolean old(Map<String, Object> x, Review r) {
        if (reply(x)) return r.sellerReplyCn == null || !time(x.get("reportedReplyWrittenAt")).equals(ReviewStateService.replyWrittenAt(r));
        return "BODY".equals(x.get("target")) && ((Number) x.get("reportedEditCount")).intValue() != r.editCnt;
    }

    private static LocalDateTime time(Object v) {
        return v instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (LocalDateTime) v;
    }

    private static Map<String, Object> report(Map<String, Object> x, Review r) {
        Map<String, Object> out = pick(x, "reportId", "target", "mediaId", "reason", "detail", "reporterMemberNo", "reportedAt", "result", "comment", "processedAt", "processedByAdminName", "moderationId", "notCountedReason");
        out.put("counted", x.get("notCountedReason") == null);
        out.put("beforeLastEdit", reply(x) ? old(x, r) : ((Number) x.get("reportedEditCount")).intValue() != r.editCnt);
        out.put("falseReport", "Y".equals(x.get("falseReport")));
        return out;
    }

    private Map<String, Object> history(Map<String, Object> h) {
        boolean byAdmin = "ADMIN".equals(h.get("actorType"));
        String who = String.valueOf(h.get("actor"));
        return map("at", h.get("at"), "from", h.get("beforeStatus"), "to", h.get("afterStatus"), "actorType", h.get("actorType"),
                "adminName", byAdmin && who.matches("\\d{1,18}") ? name(Long.valueOf(who)) : null, "reason", h.get("reason"));
    }

    static String photoCondition(long reviewId, long mediaId) {
        return "review=" + reviewId + ", media=" + mediaId;
    }

    private List<Map<String, Object>> preservedViews(Review r, List<Media> media) {
        List<String> conditions = media.stream().map(m -> photoCondition(r.reviewId, m.reviewMediaId)).toList();
        if (conditions.isEmpty()) return List.of();
        return admin.findPreservedViews(r.memberId, conditions, r.statusChangedAt.minusYears(1)).stream()
                .map(v -> map("at", v.get("at"), "adminName", v.get("adminName"), "reason", v.get("reason"), "mediaId", Long.valueOf(String.valueOf(v.get("cond")).replaceAll(".*media=", "")))).toList();
    }

    // ---- 할 수 있는 일

    private List<Map<String, Object>> actions(Review r, Moderation current, List<String> holds, List<Moderation> mods, List<Map<String, Object>> reports, List<Media> media,
                                              long adminUserId, Collection<String> permissions, boolean alive) {
        boolean write = permissions.contains("PRM_REVIEW:WRITE"), approve = permissions.contains("PRM_REVIEW:APPROVE"), hidden = ReviewRows.HIDDEN.equals(r.reviewStatusCd);
        String busy = !alive ? "STATE" : openObjection(current) ? "OBJECTION_PENDING" : null;
        String rights = current != null && RIGHTS.equals(current.hiddenReasonCd) ? "RIGHTS_OPEN" : null;
        List<Moderation> objections = mods.stream().filter(m -> "ACTIVE".equals(m.moderationStatusCd) && openObjection(m)).toList();
        boolean allSame = !objections.isEmpty() && objections.stream().allMatch(m -> commands.sameAdmin(m, adminUserId));
        boolean rightsOpen = mods.stream().anyMatch(m -> "ACTIVE".equals(m.moderationStatusCd) && RIGHTS.equals(m.hiddenReasonCd));
        boolean hasReply = r.sellerReplyCn != null, replyReported = reports.stream().anyMatch(x -> pending(x) && reply(x));
        String replyBlocked = (replyReported || replyHiddenAt(r.reviewId) != null) && replies.wrote(r, adminUserId) ? "REPLY_SAME_ADMIN" : null;
        return List.of(
                action("HIDE", first(write ? null : "NO_PERMISSION", busy, rights)),
                action("REPUBLISH", first(write ? null : "NO_PERMISSION", busy, hidden ? null : "STATE", rights, holds.isEmpty() ? null : "HOLD_REMAINS")),
                action("DELETE", first(approve ? null : "NO_PERMISSION", busy)),
                action("REPORT_PROCESS", first(write ? null : "NO_PERMISSION", reports.stream().anyMatch(x -> pending(x) && !reply(x)) ? null : "NO_OPEN_REPORT")),
                action("OBJECTION_JUDGE", first(approve ? null : "NO_PERMISSION", objections.isEmpty() ? "NO_OBJECTION" : null, allSame ? "SAME_ADMIN" : null)),
                action("PHOTO_HIDE", first(write ? null : "NO_PERMISSION", alive ? null : "STATE", media.stream().anyMatch(m -> "PUBLISHED".equals(m.mediaDisplayStatusCd)) ? null : "STATE")),
                action("RIGHTS_START", first(write ? null : "NO_PERMISSION", alive ? null : "STATE", rights)),
                action("RIGHTS_JUDGE", first(approve ? null : "NO_PERMISSION", rightsOpen ? null : "STATE", objections.stream().anyMatch(m -> RIGHTS.equals(m.hiddenReasonCd)) ? "OBJECTION_PENDING" : null)),
                action("REPLY_WRITE", first(write ? null : "NO_PERMISSION", alive && (hasReply || !hidden) ? null : "STATE", replyBlocked)),
                action("REPLY_REMOVE", first(write ? null : "NO_PERMISSION", alive ? null : "STATE", hasReply ? null : "NO_REPLY", replyBlocked)),
                action("REPLY_REPORT_DISMISS", first(write ? null : "NO_PERMISSION", replyReported || replyHiddenAt(r.reviewId) != null ? null : "NO_OPEN_REPORT", replyBlocked)),
                action("PRESERVED_VIEW", first(approve ? null : "NO_PERMISSION")));
    }

    private static final Map<String, String> MESSAGES = Map.ofEntries(
            Map.entry("NO_PERMISSION", "이 처리를 할 권한이 없습니다."),
            Map.entry("STATE", "지금 상태에서는 할 수 없습니다."),
            Map.entry("OBJECTION_PENDING", "처리하지 않은 이의가 있습니다. 먼저 이의를 판단하세요."),
            Map.entry("NO_OBJECTION", "판단할 이의가 없습니다."),
            Map.entry("SAME_ADMIN", "직접 숨겼거나 그 신고를 인정한 상품평의 이의는 다른 관리자가 판단합니다."),
            Map.entry("HOLD_REMAINS", "숨길 까닭이 남아 있어 다시 보일 수 없습니다."),
            Map.entry("NO_OPEN_REPORT", "처리할 신고가 없습니다."),
            Map.entry("RIGHTS_OPEN", "권리침해로 가린 것입니다. 권리침해 심사로 처리하세요."),
            Map.entry("NO_REPLY", "답글이 없습니다."),
            Map.entry("REPLY_SAME_ADMIN", "직접 쓰거나 고친 답글의 신고는 다른 관리자가 처리합니다."));

    private static Map<String, Object> action(String name, String reason) {
        return map("action", name, "allowed", reason == null, "reason", reason, "message", reason == null ? null : MESSAGES.get(reason));
    }

    private static String first(String... reasons) {
        for (String r : reasons) if (r != null) return r;
        return null;
    }

    // ---- 사진

    /** 게시 중이면 조회 권한, 가렸거나 고객이 뺀 것이면 승인 권한. 처리 전 신고가 있는 동안에는 신고를 처리하는 사람도 (PM-434 A, PM-436 A) */
    public PhotoAccess photo(long reviewId, long mediaId) {
        Review r = mapper.find(reviewId);
        Media m = r == null ? null : mapper.findAnyMedia(reviewId, mediaId);
        if (m == null) throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "사진이 없습니다.");
        boolean open = ReviewRows.PUBLISHED.equals(r.reviewStatusCd) && "PUBLISHED".equals(m.mediaDisplayStatusCd);
        boolean pending = mapper.findPendingReports(reviewId).stream().anyMatch(x -> Objects.equals(x.reviewMediaId, mediaId) || "BODY".equals(x.reportTargetCd));
        return new PhotoAccess(m, r.memberId, open, pending && !"REMOVED_BY_WRITER".equals(m.mediaDisplayStatusCd));
    }

    public byte[] read(Media m) {
        return photos.read(m);
    }

    // ----------------------------------------------------------------

    private String name(Long adminUserId) {
        return adminUserId == null ? null : admin.findAdminNm(adminUserId);
    }

    private static boolean reply(Map<String, Object> report) {
        return ReviewReplyService.TARGET.equals(report.get("target"));
    }

    private static boolean pending(Map<String, Object> report) {
        return "PENDING".equals(report.get("result"));
    }

    private static boolean yes(Object v) {
        return v instanceof Boolean b ? b : v instanceof Number n && n.intValue() != 0;
    }

    private static Map<String, Object> pick(Map<String, Object> from, String... keys) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String k : keys) out.put(k, from.get(k));
        return out;
    }

    /** 값이 없어도 칸은 null로 꼭 보낸다 */
    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) out.put((String) kv[i], kv[i + 1]);
        return out;
    }

    private static BusinessException bad(String message) {
        return new BusinessException(ErrorCode.INVALID_REQUEST, message);
    }
}
