package com.shop.review.service;

import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.review.ReviewPolicy;
import com.shop.review.domain.ReviewRows;
import com.shop.review.domain.ReviewRows.Media;
import com.shop.review.domain.ReviewRows.Moderation;
import com.shop.review.domain.ReviewRows.Purchase;
import com.shop.review.domain.ReviewRows.Review;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 상품평의 상태를 바꾸는 유일한 곳. 부르는 쪽이 리뷰 행을 배타로 잠근 뒤 넘긴다(ReviewMapper.lock).
 * 상태, 노출 제한, 상태 이력, 집계 변경 시각, 사진의 삭제 예정을 한 트랜잭션에서 함께 고친다.
 * <p>
 * 게시로 되돌리는 길은 {@link #release} 하나다. 관리자의 다시 보이기, 이의 인정, 신고 기각, 임시조치 끝, 다시 배송 완료가 모두 이리로 오고,
 * 남은 숨김 까닭을 잠근 채 다시 읽어 하나라도 있으면 게시하지 않고 그 까닭으로 숨김을 잇는다 (PM-427 A의 조건, 확정표 5장).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ReviewStateService {

    static final String TABLE = "PRM_REVIEW", COLUMN = "REVIEW_STATUS_CD";
    static final String REPORTED = "REPORT_ACCUMULATED", RETURNED = "ORDER_RETURNED", UNDELIVERED = "DELIVERY_REVERTED", RIGHTS = "RIGHTS_INFRINGEMENT_TEMP";
    /** 지금 값을 다시 읽어 정하는 까닭. 앞 제한에 남은 기록으로 판단하지 않는다 */
    private static final Set<String> LIVE = Set.of(REPORTED, RETURNED, UNDELIVERED);

    private final ReviewMapper mapper;
    private final StatusHistory history;
    private final ReviewPolicy policy;
    private final com.shop.product.service.MediaUsageService usages;

    public ReviewStateService(ReviewMapper mapper, StatusHistory history, ReviewPolicy policy, com.shop.product.service.MediaUsageService usages) {
        this.usages = usages;
        this.mapper = mapper;
        this.history = history;
        this.policy = policy;
    }

    /** 새 상품평의 첫 이력. 처음부터 숨긴 상태면 hide가 이력을 남기므로 부르지 않는다 */
    void recordPublished(Review r) {
        history.record(TABLE, r.reviewId, COLUMN, null, ReviewRows.PUBLISHED, null, r.statusChangedAt);
    }

    static Moderation cause(String trigger, String reason, int reportMembers) {
        Moderation m = new Moderation();
        m.moderationTriggerCd = trigger;
        m.hiddenReasonCd = reason;
        m.reportCnt = reportMembers;
        return m;
    }

    static Moderation byAdmin(String trigger, String reason, String text, long adminUserId) {
        Moderation m = cause(trigger, reason, 0);
        m.hiddenReasonCn = text;
        m.hiddenByAdminUserId = adminUserId;
        return m;
    }

    /** 쓰자마자 숨긴다: 이력의 이전 상태를 비운다 (고객에게 게시된 적이 없음) */
    void hideNew(Review r, Moderation m, LocalDateTime now) {
        hide(r, null, m, now);
    }

    /** 숨긴다. 이미 숨겨져 있으면 앞 제한은 "다른 제한으로 대체"로 닫고 새 회차를 연다 */
    void hide(Review r, Moderation m, LocalDateTime now) {
        hide(r, r.reviewStatusCd, m, now);
    }

    private void hide(Review r, String historyBefore, Moderation m, LocalDateTime now) {
        requireLive(r);
        boolean again = ReviewRows.HIDDEN.equals(r.reviewStatusCd);
        if (again) close(r.currentReviewModerationId, "SUPERSEDED", now);
        open(r, null, m, now);
        r.currentReviewModerationId = m.reviewModerationId;
        if (again) moveCurrent(r, now);
        else change(r, ReviewRows.HIDDEN, now);
        history.record(TABLE, r.reviewId, COLUMN, historyBefore, ReviewRows.HIDDEN, m.hiddenReasonCd, null, now);
        refreshFileDue(r, now);
    }

    /**
     * 지금 숨김을 끝낸다. 남은 까닭이 없으면 게시하고, 있으면 고객에게 한 번도 보이지 않은 채 그 까닭으로 다음 회차를 연다.
     * @param p 잠근 주문 상품의 지금 값
     * @return 남은 까닭. 비었으면 게시됨
     */
    List<String> release(Review r, Purchase p, LocalDateTime now) {
        if (!ReviewRows.HIDDEN.equals(r.reviewStatusCd)) throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "숨겨진 상품평이 아닙니다.");
        requireNoOpenObjection(mapper.findModeration(r.currentReviewModerationId));
        close(r.currentReviewModerationId, "REPUBLISHED", now);
        List<Moderation> holds = holds(r, p, now);
        if (holds.isEmpty()) {
            r.currentReviewModerationId = null;
            change(r, ReviewRows.PUBLISHED, now);
            history.record(TABLE, r.reviewId, COLUMN, ReviewRows.HIDDEN, ReviewRows.PUBLISHED, null, now);
        } else {
            Moderation next = holds.getFirst();
            open(r, null, next, now);
            r.currentReviewModerationId = next.reviewModerationId;
            moveCurrent(r, now);
            history.record(TABLE, r.reviewId, COLUMN, ReviewRows.HIDDEN, ReviewRows.HIDDEN, next.hiddenReasonCd, null, now);
        }
        refreshFileDue(r, now);
        return holds.stream().map(h -> h.hiddenReasonCd).toList();
    }

    /** 지금 다시 보이려 할 때 막는 까닭 (화면 표시와 관리자의 다시 보이기가 미리 본다). 지금 제한이 스스로 끝난 것으로 치고 본다 */
    List<String> remainingHolds(Review r, Purchase p, LocalDateTime now) {
        return holds(r, p, now).stream().map(h -> h.hiddenReasonCd).toList();
    }

    private List<Moderation> holds(Review r, Purchase p, LocalDateTime now) {
        List<Moderation> out = new ArrayList<>();
        String fact = factualHold(p);
        if (fact != null) out.add(cause(fact, fact, 0));
        out.addAll(superseded(r, null));
        int members = reporters(r, null, now);
        if (members >= policy.reportHideMembers()) out.add(cause(REPORTED, REPORTED, members));
        return out;
    }

    /** 주문 쪽의 사실 때문에 보일 수 없는 까닭: 남은 것이 없으면 반품, 받은 것이 없으면 배송 완료 취소 (PM-103 A, PM-427 A) */
    static String factualHold(Purchase p) {
        if (p.remainingQty < 1) return p.returnedQty > 0 ? RETURNED : UNDELIVERED;
        return p.receivedQty < 1 ? UNDELIVERED : null;
    }

    /** 다른 제한으로 대체되어 아직 판단이 끝나지 않은 숨김. 이어 갈 새 회차의 모양으로 돌려준다 */
    private List<Moderation> superseded(Review r, Long mediaId) {
        List<Moderation> out = new ArrayList<>();
        List<Moderation> all = mapper.findModerations(r.reviewId).stream().filter(m -> Objects.equals(m.reviewMediaId, mediaId)).toList();
        for (Moderation m : all) {
            if (!"SUPERSEDED".equals(m.moderationStatusCd) || LIVE.contains(m.hiddenReasonCd)) continue;
            // 대체된 뒤 같은 까닭으로 이은 회차가 끝났거나 지금 열려 있으면 그 까닭은 거기서 판단된 것이다
            boolean settled = all.stream().anyMatch(n -> n.moderationSn > m.moderationSn && n.hiddenReasonCd.equals(m.hiddenReasonCd) && !"SUPERSEDED".equals(n.moderationStatusCd));
            if (settled || out.stream().anyMatch(o -> o.hiddenReasonCd.equals(m.hiddenReasonCd))) continue;
            Moderation again = cause(m.moderationTriggerCd, m.hiddenReasonCd, m.reportCnt);
            again.hiddenReasonCn = m.hiddenReasonCn;
            again.hiddenByAdminUserId = m.hiddenByAdminUserId;
            out.add(again);
        }
        return out;
    }

    /** 자동 숨김에 세는 회원 수. 글이면 mediaId는 null (PM-428 A, PM-429) */
    int reporters(Review r, Long mediaId, LocalDateTime now) {
        return mapper.countReporters(r.reviewId, mediaId == null ? "BODY" : "MEDIA", mediaId, r.editCnt, policy.falseReportsSince(now), policy.falseReportLimit());
    }

    void refreshReportCnt(Review r, LocalDateTime now) {
        r.openReportCnt = reporters(r, null, now);
        mapper.updateOpenReportCnt(r);
    }

    /** 작성자 삭제. 끝 상태이고 같은 주문 상품에 다시 쓸 수 없다 (PM-123 A). 열린 노출 제한은 함께 끝난다 */
    void deleteByWriter(Review r, LocalDateTime now) {
        String before = r.reviewStatusCd;
        if (!ReviewRows.PUBLISHED.equals(before) && !ReviewRows.HIDDEN.equals(before))
            throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "지금은 지울 수 없는 상품평입니다.");
        for (Media m : mapper.findMedia(List.of(r.reviewId))) removePhoto(m, now);   // 사진은 바로 접근을 막고 파기한다. 글만 30일 뒤 비운다 (PM-415 A 조건 4)
        r.photoReviewYn = "N";
        mapper.purgeBody(r.reviewId, null, "DELETED_BY_WRITER", now);
        end(r, ReviewRows.DELETED_BY_WRITER, "CLOSED_BY_WRITER_DELETION", now);
        history.record(TABLE, r.reviewId, COLUMN, before, ReviewRows.DELETED_BY_WRITER, null, now);
    }

    /** 관리자 삭제. 사유는 노출 제한 행에 남으므로 게시 중이면 먼저 숨긴다. 신고 자동 숨김에서 바로 오지 않는다 (AD-56 조건 4) */
    void deleteByAdmin(Review r, String reason, String text, long adminUserId, LocalDateTime now) {
        requireLive(r);
        if (ReviewRows.HIDDEN.equals(r.reviewStatusCd)) requireNoOpenObjection(mapper.findModeration(r.currentReviewModerationId));
        hide(r, byAdmin("ADMIN", reason, text, adminUserId), now);
        boolean rights = mapper.findModerations(r.reviewId).stream().anyMatch(m -> m.reviewMediaId == null && RIGHTS.equals(m.hiddenReasonCd) && "SUPERSEDED".equals(m.moderationStatusCd));
        end(r, ReviewRows.DELETED_BY_ADMIN, "DELETION_CONFIRMED", now);
        history.record(TABLE, r.reviewId, COLUMN, ReviewRows.HIDDEN, ReviewRows.DELETED_BY_ADMIN, reason, null, now);
        LocalDateTime due = rights ? now : now.plusDays(policy.adminDeletedPhotoDays());   // 권리침해로 판단해 지운 사진은 바로 (PM-436 A)
        List<Media> photos = mapper.findMedia(List.of(r.reviewId));
        for (Media m : photos) setFileDue(m, due);
        usages.withdrawReviewPhotos(photos.stream().map(m -> m.reviewMediaId).toList(), now);
    }

    // ---- 판매자 답글의 임시 숨김 (답글-숨김 조건부 B). 상품평의 상태, 현재 제한, 별점은 그대로다

    static LocalDateTime replyWrittenAt(Review r) {
        return r.sellerReplyUpdatedAt == null ? r.sellerRepliedAt : r.sellerReplyUpdatedAt;
    }

    /** 지금 답글에 서로 다른 회원의 신고가 기준만큼 쌓였으면 담당자가 볼 때까지 답글만 숨긴다 */
    void hideReplyIfReported(Review r, LocalDateTime now) {
        int members = mapper.countReplyReporters(r.reviewId, replyWrittenAt(r), now.minusDays(policy.replyReportMinJoinDays()), policy.falseReportsSince(now), policy.falseReportLimit());
        if (members < policy.reportHideMembers() || mapper.findActiveReplyModeration(r.reviewId) != null) return;
        Moderation m = cause(REPORTED, REPORTED, members);
        m.moderationTargetCd = ReviewReplyService.TARGET;
        open(r, null, m, now);
    }

    void closeReply(long reviewId, String status, LocalDateTime now) {
        Long open = mapper.findActiveReplyModeration(reviewId);
        if (open != null) close(open, status, now);
    }

    private void end(Review r, String status, String closeAs, LocalDateTime now) {
        closeReply(r.reviewId, closeAs, now);
        Long moderationId = r.currentReviewModerationId;
        if (ReviewRows.DELETED_BY_WRITER.equals(status)) {   // 관리자 삭제는 사유를 볼 수 있게 제한을 계속 가리키고 글도 남긴다
            r.currentReviewModerationId = null;
            r.contentPurgeDueAt = now.plusDays(policy.deletedRetentionDays());
        }
        change(r, status, now);
        if (moderationId != null) close(moderationId, closeAs, now);
    }

    // ---- 사진 한 장. 상품평의 상태와 글은 그대로다 (PM-422 A)

    void hidePhoto(Review r, Media p, Moderation m, LocalDateTime now) {
        Moderation open = mapper.findActiveMediaModeration(r.reviewId, p.reviewMediaId);
        if (open != null) {   // 이미 가린 사진은 권리침해만 앞 제한을 대신한다
            if (!RIGHTS.equals(m.hiddenReasonCd) || RIGHTS.equals(mapper.findModeration(open.reviewModerationId).hiddenReasonCd))
                throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "이미 가린 사진입니다.");
            close(open.reviewModerationId, "SUPERSEDED", now);
            mapper.showMedia(p);
        }
        p.hiddenReasonCd = m.hiddenReasonCd;
        p.hiddenAt = now;
        p.hiddenByAdminUserId = m.hiddenByAdminUserId;
        RowVersions.requireUpdated(mapper.hideMedia(p), "PRM_REVIEW_MEDIA", p.reviewMediaId);
        p.mediaDisplayStatusCd = "HIDDEN";
        open(r, p.reviewMediaId, m, now);
        afterPhoto(r, now);
    }

    /** @return 남은 까닭. 비었으면 다시 보임 */
    List<String> releasePhoto(Review r, Media p, LocalDateTime now) {
        Moderation open = mapper.findActiveMediaModeration(r.reviewId, p.reviewMediaId);
        if (open == null) throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "가려진 사진이 아닙니다.");
        requireNoOpenObjection(mapper.findModeration(open.reviewModerationId));
        close(open.reviewModerationId, "REPUBLISHED", now);
        List<Moderation> holds = superseded(r, p.reviewMediaId);
        int members = reporters(r, p.reviewMediaId, now);
        if (members >= policy.reportHideMembers()) holds.add(cause(REPORTED, REPORTED, members));
        RowVersions.requireUpdated(mapper.showMedia(p), "PRM_REVIEW_MEDIA", p.reviewMediaId);
        p.mediaDisplayStatusCd = "PUBLISHED";
        if (holds.isEmpty()) afterPhoto(r, now);
        else hidePhoto(r, p, holds.getFirst(), now);   // 같은 트랜잭션이라 고객에게는 보이지 않는다
        return holds.stream().map(h -> h.hiddenReasonCd).toList();
    }

    /** 권리침해로 가린 사진을 지우기로 판단함. 파일은 바로 지운다 (PM-436 A). 되돌릴 수 없다 */
    void confirmPhotoDeletion(Media p, Moderation m, LocalDateTime now) {
        requireNoOpenObjection(m);
        close(m.reviewModerationId, "DELETION_CONFIRMED", now);
        if ("REMOVED_BY_WRITER".equals(p.mediaDisplayStatusCd)) finishRemovedPhoto(p, now);
        else setFileDue(p, now);
    }

    private void afterPhoto(Review r, LocalDateTime now) {
        mapper.refreshPhotoYn(r);
        r.photoReviewYn = mapper.find(r.reviewId).photoReviewYn;
        refreshFileDue(r, now);
    }

    /** 마케팅 동의를 거둔 사진. 상품평 행을 잡은 뒤에 부른다 */
    void withdrawUsage(long mediaId, LocalDateTime now) {
        usages.withdrawReviewPhotos(List.of(mediaId), now);
    }

    /** 작성자가 사진 한 장을 뺀다 (PM-425 A). 커밋되는 순간 접근이 막힌다. 파일은 ReviewPhotoStore가 커밋 뒤 지운다 */
    void removePhoto(Media m, LocalDateTime now) {
        boolean preserved = mapper.isPreserved(m.reviewId, m.reviewMediaId);
        m.fileDeleteDueAt = preserved ? now.plusDays(policy.preservedPhotoDays()) : now;
        if (mapper.removeMedia(m) == 0) return;
        usages.withdrawReviewPhotos(List.of(m.reviewMediaId), now);   // 밖에 걸린 것은 내림 요청으로 (PC-405 A)
        if (preserved) return;   // 다툼이 끝나지 않아 노출 제한도 열어 둔다. 처리가 끝나면 finishRemovedPhoto (PM-434 A)
        Moderation open = mapper.findActiveMediaModeration(m.reviewId, m.reviewMediaId);
        if (open != null) close(open.reviewModerationId, "CLOSED_BY_WRITER_DELETION", now);
    }

    /** 증거로 남겨 둔 뺀 사진의 신고·이의·권리침해가 모두 끝났으면 삭제 예정을 지금으로 당기고 남은 제한을 닫는다 */
    void finishRemovedPhoto(Media m, LocalDateTime now) {
        if (!"REMOVED_BY_WRITER".equals(m.mediaDisplayStatusCd) || mapper.isPreserved(m.reviewId, m.reviewMediaId)) return;
        Moderation open = mapper.findActiveMediaModeration(m.reviewId, m.reviewMediaId);
        if (open != null) close(open.reviewModerationId, "CLOSED_BY_WRITER_DELETION", now);
        m.fileDeleteDueAt = now;
        mapper.expediteRemoved(m);
    }

    /** 숨긴 까닭마다 다른 파일 삭제 예정 (PM-436 A). 다시 보이면 비운다. 이의를 심사하는 동안에는 지우지 않는다 */
    void refreshFileDue(Review r, LocalDateTime now) {
        Moderation whole = r.currentReviewModerationId == null ? null : mapper.findModeration(r.currentReviewModerationId);
        for (Media m : mapper.findMedia(List.of(r.reviewId))) {
            Moderation one = "HIDDEN".equals(m.mediaDisplayStatusCd) ? mapper.findActiveMediaModeration(r.reviewId, m.reviewMediaId) : null;
            if ("HIDDEN".equals(m.mediaDisplayStatusCd) && one == null) continue;   // 지우기로 확정한 사진
            if (one != null) one = mapper.findModeration(one.reviewModerationId);
            LocalDateTime a = fileDue(whole), b = fileDue(one);
            boolean judging = openObjection(whole) || openObjection(one);
            setFileDue(m, judging ? null : a == null ? b : b == null || a.isBefore(b) ? a : b);
        }
    }

    /** 반품·배송 취소·제재로 숨긴 것의 보관 기간은 정한 것이 없어 비워 둔다. 권리침해는 사람이 판단할 때 정해진다 (PM-432 보류) */
    private LocalDateTime fileDue(Moderation m) {
        if (m == null || RIGHTS.equals(m.hiddenReasonCd) || RETURNED.equals(m.hiddenReasonCd) || UNDELIVERED.equals(m.hiddenReasonCd) || "SANCTIONED".equals(m.hiddenReasonCd)) return null;
        return "REJECTED".equals(m.objectionResultCd) ? m.objectionProcessedAt.plusDays(policy.rejectedPhotoDays()) : m.hiddenAt.plusDays(policy.hiddenPhotoDays());
    }

    private void setFileDue(Media m, LocalDateTime due) {
        if (Objects.equals(m.fileDeleteDueAt, due)) return;
        m.fileDeleteDueAt = due;
        mapper.updateFileDue(m);
    }

    // ----------------------------------------------------------------

    static boolean openObjection(Moderation m) {
        return m != null && m.objectionAt != null && m.objectionResultCd == null;
    }

    /** 숨긴 사람이 다른 단추로 스스로 결론을 내지 못하게 한다 (AD-56 조건 2). DB의 CHECK도 막는다 */
    static void requireNoOpenObjection(Moderation m) {
        if (openObjection(m)) throw new BusinessException(ErrorCode.REVIEW_OBJECTION_PENDING, "처리하지 않은 이의가 있습니다. 먼저 이의를 판단하세요.");
    }

    private static void requireLive(Review r) {
        if (!ReviewRows.PUBLISHED.equals(r.reviewStatusCd) && !ReviewRows.HIDDEN.equals(r.reviewStatusCd))
            throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "이미 지운 상품평입니다.");
    }

    private void open(Review r, Long mediaId, Moderation m, LocalDateTime now) {
        m.reviewId = r.reviewId;
        m.reviewMediaId = mediaId;
        if (m.moderationTargetCd == null) m.moderationTargetCd = mediaId == null ? "REVIEW" : "MEDIA";
        m.moderationSn = mapper.nextModerationSn(r.reviewId);
        m.hiddenAt = now;
        mapper.insertModeration(m);
    }

    private void close(long moderationId, String status, LocalDateTime now) {
        Moderation m = new Moderation();
        m.reviewModerationId = moderationId;
        m.moderationStatusCd = status;
        m.closedAt = now;
        RowVersions.requireUpdated(mapper.closeModeration(m), "PRM_REVIEW_MODERATION", moderationId);
    }

    /** 까닭에 따라 별점에 세고 안 세고가 달라지므로 숨긴 까닭만 바뀌어도 다시 집계하게 한다 (PM-133 A) */
    private void moveCurrent(Review r, LocalDateTime now) {
        r.aggregateChangedAt = now;
        RowVersions.requireUpdated(mapper.updateCurrentModeration(r), TABLE, r.reviewId);
        r.rowVer++;
    }

    private void change(Review r, String to, LocalDateTime now) {
        r.beforeStatusCd = r.reviewStatusCd;
        r.reviewStatusCd = to;
        r.statusChangedAt = now;
        r.aggregateChangedAt = now;
        RowVersions.requireUpdated(mapper.updateStatus(r), TABLE, r.reviewId);
        r.rowVer++;
    }
}
