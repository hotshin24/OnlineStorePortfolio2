package com.shop.inventory;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.SalesChannel;
import com.shop.inventory.service.StockTransferService;
import com.shop.inventory.service.StockTransferService.TransferView;
import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.order.service.OrderCancelService;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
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
import java.time.ZoneId;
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

/**
 * 창고 이동을 함께 기다리는 주문의 취소가 다른 처리와 겹칠 때 (STB-146, 구현자 11번이 쓴 시험. 정책만 보고 쓴 시험은 TransferReleaseAfterCancelTest).
 * 어느 쪽이 먼저여도 끝 상태가 같고, 교착으로 다시 시도한 것이 없어야 한다. 준비와 도우미는 그 시험과 같다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, TransferCancelRaceTest.FixedClock.class})
class TransferCancelRaceTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long MEMBER = 1, SKU = 1, ICH = 1, BSN = 2, ICH_STOCK = 1, BSN_STOCK = 6;

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock transferRaceClock() {
            return Clock.fixed(NOW.atZone(KST).toInstant(), KST);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired StockTransferService transfers;
    @Autowired OrderCreateService orders;
    @Autowired OrderCancelService cancels;
    @Autowired PaymentService payments;
    @Autowired NotificationSender sender;
    @Autowired FieldCipher cipher;

    /** 이천은 팔 수 있는 수량 0, 부산은 20: 주문이 부산 재고로 확보되어 이동에 실린다 */
    @BeforeEach
    void stocks() {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = RESERVED_QTY + ALLOCATED_QTY + SAFETY_STOCK_QTY, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?),"
                + " SOLD_OUT_AT = COALESCE(SOLD_OUT_AT, ?) WHERE STOCK_ID = ?", NOW.minusDays(30), NOW.minusHours(1), ICH_STOCK);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = RESERVED_QTY + ALLOCATED_QTY + SAFETY_STOCK_QTY + 20, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?),"
                + " SOLD_OUT_AT = NULL WHERE STOCK_ID = ?", NOW.minusDays(30), BSN_STOCK);
    }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("A의 취소와 도착이 겹쳐도 끝은 같다: B 할당 1장, 검수 대기 0, 판매로 1장 (다섯 번)")
    void cancelAndArriveAtOnce() throws Exception {
        for (int i = 0; i < 5; i++) {
            stocks();
            List<String> gap = ledgerGap();
            Paid a = paid(3), b = paid(1);
            long id = shipped(4);
            Stock before = stock(ICH_STOCK);
            both(() -> cancels.cancelByCustomer(MEMBER, a.orderNo()), () -> as(() -> transfers.arrive(id, 2, 2, UUID.randomUUID().toString())));
            assertReleasedToB(new Arrived(a, b, id, before, gap));
        }
    }

    @Test
    @DisplayName("함께 기다리던 A와 B가 동시에 취소해도 둘 다 취소되고 양품 2장은 모두 판매로 간다 (다섯 번)")
    void bothCancelAtOnce() throws Exception {
        for (int i = 0; i < 5; i++) {
            stocks();
            Arrived x = arrived(3, 1, 2, 2);
            both(() -> cancels.cancelByCustomer(MEMBER, x.a().orderNo()), () -> cancels.cancelByCustomer(MEMBER, x.b().orderNo()));
            for (Paid p : List.of(x.a(), x.b())) {
                assertThat(requestStatus(p)).isEqualTo("CANCELED");
                assertThat(refunds(p)).isEqualTo(1);
            }
            Stock after = stock(ICH_STOCK);
            assertThat(after.normal() - x.before().normal()).isEqualTo(2);
            assertThat(after.pending() - x.before().pending()).isZero();
            assertThat(after.allocated()).isEqualTo(x.before().allocated());
            assertThat(ledgerGap()).isEqualTo(x.gap());
            assertStockMatchesCommitments();
        }
    }

    @Test
    @DisplayName("더 올 물건이 있어 검수 대기가 모두 풀려도, 이미 와 있는 양품으로 채워지는 B는 바로 할당된다")
    void filledFromGoodsAlreadyHere() {
        List<String> gap = ledgerGap();
        Paid a = paid(3), b = paid(2);
        long id = shipped(5);
        Stock before = stock(ICH_STOCK);
        as(() -> transfers.arrive(id, 2, 1, UUID.randomUUID().toString()));
        assertThat(requestStatus(b)).isEqualTo("WAITING_STOCK");

        cancels.cancelByCustomer(MEMBER, a.orderNo());

        assertThat(commitment(b)).containsEntry("STOCK_COMMITMENT_STATUS_CD", "ALLOCATED").containsEntry("REMAINING_COMMITTED_QTY", 2);
        assertThat(requestStatus(b)).isEqualTo("READY");
        Stock after = stock(ICH_STOCK);
        assertThat(after.pending() - before.pending()).isZero();
        assertThat(after.orderable()).as("양품 2장은 모두 B의 몫").isEqualTo(before.orderable());
        assertThat(ledgerGap()).isEqualTo(gap);
        assertStockMatchesCommitments();
    }

    // ---------------------------------------------------------------- 도우미

    /** 등록하고 qty장 모두 출발 */
    private long shipped(int qty) {
        long id = as(() -> transfers.register(SKU, BSN, ICH, qty, LocalDate.of(2026, 12, 8))).inboundPlanId();
        assertThat(as(() -> transfers.dispatch(id, qty)).moved()).hasSize(2);
        return id;
    }

    /** 동시에 시작해 둘 다 오류 없이 끝나고, 교착으로 다시 시도한 것이 없다 */
    private void both(Runnable one, Runnable two) throws Exception {
        long retries = com.shop.common.persistence.LockConflictRetry.retryCount();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<?>> out = new java.util.ArrayList<>();
            for (Runnable r : List.of(one, two)) out.add(pool.submit(() -> { go.await(); r.run(); return null; }));
            go.countDown();
            for (Future<?> f : out) f.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(com.shop.common.persistence.LockConflictRetry.retryCount()).isEqualTo(retries);
    }

    record Paid(long orderId, String orderNo, long orderItemId, long requestId) {}

    record Stock(int normal, int defective, int pending, int allocated, int orderable) {}

    /** before = 도착 직전의 이천 현재고 */
    record Arrived(Paid a, Paid b, long transferId, Stock before, List<String> gap) {}

    /** A와 B를 모두 싣고 출발해 good + defective로 모두 도착했다. 아직 아무도 취소되지 않고 둘 다 기다린다 */
    private Arrived arrived(int aQty, int bQty, int good, int defective) {
        List<String> gap = ledgerGap();
        Paid a = paid(aQty), b = paid(bQty);
        long id = as(() -> transfers.register(SKU, BSN, ICH, aQty + bQty, LocalDate.of(2026, 12, 8))).inboundPlanId();
        assertThat(as(() -> transfers.dispatch(id, aQty + bQty)).moved()).as("두 주문이 모두 이동에 실림").hasSize(2);
        Stock before = stock(ICH_STOCK);
        as(() -> transfers.arrive(id, good, defective, UUID.randomUUID().toString()));
        for (Paid p : List.of(a, b)) {
            assertThat(requestStatus(p)).isEqualTo("WAITING_STOCK");
            assertThat(refunds(p)).as("도착만으로는 취소하지 않는다 (대기-58 B)").isZero();
        }
        return new Arrived(a, b, id, before, gap);
    }

    /** 3장 주문 A가 취소되고 양품 2장 가운데 1장은 B, 1장은 판매로 갔다 */
    private void assertReleasedToB(Arrived x) {
        assertThat(requestStatus(x.a())).isEqualTo("CANCELED");
        assertThat(refunds(x.a())).isEqualTo(1);
        assertThat(commitment(x.b())).as("B의 확보").containsEntry("STOCK_COMMITMENT_STATUS_CD", "ALLOCATED")
                .containsEntry("STOCK_ID", ICH_STOCK).containsEntry("REMAINING_COMMITTED_QTY", 1);
        assertThat(requestStatus(x.b())).as("B의 출고 요청").isEqualTo("READY");
        assertThat(refunds(x.b())).isZero();
        assertThat(canceledQty(x.b())).isZero();
        Stock after = stock(ICH_STOCK);
        assertThat(after.normal() - x.before().normal()).as("정상").isEqualTo(2);
        assertThat(after.defective() - x.before().defective()).as("불량").isEqualTo(2);
        assertThat(after.pending() - x.before().pending()).as("검수 대기").isZero();
        assertThat(after.allocated() - x.before().allocated()).as("할당").isEqualTo(1);
        assertThat(after.orderable() - x.before().orderable()).as("판매 가능").isEqualTo(1);
        TransferView t = transfers.detail(x.transferId()).transfer();
        assertThat(t.committedQty()).as("이동에 남은 확보").isZero();
        assertThat(t.shortageQty()).isZero();
        assertThat(ledgerGap()).as("원장 합계와 현재고의 차이는 처리 앞뒤가 같다").isEqualTo(x.gap());
        assertStockMatchesCommitments();
    }

    /** 회원 1이 코트 블랙 M을 qty벌 사서 결제하고 계약 서면을 교부한다 */
    private Paid paid(int qty) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                UUID.randomUUID().toString().substring(0, 8) + "호", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(SKU, qty));
        long amount = orders.quote(MEMBER, SalesChannel.APP, new OrderCreateService.QuoteRequest("BUY_NOW", lines)).paymentAmt();
        String orderNo = orders.create(MEMBER, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1",
                new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + UUID.randomUUID(), amount));
        long orderId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
        NotificationTestSupport.issueContract(sender, jdbc, cipher, orderId);
        return new Paid(orderId, orderNo, jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, orderId),
                jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, orderId));
    }

    /** 그 주문의 진행 중 확보 한 행 */
    private Map<String, Object> commitment(Paid p) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT CAST(STOCK_ID AS SIGNED) AS STOCK_ID, STOCK_COMMITMENT_STATUS_CD, REMAINING_COMMITTED_QTY FROM INV_STOCK_COMMITMENT"
                + " WHERE ORDER_ITEM_ID = ? AND STOCK_COMMITMENT_STATUS_CD <> 'CLOSED'", p.orderItemId());
        assertThat(rows).as("진행 중 확보").hasSize(1);
        return rows.getFirst();
    }

    private String requestStatus(Paid p) {
        return jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, p.requestId());
    }

    private int refunds(Paid p) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Integer.class, p.orderId());
    }

    private int canceledQty(Paid p) {
        return jdbc.queryForObject("SELECT CANCELED_QTY FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", Integer.class, p.orderItemId());
    }

    private Stock stock(long id) {
        return jdbc.queryForObject("SELECT NORMAL_QTY, DEFECTIVE_QTY, INSPECTION_PENDING_QTY, ALLOCATED_QTY, GENERAL_ORDERABLE_QTY FROM INV_STOCK WHERE STOCK_ID = ?",
                (rs, n) -> new Stock(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5)), id);
    }

    /** 현재고 − 원장 합계 (정상:검수 대기:불량). 시험 자료의 차이는 그대로 두고, 처리 앞뒤가 같은지 본다 */
    private List<String> ledgerGap() {
        return jdbc.queryForList("SELECT CONCAT_WS(':', s.STOCK_ID, s.NORMAL_QTY - COALESCE(SUM(l.NORMAL_DELTA_QTY), 0), s.INSPECTION_PENDING_QTY - COALESCE(SUM(l.INSPECTION_PENDING_DELTA_QTY), 0),"
                + " s.DEFECTIVE_QTY - COALESCE(SUM(l.DEFECTIVE_DELTA_QTY), 0)) FROM INV_STOCK s LEFT JOIN INV_STOCK_LEDGER l ON l.STOCK_ID = s.STOCK_ID WHERE s.SKU_ID = 1"
                + " GROUP BY s.STOCK_ID, s.NORMAL_QTY, s.INSPECTION_PENDING_QTY, s.DEFECTIVE_QTY ORDER BY s.STOCK_ID", String.class);
    }

    /** SKU 1 현재고마다 예약·할당 = 진행 중 확보 합계 */
    private void assertStockMatchesCommitments() {
        assertThat(jdbc.queryForList("""
                SELECT s.STOCK_ID FROM INV_STOCK s LEFT JOIN INV_STOCK_COMMITMENT c ON c.STOCK_ID = s.STOCK_ID
                 WHERE s.SKU_ID = 1 GROUP BY s.STOCK_ID, s.RESERVED_QTY, s.ALLOCATED_QTY
                HAVING s.RESERVED_QTY <> COALESCE(SUM(CASE WHEN c.STOCK_COMMITMENT_STATUS_CD = 'RESERVED' THEN c.REMAINING_COMMITTED_QTY END), 0)
                    OR s.ALLOCATED_QTY <> COALESCE(SUM(CASE WHEN c.STOCK_COMMITMENT_STATUS_CD = 'ALLOCATED' THEN c.REMAINING_COMMITTED_QTY END), 0)""")).isEmpty();
    }

    private static <T> T as(Callable<T> c) {
        return ActorContext.callAs(Actor.admin(21), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }
}
