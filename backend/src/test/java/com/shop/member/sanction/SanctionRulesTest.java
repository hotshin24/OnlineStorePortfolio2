package com.shop.member.sanction;

import com.shop.member.sanction.SanctionRules.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Random;

import static com.shop.member.sanction.SanctionRules.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SanctionRulesTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 12, 10, 9, 0);

    private static Sanction active(Type type, int from, Integer to) {
        return new Sanction(type, State.ACTIVE, T.plusDays(from), to == null ? null : T.plusDays(to));
    }

    @Test
    @DisplayName("시작 시각은 막고 끝 시각은 풀린다. 종료 배치가 늦어 상태가 적용이어도 풀린 것이다")
    void boundary() {
        Sanction s = active(Type.ORDER, 0, 7);
        assertThat(s.effectiveAt(T.minusNanos(1000))).isFalse();
        assertThat(s.effectiveAt(T)).isTrue();
        assertThat(s.effectiveAt(T.plusDays(7).minusNanos(1000))).isTrue();
        assertThat(s.effectiveAt(T.plusDays(7))).isFalse();
        assertThat(active(Type.ORDER, 0, null).effectiveAt(T.plusYears(10))).isTrue();
        assertThatThrownBy(() -> active(Type.ORDER, 0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("승인 대기·반려·조기 해제·종료는 막지 않는다")
    void onlyActive() {
        for (State st : State.values()) assertThat(new Sanction(Type.REVIEW, st, T, null).effectiveAt(T)).isEqualTo(st == State.ACTIVE);
    }

    @Test
    @DisplayName("같은 기능의 제재가 겹치면 하나를 풀어도 남은 제재로 막힌다")
    void overlap() {
        Sanction other = active(Type.PAYMENT, 0, 5);
        assertThat(restricted(List.of(new Sanction(Type.PAYMENT, State.RELEASED, T, null), other, active(Type.REVIEW, 1, 2)), T))
                .containsExactly(Type.PAYMENT);
        assertThat(restricted(List.of(other), T.plusDays(5))).isEmpty();
    }

    @Test
    @DisplayName("전체 정지와 무기한만 승인이 필요하다")
    void approval() {
        assertThat(needsApproval(Type.ACCOUNT_SUSPENSION, T.plusDays(1))).isTrue();
        assertThat(needsApproval(Type.REVIEW, null)).isTrue();
        assertThat(needsApproval(Type.REVIEW, T.plusDays(7))).isFalse();
    }

    @Test
    @DisplayName("적용 전 검사: 전체 정지는 다른 관리자의 승인, 회원에게 보일 사유는 언제나")
    void beforeActivation() {
        assertThat(problemsBeforeActivation(Type.ACCOUNT_SUSPENSION, T, 7L, null, "사유")).containsExactly(Problem.APPROVER_REQUIRED);
        assertThat(problemsBeforeActivation(Type.ACCOUNT_SUSPENSION, T, 1007L, 1007L, "사유")).containsExactly(Problem.APPROVER_IS_REQUESTER);
        assertThat(problemsBeforeActivation(Type.ACCOUNT_SUSPENSION, T, 7L, 9L, "사유")).isEmpty();
        assertThat(problemsBeforeActivation(Type.REVIEW, T, 7L, null, " ")).containsExactly(Problem.CUSTOMER_NOTICE_REQUIRED);
        assertThat(problemsBeforeActivation(Type.PAYMENT, T, null, null, "사유")).isEmpty();
    }

    @Test
    @DisplayName("승인이 늦으면 승인한 때부터 시작하고, 기간이 이미 끝났으면 적용하지 않는다")
    void lateApproval() {
        assertThat(startWhenApplied(T, T.plusDays(7), T.plusDays(2))).isEqualTo(T.plusDays(2));
        assertThat(startWhenApplied(T.plusDays(3), null, T)).isEqualTo(T.plusDays(3));
        assertThatThrownBy(() -> startWhenApplied(T, T.plusDays(7), T.plusDays(7))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("연장 5,000번: 이전 제재가 유효할 때 바꾸면 빈틈과 겹침이 없고, 끝난 뒤 승인하면 그 사이는 막지 않는다")
    void replacement() {
        Random r = new Random(16);
        int replaced = 0, late = 0;
        for (int n = 0; n < 5_000; n++) {
            Sanction old = active(Type.ORDER, 0, 1 + r.nextInt(10));
            LocalDateTime now = T.plusDays(r.nextInt(15));
            Sanction next = new Sanction(Type.ORDER, State.ACTIVE, startWhenApplied(T, T.plusDays(30), now), T.plusDays(30));
            LocalDateTime release = releaseForReplacement(old, next.start());
            for (int d = 0; d < 30; d++) {
                LocalDateTime at = T.plusDays(d);
                boolean byOld = release == null ? old.effectiveAt(at) : old.effectiveAt(at) && at.isBefore(release);
                boolean byNew = next.effectiveAt(at);
                assertThat(byOld && byNew).as("겹침").isFalse();
                if (release != null) assertThat(byOld || byNew).as("빈틈").isTrue();
                else if (!at.isBefore(old.end()) && at.isBefore(now)) assertThat(byOld || byNew).as("소급").isFalse();
            }
            if (release == null) late++; else replaced++;
        }
        assertThat(replaced).isPositive();
        assertThat(late).isPositive();
    }

    @Test
    @DisplayName("합계 30일: 딱 30일은 넘지 않고 1초라도 더하면 넘는다. 겹친 시간은 한 번, 90일보다 앞은 세지 않고, 앞으로 막을 시간도 더한다 (C-316 A)")
    void sum() {
        LocalDateTime t = LocalDateTime.of(2026, 12, 1, 0, 0);
        assertThat(over(t, 30)).isFalse();
        assertThat(SanctionRules.exceedsSum(java.util.List.of(), new SanctionRules.Span(t, t.plusDays(30).plusSeconds(1)))).isTrue();
        assertThat(over(t, 10, span(t, -40, -20))).isFalse();
        assertThat(over(t, 11, span(t, -40, -20))).isTrue();
        assertThat(over(t, 20, span(t, 0, 20), span(t, 5, 15), span(t, 10, 30))).as("겹치면 0~30일의 30일").isFalse();
        assertThat(over(t, 20, span(t, -100, -80))).as("90일 앞은 잘라 10일만").isFalse();
        assertThat(over(t, 21, span(t, -100, -80))).isTrue();
        assertThat(over(t, 20, span(t, 40, 51))).as("미리 걸어 둔 11일").isTrue();
        assertThat(over(t, 30, span(t, 5, -5))).as("시작하기 전에 푼 것은 막은 시간이 없다").isFalse();
        assertThat(SanctionRules.exceedsSum(java.util.List.of(), new SanctionRules.Span(t, null))).isTrue();
    }

    private static SanctionRules.Span span(LocalDateTime t, int from, int to) { return new SanctionRules.Span(t.plusDays(from), t.plusDays(to)); }
    private static boolean over(LocalDateTime t, int days, SanctionRules.Span... others) {
        return SanctionRules.exceedsSum(java.util.List.of(others), span(t, 0, days));
    }
}
