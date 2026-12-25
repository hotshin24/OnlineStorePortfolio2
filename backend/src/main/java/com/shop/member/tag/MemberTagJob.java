package com.shop.member.tag;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.persistence.Audited;
import com.shop.member.MemberPolicy;
import com.shop.member.service.MemberLockSupport;
import com.shop.member.tag.MemberTagMapper.MemberTag;
import com.shop.member.tag.MemberTagMapper.Tag;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * 회원 태그 붙이기와 떼기 MBR_TAG_APPLY (작업 123, 매일 03:40, C-401 A, C-408 A).
 * 맞춤 기획전에 동의한 정상 회원만 본다. 회원 1명 = 트랜잭션 1개이고, 회원 행을 공유로 잡은 뒤 동의를 다시 읽는다.
 * 동의를 거두는 쪽은 회원 행을 배타로 잡으므로, 둘이 겹쳐도 거둔 회원에게 태그가 남지 않는다.
 */
@Component
public class MemberTagJob {

    public static final String JOB = "MBR_TAG_APPLY";

    private final BatchRunner runner;
    private final MemberTagMapper mapper;
    private final MemberLockSupport memberLocks;
    private final MemberPolicy policy;
    private final TransactionTemplate tx;
    private final Clock clock;

    public MemberTagJob(BatchRunner runner, MemberTagMapper mapper, MemberLockSupport memberLocks, MemberPolicy policy, PlatformTransactionManager tm, Clock clock) {
        this.runner = runner;
        this.mapper = mapper;
        this.memberLocks = memberLocks;
        this.policy = policy;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    @Scheduled(cron = "${shop.batch.schedule.mbr-tag-apply:0 40 3 * * *}")
    @BatchJob(JOB)
    public BatchRunRow apply() {
        return runner.run(JOB, ctx -> {
            // 떼기: 앞의 처리가 놓친 것을 줍는다. 정상이면 0건이다
            each(ctx, "WITHDRAWN:", mapper::findWithdrawnWithTags, id -> tx.execute(s -> {
                ctx.count("deleted_withdrawn");
                mapper.deleteAll(id);
                return Outcome.SUCCESS;
            }));
            each(ctx, "CONSENT:", mapper::findUnconsentedWithRuleTags, id -> tx.execute(s -> {
                memberLocks.lockShared(id);
                if (mapper.isConsented(id)) return Outcome.SKIPPED;
                return released(ctx, "PERSONALIZATION_OFF", mapper.releaseRuleTags(id, "PERSONALIZATION_OFF", now(), ctx.runId(), write()));
            }));
            each(ctx, "TAG:", (after, limit) -> mapper.findStopped(after, limit), id -> release(ctx, id, "TAG_STOPPED"));
            each(ctx, "TAG:", (after, limit) -> mapper.findExpired(ctx.now(), after, limit), id -> release(ctx, id, "EXPIRED"));

            // 읽을 수 없는 조건은 실패로 남기고, 그 태그로는 붙이지도 떼지도 않는다
            ctx.each(mapper.findRuleTags(), t -> "RULE:" + t.tagId, t -> rule(t) == null ? Outcome.failed("RULE_INVALID") : Outcome.SUCCESS);
            each(ctx, "MEMBER:", mapper::findConsented, id -> tx.execute(s -> member(ctx, id)));

            LocalDateTime before = ctx.now().minusDays(policy.tagReleasedRetentionDays());
            each(ctx, "PURGE:", (after, limit) -> mapper.findReleasedBefore(before, after, limit), id -> {
                if (mapper.deleteReleased(id, before) > 0) ctx.count("purged");
                return Outcome.SUCCESS;
            });
        });
    }

    private Outcome member(BatchContext ctx, long memberId) {
        memberLocks.lockShared(memberId);
        if (!mapper.isConsented(memberId)) return Outcome.SKIPPED;   // 고른 뒤에 거뒀거나 탈퇴를 신청했다
        List<Tag> tags = mapper.lockRuleTagsShared();
        Map<Long, MemberTag> open = new HashMap<>();
        mapper.lockOpenRuleTags(memberId).forEach(t -> open.put(t.tagId, t));
        LocalDateTime now = now();
        for (Tag t : tags) {
            TagRule rule = rule(t);
            if (rule == null) continue;
            LocalDate since = now.toLocalDate().minusDays(Math.min(rule.days(), policy.tagRuleMaxDays()));   // 정책값을 줄이면 앞서 만든 조건도 그만큼만 본다
            int orders = mapper.countOrders(memberId, since, rule);
            MemberTag has = open.get(t.tagId);
            if (orders >= rule.orderCnt()) {
                if (has != null) mapper.markMatched(has.memberTagId, now, write());
                else {
                    mapper.insert(assigned(memberId, t, orders, since, ctx.runId(), now));
                    ctx.count("assigned");
                }
            } else if (has != null) {
                String reason = has.assignmentRuleVer < t.assignmentRuleVer ? "RULE_CHANGED" : "CONDITION_UNMET";
                released(ctx, reason, mapper.release(has.memberTagId, reason, now, ctx.runId(), write()));
            }
        }
        return Outcome.SUCCESS;
    }

    private static MemberTag assigned(long memberId, Tag t, int orders, LocalDate since, long runId, LocalDateTime now) {
        MemberTag m = new MemberTag();
        m.memberId = memberId;
        m.tagId = t.tagId;
        m.tagAssignmentMethodCd = "RULE";
        m.assignedAt = now;
        m.assignmentRuleVer = t.assignmentRuleVer;
        m.assignmentBasisJson = "{\"orderCnt\":" + orders + ",\"from\":\"" + since + "\"}";   // 이름, 연락처, 주문 번호는 넣지 않는다
        m.assignmentBatchRunId = runId;
        m.lastRuleMatchedAt = now;
        m.validUntilAt = t.defaultValidDayCnt == null ? null : now.plusDays(t.defaultValidDayCnt);
        return m;
    }

    private static TagRule rule(Tag t) {
        try {
            return TagRule.parse(t.assignmentRuleJson);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Outcome release(BatchContext ctx, long id, String reason) {
        return released(ctx, reason, mapper.release(id, reason, now(), ctx.runId(), write()));
    }

    private static Outcome released(BatchContext ctx, String reason, int rows) {
        for (int i = 0; i < rows; i++) ctx.count("released_" + reason.toLowerCase());
        return rows > 0 ? Outcome.SUCCESS : Outcome.SKIPPED;
    }

    private static void each(BatchContext ctx, String key, BiFunction<Long, Integer, List<Long>> page, Function<Long, Outcome> work) {
        for (long after = 0; ; ) {
            List<Long> ids = page.apply(after, ctx.pageSize());
            if (ids.isEmpty()) return;
            ctx.each(ids, id -> key + id, work);
            after = ids.getLast();
        }
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static Audited write() { return new Audited() {}; }
}
