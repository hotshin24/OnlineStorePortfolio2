package com.shop.member.sanction;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.member.sanction.SanctionService.Request;
import com.shop.member.sanction.SanctionService.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** 회원 제재의 독립 시험 (23번). 기대값은 확정설계_회원.md 2장에서 따로 만들었다. 서버의 SanctionRules는 쓰지 않는다 */
@SpringBootTest(properties = "shop.batch.scheduling.enabled=false")
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, SanctionIndependentTest.Clocks.class})
class SanctionIndependentTest {

    static class Moving extends Clock {
        volatile Instant at;
        void set(LocalDateTime t) { at = t.atZone(ZoneId.of("Asia/Seoul")).toInstant(); }
        LocalDateTime now() { return LocalDateTime.ofInstant(instant(), ZoneId.of("Asia/Seoul")); }
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId z) { return this; }
        volatile boolean ticking;
        private final java.util.concurrent.atomic.AtomicLong n = new java.util.concurrent.atomic.AtomicLong();
        /** 여섯 갈래 시험에서는 부를 때마다 0.001초씩 흐른다. 멈춘 시계로는 먼저와 나중을 가를 수 없다 */
        @Override public Instant instant() { return ticking ? at.plusMillis(n.incrementAndGet()) : at; }
    }

    @TestConfiguration
    static class Clocks {
        @Bean @Primary Moving movingSanctionClock() { Moving m = new Moving(); m.set(T0); return m; }
    }

    static final LocalDateTime T0 = LocalDateTime.of(2027, 1, 4, 9, 0);
    static final long M = 1;
    static final long[] ADMINS = {1, 7, 9};
    static final String[] TYPES = {"ORDER", "REVIEW", "ACCOUNT_SUSPENSION"};

    @Autowired JdbcTemplate jdbc;
    @Autowired SanctionService service;
    @Autowired SanctionMapper mapper;
    @Autowired SanctionGuard guard;
    @Autowired SanctionChecks checks;
    @Autowired Moving clock;

    @AfterEach
    void clean() {
        jdbc.update("DELETE h FROM SYS_STATUS_HIST h JOIN MBR_SANCTION s ON s.SANCTION_ID = h.TARGET_ROW_ID WHERE h.TARGET_TABLE_NM = 'MBR_SANCTION' AND s.MEMBER_ID = ?", M);
        jdbc.update("UPDATE MBR_SANCTION SET PREVIOUS_SANCTION_ID = NULL WHERE MEMBER_ID = ?", M);
        jdbc.update("DELETE FROM MBR_SANCTION WHERE MEMBER_ID = ?", M);
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'ACTIVE' WHERE MEMBER_ID = ?", M);
        clock.set(T0);
    }

    private static <T> T as(long admin, Supplier<T> c) { return ActorContext.callAs(Actor.admin(admin), c::get); }
    private String no() { return jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, M); }
    private String status() { return jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, M); }
    private Result ask(long admin, String type, LocalDateTime start, LocalDateTime end, Long prev) {
        return as(admin, () -> service.request(no(), new Request(type, "REVIEW_ABUSE", start, end, "운영 정책 위반", null, null, null, prev), admin));
    }

    // ------------------------------------------------------------------ 따로 만든 모형

    /** 제재 한 건. 모든 시각은 정시라 한 시간씩 센다 */
    static class S {
        long id; String type; LocalDateTime start, end, released; String state; long asker; Long approver, relAsker; Long prev;
        boolean severe() { return type.equals("ACCOUNT_SUSPENSION") || end == null; }
        boolean blocks(LocalDateTime t) {   // 시각 t에 막는가. 앞날도 지금 정해진 대로
            if (state.equals("PENDING") || state.equals("REJECTED")) return false;
            LocalDateTime e = released != null ? released : end;
            return !t.isBefore(start) && (e == null || t.isBefore(e));
        }
    }

    /** 이번 것을 넣으면 시작 90일 전부터 막는 시간이 720시간을 넘는가. 시간마다 하나씩 센다 */
    static boolean over(Collection<S> all, S n, S replaced) {
        if (n.end == null) return true;
        LocalDateTime last = n.end;
        for (S s : all) if (s.type.equals(n.type) && !s.state.equals("PENDING") && !s.state.equals("REJECTED")) {
            LocalDateTime e = s == replaced ? n.start : s.released != null ? s.released : s.end;
            if (e == null) return true;
            if (e.isAfter(last)) last = e;
        }
        int hours = 0;
        for (LocalDateTime t = n.start.minusDays(90); t.isBefore(last); t = t.plusHours(1)) {
            LocalDateTime at = t;
            boolean b = !at.isBefore(n.start) && at.isBefore(n.end);
            for (S s : all) if (!b && s.type.equals(n.type)) b = s == replaced ? s.blocks(at) && at.isBefore(n.start) : s.blocks(at);
            if (b) hours++;
        }
        return hours > 720;
    }

    @Test
    @DisplayName("[23] 걸기·바꾸기·승인·반려·풀기·해제 요청과 결정·시간 흐름을 700번 아무렇게나 해도: 승인이 필요한 때, 막히는 기능, 회원 상태가 따로 만든 모형과 같다")
    void randomWalk() {
        for (int seed = 1; seed <= 7; seed++) {
            clean();
            Random r = new Random(23_000 + seed);
            Map<Long, S> m = new TreeMap<>();
            for (int i = 0; i < 100; i++) {
                String at = "seed " + seed + " 단계 " + i;
                clock.set(clock.now().plusHours(1));   // 단계마다 한 시간. 같은 순간에 두 일이 생기지 않는다
                settle(m.values());
                LocalDateTime now = clock.now();
                long who = ADMINS[r.nextInt(3)];
                List<S> all = new ArrayList<>(m.values());
                S x = all.isEmpty() ? null : all.get(r.nextInt(all.size()));
                int op = r.nextInt(12);
                boolean liveX = x != null && x.state.equals("ACTIVE") && x.blocks(now);
                if (op <= 4) {                                                       // 걸기, 바꾸기
                    S n = new S();
                    n.type = TYPES[r.nextInt(10) < 5 ? 0 : r.nextInt(10) < 8 ? 1 : 2];
                    boolean change = op == 4 && x != null;
                    n.start = !change && r.nextInt(4) == 0 ? now.plusDays(1 + r.nextInt(60)) : now;
                    n.end = r.nextInt(12) == 0 ? null : n.start.plusHours(24L * (1 + r.nextInt(20)) + (r.nextInt(5) == 0 ? 1 : 0));
                    n.asker = who;
                    S prev = change ? x : null;
                    S waiting = null; Long link = null;
                    if (prev != null) { link = prev.id; for (boolean go = true; go; ) { go = false; for (S s : all) if (Objects.equals(s.prev, link)) { if (s.state.equals("REJECTED")) { link = s.id; go = true; } else waiting = s; break; } } }
                    boolean allowed = prev == null || (liveX && prev.relAsker == null && waiting == null);
                    boolean wait = n.severe() || (prev != null && prev.severe()) || over(all, n, prev);
                    Result res = null;
                    try { res = ask(who, n.type, n.start.equals(now) ? null : n.start, n.end, prev == null ? null : prev.id); } catch (BusinessException e) { assertThat(allowed).as(at + " 거절 " + e.getMessage()).isFalse(); }
                    if (res != null) {
                        assertThat(allowed).as(at + " 받아들임").isTrue();
                        assertThat(res.statusCd()).as(at + " " + n.type + " " + n.start + "~" + n.end).isEqualTo(wait ? "PENDING" : "ACTIVE");
                        n.id = res.sanctionId(); n.state = res.statusCd(); n.prev = link;
                        if (!wait && prev != null) { prev.state = "RELEASED"; prev.released = n.start; }
                        m.put(n.id, n);
                    }
                } else if (x == null) { continue; }
                else if (op == 5 || op == 6) {                                       // 승인
                    boolean ok = x.state.equals("PENDING") && x.asker != who && (x.end == null || x.end.isAfter(now));
                    if (attempt(at, ok, () -> as(who, () -> service.approve(x.id, ver(x.id), who)))) {
                        if (x.start.isBefore(now)) x.start = now;
                        x.state = "ACTIVE"; x.approver = who;
                        S o = x.prev == null ? null : m.get(x.prev);
                        while (o != null && o.state.equals("REJECTED") && o.prev != null) o = m.get(o.prev);
                        if (o != null && o.state.equals("ACTIVE") && o.blocks(x.start)) { o.state = "RELEASED"; o.released = x.start; o.relAsker = null; }
                    }
                } else if (op == 7) {                                                // 반려
                    if (attempt(at, x.state.equals("PENDING"), () -> as(who, () -> service.reject(x.id, ver(x.id))))) x.state = "REJECTED";
                } else if (op == 8) {                                                // 바로 풀기: 가벼운 것만, 끝나기 전
                    boolean ok = x.state.equals("ACTIVE") && !x.severe() && x.end.isAfter(now);
                    if (attempt(at, ok, () -> as(who, () -> service.release(x.id, "MISJUDGMENT", "잘못 봄", ver(x.id))))) { x.state = "RELEASED"; x.released = now; }
                } else if (op == 9) {                                                // 해제 요청
                    boolean chained = false; Long link = x.id;
                    for (boolean go = true; go; ) { go = false; for (S s : all) if (Objects.equals(s.prev, link)) { if (s.state.equals("REJECTED")) { link = s.id; go = true; } else chained = true; break; } }
                    boolean ok = x.state.equals("ACTIVE") && x.severe() && (x.end == null || x.end.isAfter(now)) && x.relAsker == null && !chained;
                    if (attempt(at, ok, () -> as(who, () -> service.requestRelease(x.id, "MISJUDGMENT", "잘못 봄", ver(x.id), who)))) x.relAsker = who;
                } else if (op == 10) {                                               // 해제의 승인이나 거절
                    boolean waiting = x.state.equals("ACTIVE") && x.relAsker != null, yes = r.nextBoolean();
                    boolean ok = waiting && (!yes || (x.relAsker != who && (x.end == null || x.end.isAfter(now))));
                    if (attempt(at, ok, () -> as(who, () -> yes ? service.approveRelease(x.id, ver(x.id), who) : service.rejectRelease(x.id, "근거 있음", ver(x.id))))) {
                        if (yes) { x.state = "RELEASED"; x.released = now; }
                        x.relAsker = null;
                    }
                } else {                                                             // 시간이 흐르고 정리 작업이 돈다
                    clock.set(now.plusHours(1 + r.nextInt(24 * 9)));
                    settle(m.values());
                }
                same(at, m.values());
            }
        }
    }

    private void settle(Collection<S> model) {
        for (long id : service.membersToSync(0, 100)) service.sync(id);
        for (S s : model) if (s.state.equals("ACTIVE") && s.end != null && !s.end.isAfter(clock.now())) { s.state = "ENDED"; s.relAsker = null; }
    }

    private long ver(long id) { return jdbc.queryForObject("SELECT ROW_VER FROM MBR_SANCTION WHERE SANCTION_ID = ?", Long.class, id); }

    private boolean attempt(String at, boolean ok, Supplier<?> c) {
        try { c.get(); assertThat(ok).as(at + " 되면 안 되는데 됨").isTrue(); return true; }
        catch (BusinessException e) { assertThat(ok).as(at + " 돼야 하는데 거절: " + e.getMessage()).isFalse(); return false; }
    }

    private void same(String at, Collection<S> model) {
        Map<Long, String> want = new TreeMap<>(), got = new TreeMap<>();
        for (S s : model) want.put(s.id, s.state + " " + s.start + " " + (s.state.equals("RELEASED") ? s.released : null));
        for (SanctionRow s : mapper.findByMember(M)) got.put(s.sanctionId, s.sanctionStatusCd + " " + s.sanctionStartAt + " " + s.releasedAt);
        assertThat(got).as(at).isEqualTo(want);
        LocalDateTime now = clock.now();
        Set<String> on = new TreeSet<>();
        for (S s : model) if (s.blocks(now)) on.add(s.type);
        for (String t : TYPES) {
            boolean denied = false;
            try { guard.require(M, SanctionRules.Type.valueOf(t)); } catch (BusinessException e) { denied = true; }
            assertThat(denied).as(at + " 막힘 " + t + " " + on).isEqualTo(on.contains(t) || on.contains("ACCOUNT_SUSPENSION"));
        }
        assertThat(status()).as(at + " 회원 상태").isEqualTo(on.contains("ACCOUNT_SUSPENSION") ? "SUSPENDED" : "ACTIVE");
        for (String rule : SanctionChecks.RULES) assertThat(checks.sample(rule, 5)).as(at + " 매일 검증 " + rule).isEmpty();
    }

    @Test
    @DisplayName("[23] 세 관리자가 걸기, 바꾸기, 승인, 풀기, 해제 요청과 승인, 정리 작업을 여섯 갈래로 함께 해도: 교착이 없고, 승인 없는 합계가 30일을 넘지 않고, 자기 승인이 없다 (12번)")
    void storm() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(6);
        clock.ticking = true;
        List<String> wrong = new ArrayList<>();
        try {
            for (int round = 0; round < 12; round++) {
                clean();
                String no = no();
                Queue<String> bad = new ConcurrentLinkedQueue<>();
                CyclicBarrier go = new CyclicBarrier(6);
                List<Future<?>> fs = new ArrayList<>();
                for (int t = 0; t < 6; t++) {
                    Random r = new Random(900L * round + t);
                    long who = ADMINS[t % 3];
                    fs.add(pool.submit(() -> {
                        go.await(10, TimeUnit.SECONDS);
                        for (int i = 0; i < 25; i++) {
                            try {
                                List<SanctionRow> all = mapper.findByMember(M);
                                SanctionRow x = all.isEmpty() ? null : all.get(r.nextInt(all.size()));
                                int op = r.nextInt(8);
                                LocalDateTime now = clock.now();
                                if (op <= 1 || x == null) ask(who, TYPES[r.nextInt(3)], r.nextInt(3) == 0 ? now.plusDays(r.nextInt(40)) : null, now.plusDays(41 + r.nextInt(12)), null);
                                else if (op == 2) ask(who, TYPES[r.nextInt(3)], null, now.plusDays(1 + r.nextInt(12)), x.sanctionId);
                                else if (op == 3) as(who, () -> service.approve(x.sanctionId, x.rowVer, who));
                                else if (op == 4) as(who, () -> service.release(x.sanctionId, "MISJUDGMENT", "잘못 봄", x.rowVer));
                                else if (op == 5) as(who, () -> service.requestRelease(x.sanctionId, "MISJUDGMENT", "잘못 봄", x.rowVer, who));
                                else if (op == 6) as(who, () -> service.approveRelease(x.sanctionId, x.rowVer, who));
                                else service.sync(M);
                            } catch (BusinessException | RowVersionConflictException e) { /* 거절은 정상 */ }
                            catch (PessimisticLockingFailureException e) { bad.add("교착: " + e.getMessage()); }
                            catch (RuntimeException e) { bad.add(e.toString()); }
                        }
                        return null;
                    }));
                }
                for (Future<?> f : fs) f.get(60, TimeUnit.SECONDS);
                assertThat(bad).as(round + "번째").isEmpty();
                // 정리 작업을 한 번 더 돌리기 전에 본다. 기간은 모두 하루 이상이라 이 사이에 시작하거나 끝나는 제재는 없다
                LocalDateTime end = clock.now();
                boolean should = mapper.findByMember(M).stream().anyMatch(s -> s.restrictionTypeCd.equals("ACCOUNT_SUSPENSION") && s.rule().effectiveAt(end));
                if (!status().equals(should ? "SUSPENDED" : "ACTIVE")) wrong.add(round + "번째: 유효한 전체 정지 " + should + ", 회원 상태 " + status());
                service.sync(M);
                boolean suspended = false;
                for (SanctionRow s : mapper.findByMember(M)) {
                    assertThat(s.approvedByAdminUserId == null || !s.approvedByAdminUserId.equals(s.requestedByAdminUserId)).isTrue();
                    assertThat(s.releaseApprovedByAdminUserId == null || !s.releaseApprovedByAdminUserId.equals(s.releaseRequestedByAdminUserId)).isTrue();
                    boolean severe = s.restrictionTypeCd.equals("ACCOUNT_SUSPENSION") || s.sanctionEndAt == null;
                    if (severe && s.sanctionStatusCd.equals("RELEASED")) assertThat(s.releaseApprovedByAdminUserId).as("중대한 제재를 푼 승인자").isNotNull();
                    if (severe && s.sanctionStatusCd.equals("ACTIVE")) suspended = suspended || (s.restrictionTypeCd.equals("ACCOUNT_SUSPENSION") && !s.sanctionStartAt.isAfter(clock.now()));
                }
                assertThat(status()).isEqualTo(suspended ? "SUSPENDED" : "ACTIVE");
                for (String rule : SanctionChecks.RULES) assertThat(checks.sample(rule, 5)).as(round + " " + rule).isEmpty();
            }
            assertThat(wrong).as("정지와 회원 상태가 어긋난 회차").isEmpty();
        } finally { clock.ticking = false; pool.shutdownNow(); }
    }

    @Autowired org.springframework.transaction.PlatformTransactionManager s23Tx;

    @Test
    @DisplayName("[23] 정리 작업이 회원 행을 기다리는 사이에 전체 정지가 승인되면, 기다리던 정리 작업이 그 정지를 풀지 않는다")
    void syncWaitingWhileSuspended() throws Exception {
        clean();
        long id = ask(ADMINS[0], "ACCOUNT_SUSPENSION", null, clock.now().plusDays(5), null).sanctionId();
        ExecutorService one = Executors.newSingleThreadExecutor();
        clock.ticking = true;
        try {
            Future<Integer> f = new org.springframework.transaction.support.TransactionTemplate(s23Tx).execute(t -> {
                jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ? FOR UPDATE", String.class, M);
                Future<Integer> g = one.submit(() -> service.sync(M));      // 시각을 읽고 회원 행을 기다린다
                try { Thread.sleep(1500); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                as(ADMINS[1], () -> service.approve(id, mapper.findByMember(M).getFirst().rowVer, ADMINS[1]));
                return g;
            });
            f.get(30, TimeUnit.SECONDS);
            assertThat(status()).isEqualTo("SUSPENDED");
        } finally { clock.ticking = false; one.shutdownNow(); }
    }
}
