package com.shop.inventory;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.inventory.domain.LedgerRow;
import com.shop.inventory.domain.StockExceptionRow;
import com.shop.inventory.mapper.StockMapper;
import com.shop.inventory.mapper.TransferMapper;
import com.shop.inventory.service.StockTransferService;
import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.order.service.OrderCancelService;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 도착·신규 주문·취소의 지정된 교차 지점과 실제 InnoDB 행 잠금 대기를 확인한다. 제품 코드는 바꾸지 않는다. */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, StockTransferTest.FixedClock.class, TransferArrivalOrderRaceTest.Hooks.class})
class TransferArrivalOrderRaceTest {
    @Autowired InventoryPolicy inventoryPolicy;

    private static final long SKU = 1, DEST = 1, SOURCE = 6;
    private static final ThreadLocal<String> ROLE = new ThreadLocal<>();
    private static final Map<String, Long> CONNECTIONS = new ConcurrentHashMap<>();
    private static volatile Gate gate;
    private record Gate(String role, String method, CountDownLatch reached, CountDownLatch release, AtomicBoolean once) {}

    @TestConfiguration(proxyBeanMethods = false)
    static class Hooks {
        @Bean
        static BeanPostProcessor arrivalOrderHooks(ObjectProvider<JdbcTemplate> jdbc) {
            return new BeanPostProcessor() {
                @Override public Object postProcessAfterInitialization(Object bean, String name) {
                    Class<?> type = bean instanceof StockMapper ? StockMapper.class : bean instanceof TransferMapper ? TransferMapper.class : null;
                    if (type == null) return bean;
                    return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
                        String role = ROLE.get();
                        if (role != null && (method.getName().equals("lockStocks") || method.getName().equals("findWaiting")))
                            CONNECTIONS.put(role, jdbc.getObject().queryForObject("SELECT CONNECTION_ID()", Long.class));
                        Object result;
                        try { result = method.invoke(bean, args); }
                        catch (InvocationTargetException e) { throw e.getCause(); }
                        Gate g = gate;
                        boolean targetStock = !method.getName().equals("lockStocks") || ((Collection<?>) args[0]).contains(DEST);
                        if (g != null && g.role().equals(role) && g.method().equals(method.getName()) && targetStock && g.once().compareAndSet(false, true)) {
                            g.reached().countDown();
                            if (!g.release().await(20, TimeUnit.SECONDS)) throw new AssertionError("시험 정지점이 20초 안에 풀리지 않음: " + role);
                        }
                        return result;
                    });
                }
            };
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MySQLContainer mysql;
    @Autowired StockMapper stocks;
    @Autowired StockTransferService transfers;
    @Autowired OrderCreateService orders;
    @Autowired OrderCancelService cancels;
    @Autowired PaymentService payments;
    @Autowired NotificationSender sender;
    @Autowired FieldCipher cipher;
    private final StockTransferTest fixture = new StockTransferTest();
    private com.shop.fixtures.AdultMemberFixture memberFixture;
    private ExecutorService pool;
    private JdbcTemplate observer;
    private long retries;
    private record Order(long member, String no, long item) {}
    private record Move(long plan, Order waiting, long waitingCommitment) {}
    private record Draft(long member, long amount, OrderCreateRequest request) {}

    @BeforeEach
    void prepare() {
        fixture.jdbc = jdbc;
        fixture.save();
        memberFixture = new com.shop.fixtures.AdultMemberFixture(jdbc);
        pool = Executors.newFixedThreadPool(7);
        observer = new JdbcTemplate(new DriverManagerDataSource(mysql.getJdbcUrl(), "root", mysql.getPassword()));
        gate = null;
        CONNECTIONS.clear();
        retries = LockConflictRetry.retryCount();
        jdbc.update("""
                UPDATE INV_STOCK s SET
                  RESERVED_QTY = (SELECT COALESCE(SUM(c.REMAINING_COMMITTED_QTY),0) FROM INV_STOCK_COMMITMENT c WHERE c.STOCK_ID=s.STOCK_ID AND c.STOCK_COMMITMENT_STATUS_CD='RESERVED'),
                  ALLOCATED_QTY = (SELECT COALESCE(SUM(c.REMAINING_COMMITTED_QTY),0) FROM INV_STOCK_COMMITMENT c WHERE c.STOCK_ID=s.STOCK_ID AND c.STOCK_COMMITMENT_STATUS_CD='ALLOCATED')
                 WHERE s.SKU_ID=1
                """);
        setAvailable(0);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY=NORMAL_QTY+20, SOLD_OUT_AT=NULL, FIRST_GENERAL_ORDERABLE_AT=COALESCE(FIRST_GENERAL_ORDERABLE_AT,?) WHERE STOCK_ID=?",
                StockTransferTest.NOW.minusDays(30), SOURCE);
        assertThat(n("SELECT GENERAL_ORDERABLE_QTY FROM INV_STOCK WHERE STOCK_ID=?", SOURCE)).isEqualTo(20);
        assertThat(n("SELECT COUNT(*) FROM INV_STOCK WHERE SKU_ID=1 AND ((FIRST_GENERAL_ORDERABLE_AT IS NOT NULL AND GENERAL_ORDERABLE_QTY=0)<>(SOLD_OUT_AT IS NOT NULL))")).isZero();
        balanceFixtureLedgers();
    }

    @AfterEach
    void restore() throws InterruptedException {
        Gate g = gate;
        if (g != null) g.release().countDown();
        gate = null;
        pool.shutdownNow();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).as("복원 전에 모든 작업 종료").isTrue();
        fixture.restore();
        memberFixture.close();
        CONNECTIONS.clear();
        ROLE.remove();
    }

    @Test
    void arrivalHoldsStockWhileNewOrderReallyWaits() throws Exception {
        Move move = move(1, 4);
        Draft draft = draft(3);
        arm("arrival", "lockStocks");
        Future<?> arrival = submit("arrival", () -> arrive(move, 4));
        reached();
        Future<Order> order = submit("new", () -> create(draft));
        waitOnStock("new", "arrival");
        release();
        arrival.get(30, TimeUnit.SECONDS);
        Order made = order.get(30, TimeUnit.SECONDS);
        assertThat(active(made).get("STOCK_ID")).isEqualTo(DEST);
        assertWaitingAllocated(move);
        invariants(move.plan());
    }

    @Test
    void newOrderHoldsStockWhileArrivalReallyWaits() throws Exception {
        Move move = move(1, 4);
        Draft draft = draft(3);
        arm("new", "lockStocks");
        Future<Order> order = submit("new", () -> create(draft));
        reached();
        Future<?> arrival = submit("arrival", () -> arrive(move, 4));
        waitOnStock("arrival", "new");
        release();
        Order made = order.get(30, TimeUnit.SECONDS);
        arrival.get(30, TimeUnit.SECONDS);
        assertThat(active(made).get("STOCK_ID")).isEqualTo(SOURCE);
        assertWaitingAllocated(move);
        invariants(move.plan());
    }

    @Test
    void fiveNewOrdersCannotTakeTheWaitingShareOrOversellThreeArrivals() throws Exception {
        Move move = move(1, 3);
        setAvailable(0);
        balanceFixtureLedgers();
        List<Long> members = memberFixture.create(5, StockTransferTest.NOW.toLocalDate());
        assertThat(members).as("경합용 서로 다른 성인 회원 5명").hasSize(5);
        List<Draft> drafts = members.stream().map(this::draft).toList();
        assertThat(n("SELECT SUM(GENERAL_ORDERABLE_QTY) FROM INV_STOCK WHERE SKU_ID=1")).isZero();
        arm("arrival", "lockStocks");
        Future<?> arrival = submit("arrival", () -> arrive(move, 3));
        reached();
        List<Future<Order>> buyers = new ArrayList<>();
        for (int i = 0; i < drafts.size(); i++) {
            int index = i;
            buyers.add(submit("new-" + i, () -> {
                try { return create(drafts.get(index)); }
                catch (BusinessException e) { if (e.code() != ErrorCode.OUT_OF_STOCK) throw e; return null; }
            }));
        }
        for (int i = 0; i < 5; i++) waitOnStock("new-" + i, "arrival");
        release();
        arrival.get(30, TimeUnit.SECONDS);
        List<Order> accepted = new ArrayList<>();
        for (Future<Order> f : buyers) { Order o = f.get(30, TimeUnit.SECONDS); if (o != null) accepted.add(o); }
        assertThat(accepted).as("3장 가운데 선행 확보 1장을 뺀 2장만 신규 판매").hasSize(2);
        accepted.forEach(o -> assertThat(active(o)).containsEntry("STOCK_COMMITMENT_STATUS_CD", "RESERVED").containsEntry("STOCK_ID", DEST));
        assertWaitingAllocated(move);
        assertThat(n("SELECT GENERAL_ORDERABLE_QTY FROM INV_STOCK WHERE STOCK_ID=?", DEST)).isZero();
        invariants(move.plan());
    }

    @Test
    void cancellationBetweenWaitingSnapshotAndLockIsReadAgain() throws Exception {
        Move move = move(1, 3);
        arm("arrival", "findWaiting");
        Future<?> arrival = submit("arrival", () -> arrive(move, 3));
        reached();
        submit("cancel", () -> { cancels.cancelByCustomer(1, move.waiting().no()); return null; }).get(30, TimeUnit.SECONDS);
        assertThat(n("SELECT REMAINING_COMMITTED_QTY FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_ID=?", move.waitingCommitment())).isZero();
        release();
        arrival.get(30, TimeUnit.SECONDS);
        assertThat(n("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT_EVENT WHERE STOCK_COMMITMENT_ID=? AND STOCK_COMMITMENT_EVENT_TYPE_CD='TO_ON_HAND'", move.waitingCommitment())).isZero();
        assertThat(n("SELECT GENERAL_ORDERABLE_QTY FROM INV_STOCK WHERE STOCK_ID=?", DEST)).isEqualTo(3);
        assertThat(n("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_ID=? AND STOCK_COMMITMENT_STATUS_CD='CLOSED' AND REMAINING_COMMITTED_QTY=0", move.waitingCommitment())).isEqualTo(1);
        invariants(move.plan());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void sequentialControl(boolean arrivalFirst) {
        Move move = move(1, 4);
        Draft draft = draft(3);
        Order made;
        if (arrivalFirst) { arrive(move, 4); made = create(draft); }
        else { made = create(draft); arrive(move, 4); }
        assertThat(active(made).get("STOCK_ID")).isEqualTo(arrivalFirst ? DEST : SOURCE);
        assertWaitingAllocated(move);
        invariants(move.plan());
    }

    private Move move(int waitingQty, int shippedQty) {
        Draft d = draft(1, waitingQty);
        Order old = create(d);
        String payment = payments.start(1, old.no(), SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(1, payment, new PaymentConfirmRequest("pk-" + UUID.randomUUID(), d.amount()));
        long orderId = n("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO=?", old.no());
        NotificationTestSupport.issueContract(sender, jdbc, cipher, orderId);
        long plan = admin(() -> transfers.register(SKU, 2, 1, shippedQty, LocalDate.of(2026, 12, 8))).inboundPlanId();
        assertThat(admin(() -> transfers.dispatch(plan, shippedQty)).moved()).hasSize(1);
        long commitment = n("SELECT STOCK_COMMITMENT_ID FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID=? AND STOCK_COMMITMENT_STATUS_CD='WAITING_INBOUND'", old.item());
        assertThatThrownBy(() -> admin(() -> transfers.dispatch(plan, shippedQty))).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.TRANSFER_STATE_CONFLICT));
        assertThat(n("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT WHERE INBOUND_PLAN_ID=? AND STOCK_COMMITMENT_STATUS_CD='WAITING_INBOUND'", plan)).isEqualTo(1);
        return new Move(plan, old, commitment);
    }

    private Draft draft(long member) { return draft(member, 1); }
    private Draft draft(long member, int qty) {
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(SKU, qty));
        long amount = orders.quote(member, SalesChannel.APP, new OrderCreateService.QuoteRequest("BUY_NOW", lines)).paymentAmt();
        var address = new OrderCreateRequest.Address("김경합", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, UUID.randomUUID() + "호", "DOOR", null, null, null, null);
        return new Draft(member, amount, new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, address, "TERMS-2026-11"));
    }
    private Order create(Draft draft) {
        String no = orders.create(draft.member(), SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", draft.request()).orderNo();
        long item = n("SELECT i.ORDER_ITEM_ID FROM ORD_ORDER_ITEM i JOIN ORD_ORDER o ON o.ORDER_ID=i.ORDER_ID WHERE o.ORDER_NO=?", no);
        return new Order(draft.member(), no, item);
    }
    private Object arrive(Move move, int qty) { return admin(() -> transfers.arrive(move.plan(), qty, 0, UUID.randomUUID().toString())); }
    private Map<String, Object> active(Order order) { return jdbc.queryForMap("SELECT CAST(STOCK_ID AS SIGNED) AS STOCK_ID, STOCK_COMMITMENT_STATUS_CD FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID=? AND STOCK_COMMITMENT_STATUS_CD<>'CLOSED'", order.item()); }
    private void assertWaitingAllocated(Move move) {
        assertThat(n("SELECT STOCK_COMMITMENT_ID FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID=? AND STOCK_COMMITMENT_STATUS_CD='ALLOCATED'", move.waiting().item())).isEqualTo(move.waitingCommitment());
        assertThat(n("SELECT REMAINING_COMMITTED_QTY FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_ID=?", move.waitingCommitment())).isEqualTo(1);
    }

    private void setAvailable(int qty) {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY=RESERVED_QTY+ALLOCATED_QTY+SAFETY_STOCK_QTY+?, SOLD_OUT_AT=?, FIRST_GENERAL_ORDERABLE_AT=COALESCE(FIRST_GENERAL_ORDERABLE_AT,?) WHERE SKU_ID=1", qty,
                qty == 0 ? StockTransferTest.NOW.minusHours(1) : null, StockTransferTest.NOW.minusDays(30));
    }
    /** 원천 데이터의 원장 차이를 시험 시작 때만 명시적 실사 원장으로 맞춘다. 시험 뒤의 차이를 기대값으로 흡수하지 않는다. */
    private void balanceFixtureLedgers() {
        for (Map<String, Object> r : jdbc.queryForList("SELECT s.STOCK_ID, s.NORMAL_QTY-COALESCE((SELECT SUM(l.NORMAL_DELTA_QTY) FROM INV_STOCK_LEDGER l WHERE l.STOCK_ID=s.STOCK_ID),0) AS GAP FROM INV_STOCK s WHERE s.SKU_ID=1")) {
            int gap = ((Number) r.get("GAP")).intValue();
            if (gap == 0) continue;
            admin(() -> {
                long stockId = ((Number) r.get("STOCK_ID")).longValue();
                StockExceptionRow exception = stocks.lockCheckingFieldException(stockId);
                if (exception == null) {
                    exception = new StockExceptionRow();
                    exception.stockId = stockId; exception.detectedAt = StockTransferTest.NOW; exception.handlingCn = "동시 시험의 시작 원장 맞춤";
                    stocks.insertFieldException(exception);
                }
                LedgerRow ledger = new LedgerRow();
                ledger.stockId = exception.stockId; ledger.stockExceptionId = exception.stockExceptionId; ledger.stockLedgerReasonCd = "STOCKTAKE_ADJUSTMENT";
                ledger.adjustmentDetailReasonCd = "INPUT_ERROR"; ledger.ledgerKeyVal = "RACE_FIXTURE:" + UUID.randomUUID(); ledger.normalDeltaQty = gap;
                // 근거: inv_content.py IC-110 A·IC-111 A — 실사 조정에는 요청자와 적용 승인 기준을 기록한다.
                ledger.requestedByAdminUserId = 21L;
                ledger.approvalThresholdQty = inventoryPolicy.stocktakeApprovalQty();
                if (Math.abs((long) gap) > ledger.approvalThresholdQty) ledger.approvedByAdminUserId = 22L;
                ledger.businessDt = StockTransferTest.NOW.toLocalDate(); ledger.reasonNoteCn = "시험 시작 자료의 원장 맞춤"; stocks.insertLedger(ledger);
                return null;
            });
        }
        assertThat(n("SELECT COUNT(*) FROM INV_STOCK s WHERE s.SKU_ID=1 AND s.NORMAL_QTY<>COALESCE((SELECT SUM(l.NORMAL_DELTA_QTY) FROM INV_STOCK_LEDGER l WHERE l.STOCK_ID=s.STOCK_ID),0)")).isZero();
    }

    private void invariants(long plan) {
        assertThat(n("SELECT COUNT(*) FROM INV_STOCK s WHERE s.SKU_ID=1 AND (s.NORMAL_QTY<>COALESCE((SELECT SUM(l.NORMAL_DELTA_QTY) FROM INV_STOCK_LEDGER l WHERE l.STOCK_ID=s.STOCK_ID),0) OR s.GENERAL_ORDERABLE_QTY<0)")).isZero();
        assertThat(jdbc.queryForList("""
                SELECT s.STOCK_ID FROM INV_STOCK s LEFT JOIN INV_STOCK_COMMITMENT c ON c.STOCK_ID=s.STOCK_ID WHERE s.SKU_ID=1
                 GROUP BY s.STOCK_ID,s.RESERVED_QTY,s.ALLOCATED_QTY
                HAVING s.RESERVED_QTY<>COALESCE(SUM(CASE WHEN c.STOCK_COMMITMENT_STATUS_CD='RESERVED' THEN c.REMAINING_COMMITTED_QTY END),0)
                    OR s.ALLOCATED_QTY<>COALESCE(SUM(CASE WHEN c.STOCK_COMMITMENT_STATUS_CD='ALLOCATED' THEN c.REMAINING_COMMITTED_QTY END),0)
                """)).isEmpty();
        assertThat(n("SELECT COMMITTED_QTY FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID=?", plan)).isEqualTo(n("SELECT COALESCE(SUM(REMAINING_COMMITTED_QTY),0) FROM INV_STOCK_COMMITMENT WHERE INBOUND_PLAN_ID=? AND STOCK_COMMITMENT_STATUS_CD IN ('RESERVED_INBOUND','WAITING_INBOUND')", plan));
        assertThat(jdbc.queryForList("SELECT STOCK_COMMITMENT_ID FROM INV_STOCK_COMMITMENT_EVENT WHERE FROM_INBOUND_PLAN_ID=? AND STOCK_COMMITMENT_EVENT_TYPE_CD='TO_ON_HAND' GROUP BY STOCK_COMMITMENT_ID HAVING COUNT(*)>1", plan)).isEmpty();
        assertThat(LockConflictRetry.retryCount()).as("교착을 재시도로 가리지 않음").isEqualTo(retries);
    }

    private void arm(String role, String method) { CONNECTIONS.clear(); gate = new Gate(role, method, new CountDownLatch(1), new CountDownLatch(1), new AtomicBoolean()); }
    private void reached() throws InterruptedException { assertThat(gate.reached().await(15, TimeUnit.SECONDS)).as("지정한 매퍼 호출 뒤 정지").isTrue(); }
    private void release() { gate.release().countDown(); }
    private void waitOnStock(String waiting, String blocking) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < end) {
            Long waiter = CONNECTIONS.get(waiting), blocker = CONNECTIONS.get(blocking);
            if (waiter != null && blocker != null && observer.queryForObject("""
                    SELECT COUNT(*) FROM performance_schema.data_lock_waits w
                      JOIN performance_schema.threads rt ON rt.THREAD_ID=w.REQUESTING_THREAD_ID
                      JOIN performance_schema.threads bt ON bt.THREAD_ID=w.BLOCKING_THREAD_ID
                      JOIN performance_schema.data_locks l ON l.ENGINE=w.ENGINE AND l.ENGINE_LOCK_ID=w.REQUESTING_ENGINE_LOCK_ID
                     WHERE rt.PROCESSLIST_ID=? AND bt.PROCESSLIST_ID=? AND l.OBJECT_NAME='INV_STOCK' AND l.INDEX_NAME='PRIMARY' AND l.LOCK_DATA=?
                    """, Long.class, waiter, blocker, String.valueOf(DEST)) > 0) return;
            Thread.sleep(20);
        }
        throw new AssertionError("INV_STOCK[" + DEST + "] 실제 잠금 대기를 확인하지 못함: " + waiting + " -> " + blocking);
    }
    private <T> Future<T> submit(String role, Callable<T> work) { return pool.submit(() -> { ROLE.set(role); try { return work.call(); } finally { ROLE.remove(); } }); }
    private long n(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private static <T> T admin(Callable<T> work) { return ActorContext.callAs(Actor.admin(21), () -> { try { return work.call(); } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); } }); }
}
