package com.shop.order;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.member.service.GuardianConsentService;
import com.shop.member.service.IdentityTicket;
import com.shop.member.service.IdentityVerificationService;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.payment.pg.FakePgClient;
import com.shop.payment.pg.PgUnknownResultException;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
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

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * 만 19세 미만 회원의 법정대리인 동의 (C-84~C-96, C-321 A)와 월 구매 한도, 그리고 철회와 결제 승인이 동시에 올 때 (사용자 조건 11:11).
 * 실제 MySQL에서 돈다. 회원 2(2010-05-02생)를 쓰고, 테스트 데이터의 동의 1은 먼저 끝내 둔다. 문자와 신분증은 쓰지 않는다: 본인인증은 가짜 업체다.
 */
@SpringBootTest(properties = "shop.member.guardian-consent.open=true")   // 운영 기본은 꺼짐. 꺼진 때는 GuardianConsentClosedTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, GuardianConsentTest.FixedClock.class})
class GuardianConsentTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long MINOR = 2;
    static final String FATHER = "CI-guardian-father", MOTHER = "CI-guardian-mother";

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(kst).toInstant(), kst);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired GuardianConsentService guardians;
    @Autowired IdentityVerificationService identity;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired FakePgClient pg;

    long maxOrderId, maxConsentId, maxSendId, maxLogId;
    List<Map<String, Object>> savedStock;
    int waitingBefore;   // 테스트 자료에 원래 있던, 결제 결과를 기다리는 이 회원의 주문

    @BeforeEach
    void save() {
        maxOrderId = max("ORD_ORDER", "ORDER_ID");
        waitingBefore = jdbc.queryForObject("SELECT COUNT(DISTINCT o.ORDER_ID) FROM ORD_ORDER o JOIN PAY_PAYMENT p USING (ORDER_ID) WHERE o.MEMBER_ID = ? AND o.ORDER_STATUS_CD = 'PAYMENT_PENDING'"
                + " AND (p.PAYMENT_STATUS_CD = 'UNKNOWN' OR p.PAYMENT_STATUS_CD = 'AUTHENTICATED' AND p.APPROVAL_REQUESTED_AT IS NOT NULL)", Integer.class, MINOR);
        maxConsentId = max("MBR_LEGAL_GUARDIAN_CONSENT", "LEGAL_GUARDIAN_CONSENT_ID");
        maxSendId = max("SYS_NOTIFICATION_SEND", "NOTIFICATION_SEND_ID");
        maxLogId = max("MBR_EXTERNAL_IDENTITY_LOG", "EXTERNAL_IDENTITY_LOG_ID");
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT FROM INV_STOCK");
        jdbc.update("UPDATE MBR_LEGAL_GUARDIAN_CONSENT SET CONSENT_ENDED_AT = '2026-11-30', CONSENT_END_REASON_CD = 'REVOKED', CONSENT_END_REQUEST_PATH_CD = 'IDENTITY_VERIFICATION'"
                + " WHERE LEGAL_GUARDIAN_CONSENT_ID = 1");
    }

    private long max(String table, String col) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    @AfterEach
    void restore() {
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSendId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_SUPPLEMENT WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrderId);
        for (Map<String, Object> r : savedStock)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?, STOCK_QUANTITY_CHANGED_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"), r.get("SOLD_OUT_AT"),
                    r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("STOCK_ID"));
        jdbc.update("DELETE FROM MBR_LEGAL_GUARDIAN_CONSENT WHERE LEGAL_GUARDIAN_CONSENT_ID > ? ORDER BY LEGAL_GUARDIAN_CONSENT_ID DESC", maxConsentId);
        jdbc.update("UPDATE MBR_LEGAL_GUARDIAN_CONSENT SET CONSENT_ENDED_AT = NULL, CONSENT_END_REASON_CD = NULL, CONSENT_END_REQUEST_PATH_CD = NULL, LEGAL_GUARDIAN_NM = '이민수',"
                + " REQUEST_IP = '175.223.10.4', PII_RETENTION_BASE_DT = NULL, PII_RETENTION_END_DT = NULL WHERE LEGAL_GUARDIAN_CONSENT_ID = 1");
        jdbc.update("UPDATE MBR_MEMBER SET BIRTH_DT = '2010-05-02' WHERE MEMBER_ID = ?", MINOR);
        jdbc.update("DELETE FROM MBR_EXTERNAL_IDENTITY_LOG WHERE EXTERNAL_IDENTITY_LOG_ID > ?", maxLogId);
    }

    // ---------------------------------------------------------------- 도우미

    private IdentityTicket verify(String ci, LocalDate birth) {
        String txn = identity.start("MOBILE_PHONE", IdentityVerificationService.LEGAL_GUARDIAN_CONSENT, MINOR, "127.0.0.1");
        idv.prepare(txn, new IdentityResult(true, null, "이보호", birth, "M", false, "01055556666", "SKT", ci));
        return identity.complete(txn);
    }

    private IdentityTicket verify(String ci) {
        return verify(ci, LocalDate.of(1980, 3, 1));
    }

    private void consent(Long limit) {
        guardians.consent(MINOR, verify(FATHER), "FATHER", limit, true, "127.0.0.1");
    }

    private long amount() {
        return orders.quote(MINOR, SalesChannel.APP, new OrderCreateService.QuoteRequest("BUY_NOW", List.of(new OrderCreateRequest.Line(1L, 1)))).paymentAmt();
    }

    private String order(long amount, Boolean notice) {
        var ad = new OrderCreateRequest.Address("이도윤", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, UUID.randomUUID().toString().substring(0, 8), "DOOR", null, null, null, null);
        return orders.create(MINOR, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(1L, 1)),
                amount, ad, "TERMS-2026-11", null, null, null, null, null, notice)).orderNo();
    }

    private String start(String orderNo) {
        return payments.start(MINOR, orderNo, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
    }

    private static ErrorCode code(ThrowingCallable c) {
        BusinessException e = catchThrowableOfType(BusinessException.class, c);
        assertThat(e).as("거절되어야 함").isNotNull();
        return e.code();
    }

    private String orderStatus(String no) {
        return jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_NO = ?", String.class, no);
    }

    private String payStatus(String no) {
        return jdbc.queryForObject("SELECT CONCAT(PAYMENT_STATUS_CD, ':', COALESCE(PAYMENT_FAILURE_REASON_CD, '-')) FROM PAY_PAYMENT WHERE PAYMENT_NO = ?", String.class, no);
    }

    private int reserved() {
        return jdbc.queryForObject("SELECT CAST(SUM(RESERVED_QTY + ALLOCATED_QTY) AS SIGNED) FROM INV_STOCK WHERE SKU_ID = 1", Integer.class);
    }

    private Map<String, Object> last() {
        return jdbc.queryForMap("SELECT * FROM MBR_LEGAL_GUARDIAN_CONSENT WHERE MEMBER_ID = ? ORDER BY LEGAL_GUARDIAN_CONSENT_ID DESC LIMIT 1", MINOR);
    }

    private static <T> T get(Future<T> f) throws Exception {
        return f.get(60, TimeUnit.SECONDS);
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { throw new IllegalStateException(e); }
    }

    // ---------------------------------------------------------------- 동의와 주문

    @Test
    @DisplayName("동의: 없으면 주문 거절, 미성년·본인·안내 미확인이면 동의 거절. 동의하면 주문에 근거 동의·한도·사용액·고지가 남고 매일 검증에 걸리지 않음")
    void consentThenOrder() {
        assertThat(code(this::amount)).isEqualTo(ErrorCode.MINOR_ORDER_NOT_ALLOWED);
        assertThat(guardians.view(MINOR)).satisfies(v -> { assertThat(v.required()).isTrue(); assertThat(v.active()).isFalse(); assertThat(v.adulthoodDt()).isEqualTo("2029-05-02"); });
        assertThat(code(() -> guardians.consent(MINOR, verify(FATHER, LocalDate.of(2007, 12, 7)), "FATHER", null, true, null))).isEqualTo(ErrorCode.GUARDIAN_NOT_ELIGIBLE);   // 내일 만 19세
        assertThat(code(() -> guardians.consent(MINOR, verify(FATHER), "FATHER", null, false, null))).isEqualTo(ErrorCode.INVALID_REQUEST);
        IdentityTicket t = verify(FATHER);
        guardians.consent(MINOR, t, "FATHER", 1_000_000L, true, "127.0.0.1");
        assertThat(code(() -> guardians.consent(MINOR, t, "FATHER", 2_000_000L, true, "127.0.0.1"))).as("인증 결과는 한 번만").isEqualTo(ErrorCode.IDENTITY_VERIFICATION_INVALID);
        assertThat(guardians.view(MINOR).guardianNm()).isNotEqualTo("이보호").contains("*");

        long amt = amount();
        assertThat(code(() -> order(amt, null))).isEqualTo(ErrorCode.MINOR_NOTICE_REQUIRED);
        String no = order(amt, true);
        Map<String, Object> s = jdbc.queryForMap("SELECT o.MINOR_ORDER_YN, s.* FROM ORD_ORDER o JOIN ORD_ORDER_SUPPLEMENT s ON s.ORDER_ID = o.ORDER_ID WHERE o.ORDER_NO = ?", no);
        assertThat(s).containsEntry("MINOR_ORDER_YN", "Y").containsEntry("LEGAL_GUARDIAN_CONSENT_ID", last().get("LEGAL_GUARDIAN_CONSENT_ID"));
        assertThat(((Number) s.get("GUARDIAN_MONTHLY_LIMIT_AMT")).longValue()).isEqualTo(1_000_000);
        assertThat(s.get("MINOR_CANCELLATION_RIGHT_NOTIFIED_AT")).isNotNull();
        String p = start(no);
        payments.confirm(MINOR, p, new PaymentConfirmRequest("pk-" + p, amt));
        assertThat(orderStatus(no)).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(code(() -> guardians.consent(3, t, "FATHER", null, true, null))).as("성년 회원").isEqualTo(ErrorCode.INVALID_REQUEST);
    }

    @Test
    @DisplayName("월 한도: 결제 대기 주문도 세고, 넘으면 거절. 같은 회원의 주문 두 건이 동시에 와도 한도를 함께 넘지 못함")
    void monthlyLimit() throws Exception {
        consent(null);
        long amt = amount();
        guardians.consent(MINOR, verify(FATHER), "FATHER", amt + 1000, true, "127.0.0.1");   // 한도를 바꾼 재동의
        assertThat(jdbc.queryForObject("SELECT CONCAT(p.CONSENT_END_REASON_CD, ':', c.CONSENT_ENDED_AT IS NULL) FROM MBR_LEGAL_GUARDIAN_CONSENT c JOIN MBR_LEGAL_GUARDIAN_CONSENT p"
                + " ON p.LEGAL_GUARDIAN_CONSENT_ID = c.PREVIOUS_LEGAL_GUARDIAN_CONSENT_ID WHERE c.LEGAL_GUARDIAN_CONSENT_ID = ?", String.class, last().get("LEGAL_GUARDIAN_CONSENT_ID"))).isEqualTo("REPLACED:1");
        assertThat(code(() -> guardians.consent(MINOR, verify(MOTHER), "MOTHER", 9_000_000L, true, null))).as("다른 어른이 한도를 덮어쓰지 못함").isEqualTo(ErrorCode.GUARDIAN_MISMATCH);

        for (int i = 1; i <= 8; i++) {   // 한 번만으로는 앞뒤가 겹치지 않을 수 있어 되풀이한다. 한도는 매번 주문 1건만큼 늘린다
            if (i > 1) guardians.consent(MINOR, verify(FATHER), "FATHER", amt * i + 1000, true, "127.0.0.1");
            List<Object> r = together(() -> order(amt, true), () -> order(amt, true));
            assertThat(r.stream().map(x -> x instanceof String ? "주문" : x instanceof BusinessException e ? e.code().name() : String.valueOf(x)).toList())
                    .as(i + "번째 두 주문의 결과").containsExactlyInAnyOrder("주문", "GUARDIAN_MONTHLY_LIMIT_EXCEEDED");
        }
        assertThat(code(this::amount)).isEqualTo(ErrorCode.GUARDIAN_MONTHLY_LIMIT_EXCEEDED);
    }

    // ---------------------------------------------------------------- 철회와 결제 승인

    @Test
    @DisplayName("철회가 먼저: 결제하지 않은 주문과 결제가 만료되고 재고가 풀리며, 뒤에 온 승인은 PG를 부르지 않음. 다른 사람의 인증으로는 거두지 못함")
    void revokeFirst() {
        int before = reserved();
        consent(null);
        long amt = amount();
        String no = order(amt, true), p = start(no), pk = "pk-" + p;
        assertThat(reserved()).isEqualTo(before + 1);
        assertThat(code(() -> guardians.revoke(MINOR, verify(MOTHER)))).isEqualTo(ErrorCode.GUARDIAN_MISMATCH);

        assertThat(guardians.revoke(MINOR, verify(FATHER))).isEqualTo(new GuardianConsentService.Revoked(1, waitingBefore));
        assertThat(orderStatus(no)).isEqualTo("PAYMENT_EXPIRED");
        assertThat(payStatus(p)).isEqualTo("EXPIRED:ORDER_EXPIRED");
        assertThat(reserved()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT STATUS_CHANGE_REASON_CN FROM ORD_ORDER_ITEM_STATUS_HIST h JOIN ORD_ORDER_ITEM i USING (ORDER_ITEM_ID) JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID"
                + " WHERE o.ORDER_NO = ? AND h.AFTER_STATUS_CD = 'PAYMENT_EXPIRED'", String.class, no)).contains("법정대리인");
        payments.confirm(MINOR, p, new PaymentConfirmRequest(pk, amt));
        assertThat(pg.calls(pk)).isZero();
        assertThat(code(this::amount)).isEqualTo(ErrorCode.MINOR_ORDER_NOT_ALLOWED);
        assertThat(last()).containsEntry("CONSENT_END_REASON_CD", "REVOKED").containsEntry("CONSENT_END_REQUEST_PATH_CD", "IDENTITY_VERIFICATION");
        assertThat(String.valueOf(last().get("PII_RETENTION_END_DT"))).as("max(종료 + 5년, 성년 도달 + 3년)").isEqualTo("2032-05-02");
        assertThat(code(() -> guardians.revoke(MINOR, verify(FATHER)))).isEqualTo(ErrorCode.GUARDIAN_CONSENT_NOT_FOUND);
    }

    @Test
    @DisplayName("철회 뒤 주문 정리가 실패해 주문이 남아 있어도: 결제 승인이 동의를 다시 읽어 PG를 부르지 않고 주문을 만료시킴")
    void approvalGate() {
        consent(null);
        long amt = amount();
        String no = order(amt, true), p = start(no), pk = "pk-" + p;
        jdbc.update("UPDATE MBR_LEGAL_GUARDIAN_CONSENT SET CONSENT_ENDED_AT = NOW(6), CONSENT_END_REASON_CD = 'REVOKED', CONSENT_END_REQUEST_PATH_CD = 'IDENTITY_VERIFICATION'"
                + " WHERE LEGAL_GUARDIAN_CONSENT_ID = ?", last().get("LEGAL_GUARDIAN_CONSENT_ID"));
        payments.confirm(MINOR, p, new PaymentConfirmRequest(pk, amt));
        assertThat(pg.calls(pk)).isZero();
        assertThat(orderStatus(no)).isEqualTo("PAYMENT_EXPIRED");
        assertThat(payStatus(p)).isEqualTo("EXPIRED:ORDER_EXPIRED");
    }

    @Test
    @DisplayName("승인이 먼저: PG가 응답하는 동안 거두면 철회는 받되 그 주문은 남기고, 승인되면 결제한 주문이 됨")
    void approvalFirst() throws Exception {
        consent(null);
        long amt = amount();
        String no = order(amt, true), p = start(no), pk = "pk-" + p;
        CountDownLatch inPg = new CountDownLatch(1), revoked = new CountDownLatch(1);
        pg.prepare(pk, r -> {
            inPg.countDown();
            try { revoked.await(30, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            return FakePgClient.cardApproval(r, OffsetDateTime.now());
        });
        ExecutorService ex = Executors.newSingleThreadExecutor();
        try {
            Future<?> f = ex.submit(() -> payments.confirm(MINOR, p, new PaymentConfirmRequest(pk, amt)));
            assertThat(inPg.await(30, TimeUnit.SECONDS)).isTrue();
            assertThat(guardians.revoke(MINOR, verify(FATHER))).isEqualTo(new GuardianConsentService.Revoked(0, waitingBefore + 1));
            assertThat(orderStatus(no)).isEqualTo("PAYMENT_PENDING");
            revoked.countDown();
            get(f);
        } finally {
            revoked.countDown();
            ex.shutdown();
            assertThat(ex.awaitTermination(40, TimeUnit.SECONDS)).as("뒤에서 도는 승인이 끝난 뒤에 자료를 지운다").isTrue();
        }
        assertThat(payStatus(p)).isEqualTo("APPROVED:-");
        assertThat(orderStatus(no)).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(pg.calls(pk)).isEqualTo(1);
    }

    @Test
    @DisplayName("결과 불명: 거둬도 그 주문을 만료시키지 않고 결과를 기다림. 새 주문은 막힘")
    void unknownResult() {
        consent(null);
        long amt = amount();
        String no = order(amt, true), p = start(no), pk = "pk-" + p;
        pg.prepare(pk, r -> { throw new PgUnknownResultException("timeout"); });
        payments.confirm(MINOR, p, new PaymentConfirmRequest(pk, amt));
        assertThat(payStatus(p)).startsWith("UNKNOWN");
        assertThat(guardians.revoke(MINOR, verify(FATHER))).isEqualTo(new GuardianConsentService.Revoked(0, waitingBefore + 1));
        assertThat(orderStatus(no)).isEqualTo("PAYMENT_PENDING");
        assertThat(payStatus(p)).startsWith("UNKNOWN");
        assertThat(code(() -> order(amt, true))).isEqualTo(ErrorCode.MINOR_ORDER_NOT_ALLOWED);
    }

    @Test
    @DisplayName("동시성: 철회와 결제 승인이 한꺼번에 8번. 언제나 [PG 부름 + 결제한 주문] 아니면 [PG 안 부름 + 만료된 주문]이고, 돈만 나간 주문도 교착도 없음")
    void revokeAndApproveTogether() throws Exception {
        int base = reserved(), paid = 0;
        for (int i = 0; i < 8; i++) {
            consent(null);
            long amt = amount();
            String no = order(amt, true), p = start(no), pk = "pk-" + p;
            IdentityTicket t = verify(FATHER);
            int wait = i * 4;   // 두 요청의 앞뒤를 조금씩 바꾼다
            List<Object> r = together(() -> { sleep(wait); return payments.confirm(MINOR, p, new PaymentConfirmRequest(pk, amt)); },
                    () -> { sleep(12); return guardians.revoke(MINOR, t); });
            assertThat(r).as("둘 다 오류 없이 끝남").noneMatch(x -> x instanceof Throwable);
            assertThat(last().get("CONSENT_END_REASON_CD")).isEqualTo("REVOKED");
            if (pg.calls(pk) == 1) {
                paid++;
                assertThat(payStatus(p)).isEqualTo("APPROVED:-");
                assertThat(orderStatus(no)).isEqualTo("SHIPMENT_REQUESTED");
            } else {
                assertThat(pg.calls(pk)).isZero();
                assertThat(payStatus(p)).isEqualTo("EXPIRED:ORDER_EXPIRED");
                assertThat(orderStatus(no)).isEqualTo("PAYMENT_EXPIRED");
            }
            assertThat(reserved()).as("결제한 주문만 재고를 잡고 있음").isEqualTo(base + paid);
        }
    }

    @Test
    @DisplayName("동시성: 철회와 주문 생성이 한꺼번에 6번. 거둔 뒤에 결제할 수 있는 주문이 남지 않음")
    void revokeAndOrderTogether() throws Exception {
        int base = reserved();
        for (int i = 0; i < 6; i++) {
            consent(null);
            long amt = amount();
            IdentityTicket t = verify(FATHER);
            int wait = i * 5;
            List<Object> r = together(() -> { sleep(wait); return order(amt, true); }, () -> { sleep(12); return guardians.revoke(MINOR, t); });
            assertThat(r.get(1)).isInstanceOf(GuardianConsentService.Revoked.class);
            if (!(r.get(0) instanceof String)) assertThat(((BusinessException) r.get(0)).code()).isEqualTo(ErrorCode.MINOR_ORDER_NOT_ALLOWED);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER WHERE MEMBER_ID = ? AND ORDER_ID > ? AND ORDER_STATUS_CD = 'PAYMENT_PENDING'", Integer.class, MINOR, maxOrderId)).isZero();
            assertThat(reserved()).isEqualTo(base);
        }
    }

    // ---------------------------------------------------------------- 끝나는 다른 길

    @Test
    @DisplayName("고객센터가 대신 거두면 처리한 관리자가 남고, 만 19세가 되면 동의가 끝나고 대리인 이름과 요청 IP가 모든 동의에서 지워짐")
    void otherEnds() {
        consent(null);
        guardians.revokeByAdmin(7, MINOR);
        assertThat(last()).containsEntry("CONSENT_END_REQUEST_PATH_CD", "CUSTOMER_SERVICE").containsEntry("CONSENT_ENDED_BY_ADMIN_USER_ID", 7L);
        consent(null);
        guardians.endOnAdulthood(MINOR, NOW);
        assertThat(last().get("CONSENT_ENDED_AT")).as("아직 미성년이면 그대로").isNull();
        jdbc.update("UPDATE MBR_MEMBER SET BIRTH_DT = '2007-12-06' WHERE MEMBER_ID = ?", MINOR);   // 오늘 만 19세
        assertThat(guardians.adultMembers(NOW.toLocalDate(), 0, 10)).contains(MINOR);
        guardians.endOnAdulthood(MINOR, NOW);
        assertThat(last()).containsEntry("CONSENT_END_REASON_CD", "ADULTHOOD").containsEntry("CONSENT_END_REQUEST_PATH_CD", "AUTOMATIC");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_LEGAL_GUARDIAN_CONSENT WHERE MEMBER_ID = ? AND (LEGAL_GUARDIAN_NM IS NOT NULL OR REQUEST_IP IS NOT NULL)", Integer.class, MINOR)).isZero();
        assertThat(guardians.adultMembers(NOW.toLocalDate(), 0, 10)).doesNotContain(MINOR);
        assertThat(GuardianConsentService.adulthood(LocalDate.of(2008, 2, 29))).isEqualTo("2027-03-01");
    }

    /** 두 일을 한꺼번에 시작하고 결과나 예외를 순서대로 돌려준다 */
    private List<Object> together(Callable<Object> a, Callable<Object> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> fs = new ArrayList<>();
            for (Callable<Object> c : List.of(a, b))
                fs.add(ex.submit(() -> { go.await(); try { return c.call(); } catch (Exception e) { return e; } }));
            go.countDown();
            return new ArrayList<>(List.of(get(fs.get(0)), get(fs.get(1))));
        } finally {
            ex.shutdown();
            assertThat(ex.awaitTermination(40, TimeUnit.SECONDS)).as("뒤에서 도는 승인이 끝난 뒤에 자료를 지운다").isTrue();
        }
    }
}
