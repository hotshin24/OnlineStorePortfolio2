package com.shop.payment.point;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.point.PointLedgerService.Accrual;
import com.shop.payment.point.PointLedgerService.AdminGrant;
import com.shop.payment.point.PointLedgerService.Clawback;
import com.shop.payment.point.PointLedgerService.Restored;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 적립금 원장. 원장 행이 없는 테스트 회원 둘로 실제 커밋하고, 끝나면 이번 행을 지운다. 시험이 끝날 때마다 건별 남은 금액이 원장과 맞는지 본다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PointLedgerServiceTest.FixedClock.class})
class PointLedgerServiceTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 6), NEXT_YEAR = LocalDate.of(2027, 12, 6);
    static final long ORDER = 990_001;
    static final java.util.Map<Long, Long> MERGED = new java.util.concurrent.ConcurrentHashMap<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(LocalDateTime.of(2026, 12, 6, 12, 0).atZone(kst).toInstant(), kst);
        }

        /** 병합 이력 대신: 옛 회원 → 남는 회원 */
        @Bean
        @Primary
        MemberMergeView merges() {
            return new MemberMergeView() {
                public java.util.Collection<Long> absorbedBy(long id) { return MERGED.entrySet().stream().filter(e -> e.getValue() == id).map(java.util.Map.Entry::getKey).toList(); }

                public long survivorOf(long id) { return MERGED.getOrDefault(id, id); }
            };
        }
    }

    @Autowired PointLedgerService points;
    @Autowired PointExpireBatchService batch;
    @Autowired PointExpiryNoticeBatchService notices;
    @Autowired MePointController view;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tm;
    @Autowired PointLedgerMapper ledger;
    @Autowired com.shop.common.code.PolicyValues policy;
    @Autowired org.springframework.beans.factory.ObjectProvider<MemberMergeView> merges;
    @Autowired java.time.Clock clock;
    long max, m, other;

    @BeforeEach
    void setUp() {
        max = jdbc.queryForObject("SELECT COALESCE(MAX(POINT_LEDGER_ID), 0) FROM PAY_POINT_LEDGER", Long.class);
        List<Long> free = jdbc.queryForList("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID NOT IN (SELECT MEMBER_ID FROM PAY_POINT_LEDGER) ORDER BY MEMBER_ID LIMIT 2", Long.class);
        m = free.get(0);
        other = free.get(1);
    }

    @AfterEach
    void cleanUp() {
        MERGED.clear();
        // 원래 적립 건 남은 금액 = 적립 금액 - 합계(차감 - 복원) (PYC-164 A)
        List<Long> wrong = jdbc.queryForList("""
                SELECT a.POINT_LEDGER_ID FROM PAY_POINT_LEDGER a LEFT JOIN (
                    SELECT j.ID, SUM(j.D - j.R) AS USED FROM PAY_POINT_LEDGER g, JSON_TABLE(g.POINT_DEDUCTION_JSON, '$[*]' COLUMNS (ID BIGINT PATH '$.accrualLedgerId', D BIGINT PATH '$.deductedAmt', R BIGINT PATH '$.restoredAmt')) j
                     WHERE g.POINT_LEDGER_STATUS_CD <> 'CANCELED' GROUP BY j.ID) u ON u.ID = a.POINT_LEDGER_ID
                 WHERE a.POINT_LEDGER_ID > ? AND a.POINT_LEDGER_STATUS_CD = 'CONFIRMED' AND a.REMAINING_AMT IS NOT NULL AND a.REMAINING_AMT <> a.POINT_AMT - COALESCE(u.USED, 0)""", Long.class, max);
        jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE POINT_LEDGER_ID > ? ORDER BY POINT_LEDGER_ID DESC", max);
        assertThat(wrong).as("남은 금액이 원장과 다른 적립 건").isEmpty();
    }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("예정 적립은 쓸 수 없고 확정해야 쓸 수 있다. 같은 키로 다시 불러도 한 번만 들어가고 금액이 달라도 앞 결과를 돌려준다")
    void scheduleAndConfirm() {
        long a = tx(() -> points.schedule(purchase("P1", 1_190)));
        assertThat(points.balance(m)).isZero();
        assertThat(tx(() -> points.schedule(purchase("P1", 1_500)))).isEqualTo(a);
        assertThat(tx(() -> points.confirm(a, NEXT_YEAR))).isTrue();
        assertThat(tx(() -> points.confirm(a, NEXT_YEAR.plusYears(1)))).isTrue();
        assertThat(points.balance(m)).isEqualTo(1_190);
        assertThat(jdbc.queryForObject("SELECT EXPIRES_DT FROM PAY_POINT_LEDGER WHERE POINT_LEDGER_ID = ?", LocalDate.class, a)).isEqualTo(NEXT_YEAR);
        assertThat(tx(() -> points.schedule(purchase("ZERO", 0)))).isNull();
    }

    @Test
    @DisplayName("일부만 취소하면 예정을 취소하고 줄인 금액으로 새 예정을 만든다. 같은 원인을 두 번 처리해도 한 번이고, 취소된 예정은 확정되지 않는다")
    void replaceScheduled() {
        long a = tx(() -> points.schedule(purchase("P2", 100)));
        long b = tx(() -> points.replaceScheduled(a, "T:P2:CLAIM_ITEM:5:1", 66));
        assertThat(tx(() -> points.replaceScheduled(a, "T:P2:CLAIM_ITEM:5:1", 66))).isEqualTo(b);
        assertThat(tx(() -> points.confirm(a, NEXT_YEAR))).isFalse();
        run(() -> points.cancelScheduled(b));
        run(() -> points.cancelScheduled(b));
        assertThat(tx(() -> points.confirm(b, NEXT_YEAR))).isFalse();
        assertThat(points.balance(m)).isZero();
    }

    @Test
    @DisplayName("기한이 이른 것부터 쓰고 종류별 금액을 알려 준다. 모자라면 409이고 아무것도 빠지지 않는다. 결제에 실패하면 그대로 돌아온다")
    void useEarliestFirst() {
        long late = grant("LATE", "PURCHASE", 3_000, NEXT_YEAR), soon = grant("SOON", "OTHER", 2_000, TODAY);
        code(() -> points.reserveUse(m, ORDER, 5_001), ErrorCode.POINT_NOT_ENOUGH);
        assertThat(points.balance(m)).isEqualTo(5_000);
        var u = tx(() -> points.reserveUse(m, ORDER, 2_500));
        assertThat(List.of(u.purchaseAmt(), u.otherAmt())).containsExactly(500L, 2_000L);
        assertThat(List.of(left(soon), left(late))).containsExactly(0L, 2_500L);
        assertThat(tx(() -> points.reserveUse(m, ORDER, 2_500))).as("응답을 못 받아 다시").isEqualTo(u);
        code(() -> points.reserveUse(m, ORDER, 2_000), ErrorCode.POINT_REQUEST_KEY_REUSED);
        run(() -> points.releaseUse(ORDER));
        run(() -> points.releaseUse(ORDER));
        assertThat(points.balance(m)).isEqualTo(5_000);
        assertThatThrownBy(() -> run(() -> points.confirmUse(ORDER))).as("풀린 뒤 늦은 승인").isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> tx(() -> points.reserveUse(m, ORDER, 2_500))).as("풀린 주문은 다시 쓰지 못함").isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("환불은 종류별로 원래 건에 되돌리고, 기한이 30일 안이면 30일 기한의 새 적립으로 준다. 나눠 환불해도 쓴 금액을 넘지 못하고, 같은 환불은 한 번이다")
    void restore() {
        long soon = grant("S", "OTHER", 2_000, TODAY.plusDays(5)), late = grant("L", "PURCHASE", 3_000, NEXT_YEAR);
        run(() -> { points.reserveUse(m, ORDER, 5_000); points.confirmUse(ORDER); points.confirmUse(ORDER); });
        assertThat(points.balance(m)).isZero();
        Restored r = tx(() -> points.restoreUse(m, ORDER, 81, null, 1_000, 500));
        assertThat(r).isEqualTo(new Restored(1_000, 500));
        assertThat(tx(() -> points.restoreUse(m, ORDER, 81, null, 1_000, 500))).isEqualTo(r);
        assertThat(List.of(left(soon), left(late))).containsExactly(0L, 1_000L);
        assertThat(jdbc.queryForObject("SELECT EXPIRES_DT FROM PAY_POINT_LEDGER WHERE LEDGER_KEY_VAL = ?", LocalDate.class, "REISSUE:81:" + soon)).isEqualTo(TODAY.plusDays(30));
        assertThatThrownBy(() -> tx(() -> points.restoreUse(m, ORDER, 82, null, 0, 1_501))).isInstanceOf(IllegalStateException.class);
        assertThat(tx(() -> points.restoreUse(m, ORDER, 83, null, 2_000, 1_500))).isEqualTo(new Restored(2_000, 1_500));
        assertThat(points.balance(m)).isEqualTo(5_000);
        assertThatThrownBy(() -> tx(() -> points.restoreUse(m, ORDER, 84, null, 1, 0))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("회수: 그 적립에서 먼저, 모자라면 다른 건에서, 그래도 모자라면 모자란 금액을 알려 준다. 거둬야 할 합계를 받으므로 나눠 거둬도 두 번 거두지 않고, 환불에서 뺀 것도 뺀다")
    void clawback() {
        long a = grant("A", "OTHER", 1_000, NEXT_YEAR), b = grant("B", "OTHER", 300, TODAY.plusDays(40));
        run(() -> { points.reserveUse(m, ORDER, 1_000); points.confirmUse(ORDER); });   // B 300과 A 700을 씀
        assertThat(List.of(left(a), left(b))).containsExactly(300L, 0L);
        long c = grant("C", "PURCHASE", 200, NEXT_YEAR);
        Clawback x = claw(a, "PHOTO:1", 400);
        assertThat(List.of(x.takenAmt(), x.shortageAmt())).containsExactly(400L, 0L);
        assertThat(List.of(left(a), left(c))).containsExactly(0L, 100L);
        assertThat(claw(a, "PHOTO:1", 400)).isEqualTo(x);
        assertThat(claw(a, "SAME_TOTAL", 400)).as("합계가 늘지 않았으면 원인이 달라도 거둘 것이 없다").isEqualTo(new Clawback(null, 0, 0));
        assertThat(points.previewClawbackTo(a, 1_000, 0, 250)).as("함께 되돌릴 250원까지").isEqualTo(new Clawback(null, 350, 250));
        assertThat(points.previewClawbackTo(a, 1_000, 0, 0)).isEqualTo(new Clawback(null, 100, 500));
        Clawback y = claw(a, "CLAIM_ITEM:9:1", 1_000);
        assertThat(List.of(y.takenAmt(), y.shortageAmt())).as("남은 600 가운데 100만 거둠").containsExactly(100L, 500L);
        assertThat(claw(a, "CLAIM_ITEM:9:1", 1_000)).as("같은 요청").isEqualTo(y);
        assertThat(claw(a, "PHOTO:1", 400)).as("앞 요청이 뒤늦게 다시 와도 처음 결과").isEqualTo(x);
        assertThat(tx(() -> points.clawbackTo(a, "RESTRICT:3", 1_000, 500, null, null))).as("환불에서 뺀 500까지 세면 거둘 것이 없음").isEqualTo(new Clawback(null, 0, 0));
        assertThat(points.balance(m)).isZero();
    }

    @Test
    @DisplayName("사진 삭제 때 환불에서 뺀 금액은 새 적립금이 생긴 뒤 상품평을 지워도 다시 거두지 않는다")
    void clawbackAfterRefundDeduction() {
        long a = grant("PHOTO", "OTHER", 500, TODAY.plusDays(1));
        run(() -> { points.reserveUse(m, ORDER, 400); points.confirmUse(ORDER); });
        lapse(a);
        assertThat(claw(a, "PHOTO", 200)).isEqualTo(new Clawback(null, 0, 100));

        long b = grant("NEW", "OTHER", 500, NEXT_YEAR);
        assertThat(points.previewClawbackTo(a, 500, 100, 0)).isEqualTo(new Clawback(null, 300, 0));
        assertThat(left(b)).isEqualTo(500);
        Clawback result = tx(() -> points.clawbackTo(a, "DELETED", 500, 100, null, null));
        assertThat(result.takenAmt()).isEqualTo(300);
        assertThat(result.shortageAmt()).isZero();
        assertThat(tx(() -> points.clawbackTo(a, "DELETED", 500, 100, null, null))).isEqualTo(result);
        assertThat(points.previewClawbackTo(a, 500, 100, 0)).isEqualTo(new Clawback(null, 0, 0));
        assertThat(left(b)).isEqualTo(200);
        assertThat(points.lapsed(b)).isZero();
    }

    @Test
    @DisplayName("한 푼도 거두지 못한 요청도 끝난 요청이다: 적립금이 생긴 뒤 같은 요청이 와도, 넷이 함께 와도 거두지 않고 처음 결과를 준다. 고객 내역과 거둔 합계에는 없고, 다른 요청은 전처럼 거둔다 (D23-66)")
    void nothingTakenIsDone() throws Exception {
        long a = grant("A", "OTHER", 500, NEXT_YEAR);
        run(() -> { points.reserveUse(m, ORDER, 500); points.confirmUse(ORDER); });
        int shown = ledger.findHistory(m, null, null, 50).size();
        assertThat(claw(a, "DELETED", 500)).isEqualTo(new Clawback(null, 0, 500));
        assertThat(ledger.findHistory(m, null, null, 50)).as("고객 내역에는 없다").hasSize(shown);
        long b = grant("B", "OTHER", 1_000, NEXT_YEAR);
        assertThat(claw(a, "DELETED", 500)).isEqualTo(new Clawback(null, 0, 500));
        for (Object r : together(4, k -> points.clawbackTo(a, "DELETED", 500, 0, null, null))) assertThat(r).isEqualTo(new Clawback(null, 0, 500));
        assertThat(left(b)).isEqualTo(1_000);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_POINT_LEDGER WHERE LEDGER_KEY_VAL = ?", Integer.class, "CLAWBACK:" + a + ":DELETED")).isOne();
        assertThat(points.previewClawbackTo(a, 500, 0, 0)).as("거둔 것으로 세지 않는다").isEqualTo(new Clawback(null, 500, 0));
        assertThat(claw(a, "OTHER_CAUSE", 500).takenAmt()).isEqualTo(500);
        assertThat(left(b)).isEqualTo(500);
    }

    @Test
    @DisplayName("PYC-256 B의 표 7줄: 받음, 씀, 사라짐, 남음마다 거두는 금액. 소멸 작업 전과 뒤가 같고 미리 본 것과 같으며, 사라진 금액은 모자란 금액이 아니다")
    void clawbackTable() {
        //            받음    씀   사라짐  합계   거둠
        long[][] rows = {{500, 500, 0, 500, 500}, {500, 200, 300, 500, 200}, {500, 200, 300, 100, 0}, {2_000, 500, 1_500, 1_500, 0}, {500, 0, 500, 500, 0}, {500, 0, 0, 500, 500}};
        for (boolean swept : new boolean[] {false, true}) for (int i = 0; i < rows.length; i++) {
            long[] w = rows[i];
            String k = "T" + swept + i;
            long own = grant(k + ":OWN", "OTHER", 3_000, NEXT_YEAR), a = grant(k, "OTHER", w[0], TODAY.plusDays(1)), order = ORDER + (swept ? 10 : 0) + i, before = points.balance(m);
            if (w[1] > 0) run(() -> { points.reserveUse(m, order, w[1]); points.confirmUse(order); });   // 기한이 이른 a에서
            assertThat(left(a)).isEqualTo(w[0] - w[1]);
            if (w[2] > 0) lapse(a);
            if (swept) run(() -> points.expire(m));
            assertThat(points.lapsed(a)).as(k).isEqualTo(w[2]);
            assertThat(points.previewClawbackTo(a, w[3], 0, 0)).as(k).isEqualTo(new Clawback(null, w[4], 0));
            Clawback x = claw(a, "R", w[3]);
            assertThat(List.of(x.takenAmt(), x.shortageAmt())).as(k).containsExactly(w[4], 0L);
            assertThat(points.balance(m)).as(k).isEqualTo(before - w[1] - w[2] - w[4]);
            assertThat(claw(a, "AGAIN", w[3])).as(k + " 두 번 거두지 않음").isEqualTo(new Clawback(null, 0, 0));
            jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = ? WHERE POINT_LEDGER_ID = ?", TODAY.minusDays(1), own);
            run(() -> points.expire(m));   // 다음 줄에 섞이지 않게
        }
        // 7번째 줄: 200원을 쓰고 300원이 남은 데서 100원을 거둔 뒤 200원이 사라짐
        grant("T7:OWN", "OTHER", 3_000, NEXT_YEAR);
        long a = grant("T7", "OTHER", 500, TODAY.plusDays(1));
        run(() -> { points.reserveUse(m, ORDER + 30, 200); points.confirmUse(ORDER + 30); });
        assertThat(claw(a, "PHOTO", 100).takenAmt()).isEqualTo(100);
        assertThat(left(a)).isEqualTo(200);
        lapse(a);
        run(() -> points.expire(m));
        assertThat(claw(a, "DELETED", 500).takenAmt()).isEqualTo(200);
        assertThat(points.balance(m)).isEqualTo(2_800);
        assertThat(jdbc.queryForObject("SELECT SUM(-POINT_AMT) FROM PAY_POINT_LEDGER WHERE ORIGINAL_POINT_LEDGER_ID = ? AND POINT_TRANSACTION_TYPE_CD IN ('ACCRUAL_CLAWBACK', 'EXPIRATION')", Long.class, a)).as("지급 건에서 거둔 것과 사라진 것을 따라갈 수 있다").isEqualTo(500);
    }

    @Test
    @DisplayName("환불, 결제 실패, 계정 합치기 뒤의 회수: 다시 준 건과 옮긴 건에서 먼저 거두고 그 소멸도 이어 센다. 소멸로 적고 바로 다시 준 것은 사라진 것이 아니다")
    void clawbackFollowsReissued() {
        long own = grant("OWN", "OTHER", 1_000, TODAY.plusDays(2)), a = grant("Y1", "OTHER", 500, TODAY.plusDays(1));
        run(() -> { points.reserveUse(m, ORDER, 500); points.confirmUse(ORDER); });
        lapse(a);
        assertThat(tx(() -> points.restoreUse(m, ORDER, 81, null, 0, 300))).isEqualTo(new Restored(0, 300));
        long again = jdbc.queryForObject("SELECT POINT_LEDGER_ID FROM PAY_POINT_LEDGER WHERE RESTORED_FROM_POINT_LEDGER_ID = ?", Long.class, a);
        assertThat(points.lapsed(a)).as("다시 준 300원은 살아 있고 200원은 썼다").isZero();
        assertThat(claw(a, "PHOTO", 100).takenAmt()).isEqualTo(100);
        assertThat(List.of(left(again), left(own))).as("기한이 더 이른 다른 적립금보다 이 지급 건에서 나온 것에서 먼저").containsExactly(200L, 1_000L);
        lapse(again);
        run(() -> points.expire(m));
        assertThat(points.lapsed(a)).isEqualTo(200);
        assertThat(claw(a, "DELETED", 500).takenAmt()).as("500 − 사라진 200 − 거둔 100").isEqualTo(200);
        assertThat(left(own)).isEqualTo(800);

        long b = grant("Y2", "OTHER", 400, TODAY.plusDays(1));   // 결제를 기다리는 사이 기한이 지나고 결제가 안 됨
        run(() -> points.reserveUse(m, ORDER + 1, 400));
        lapse(b);
        run(() -> points.releaseUse(ORDER + 1));
        assertThat(points.lapsed(b)).isZero();
        run(() -> points.move(m, other));
        jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = ? WHERE MEMBER_ID = ? AND REMAINING_AMT > 0", TODAY.minusDays(1), other);
        assertThat(points.lapsed(b)).as("다시 주고 옮긴 뒤 사라짐, 소멸 작업 전").isEqualTo(400);
        run(() -> points.expire(other));
        assertThat(points.lapsed(b)).isEqualTo(400);
        assertThat(claw(b, "DELETED", 400)).isEqualTo(new Clawback(null, 0, 0));
    }

    @Test
    @DisplayName("회수와 사용이 동시에, 회수와 소멸 작업이 동시에 와도 거둔 금액은 하나로 정해지고 잔액은 음수가 되지 않는다. 같은 요청 넷이 함께 와도 한 번이다")
    void clawbackTogether() throws Exception {
        for (int i = 0; i < 6; i++) {
            long a = grant("C" + i, "OTHER", 500, TODAY.plusDays(1)), order = ORDER + 50 + i;
            List<Object> r = together(2, k -> k == 0 ? points.clawbackTo(a, "DELETED", 500, 0, null, null) : points.reserveUse(m, order, 500));
            long taken = r.getFirst() instanceof Clawback c ? c.takenAmt() : -1;
            boolean used = r.get(1) instanceof PointLedgerService.Used;
            assertThat(taken).as("먼저 온 쪽이 500원을 가짐: " + r).isEqualTo(used ? 0 : 500);
            if (used) {
                assertThat(((Clawback) r.getFirst()).shortageAmt()).isEqualTo(500);
                run(() -> points.confirmUse(order));
            }
            assertThat(points.balance(m)).isZero();
        }
        for (int i = 0; i < 6; i++) {
            long own = grant("E" + i + ":OWN", "OTHER", 1_000, NEXT_YEAR), a = grant("E" + i, "OTHER", 500, TODAY.plusDays(1)), order = ORDER + 70 + i;
            run(() -> { points.reserveUse(m, order, 200); points.confirmUse(order); });
            lapse(a);
            List<Object> r = together(5, k -> k == 0 ? (Object) points.expire(m) : points.clawbackTo(a, "DELETED", 500, 0, null, null));
            assertThat(r.getFirst()).isEqualTo(300L);
            assertThat(r.subList(1, 5).stream().map(x -> ((Clawback) x).takenAmt() + ":" + ((Clawback) x).shortageAmt()).distinct()).as("소멸이 앞이든 뒤든 쓴 200원만").containsExactly("200:0");
            assertThat(left(own)).isEqualTo(800);
            jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = ? WHERE POINT_LEDGER_ID = ?", TODAY.minusDays(1), own);
            run(() -> points.expire(m));
        }
    }

    @Test
    @DisplayName("거두다 서버가 꺼지면 아무것도 남지 않고, 다시 켜서 같은 요청을 보내면 한 번만 거둔다. 저장된 뒤 응답을 못 받고 다시 보내도 같은 결과다")
    void clawbackAfterRestart() {
        long a = grant("Z", "OTHER", 500, NEXT_YEAR);
        assertThatThrownBy(() -> run(() -> { points.clawbackTo(a, "DELETED", 500, 0, null, null); throw new IllegalStateException("서버가 꺼짐"); })).hasMessage("서버가 꺼짐");
        assertThat(left(a)).isEqualTo(500);
        Clawback x = claw(a, "DELETED", 500);
        assertThat(x.takenAmt()).isEqualTo(500);
        grant("Z2", "OTHER", 700, NEXT_YEAR);
        PointLedgerService restarted = new PointLedgerService(ledger, policy, merges, clock);   // 기억하는 것이 없는 새 서버
        assertThat(tx(() -> restarted.clawbackTo(a, "DELETED", 500, 0, null, null))).isEqualTo(x);
        assertThat(points.balance(m)).isEqualTo(700);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_POINT_LEDGER WHERE ORIGINAL_POINT_LEDGER_ID = ? AND POINT_TRANSACTION_TYPE_CD = 'ACCRUAL_CLAWBACK'", Integer.class, a)).isEqualTo(1);
    }

    @Test
    @DisplayName("관리자 지급: 최근 30일에 승인 없이 준 합계가 5만 원이면 되고 1원만 넘어도 승인이 필요하다. 승인받은 것은 합계에서 빠지고, 같은 번호에 금액이 다르면 409")
    void adminGrant() {
        tx(() -> points.grantByAdmin(admin("G1", 30_000, 7, null)));
        tx(() -> points.grantByAdmin(admin("G2", 60_000, 7, 1L)));
        tx(() -> points.grantByAdmin(admin("G3", 20_000, 9, null)));
        BusinessException e = code(() -> points.grantByAdmin(admin("G4", 1, 12, null)), ErrorCode.POINT_APPROVAL_REQUIRED);
        assertThat(e.properties()).containsEntry("grantedAmt", 50_000L);
        code(() -> points.grantByAdmin(admin("G4", 1, 7, 7L)), ErrorCode.POINT_APPROVAL_REQUIRED);
        code(() -> points.grantByAdmin(admin("G1", 30_001, 7, null)), ErrorCode.POINT_REQUEST_KEY_REUSED);
        assertThat(points.balance(m)).isEqualTo(110_000);
    }

    // 근거: pay_content.py 12-5 C·12-3 A — 유효 건만 잔액, 지난 건 복원은 유예. 날짜 포함 경계의 직접 결정은 근거 없음(1번 확인 필요).
    @Test
    @DisplayName("소멸: 오늘까지인 건은 남고 어제까지인 건만 사라진다. 두 번 돌려도 한 번이다. 잡아 둔 사이 기한이 지난 건은 풀 때 30일을 더 준다")
    void expire() {
        long y = grant("Y", "OTHER", 700, NEXT_YEAR), t = grant("T", "OTHER", 300, NEXT_YEAR), z = grant("Z", "OTHER", 500, TODAY);
        run(() -> points.reserveUse(m, ORDER, 500));   // Z를 잡음
        jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = ? WHERE POINT_LEDGER_ID IN (?, ?)", TODAY.minusDays(1), y, z);
        jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = ? WHERE POINT_LEDGER_ID = ?", TODAY, t);
        assertThat(points.balance(m)).isEqualTo(300);
        assertThat(points.membersToExpire(0, 100)).contains(m);
        assertThat(tx(() -> points.expire(m))).isEqualTo(700);
        assertThat(tx(() -> points.expire(m))).isZero();
        run(() -> points.releaseUse(ORDER));
        assertThat(points.balance(m)).isEqualTo(800);
        assertThat(tx(() -> points.expire(m))).as("이미 지난 원래 건에 되돌려 사라지지 않음").isZero();
    }

    // C33-061: 기존 expire 시험에 없는 다음 날까지 포함해 현재 구현의 날짜 경계를 고정한다.
    @Test
    @DisplayName("소멸 날짜 경계: 기한 전날과 당일에는 쓸 수 있고 다음 날에만 한 번 소멸한다")
    void expiryDateBoundaries() {
        long yesterday = grant("BOUNDARY_YESTERDAY", "OTHER", 700, NEXT_YEAR);
        long today = grant("BOUNDARY_TODAY", "OTHER", 300, TODAY);
        long tomorrow = grant("BOUNDARY_TOMORROW", "OTHER", 500, TODAY.plusDays(1));
        lapse(yesterday);

        assertThat(ledger.findSpendable(m, TODAY)).extracting(r -> r.pointLedgerId)
                .containsExactly(today, tomorrow);
        assertThat(ledger.findExpired(m, TODAY)).extracting(r -> r.pointLedgerId)
                .containsExactly(yesterday);
        assertThat(points.balance(m)).isEqualTo(800);
        assertThat(tx(() -> points.expire(m))).isEqualTo(700);
        assertThat(List.of(left(yesterday), left(today), left(tomorrow))).containsExactly(0L, 300L, 500L);
        assertThat(points.balance(m)).isEqualTo(800);
        assertThat(tx(() -> points.expire(m))).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM PAY_POINT_LEDGER
                 WHERE MEMBER_ID = ? AND POINT_TRANSACTION_TYPE_CD = 'EXPIRATION'
                   AND ORIGINAL_POINT_LEDGER_ID = ? AND POINT_AMT = -700
                """, Long.class, m, yesterday)).isEqualTo(1L);
    }

    @Test
    @DisplayName("고객 조회: 쓸 수 있는 금액, 예정, 30일 안에 끝나는 금액이 따로 나오고 내역은 새 것부터 이어 본다. 다른 회원의 것과 지급 사유는 없다")
    void customerView() {
        grant("V1", "OTHER", 700, TODAY.plusDays(30));
        grant("V2", "PURCHASE", 1_000, TODAY.plusDays(31));
        tx(() -> points.schedule(purchase("V3", 90)));
        run(() -> points.reserveUse(m, ORDER, 100));
        var me = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("t").header("alg", "none").subject(String.valueOf(m)).build();
        assertThat(view.balance(me)).isEqualTo(new MePointController.Balance(1_600, 90, 600, TODAY.plusDays(30), true));
        var first = view.history(me, null, null, 3);
        assertThat(first.items().stream().map(PointLedgerMapper.HistoryLine::amt)).containsExactly(-100L, 90L, 1_000L);
        assertThat(view.history(me, null, first.nextCursor(), 3)).satisfies(h -> {
            assertThat(h.items()).hasSize(1).first().satisfies(l -> assertThat(l.toString()).contains("700").doesNotContain("시험,"));
            assertThat(h.nextCursor()).isNull();
        });
        assertThat(view.history(me, "USED", null, 10).items()).hasSize(1);
        assertThat(view.history(me, "EARNED", null, 10).items()).hasSize(3);
        code(() -> view.history(me, "X", null, 10), ErrorCode.INVALID_REQUEST);
        var he = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("t").header("alg", "none").subject(String.valueOf(other)).build();
        assertThat(view.balance(he)).isEqualTo(new MePointController.Balance(0, 0, 0, null, false));
    }

    @Test
    @DisplayName("구매 적립의 끝나는 날은 확정한 날부터 1년이 되는 달의 말일이고 행에 저장된다. 정책을 바꿔도 이미 준 것은 그대로다 (PYC-245 A)")
    void expiryDate() {
        long a = tx(() -> points.schedule(purchase("Y1", 1_190)));
        assertThat(tx(() -> points.confirm(a))).isTrue();
        LocalDate until = java.time.YearMonth.from(TODAY.plusYears(1)).atEndOfMonth();
        String sql = "SELECT EXPIRES_DT FROM PAY_POINT_LEDGER WHERE POINT_LEDGER_ID = ?";
        assertThat(jdbc.queryForObject(sql, LocalDate.class, a)).isEqualTo(until);
        assertThat(tx(() -> points.confirm(a))).as("두 번 확정해도 날짜는 처음 것").isTrue();
        assertThat(jdbc.queryForObject(sql, LocalDate.class, a)).isEqualTo(until);
    }

    @Test
    @DisplayName("쓰는 것과 사라지는 것이 동시에 와도 하나만 된다. 어제까지인 건은 쓸 수 없고, 소멸은 두 번 돌아도 한 번이다")
    void useAndExpireTogether() throws Exception {
        for (int i = 0; i < 5; i++) {
            long old = grant("Z" + i, "OTHER", 500, NEXT_YEAR);
            jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = ? WHERE POINT_LEDGER_ID = ?", TODAY.minusDays(1), old);
            int n = i;
            List<Object> r = together(4, k -> k < 2 ? (Object) points.expire(m) : points.reserveUse(m, ORDER + 2 * n + k - 2, 500));
            assertThat(r).filteredOn(x -> x == ErrorCode.POINT_NOT_ENOUGH).hasSize(2);
            assertThat(r).filteredOn(x -> x instanceof Long).containsExactlyInAnyOrder(500L, 0L);
            assertThat(points.balance(m)).isZero();
        }
    }

    @Test
    @DisplayName("탈퇴 소멸: 남은 금액을 다른 유형으로 없애고 예정은 취소한다. 여러 번 함께 불러도 한 행이고 원장의 합이 0이다. 결제를 기다리는 사용이 있으면 409 (PYC-244 B)")
    void forfeit() throws Exception {
        grant("F1", "PURCHASE", 700, NEXT_YEAR);
        long old = grant("F2", "OTHER", 300, NEXT_YEAR);
        jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = ? WHERE POINT_LEDGER_ID = ?", TODAY.minusDays(1), old);
        long plan = tx(() -> points.schedule(purchase("F3", 90)));
        run(() -> points.reserveUse(m, ORDER, 200));
        code(() -> points.forfeit(m), ErrorCode.POINT_IN_USE);
        run(() -> points.releaseUse(ORDER));
        assertThat(together(4, i -> points.forfeit(m))).containsExactlyInAnyOrder(700L, 0L, 0L, 0L);
        assertThat(jdbc.queryForList("SELECT POINT_AMT FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ? AND POINT_TRANSACTION_TYPE_CD = 'WITHDRAWAL_FORFEITURE'", Long.class, m)).containsExactly(-700L);
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(POINT_AMT), 0) FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ? AND POINT_LEDGER_STATUS_CD = 'CONFIRMED'", Long.class, m)).isZero();
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(REMAINING_AMT), 0) FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ?", Long.class, m)).isZero();
        assertThat(tx(() -> points.statusOf(plan))).isEqualTo("CANCELED");
    }

    @Test
    @DisplayName("탈퇴 소멸은 손해를 물어 준 보상을 남긴다. 기한을 늘려 다시 준 보상과 계정 합치기로 옮긴 보상도 보상이다 (적립금소멸-1 A)")
    void forfeitKeepsCompensation() {
        long comp = grant("K1", "OTHER", 300, NEXT_YEAR);
        jdbc.update("UPDATE PAY_POINT_LEDGER SET POINT_ACCRUAL_REASON_CD = 'CLAIM_COMPENSATION', CLAIM_ID = 1, ADJUSTMENT_REASON_CN = NULL, REQUESTED_BY_ADMIN_USER_ID = NULL, APPROVED_BY_ADMIN_USER_ID = NULL WHERE POINT_LEDGER_ID = ?", comp);
        run(() -> { points.reserveUse(m, ORDER, 100); points.confirmUse(ORDER); });
        jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = ? WHERE POINT_LEDGER_ID = ?", TODAY.plusDays(5), comp);
        assertThat(tx(() -> points.restoreUse(m, ORDER, 81, null, 0, 100))).as("기한이 가까워 새 적립으로").isEqualTo(new Restored(0, 100));
        grant("K2", "PURCHASE", 700, NEXT_YEAR);
        assertThat(tx(() -> points.move(m, other)).confirmedAmt()).isEqualTo(1_000);
        assertThat(tx(() -> points.forfeit(other))).isEqualTo(700L);
        assertThat(points.balance(other)).as("보상 200원과 다시 준 100원").isEqualTo(300);
        assertThat(tx(() -> points.forfeit(other))).isZero();
    }

    @Test
    @DisplayName("반품 배송비 (PYC-247 A): 구매 20,000원과 행사 18,000원을 되돌리며 2,000원을 빼면 행사에서 먼저 빠진다. 미리 본 금액과 같고, 두 번 와도 한 번이며, 되돌린 적립금 밖의 것은 건드리지 않는다")
    void returnFee() {
        long event = grant("R1", "OTHER", 18_000, TODAY.plusDays(90)), buy = grant("R2", "PURCHASE", 20_000, NEXT_YEAR), mine = grant("R3", "PURCHASE", 5_000, TODAY.plusYears(2));
        run(() -> { points.reserveUse(m, ORDER, 38_000); points.confirmUse(ORDER); });
        assertThat(points.previewReturnFee(m, ORDER, 20_000, 18_000, 2_000)).isEqualTo(2_000);
        var r = tx(() -> points.restoreUse(m, ORDER, 81, null, 20_000, 18_000, 2_000));
        assertThat(r).isEqualTo(new PointLedgerService.RestoredWithFee(38_000, 0, 2_000));
        assertThat(tx(() -> points.restoreUse(m, ORDER, 81, null, 20_000, 18_000, 2_000))).isEqualTo(r);
        assertThat(List.of(left(event), left(buy), left(mine))).containsExactly(16_000L, 20_000L, 5_000L);
        assertThat(jdbc.queryForObject("SELECT POINT_AMT FROM PAY_POINT_LEDGER WHERE LEDGER_KEY_VAL = 'RETURN_FEE:81'", Long.class)).isEqualTo(-2_000);
    }

    @Test
    @DisplayName("반품 배송비는 손해 배상에서 빼지 않는다. 손해 배상의 값이 생기기 전에 준 고객 보상도 빼지 않고, 뒤에 준 것에서는 뺀다. 모자라면 뺄 수 있는 만큼만")
    void returnFeeKeepsDamage() {
        long damage = grant("D1", "OTHER", 1_000, TODAY.plusDays(90)), old = grant("D2", "OTHER", 1_000, TODAY.plusDays(91)), good = grant("D3", "OTHER", 1_000, TODAY.plusDays(5));
        jdbc.update("UPDATE PAY_POINT_LEDGER SET POINT_ACCRUAL_REASON_CD = 'DAMAGE_COMPENSATION', CLAIM_ID = 1, ADJUSTMENT_REASON_CN = NULL, REQUESTED_BY_ADMIN_USER_ID = NULL, APPROVED_BY_ADMIN_USER_ID = NULL WHERE POINT_LEDGER_ID = ?", damage);
        jdbc.update("UPDATE PAY_POINT_LEDGER SET POINT_ACCRUAL_REASON_CD = 'CLAIM_COMPENSATION', CLAIM_ID = 1, ADJUSTMENT_REASON_CN = NULL, REQUESTED_BY_ADMIN_USER_ID = NULL, APPROVED_BY_ADMIN_USER_ID = NULL, CREATED_AT = '2026-01-01' WHERE POINT_LEDGER_ID = ?", old);
        jdbc.update("UPDATE PAY_POINT_LEDGER SET POINT_ACCRUAL_REASON_CD = 'CLAIM_COMPENSATION', CLAIM_ID = 1, ADJUSTMENT_REASON_CN = NULL, REQUESTED_BY_ADMIN_USER_ID = NULL, APPROVED_BY_ADMIN_USER_ID = NULL, CREATED_AT = '2030-01-01' WHERE POINT_LEDGER_ID = ?", good);
        run(() -> { points.reserveUse(m, ORDER, 3_000); points.confirmUse(ORDER); });
        assertThat(points.previewReturnFee(m, ORDER, 0, 3_000, 2_500)).isEqualTo(1_000);
        assertThat(tx(() -> points.restoreUse(m, ORDER, 81, null, 0, 3_000, 2_500))).as("기한이 가까운 건은 새로 주고 거기서 뺀다").isEqualTo(new PointLedgerService.RestoredWithFee(2_000, 1_000, 1_000));
        assertThat(List.of(left(damage), left(old), left(good))).containsExactly(1_000L, 1_000L, 0L);
        assertThat(points.balance(m)).isEqualTo(2_000);
    }

    @Test
    @DisplayName("소멸 예정 안내 (PYC-250 B): 30일 전과 7일 전에 날짜마다 한 건, 같은 날 두 번 돌아도 한 번. 그사이 쓴 만큼 줄고 다 썼으면 보내지 않는다. 10일 남은 것에 30일 전 안내를 보내지 않는다")
    void expiryNotice() {
        long run = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class), sent = jdbc.queryForObject("SELECT COALESCE(MAX(NOTIFICATION_SEND_ID), 0) FROM SYS_NOTIFICATION_SEND", Long.class);
        try {
            long week = grant("N1", "OTHER", 1_200, TODAY.plusDays(7)), month = grant("N2", "OTHER", 300, TODAY.plusDays(30));
            grant("N3", "OTHER", 50, TODAY.plusDays(30));
            grant("N4", "OTHER", 900, TODAY.plusDays(10));
            run(() -> points.reserveUse(m, ORDER, 200));   // 7일 남은 것부터 쓴다
            notices.notice();
            jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", run);
            notices.notice();
            assertThat(jdbc.queryForList("SELECT CONCAT(SEND_KEY_VAL, ' ', JSON_UNQUOTE(JSON_EXTRACT(TEMPLATE_VARIABLE_JSON, '$.\"소멸금액\"'))) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND MEMBER_ID = ? ORDER BY SEND_KEY_VAL", String.class, sent, m))
                    .containsExactlyInAnyOrder("PAY_POINT_EXPIRY_NOTICE:" + m + ":" + TODAY.plusDays(7) + ":7 1,000", "PAY_POINT_EXPIRY_NOTICE:" + m + ":" + TODAY.plusDays(30) + ":30 350");
            // 알릴 것으로 뽑힌 뒤 다 썼으면 보내지 않는다
            jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", sent);
            run(() -> points.reserveUse(m, ORDER + 1, points.balance(m)));
            assertThat(tx(() -> notices.request(new PointLedgerMapper.Expiring(m, TODAY.plusDays(7)), 7))).isEqualTo(com.shop.batch.BatchRunner.Outcome.SKIPPED);
            assertThat(week).isLessThan(month);
        } finally {
            jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", sent);
            jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", run);
        }
    }

    // 근거: pay_content.py 12-1 A·12-5 C — 소멸 원장과 잔액 재조회. 같은 날 재실행 건너뛰기의 직접 결정은 근거 없음(1번 확인 필요).
    @Test
    @DisplayName("소멸 배치: 기한이 지난 회원만 처리하고, 같은 날 두 번째는 건너뛴다")
    void expireBatch() {
        long run = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        try {
            long a = grant("B1", "OTHER", 700, NEXT_YEAR);
            grant("B2", "OTHER", 200, NEXT_YEAR);
            jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = ? WHERE POINT_LEDGER_ID = ?", TODAY.minusDays(1), a);
            batch.expire();
            batch.expire();
            assertThat(jdbc.queryForList("SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ? ORDER BY BATCH_RUN_ID", String.class, run)).first().isEqualTo("SUCCEEDED");
            assertThat(points.balance(m)).isEqualTo(200);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_POINT_LEDGER WHERE LEDGER_KEY_VAL = ?", Integer.class, "EXPIRE:" + a)).isEqualTo(1);
        } finally {
            jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", run);
        }
    }

    @Test
    @DisplayName("계정 합치기: 종류와 기한 그대로 옮기고 두 번 해도 한 번이다. 옛 계정은 0원이 된다")
    void move() {
        grant("M1", "PURCHASE", 1_000, NEXT_YEAR);
        grant("M2", "OTHER", 400, TODAY.plusDays(3));
        assertThat(tx(() -> points.move(m, other)).confirmedAmt()).isEqualTo(1_400);
        assertThat(tx(() -> points.move(m, other)).confirmedAmt()).isEqualTo(1_400);
        assertThat(List.of(points.balance(m), points.balance(other))).containsExactly(0L, 1_400L);
        var u = tx(() -> points.reserveUse(other, ORDER, 600));
        assertThat(List.of(u.purchaseAmt(), u.otherAmt())).containsExactly(200L, 400L);
    }

    @Test
    @DisplayName("결제를 기다리는 사용이 있으면 합칠 수 없다. 예정 적립은 회원만 바뀌어 확정하면 남는 회원의 돈이 된다. 옛 주문의 환불, 회수, 관리자 지급 한도도 남는 회원을 따라간다")
    void afterMerge() {
        long lot = grant("O", "OTHER", 40_000, NEXT_YEAR), plan = tx(() -> points.schedule(purchase("P9", 900)));
        tx(() -> points.grantByAdmin(admin("LIMIT", 45_000, 7, null)));
        run(() -> { points.reserveUse(m, ORDER, 1_000); points.reserveUse(m, ORDER + 1, 2_000); points.confirmUse(ORDER + 1); });
        long before = points.balance(m) + points.balance(other);
        code(() -> points.move(m, other), ErrorCode.POINT_IN_USE);
        run(() -> points.releaseUse(ORDER));
        long held = points.balance(m) + points.balance(other);
        assertThat(held).isEqualTo(before + 1_000);
        assertThat(tx(() -> points.move(m, other))).isEqualTo(new PointLedgerService.Moved(83_000, 1, 900));
        MERGED.put(m, other);
        assertThat(points.balance(m) + points.balance(other)).isEqualTo(held);
        assertThat(tx(() -> points.confirm(plan, NEXT_YEAR))).isTrue();
        assertThat(tx(() -> points.restoreUse(other, ORDER + 1, 91, null, 0, 2_000))).isEqualTo(new Restored(0, 2_000));
        assertThat(List.of(points.balance(m), points.balance(other))).containsExactly(0L, 85_900L);
        assertThat(jdbc.queryForObject("SELECT EXPIRES_DT FROM PAY_POINT_LEDGER WHERE LEDGER_KEY_VAL = ?", LocalDate.class, "REISSUE:91:" + lot)).as("원래 기한이 더 길면 그대로").isEqualTo(NEXT_YEAR);
        assertThat(tx(() -> points.clawbackTo(plan, "CLAIM_ITEM:1:1", 900, 0, null, null)).takenAmt()).isEqualTo(900);
        code(() -> points.grantByAdmin(new AdminGrant(other, "T:LIMIT2", 5_001, NEXT_YEAR, "보상", "보상", 9, null, null)), ErrorCode.POINT_APPROVAL_REQUIRED);
        assertThat(points.balance(other)).isEqualTo(85_000);
        // 옛 회원 번호로 온 적립도 남는 회원의 것이다. 합치기 전에 처리한 요청을 다시 불러도 한 번이다 (23번)
        assertThat(tx(() -> points.schedule(purchase("P9", 900)))).isEqualTo(plan);
        assertThat(grant("O", "OTHER", 40_000, NEXT_YEAR)).isEqualTo(lot);
        grant("AFTER", "OTHER", 300, NEXT_YEAR);
        code(() -> points.grantByAdmin(admin("LIMIT3", 5_001, 7, null)), ErrorCode.POINT_APPROVAL_REQUIRED);
        assertThat(List.of(points.balance(m), points.balance(other))).containsExactly(0L, 85_300L);
    }

    @Test
    @DisplayName("동시에: 1,000원으로 700원짜리 주문 둘을 함께 하면 하나만 된다. 같은 적립을 열 번 함께 넣어도 한 번이다")
    void concurrentUse() throws Exception {
        grant("K", "OTHER", 1_000, NEXT_YEAR);
        List<Object> r = together(2, i -> points.reserveUse(m, ORDER + i, 700));
        assertThat(r).containsOnlyOnce(ErrorCode.POINT_NOT_ENOUGH);
        assertThat(points.balance(m)).isEqualTo(300);
        assertThat(together(10, i -> points.schedule(purchase("SAME", 50))).stream().distinct().count()).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 회원의 두 주문을 동시에 취소해도 교착 없이 둘 다 되돌아온다. 재고보다 먼저 회원을 배타로 잡는 자리에서 부른다 (16번)")
    void cancelTwoOrdersTogether() throws Exception {
        grant("X", "OTHER", 10_000, NEXT_YEAR);
        for (int k = 0; k < 10; k++) {
            long a = ORDER + 10 + 2L * k;
            for (long o : List.of(a, a + 1)) run(() -> { points.reserveUse(m, o, 700); points.confirmUse(o); });
            java.util.concurrent.CyclicBarrier ready = new java.util.concurrent.CyclicBarrier(2);
            List<Object> r = together(2, i -> {
                ready.await();   // 두 트랜잭션이 모두 열린 뒤에
                points.lockMembers(java.util.Arrays.asList(m, null));
                return points.restoreUse(m, a + i, a + i, null, 0, 700);
            });
            assertThat(r).containsOnly(new Restored(700, 0));
        }
        assertThat(points.balance(m)).isEqualTo(10_000);
    }

    @Test
    @DisplayName("동시에 무작위로: 쓰기, 확정, 풀기, 환불, 회수, 적립이 뒤섞여도 교착이 없고 잔액은 음수가 되지 않으며 원장과 맞는다")
    void randomMix() throws Exception {
        List<Long> lots = new ArrayList<>();
        for (int i = 0; i < 6; i++) lots.add(grant("R" + i, i % 2 == 0 ? "PURCHASE" : "OTHER", 1_000, TODAY.plusDays(10 + 30L * i)));
        List<Object> r = together(8, t -> {
            Random x = new Random(28 + t);
            long order = ORDER + 100 + t;
            for (int k = 0; k < 6; k++) {
                long o = order * 10 + k, amt = 1 + x.nextInt(1_500);
                try {
                    var u = tx(() -> points.reserveUse(m, o, amt));
                    if (x.nextInt(3) == 0) run(() -> points.releaseUse(o));
                    else {
                        run(() -> points.confirmUse(o));
                        if (x.nextBoolean()) tx(() -> points.restoreUse(m, o, o, null, u.purchaseAmt() / 2, u.otherAmt()));
                    }
                } catch (BusinessException e) {
                    assertThat(e.code()).isEqualTo(ErrorCode.POINT_NOT_ENOUGH);
                }
                int kk = k;
                tx(() -> points.clawbackTo(lots.get(x.nextInt(6)), "MIX:" + t + ":" + kk, x.nextInt(300), 0, null, null));
                assertThat(points.balance(m)).isGreaterThanOrEqualTo(0);
            }
            return "OK";
        });
        assertThat(r).containsOnly("OK");
        long all = jdbc.queryForObject("SELECT SUM(POINT_AMT) FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ? AND POINT_LEDGER_STATUS_CD = 'CONFIRMED'", Long.class, m);
        assertThat(points.balance(m)).as("잔액 = 확정 원장 합계").isEqualTo(all);
        for (long lot : lots) assertThat(jdbc.queryForObject("SELECT COALESCE(-SUM(POINT_AMT), 0) FROM PAY_POINT_LEDGER WHERE ORIGINAL_POINT_LEDGER_ID = ? AND POINT_TRANSACTION_TYPE_CD = 'ACCRUAL_CLAWBACK'", Long.class, lot)).isLessThanOrEqualTo(1_000);
    }

    // ---------------------------------------------------------------- 도우미

    interface Step { Object run(int i) throws Exception; }

    private Accrual purchase(String key, long amt) { return new Accrual(m, "T:" + key, "PURCHASE", "PURCHASE", amt, "시험 적립", ORDER, 1L, null, null); }

    /** 바로 쓸 수 있는 적립. 구매가 아닌 것은 합계 기준에 걸리지 않게 승인받은 관리자 지급으로 */
    private long grant(String key, String kind, long amt, LocalDate until) {
        return "PURCHASE".equals(kind) ? tx(() -> points.grant(purchase(key, amt), until)) : tx(() -> points.grantByAdmin(new AdminGrant(m, "T:" + key, amt, until, "시험", "시험 적립", 7, 1L, null)));
    }

    private AdminGrant admin(String key, long amt, long by, Long approver) { return new AdminGrant(m, "T:" + key, amt, NEXT_YEAR, "배송 지연 보상", "보상", by, approver, null); }

    private Clawback claw(long id, String cause, long total) { return tx(() -> points.clawbackTo(id, cause, total, 0, null, null)); }

    /** 기한이 어제까지였던 것으로 */
    private void lapse(long id) { jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = ? WHERE POINT_LEDGER_ID = ?", TODAY.minusDays(1), id); }

    private long left(long id) { return jdbc.queryForObject("SELECT REMAINING_AMT FROM PAY_POINT_LEDGER WHERE POINT_LEDGER_ID = ?", Long.class, id); }

    private <T> T tx(Supplier<T> s) { return new TransactionTemplate(tm).execute(x -> s.get()); }

    private void run(Runnable r) { tx(() -> { r.run(); return null; }); }

    private BusinessException code(Supplier<?> s, ErrorCode c) {
        try {
            tx(s);
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(c);
            return e;
        }
        throw new AssertionError("거절되지 않음: " + c);
    }

    /** 함께 출발. 업무 거절은 코드로, 교착 같은 다른 예외는 그대로 던진다 */
    private List<Object> together(int n, Step s) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(n);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> fs = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int at = i;
                Callable<Object> c = () -> {
                    go.await();
                    try {
                        return n == 8 ? s.run(at) : new TransactionTemplate(tm).execute(x -> {
                            try {
                                return s.run(at);
                            } catch (RuntimeException e) {
                                throw e;
                            } catch (Exception e) {
                                throw new IllegalStateException(e);
                            }
                        });
                    } catch (BusinessException e) {
                        return e.code();
                    }
                };
                fs.add(ex.submit(c));
            }
            go.countDown();
            List<Object> out = new ArrayList<>();
            for (Future<Object> f : fs) out.add(f.get());
            return out;
        } finally {
            ex.shutdownNow();
        }
    }
}
