package com.shop.review.service;

import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.review.ReviewPolicy;
import com.shop.review.domain.ReviewRows;
import com.shop.review.domain.ReviewRows.Moderation;
import com.shop.review.domain.ReviewRows.Review;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 상품평의 상태를 바꾸는 유일한 곳. 부르는 쪽이 리뷰 행을 배타로 잠근 뒤 넘긴다(ReviewMapper.lock).
 * 상태, 노출 제한, 상태 이력, 집계 변경 시각을 한 트랜잭션에서 함께 고친다.
 * 게시로 되돌리는 길은 남은 숨김 까닭을 모두 다시 읽는 한 메서드로 만든다(관리자 기능과 함께, PM-427 A의 조건).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ReviewStateService {

    static final String TABLE = "PRM_REVIEW", COLUMN = "REVIEW_STATUS_CD";

    private final ReviewMapper mapper;
    private final StatusHistory history;
    private final ReviewPolicy policy;

    public ReviewStateService(ReviewMapper mapper, StatusHistory history, ReviewPolicy policy) {
        this.mapper = mapper;
        this.history = history;
        this.policy = policy;
    }

    /** 새 상품평의 첫 이력. 처음부터 숨긴 상태면 hide가 이력을 남기므로 부르지 않는다 */
    void recordPublished(Review r) {
        history.record(TABLE, r.reviewId, COLUMN, null, ReviewRows.PUBLISHED, null, r.statusChangedAt);
    }

    /**
     * 게시 중인 상품평을 숨긴다.
     * @param historyBefore 이력에 적을 이전 상태. 쓰자마자 숨기면 null(고객은 게시된 적이 없음)
     */
    Moderation hide(Review r, String historyBefore, String trigger, String reason, int reportMembers, LocalDateTime now) {
        Moderation m = new Moderation();
        m.reviewId = r.reviewId;
        m.moderationSn = mapper.nextModerationSn(r.reviewId);
        m.moderationTriggerCd = trigger;
        m.hiddenReasonCd = reason;
        m.hiddenAt = now;
        m.reportCnt = reportMembers;
        mapper.insertModeration(m);
        r.currentReviewModerationId = m.reviewModerationId;
        change(r, ReviewRows.HIDDEN, now);
        history.record(TABLE, r.reviewId, COLUMN, historyBefore, ReviewRows.HIDDEN, reason, null, now);
        return m;
    }

    /** 작성자 삭제. 끝 상태이고 같은 주문 상품에 다시 쓸 수 없다 (PM-123 A). 열린 노출 제한은 함께 끝난다 */
    void deleteByWriter(Review r, LocalDateTime now) {
        String before = r.reviewStatusCd;
        if (!ReviewRows.PUBLISHED.equals(before) && !ReviewRows.HIDDEN.equals(before))
            throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "지금은 지울 수 없는 상품평입니다.");
        Long moderationId = r.currentReviewModerationId;
        r.currentReviewModerationId = null;
        r.contentPurgeDueAt = now.plusDays(policy.deletedRetentionDays());
        change(r, ReviewRows.DELETED_BY_WRITER, now);
        if (moderationId != null) {
            Moderation m = new Moderation();
            m.reviewModerationId = moderationId;
            m.moderationStatusCd = "CLOSED_BY_WRITER_DELETION";
            m.closedAt = now;
            RowVersions.requireUpdated(mapper.closeModeration(m), "PRM_REVIEW_MODERATION", moderationId);
        }
        history.record(TABLE, r.reviewId, COLUMN, before, ReviewRows.DELETED_BY_WRITER, null, now);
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
