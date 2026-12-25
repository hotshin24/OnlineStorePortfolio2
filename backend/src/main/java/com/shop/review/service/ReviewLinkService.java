package com.shop.review.service;

import com.shop.member.service.MemberWithdrawalListener;
import com.shop.order.service.OrderItemChangeListener;
import com.shop.review.ReviewPolicy;
import com.shop.review.domain.ReviewRows;
import com.shop.review.domain.ReviewRows.Media;
import com.shop.review.domain.ReviewRows.Purchase;
import com.shop.review.domain.ReviewRows.Review;
import com.shop.review.mapper.ReviewJobMapper;
import com.shop.review.mapper.ReviewMapper;
import com.shop.review.mapper.ReviewRewardMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static com.shop.review.service.ReviewStateService.*;

/** 1차의 처리가 상품평에 미치는 일. 상품평이 없으면 아무것도 잠그지 않고 지나간다 */
@Service
@org.springframework.core.annotation.Order(10)
public class ReviewLinkService implements OrderItemChangeListener, MemberWithdrawalListener {

    private final ReviewMapper mapper;
    private final ReviewJobMapper jobs;
    private final ReviewStateService states;
    private final ReviewPolicy policy;
    private final ReviewRewardMapper rewardRows;
    private final ReviewRewardService rewards;

    public ReviewLinkService(ReviewMapper mapper, ReviewJobMapper jobs, ReviewStateService states, ReviewPolicy policy, ReviewRewardMapper rewardRows, ReviewRewardService rewards) {
        this.mapper = mapper;
        this.jobs = jobs;
        this.states = states;
        this.policy = policy;
        this.rewardRows = rewardRows;
        this.rewards = rewards;
    }

    /**
     * 반품이 끝나거나 배송 완료가 취소되면 숨기고, 다시 받으면 푼다 (PM-103 A, PM-427 A). 반품이나 배송 취소로 숨긴 것만 푼다.
     * 신고나 관리자가 숨긴 것은 건드리지 않는다: 그 숨김이 풀리는 순간 같은 값을 다시 읽는다.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void onOrderItemsChanged(List<Long> orderItemIds, LocalDateTime now) {
        rewardRows.findMembersToSettle(orderItemIds).forEach(rewards::lockMember);   // 거두거나 확정할 적립이 있을 때만. 반품은 부르는 쪽이 이미 배타로 잡았다
        for (long reviewId : jobs.findIdsByOrderItems(orderItemIds)) {
            Review r = mapper.lock(reviewId);
            Purchase p = mapper.findPurchaseById(r.orderItemId);
            String fact = factualHold(p);
            if (ReviewRows.PUBLISHED.equals(r.reviewStatusCd) && fact != null) states.hide(r, cause(fact, fact, 0), now);
            else if (ReviewRows.HIDDEN.equals(r.reviewStatusCd) && fact == null
                    && Set.of(RETURNED, UNDELIVERED).contains(mapper.findModeration(r.currentReviewModerationId).hiddenReasonCd)) states.release(r, p, now);
            rewards.settle(r, p, now);
        }
    }

    /**
     * 탈퇴 확정 (PM-139 A, PM-426 A). 글과 별점은 남기고 쓴 사람을 뗀다. 사진은 바로 막고 파기하되 다툼 중인 것만 30일까지 둔다 (PM-436 A).
     * 그 회원의 신고와 도움돼요는 지운다. 숨김은 닫지 않는다: 닫으면 숨긴 글이 다시 보인다. 이의는 내용만 비우고 심사는 이어 간다.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void onWithdrawn(long memberId, LocalDateTime now) {
        for (long reviewId : jobs.findIdsOfMember(memberId)) {   // 쓴 것과 반응한 것을 합쳐 번호 순
            Review r = mapper.lock(reviewId);
            boolean mine = r.memberId != null && r.memberId == memberId;
            jobs.deleteReportsOf(reviewId, memberId);
            jobs.deleteHelpfulOf(reviewId, memberId);
            if (mine) {
                for (Media m : mapper.findMedia(List.of(reviewId))) states.removePhoto(m, now);
                mapper.refreshPhotoYn(r);
                jobs.clearObjections(reviewId);
                mapper.purgeBody(reviewId, null, "MEMBER_WITHDRAWN", now.toLocalDate().atStartOfDay());   // 아래 비식별화와 같은 까닭으로 날짜만
                rewardRows.forgetMember(reviewId);
                jobs.deidentify(reviewId, now.toLocalDate().atStartOfDay());   // 비식별화 일시는 날짜만: 탈퇴 시각과 같은 값이면 다시 이어진다
            }
            jobs.recountHelpful(reviewId);
            if (ReviewRows.PUBLISHED.equals(r.reviewStatusCd) || ReviewRows.HIDDEN.equals(r.reviewStatusCd)) states.refreshReportCnt(r, now);
            jobs.maskActor("PRM_REVIEW", reviewId, memberId);
            jobs.maskActor("PRM_REVIEW_WRITER_SNAPSHOT", reviewId, memberId);
            jobs.maskActor("PRM_REVIEW_REWARD", reviewId, memberId);
            jobs.maskActor("PRM_REVIEW_MODERATION", reviewId, memberId);
            jobs.maskActor("PRM_REVIEW_MEDIA", reviewId, memberId);
            jobs.maskHistory(reviewId, memberId);
        }
    }
}
