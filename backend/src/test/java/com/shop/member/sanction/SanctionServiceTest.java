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

    @AfterEach
    void clean() {
        jdbc.update("UPDATE MBR_SANCTION SET PREVIOUS_SANCTION_ID = NULL WHERE MEMBER_ID = ?", MEMBER);
        jdbc.update("DELETE FROM MBR_SANCTION WHERE MEMBER_ID = ?", MEMBER);
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'ACTIVE' WHERE MEMBER_ID = ?", MEMBER);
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
    @DisplayName("전체 정지는 다른 관리자가 승인해야 적용되고 회원 상태가 함께 바뀐다. 풀면 돌아온다")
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
        as(ASKER, () -> service.release(r.sanctionId(), "APPEAL_ACCEPTED", "이의를 받아들임", 1));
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
    @DisplayName("입력 검사와 목록: 기간이 뒤집히거나 사유가 없으면 거절. 목록은 회원번호만 보인다")
    void inputs() {
        fails(ErrorCode.SANCTION_INPUT_INVALID, () -> ask("REVIEW", LocalDateTime.now().minusDays(1), null));
        fails(ErrorCode.SANCTION_INPUT_INVALID, () -> ask("LOGIN", LocalDateTime.now().plusDays(1), null));
        fails(ErrorCode.SANCTION_NOT_FOUND, () -> service.ofMember("M0000000000"));
        ask("INQUIRY", LocalDateTime.now().plusDays(1), null);
        assertThat(service.list("ACTIVE", "INQUIRY", 1, 10).items()).isNotEmpty().allSatisfy(m -> assertThat(m).containsKey("MEMBER_NO").doesNotContainKey("MEMBER_NM"));
        assertThat(service.list(null, null, null, null).totalCnt()).isPositive();
    }
}
