package com.shop.payment.point;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.payment.point.PointLedgerService.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** 23번 독립 시험: 적립금 원장을 따로 만든 장부와 맞춰 본다. 날짜가 흐르고 계정이 합쳐진다. 합치지 않는 가지 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PointLedgerIndependentTest.Beans.class})
class PointLedgerIndependentTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDate START = LocalDate.of(2026, 12, 6);
    static final Map<Long, Long> MERGED = new ConcurrentHashMap<>();
    static volatile LocalDate today = START;

    @TestConfiguration(proxyBeanMethods = false)
    static class Beans {
        @Bean @Primary Clock movingClock() {
            return new Clock() {
                public ZoneId getZone() { return KST; }
                public Clock withZone(ZoneId z) { return this; }
                public Instant instant() { return today.atTime(12, 0).atZone(KST).toInstant(); }
            };
        }
        @Bean @Primary MemberMergeView mergeView() {
            return new MemberMergeView() {
                public Collection<Long> absorbedBy(long id) { return MERGED.entrySet().stream().filter(e -> e.getValue() == id).map(Map.Entry::getKey).toList(); }
                public long survivorOf(long id) { return MERGED.getOrDefault(id, id); }
            };
        }
    }

    @Autowired PointLedgerService points;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tm;
    long max, m, other;

    @BeforeEach
    void setUp() {
        today = START;
        max = jdbc.queryForObject("SELECT COALESCE(MAX(POINT_LEDGER_ID), 0) FROM PAY_POINT_LEDGER", Long.class);
        List<Long> free = jdbc.queryForList("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID NOT IN (SELECT MEMBER_ID FROM PAY_POINT_LEDGER) ORDER BY MEMBER_ID LIMIT 2", Long.class);
        m = free.get(0);
        other = free.get(1);
    }

    @AfterEach
    void cleanUp() {
        MERGED.clear();
        today = START;
        jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE POINT_LEDGER_ID > ? ORDER BY POINT_LEDGER_ID DESC", max);
    }

    static class Lot { long id, owner, left; String kind; LocalDate until; Lot(long id, long owner, long left, String kind, LocalDate until) { this.id = id; this.owner = owner; this.left = left; this.kind = kind; this.until = until; } }
    static class Part { Lot lot; long used, back; Part(Lot l, long u) { lot = l; used = u; } }
    static class Use { long order; List<Part> parts = new ArrayList<>(); String st = "HELD"; }
    static class Given { long id, amt, taken; }

    final List<Lot> lots = new ArrayList<>();

    private List<Lot> live(long owner) {
        return lots.stream().filter(l -> l.owner == owner && l.left > 0 && !l.until.isBefore(today)).sorted(Comparator.comparing((Lot l) -> l.until).thenComparing(l -> l.id)).toList();
    }

    private List<Part> take(List<Lot> from, long amt) {
        List<Part> out = new ArrayList<>();
        for (Lot l : from) { long t = Math.min(amt, l.left); if (t > 0) { l.left -= t; amt -= t; out.add(new Part(l, t)); } }
        return out;
    }

    /** 새 원장 번호는 서버가 매긴다. 새로 준 행을 키로 찾아 장부에 같은 번호로 적는다 */
    private long idOf(String key) { return jdbc.queryForObject("SELECT POINT_LEDGER_ID FROM PAY_POINT_LEDGER WHERE LEDGER_KEY_VAL = ?", Long.class, key); }

    @ParameterizedTest(name = "[23] 적립금 무작위 {0}")
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24})
    void walk(int seed) {
        Random r = new Random(seed * 7_919L);
        long me = m, order = 900_000_000L + seed * 1_000L, refund = order;
        List<Use> uses = new ArrayList<>();
        List<Given> given = new ArrayList<>();
        Map<String, Integer> did = new TreeMap<>();
        for (int step = 0; step < 70; step++) {
            String at = "seed " + seed + " 걸음 " + step + " " + today + " ";
            int d = r.nextInt(100);
            long owner = me;
            if (d < 20) {
                long amt = 1 + r.nextInt(3_000);
                boolean buy = r.nextBoolean();
                LocalDate until = today.plusDays(r.nextInt(120));
                String key = "S23:" + seed + ":" + step;
                long id = buy ? tx(() -> points.grant(new Accrual(owner, key, "PURCHASE", "PURCHASE", amt, "시험", 1L, 1L, null, null), until))
                        : tx(() -> points.grantByAdmin(new AdminGrant(owner, key, amt, until, "시험", "시험", 7, 1L, null)));
                lots.add(new Lot(id, me, amt, buy ? "PURCHASE" : "OTHER", until));
                Given g = new Given(); g.id = id; g.amt = amt; given.add(g);
                did.merge("적립", 1, Integer::sum);
            } else if (d < 42) {
                long can = live(me).stream().mapToLong(l -> l.left).sum(), amt = 1 + r.nextInt(3_500), o = ++order;
                String got = tried(() -> points.reserveUse(owner, o, amt));
                assertThat(got).as(at + "쓰기").isEqualTo(amt > can ? "POINT_NOT_ENOUGH" : "OK");
                if ("OK".equals(got)) { Use u = new Use(); u.order = o; u.parts = take(live(me), amt); uses.add(u); did.merge("쓰기", 1, Integer::sum); }
            } else if (d < 58) {
                Use u = uses.stream().filter(x -> "HELD".equals(x.st)).findFirst().orElse(null);
                if (u == null) continue;
                if (r.nextInt(3) > 0) { run(() -> points.confirmUse(u.order)); u.st = "DONE"; did.merge("확정", 1, Integer::sum); }
                else {
                    run(() -> points.releaseUse(u.order));
                    u.st = "GONE";
                    long row = idOf("USE:" + u.order);
                    for (Part p : u.parts) {
                        if (!p.lot.until.isBefore(today)) p.lot.left += p.used;
                        else lots.add(new Lot(idOf("REISSUE:RELEASE:" + row + ":" + p.lot.id), me, p.used, p.lot.kind, today.plusDays(30)));
                    }
                    did.merge("풀기", 1, Integer::sum);
                }
            } else if (d < 76) {
                List<Use> done = uses.stream().filter(x -> "DONE".equals(x.st)).toList();
                if (done.isEmpty()) continue;
                Use u = done.get(r.nextInt(done.size()));
                long buyLeft = u.parts.stream().filter(p -> "PURCHASE".equals(p.lot.kind)).mapToLong(p -> p.used - p.back).sum(), etcLeft = u.parts.stream().filter(p -> !"PURCHASE".equals(p.lot.kind)).mapToLong(p -> p.used - p.back).sum();
                boolean over = r.nextInt(6) == 0;
                long a = over ? buyLeft + 1 : buyLeft == 0 ? 0 : r.nextLong(buyLeft + 1), b = etcLeft == 0 ? 0 : r.nextLong(etcLeft + 1), rq = ++refund, asked = r.nextBoolean() ? m : me;
                Restored[] x = new Restored[1];
                String got = tried(() -> x[0] = points.restoreUse(asked, u.order, rq, null, a, b));
                assertThat(got).as(at + "환불").isEqualTo(over ? "IllegalStateException" : "OK");
                if (over) { did.merge("넘치는 환불", 1, Integer::sum); continue; }
                long[] left = {a, b};
                long back = 0, renewed = 0;
                for (Part p : u.parts) {
                    int k = "PURCHASE".equals(p.lot.kind) ? 0 : 1;
                    long t = Math.min(left[k], p.used - p.back);
                    if (t == 0) continue;
                    left[k] -= t; p.back += t;
                    if (p.lot.owner == me && !p.lot.until.isBefore(today.plusDays(30))) { p.lot.left += t; back += t; }
                    else {
                        LocalDate until = p.lot.until.isAfter(today.plusDays(30)) ? p.lot.until : today.plusDays(30);
                        lots.add(new Lot(idOf("REISSUE:" + rq + ":" + p.lot.id), me, t, p.lot.kind, until)); renewed += t;
                    }
                }
                assertThat(x[0]).as(at + "환불 금액").isEqualTo(new Restored(back, renewed));
                if (r.nextInt(3) == 0) assertThat(tx(() -> points.restoreUse(asked, u.order, rq, null, a, b))).as("같은 환불 다시").isEqualTo(x[0]);
                did.merge("환불", 1, Integer::sum);
            } else if (d < 88) {
                if (given.isEmpty()) continue;
                Given g = given.get(r.nextInt(given.size()));
                long amt = r.nextInt((int) g.amt * 2), want = Math.min(amt, g.amt - g.taken);
                String cause = "S23:" + step;
                List<Lot> order2 = new ArrayList<>(live(me));
                order2.sort(Comparator.comparing(l -> l.id != g.id));
                long took = take(order2, want).stream().mapToLong(p -> p.used).sum();
                Clawback c = tx(() -> points.clawback(g.id, cause, amt, 0, null, null));
                assertThat(List.of(c.takenAmt(), c.shortageAmt())).as(at + "회수 " + amt).containsExactly(took, want - took);
                g.taken += took;
                did.merge("회수", 1, Integer::sum);
            } else if (d < 97 || !MERGED.isEmpty()) {
                today = today.plusDays(1 + r.nextInt(25));
                if (r.nextBoolean()) {
                    long gone = lots.stream().filter(l -> l.owner == owner && l.until.isBefore(today)).mapToLong(l -> l.left).sum();
                    assertThat(tx(() -> points.expire(owner))).as(at + "소멸").isEqualTo(gone);
                    lots.stream().filter(l -> l.owner == owner && l.until.isBefore(today)).forEach(l -> l.left = 0);
                    did.merge("소멸", 1, Integer::sum);
                }
            } else {
                boolean held = uses.stream().anyMatch(x -> "HELD".equals(x.st));
                List<Lot> old = live(m);
                String got = tried(() -> { Moved v = points.move(m, other); MERGED.put(m, other); return v; });
                assertThat(got).as(at + "합치기").isEqualTo(held ? "POINT_IN_USE" : "OK");
                if (held) continue;
                me = other;
                for (Lot l : old) { lots.add(new Lot(idOf("MOVE_IN:" + l.id), me, l.left, l.kind, l.until)); l.left = 0; }
                did.merge("합치기", 1, Integer::sum);
            }
            // 종류와 기한마다 남은 금액, 잔액, 원장 합계
            Map<String, Long> mine = new TreeMap<>(), real = new TreeMap<>();
            live(me).forEach(l -> mine.merge(l.kind + " " + l.until, l.left, Long::sum));
            jdbc.query("SELECT CONCAT(POINT_KIND_CD, ' ', EXPIRES_DT) k, SUM(REMAINING_AMT) s FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ? AND POINT_LEDGER_STATUS_CD = 'CONFIRMED' AND REMAINING_AMT > 0 AND EXPIRES_DT >= ? GROUP BY k",
                    rs -> { real.put(rs.getString(1), rs.getLong(2)); }, me, today);
            assertThat(real).as(at + did).isEqualTo(mine);
            assertThat(points.balance(me)).isEqualTo(mine.values().stream().mapToLong(Long::longValue).sum());
            for (long who : List.of(m, other)) assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(IF(POINT_LEDGER_STATUS_CD = 'CONFIRMED' OR POINT_LEDGER_STATUS_CD = 'SCHEDULED' AND POINT_TRANSACTION_TYPE_CD = 'USE', POINT_AMT, 0)) - SUM(COALESCE(REMAINING_AMT, 0)), 0) FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ?", Long.class, who))
                    .as(at + "원장 합계 = 남은 금액 (회원 " + who + ") " + did).isZero();
        }
        System.out.println("[23] 적립금 seed " + seed + " " + did);
    }

    // ---------------------------------------------------------------- 겹침

    @Test
    @DisplayName("[23] 한 주문의 환불 둘이 저마다 전액을 되돌리려 하면 하나만 된다. 반씩이면 둘 다 되고 합은 쓴 금액이다")
    void refundsTogether() throws Exception {
        for (int i = 0; i < 24; i++) {
            long o = 910_000_000L + i, amt = i % 2 == 0 ? 1_000 : 500;
            boolean soon = i % 4 < 2;
            long before = points.balance(m);
            grant("RT" + i, 1_000, today.plusDays(soon ? 5 : 100));
            run(() -> { points.reserveUse(m, o, 1_000); points.confirmUse(o); });
            List<String> r = both(() -> points.restoreUse(m, o, o * 10, null, 0, amt), () -> points.restoreUse(m, o, o * 10 + 1, null, 0, amt));
            if (i % 2 == 0) assertThat(r).containsExactlyInAnyOrder("OK", "IllegalStateException"); else assertThat(r).containsOnly("OK");
            assertThat(points.balance(m)).isEqualTo(before + 1_000);
        }
    }

    @Test
    @DisplayName("[23] 계정 합치기가 쓰기, 환불, 회수, 소멸과 겹쳐도 교착이 없고 두 계정의 합이 맞는다. 옛 계정에 돈이 남지 않는다")
    void mergeRaces() throws Exception {
        Map<String, Integer> seen = new TreeMap<>();
        for (int i = 0; i < 32; i++) {
            MERGED.clear();
            jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE POINT_LEDGER_ID > ? ORDER BY POINT_LEDGER_ID DESC", max);
            long o = 920_000_000L + i;
            long lot = grant("MR" + i, 2_000, today.plusDays(100));
            run(() -> { points.reserveUse(m, o, 700); points.confirmUse(o); });
            int k = i % 4;
            Supplier<?> job = k == 0 ? () -> points.reserveUse(m, o + 1_000, 300) : k == 1 ? () -> points.restoreUse(m, o, o, null, 0, 700)
                    : k == 2 ? () -> points.clawback(lot, "MERGE", 400, 0, null, null) : () -> points.expire(m);
            List<String> r = both(() -> { Moved v = points.move(m, other); MERGED.put(m, other); return v; }, job);
            seen.merge(List.of("쓰기", "환불", "회수", "소멸").get(k) + " " + r, 1, Integer::sum);
            boolean did = "OK".equals(r.get(1));
            assertThat(r.get(0)).isIn("OK", "POINT_IN_USE");
            assertThat(r.get(1)).isIn("OK", "ROW_VERSION_CONFLICT", "POINT_NOT_ENOUGH");
            long want = 1_300 + (did ? k == 0 ? -300 : k == 1 ? 700 : k == 2 ? -400 : 0 : 0);
            assertThat(points.balance(m) + points.balance(other)).as(r.toString()).isEqualTo(want);
            if ("OK".equals(r.get(0))) assertThat(points.balance(m)).as("옛 계정 " + r).isZero();
        }
        System.out.println("[23] 합치기 겹침 " + seen);
    }

    @Test
    @DisplayName("[23] 관리자 다섯이 같은 회원에게 15,000원씩 함께 주면 승인 없이 되는 것은 세 건(45,000원)뿐이다")
    void grantsTogether() throws Exception {
        for (int i = 0; i < 6; i++) {
            jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE POINT_LEDGER_ID > ? ORDER BY POINT_LEDGER_ID DESC", max);
            List<Supplier<?>> jobs = new ArrayList<>();
            for (int a = 0; a < 5; a++) { String key = "S23G:" + i + ":" + a; long by = List.of(1L, 3L, 7L, 9L, 21L).get(a); jobs.add(() -> points.grantByAdmin(new AdminGrant(m, key, 15_000, today.plusDays(90), "보상", "보상", by, null, null))); }
            assertThat(all(jobs).stream().filter("OK"::equals).count()).isEqualTo(3);
            assertThat(points.balance(m)).isEqualTo(45_000);
        }
    }

    @Test
    @DisplayName("[23] 합친 뒤 옛 회원 번호로 온 처리(보상 적립, 예정 적립의 재시도)의 돈이 남는 회원에게 간다")
    void oldNumberAfterMerge() {
        Accrual plan = new Accrual(m, "S23:OLD", "PURCHASE", "PURCHASE", 900, "구매 적립", 1L, 1L, null, null);
        tx(() -> points.schedule(plan));
        run(() -> { points.move(m, other); MERGED.put(m, other); });
        List<String> wrong = new ArrayList<>();
        String again = tried(() -> points.schedule(plan));
        if (!"OK".equals(again)) wrong.add("같은 예정 적립을 다시 부르면 " + again);
        tx(() -> points.grant(new Accrual(m, "S23:NEW", "PURCHASE", "PURCHASE", 500, "옛 주문의 적립", 1L, 1L, null, null), today.plusDays(90)));
        if (points.balance(m) != 0) wrong.add("옛 계정에 " + points.balance(m) + "원이 들어가 아무도 쓰지 못함");
        assertThat(wrong).isEmpty();
    }

    // ---------------------------------------------------------------- 도우미

    private long grant(String key, long amt, LocalDate until) { return tx(() -> points.grantByAdmin(new AdminGrant(m, "S23:" + key, amt, until, "시험", "시험", 7, 1L, null))); }

    private <T> T tx(Supplier<T> s) { return new TransactionTemplate(tm).execute(x -> s.get()); }

    private void run(Runnable r) { tx(() -> { r.run(); return null; }); }

    /** 업무 거절은 코드, 약속을 어긴 호출은 IllegalStateException. 교착 같은 것은 그대로 던진다 */
    private String tried(Supplier<?> s) {
        try { tx(s); return "OK"; } catch (BusinessException e) { return e.code().name(); } catch (IllegalStateException e) { return "IllegalStateException"; }
    }

    private List<String> both(Supplier<?> a, Supplier<?> b) throws Exception { return all(List.of(a, b)); }

    private List<String> all(List<Supplier<?>> jobs) throws Exception {
        CyclicBarrier go = new CyclicBarrier(jobs.size());
        try (ExecutorService ex = Executors.newFixedThreadPool(jobs.size())) {
            List<Future<String>> fs = jobs.stream().map(j -> ex.submit(() -> { go.await(); return tried(j); })).toList();
            List<String> out = new ArrayList<>();
            for (Future<String> f : fs) out.add(f.get(60, TimeUnit.SECONDS));
            return out;
        }
    }
}
