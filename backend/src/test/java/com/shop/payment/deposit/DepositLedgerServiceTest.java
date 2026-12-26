package com.shop.payment.deposit;

import com.shop.TestcontainersConfiguration;
import com.shop.common.security.JwtProperties;
import com.shop.common.security.JwtService;
import com.shop.common.security.TokenAudience;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.deposit.DepositLedgerService.Adjustment;
import com.shop.payment.deposit.DepositLedgerService.Credit;
import com.shop.payment.deposit.DepositLedgerService.Recovered;
import com.shop.payment.point.MemberMergeView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 예치금 원장. 원장 행이 없는 테스트 회원 셋으로 실제 커밋하고, 끝나면 이번 행을 지운다. 시험이 끝날 때마다 회원마다 원장의 합 = 남은 금액의 합인지 본다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, DepositLedgerServiceTest.Merges.class})
class DepositLedgerServiceTest {

    static final long ORDER = 990_001;
    static final Map<Long, Long> MERGED = new ConcurrentHashMap<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class Merges {
        /** 병합 이력 대신: 옛 회원 → 남는 회원 */
        @Bean
        @Primary
        MemberMergeView merges() {
            return new MemberMergeView() {
                public Collection<Long> absorbedBy(long id) { return MERGED.entrySet().stream().filter(e -> e.getValue() == id).map(Map.Entry::getKey).toList(); }

                public long survivorOf(long id) { return MERGED.getOrDefault(id, id); }
            };
        }
    }

    @Autowired DepositLedgerService deposits;
    @Autowired DepositPayoutService payouts;
    @Autowired com.shop.batch.SumCheckMapper sums;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tm;
    @Autowired MockMvc mvc;
    @Autowired JwtProperties jwtProps;
    long max, maxPayout, m, other;

    @BeforeEach
    void setUp() {
        max = jdbc.queryForObject("SELECT COALESCE(MAX(DEPOSIT_LEDGER_ID), 0) FROM PAY_DEPOSIT_LEDGER", Long.class);
        maxPayout = jdbc.queryForObject("SELECT COALESCE(MAX(DEPOSIT_PAYOUT_REQUEST_ID), 0) FROM PAY_DEPOSIT_PAYOUT_REQUEST", Long.class);
        List<Long> free = jdbc.queryForList("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_ID NOT IN (SELECT MEMBER_ID FROM PAY_DEPOSIT_LEDGER) ORDER BY MEMBER_ID LIMIT 2", Long.class);
        m = free.get(0);
        other = free.get(1);
    }

    @AfterEach
    void cleanUp() {
        MERGED.clear();
        List<Long> wrong = jdbc.queryForList("SELECT MEMBER_ID FROM PAY_DEPOSIT_LEDGER WHERE DEPOSIT_LEDGER_ID > ? GROUP BY MEMBER_ID HAVING SUM(DEPOSIT_AMT) <> COALESCE(SUM(REMAINING_AMT), 0)", Long.class, max);
        List<Long> lots = jdbc.queryForList("""
                SELECT a.DEPOSIT_LEDGER_ID FROM PAY_DEPOSIT_LEDGER a LEFT JOIN (
                    SELECT j.ID, SUM(j.D - j.R) AS USED FROM PAY_DEPOSIT_LEDGER g, JSON_TABLE(g.DEPOSIT_DEDUCTION_JSON, '$[*]' COLUMNS (ID BIGINT PATH '$.creditLedgerId', D BIGINT PATH '$.deductedAmt', R BIGINT PATH '$.restoredAmt')) j
                     GROUP BY j.ID) u ON u.ID = a.DEPOSIT_LEDGER_ID
                 WHERE a.DEPOSIT_LEDGER_ID > ? AND a.REMAINING_AMT IS NOT NULL AND a.REMAINING_AMT <> a.DEPOSIT_AMT - COALESCE(u.USED, 0)""", Long.class, max);
        List<String> daily = new ArrayList<>(sums.find("DEPOSIT_BALANCE_SUM", 0, Long.MAX_VALUE, null, 100));
        daily.addAll(sums.find("DEPOSIT_RESTORE_SUM", 0, Long.MAX_VALUE, null, 100));
        jdbc.update("DELETE FROM PAY_DEPOSIT_LEDGER WHERE DEPOSIT_LEDGER_ID > ? ORDER BY DEPOSIT_LEDGER_ID DESC", max);
        jdbc.update("DELETE FROM PAY_DEPOSIT_PAYOUT_REQUEST WHERE DEPOSIT_PAYOUT_REQUEST_ID > ?", maxPayout);
        assertThat(wrong).as("원장의 합과 잔액이 다른 회원").isEmpty();
        assertThat(daily).as("매일 검증이 찾은 어긋남").isEmpty();
        assertThat(lots).as("남은 금액이 차감 내역과 다른 입금 건").isEmpty();
    }

    @Test
    @DisplayName("환불 입금: 같은 환불을 다시 처리해도 한 번만, 같은 키로 금액이 다르면 409, 0원은 만들지 않음, 정해진 사유만 받음")
    void creditOnce() {
        Long id = refund(1, "CASH_LIKE", 35_000);
        assertThat(refund(1, "CASH_LIKE", 35_000)).isEqualTo(id);
        code(() -> deposits.credit(credit(1, "CASH_LIKE", 34_000)), ErrorCode.DEPOSIT_REQUEST_KEY_REUSED);
        assertThat(refund(2, "CASH_LIKE", 0)).isNull();
        assertThatThrownBy(() -> tx(() -> deposits.credit(new Credit(m, "T:X", "ADMIN_ADJUSTMENT", "OTHER", 1, null, null, null, null, null, null, null)))).isInstanceOf(IllegalArgumentException.class);
        assertThat(deposits.balance(m) + "/" + deposits.payoutable(m)).isEqualTo("35000/35000");
    }

    @Test
    @DisplayName("같은 요청 번호가 다른 회원으로 들어오면 앞사람의 거래를 성공으로 답하지 않고 409. 계정이 합쳐졌으면 앞 회원의 거래도 같은 사람의 것 (23번이 찾음)")
    void sameKeyOtherMember() {
        Long id = refund(1, "CASH_LIKE", 5_000);
        Credit mine = credit(1, "CASH_LIKE", 5_000);
        Credit theirs = new Credit(other, mine.key(), mine.reasonCd(), mine.sourceCd(), mine.amt(), mine.desc(), mine.paymentId(), mine.paymentRefundId(), mine.orderId(), mine.orderItemId(), mine.claimId(), mine.refundRequestId());
        code(() -> deposits.credit(theirs), ErrorCode.DEPOSIT_REQUEST_KEY_REUSED);
        assertThat(deposits.balance(other)).isZero();
        MERGED.put(m, other);
        assertThat(tx(() -> deposits.credit(theirs))).isEqualTo(id);
        MERGED.clear();
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    @DisplayName("사용: 카드성 → 기타 → 현금성 순으로 빼고, 모자라면 409이고 그대로. 같은 주문을 다시 불러도 한 번, 금액이 다르면 409")
    void useOrder() {
        long cash = refund(1, "CASH_LIKE", 10_000), card = refund(2, "CARD_LIKE", 10_000), etc = tx(() -> deposits.creditByAdmin(admin("A", 10_000, 7, 1, null)));
        code(() -> deposits.use(m, ORDER, 30_001), ErrorCode.DEPOSIT_NOT_ENOUGH);
        assertThat(deposits.balance(m)).isEqualTo(30_000);
        long u = tx(() -> deposits.use(m, ORDER, 25_000));
        assertThat(tx(() -> deposits.use(m, ORDER, 25_000))).isEqualTo(u);
        code(() -> deposits.use(m, ORDER, 24_000), ErrorCode.DEPOSIT_REQUEST_KEY_REUSED);
        assertThat(List.of(left(card), left(etc), left(cash))).containsExactly(0L, 0L, 5_000L);
    }

    @Test
    @DisplayName("결제하지 못한 주문은 모두 한 번만 되돌리고 다시 쓸 수 없다. 예치금을 쓰지 않은 주문은 아무 일도 없다")
    void release() {
        long a = refund(1, "CARD_LIKE", 7_000), b = refund(2, "CASH_LIKE", 7_000);
        tx(() -> deposits.use(m, ORDER, 10_000));
        run(() -> deposits.releaseUse(ORDER));
        run(() -> deposits.releaseUse(ORDER));
        run(() -> deposits.releaseUse(ORDER + 1));
        assertThat(left(a) + "/" + left(b)).isEqualTo("7000/7000");
        assertThat(rows()).isEqualTo(4);
        assertThatThrownBy(() -> tx(() -> deposits.use(m, ORDER, 10_000))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> run(() -> deposits.restoreUse(ORDER, 1, null, 1))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("나눠 환불: 33 + 33 + 34처럼 여러 번 되돌리고, 같은 환불 요청은 한 번, 쓴 금액을 넘으면 거절하고 그대로")
    void restoreInParts() {
        refund(1, "CARD_LIKE", 50);
        refund(2, "CASH_LIKE", 100);
        tx(() -> deposits.use(m, ORDER, 100));
        long first = tx(() -> deposits.restoreUse(ORDER, 11, null, 33));
        assertThat(tx(() -> deposits.restoreUse(ORDER, 11, null, 33))).isEqualTo(first);
        code(() -> deposits.restoreUse(ORDER, 11, null, 34), ErrorCode.DEPOSIT_REQUEST_KEY_REUSED);
        tx(() -> deposits.restoreUse(ORDER, 12, null, 33));
        assertThatThrownBy(() -> tx(() -> deposits.restoreUse(ORDER, 13, null, 35))).isInstanceOf(IllegalStateException.class);
        assertThat(deposits.balance(m)).isEqualTo(116);
        tx(() -> deposits.restoreUse(ORDER, 13, null, 34));
        assertThat(deposits.balance(m)).isEqualTo(150);
        assertThatThrownBy(() -> run(() -> deposits.releaseUse(ORDER))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("일부 환불은 현금성 → 기타 → 카드성 순: 유형마다 쓴 금액까지만, 카드성은 카드성으로 돌아와 출금할 수 없다. 여러 번 나눠도, 한 번에 모두 해도 처음과 같다 (PYC-246 A)")
    void restoreCashFirst() {
        long card = refund(1, "CARD_LIKE", 5_000), etc = tx(() -> deposits.creditByAdmin(admin("A", 2_000, 7, 1, null))), cash = refund(2, "CASH_LIKE", 9_000);
        tx(() -> deposits.use(m, ORDER, 12_000));   // 카드성 5,000 + 기타 2,000 + 현금성 5,000
        assertThat(left(card) + "/" + left(etc) + "/" + left(cash)).isEqualTo("0/0/4000");
        long[] parts = {3_000, 3_000, 4_000, 2_000};
        String[] after = {"0/0/7000", "0/1000/9000", "3000/2000/9000", "5000/2000/9000"};
        for (int i = 0; i < parts.length; i++) {
            long request = 31 + i, amt = parts[i];
            tx(() -> deposits.restoreUse(ORDER, request, null, amt));
            assertThat(left(card) + "/" + left(etc) + "/" + left(cash)).isEqualTo(after[i]);
        }
        assertThatThrownBy(() -> tx(() -> deposits.restoreUse(ORDER, 39, null, 1))).isInstanceOf(IllegalStateException.class);
        assertThat(deposits.payoutable(m)).isEqualTo(9_000);
        tx(() -> deposits.use(m, ORDER + 1, 12_000));
        tx(() -> deposits.restoreUse(ORDER + 1, 40, null, 12_000));
        assertThat(left(card) + "/" + left(etc) + "/" + left(cash)).isEqualTo("5000/2000/9000");
    }

    @Test
    @DisplayName("동시성: 한 주문의 다른 환불 다섯과 같은 환불 둘, 출금 셋이 함께 와도 쓴 금액까지만 되돌리고, 돌아온 현금성으로만 출금하며 교착이 없다")
    void restoreAndPayoutTogether() throws Exception {
        for (int round = 0; round < 3; round++) {
            long order = ORDER + 10 + round, base = 100 + round * 10L;
            refund(base + 1, "CARD_LIKE", 6_000);
            refund(base + 2, "CASH_LIKE", 6_000);
            long all = deposits.balance(m);
            tx(() -> deposits.use(m, order, all));
            List<Supplier<Object>> work = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                long request = base + i;
                work.add(() -> deposits.restoreUse(order, request, null, 3_000));
            }
            work.add(() -> deposits.restoreUse(order, base, null, 3_000));
            for (int i = 0; i < 3; i++) {
                long p = payoutRow(3_000);
                work.add(() -> deposits.reservePayout(m, p, 3_000));
            }
            List<Object> out = parallel(work);
            long done = out.subList(0, 6).stream().filter(o -> o instanceof Long).distinct().count(), paid = out.subList(6, 9).stream().filter(o -> o instanceof Long).count();
            assertThat(done).isEqualTo(Math.min(5, all / 3_000));
            assertThat(out.subList(6, 9)).allMatch(o -> o instanceof Long || o == ErrorCode.DEPOSIT_NOT_ENOUGH);
            assertThat(deposits.balance(m)).isEqualTo((done - paid) * 3_000);
            assertThat(deposits.payoutable(m)).isEqualTo(6_000 - paid * 3_000);
            run(() -> deposits.recoverOverRefund(m, base + 1, Math.max(1, deposits.balance(m))));   // 다음 바퀴는 빈 잔액에서
        }
    }

    @Test
    @DisplayName("출금: 현금성에서만 신청하는 순간 빼고, 카드성만 남았으면 409. 취소하면 같은 건에 한 번만 되돌린다")
    void payout() {
        refund(1, "CARD_LIKE", 50_000);
        long cash = refund(2, "CASH_LIKE", 20_000);
        long p = payoutRow(15_000), q = payoutRow(6_000);
        long row = tx(() -> deposits.reservePayout(m, p, 15_000));
        assertThat(tx(() -> deposits.reservePayout(m, p, 15_000))).isEqualTo(row);
        assertThat(deposits.balance(m) + "/" + deposits.payoutable(m)).isEqualTo("55000/5000");
        assertThat(code(() -> deposits.reservePayout(m, q, 6_000), ErrorCode.DEPOSIT_NOT_ENOUGH).properties().get("availableAmt")).isEqualTo(5_000L);
        run(() -> deposits.cancelPayout(p));
        run(() -> deposits.cancelPayout(p));
        assertThat(left(cash)).isEqualTo(20_000);
    }

    @Test
    @DisplayName("관리자 조정: 금액과 상관없이 다른 사람의 승인이 필요하고, 빼는 정정은 그 입금 건에서 먼저 빼며, 남의 거래를 가리키면 거절한다")
    void adjustment() {
        code(() -> deposits.creditByAdmin(admin("S", 1, 7, 7, null)), ErrorCode.DEPOSIT_APPROVAL_REQUIRED);
        long card = refund(1, "CARD_LIKE", 5_000), cash = refund(2, "CASH_LIKE", 5_000);
        code(() -> deposits.debitByAdmin(admin("D0", 10_001, 7, 1, cash)), ErrorCode.DEPOSIT_NOT_ENOUGH);
        tx(() -> deposits.debitByAdmin(admin("D", 6_000, 7, 1, cash)));
        assertThat(left(cash) + "/" + left(card)).isEqualTo("0/4000");
        long more = tx(() -> deposits.creditByAdmin(admin("C", 300, 7, 1, cash)));
        assertThat(jdbc.queryForObject("SELECT CONCAT(DEPOSIT_CREDIT_REASON_CD, '/', DEPOSIT_SOURCE_TYPE_CD) FROM PAY_DEPOSIT_LEDGER WHERE DEPOSIT_LEDGER_ID = ?", String.class, more)).isEqualTo("ERROR_CORRECTION/CASH_LIKE");
        long mine = m;
        m = other;
        assertThatThrownBy(() -> tx(() -> deposits.creditByAdmin(admin("N", 1, 7, 1, cash)))).isInstanceOf(IllegalArgumentException.class);
        m = mine;
    }

    @Test
    @DisplayName("과다 환불 회수: 있는 만큼만 거두고 모자란 금액을 알려 주며 잔액은 0 아래로 가지 않는다")
    void recover() {
        refund(1, "CASH_LIKE", 3_000);
        Recovered r = tx(() -> deposits.recoverOverRefund(m, 5, 5_000));
        assertThat(r.takenAmt() + "/" + r.shortageAmt()).isEqualTo("3000/2000");
        assertThat(tx(() -> deposits.recoverOverRefund(m, 5, 5_000))).isEqualTo(r);
        assertThat(deposits.balance(m)).isZero();
        assertThat(tx(() -> deposits.recoverOverRefund(m, 6, 100)).depositLedgerId()).isNull();
    }

    @Test
    @DisplayName("계정 병합: 출처를 지키며 옮기고, 합친 뒤 옛 회원의 주문을 환불하거나 출금을 취소하면 남는 회원이 받는다")
    void merge() {
        refund(1, "CARD_LIKE", 10_000);
        refund(2, "CASH_LIKE", 10_000);
        tx(() -> deposits.use(m, ORDER, 4_000));
        long p = payoutRow(3_000);
        tx(() -> deposits.reservePayout(m, p, 3_000));
        assertThat(tx(() -> deposits.move(m, other))).isEqualTo(13_000);
        MERGED.put(m, other);
        assertThat(deposits.balance(m) + "/" + deposits.balance(other) + "/" + deposits.payoutable(other)).isEqualTo("0/13000/7000");
        tx(() -> deposits.restoreUse(ORDER, 21, null, 1_000));
        tx(() -> deposits.restoreUse(ORDER, 22, null, 3_000));
        run(() -> deposits.cancelPayout(p));
        assertThat(deposits.balance(m) + "/" + deposits.balance(other) + "/" + deposits.payoutable(other)).isEqualTo("0/20000/10000");
        refund(3, "CASH_LIKE", 500);   // 옛 회원의 늦은 환불도 남는 회원에게
        assertThat(deposits.balance(m) + "/" + deposits.balance(other)).isEqualTo("0/20500");
    }

    @Test
    @DisplayName("동시성: 10,000원으로 6,000원 주문 넷과 6,000원 출금 넷이 함께 들어오면 하나만 되고 교착이 없다")
    void together() throws Exception {
        refund(1, "CASH_LIKE", 10_000);
        List<Long> ps = new ArrayList<>();
        for (int i = 0; i < 4; i++) ps.add(payoutRow(6_000));
        List<Supplier<Object>> work = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            long order = ORDER + i, p = ps.get(i);
            work.add(() -> deposits.use(m, order, 6_000));
            work.add(() -> deposits.reservePayout(m, p, 6_000));
        }
        List<Object> out = parallel(work);
        assertThat(out.stream().filter(o -> o instanceof Long)).hasSize(1);
        assertThat(out.stream().filter(o -> o == ErrorCode.DEPOSIT_NOT_ENOUGH)).hasSize(7);
        assertThat(deposits.balance(m)).isEqualTo(4_000);
    }

    @Test
    @DisplayName("동시성: 같은 환불 입금, 같은 주문 되돌림, 같은 출금 취소를 여덟이 함께 불러도 한 번만")
    void sameCauseTogether() throws Exception {
        assertThat(parallel(times(8, () -> deposits.credit(credit(1, "CASH_LIKE", 9_000)))).stream().distinct()).hasSize(1);
        tx(() -> deposits.use(m, ORDER, 4_000));
        long p = payoutRow(5_000);
        tx(() -> deposits.reservePayout(m, p, 5_000));
        List<Supplier<Object>> work = new ArrayList<>(times(4, () -> { deposits.releaseUse(ORDER); return "OK"; }));
        work.addAll(times(4, () -> { deposits.cancelPayout(p); return "OK"; }));
        assertThat(parallel(work)).containsOnly("OK");
        assertThat(deposits.balance(m)).isEqualTo(9_000);
        assertThat(rows()).isEqualTo(5);
    }

    @Test
    @DisplayName("고객 조회: 잔액과 출금할 수 있는 금액, 새 것부터 이어 보기, 남의 것과 관리자·사유·차감 내역은 나오지 않음, 토큰이 없으면 401")
    void history() throws Exception {
        for (int i = 1; i <= 3; i++) refund(i, "CASH_LIKE", i * 1_000);
        tx(() -> deposits.creditByAdmin(admin("SECRET", 500, 7, 1, null)));
        String balance = get("/api/members/me/deposits", m);
        assertThat(balance).contains("\"balanceAmt\":6500").contains("\"payoutableAmt\":6000").contains("\"hasHistory\":true");
        String first = get("/api/members/me/deposits/history?size=3", m);
        assertThat(first).doesNotContain("비밀 사유").doesNotContain("Admin").doesNotContain("deduction").doesNotContain("Deduction");
        List<Integer> amts = com.jayway.jsonpath.JsonPath.read(first, "$.items[*].amt");
        assertThat(amts).containsExactly(500, 3_000, 2_000);
        String next = get("/api/members/me/deposits/history?size=3&cursor=" + com.jayway.jsonpath.JsonPath.read(first, "$.nextCursor"), m);
        assertThat(com.jayway.jsonpath.JsonPath.<List<Integer>>read(next, "$.items[*].amt")).containsExactly(1_000);
        assertThat(com.jayway.jsonpath.JsonPath.<Object>read(next, "$.nextCursor")).isNull();
        assertThat(get("/api/members/me/deposits", other)).contains("\"balanceAmt\":0").contains("\"hasHistory\":false");
        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/members/me/deposits")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("출금 신청 API 서비스: 같은 키의 동시 두 건은 한 건만 예약하고 취소도 한 번만 복원한다")
    void payoutRequestSameKeyRace() throws Exception {
        refund(1, "CASH_LIKE", 10_000);
        var results = parallel(times(2, () -> payouts.request(m, "same", 6_000).id));
        assertThat(results).allMatch(Long.class::isInstance);
        assertThat(results.stream().distinct().count()).isEqualTo(1);
        long id = (Long) results.getFirst();
        assertThat(deposits.balance(m)).isEqualTo(4_000);
        assertThatThrownBy(() -> payouts.cancel(other, id)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
        parallel(times(2, () -> payouts.cancel(m, id).status));
        assertThat(deposits.balance(m)).isEqualTo(10_000);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_DEPOSIT_LEDGER WHERE DEPOSIT_PAYOUT_REQUEST_ID = ? AND DEPOSIT_TRANSACTION_TYPE_CD = 'PAYOUT_CANCEL'", Integer.class, id)).isEqualTo(1);
    }

    @Test
    @DisplayName("다른 키의 출금 신청 두 건은 회원 잠금으로 잔액을 초과하지 않으며 실패한 신청 행도 되돌린다")
    void payoutRequestDifferentKeyRace() throws Exception {
        refund(1, "CASH_LIKE", 10_000);
        var results = parallel(List.of(() -> payouts.request(m, "first", 6_000).id, () -> payouts.request(m, "second", 6_000).id));
        assertThat(results.stream().filter(Long.class::isInstance).count()).isEqualTo(1);
        assertThat(results).contains(ErrorCode.DEPOSIT_NOT_ENOUGH);
        assertThat(deposits.balance(m)).isEqualTo(4_000);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_DEPOSIT_PAYOUT_REQUEST WHERE DEPOSIT_PAYOUT_REQUEST_ID > ?", Integer.class, maxPayout)).isEqualTo(1);
    }

    @Test
    @DisplayName("고객 출금은 로그인 필수이고 다른 회원 목록 및 감사·계좌 정보가 보이지 않는다")
    void payoutRequestVisibility() throws Exception {
        refund(1, "CASH_LIKE", 10_000);
        payouts.request(m, "visible", 3_000);
        assertThat(get("/api/members/me/deposits/payouts", m)).contains("\"amount\":3000").doesNotContain("createdBy", "account", "requestKey");
        assertThat(get("/api/members/me/deposits/payouts", other)).isEqualTo("[]");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/members/me/deposits/payouts")
                .contentType("application/json").content("{\"requestKey\":\"blocked\",\"amount\":1}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/admin/deposit-payouts"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
    }

    // ---------------------------------------------------------------- 도우미

    private String get(String url, long member) throws Exception {
        var r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url).header("X-Sales-Channel", "PC")
                .header("Authorization", "Bearer " + new JwtService(jwtProps, java.time.Clock.systemUTC()).issue(TokenAudience.MEMBER, member).value())).andReturn().getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        return r.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private Credit credit(long refundId, String source, long amt) {
        return new Credit(m, "T:REFUND:" + refundId, "REFUND_CREDIT", source, amt, "시험 환불", null, 990_000 + refundId, null, null, null, null);
    }

    private Long refund(long refundId, String source, long amt) { return tx(() -> deposits.credit(credit(refundId, source, amt))); }

    private Adjustment admin(String key, long amt, long by, long approver, Long original) { return new Adjustment(m, "T:" + key, amt, "비밀 사유", "고객센터 조정", by, approver, original); }

    private long payoutRow(long amt) {
        jdbc.update("INSERT INTO PAY_DEPOSIT_PAYOUT_REQUEST (MEMBER_ID, PAYOUT_REQUEST_TYPE_CD, REQUEST_KEY_VAL, PAYOUT_STATUS_CD, PAYOUT_AMT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, 'CUSTOMER_REQUEST', ?, 'REQUESTED', ?, 'SYSTEM', 'TEST')", m, "T:" + java.util.UUID.randomUUID(), amt);
        return jdbc.queryForObject("SELECT MAX(DEPOSIT_PAYOUT_REQUEST_ID) FROM PAY_DEPOSIT_PAYOUT_REQUEST", Long.class);
    }

    private long left(long id) { return jdbc.queryForObject("SELECT REMAINING_AMT FROM PAY_DEPOSIT_LEDGER WHERE DEPOSIT_LEDGER_ID = ?", Long.class, id); }

    private int rows() { return jdbc.queryForObject("SELECT COUNT(*) FROM PAY_DEPOSIT_LEDGER WHERE DEPOSIT_LEDGER_ID > ?", Integer.class, max); }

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

    private static List<Supplier<Object>> times(int n, Supplier<Object> s) { return java.util.Collections.nCopies(n, s); }

    /** 함께 출발. 업무 거절은 코드로, 교착 같은 다른 예외는 그대로 던진다 */
    private List<Object> parallel(List<Supplier<Object>> work) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(work.size());
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> fs = new ArrayList<>();
            for (Supplier<Object> s : work) fs.add(ex.submit(() -> {
                go.await();
                try {
                    return tx(s);
                } catch (BusinessException e) {
                    return e.code();
                } catch (IllegalStateException e) {   // 쓴 금액보다 많이 되돌리려 함
                    return "OVER";
                }
            }));
            go.countDown();
            List<Object> out = new ArrayList<>();
            for (Future<Object> f : fs) out.add(f.get());
            return out;
        } finally {
            ex.shutdownNow();
        }
    }
}
