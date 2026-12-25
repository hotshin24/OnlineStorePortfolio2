package com.shop.review.service;

import com.shop.common.persistence.DbErrors;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.member.service.MemberLockSupport;
import com.shop.review.ReviewPolicy;
import com.shop.review.domain.ReviewRows;
import com.shop.review.domain.ReviewRows.Media;
import com.shop.review.domain.ReviewRows.Report;
import com.shop.common.persistence.RowVersions;
import com.shop.review.domain.ReviewRows.Review;
import com.shop.review.domain.ReviewRows.Writer;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 상품평 신고 (PM-124 A, PM-125 A, PM-410 A, PM-422 A). 처리 전 신고를 한 서로 다른 회원이 기준 수가 되면 숨긴다. 삭제하지 않는다.
 * 회원 둘(신고한 사람, 쓴 사람)을 ID 순으로 공유 잠금한 뒤 리뷰를 배타로 잡고 신고 행을 넣는다. 신고 행을 먼저 넣으면 FK가 리뷰를 공유로 잡아
 * 두 사람이 동시에 신고할 때 서로 기다린다.
 * 글과 사진마다 따로 센다. 사진 한 장을 신고한 회원이 기준 수가 되면 그 사진만 가린다. 판매자 답글은 아직 열지 않아 받지 않는다 (PM-431).
 */
@Service
public class ReviewReportService {

    /** 고객이 고를 수 있는 사유. 신고 누적, 반품 같은 시스템의 사유는 같은 값 목록에 있어도 받지 않는다 */
    static final Set<String> REASONS = Set.of("ABUSIVE", "PERSONAL_INFO_EXPOSED", "ADVERTISEMENT", "UNRELATED", "COPYRIGHT_PORTRAIT", "OTHER");
    static final int DETAIL_MAX = 167;

    private final ReviewMapper mapper;
    private final ReviewStateService states;
    private final MemberLockSupport memberLocks;
    private final ReviewPolicy policy;
    private final Clock clock;

    public ReviewReportService(ReviewMapper mapper, ReviewStateService states, MemberLockSupport memberLocks, ReviewPolicy policy, Clock clock) {
        this.mapper = mapper;
        this.states = states;
        this.memberLocks = memberLocks;
        this.policy = policy;
        this.clock = clock;
    }

    @Transactional
    public void report(long memberId, long reviewId, String target, Long mediaId, String reason, String detail, SalesChannel channel) {
        boolean photo = "MEDIA".equals(target);
        boolean reply = ReviewReplyService.TARGET.equals(target);
        if (!photo && !reply && !"BODY".equals(target) || photo != (mediaId != null))
            throw new BusinessException(ErrorCode.REVIEW_INPUT_INVALID, "신고할 글이나 사진을 골라 주세요.");
        if (reason == null || !REASONS.contains(reason)) throw new BusinessException(ErrorCode.REVIEW_INPUT_INVALID, "신고 사유를 골라 주세요.");
        String text = detail == null || detail.isBlank() ? null : detail.strip();
        if (text != null && text.codePointCount(0, text.length()) > DETAIL_MAX)
            throw new BusinessException(ErrorCode.REVIEW_INPUT_INVALID, "설명은 " + DETAIL_MAX + "자까지입니다.");
        if ("OTHER".equals(reason) && text == null) throw new BusinessException(ErrorCode.REVIEW_INPUT_INVALID, "기타를 고르면 설명을 적어 주세요.");
        int limit = policy.reportHideMembers();

        Review seen = visible(mapper.find(reviewId));
        memberLocks.lockShared(Arrays.asList(memberId, seen.memberId));   // 쓴 사람이 탈퇴했으면 null이라 건너뛴다
        Writer me = mapper.findWriter(memberId);
        if (me == null || !"ACTIVE".equals(me.memberStatusCd)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "신고할 수 없는 회원 상태입니다.");
        Review r = visible(mapper.lock(reviewId));
        if (reply && r.sellerReplyCn == null) throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "답글이 없습니다.");
        if (!reply && r.memberId != null && r.memberId == memberId)   // 자기 상품평에 달린 답글은 신고할 수 있다
            throw new BusinessException(ErrorCode.REVIEW_SELF_REACTION, "자기 상품평은 신고할 수 없습니다.");

        if (reply && mapper.findActiveReplyModeration(reviewId) != null) throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "답글이 없습니다.");   // 심사하는 동안은 고객에게 없는 것과 같다
        Media m = photo ? mapper.findOneMedia(reviewId, mediaId) : null;
        if (photo && (m == null || !"PUBLISHED".equals(m.mediaDisplayStatusCd) || !"PASSED".equals(m.scanStatusCd)))
            throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "사진이 없습니다.");

        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        Report p = new Report();
        p.reviewId = reviewId;
        p.reporterMemberId = memberId;
        p.reportedEditCnt = r.editCnt;
        p.reportReasonCd = reason;
        p.reportDetailCn = text;
        p.reportTargetCd = target;
        p.reviewMediaId = mediaId;
        p.salesChannelCd = channel.name();
        if (reply) {
            p.reportedReplyWrittenAt = ReviewStateService.replyWrittenAt(r);
            Long editor = mapper.findReplyEditor(reviewId, r.sellerRepliedAt);
            p.reportedReplyWriterAdminUserId = editor == null ? r.sellerRepliedByAdminUserId : editor;
        }
        try {
            mapper.insertReport(p);
        } catch (DuplicateKeyException e) {
            if (!"UK_PRM_REVIEW_REPORT_ONCE".equals(DbErrors.constraintName(e))) throw e;
            throw new BusinessException(ErrorCode.REVIEW_ALREADY_REPORTED, "이미 신고했습니다.");
        }
        if (reply) {   // 고객의 상품평은 그대로다 (PM-424 A)
            states.hideReplyIfReported(r, now);
            return;
        }
        if (photo) {   // 1을 더하지 않고 다시 센다
            int members = states.reporters(r, mediaId, now);
            if (members >= limit) states.hidePhoto(r, m, ReviewStateService.cause(ReviewStateService.REPORTED, ReviewStateService.REPORTED, members), now);
            return;
        }
        states.refreshReportCnt(r, now);
        if (r.openReportCnt >= limit) states.hide(r, ReviewStateService.cause(ReviewStateService.REPORTED, ReviewStateService.REPORTED, r.openReportCnt), now);
    }

    /**
     * 담당자가 처리하기 전의 자기 신고를 거둔다. 신고 행은 남아 이력이 되고, 같은 글을 다시 신고하지 못한다.
     * 신고가 쌓여 이미 가려진 것은 저절로 풀지 않는다. 담당자가 보고 푼다 (12-25 13:13 답)
     */
    @Transactional
    public void cancel(long memberId, long reviewId, String target, Long mediaId) {
        memberLocks.lockShared(List.of(memberId));
        Review r = mapper.lock(reviewId);
        List<Report> mine = r == null ? List.of() : mapper.findPendingReports(reviewId).stream()
                .filter(p -> p.reporterMemberId == memberId && p.reportTargetCd.equals(target) && Objects.equals(p.reviewMediaId, mediaId)).toList();
        if (mine.isEmpty()) throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "거둘 신고가 없습니다. 이미 처리됐을 수 있습니다.");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        for (Report p : mine) {
            p.reportResultCd = "CANCELED";
            p.falseReportYn = "N";
            p.processedAt = now;
            RowVersions.requireUpdated(mapper.processReport(p), "PRM_REVIEW_REPORT", p.reviewReportId);
        }
        if ("MEDIA".equals(target)) states.finishRemovedPhoto(mapper.findAnyMedia(reviewId, mediaId), now);
        else if ("BODY".equals(target)) states.refreshReportCnt(r, now);
    }

    /** 숨겨졌거나 지운 것은 고객에게 없는 것과 같다 */
    private static Review visible(Review r) {
        if (r == null || !ReviewRows.PUBLISHED.equals(r.reviewStatusCd)) throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "상품평이 없습니다.");
        return r;
    }
}
