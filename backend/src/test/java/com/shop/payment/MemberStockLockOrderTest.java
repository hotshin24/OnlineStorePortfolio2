package com.shop.payment;

import com.shop.NotificationInsertHook;
import com.shop.NotificationInsertHook.Mode;
import com.shop.TestcontainersConfiguration;
import com.shop.common.web.SalesChannel;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.mapper.NotificationMapper;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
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
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 회원 행 → 재고 행 잠금 순서 (3번 세션 교착 분석 01). 결제 승인 반영 T2가 재고 행을 잡은 채 청약 수신 확인 알림을 INSERT하는 순간
 * (알림 행 FK가 회원 행을 공유 잠금으로 확인한다) 같은 회원이 같은 SKU로 새 주문을 만들면(회원 행 배타 잠금 → 재고 행 대기) 교착이 생겼다.
 * 알림 요청에 멈춤 훅을 걸어 그 순간을 매번 만든다. 회원 1(PLATINUM)·회원 3이 코트 블랙 M(SKU 1) 1벌. 시각 2026-12-06 12:00 KST 고정.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, MemberStockLockOrderTest.FixedClock.class, com.shop.NotificationInsertHook.class})
class MemberStockLockOrderTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long SKU = 1;

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(ZonedDateTime.of(NOW, kst).toInstant(), kst);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired com.shop.payment.service.PaymentBatchService batch;
    @Autowired com.shop.payment.pg.FakePgClient pg;
    @Autowired org.testcontainers.mysql.MySQLContainer mysql;

    long maxOrderId;
    long maxSendId;
    List<Map<String, Object>> savedStock;

    @BeforeEach
    void save() {
        maxOrderId = jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class);
        maxSendId = jdbc.queryForObject("SELECT COALESCE(MAX(NOTIFICATION_SEND_ID), 0) FROM SYS_NOTIFICATION_SEND", Long.class);
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT FROM INV_STOCK");
    }

    @AfterEach
    void restore() {
        com.shop.NotificationInsertHook.reset();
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
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrderId);
        for (Map<String, Object> r : savedStock)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?, STOCK_QUANTITY_CHANGED_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"), r.get("SOLD_OUT_AT"),
                    r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("STOCK_ID"));
    }

    // ---------------------------------------------------------------- 도우미

    private static String key() {
        return UUID.randomUUID().toString();
    }

    /** 서버가 계산한 결제 금액 (등급 할인이 회원마다 다르다) */
    private long amount(long memberId) {
        return orders.quote(memberId, SalesChannel.APP, new OrderCreateService.QuoteRequest("BUY_NOW", List.of(new OrderCreateRequest.Line(SKU, 1)))).paymentAmt();
    }

    private OrderCreateRequest req(long memberId) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        return new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(SKU, 1)), amount(memberId), ad, "TERMS-2026-11");
    }

    private String newOrder(long memberId) {
        return orders.create(memberId, SalesChannel.APP, key(), "127.0.0.1", req(memberId)).orderNo();
    }

    private String startCard(long memberId, String orderNo) {
        return payments.start(memberId, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
    }

    /**
     * 결제 승인 반영 T2 안의 청약 수신 확인 알림 행 INSERT 직전에서 멈춘다. inT2가 열리면 T2가 그 지점에 있고, release를 열면 이어 간다.
     */
    /** 잠금을 기다리는 트랜잭션이 생길 때까지 최대 ms 동안 본다 */
    private boolean someoneWaits(long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            try (java.sql.Connection c = java.sql.DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword());
                 java.sql.ResultSet rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM information_schema.INNODB_TRX WHERE trx_state = 'LOCK WAIT'")) {
                rs.next();
                if (rs.getInt(1) > 0) return true;
            }
            Thread.sleep(150);   // INNODB_TRX는 0.1초 안에 다시 읽으면 예전 값을 돌려주고, 자주 읽는 동안은 갱신되지 않는다
        }
        return false;
    }

    private record Run(String paymentStatus, String newOrderNo, String paymentError, String orderError, boolean waited, long retries) {}

    /** payer의 주문 결제 승인 반영(T2)이 알림 요청에서 멈춘 사이 orderer가 같은 SKU를 새로 주문한다 */
    private Run race(long payer, long orderer) throws Exception {
        return race(payer, orderer, Mode.PAUSE_BEFORE);
    }

    private Run race(long payer, long orderer, NotificationInsertHook.Mode mode) throws Exception {
        String type = mode == Mode.PAUSE_AFTER ? NotificationType.ORD_CONTRACT_DOCUMENT.name() : NotificationType.ORD_ORDER_RECEIPT.name();
        String o1 = newOrder(payer);
        String pay = startCard(payer, o1);
        long retries0 = com.shop.common.persistence.LockConflictRetry.retryCount();
        CountDownLatch inT2 = new CountDownLatch(1), release = new CountDownLatch(1);
        NotificationInsertHook.arm(type, mode, inT2, release);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            Future<String> fPay = ex.submit(() -> payments.confirm(payer, pay, new PaymentConfirmRequest("pk-" + key(), amount(payer))).paymentStatusCd);
            assertThat(inT2.await(20, TimeUnit.SECONDS)).as("T2가 알림 요청에 닿음").isTrue();
            Future<String> fOrder = ex.submit(() -> newOrder(orderer));
            boolean waited = someoneWaits(3000);
            release.countDown();
            String ps = null, on = null, pe = null, oe = null;
            try { ps = fPay.get(30, TimeUnit.SECONDS); } catch (java.util.concurrent.ExecutionException e) { pe = describe(e.getCause()); }
            try { on = fOrder.get(30, TimeUnit.SECONDS); } catch (java.util.concurrent.ExecutionException e) { oe = describe(e.getCause()); }
            return new Run(ps, on, pe, oe, waited, com.shop.common.persistence.LockConflictRetry.retryCount() - retries0);
        } finally {
            release.countDown();
            ex.shutdownNow();
        }
    }

    private static String describe(Throwable t) {
        StringBuilder b = new StringBuilder(t.getClass().getSimpleName());
        for (Throwable c = t.getCause(); c != null; c = c.getCause()) b.append(" <- ").append(c.getClass().getSimpleName()).append(": ").append(c.getMessage());
        return b.toString();
    }

    /** 재고 할당·예약 = 진행 중 확보 합계 (SKU 1의 현재고 행마다) */
    private void assertStockMatchesCommitments() {
        List<Map<String, Object>> bad = jdbc.queryForList("""
                SELECT s.STOCK_ID, s.RESERVED_QTY, s.ALLOCATED_QTY,
                       COALESCE(SUM(CASE WHEN c.STOCK_COMMITMENT_STATUS_CD = 'RESERVED' THEN c.REMAINING_COMMITTED_QTY END), 0) AS R,
                       COALESCE(SUM(CASE WHEN c.STOCK_COMMITMENT_STATUS_CD = 'ALLOCATED' THEN c.REMAINING_COMMITTED_QTY END), 0) AS A
                  FROM INV_STOCK s LEFT JOIN INV_STOCK_COMMITMENT c ON c.STOCK_ID = s.STOCK_ID
                 WHERE s.SKU_ID = ?
                 GROUP BY s.STOCK_ID, s.RESERVED_QTY, s.ALLOCATED_QTY
                HAVING s.RESERVED_QTY <> R OR s.ALLOCATED_QTY <> A""", SKU);
        assertThat(bad).isEmpty();
    }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("같은 회원: 결제 승인 반영 T2가 알림 요청 지점에 있을 때 같은 SKU 새 주문 → 교착 없이 둘 다 성공")
    void sameMemberOrderWhilePaymentApplies() throws Exception {
        for (int i = 0; i < 3; i++) {
            Run r = race(1, 1);
            System.out.println("[재현] 같은 회원 " + (i + 1) + "회차: " + r);
            assertThat(r.paymentError()).as("결제 승인 반영 오류").isNull();
            assertThat(r.orderError()).as("주문 생성 오류").isNull();
            assertThat(r.paymentStatus()).isEqualTo("APPROVED");
            assertThat(r.newOrderNo()).isNotNull();
            assertThat(r.retries()).as("교착 재시도 없이").isZero();
            assertStockMatchesCommitments();
        }
    }

    @Test
    @DisplayName("다른 회원: 같은 상황에서 다른 회원의 같은 SKU 새 주문 → 교착 없이 둘 다 성공 (회귀)")
    void otherMemberOrderWhilePaymentApplies() throws Exception {
        for (int i = 0; i < 2; i++) {
            Run r = race(1, 3);
            System.out.println("[재현] 다른 회원 " + (i + 1) + "회차: " + r);
            assertThat(r.paymentError()).isNull();
            assertThat(r.orderError()).isNull();
            assertThat(r.paymentStatus()).isEqualTo("APPROVED");
            assertStockMatchesCommitments();
        }
    }

    @Test
    @DisplayName("같은 회원: T2가 알림 행 INSERT 뒤(회원 공유 잠금 보유) 멈춰 있을 때 새 주문은 회원 행에서 기다렸다가 성공")
    void sameMemberOrderAfterNoticeInsert() throws Exception {
        Run r = race(1, 1, Mode.PAUSE_AFTER);
        System.out.println("[재현] 알림 INSERT 뒤: " + r);
        assertThat(r.paymentError()).isNull();
        assertThat(r.orderError()).isNull();
        assertThat(r.paymentStatus()).isEqualTo("APPROVED");
        assertStockMatchesCommitments();
    }

    @Test
    @DisplayName("PG 승인 뒤 내부 반영(T2)이 되돌려지면: 결제는 승인 요청 중으로 남고 재고·알림·출고 요청은 없음 → 결과 불명 조회 배치가 한 번만 반영")
    void pgApprovedButApplyRolledBackRecovers() {
        String o1 = newOrder(1);
        String pay = startCard(1, o1);
        String pk = "pk-" + key();
        NotificationInsertHook.arm(NotificationType.ORD_ORDER_RECEIPT.name(), Mode.FAIL, null, null);
        Throwable err = null;
        try {
            payments.confirm(1, pay, new PaymentConfirmRequest(pk, amount(1)));
        } catch (RuntimeException e) {
            err = e;
        }
        NotificationInsertHook.reset();
        assertThat(err).as("T2 오류가 호출자에게 전달").isNotNull();
        Map<String, Object> p = jdbc.queryForMap("SELECT PAYMENT_ID, PAYMENT_STATUS_CD, APPROVAL_REQUESTED_AT FROM PAY_PAYMENT WHERE PAYMENT_NO = ?", pay);
        assertThat(p.get("PAYMENT_STATUS_CD")).isEqualTo("AUTHENTICATED");
        assertThat(p.get("APPROVAL_REQUESTED_AT")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_NO = ?", String.class, o1)).isEqualTo("PAYMENT_PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", Integer.class, maxSendId)).isZero();
        assertStockMatchesCommitments();

        // 결과 불명 전환 시간이 지난 뒤 조회 배치가 PG 승인을 반영한다
        jdbc.update("UPDATE PAY_PAYMENT SET APPROVAL_REQUESTED_AT = ? WHERE PAYMENT_NO = ?", NOW.minusMinutes(5), pay);
        pg.prepareInquiry(pk, req -> com.shop.payment.pg.FakePgClient.cardApproval(new com.shop.payment.pg.FakePgClient.Request("TOSS_PAYMENTS", pk, pay, amount(1)),
                java.time.OffsetDateTime.parse("2026-12-06T11:58:00+09:00")));
        batch.inquireUnknownApprovals();
        batch.inquireUnknownApprovals();   // 두 번 돌아도 한 번만 반영
        assertThat(jdbc.queryForObject("SELECT PAYMENT_STATUS_CD FROM PAY_PAYMENT WHERE PAYMENT_NO = ?", String.class, pay)).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_NO = ?", String.class, o1)).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND SEND_KEY_VAL LIKE 'ORD_%'",
                Integer.class, maxSendId)).as("청약 수신 확인·계약 서면 각 1건").isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = (SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?)",
                Integer.class, o1)).isEqualTo(1);
        assertStockMatchesCommitments();
    }

    @Test
    @DisplayName("재시도 (구현 IM-973 A): PG 승인 뒤 반영 T2가 교착으로 한 번 되돌려지면 PG를 다시 부르지 않고 T2만 다시 해 승인 반영, 알림 2건")
    void applyRetriedAfterDeadlock() {
        String o1 = newOrder(1);
        String pay = startCard(1, o1);
        String pk = "pk-" + key();
        long retries0 = com.shop.common.persistence.LockConflictRetry.retryCount();
        NotificationInsertHook.arm(NotificationType.ORD_ORDER_RECEIPT.name(), Mode.DEADLOCK_ONCE, null, null);
        assertThat(payments.confirm(1, pay, new PaymentConfirmRequest(pk, amount(1))).paymentStatusCd).isEqualTo("APPROVED");
        assertThat(com.shop.common.persistence.LockConflictRetry.retryCount() - retries0).isEqualTo(1);
        assertThat(pg.calls(pk)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_NO = ?", String.class, o1)).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND SEND_KEY_VAL LIKE 'ORD_%'",
                Integer.class, maxSendId)).isEqualTo(2);
        assertStockMatchesCommitments();
    }
}
