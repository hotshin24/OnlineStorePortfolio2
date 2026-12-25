package com.shop.member.sanction;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.sanction.SanctionService.Request;
import com.shop.member.sanction.SanctionService.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 회원 제재를 실제 MySQL에서. 관리자 7이 걸고 1이 승인한다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class SanctionServiceTest {

    private static final long MEMBER = 1, ASKER = 7, APPROVER = 1;

    @Autowired JdbcTemplate jdbc;
    @Autowired SanctionService service;
    @Autowired SanctionGuard guard;
    @Autowired SanctionMapper mapper;
    @Autowired SanctionBatchService batch;
    @Autowired com.shop.member.service.MemberOrderSupport orders;
    @Autowired com.shop.member.service.MemberAccountService accounts;
    @Autowired com.shop.payment.service.PaymentService payments;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;

    @AfterEach
    void clean() {
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = ?", SanctionBatchService.JOB);
        jdbc.update("UPDATE MBR_SANCTION SET PREVIOUS_SANCTION_ID = NULL WHERE MEMBER_ID = ?", MEMBER);
        jdbc.update("DELETE h FROM SYS_STATUS_HIST h JOIN MBR_SANCTION s ON s.SANCTION_ID = h.TARGET_ROW_ID WHERE h.TARGET_TABLE_NM = 'MBR_SANCTION' AND s.MEMBER_ID = ?", MEMBER);
        jdbc.update("DELETE FROM MBR_SANCTION WHERE MEMBER_ID = ?", MEMBER);
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'ACTIVE', WITHDRAWAL_REQUESTED_AT = NULL, WITHDRAWAL_SCHEDULED_AT = NULL, WITHDRAWAL_TYPE_CD = NULL,"
                + " WITHDRAWAL_REVOKED_AT = NULL WHERE MEMBER_ID = ?", MEMBER);
    }

    private static <T> T as(long adminId, Callable<T> c) {
        return ActorContext.callAs(Actor.admin(adminId), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private String memberNo() { return jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, MEMBER); }
    private String memberStatus() { return jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, MEMBER); }
    private SanctionRow row(long id) { return mapper.findByMember(MEMBER).stream().filter(r -> r.sanctionId == id).findFirst().orElseThrow(); }
    private Result ask(String type, LocalDateTime end, Long previous) {
        return as(ASKER, () -> service.request(memberNo(), new Request(type, "REVIEW_ABUSE", null, end, "운영 정책 위반", null, null, null, previous), ASKER));
    }
    private static void fails(ErrorCode code, Runnable r) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).as(e.getMessage()).isEqualTo(code));
    }

    @Test
    @DisplayName("기간이 있는 기능 제한은 바로 적용되고 그 기능만 막힌다. 겹친 제한 하나를 풀어도 남은 것이 막는다")
    void functionLimit() {
        LocalDateTime end = LocalDateTime.now().plusDays(7);
        Result a = ask("REVIEW", end, null), b = ask("REVIEW", end, null);
        assertThat(a.statusCd()).isEqualTo("ACTIVE");
        assertThat(memberStatus()).isEqualTo("ACTIVE");
        fails(ErrorCode.MEMBER_RESTRICTED, () -> guard.require(MEMBER, SanctionRules.Type.REVIEW));
        guard.require(MEMBER, SanctionRules.Type.ORDER);
        as(ASKER, () -> service.release(a.sanctionId(), "MISJUDGMENT", "잘못 보았음", 0));
        fails(ErrorCode.MEMBER_RESTRICTED, () -> guard.require(MEMBER, SanctionRules.Type.REVIEW));
        as(ASKER, () -> service.release(b.sanctionId(), "RESOLVED_BY_MEMBER", "글을 지움", 0));
        guard.require(MEMBER, SanctionRules.Type.REVIEW);
        fails(ErrorCode.SANCTION_STATE_CONFLICT, () -> as(ASKER, () -> service.release(b.sanctionId(), "MISJUDGMENT", "또", 1)));
    }

    @Test
    @DisplayName("전체 정지는 다른 관리자가 승인해야 적용되고 회원 상태가 함께 바뀐다. 끝나면 돌아온다")
    void suspension() {
        Result r = ask("ACCOUNT_SUSPENSION", null, null);
        assertThat(r.statusCd()).isEqualTo("PENDING");
        assertThat(memberStatus()).isEqualTo("ACTIVE");
        guard.require(MEMBER, SanctionRules.Type.ORDER);
        fails(ErrorCode.SANCTION_SELF_APPROVAL, () -> as(ASKER, () -> service.approve(r.sanctionId(), 0, ASKER)));
        as(APPROVER, () -> service.approve(r.sanctionId(), 0, APPROVER));
        assertThat(memberStatus()).isEqualTo("SUSPENDED");
        fails(ErrorCode.MEMBER_RESTRICTED, () -> guard.require(MEMBER, SanctionRules.Type.ORDER));
        assertThatThrownBy(() -> as(APPROVER, () -> service.approve(r.sanctionId(), 0, APPROVER))).isInstanceOf(RowVersionConflictException.class);
        jdbc.update("UPDATE MBR_SANCTION SET SANCTION_START_AT = SANCTION_START_AT - INTERVAL 3 DAY, SANCTION_END_AT = NOW(6) - INTERVAL 1 DAY WHERE SANCTION_ID = ?", r.sanctionId());
        service.sync(MEMBER);
        assertThat(memberStatus()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'MBR_MEMBER' AND TARGET_ROW_ID = ? AND STATUS_CHANGE_REASON_CN LIKE '전체 정지%'", Integer.class, MEMBER)).isGreaterThanOrEqualTo(2);
    }

    @Test
    @DisplayName("무기한으로 늘리는 요청이 승인을 기다리는 동안 이전 제한이 그대로 막고, 승인하는 순간 빈틈없이 넘어간다")
    void extension() {
        Result a = ask("ORDER", LocalDateTime.now().plusDays(1), null);
        Result b = ask("ORDER", null, a.sanctionId());
        assertThat(row(a.sanctionId()).sanctionStatusCd).isEqualTo("ACTIVE");
        fails(ErrorCode.SANCTION_STATE_CONFLICT, () -> ask("ORDER", LocalDateTime.now().plusDays(9), a.sanctionId()));
        as(APPROVER, () -> service.approve(b.sanctionId(), 0, APPROVER));
        SanctionRow old = row(a.sanctionId()), next = row(b.sanctionId());
        assertThat(old.sanctionStatusCd).isEqualTo("RELEASED");
        assertThat(old.releaseReasonCd).isEqualTo("REPLACED");
        assertThat(old.releasedAt).isEqualTo(next.sanctionStartAt);
        fails(ErrorCode.MEMBER_RESTRICTED, () -> guard.require(MEMBER, SanctionRules.Type.ORDER));
    }

    @Test
    @DisplayName("기간이 지나면 배치가 늦어도 기능 제한은 풀린다. 전체 정지는 배치가 회원 상태를 돌려놓는다")
    void expiry() {
        Result r = ask("ACCOUNT_SUSPENSION", LocalDateTime.now().plusDays(1), null);
        as(APPROVER, () -> service.approve(r.sanctionId(), 0, APPROVER));
        jdbc.update("UPDATE MBR_SANCTION SET SANCTION_START_AT = SANCTION_START_AT - INTERVAL 3 DAY, SANCTION_END_AT = SANCTION_END_AT - INTERVAL 3 DAY WHERE SANCTION_ID = ?", r.sanctionId());
        guard.require(MEMBER, SanctionRules.Type.ORDER);
        assertThat(service.membersToSync(0, 100)).contains(MEMBER);
        assertThat(service.sync(MEMBER)).isEqualTo(1);
        assertThat(service.sync(MEMBER)).isZero();
        assertThat(memberStatus()).isEqualTo("ACTIVE");
        assertThat(row(r.sanctionId()).sanctionStatusCd).isEqualTo("ENDED");
        assertThat(service.membersToSync(0, 100)).doesNotContain(MEMBER);
    }

    @Test
    @DisplayName("동시성: 같은 정지를 두 사람이 함께 승인하면 한 번만, 같은 제한을 함께 늘리면 하나만 만들어진다")
    void races() throws Exception {
        Result r = ask("ACCOUNT_SUSPENSION", null, null);
        assertThat(race(() -> as(APPROVER, () -> service.approve(r.sanctionId(), 0, APPROVER)), () -> as(9, () -> service.approve(r.sanctionId(), 0, 9)))).isEqualTo(1);
        Result a = ask("REVIEW", LocalDateTime.now().plusDays(1), null);
        LocalDateTime end = LocalDateTime.now().plusDays(5);
        assertThat(race(() -> ask("REVIEW", end, a.sanctionId()), () -> ask("REVIEW", end, a.sanctionId()))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_SANCTION WHERE PREVIOUS_SANCTION_ID = ?", Integer.class, a.sanctionId())).isEqualTo(1);
    }

    /** 성공한 수. 늦은 쪽은 정해진 거절로 끝나야 한다 */
    private static int race(Callable<?> x, Callable<?> y) throws Exception {
        CyclicBarrier gate = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            int ok = 0;
            for (Future<Boolean> f : List.of(x, y).stream().map(c -> pool.submit(() -> {
                gate.await();
                try {
                    c.call();
                    return true;
                } catch (BusinessException | RowVersionConflictException e) {
                    return false;
                }
            })).toList()) if (f.get()) ok++;
            return ok;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("전체 정지는 줄이거나 가벼운 제한으로 바꿀 때도 다른 관리자의 승인이 필요하고, 혼자 풀 수 없다. 승인 전에는 이전 정지가 그대로다")
    void severeNeedsApproval() {
        Result a = ask("ACCOUNT_SUSPENSION", null, null);
        as(APPROVER, () -> service.approve(a.sanctionId(), 0, APPROVER));
        fails(ErrorCode.SANCTION_STATE_CONFLICT, () -> as(ASKER, () -> service.release(a.sanctionId(), "MISJUDGMENT", "혼자 풀기", 1)));
        fails(ErrorCode.SANCTION_STATE_CONFLICT, () -> as(APPROVER, () -> service.release(a.sanctionId(), "MISJUDGMENT", "혼자 풀기", 1)));
        Result b = ask("REVIEW", LocalDateTime.now().plusDays(1), a.sanctionId());
        assertThat(b.statusCd()).isEqualTo("PENDING");
        assertThat(memberStatus()).isEqualTo("SUSPENDED");
        fails(ErrorCode.SANCTION_SELF_APPROVAL, () -> as(ASKER, () -> service.approve(b.sanctionId(), 0, ASKER)));
        as(APPROVER, () -> service.approve(b.sanctionId(), 0, APPROVER));
        assertThat(memberStatus()).isEqualTo("ACTIVE");
        assertThat(row(a.sanctionId()).releasedAt).isEqualTo(row(b.sanctionId()).sanctionStartAt);
        fails(ErrorCode.MEMBER_RESTRICTED, () -> guard.require(MEMBER, SanctionRules.Type.REVIEW));
        guard.require(MEMBER, SanctionRules.Type.ORDER);
        // 가벼운 제한은 권한자가 바로 줄인다
        Result c = ask("ORDER", LocalDateTime.now().plusDays(7), null);
        assertThat(ask("ORDER", LocalDateTime.now().plusDays(2), c.sanctionId()).statusCd()).isEqualTo("ACTIVE");
        assertThat(row(c.sanctionId()).sanctionStatusCd).isEqualTo("RELEASED");
    }

    private List<String> releaseHistory(long id) {
        return jdbc.queryForList("SELECT CONCAT(STATUS_CHANGE_REASON_CD, '/', AFTER_STATUS_CD, '/', CREATED_BY, '/', COALESCE(STATUS_CHANGE_REASON_CN, '-'), '/', IF(SOURCE_REF_VAL IS NULL, '-', 'REF'))"
                + " FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'MBR_SANCTION' AND TARGET_ROW_ID = ? ORDER BY STATUS_HIST_ID", String.class, id);
    }

    @Test
    @DisplayName("전체 정지의 해제: 요청해도 정지는 그대로, 요청자는 승인 못 함, 거절하면 다시 요청할 수 있고, 다른 관리자가 승인하면 풀린다. 요청·거절·승인이 모두 이력에 남는다 (C-325 A)")
    void releaseApproval() {
        Result a = ask("ACCOUNT_SUSPENSION", null, null);
        long id = a.sanctionId();
        as(APPROVER, () -> service.approve(id, 0, APPROVER));
        as(ASKER, () -> service.requestRelease(id, "MISJUDGMENT", "다른 회원의 신고였음", 1, ASKER));
        assertThat(memberStatus()).isEqualTo("SUSPENDED");
        fails(ErrorCode.SANCTION_STATE_CONFLICT, () -> as(APPROVER, () -> service.requestRelease(id, "MISJUDGMENT", "또 요청", 2, APPROVER)));
        fails(ErrorCode.SANCTION_STATE_CONFLICT, () -> ask("REVIEW", LocalDateTime.now().plusDays(1), id));   // 기다리는 해제 요청이 있으면 바꾸는 요청을 받지 않는다
        fails(ErrorCode.SANCTION_SELF_APPROVAL, () -> as(ASKER, () -> service.approveRelease(id, 2, ASKER)));
        as(APPROVER, () -> service.rejectRelease(id, "증거가 더 필요함", 2));
        assertThat(row(id).releaseRequestedAt).isNull();
        assertThat(memberStatus()).isEqualTo("SUSPENDED");
        fails(ErrorCode.SANCTION_STATE_CONFLICT, () -> as(APPROVER, () -> service.approveRelease(id, 3, APPROVER)));
        as(ASKER, () -> service.requestRelease(id, "APPEAL_ACCEPTED", "증거를 확인함", 3, ASKER));
        assertThat(service.list("ACTIVE", null, true, 1, 10).items()).hasSize(1);
        as(APPROVER, () -> service.approveRelease(id, 4, APPROVER));
        SanctionRow s = row(id);
        assertThat(memberStatus()).isEqualTo("ACTIVE");
        assertThat(s.sanctionStatusCd).isEqualTo("RELEASED");
        assertThat(s.releaseReasonCd).isEqualTo("APPEAL_ACCEPTED");
        assertThat(s.releaseReasonDesc).isEqualTo("증거를 확인함");
        assertThat(s.releaseRequestedByAdminUserId).isEqualTo(ASKER);
        assertThat(s.releaseApprovedByAdminUserId).isEqualTo(APPROVER);
        assertThat(releaseHistory(id)).containsExactly("RELEASE_REQUESTED/ACTIVE/7/MISJUDGMENT: 다른 회원의 신고였음/-", "RELEASE_REJECTED/ACTIVE/1/증거가 더 필요함/REF",
                "RELEASE_REQUESTED/ACTIVE/7/APPEAL_ACCEPTED: 증거를 확인함/-", "RELEASE_APPROVED/RELEASED/1/-/REF");
        tx.executeWithoutResult(t -> service.forget(MEMBER));
        assertThat(releaseHistory(id)).allMatch(h -> h.contains("/-/"));   // 탈퇴를 확정하면 적은 글만 비운다
        // 가벼운 제한은 승인 없이 바로 푼다
        Result light = ask("REVIEW", LocalDateTime.now().plusDays(3), null);
        fails(ErrorCode.SANCTION_STATE_CONFLICT, () -> as(ASKER, () -> service.requestRelease(light.sanctionId(), "MISJUDGMENT", "잘못 봄", 0, ASKER)));
    }

    @Test
    @DisplayName("전체 정지를 다른 제재로 바꾸면 새 제재의 요청자와 승인자가 이전 행에 옮겨진다. 바꾸는 요청이 기다리면 해제 요청을 받지 않는다. 기간이 끝나면 기다리던 해제 요청을 비운다")
    void releaseByReplacement() {
        Result a = ask("ACCOUNT_SUSPENSION", null, null);
        as(APPROVER, () -> service.approve(a.sanctionId(), 0, APPROVER));
        Result b = ask("ACCOUNT_SUSPENSION", LocalDateTime.now().plusDays(1), a.sanctionId());
        fails(ErrorCode.SANCTION_STATE_CONFLICT, () -> as(ASKER, () -> service.requestRelease(a.sanctionId(), "MISJUDGMENT", "풀기", 1, ASKER)));
        as(APPROVER, () -> service.approve(b.sanctionId(), 0, APPROVER));
        SanctionRow old = row(a.sanctionId());
        assertThat(old.sanctionStatusCd).isEqualTo("RELEASED");
        assertThat(old.releaseRequestedByAdminUserId).isEqualTo(ASKER);
        assertThat(old.releaseApprovedByAdminUserId).isEqualTo(APPROVER);
        as(ASKER, () -> service.requestRelease(b.sanctionId(), "MISJUDGMENT", "풀기", 1, ASKER));
        jdbc.update("UPDATE MBR_SANCTION SET SANCTION_START_AT = SANCTION_START_AT - INTERVAL 3 DAY, SANCTION_END_AT = NOW(6) - INTERVAL 1 SECOND WHERE SANCTION_ID = ?", b.sanctionId());
        service.sync(MEMBER);
        SanctionRow ended = row(b.sanctionId());
        assertThat(ended.sanctionStatusCd).isEqualTo("ENDED");
        assertThat(ended.releaseRequestedAt).isNull();
        assertThat(memberStatus()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("동시성: 해제 요청의 승인과 거절이 겹치면 하나만 된다")
    void releaseRace() throws Exception {
        Result a = ask("ACCOUNT_SUSPENSION", null, null);
        as(APPROVER, () -> service.approve(a.sanctionId(), 0, APPROVER));
        as(ASKER, () -> service.requestRelease(a.sanctionId(), "MISJUDGMENT", "풀기", 1, ASKER));
        assertThat(race(() -> as(APPROVER, () -> service.approveRelease(a.sanctionId(), 2, APPROVER)), () -> as(12, () -> service.rejectRelease(a.sanctionId(), "안 됨", 2)))).isEqualTo(1);
        assertThat(releaseHistory(a.sanctionId())).hasSize(2);
        assertThat(memberStatus().equals("ACTIVE")).isEqualTo(row(a.sanctionId()).sanctionStatusCd.equals("RELEASED"));
    }

    @Test
    @DisplayName("늘리는 요청이 반려되어도 다시 요청할 수 있고, 승인하면 원래 제재가 끝난다")
    void askAgainAfterReject() {
        Result a = ask("ORDER", LocalDateTime.now().plusDays(1), null);
        Result no1 = ask("ORDER", null, a.sanctionId());
        as(APPROVER, () -> service.reject(no1.sanctionId(), 0));
        Result no2 = ask("ORDER", null, a.sanctionId());
        as(APPROVER, () -> service.reject(no2.sanctionId(), 0));
        Result yes = ask("ORDER", null, a.sanctionId());
        assertThat(row(yes.sanctionId()).previousSanctionId).isEqualTo(no2.sanctionId());
        fails(ErrorCode.SANCTION_STATE_CONFLICT, () -> ask("ORDER", null, a.sanctionId()));
        as(APPROVER, () -> service.approve(yes.sanctionId(), 0, APPROVER));
        assertThat(row(a.sanctionId()).sanctionStatusCd).isEqualTo("RELEASED");
        assertThat(row(a.sanctionId()).releasedAt).isEqualTo(row(yes.sanctionId()).sanctionStartAt);
        assertThat(row(no1.sanctionId()).sanctionStatusCd).isEqualTo("REJECTED");
        assertThat(row(no2.sanctionId()).sanctionStatusCd).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("전체 정지를 가벼운 제한으로 바꾸는 요청은 반려 뒤 다시 요청해도 승인이 필요하다. 승인할 때 원래 정지가 이미 끝났으면 그 행을 고치지 않는다")
    void askAgainKeepsSevere() {
        Result a = ask("ACCOUNT_SUSPENSION", LocalDateTime.now().plusDays(3), null);
        as(APPROVER, () -> service.approve(a.sanctionId(), 0, APPROVER));
        Result no = ask("REVIEW", LocalDateTime.now().plusDays(1), a.sanctionId());
        as(APPROVER, () -> service.reject(no.sanctionId(), 0));
        Result again = ask("REVIEW", LocalDateTime.now().plusDays(1), a.sanctionId());
        assertThat(again.statusCd()).isEqualTo("PENDING");
        assertThat(row(again.sanctionId()).previousSanctionId).isEqualTo(no.sanctionId());
        fails(ErrorCode.SANCTION_STATE_CONFLICT, () -> ask("REVIEW", LocalDateTime.now().plusDays(1), no.sanctionId()));   // 반려된 행을 직접 가리켜 피할 수 없다
        jdbc.update("UPDATE MBR_SANCTION SET SANCTION_START_AT = SANCTION_START_AT - INTERVAL 5 DAY, SANCTION_END_AT = SANCTION_END_AT - INTERVAL 5 DAY WHERE SANCTION_ID = ?", a.sanctionId());
        service.sync(MEMBER);
        SanctionRow ended = row(a.sanctionId());
        assertThat(ended.sanctionStatusCd).isEqualTo("ENDED");
        as(APPROVER, () -> service.approve(again.sanctionId(), 0, APPROVER));
        assertThat(row(a.sanctionId())).usingRecursiveComparison().isEqualTo(ended);
        assertThat(row(again.sanctionId()).sanctionStatusCd).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("동시성: 반려된 뒤 두 사람이 함께 다시 요청하면 하나만 저장된다")
    void askAgainRace() throws Exception {
        Result a = ask("ORDER", LocalDateTime.now().plusDays(1), null);
        Result no = ask("ORDER", null, a.sanctionId());
        as(APPROVER, () -> service.reject(no.sanctionId(), 0));
        assertThat(race(() -> ask("ORDER", null, a.sanctionId()), () -> ask("ORDER", null, a.sanctionId()))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_SANCTION WHERE PREVIOUS_SANCTION_ID = ?", Integer.class, no.sanctionId())).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성: 탈퇴 철회와 전체 정지 승인이 겹쳐도 마지막 상태는 정지다 (10번)")
    void revokeWithdrawalRace() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 10; i++) {
                clean();
                jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', WITHDRAWAL_REQUESTED_AT = NOW(6), WITHDRAWAL_SCHEDULED_AT = NOW(6) + INTERVAL 7 DAY,"
                        + " WITHDRAWAL_TYPE_CD = 'SELF' WHERE MEMBER_ID = ?", MEMBER);
                Result r = ask("ACCOUNT_SUSPENSION", null, null);
                CyclicBarrier gate = new CyclicBarrier(2);
                Future<?> a = pool.submit(() -> { gate.await(); accounts.revokeWithdrawal(MEMBER); return null; });
                Future<?> b = pool.submit(() -> { gate.await(); return as(APPROVER, () -> service.approve(r.sanctionId(), 0, APPROVER)); });
                a.get();
                b.get();
                assertThat(memberStatus()).isEqualTo("SUSPENDED");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("동시성: 정리 작업이 회원 행을 기다리는 사이에 전체 정지가 승인되면 회원은 정지로 남는다 (23번이 찾음)")
    void syncWaitsForApproval() throws Exception {
        Result r = ask("ACCOUNT_SUSPENSION", null, null);
        ExecutorService pool = Executors.newFixedThreadPool(1);
        try {
            var sync = new java.util.concurrent.atomic.AtomicReference<java.util.concurrent.Future<Integer>>();
            tx.executeWithoutResult(t -> {
                mapper.lockMemberStatus(MEMBER);
                sync.set(pool.submit(() -> service.sync(MEMBER)));   // 여기서부터 회원 행을 기다린다
                try {
                    Thread.sleep(700);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                assertThat(sync.get().isDone()).as("정리 작업이 회원 행을 기다린다").isFalse();
                as(APPROVER, () -> service.approve(r.sanctionId(), 0, APPROVER));   // 정지의 시작은 정리 작업이 시작한 때보다 뒤다
            });
            sync.get().get(30, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(memberStatus()).isEqualTo("SUSPENDED");
    }

    @Test
    @DisplayName("근거는 그 회원의 주문이나 결제여야 한다")
    void evidence() {
        long mine = jdbc.queryForObject("SELECT MIN(ORDER_ID) FROM ORD_ORDER WHERE MEMBER_ID = ?", Long.class, MEMBER);
        long other = jdbc.queryForObject("SELECT MIN(ORDER_ID) FROM ORD_ORDER WHERE MEMBER_ID IS NULL OR MEMBER_ID <> ?", Long.class, MEMBER);
        LocalDateTime end = LocalDateTime.now().plusDays(1);
        as(ASKER, () -> service.request(memberNo(), new Request("ORDER", "RETURN_ABUSE", null, end, "알림", null, "ORDER", mine, null), ASKER));
        fails(ErrorCode.SANCTION_INPUT_INVALID, () -> as(ASKER, () -> service.request(memberNo(), new Request("ORDER", "RETURN_ABUSE", null, end, "알림", null, "ORDER", other, null), ASKER)));
    }

    @Test
    @DisplayName("주문 제한은 주문을, 결제 제한은 결제 시작을 막는다. 서로는 막지 않는다")
    void blocksRequests() {
        LocalDateTime end = LocalDateTime.now().plusDays(1);
        java.time.LocalDate today = java.time.LocalDate.now();
        String orderNo = jdbc.queryForObject("SELECT MIN(ORDER_NO) FROM ORD_ORDER WHERE MEMBER_ID = ? AND ORDER_STATUS_CD <> 'PAYMENT_PENDING'", String.class, MEMBER);
        Runnable order = () -> tx.executeWithoutResult(s -> { orders.lockForOrder(MEMBER, today); s.setRollbackOnly(); });
        Runnable pay = () -> payments.start(MEMBER, orderNo, com.shop.common.web.SalesChannel.PC, java.util.UUID.randomUUID().toString(), "127.0.0.1",
                new com.shop.payment.service.PaymentStartRequest("CARD", null));
        order.run();
        fails(ErrorCode.ORDER_NOT_PAYABLE, pay);
        Result o = ask("ORDER", end, null);
        fails(ErrorCode.MEMBER_RESTRICTED, order);
        fails(ErrorCode.ORDER_NOT_PAYABLE, pay);
        as(ASKER, () -> service.release(o.sanctionId(), "MISJUDGMENT", "잘못 보았음", 0));
        ask("PAYMENT", end, null);
        order.run();
        fails(ErrorCode.MEMBER_RESTRICTED, pay);
    }

    @Test
    @DisplayName("동시성: 주문 제한을 거는 중에 온 주문은 기다렸다가 막힌다")
    void orderWaitsForSanction() throws Exception {
        java.util.concurrent.CountDownLatch locked = new java.util.concurrent.CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> sanction = pool.submit(() -> tx.executeWithoutResult(s -> {
                ask("ORDER", LocalDateTime.now().plusDays(1), null);
                locked.countDown();
                try {
                    Thread.sleep(700);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            locked.await();
            Future<Boolean> order = pool.submit(() -> {
                try {
                    tx.executeWithoutResult(s -> orders.lockForOrder(MEMBER, java.time.LocalDate.now()));
                    return false;
                } catch (BusinessException e) {
                    return e.code() == ErrorCode.MEMBER_RESTRICTED;
                }
            });
            sanction.get();
            assertThat(order.get()).isTrue();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("탈퇴 유예 중에 정지된 회원이 탈퇴를 철회하면 바로 정지다. 탈퇴를 확정하면 적은 글만 비운다")
    void withdrawal() {
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', WITHDRAWAL_REQUESTED_AT = NOW(6), WITHDRAWAL_SCHEDULED_AT = NOW(6) + INTERVAL 7 DAY,"
                + " WITHDRAWAL_TYPE_CD = 'SELF' WHERE MEMBER_ID = ?", MEMBER);
        Result r = ask("ACCOUNT_SUSPENSION", null, null);
        as(APPROVER, () -> service.approve(r.sanctionId(), 0, APPROVER));
        assertThat(memberStatus()).isEqualTo("WITHDRAWAL_PENDING");
        accounts.revokeWithdrawal(MEMBER);
        assertThat(memberStatus()).isEqualTo("SUSPENDED");
        tx.executeWithoutResult(s -> service.forget(MEMBER));
        SanctionRow after = row(r.sanctionId());
        assertThat(after.customerNoticeCn).isNull();
        assertThat(after.sanctionMemoDesc).isNull();
        assertThat(after.sanctionStatusCd).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("배치: 기간이 끝난 전체 정지를 끝내고 회원을 정상으로 돌린다. 두 번 돌려도 같다")
    void batch() {
        Result r = ask("ACCOUNT_SUSPENSION", LocalDateTime.now().plusDays(1), null);
        as(APPROVER, () -> service.approve(r.sanctionId(), 0, APPROVER));
        jdbc.update("UPDATE MBR_SANCTION SET SANCTION_START_AT = SANCTION_START_AT - INTERVAL 3 DAY, SANCTION_END_AT = SANCTION_END_AT - INTERVAL 3 DAY WHERE SANCTION_ID = ?", r.sanctionId());
        assertThat(batch.expire().successCnt).isEqualTo(1);
        assertThat(memberStatus()).isEqualTo("ACTIVE");
        assertThat(batch.expire().successCnt).isZero();
    }

    @Test
    @DisplayName("입력 검사와 목록: 기간이 뒤집히거나 사유가 없으면 거절. 목록은 회원번호만 보인다")
    void inputs() {
        fails(ErrorCode.SANCTION_INPUT_INVALID, () -> ask("REVIEW", LocalDateTime.now().minusDays(1), null));
        fails(ErrorCode.SANCTION_INPUT_INVALID, () -> ask("LOGIN", LocalDateTime.now().plusDays(1), null));
        fails(ErrorCode.SANCTION_NOT_FOUND, () -> service.ofMember("M0000000000"));
        ask("INQUIRY", LocalDateTime.now().plusDays(1), null);
        assertThat(service.list("ACTIVE", "INQUIRY", false, 1, 10).items()).isNotEmpty().allSatisfy(m -> assertThat(m).containsKey("MEMBER_NO").doesNotContainKey("MEMBER_NM"));
        assertThat(service.list(null, null, false, null, null).totalCnt()).isPositive();
    }

    // ---------------------------------------------------------------- 긴 제한과 되풀이의 승인 (C-316 A, 26번)

    private Result askBy(long adminId, String type, int days, Long previous) {
        return as(adminId, () -> service.request(memberNo(), new Request(type, "REVIEW_ABUSE", null, LocalDateTime.now().plusDays(days), "운영 정책 위반", null, null, null, previous), adminId));
    }
    /** 이미 지난 제한으로 만든다: 며칠 전에 시작해 며칠 동안 막고 끝났다 */
    private void past(long id, int startedDaysAgo, int days) {
        jdbc.update("UPDATE MBR_SANCTION SET SANCTION_START_AT = NOW(6) - INTERVAL ? DAY, SANCTION_END_AT = NOW(6) - INTERVAL ? DAY, CREATED_AT = NOW(6) - INTERVAL ? DAY WHERE SANCTION_ID = ?",
                startedDaysAgo, startedDaysAgo - days, startedDaysAgo, id);
        service.sync(MEMBER);
    }

    @Test
    @DisplayName("합계 30일: 31일을 한 번에 걸면 승인 대기, 30일은 바로. 승인받아 적용한 긴 제한은 혼자 풀 수 있다")
    void longLimit() {
        Result r = askBy(ASKER, "REVIEW", 31, null);
        assertThat(r.statusCd()).isEqualTo("PENDING");
        guard.require(MEMBER, SanctionRules.Type.REVIEW);
        fails(ErrorCode.SANCTION_SELF_APPROVAL, () -> as(ASKER, () -> service.approve(r.sanctionId(), 0, ASKER)));
        as(APPROVER, () -> service.approve(r.sanctionId(), 0, APPROVER));
        fails(ErrorCode.MEMBER_RESTRICTED, () -> guard.require(MEMBER, SanctionRules.Type.REVIEW));
        assertThat(as(ASKER, () -> service.release(r.sanctionId(), "RESOLVED_BY_MEMBER", "글을 지움", 1)).statusCd()).isEqualTo("RELEASED");
        assertThat(askBy(ASKER, "INQUIRY", 30, null).statusCd()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("승인 피하기: 끝난 뒤 다시 걸기, 담당자 바꾸기, 연장, 겹쳐 걸기 모두 합계로 잡힌다. 다른 기능과 90일 앞의 것은 더하지 않는다")
    void sumCannotBeSplit() {
        Result a = askBy(ASKER, "REVIEW", 20, null);
        past(a.sanctionId(), 40, 20);
        assertThat(askBy(ASKER, "INQUIRY", 20, null).statusCd()).as("다른 기능").isEqualTo("ACTIVE");
        assertThat(askBy(9, "REVIEW", 11, null).statusCd()).as("다른 담당자가 이어 걸기").isEqualTo("PENDING");
        Result b = askBy(9, "REVIEW", 9, null);
        assertThat(b.statusCd()).as("20 + 9일").isEqualTo("ACTIVE");
        assertThat(askBy(ASKER, "REVIEW", 9, null).statusCd()).as("같은 때에 겹치면 더해지지 않는다").isEqualTo("ACTIVE");
        assertThat(askBy(ASKER, "REVIEW", 15, b.sanctionId()).statusCd()).as("연장").isEqualTo("PENDING");
        assertThat(row(b.sanctionId()).sanctionStatusCd).as("승인 전에는 이전 제한이 그대로").isEqualTo("ACTIVE");
        clean();
        past(askBy(ASKER, "REVIEW", 20, null).sanctionId(), 111, 20);
        assertThat(askBy(ASKER, "REVIEW", 30, null).statusCd()).as("90일보다 앞에 끝남").isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("일찍 푼 제한은 실제로 막은 만큼만 센다. 반려된 요청과 자동 결제 제한은 세지 않는다")
    void onlyActuallyBlocked() {
        Result a = askBy(ASKER, "PAYMENT", 30, null);
        as(ASKER, () -> service.release(a.sanctionId(), "MISJUDGMENT", "잘못 보았음", 0));
        assertThat(askBy(ASKER, "PAYMENT", 60, null).statusCd()).isEqualTo("PENDING");
        SanctionRow p = mapper.findByMember(MEMBER).getFirst();
        as(APPROVER, () -> service.reject(p.sanctionId, 0));
        jdbc.update("INSERT INTO MBR_SANCTION (MEMBER_ID, RESTRICTION_TYPE_CD, SANCTION_SOURCE_CD, SANCTION_REASON_CD, SANCTION_STATUS_CD, STATUS_CHANGED_AT, SANCTION_START_AT, SANCTION_END_AT,"
                + " EVIDENCE_JSON, AUTO_RULE_KEY_VAL, ROW_VER, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, 'PAYMENT', 'AUTO', 'PAYMENT_FAILURE_REPEATED', 'ENDED', NOW(6),"
                + " NOW(6) - INTERVAL 20 DAY, NOW(6) - INTERVAL 5 DAY, '{}', 'PAYMENT_FAIL:1:TEST', 0, 'SYSTEM', 'test', NOW(6))", MEMBER);
        assertThat(askBy(ASKER, "PAYMENT", 29, null).statusCd()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("동시성: 두 담당자가 16일씩 함께 걸어도 이어서 막는 시간이 30일을 넘는 쪽은 승인을 기다린다")
    void sumRace() throws Exception {
        LocalDateTime later = LocalDateTime.now().plusDays(17);
        String no = memberNo();
        assertThat(race(() -> askBy(ASKER, "ORDER", 16, null),
                () -> as(9, () -> service.request(no, new Request("ORDER", "RETURN_ABUSE", later, later.plusDays(16), "반품 남용", null, null, null, null), 9)))).isEqualTo(2);
        assertThat(mapper.findByMember(MEMBER).stream().map(r -> r.sanctionStatusCd)).containsExactlyInAnyOrder("ACTIVE", "PENDING");
    }

    @Test
    @DisplayName("경계: 끝나는 시각에는 이미 풀려 있고, 그 1마이크로초 앞까지는 막는다")
    void endIsExclusive() {
        long id = askBy(ASKER, "ORDER", 3, null).sanctionId();
        SanctionRow r = row(id);
        assertThat(mapper.findEffectiveTypes(MEMBER, r.sanctionEndAt.minusNanos(1000))).containsExactly("ORDER");
        assertThat(mapper.findEffectiveTypes(MEMBER, r.sanctionEndAt)).isEmpty();
        assertThat(mapper.findEffectiveTypes(MEMBER, r.sanctionStartAt)).containsExactly("ORDER");
    }

    @Autowired SanctionChecks checks;

    @Test
    @DisplayName("매일 검증: 서버가 만든 제재는 어느 규칙에도 걸리지 않고, 승인을 건너뛴 합계는 걸린다")
    void dailyChecks() {
        Result a = askBy(ASKER, "REVIEW", 20, null);
        Result b = askBy(ASKER, "REVIEW", 40, a.sanctionId());
        as(APPROVER, () -> service.approve(b.sanctionId(), 0, APPROVER));
        Result s1 = ask("ACCOUNT_SUSPENSION", null, null);
        as(APPROVER, () -> service.approve(s1.sanctionId(), 0, APPROVER));
        Result s2 = askBy(ASKER, "ORDER", 3, s1.sanctionId());
        as(APPROVER, () -> service.approve(s2.sanctionId(), 0, APPROVER));
        Result s3 = ask("ACCOUNT_SUSPENSION", null, null);
        as(APPROVER, () -> service.approve(s3.sanctionId(), 0, APPROVER));
        as(ASKER, () -> service.requestRelease(s3.sanctionId(), "APPEAL_ACCEPTED", "이의를 받아들임", 1, ASKER));
        as(APPROVER, () -> service.approveRelease(s3.sanctionId(), 2, APPROVER));
        for (String rule : SanctionChecks.RULES) assertThat(checks.sample(rule, 20)).as(rule).isEmpty();
        jdbc.update("UPDATE MBR_SANCTION SET APPROVED_BY_ADMIN_USER_ID = NULL, APPROVED_AT = NULL WHERE SANCTION_ID = ?", b.sanctionId());
        assertThat(checks.sample("SANCTION_SUM_APPROVAL", 20)).containsExactly("MBR_SANCTION:" + b.sanctionId());
    }
}
