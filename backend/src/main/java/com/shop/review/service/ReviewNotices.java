package com.shop.review.service;

import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationBusinessApplier;
import com.shop.notification.service.NotificationService;
import com.shop.review.domain.ReviewRows.Moderation;
import com.shop.review.domain.ReviewRows.Review;
import com.shop.review.mapper.ReviewJobMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;

/** 작성자에게 보내는 두 가지 알림: 이의 결과와 권리침해 임시조치. 탈퇴한 작성자에게는 보내지 않는다. 회원 행을 공유로 잡은 처리 안에서 부른다 */
@Component
public class ReviewNotices implements NotificationBusinessApplier {

    private final NotificationService notifications;
    private final ReviewJobMapper mapper;

    public ReviewNotices(NotificationService notifications, ReviewJobMapper mapper) {
        this.notifications = notifications;
        this.mapper = mapper;
    }

    void objectionResult(Review r, Moderation m) {
        if (r.memberId == null) return;
        request(NotificationType.PRM_REVIEW_OBJECTION_RESULT, r, m, Map.of("상품명", mapper.findStyleNm(r.styleId), "처리결과", "ACCEPTED".equals(m.objectionResultCd) ? "인정" : "기각",
                "처리사유", m.objectionResultCn == null ? "검토 결과 이의를 받아들였습니다" : m.objectionResultCn));
    }

    void rightsAction(Review r, Moderation m) {
        if (r.memberId == null) return;
        request(NotificationType.PRM_REVIEW_RIGHTS_ACTION, r, m, Map.of("상품명", mapper.findStyleNm(r.styleId), "종료일", m.tempMeasureEndAt.toLocalDate().toString()));
    }

    private void request(NotificationType type, Review r, Moderation m, Map<String, String> vars) {
        notifications.request(type, Recipient.member(r.memberId), type.name() + ":" + m.reviewModerationId, "PRM_REVIEW", r.reviewId, vars);
    }

    @Override
    public boolean supports(String type) {
        return NotificationType.PRM_REVIEW_RIGHTS_ACTION.name().equals(type);
    }

    /** 작성자에게 알린 때 (정보통신망법 44조의2 2항) */
    @Override
    public void apply(NotificationSendRow row, LocalDateTime at) {
        mapper.markWriterNotified(Long.parseLong(row.sendKeyVal.substring(row.sendKeyVal.lastIndexOf(':') + 1)), at);
    }
}
