package com.shop.review.service;

import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.service.MemberLockSupport;
import com.shop.review.ReviewPolicy;
import com.shop.review.domain.ReviewRows;
import com.shop.review.domain.ReviewRows.Moderation;
import com.shop.review.domain.ReviewRows.Review;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;

/**
 * 고객의 이의제기 (PM-126 A, PM-430 A, PM-436 A). 숨긴 회차마다 한 번, 숨긴 날부터 90일 안에 낸다. 작성 기한 90일이 지났어도 된다 (PM-414 A 조건).
 * 권리침해로 가린 것에는 같은 자리로 "다시 보여 달라"를 낸다.
 */
@Service
public class ReviewObjectionService {

    /** 이의를 받지 않는 숨김: 사실이 바뀌어야 풀리는 것 */
    static final Set<String> NO_OBJECTION = Set.of("ORDER_RETURNED", "DELIVERY_REVERTED", "SANCTIONED");
    static final int CONTENT_MAX = 334;

    private final ReviewMapper mapper;
    private final ReviewStateService states;
    private final MemberLockSupport memberLocks;
    private final ReviewPolicy policy;
    private final Clock clock;

    public ReviewObjectionService(ReviewMapper mapper, ReviewStateService states, MemberLockSupport memberLocks, ReviewPolicy policy, Clock clock) {
        this.mapper = mapper;
        this.states = states;
        this.memberLocks = memberLocks;
        this.policy = policy;
        this.clock = clock;
    }

    /** @param mediaId null이면 상품평 전체의 숨김에 대한 이의 */
    @Transactional
    public void object(long memberId, long reviewId, Long mediaId, String content) {
        String text = content == null ? "" : content.strip();
        if (text.isEmpty() || text.codePointCount(0, text.length()) > CONTENT_MAX)
            throw new BusinessException(ErrorCode.REVIEW_INPUT_INVALID, "이의 내용은 1자에서 " + CONTENT_MAX + "자까지입니다.", Map.of("field", "content"));
        memberLocks.lockShared(memberId);
        Review r = ReviewWriteService.own(memberId, mapper.lock(reviewId));
        Moderation m = current(r, mediaId);
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (NO_OBJECTION.contains(m.hiddenReasonCd)) throw refused("REASON", "이의를 낼 수 없는 숨김입니다.");
        if (m.objectionAt != null) throw refused("ALREADY", "이의는 한 번만 낼 수 있습니다.");
        if (!now.isBefore(m.hiddenAt.plusDays(policy.objectionDays()))) throw refused("PERIOD_ENDED", "이의를 낼 수 있는 기간이 지났습니다.");
        m.objectionAt = now;
        m.objectionCn = text;
        RowVersions.requireUpdated(mapper.saveObjection(m), "PRM_REVIEW_MODERATION", m.reviewModerationId);
        states.refreshFileDue(r, now);   // 심사가 끝날 때까지 사진을 지우지 않는다
    }

    private Moderation current(Review r, Long mediaId) {
        Moderation m = null;
        if (mediaId != null) m = ReviewRows.PUBLISHED.equals(r.reviewStatusCd) || ReviewRows.HIDDEN.equals(r.reviewStatusCd) ? mapper.findActiveMediaModeration(r.reviewId, mediaId) : null;
        else if (r.currentReviewModerationId != null) return mapper.findModeration(r.currentReviewModerationId);
        if (m == null || mapper.findOneMedia(r.reviewId, mediaId) == null) throw refused("NOT_HIDDEN", "숨겨진 상품평이나 사진이 아닙니다.");
        return mapper.findModeration(m.reviewModerationId);
    }

    private static BusinessException refused(String reason, String message) {
        return new BusinessException(ErrorCode.REVIEW_OBJECTION_NOT_ALLOWED, message, Map.of("reason", reason));
    }
}
