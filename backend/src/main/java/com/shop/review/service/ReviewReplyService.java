package com.shop.review.service;

import com.shop.common.history.DataChangeLog;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.display.service.BannedWordChecker;
import com.shop.review.domain.PersonalInfoPatterns;
import com.shop.review.domain.ReviewRows;
import com.shop.review.domain.ReviewRows.Report;
import com.shop.review.domain.ReviewRows.Review;
import com.shop.review.mapper.ReviewAdminMapper;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 상품평에 다는 회사의 답글 (PM-129 A, PM-431 A). 상품평 하나에 하나이고, 고친 앞의 글과 까닭은 데이터 변경 로그에 남는다.
 * 답글이 신고되면 그 답글을 쓰거나 고친 적이 없는 관리자가 고치거나, 내리거나, 신고를 기각한다. 고객의 상품평은 어느 쪽이든 그대로다.
 * 잠금은 상품평 행 하나뿐이다. 다른 처리가 주문·회원을 먼저 잡고 상품평을 마지막에 잡으므로 순서가 엇갈리지 않는다.
 */
@Service
public class ReviewReplyService {

    static final String TARGET = "SELLER_REPLY", COLUMN = "SELLER_REPLY_CN";
    private static final int CONTENT_MAX = 1000, REASON_MAX = 167;

    private final ReviewMapper mapper;
    private final ReviewAdminMapper admin;
    private final ReviewStateService states;
    private final DataChangeLog changes;
    private final BannedWordChecker bannedWords;
    private final Clock clock;

    public ReviewReplyService(ReviewMapper mapper, ReviewAdminMapper admin, ReviewStateService states, DataChangeLog changes, BannedWordChecker bannedWords, Clock clock) {
        this.bannedWords = bannedWords;
        this.mapper = mapper;
        this.admin = admin;
        this.states = states;
        this.changes = changes;
        this.clock = clock;
    }

    /** 처음 쓰거나 고친다. 고칠 때는 까닭이 필요하고, 처리 전 신고가 있으면 화면에서 본 신고를 함께 인정한다 */
    @Transactional
    public void write(long reviewId, int rowVersion, String content, String reason, List<Long> seenReportIds, long adminUserId) {
        String text = text(content, CONTENT_MAX, "답글");
        if (PersonalInfoPatterns.found(text)) throw invalid("답글에 전화번호나 이메일 같은 개인정보를 적을 수 없습니다.");
        bannedWords.requireClean(BannedWordChecker.Use.REVIEW, text);
        LocalDateTime now = now();
        Review r = lock(reviewId, rowVersion);
        if (r.sellerReplyCn == null) {
            if (!ReviewRows.PUBLISHED.equals(r.reviewStatusCd)) throw state("보이는 상품평에만 답글을 답니다.");
            r.sellerRepliedByAdminUserId = adminUserId;
            r.sellerRepliedAt = now;
            save(r, text, null, now);
            return;
        }
        String why = text(reason, REASON_MAX, "고친 까닭");
        if (text.equals(r.sellerReplyCn)) throw invalid("바뀐 내용이 없습니다.");
        accept(r, seenReportIds, why, adminUserId, now);
        states.closeReply(reviewId, "REPUBLISHED", now);   // 고친 답글은 새 글이라 다시 보인다. 앞 글에 온 신고는 더 세지 않는다
        r.sellerReplyUpdatedAt = now;
        save(r, text, why, now);
    }

    @Transactional
    public void remove(long reviewId, int rowVersion, String reason, List<Long> seenReportIds, long adminUserId) {
        String why = text(reason, REASON_MAX, "내린 까닭");
        LocalDateTime now = now();
        Review r = replied(lock(reviewId, rowVersion));
        accept(r, seenReportIds, why, adminUserId, now);
        states.closeReply(reviewId, "DELETION_CONFIRMED", now);
        r.sellerRepliedByAdminUserId = null;
        r.sellerRepliedAt = null;
        r.sellerReplyUpdatedAt = null;
        save(r, null, why, now);
    }

    @Transactional
    public void dismiss(long reviewId, int rowVersion, List<Long> seenReportIds, List<Long> falseReportIds, String comment, long adminUserId) {
        String text = text(comment, REASON_MAX, "의견");
        Set<Long> falseIds = falseReportIds == null ? Set.of() : Set.copyOf(falseReportIds);
        if (seenReportIds == null || !seenReportIds.containsAll(falseIds)) throw invalid("처리할 신고를 다시 골라 주세요.");
        Review r = lockAny(reviewId, rowVersion);   // 상품평을 지웠거나 답글을 비운 뒤에도 남은 신고를 닫을 수 있다
        List<Report> pending = pending(reviewId).stream().filter(p -> seenReportIds.contains(p.reviewReportId)).toList();
        if (pending.size() != Set.copyOf(seenReportIds).size()) throw changed();
        // 신고한 회원이 모두 거두어도 가린 답글은 저절로 보이지 않는다. 처리할 신고 없이 보고 풀 수 있다
        if (pending.isEmpty() && (!pending(reviewId).isEmpty() || mapper.findActiveReplyModeration(reviewId) == null)) throw invalid("처리할 신고를 다시 골라 주세요.");
        requireOther(r, adminUserId);
        if (pending.stream().anyMatch(p -> Objects.equals(p.reportedReplyWriterAdminUserId, adminUserId))) throw sameAdmin();   // 답글을 비우면 상품평에는 쓴 사람이 남지 않는다
        LocalDateTime now = now();
        for (Report p : pending) process(p, "DISMISSED", text, falseIds.contains(p.reviewReportId), adminUserId, now);
        if (pending(reviewId).isEmpty()) states.closeReply(reviewId, "REPUBLISHED", now);
    }

    /** 처리 전 신고가 있으면 모두 보고 판단해야 한다. 신고가 없으면 쓴 사람도 고치거나 내릴 수 있다 */
    private void accept(Review r, List<Long> seenReportIds, String why, long adminUserId, LocalDateTime now) {
        List<Report> pending = pending(r.reviewId);
        if (pending.isEmpty() && mapper.findActiveReplyModeration(r.reviewId) == null) return;
        requireOther(r, adminUserId);   // 신고를 모두 거두어도 가린 답글은 쓴 사람이 고쳐서 풀지 못한다
        if (pending.isEmpty()) return;
        if (seenReportIds == null || !Set.copyOf(seenReportIds).equals(new HashSet<>(pending.stream().map(p -> p.reviewReportId).toList()))) throw changed();
        for (Report p : pending) process(p, "ACCEPTED", why, false, adminUserId, now);
    }

    private List<Report> pending(long reviewId) {
        return mapper.findPendingReports(reviewId).stream().filter(p -> TARGET.equals(p.reportTargetCd)).toList();
    }

    private void process(Report p, String result, String comment, boolean isFalse, long adminUserId, LocalDateTime now) {
        p.reportResultCd = result;
        p.processCommentCn = comment;
        p.falseReportYn = isFalse ? "Y" : "N";
        p.processedAt = now;
        p.processedByAdminUserId = adminUserId;
        RowVersions.requireUpdated(mapper.processReport(p), "PRM_REVIEW_REPORT", p.reviewReportId);
    }

    /** 이 답글을 쓰거나 고친 적이 있는가. 화면의 단추와 저장이 같은 식을 쓴다 */
    boolean wrote(Review r, long adminUserId) {
        return Objects.equals(r.sellerRepliedByAdminUserId, adminUserId) || admin.wroteReply(r.reviewId, String.valueOf(adminUserId), r.sellerRepliedAt);
    }

    private void requireOther(Review r, long adminUserId) {
        if (wrote(r, adminUserId)) throw sameAdmin();
    }

    private static BusinessException sameAdmin() {
        return new BusinessException(ErrorCode.REVIEW_REPLY_SAME_ADMIN, "직접 쓰거나 고친 답글의 신고는 다른 관리자가 처리합니다.");
    }

    private void save(Review r, String text, String reason, LocalDateTime now) {
        String before = r.sellerReplyCn;
        r.sellerReplyCn = text;
        RowVersions.requireUpdated(mapper.saveReply(r), "PRM_REVIEW", r.reviewId);
        changes.record("PRM_REVIEW", r.reviewId, Map.<String, Object[]>of(COLUMN, new Object[]{before, text}), "SCREEN", null, reason, now);
    }

    private Review lock(long reviewId, int rowVersion) {
        Review r = lockAny(reviewId, rowVersion);
        if (!Set.of(ReviewRows.PUBLISHED, ReviewRows.HIDDEN).contains(r.reviewStatusCd)) throw state("이미 지운 상품평입니다.");
        return r;
    }

    private Review lockAny(long reviewId, int rowVersion) {
        Review r = mapper.lock(reviewId);
        if (r == null) throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "상품평이 없습니다.");
        if (r.rowVer != rowVersion) throw new RowVersionConflictException("PRM_REVIEW", reviewId);
        return r;
    }

    private static Review replied(Review r) {
        if (r.sellerReplyCn == null) throw state("답글이 없습니다.");
        return r;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static String text(String v, int max, String name) {
        String t = v == null ? "" : v.strip();
        if (t.isEmpty() || t.codePointCount(0, t.length()) > max) throw invalid(name + "은(는) 1자에서 " + max + "자까지 적어 주세요.");
        return t;
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.REVIEW_INPUT_INVALID, m);
    }

    private static BusinessException state(String m) {
        return new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, m);
    }

    private static BusinessException changed() {
        return state("그사이 신고가 더 왔거나 처리되었습니다. 다시 불러와 주세요.");
    }
}
