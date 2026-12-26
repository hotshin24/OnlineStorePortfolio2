package com.shop.review.service;

import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.review.ReviewPolicy;
import com.shop.review.domain.ReviewRows;
import com.shop.review.domain.ReviewRows.*;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.shop.review.service.ReviewStateService.*;

/**
 * 관리자의 상품평 처리 (AD-56 A, PM-422 A, PM-433 A, PM-434 A, PM-436 A, 확정표 5장·8장). 권한 확인과 작업 로그는 컨트롤러가 한다.
 * 잠금은 언제나 주문 → 주문 상품 상세 → 작성자 회원 → 리뷰 순이다. 다시 보일 때 수량을 읽어야 해서 처음부터 같은 차례로 잡는다.
 */
@Service
public class ReviewAdminService {

    static final int TEXT_MAX = 167;

    private final ReviewMapper mapper;
    private final ReviewStateService states;
    private final ReviewRewardService rewards;
    private final ReviewNotices notices;
    private final ReviewPolicy policy;
    private final Clock clock;

    public ReviewAdminService(ReviewMapper mapper, ReviewStateService states, ReviewRewardService rewards, ReviewNotices notices, ReviewPolicy policy, Clock clock) {
        this.mapper = mapper;
        this.states = states;
        this.rewards = rewards;
        this.notices = notices;
        this.policy = policy;
        this.clock = clock;
    }

    private record Locked(Review r, Purchase p, LocalDateTime now) {}

    // ---- 상품평 전체

    /** 다른 사유로 다시 숨길 수도 있다. 처리 전 이의가 있거나 권리침해로 가린 동안에는 안 된다 */
    @Transactional
    public void hide(long reviewId, int rowVersion, String reason, String detail, long adminUserId) {
        Moderation m = byAdmin("ADMIN", reason(reason), detail(reason, detail), adminUserId);
        Locked x = lock(reviewId, rowVersion);
        requireChangeable(x.r);
        states.hide(x.r, m, x.now);
    }

    /** 숨길 까닭이 하나라도 남았으면 아무것도 바꾸지 않고 거절한다 */
    @Transactional
    public void republish(long reviewId, int rowVersion) {
        Locked x = lock(reviewId, rowVersion);
        requireChangeable(x.r);
        List<String> holds = states.remainingHolds(x.r, x.p, x.now);
        if (!holds.isEmpty())
            throw new BusinessException(ErrorCode.REVIEW_HOLD_REMAINS, holds.contains(REPORTED) ? "신고를 먼저 처리해 주세요." : "숨길 까닭이 남아 있어 다시 보일 수 없습니다.",
                    Map.of("holds", holds));
        states.release(x.r, x.p, x.now);
    }

    @Transactional
    public void delete(long reviewId, int rowVersion, String reason, String detail, long adminUserId) {
        String text = detail(reason(reason), detail);
        Locked x = lock(reviewId, rowVersion);
        states.deleteByAdmin(x.r, reason, text, adminUserId, x.now);
        rewards.settle(x.r, x.p, x.now);
    }

    // ---- 신고

    /** 신고를 받아들인다. 글 신고면 상품평을, 사진 신고면 그 사진만 숨긴다. 이의가 있어도 할 수 있다 */
    @Transactional
    public void acceptReports(long reviewId, int rowVersion, String target, Long mediaId, List<Long> seenReportIds, String reason, String detail, long adminUserId) {
        String text = detail(reason(reason), detail);
        Locked x = lock(reviewId, rowVersion);
        List<Report> seen = seen(reviewId, target, mediaId, seenReportIds);
        Long moderationId;
        if (mediaId != null) {
            Media p = mapper.findAnyMedia(reviewId, mediaId);
            if ("PUBLISHED".equals(p.mediaDisplayStatusCd)) states.hidePhoto(x.r, p, byAdmin("ADMIN", reason, text, adminUserId), x.now);
            Moderation open = mapper.findActiveMediaModeration(reviewId, mediaId);
            moderationId = open == null ? null : open.reviewModerationId;
        } else {
            // 반품·배송 취소로 숨겨진 것은 사실이 바뀌면 저절로 풀리므로, 관리자가 인정한 까닭으로 회차를 새로 연다
            boolean fact = ReviewRows.HIDDEN.equals(x.r.reviewStatusCd) && Set.of(RETURNED, UNDELIVERED).contains(current(x.r).hiddenReasonCd);
            if (fact || ReviewRows.PUBLISHED.equals(x.r.reviewStatusCd)) states.hide(x.r, byAdmin("ADMIN", reason, text, adminUserId), x.now);
            else if (!ReviewRows.HIDDEN.equals(x.r.reviewStatusCd)) throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "이미 지운 상품평입니다.");
            moderationId = x.r.currentReviewModerationId;
        }
        for (Report r : seen) process(r, "ACCEPTED", moderationId, text, false, adminUserId, x.now);
        afterReports(x, mediaId);
    }

    /**
     * 신고를 기각한다. 신고가 쌓여 숨겨졌고 처리 전 신고가 더 없으면 다시 보인다(이의가 있으면 이의 심사로 넘긴다).
     * @param falseReportIds 고의적인 허위라고 판단한 것. 단순 기각과 구분하며 이것만 회원의 제한에 센다 (PM-428 A)
     */
    @Transactional
    public void dismissReports(long reviewId, int rowVersion, String target, Long mediaId, List<Long> seenReportIds, List<Long> falseReportIds, String comment,
                               long adminUserId) {
        String text = text(comment, "의견");
        Set<Long> falseIds = falseReportIds == null ? Set.of() : Set.copyOf(falseReportIds);
        if (seenReportIds == null || !seenReportIds.containsAll(falseIds)) throw invalid("허위로 표시한 신고가 처리할 신고에 없습니다.");
        Locked x = lock(reviewId, rowVersion);
        for (Report r : seen(reviewId, target, mediaId, seenReportIds)) process(r, "DISMISSED", null, text, falseIds.contains(r.reviewReportId), adminUserId, x.now);
        afterReports(x, mediaId);

        boolean left = mapper.findPendingReports(reviewId).stream().anyMatch(r -> target.equals(r.reportTargetCd) && Objects.equals(r.reviewMediaId, mediaId));
        if (left) return;
        if (mediaId == null) {
            if (ReviewRows.HIDDEN.equals(x.r.reviewStatusCd) && onlyByReports(current(x.r))) states.release(x.r, x.p, x.now);
        } else {
            Media p = mapper.findOneMedia(reviewId, mediaId);
            Moderation open = mapper.findActiveMediaModeration(reviewId, mediaId);
            if (p != null && open != null && onlyByReports(mapper.findModeration(open.reviewModerationId))) states.releasePhoto(x.r, p, x.now);
        }
    }

    /** 신고 때문에만 숨겨져 있고, 아직 아무도 숨김이 맞다고 판단하지 않은 것 */
    private boolean onlyByReports(Moderation m) {
        return REPORTED.equals(m.hiddenReasonCd) && m.objectionAt == null && !mapper.acceptedReport(m.reviewModerationId, null);
    }

    private void afterReports(Locked x, Long mediaId) {
        if (mediaId == null) states.refreshReportCnt(x.r, x.now);
        else states.finishRemovedPhoto(mapper.findAnyMedia(x.r.reviewId, mediaId), x.now);
    }

    private List<Report> seen(long reviewId, String target, Long mediaId, List<Long> ids) {
        if (!"BODY".equals(target) && !"MEDIA".equals(target) || "MEDIA".equals(target) != (mediaId != null)) throw invalid("글이나 사진을 골라 주세요.");
        if (ids == null || ids.isEmpty()) throw invalid("처리할 신고가 없습니다.");
        List<Report> found = mapper.findPendingReports(reviewId).stream()
                .filter(r -> ids.contains(r.reviewReportId) && target.equals(r.reportTargetCd) && Objects.equals(r.reviewMediaId, mediaId)).toList();
        if (found.size() != Set.copyOf(ids).size()) throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "그사이 처리된 신고가 있습니다. 다시 불러와 주세요.");
        return found;
    }

    private void process(Report r, String result, Long moderationId, String comment, boolean isFalse, long adminUserId, LocalDateTime now) {
        r.reportResultCd = result;
        r.reviewModerationId = moderationId;
        r.processCommentCn = comment;
        r.falseReportYn = isFalse ? "Y" : "N";
        r.processedAt = now;
        r.processedByAdminUserId = adminUserId;
        RowVersions.requireUpdated(mapper.processReport(r), "PRM_REVIEW_REPORT", r.reviewReportId);
    }

    // ---- 이의

    /**
     * 이의를 판단한다. 숨긴 관리자와 그 숨김의 신고를 인정한 관리자는 못 한다 (PM-433 A).
     * 인정하면 다른 까닭이 남지 않았을 때 다시 보인다. 신고로 숨긴 것이면 심사하며 본 신고를 같은 판단으로 기각한다. 그사이 새로 온 신고는 그대로 둔다.
     */
    @Transactional
    public void judgeObjection(long reviewId, int rowVersion, long moderationId, int moderationRowVersion, boolean accept, String resultReason,
                               List<Long> seenReportIds, long adminUserId) {
        String text = accept && (resultReason == null || resultReason.isBlank()) ? null : text(resultReason, "결과의 까닭");
        Locked x = lock(reviewId, rowVersion);
        Moderation m = mapper.findModeration(moderationId);
        if (m == null || m.reviewId != reviewId || !"ACTIVE".equals(m.moderationStatusCd) || !openObjection(m))
            throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "판단할 이의가 없습니다.");
        if (m.rowVer != moderationRowVersion) throw new RowVersionConflictException("PRM_REVIEW_MODERATION", moderationId);
        if (sameAdmin(m, adminUserId))
            throw new BusinessException(ErrorCode.REVIEW_OBJECTION_SAME_ADMIN, "직접 숨겼거나 그 신고를 인정한 상품평의 이의는 다른 관리자가 판단합니다.");
        m.objectionResultCd = accept ? "ACCEPTED" : "REJECTED";
        m.objectionResultCn = text;
        m.objectionProcessedAt = x.now;
        m.objectionProcessedByAdminUserId = adminUserId;
        RowVersions.requireUpdated(mapper.judgeObjection(m), "PRM_REVIEW_MODERATION", moderationId);
        notices.objectionResult(x.r, m);

        if (accept && REPORTED.equals(m.hiddenReasonCd) && seenReportIds != null && !seenReportIds.isEmpty()) {
            for (Report r : mapper.findPendingReports(reviewId))
                if (seenReportIds.contains(r.reviewReportId) && Objects.equals(r.reviewMediaId, m.reviewMediaId) && !"SELLER_REPLY".equals(r.reportTargetCd))
                    process(r, "DISMISSED", null, "이의를 받아들여 함께 기각함", false, adminUserId, x.now);
            if (m.reviewMediaId == null) states.refreshReportCnt(x.r, x.now);
        }
        Media p = m.reviewMediaId == null ? null : mapper.findAnyMedia(reviewId, m.reviewMediaId);
        if (p != null && "REMOVED_BY_WRITER".equals(p.mediaDisplayStatusCd)) states.finishRemovedPhoto(p, x.now);
        else if (!accept) states.refreshFileDue(x.r, x.now);
        else if (p != null) states.releasePhoto(x.r, p, x.now);
        else states.release(x.r, x.p, x.now);
    }

    /** 이 이의를 판단할 수 없는 관리자인가. 화면의 단추와 저장이 같은 식을 쓴다 */
    boolean sameAdmin(Moderation m, long adminUserId) {
        return m.hiddenByAdminUserId != null && m.hiddenByAdminUserId == adminUserId || mapper.acceptedReport(m.reviewModerationId, adminUserId);
    }

    // ---- 사진

    @Transactional
    public void hidePhoto(long reviewId, long mediaId, int rowVersion, String reason, String detail, long adminUserId) {
        Moderation m = byAdmin("ADMIN", reason(reason), detail(reason, detail), adminUserId);
        Locked x = lock(reviewId, rowVersion);
        states.hidePhoto(x.r, photo(reviewId, mediaId), m, x.now);
    }

    @Transactional
    public void showPhoto(long reviewId, long mediaId, int rowVersion) {
        Locked x = lock(reviewId, rowVersion);
        Media p = photo(reviewId, mediaId);
        Moderation open = mapper.findActiveMediaModeration(reviewId, mediaId);
        if (open != null && RIGHTS.equals(mapper.findModeration(open.reviewModerationId).hiddenReasonCd)) throw rightsFirst();
        if (states.reporters(x.r, mediaId, x.now) >= policy.reportHideMembers())
            throw new BusinessException(ErrorCode.REVIEW_HOLD_REMAINS, "신고를 먼저 처리해 주세요.", Map.of("holds", List.of(REPORTED)));
        states.releasePhoto(x.r, p, x.now);
    }

    // ---- 권리침해 (PM-416 A, 확정표 4장). 기한이 지나도 저절로 공개하거나 지우지 않는다 (PM-432 보류)

    /** 전화나 이메일로 받은 요청을 적고 가린다. 신청인의 이름과 연락처는 받지 않는다 */
    @Transactional
    public void startRights(long reviewId, Long mediaId, int rowVersion, LocalDateTime receivedAt, String detail, long adminUserId) {
        Moderation m = byAdmin("RIGHTS_REQUEST", RIGHTS, text(detail, "요청 내용"), adminUserId);
        Locked x = lock(reviewId, rowVersion);
        if (receivedAt == null || receivedAt.isAfter(x.now)) throw invalid("접수한 때는 지금보다 앞이어야 합니다.");
        m.rightsRequestReceivedAt = receivedAt;
        m.tempMeasureEndAt = x.now.plusDays(policy.tempMeasureDays());
        if (mediaId != null) states.hidePhoto(x.r, photo(reviewId, mediaId), m, x.now);
        else {
            if (ReviewRows.HIDDEN.equals(x.r.reviewStatusCd) && RIGHTS.equals(current(x.r).hiddenReasonCd))
                throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "이미 권리침해로 가린 상품평입니다.");
            states.hide(x.r, m, x.now);
        }
        notices.rightsAction(x.r, m);
    }

    /**
     * 권리침해 심사의 결론. 지우기로 하면 사진은 바로 파기하고 글은 관리자 삭제가 된다. 다시 보이기로 하면 다른 까닭이 남지 않았을 때 보인다.
     * 재게시 요청(이의)이 있으면 이의 판단으로만 다시 보일 수 있다.
     */
    @Transactional
    public void judgeRights(long reviewId, int rowVersion, long moderationId, boolean remove, String resultReason, long adminUserId) {
        String text = text(resultReason, "판단한 까닭");
        Locked x = lock(reviewId, rowVersion);
        Moderation m = rights(reviewId, moderationId);
        Media p = m.reviewMediaId == null ? null : mapper.findAnyMedia(reviewId, m.reviewMediaId);
        if (p != null) {
            if (remove) states.confirmPhotoDeletion(p, m, x.now);
            else if ("REMOVED_BY_WRITER".equals(p.mediaDisplayStatusCd)) throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "글쓴이가 뺀 사진이라 다시 보일 수 없습니다.");
            else states.releasePhoto(x.r, p, x.now);
        } else if (remove) states.deleteByAdmin(x.r, "OTHER", text, adminUserId, x.now);
        else states.release(x.r, x.p, x.now);
        if (remove) rewards.settle(x.r, x.p, x.now);
    }

    /** 담당자가 신청인에게 직접 알린 때를 남긴다 (정보통신망법 44조의2 2항) */
    @Transactional
    public void applicantNotified(long reviewId, long moderationId) {
        Locked x = lock(reviewId, null);
        Moderation m = mapper.findModeration(moderationId);
        if (m == null || m.reviewId != reviewId || m.rightsRequestReceivedAt == null) throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "권리침해 요청이 없습니다.");
        if (m.rightsApplicantNotifiedAt != null) return;
        m.rightsApplicantNotifiedAt = x.now;
        mapper.notifyApplicant(m);
    }

    private Moderation rights(long reviewId, long moderationId) {
        Moderation m = mapper.findModeration(moderationId);
        if (m == null || m.reviewId != reviewId || !RIGHTS.equals(m.hiddenReasonCd) || !"ACTIVE".equals(m.moderationStatusCd))
            throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "심사할 권리침해 요청이 없습니다.");
        return m;
    }

    // ----------------------------------------------------------------

    /** 관리자가 단추로 상태를 바꿀 수 있는가 */
    private void requireChangeable(Review r) {
        if (!ReviewRows.HIDDEN.equals(r.reviewStatusCd)) return;
        Moderation m = current(r);
        requireNoOpenObjection(m);
        if (RIGHTS.equals(m.hiddenReasonCd)) throw rightsFirst();
    }

    private static BusinessException rightsFirst() {
        return new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "권리침해로 가린 것입니다. 권리침해 심사로 처리하세요.");
    }

    private Moderation current(Review r) {
        return mapper.findModeration(r.currentReviewModerationId);
    }

    private Media photo(long reviewId, long mediaId) {
        Media p = mapper.findOneMedia(reviewId, mediaId);
        if (p == null) throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "사진이 없습니다.");
        return p;
    }

    private Locked lock(long reviewId, Integer rowVersion) {
        Review seen = found(mapper.find(reviewId));
        long orderId = mapper.lockOrderOfItemShared(seen.orderItemId);
        Purchase p = mapper.lockPurchase(orderId, null, seen.orderItemId);
        rewards.lockMember(seen.memberId);
        Review r = found(mapper.lock(reviewId));
        if (rowVersion != null && r.rowVer != rowVersion) throw new RowVersionConflictException("PRM_REVIEW", reviewId);
        return new Locked(r, p, LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
    }

    private static Review found(Review r) {
        if (r == null) throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "상품평이 없습니다.");
        return r;
    }

    private static String reason(String reason) {
        if (reason == null || !ReviewReportService.REASONS.contains(reason)) throw invalid("사유를 골라 주세요.");
        return reason;
    }

    private static String detail(String reason, String detail) {
        return "OTHER".equals(reason) || detail != null && !detail.isBlank() ? text(detail, "설명") : null;
    }

    private static String text(String v, String name) {
        String t = v == null ? "" : v.strip();
        if (t.isEmpty() || t.codePointCount(0, t.length()) > TEXT_MAX) throw invalid(name + "은(는) 1자에서 " + TEXT_MAX + "자까지 적어 주세요.");
        return t;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.REVIEW_INPUT_INVALID, message);
    }
}
