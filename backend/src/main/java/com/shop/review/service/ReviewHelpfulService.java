package com.shop.review.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.member.service.MemberLockSupport;
import com.shop.review.ReviewPolicy;
import com.shop.review.domain.ReviewRows;
import com.shop.review.domain.ReviewRows.Review;
import com.shop.review.domain.ReviewRows.Writer;
import com.shop.review.mapper.ReviewJobMapper;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 도움돼요 (PM-409 A). 누를 때는 자기 행만 고치고, 수는 1분마다 모아서 반영한다: 인기 있는 글 한 행에 잠금이 몰리지 않는다.
 * 수 = 눌렀고, 빼지 않았거나 뺀 것이 풀린 행. 조작 방지 규칙 3개(PM-435 A)는 정책값 REVIEW_HELPFUL_GUARD_YN이 Y일 때만 거른다. 독립 검증 전까지 N이다.
 */
@Service
public class ReviewHelpfulService {

    public static final String JOB = "PRM_REVIEW_HELPFUL_APPLY";

    private final ReviewMapper mapper;
    private final ReviewJobMapper jobs;
    private final MemberLockSupport memberLocks;
    private final ReviewPolicy policy;
    private final BatchRunner runner;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ReviewHelpfulService(ReviewMapper mapper, ReviewJobMapper jobs, MemberLockSupport memberLocks, ReviewPolicy policy, BatchRunner runner, PlatformTransactionManager tm,
                                Clock clock) {
        this.mapper = mapper;
        this.jobs = jobs;
        this.memberLocks = memberLocks;
        this.policy = policy;
        this.runner = runner;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    /** 같은 값을 다시 보내면 아무것도 바뀌지 않는다. 취소해도 행은 남는다 */
    @Transactional
    public void react(long memberId, long reviewId, boolean helpful, SalesChannel channel) {
        memberLocks.lockShared(memberId);
        Writer me = mapper.findWriter(memberId);
        if (me == null || !"ACTIVE".equals(me.memberStatusCd)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "누를 수 없는 회원 상태입니다.");
        Review r = mapper.find(reviewId);
        if (r == null || !ReviewRows.PUBLISHED.equals(r.reviewStatusCd)) throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "상품평이 없습니다.");
        if (r.memberId != null && r.memberId == memberId) throw new BusinessException(ErrorCode.REVIEW_SELF_REACTION, "자기 상품평에는 누를 수 없습니다.");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (helpful) jobs.pressHelpful(reviewId, memberId, r.reviewGroupStyleId, channel.name(), now);
        else jobs.cancelHelpful(reviewId, memberId, now);
    }

    @Scheduled(cron = "${shop.batch.schedule.prm-review-helpful-apply:30 * * * * *}")
    @BatchJob(JOB)
    public BatchRunRow apply() {
        return runner.run(JOB, this::run);
    }

    private void run(BatchContext ctx) {
        boolean guard = policy.helpfulGuard();
        long after = 0;
        while (true) {
            List<Long> ids = jobs.findHelpfulChanged(after, ctx.pageSize());
            if (ids.isEmpty()) return;
            ctx.each(ids, id -> "REVIEW:" + id, id -> tx.execute(s -> {
                mapper.lock(id);
                if (guard) guard(id, ctx.now(), ctx.runId());
                jobs.markHelpfulApplied(id, ctx.now());   // 적고 나서 센다: 그 뒤에 온 취소는 표시가 다시 비어 다음 번에 센다
                jobs.recountHelpful(id);
                return Outcome.SUCCESS;
            }));
            after = ids.getLast();
            if (ids.size() < ctx.pageSize()) return;
        }
    }

    /** 규칙 ① 한 시간 안에 몰린 새 회원 ② 하루 한도를 넘긴 회원 ③ 누름과 취소의 되풀이. 관리자가 푼 것은 다시 거르지 않는다 */
    private void guard(long reviewId, LocalDateTime now, long runId) {
        LocalDateTime from = now.minusMinutes(policy.number("REVIEW_HELPFUL_BURST_MINUTES", "MINUTE"));
        LocalDateTime joinedAfter = now.minusDays(policy.number("REVIEW_HELPFUL_NEW_MEMBER_DAYS", "DAY"));
        int members = jobs.countBurst(reviewId, from, null), fresh = jobs.countBurst(reviewId, from, joinedAfter);
        if (members >= policy.number("REVIEW_HELPFUL_BURST_MEMBER_CNT", null) && fresh * 100L > (long) members * policy.number("REVIEW_HELPFUL_NEW_MEMBER_RATE", null))
            exclude(reviewId, jobs.findBurst(reviewId, from, joinedAfter), "CONCENTRATED", now, runId);
        jobs.excludeToggling(reviewId, policy.number("REVIEW_HELPFUL_TOGGLE_LIMIT", null), now, runId);
        exclude(reviewId, jobs.findOverDaily(reviewId, policy.number("REVIEW_HELPFUL_DAILY_LIMIT", null), now.toLocalDate().atStartOfDay()), "EXCESSIVE_REACTION", now, runId);
    }

    /** 회원 번호를 따로 읽어 고친다. UPDATE에서 회원 표를 조인하면 회원 행까지 잠겨 탈퇴 확정(회원 → 상품평)과 서로 기다린다 */
    private void exclude(long reviewId, List<Long> memberIds, String reason, LocalDateTime now, long runId) {
        if (!memberIds.isEmpty()) jobs.excludeHelpful(reviewId, memberIds, reason, now, runId);
    }

    /** 잘못 거른 누름을 되돌린다. 다시 거르지 않는다. memberNo가 없으면 그 상품평에서 거른 것을 모두 */
    @Transactional
    public int restore(long reviewId, String memberNo, long adminUserId) {
        if (mapper.lock(reviewId) == null) throw new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "상품평이 없습니다.");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        Long memberId = memberNo == null ? null : jobs.findMemberId(memberNo);
        int n = memberNo != null && memberId == null ? 0 : jobs.releaseHelpful(reviewId, memberId, adminUserId, now);
        if (n == 0) throw new BusinessException(ErrorCode.REVIEW_STATE_CONFLICT, "되돌릴 누름이 없습니다.");
        jobs.recountHelpful(reviewId);
        return n;
    }
}
