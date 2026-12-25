package com.shop.payment.deposit;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.payment.deposit.DepositLedgerService.*;
import com.shop.payment.point.MemberMergeView;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** 23번 독립 시험: 예치금 원장을 유형별 잔액만 적는 따로 만든 장부와 맞춰 본다. 계정이 합쳐졌는지는 DB의 커밋된 이동 행으로 안다. 합치지 않는 가지 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, DepositLedgerIndependentTest.Beans.class})
class DepositLedgerIndependentTest {

    static volatile long max;
    static final String[] SRC = {"CARD_LIKE", "OTHER", "CASH_LIKE"};   // 쓰는 차례. 되돌릴 때는 반대

    @TestConfiguration(proxyBeanMethods = false)
    static class Beans {
        @Bean @Primary MemberMergeView view(JdbcTemplate jdbc) {
            return new MemberMergeView() {
                public Collection<Long> absorbedBy(long id) { return List.of(); }
                public long survivorOf(long id) {
                    List<Long> to = jdbc.queryForList("SELECT CAST(SUBSTRING_INDEX(LEDGER_KEY_VAL, ':', -1) AS SIGNED) FROM PAY_DEPOSIT_LEDGER WHERE MEMBER_ID = ? AND DEPOSIT_LEDGER_ID > ? AND LEDGER_KEY_VAL REGEXP '^MOVE_OUT:[0-9]+:[0-9]+$'", Long.class, id, max);
                    return to.isEmpty() ? id : to.get(0);
                }
            };
        }
    }

    @Autowired DepositLedgerService deposits;
    @Autowired com.shop.batch.SumCheckMapper sums;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tm;
    long maxPayout, m, other;

    @BeforeEach
    void setUp() {
        max = one("SELECT COALESCE(MAX(DEPOSIT_LEDGER_ID), 0) FROM PAY_DEPOSIT_LEDGER");
        maxPayout = one("SELECT COALESCE(MAX(DEPOSIT_PAYOUT_REQUEST_ID), 0) FROM PAY_DEPOSIT_PAYOUT_REQUEST");
        List<Long> free = jdbc.queryForList("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID NOT IN (SELECT MEMBER_ID FROM PAY_DEPOSIT_LEDGER) ORDER BY MEMBER_ID LIMIT 2", Long.class);
        m = free.get(0);
        other = free.get(1);
    }

    @AfterEach
    void cleanUp() {
        List<String> daily = new ArrayList<>(sums.find("DEPOSIT_BALANCE_SUM", 0, Long.MAX_VALUE, null, 100));
        daily.addAll(sums.find("DEPOSIT_RESTORE_SUM", 0, Long.MAX_VALUE, null, 100));
        jdbc.update("DELETE FROM PAY_DEPOSIT_LEDGER WHERE DEPOSIT_LEDGER_ID > ? ORDER BY DEPOSIT_LEDGER_ID DESC", max);
        jdbc.update("DELETE FROM PAY_DEPOSIT_PAYOUT_REQUEST WHERE DEPOSIT_PAYOUT_REQUEST_ID > ?", maxPayout);
        assertThat(daily).as("매일 검증이 찾은 어긋남").isEmpty();
    }

    static class Use { long order; long[] used, back = new long[3]; boolean closed; long left() { return sum(used) - sum(back); } }
    static class Out { long id, amt; boolean canceled; }

    static long sum(long[] x) { return x[0] + x[1] + x[2]; }

    /** 카드성 → 기타 → 현금성 차례로 amt까지 뺀다 */
    static long[] take(long[] bal, long amt) {
        long[] t = new long[3];
        for (int i = 0; i < 3; i++) { t[i] = Math.min(amt, bal[i]); bal[i] -= t[i]; amt -= t[i]; }
        return t;
    }

    private long[] real(long member) {
        long[] r = new long[3];
        for (int i = 0; i < 3; i++) r[i] = one("SELECT COALESCE(SUM(REMAINING_AMT), 0) FROM PAY_DEPOSIT_LEDGER WHERE MEMBER_ID = ? AND DEPOSIT_SOURCE_TYPE_CD = ?", member, SRC[i]);
        return r;
    }

    @ParameterizedTest(name = "[23] 예치금 무작위 {0}")
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24})
    void walk(int seed) {
        Random r = new Random(seed * 104_729L);
        long me = m, order = 980_000_000L + seed * 1_000L, ref = order;
        long[] bal = new long[3];
        List<Use> uses = new ArrayList<>();
        List<Out> outs = new ArrayList<>();
        Map<String, Integer> did = new TreeMap<>();
        for (int step = 0; step < 70; step++) {
            String at = "seed " + seed + " 걸음 " + step + " ";
            int d = r.nextInt(100);
            long owner = me, asked = r.nextBoolean() ? m : me;   // 합친 뒤에도 옛 회원 번호로 부르는 처리가 있다
            if (d < 22) {
                int k = r.nextInt(3);
                long amt = 1 + r.nextInt(9_000), id = ++ref;
                Supplier<Long> s = k == 1 ? () -> deposits.creditByAdmin(new Adjustment(asked, "S23:A" + id, amt, "시험", "시험", 7, 1, null))
                        : () -> deposits.credit(new Credit(asked, "S23:R" + id, "REFUND_CREDIT", SRC[k], amt, "시험", null, id, null, null, null, null));
                Long a = tx(s);
                if (r.nextInt(3) == 0) assertThat(tx(s)).as(at + "같은 환불 다시").isEqualTo(a);
                bal[k] += amt;
                did.merge("입금", 1, Integer::sum);
            } else if (d < 42) {
                long amt = 1 + r.nextInt(12_000), o = ++order;
                String got = tried(() -> deposits.use(owner, o, amt));
                assertThat(got).as(at + "쓰기").isEqualTo(amt > sum(bal) ? "DEPOSIT_NOT_ENOUGH" : "OK");
                if (!"OK".equals(got)) { did.merge("모자람", 1, Integer::sum); continue; }
                Use u = new Use(); u.order = o; u.used = take(bal, amt); uses.add(u);
                did.merge("쓰기", 1, Integer::sum);
            } else if (d < 50) {
                if (uses.isEmpty()) continue;
                Use u = uses.get(r.nextInt(uses.size()));
                String got = tried(() -> { deposits.releaseUse(u.order); return 0; });
                boolean part = !u.closed && sum(u.back) > 0;
                assertThat(got).as(at + "주문 풀기").isEqualTo(part ? "IllegalStateException" : "OK");
                if (part || u.closed) continue;
                for (int i = 0; i < 3; i++) bal[i] += u.used[i];
                u.closed = true;
                did.merge("풀기", 1, Integer::sum);
            } else if (d < 72) {
                List<Use> open = uses.stream().filter(u -> !u.closed && u.left() > 0).toList();
                if (open.isEmpty()) continue;
                Use u = open.get(r.nextInt(open.size()));
                boolean over = r.nextInt(7) == 0;
                long amt = over ? u.left() + 1 : r.nextInt(4) == 0 ? u.left() : 1 + r.nextLong(u.left()), rq = ++ref;
                String got = tried(() -> deposits.restoreUse(u.order, rq, null, amt));
                assertThat(got).as(at + "환불").isEqualTo(over ? "IllegalStateException" : "OK");
                if (over) { did.merge("넘치는 환불", 1, Integer::sum); continue; }
                long left = amt;
                for (int i = 2; i >= 0; i--) { long t = Math.min(left, u.used[i] - u.back[i]); u.back[i] += t; bal[i] += t; left -= t; }
                if (r.nextInt(3) == 0) assertThat(tried(() -> deposits.restoreUse(u.order, rq, null, amt))).as(at + "같은 환불 다시").isEqualTo("OK");
                did.merge("환불", 1, Integer::sum);
            } else if (d < 82) {
                long amt = 1 + r.nextInt(8_000), p = payoutRow(owner, amt);
                String got = tried(() -> deposits.reservePayout(owner, p, amt));
                assertThat(got).as(at + "출금").isEqualTo(amt > bal[2] ? "DEPOSIT_NOT_ENOUGH" : "OK");
                if (!"OK".equals(got)) { did.merge("출금 모자람", 1, Integer::sum); continue; }
                bal[2] -= amt;
                Out o = new Out(); o.id = p; o.amt = amt; outs.add(o);
                did.merge("출금", 1, Integer::sum);
            } else if (d < 90) {
                if (outs.isEmpty()) continue;
                Out o = outs.get(r.nextInt(outs.size()));
                tx(() -> { deposits.cancelPayout(o.id); return 0; });
                if (!o.canceled) bal[2] += o.amt;
                o.canceled = true;
                did.merge("출금 취소", 1, Integer::sum);
            } else if (d < 97) {
                long amt = 1 + r.nextInt(9_000), id = ++ref, want = Math.min(amt, sum(bal));
                Recovered c = tx(() -> deposits.recoverOverRefund(asked, id, amt));
                take(bal, amt);
                assertThat(List.of(c.takenAmt(), c.shortageAmt())).as(at + "과다 환불 거두기").containsExactly(want, amt - want);
                if (want > 0) assertThat(tx(() -> deposits.recoverOverRefund(asked, id, amt))).as(at + "다시 거두기").isEqualTo(c);
                did.merge("거두기", 1, Integer::sum);
            } else if (me == m && step > 20 && sum(bal) > 0) {
                assertThat(tx(() -> deposits.move(m, other))).as(at + "합치기").isEqualTo(sum(bal));
                me = other;
                did.merge("합치기", 1, Integer::sum);
            } else continue;
            assertThat(real(me)).as(at + did).containsExactly(bal);
            assertThat(deposits.balance(me) + "/" + deposits.payoutable(me)).as(at).isEqualTo(sum(bal) + "/" + bal[2]);
            if (me != m) assertThat(real(m)).as(at + "옛 회원").containsExactly(0, 0, 0);
        }
        System.out.println("[23] 예치금 seed " + seed + " " + did + " 끝 " + Arrays.toString(bal));
    }

    @RepeatedTest(10)
    @DisplayName("[23] 계정 합치기와 환불 넷(둘은 같은 것), 출금 취소 둘, 늦은 환불 입금 둘(같은 것), 과다 환불 거두기, 남는 회원의 주문이 함께 오면: 돈이 사라지거나 두 번 생기지 않고 옛 회원은 0원, 교착 없음")
    void mergeMeetsAll() throws Exception {
        put("a", "CARD_LIKE", 15_000); put("b", "CASH_LIKE", 20_000);
        tx(() -> deposits.creditByAdmin(new Adjustment(m, "S23:c", 5_000, "시험", "시험", 7, 1, null)));
        tx(() -> deposits.use(m, 981_000_001L, 24_000));            // 카드 15,000 + 기타 5,000 + 현금 4,000
        long p = payoutRow(m, 6_000);
        tx(() -> deposits.reservePayout(m, p, 6_000));              // 현금 10,000이 남는다
        tx(() -> deposits.credit(new Credit(other, "S23:o", "REFUND_CREDIT", "CASH_LIKE", 1_000, "시험", null, 981_000_009L, null, null, null, null)));
        List<Supplier<Object>> work = new ArrayList<>();
        work.add(() -> deposits.move(m, other));
        for (long rq : new long[]{1, 2, 3, 3}) work.add(() -> deposits.restoreUse(981_000_001L, 981_000_100L + rq, null, 8_000));
        for (int i = 0; i < 2; i++) work.add(() -> { deposits.cancelPayout(p); return 0; });
        for (int i = 0; i < 2; i++) work.add(() -> deposits.credit(new Credit(m, "S23:late", "REFUND_CREDIT", "CASH_LIKE", 3_000, "시험", null, 981_000_010L, null, null, null, null)));
        work.add(() -> deposits.recoverOverRefund(m, 981_000_011L, 2_000));
        work.add(() -> deposits.use(other, 981_000_002L, 5_000));
        Collections.shuffle(work);
        ExecutorService ex = Executors.newFixedThreadPool(work.size());
        Map<String, Integer> seen = new TreeMap<>();
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<String>> fs = new ArrayList<>();
            for (Supplier<Object> s : work) fs.add(ex.submit(() -> {
                go.await();
                for (int i = 0; ; i++) {
                    String g = tried(s::get);
                    if (!"ROW_VERSION_CONFLICT".equals(g) || i > 8) return g + (i > 0 ? " (다시 " + i + ")" : "");
                }
            }));
            go.countDown();
            for (Future<String> f : fs) seen.merge(f.get(), 1, Integer::sum);
        } finally { ex.shutdownNow(); }
        System.out.println("[23] 합치기 겹침 " + seen);
        assertThat(seen.keySet()).allMatch(k -> k.startsWith("OK") || k.equals("DEPOSIT_NOT_ENOUGH"));
        boolean bought = one("SELECT COUNT(*) FROM PAY_DEPOSIT_LEDGER WHERE LEDGER_KEY_VAL = 'USE:981000002'") == 1;
        assertThat(real(m)).as("옛 회원").containsExactly(0, 0, 0);
        assertThat(sum(real(other))).isEqualTo(40_000 + 1_000 + 3_000 - 2_000 - (bought ? 5_000 : 0));
        assertThat(one("SELECT COUNT(*) FROM PAY_DEPOSIT_LEDGER WHERE ORIGINAL_DEPOSIT_LEDGER_ID IS NOT NULL AND DEPOSIT_TRANSACTION_TYPE_CD = 'USE_CANCEL' AND DEPOSIT_LEDGER_ID > " + max)).isEqualTo(3);
    }

    @Test
    @DisplayName("[23] 같은 환불 번호를 다른 회원 이름으로 다시 처리하면 앞사람의 입금을 자기 것으로 답하지 않는다")
    void sameKeyOtherMember() {
        put("x", "CASH_LIKE", 7_000);
        String got = tried(() -> deposits.credit(new Credit(other, "S23:x", "REFUND_CREDIT", "CASH_LIKE", 7_000, "시험", null, 1L, null, null, null, null)));
        assertThat(deposits.balance(other)).isZero();
        assertThat(got).as("거절해야 한다").isNotEqualTo("OK");
    }

    private void put(String k, String src, long amt) { tx(() -> deposits.credit(new Credit(m, "S23:" + k, "REFUND_CREDIT", src, amt, "시험", null, 981_000_500L + k.charAt(0), null, null, null, null))); }

    private long payoutRow(long member, long amt) {
        String key = "S23:" + UUID.randomUUID();
        jdbc.update("INSERT INTO PAY_DEPOSIT_PAYOUT_REQUEST (MEMBER_ID, PAYOUT_REQUEST_TYPE_CD, REQUEST_KEY_VAL, PAYOUT_STATUS_CD, PAYOUT_AMT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'CUSTOMER_REQUEST', ?, 'REQUESTED', ?, 'SYSTEM', 'TEST')", member, key, amt);
        return one("SELECT DEPOSIT_PAYOUT_REQUEST_ID FROM PAY_DEPOSIT_PAYOUT_REQUEST WHERE REQUEST_KEY_VAL = ?", key);
    }

    private long one(String sql, Object... a) { return jdbc.queryForObject(sql, Long.class, a); }

    private <T> T tx(Supplier<T> s) { return new TransactionTemplate(tm).execute(x -> s.get()); }

    /** 업무 거절은 코드로. 교착 같은 다른 예외는 그대로 던진다 */
    private String tried(Supplier<?> s) {
        try { tx(s); return "OK"; }
        catch (BusinessException e) { return e.code().name(); }
        catch (IllegalStateException e) { return "IllegalStateException"; }
    }
}
