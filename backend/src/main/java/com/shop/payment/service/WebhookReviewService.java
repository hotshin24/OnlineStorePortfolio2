package com.shop.payment.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.domain.WebhookInboxRow;
import com.shop.payment.mapper.PaymentMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * 운영 검토가 필요한 웹훅의 관리자 처리 (결제 PYC-130 A).
 * <ul>
 *   <li>재처리: 수신으로 되돌리고 재시도 횟수 0, 다음 처리 예정 일시 = 지금. 자동 처리기가 같은 경로로 다시 조회·반영한다.</li>
 *   <li>종결: 무시로 끝내고 처음 검토에 든 사유를 그대로 둔다.</li>
 *   <li>둘 다 검토 완료 일시와 관리자를 남긴다. 서명 불일치 행은 다루지 않는다.</li>
 * </ul>
 */
@Service
public class WebhookReviewService {

    public static final int LIMIT = 200;

    /** 처리 결과. before·after는 웹훅 처리 상태 코드 */
    public record Done(long webhookInboxId, String before, String after, String reasonCd, LocalDateTime resolvedAt) {}

    private final PaymentMapper mapper;
    private final Clock clock;

    public WebhookReviewService(PaymentMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(boolean includeResolved) {
        return mapper.findWebhookReviews(includeResolved, LIMIT);
    }

    @Transactional
    public Done reprocess(long id, long adminId) {
        return resolve(id, adminId, "RECEIVED");
    }

    @Transactional
    public Done dismiss(long id, long adminId) {
        return resolve(id, adminId, "IGNORED");
    }

    private Done resolve(long id, long adminId, String to) {
        WebhookInboxRow w = mapper.findWebhook(id);
        if (w == null) throw new BusinessException(ErrorCode.PG_WEBHOOK_NOT_FOUND, "없는 웹훅입니다: " + id);
        String before = w.webhookProcessingStatusCd;
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        w.reviewResolvedAt = now;
        w.reviewResolvedByAdminUserId = adminId;
        w.webhookProcessingStatusCd = to;
        // 바꿀 때 아직 운영 검토 필요인 행만: 두 사람이 함께 눌러도 한 번만 처리된다
        if (mapper.resolveWebhookReview(w) == 0)
            throw new BusinessException(ErrorCode.PG_WEBHOOK_NOT_IN_REVIEW, "운영 검토가 필요한 웹훅만 처리합니다. 지금 " + mapper.findWebhook(id).webhookProcessingStatusCd);
        return new Done(id, before, to, "IGNORED".equals(to) ? w.webhookProcessingReasonCd : null, now);
    }
}
