package com.shop.inquiry.service;

import com.shop.admin.web.AdminWorkLog;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inquiry.InquiryPolicy;
import com.shop.inquiry.domain.Evaluation;
import com.shop.inquiry.domain.InquiryRows.*;
import com.shop.inquiry.mapper.EvaluationMapper;
import com.shop.inquiry.mapper.InquiryMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

/**
 * 상담 만족도와 악성 표시 (CL-224 A, IM-1419 B). 둘은 한 행에 있지만 서로 읽지 않는다: 낮은 만족도로 악성 고객이 되지 않고, 표시가 회원의 이용을 막지도 않는다.
 * 잠금은 다른 처리와 같이 회원(공유) → 문의다.
 */
@Service
public class InquiryEvaluationService {

    /** 9번 확정표의 값 */
    private static final Set<String> ABUSE_REASONS = Set.of("INSULT", "THREAT", "SEXUAL", "REPEATED", "OTHER");
    static final int COMMENT_MAX = 167, DETAIL_MAX = 167;
    private static final int MONTHS_MAX = 24;

    public record Month(String month, int closedCnt, int ratedCnt, Integer responsePercent, BigDecimal averageScore, boolean smallSample) {}

    private final EvaluationMapper evaluations;
    private final InquiryMapper mapper;
    private final InquiryService inquiries;
    private final InquiryAdminService admin;
    private final InquiryPolicy policy;
    private final AdminWorkLog workLog;

    public InquiryEvaluationService(EvaluationMapper evaluations, InquiryMapper mapper, InquiryService inquiries, InquiryAdminService admin, InquiryPolicy policy, AdminWorkLog workLog) {
        this.evaluations = evaluations;
        this.mapper = mapper;
        this.inquiries = inquiries;
        this.admin = admin;
        this.policy = policy;
        this.workLog = workLog;
    }

    /** 고객이 남긴다. 문의마다 한 번, 끝난 뒤 정한 날 안. 남긴 뒤에는 고치지 못한다 */
    @Transactional
    public void submit(long memberId, String inquiryNo, Integer score, String rawComment) {
        if (score == null || score < 1 || score > 5) throw InquiryService.invalid("1점에서 5점 가운데 골라 주세요.");
        Inquiry q = inquiries.lock(memberId, inquiryNo);
        Evaluation e = evaluations.find(q.inquiryId);
        if (e == null || e.satisfactionDueAt == null) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "만족도를 남길 수 있는 문의가 아닙니다.");
        if (e.satisfactionSubmittedAt != null) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "이미 만족도를 남겼습니다.");
        e.satisfactionScoreVal = score;
        e.satisfactionCommentCn = rawComment == null || rawComment.isBlank() ? null : InquiryService.text(rawComment, COMMENT_MAX, "의견");
        if (evaluations.submit(e, inquiries.now()) == 0) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "만족도를 남길 수 있는 기간이 지났습니다.");
    }

    /** 고객이 쓴 글 하나를 골라 표시한다. 고객에게는 보이지 않는다 */
    @Transactional
    public void mark(long id, int rowVersion, Long messageId, String reason, String rawDetail, long adminUserId) {
        if (reason == null || !ABUSE_REASONS.contains(reason)) throw InquiryService.invalid("까닭을 골라 주세요.");
        boolean blank = rawDetail == null || rawDetail.isBlank();
        if (blank && "OTHER".equals(reason)) throw InquiryService.invalid("자세한 글을 적어 주세요.");
        admin.lock(id, rowVersion);
        Message m = messageId == null ? null : mapper.findMessage(id, messageId);
        if (m == null || !"CUSTOMER".equals(m.writerTypeCd)) throw InquiryService.invalid("고객이 쓴 글을 하나 골라 주세요.");
        Evaluation old = evaluations.find(id);
        if (old != null && old.abuseMarkedAt != null) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "이미 표시한 문의입니다.");
        Evaluation e = new Evaluation();
        e.inquiryId = id;
        e.abuseInquiryMessageId = messageId;
        e.abuseReasonCd = reason;
        e.abuseDetailCn = blank ? null : InquiryService.text(rawDetail, DETAIL_MAX, "자세한 글");
        e.abuseMarkedByAdminUserId = adminUserId;
        e.abuseMarkedAt = inquiries.now();
        evaluations.mark(e);
        mapper.bumpVersion(id);
        workLog.together(adminUserId, "CLM_INQUIRY", InquiryService.TABLE, id, "문의 악성 표시", null, Map.of("메시지", messageId, "까닭", reason));
    }

    /**
     * 거둔다. 칸을 비우므로 무엇이 적혀 있었는지는 작업 로그에 함께 커밋한다.
     * 자세한 글은 로그에 옮기지 않는다: 고객의 이름이나 말이 적혔을 수 있는데, 작업 로그는 회원이 탈퇴해도 비워지지 않는다.
     */
    @Transactional
    public void unmark(long id, int rowVersion, String rawReason, long adminUserId) {
        String reason = InquiryService.text(rawReason, DETAIL_MAX, "거두는 까닭");
        admin.lock(id, rowVersion);
        Evaluation e = evaluations.find(id);
        if (e == null || evaluations.unmark(e) == 0) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "표시가 없는 문의입니다.");
        mapper.bumpVersion(id);
        workLog.together(adminUserId, "CLM_INQUIRY", InquiryService.TABLE, id, "문의 악성 표시 거둠", reason, Map.of("메시지", e.abuseInquiryMessageId, "까닭", e.abuseReasonCd,
                "표시한 관리자", e.abuseMarkedByAdminUserId, "표시한 때", e.abuseMarkedAt.toString(), "자세한 글", e.abuseDetailCn == null ? "없음" : "있었음"));
    }

    /** 이번 달까지 달마다. 물은 문의가 없는 달도 0으로 나온다 */
    @Transactional(readOnly = true)
    public List<Month> monthly(int months) {
        if (months < 1 || months > MONTHS_MAX) throw InquiryService.invalid("1개월에서 " + MONTHS_MAX + "개월까지 볼 수 있습니다.");
        int small = policy.satisfactionSmallSample();
        YearMonth last = YearMonth.from(inquiries.now()), first = last.minusMonths(months - 1L);
        Map<String, Map<String, Object>> rows = new HashMap<>();
        for (Map<String, Object> r : evaluations.monthly(first.atDay(1).atStartOfDay(), last.plusMonths(1).atDay(1).atStartOfDay())) rows.put((String) r.get("month"), r);
        List<Month> out = new ArrayList<>();
        for (YearMonth m = first; !m.isAfter(last); m = m.plusMonths(1)) {
            Map<String, Object> r = rows.getOrDefault(m.toString(), Map.of("closedCnt", 0, "ratedCnt", 0, "scoreSum", 0));
            int closed = number(r, "closedCnt"), rated = number(r, "ratedCnt");
            out.add(new Month(m.toString(), closed, rated, closed == 0 ? null : Math.round(rated * 100f / closed),
                    rated == 0 ? null : BigDecimal.valueOf(number(r, "scoreSum")).divide(BigDecimal.valueOf(rated), 1, RoundingMode.HALF_UP), rated < small));
        }
        return out;
    }

    private static int number(Map<String, Object> r, String k) {
        return ((Number) r.get(k)).intValue();
    }

    // ---- 상세에 붙이는 값

    static Map<String, Object> satisfaction(Evaluation e) {
        if (e == null || e.satisfactionDueAt == null) return null;
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("score", e.satisfactionScoreVal);
        x.put("comment", e.satisfactionCommentCn);
        x.put("submittedAt", e.satisfactionSubmittedAt);
        x.put("until", e.satisfactionDueAt);
        return x;
    }

    static Map<String, Object> abuse(Evaluation e) {
        if (e == null || e.abuseMarkedAt == null) return null;
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("messageId", e.abuseInquiryMessageId);
        x.put("reason", e.abuseReasonCd);
        x.put("detail", e.abuseDetailCn);
        x.put("markedByName", e.abuseMarkedByAdminUserNm);
        x.put("markedAt", e.abuseMarkedAt);
        return x;
    }
}
