package com.shop.inventory;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.CommitmentRow;
import com.shop.inventory.service.StockCommitmentService;
import com.shop.inventory.service.StockCommitmentService.ReleaseLine;
import com.shop.inventory.service.StockCommitmentService.ReleaseReason;
import com.shop.inventory.service.StockCommitmentService.ReserveLine;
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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 재고 확보·해제·할당 (IM-38~IM-43). 테스트 데이터 현재고: 1 이천 코트 블랙 M(정상 23, 할당 2, 안전 5 → 일반 주문 가능 16), 6 부산 같은 SKU(가능 1),
 * 3 이천 코트 크림 M(가능 7), 4 이천 니트 네이비 M(가능 36), 5 이천 니트 네이비 L(가능 6), 8 부산 크림 M(가능 0).
 * 테스트 주문 상품 ID는 9000번대(확보 행은 주문 상품 FK가 없다). 테스트마다 현재고 행을 저장해 두고 끝나면 되돌린다(동시성 테스트가 커밋하므로).
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, StockCommitmentTest.FixedClock.class})
class StockCommitmentTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(ZonedDateTime.of(NOW, kst).toInstant(), kst);
        }
    }

    @Autowired StockCommitmentService service;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    List<Map<String, Object>> saved;

    @BeforeEach
    void save() {
        saved = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, SAFETY_STOCK_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT FROM INV_STOCK");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID >= 9000");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID >= 9000");
        for (Map<String, Object> r : saved)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, SAFETY_STOCK_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?, STOCK_QUANTITY_CHANGED_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("SAFETY_STOCK_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"),
                    r.get("SOLD_OUT_AT"), r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("STOCK_ID"));
    }

    private <T> T inTx(Supplier<T> work) {
        return tx.execute(s -> work.get());
    }

    private Map<String, Object> stock(long id) {
        return jdbc.queryForMap("SELECT RESERVED_QTY, ALLOCATED_QTY, GENERAL_ORDERABLE_QTY, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT FROM INV_STOCK WHERE STOCK_ID = ?", id);
    }

    private static int i(Object o) { return ((Number) o).intValue(); }

    private static ErrorCode code(Runnable r) {
        try { r.run(); } catch (BusinessException e) { return e.code(); }
        throw new AssertionError("예외가 나지 않음");
    }

    @Test
    @DisplayName("확보: 출고 센터 행에서 예약을 더하고 일반 주문 가능 수량이 준다")
    void reserveFulfillment() {
        List<CommitmentRow> cs = inTx(() -> service.reserve(List.of(new ReserveLine(9001, 3, 3))));
        assertThat(cs.get(0).stockId).isEqualTo(3L);
        Map<String, Object> s = stock(3);
        assertThat(i(s.get("RESERVED_QTY"))).isEqualTo(3);
        assertThat(i(s.get("GENERAL_ORDERABLE_QTY"))).isEqualTo(4);
        assertThat(s.get("STOCK_QUANTITY_CHANGED_AT")).isEqualTo(NOW);
        Map<String, Object> c = jdbc.queryForMap("SELECT * FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = 9001");
        assertThat(c.get("STOCK_COMMITMENT_STATUS_CD")).isEqualTo("RESERVED");
        assertThat(i(c.get("REMAINING_COMMITTED_QTY"))).isEqualTo(3);
        assertThat(i(c.get("SAFETY_STOCK_USED_QTY"))).isZero();
    }

    @Test
    @DisplayName("확보: 출고 센터가 수량 전체를 못 채우면 보관 센터에서 전체를, 둘 다 못 채우면 품절 (IC-356 A)")
    void reserveStorageFallback() {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 30 WHERE STOCK_ID = 6"); // 부산 블랙 M 가능 28
        List<CommitmentRow> cs = inTx(() -> service.reserve(List.of(new ReserveLine(9001, 1, 20))));
        assertThat(cs.get(0).stockId).isEqualTo(6L); // 이천 16으로는 20을 못 채움, 나눠 잡지 않음
        assertThat(i(stock(1).get("RESERVED_QTY"))).isZero();
        assertThat(code(() -> inTx(() -> service.reserve(List.of(new ReserveLine(9002, 1, 29)))))).isEqualTo(ErrorCode.OUT_OF_STOCK);
    }

    @Test
    @DisplayName("한 품목이라도 품절이면 전부 되돌린다 (4-12 A)")
    void allOrNothing() {
        ErrorCode e = code(() -> inTx(() -> service.reserve(List.of(new ReserveLine(9001, 4, 2), new ReserveLine(9002, 3, 8)))));
        assertThat(e).isEqualTo(ErrorCode.OUT_OF_STOCK);
        assertThat(i(stock(4).get("RESERVED_QTY"))).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID >= 9000", Integer.class)).isZero();
    }

    @Test
    @DisplayName("같은 주문 상품을 다시 부르면 같은 확보를 돌려주고, 수량이 다르면 오류 (IM-40 A)")
    void reserveAgain() {
        long id = inTx(() -> service.reserve(List.of(new ReserveLine(9001, 5, 2)))).get(0).stockCommitmentId;
        long again = inTx(() -> service.reserve(List.of(new ReserveLine(9001, 5, 2)))).get(0).stockCommitmentId;
        assertThat(again).isEqualTo(id);
        assertThat(i(stock(5).get("RESERVED_QTY"))).isEqualTo(2);
        assertThat(code(() -> inTx(() -> service.reserve(List.of(new ReserveLine(9001, 5, 3)))))).isEqualTo(ErrorCode.COMMITMENT_MISMATCH);
    }

    @Test
    @DisplayName("품절 시작 일시: 0이 되는 확보에서 채우고 해제로 양수가 되면 비운다 (IC-73 A)")
    void soldOutAt() {
        inTx(() -> service.reserve(List.of(new ReserveLine(9001, 5, 6))));
        assertThat(stock(5).get("SOLD_OUT_AT")).isEqualTo(NOW);
        inTx(() -> { service.release(List.of(new ReleaseLine(9001, 2, "ORDER_CANCEL:9:9001")), ReleaseReason.ORDER_CANCELED); return null; });
        Map<String, Object> s = stock(5);
        assertThat(s.get("SOLD_OUT_AT")).isNull();
        assertThat(i(s.get("RESERVED_QTY"))).isEqualTo(4);
        Map<String, Object> c = jdbc.queryForMap("SELECT * FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = 9001");
        assertThat(c.get("STOCK_COMMITMENT_STATUS_CD")).isEqualTo("RESERVED");
        assertThat(i(c.get("REMAINING_COMMITTED_QTY"))).isEqualTo(4);
    }

    @Test
    @DisplayName("결제 완료 할당과 해제: 예약 → 할당, 같은 요청 키는 한 번만, 결제 만료는 할당을 풀지 못함")
    void allocateAndRelease() {
        inTx(() -> service.reserve(List.of(new ReserveLine(9001, 4, 3), new ReserveLine(9002, 3, 1))));
        inTx(() -> { service.allocate(List.of(9001L, 9002L)); return null; });
        inTx(() -> { service.allocate(List.of(9001L)); return null; }); // 재시도는 그대로
        Map<String, Object> s = stock(4);
        assertThat(i(s.get("RESERVED_QTY"))).isZero();
        assertThat(i(s.get("ALLOCATED_QTY"))).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT STOCK_COMMITMENT_STATUS_CD FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = 9001", String.class)).isEqualTo("ALLOCATED");

        assertThat(code(() -> inTx(() -> { service.release(List.of(new ReleaseLine(9001, null, "PAY_EXPIRE:9")), ReleaseReason.PAYMENT_EXPIRED); return null; })))
                .isEqualTo(ErrorCode.COMMITMENT_MISMATCH);
        for (int k = 0; k < 2; k++) // 같은 키 두 번
            inTx(() -> { service.release(List.of(new ReleaseLine(9001, 1, "ORDER_CANCEL:9:9001")), ReleaseReason.ORDER_CANCELED); return null; });
        assertThat(i(stock(4).get("ALLOCATED_QTY"))).isEqualTo(2);
        Map<String, Object> e = jdbc.queryForMap("SELECT e.* FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c USING (STOCK_COMMITMENT_ID) WHERE c.ORDER_ITEM_ID = 9001");
        assertThat(e.get("BEFORE_STATUS_CD")).isEqualTo("ALLOCATED");
        assertThat(e.get("AFTER_STATUS_CD")).isEqualTo("ALLOCATED");
        assertThat(i(e.get("AFTER_REMAINING_COMMITTED_QTY"))).isEqualTo(2);

        inTx(() -> { service.release(List.of(new ReleaseLine(9001, null, "ORDER_CANCEL:9:9001:2")), ReleaseReason.ORDER_CANCELED); return null; });
        Map<String, Object> c = jdbc.queryForMap("SELECT * FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = 9001");
        assertThat(c.get("STOCK_COMMITMENT_STATUS_CD")).isEqualTo("CLOSED");
        assertThat(c.get("CLOSED_AT")).isEqualTo(NOW);
        assertThat(i(stock(4).get("ALLOCATED_QTY"))).isZero();
    }

    @Test
    @DisplayName("호출자 트랜잭션 없이 부르면 거부 (IM-39 A)")
    void mandatoryTransaction() {
        assertThatThrownBy(() -> service.reserve(List.of(new ReserveLine(9001, 3, 1)))).isInstanceOf(IllegalTransactionStateException.class);
    }

    // ---- 동시성 (IM-43 A): 커밋하는 트랜잭션 두 개 ----

    private <T> List<Object> race(List<Callable<T>> jobs) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(jobs.size());
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Object>> fs = new ArrayList<>();
            for (Callable<T> j : jobs) fs.add(pool.submit(() -> { go.await(); try { return j.call(); } catch (BusinessException e) { return e.code(); } }));
            go.countDown();
            List<Object> out = new ArrayList<>();
            for (Future<Object> f : fs) out.add(f.get());
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("동시성: 가능 3인 SKU에 2개씩 동시 확보하면 하나만 성공 (초과 판매 방지)")
    void noOversell() throws Exception {
        jdbc.update("UPDATE INV_STOCK SET SAFETY_STOCK_QTY = 6 WHERE STOCK_ID = 3"); // 크림 M 가능 3, 부산 크림 M 가능 0
        List<Object> r = race(List.of(
                () -> inTx(() -> service.reserve(List.of(new ReserveLine(9001, 3, 2)))),
                () -> inTx(() -> service.reserve(List.of(new ReserveLine(9002, 3, 2))))));
        assertThat(r).filteredOn(x -> x == ErrorCode.OUT_OF_STOCK).hasSize(1);
        Map<String, Object> s = stock(3);
        assertThat(i(s.get("RESERVED_QTY"))).isEqualTo(2);
        assertThat(i(s.get("GENERAL_ORDERABLE_QTY"))).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성: 품목 순서를 거꾸로 담은 두 주문도 교착 없이 끝난다 (현재고 ID 오름차순, 4-12 A)")
    void noDeadlock() throws Exception {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 50 WHERE STOCK_ID = 3"); // 크림 M 가능 48, 니트 네이비 M 가능 36
        for (int round = 0; round < 10; round++) {
            long a = 9100 + round * 2L, b = a + 1;
            List<Object> r = race(List.of(
                    () -> inTx(() -> service.reserve(List.of(new ReserveLine(a, 3, 1), new ReserveLine(a + 1000, 4, 1)))),
                    () -> inTx(() -> service.reserve(List.of(new ReserveLine(b + 1000, 4, 1), new ReserveLine(b, 3, 1))))));
            assertThat(r).allMatch(x -> x instanceof List);
        }
        assertThat(i(stock(3).get("RESERVED_QTY"))).isEqualTo(20);
        assertThat(i(stock(4).get("RESERVED_QTY"))).isEqualTo(20);
    }
}
