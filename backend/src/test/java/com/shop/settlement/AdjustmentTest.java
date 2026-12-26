package com.shop.settlement;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.settlement.AdjustmentRows.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 손실·조정의 요청과 승인 (IM-1603 A). 실제로 커밋하고 끝나면 이번에 넣은 행만 지운다. 정산 달은 아무도 쓰지 않는 2031년을 쓴다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class AdjustmentTest {

    static final long STAFF = 1, APPROVER = 3;
    static final List<String> BOTH = List.of("SCM_SETTLEMENT_ADJUSTMENT:WRITE", "SCM_SETTLEMENT_ADJUSTMENT:APPROVE");

    @Autowired AdjustmentService service;
    @Autowired AdjustmentLedger ledger;
    @Autowired SettlementQueryService settlement;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    long run;
    String account, counter, file;

    @BeforeEach
    void rows() {
        jdbc.update("INSERT INTO SCM_SETTLEMENT_MONTHLY_CLOSING (CLOSING_YM, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('203110', 'SYSTEM', 'ADJTEST')");
        account = service.options().accounts().getFirst().accountCd;
        counter = service.options().accounts().get(1).accountCd;
        // 근거: C34-050 — 정상 증빙 준비는 머리글뿐인 가짜 대신 쪽·본문·교차 참조가 있는 공용 PDF를 쓴다.
        file = service.upload(STAFF, com.shop.EvidencePdfTestConfiguration.document());
        assertThat(service.options().openYm()).as("시험 자료에 다른 열린 달이 없어야 함").isEqualTo("2031-10");
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM SCM_SETTLEMENT_ADJUSTMENT_REQUEST WHERE ADJUSTMENT_YM = '203110'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE ADJUSTMENT_YM = '203110' AND CORRECTION_YN = 'Y'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE ADJUSTMENT_YM = '203110'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE CREATED_BY = 'ADJTEST'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_RECONCILIATION_RUN WHERE CREATED_BY = 'ADJTEST'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CREATED_BY = 'ADJTEST'");
    }

    static <T> T as(long admin, Supplier<T> work) { return ActorContext.callAs(Actor.admin(admin), work); }

    Input input(UUID key, String type, long amt, String original, Long difference) {
        return new Input(key, type, amt, original, account, counter, difference, LocalDateTime.of(2026, 11, 3, 10, 0), "11월 택배비 누락", difference == null ? List.of(file) : null);
    }

    @Test
    @DisplayName("과다 환불의 상대 계정은 입력과 무관하게 기준의 미수금으로 요청과 원장에 함께 남긴다")
    void policyPair() {
        Input in = new Input(UUID.randomUUID(), "REFUND_OVERPAYMENT_LOSS", 100, "2031-10", "LOSS", "INVENTORY", null,
                LocalDateTime.of(2026, 11, 3, 10, 0), "과다 환불", List.of(file));
        long id = as(STAFF, () -> service.request(STAFF, in));
        long posted = approve(id);
        assertThat(jdbc.queryForObject("SELECT COUNTER_ACCOUNT_CD FROM SCM_SETTLEMENT_ADJUSTMENT_REQUEST WHERE ADJUSTMENT_REQUEST_ID = ?", String.class, id)).isEqualTo("RECEIVABLE");
        assertThat(jdbc.queryForObject("SELECT COUNTER_ACCOUNT_CD FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE ADJUSTMENT_LEDGER_ID = ?", String.class, posted)).isEqualTo("RECEIVABLE");
        assertCode(() -> ledger.counter("NO_PAIR", "LOSS", "INVENTORY"), ErrorCode.SETTLEMENT_STATE);
        assertCode(() -> ledger.counter("OTHER", "LOSS", "LOSS"), ErrorCode.SETTLEMENT_INVALID);
    }

    long request(long amt) { return as(STAFF, () -> service.request(STAFF, input(UUID.randomUUID(), "OTHER", amt, "2031-10", null))); }

    long approve(long id) { return as(APPROVER, () -> service.approve(id, APPROVER, 0, null)); }

    long difference() {
        jdbc.update("INSERT INTO SCM_SETTLEMENT_RECONCILIATION_RUN (RECONCILIATION_KIND_CD, PERIOD_START_DT, PERIOD_END_DT, SETTLEMENT_RUN_STATUS_CD, STARTED_AT, FINISHED_AT, EXECUTED_BY_ADMIN_USER_ID,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('PG_FEE', '2031-10-01', '2031-10-31', 'COMPLETED', NOW(6), NOW(6), 1, 'SYSTEM', 'ADJTEST')");
        run = jdbc.queryForObject("SELECT MAX(SETTLEMENT_RUN_ID) FROM SCM_SETTLEMENT_RECONCILIATION_RUN", Long.class);
        jdbc.update("INSERT INTO SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE (SETTLEMENT_RUN_ID, LAST_SETTLEMENT_RUN_ID, DIFFERENCE_TYPE_CD, DIFFERENCE_AMT, DIFFERENCE_KEY_VAL, FIRST_DETECTED_AT, LAST_DETECTED_AT,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, 'AMOUNT_MISMATCH', 300, 'ADJTEST:1', NOW(6), NOW(6), 'SYSTEM', 'ADJTEST')", run, run);
        return jdbc.queryForObject("SELECT MAX(RECONCILIATION_DIFFERENCE_ID) FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE", Long.class);
    }

    int ledgers() { return jdbc.queryForObject("SELECT COUNT(*) FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE ADJUSTMENT_YM = '203110'", Integer.class); }

    String status(long id) { return jdbc.queryForObject("SELECT ADJUSTMENT_REQUEST_STATUS_CD FROM SCM_SETTLEMENT_ADJUSTMENT_REQUEST WHERE ADJUSTMENT_REQUEST_ID = ?", String.class, id); }

    @Test
    @DisplayName("요청만으로는 원장에 없고, 다른 사람이 승인한 트랜잭션에서 한 줄이 생김")
    void requestThenApprove() {
        long id = request(300000);
        assertThat(ledgers()).isZero();
        View waiting = service.one(id, APPROVER, BOTH);
        assertThat(waiting.actions).containsEntry("approve", null).containsEntry("reject", null).doesNotContainKey("withdraw");
        assertThat(waiting.adjustmentRequestNo).matches("AR[0-9]{4}-[0-9]{4}");
        assertThat(waiting.evidenceCnt).isEqualTo(1);
        long line = approve(id);
        assertThat(jdbc.queryForMap("SELECT ADJUSTMENT_AMT, REQUESTED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, ADJUSTMENT_YM FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE ADJUSTMENT_LEDGER_ID = ?", line)
                .values()).extracting(String::valueOf).containsExactly("300000", "1", "3", "203110");
        assertThat(status(id)).isEqualTo("APPROVED");
        assertCode(() -> as(APPROVER, () -> service.approve(id, APPROVER, 1, null)), ErrorCode.SETTLEMENT_STATE);
        assertThat(ledgers()).isEqualTo(1);
        assertThat(service.ledger("2031-10", null, 1, 50)).satisfies(p -> {
            assertThat(p.totalCnt() + "/" + p.totalAmt()).isEqualTo("1/300000");
            assertThat(p.items()).singleElement().satisfies(l -> {
                assertThat(List.of(l.adjustmentLedgerId, l.adjustmentRequestId)).containsExactly(line, id);
                assertThat(l.adjustmentYm + l.correctedYn).isEqualTo("2031-10N");
                assertThat(l.adjustmentTypeNm).isNotEqualTo(l.adjustmentTypeCd).isNotNull();
            });
        });
        assertThat(service.ledger("2031-10", "BULK_SALE", 1, 50).items()).isEmpty();
        assertThat(service.evidence(id, 1).bytes()).startsWith("%PDF".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    @DisplayName("올린 사람은 승인도 반려도 못 하고 거두기만 함. 남은 남의 요청을 거두지 못함")
    void noSelfDecision() {
        long id = request(1000);
        assertCode(() -> as(STAFF, () -> service.approve(id, STAFF, 0, null)), ErrorCode.SETTLEMENT_STATE);
        assertCode(() -> as(STAFF, () -> { service.reject(id, STAFF, 0, "x"); return null; }), ErrorCode.SETTLEMENT_STATE);
        assertCode(() -> as(APPROVER, () -> { service.withdraw(id, APPROVER, 0, "x"); return null; }), ErrorCode.SETTLEMENT_STATE);
        assertCode(() -> as(APPROVER, () -> { service.reject(id, APPROVER, 0, " "); return null; }), ErrorCode.SETTLEMENT_INVALID);
        as(STAFF, () -> { service.withdraw(id, STAFF, 0, "금액을 잘못 적음"); return null; });
        assertThat(status(id)).isEqualTo("WITHDRAWN");
        assertThat(ledgers()).isZero();
        assertThat(service.one(id, STAFF, BOTH).decisionReasonCn).isEqualTo("금액을 잘못 적음");
    }

    @Test
    @DisplayName("두 승인자가 같은 때 눌러도 원장은 한 줄")
    void twoApprovers() throws Exception {
        long id = request(5000);
        CountDownLatch go = new CountDownLatch(1);
        int ok = 0;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Long>> f = List.of(3L, 7L).stream().map(a -> pool.submit((Callable<Long>) () -> { go.await(); return as(a, () -> service.approve(id, a, 0, null)); })).toList();
            go.countDown();
            for (Future<Long> x : f) {
                try {
                    x.get(20, TimeUnit.SECONDS);
                    ok++;
                } catch (java.util.concurrent.ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOfAny(RowVersionConflictException.class, BusinessException.class);
                }
            }
        }
        assertThat(ok).isEqualTo(1);
        assertThat(ledgers()).isEqualTo(1);
    }

    @Test
    @DisplayName("승인하는 동안 그 달을 가마감할 수 없고, 가마감한 뒤에는 승인할 수 없음")
    void closedMonth() throws Exception {
        long id = request(7000);
        CountDownLatch posted = new CountDownLatch(1), finish = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<?> approving = pool.submit(() -> tx.executeWithoutResult(t -> { approve(id); posted.countDown(); await(finish); }));
            assertThat(posted.await(20, TimeUnit.SECONDS)).isTrue();
            Future<Integer> closing = pool.submit(() -> jdbc.update("UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET SETTLEMENT_CLOSING_STATUS_CD = 'PRE_CLOSED', ACCOUNTING_POLICY_VER = 'TEMP-1', CLOSING_VERSION_NO = 1, PRE_CLOSED_AT = NOW(6) WHERE CLOSING_YM = '203110'"));
            assertThatThrownBy(() -> closing.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);   // 승인이 끝나기를 기다림
            finish.countDown();
            approving.get(20, TimeUnit.SECONDS);
            assertThat(closing.get(20, TimeUnit.SECONDS)).isEqualTo(1);
        }
        assertCode(() -> request(1), ErrorCode.SETTLEMENT_STATE);
        jdbc.update("UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET SETTLEMENT_CLOSING_STATUS_CD = 'OPEN', ACCOUNTING_POLICY_VER = NULL, PRE_CLOSED_AT = NULL WHERE CLOSING_YM = '203110'");
        long late = request(8000);
        jdbc.update("UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET SETTLEMENT_CLOSING_STATUS_CD = 'PRE_CLOSED', ACCOUNTING_POLICY_VER = 'TEMP-1', CLOSING_VERSION_NO = 1, PRE_CLOSED_AT = NOW(6) WHERE CLOSING_YM = '203110'");
        assertCode(() -> approve(late), ErrorCode.SETTLEMENT_STATE);
        assertThat(status(late)).isEqualTo("REQUESTED");
        assertThat(ledgers()).isEqualTo(1);
    }

    static void await(CountDownLatch l) {
        try {
            assertThat(l.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("같은 화면 키는 한 번만, 내용이 다르면 거절. 직접 올릴 수 없는 유형, 증빙 없음, 0원, 늦은 달도 거절")
    void sameKeyAndInputs() {
        UUID key = UUID.randomUUID();
        long id = as(STAFF, () -> service.request(STAFF, input(key, "OTHER", 100, "2031-10", null)));
        assertThat(as(STAFF, () -> service.request(STAFF, input(key, "OTHER", 100, "2031-10", null)))).isEqualTo(id);
        assertCode(() -> as(STAFF, () -> service.request(STAFF, input(key, "OTHER", 200, "2031-10", null))), ErrorCode.SETTLEMENT_STATE);
        for (String type : List.of("TRANSIT_LOSS", "LOSS_RECOVERY", "RECOVERY_FEE", "CHARGEBACK_LOSS", "COURIER_COMPENSATION", "FOREIGN_EXCHANGE_DIFFERENCE", "BULK_SALE"))
            assertCode(() -> as(STAFF, () -> service.request(STAFF, input(UUID.randomUUID(), type, 100, "2031-10", null))), ErrorCode.SETTLEMENT_INVALID);
        assertCode(() -> as(STAFF, () -> service.request(STAFF, input(UUID.randomUUID(), "OTHER", 0, "2031-10", null))), ErrorCode.SETTLEMENT_INVALID);
        assertCode(() -> as(STAFF, () -> service.request(STAFF, input(UUID.randomUUID(), "OTHER", 1, "2031-11", null))), ErrorCode.SETTLEMENT_INVALID);
        assertCode(() -> as(STAFF, () -> service.request(STAFF, input(UUID.randomUUID(), "CLOSED_MONTH_ADJUSTMENT", 1, "2031-10", null))), ErrorCode.SETTLEMENT_INVALID);
        Input none = new Input(UUID.randomUUID(), "OTHER", 1, "2031-10", account, counter, null, LocalDateTime.of(2026, 11, 3, 10, 0), "x", List.of());
        assertCode(() -> as(STAFF, () -> service.request(STAFF, none)), ErrorCode.SETTLEMENT_INVALID);
        assertCode(() -> as(APPROVER, () -> service.request(APPROVER, input(UUID.randomUUID(), "OTHER", 1, "2031-10", null))), ErrorCode.SETTLEMENT_INVALID);   // 남이 올린 증빙
        assertCode(() -> service.upload(STAFF, "<html>".getBytes(StandardCharsets.US_ASCII)), ErrorCode.SETTLEMENT_INVALID);
    }

    @Test
    @DisplayName("정정은 반대 금액 한 줄로 한 번만. 원래 줄은 그대로")
    void correction() {
        long id = request(300);
        long line = approve(id);
        long fix = as(STAFF, () -> service.requestCorrection(STAFF, id, "두 번 넣음"));
        assertCode(() -> as(STAFF, () -> service.requestCorrection(STAFF, id, "또")), ErrorCode.SETTLEMENT_STATE);
        approve(fix);
        assertThat(jdbc.queryForObject("SELECT SUM(ADJUSTMENT_AMT) FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE ADJUSTMENT_YM = '203110'", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT ADJUSTMENT_AMT FROM SCM_SETTLEMENT_ADJUSTMENT_LEDGER WHERE ADJUSTMENT_LEDGER_ID = ?", Long.class, line)).isEqualTo(300);
        assertCode(() -> as(STAFF, () -> service.requestCorrection(STAFF, id, "또")), ErrorCode.SETTLEMENT_STATE);
        assertCode(() -> as(STAFF, () -> service.requestCorrection(STAFF, fix, "정정의 정정")), ErrorCode.SETTLEMENT_STATE);
    }

    @Test
    @DisplayName("차이 건에서 온 조정: 기다리는 동안 다른 방법으로 닫지 못하고, 승인한 뒤에는 손실로 처리한 것으로만 닫음")
    void fromDifference() {
        long d = difference();
        List<String> write = List.of("SCM_SETTLEMENT_RECONCILIATION:WRITE");
        as(STAFF, () -> { settlement.assign(d, STAFF, 0); return null; });
        long id = as(STAFF, () -> service.request(STAFF, input(UUID.randomUUID(), "OTHER", 300, "2031-10", d)));
        assertThat(as(STAFF, () -> service.request(STAFF, input(UUID.randomUUID(), "OTHER", 300, "2031-10", d)))).isEqualTo(id);   // 두 번 누름
        assertCode(() -> as(STAFF, () -> service.request(STAFF, input(UUID.randomUUID(), "OTHER", 299, "2031-10", d))), ErrorCode.SETTLEMENT_STATE);
        assertThat(settlement.difference(d, STAFF, write).actions().get("resolve")).contains("기다립니다");
        assertCode(() -> as(STAFF, () -> { settlement.resolve(d, STAFF, "ACCEPTED", "x", 1); return null; }), ErrorCode.SETTLEMENT_STATE);
        assertThat(settlement.difference(d, STAFF, write).difference().differenceStatusCd).isEqualTo("IN_PROGRESS");   // 되돌아감
        approve(id);
        assertThat(settlement.difference(d, STAFF, write).resolutionCds()).containsExactly("LOSS_POSTED");
        assertCode(() -> as(STAFF, () -> { settlement.resolve(d, STAFF, "ACCEPTED", "x", 1); return null; }), ErrorCode.SETTLEMENT_INVALID);
        as(STAFF, () -> { settlement.resolve(d, STAFF, "LOSS_POSTED", "손실로 넣음", 1); return null; });
        assertThat(settlement.difference(d, STAFF, write).difference().differenceStatusCd).isEqualTo("RESOLVED");
        assertCode(() -> as(STAFF, () -> service.request(STAFF, input(UUID.randomUUID(), "OTHER", 300, "2031-10", d))), ErrorCode.SETTLEMENT_STATE);
    }

    static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable c, ErrorCode code) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
