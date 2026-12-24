package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.query.AdminQueryService;
import com.shop.admin.query.AdminQueryService.Paging;
import com.shop.admin.query.AdminQueryService.ShipmentSearch;
import com.shop.common.code.CodeCache;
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
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.context.transaction.BeforeTransaction;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 출고 기한 임박(정책값 SHIP_DUE_APPROACHING_HOURS)과 당일 출고 마감 지난 미지시(SHIP_CUTOFF_TIME) (구현 IM-964 B, DC-49 A, CM-46 A·CM-47 A).
 * 테스트 데이터 출고 요청 4(이천, 주문 5)의 기한·결제 완료 일시를 바꿔 보고 트랜잭션을 되돌린다. 달력: 12-04(금)·12-07(월) 출고 작업일, 12-05·06 주말.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Transactional
@Import({TestcontainersConfiguration.class, ShipCutoffTest.Config.class})
class ShipCutoffTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final long REQUEST = 4, ORDER = 5;

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        @Primary
        MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(LocalDateTime.of(2026, 12, 4, 9, 0));
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired AdminQueryService queries;
    @Autowired CodeCache cache;
    @Autowired org.springframework.transaction.PlatformTransactionManager txManager;

    private static final String POLICY = "UPDATE SYS_CODE SET ATTR1_VAL = ? WHERE CODE_GROUP_CD = 'DELIVERY_POLICY' AND CODE_CD = ?";

    long maxLog;

    @BeforeEach
    void ready() {
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = 'READY', WAREHOUSE_RELEASED_AT = NULL, SHIPMENT_HOLD_REASON_CD = NULL,"
                + " HELD_AT = NULL, HOLD_RELEASED_AT = NULL, ACTIVE_HOLD_CNT = 0 WHERE SHIPMENT_REQUEST_ID = ?", REQUEST);
    }

    @BeforeTransaction
    void saveLog() {
        maxLog = jdbc.queryForObject("SELECT COALESCE(MAX(ADMIN_ACTION_LOG_ID), 0) FROM SYS_ADMIN_ACTION_LOG", Long.class);
    }

    @AfterTransaction
    void reload() {
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxLog);   // 엑셀 작업 로그는 따로 커밋된다
        jdbc.update(POLICY, "24", "SHIP_DUE_APPROACHING_HOURS");
        jdbc.update(POLICY, "14:00", "SHIP_CUTOFF_TIME");
        cache.reload();
    }

    // ---------------------------------------------------------------- 도우미

    private static LocalDateTime at(int day, int hour, int minute) {
        return LocalDateTime.of(2026, 12, day, hour, minute);
    }

    private void policy(String cd, String v) {
        // 캐시는 다른 스레드에서 읽으므로 정책값만 따로 커밋한다. 끝나면 reload()가 되돌린다
        var tx = new org.springframework.transaction.support.TransactionTemplate(txManager);
        tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.executeWithoutResult(t -> assertThat(jdbc.update(POLICY, v, cd)).isEqualTo(1));
        cache.reload();
    }

    private void paid(LocalDateTime t) {
        jdbc.update("UPDATE ORD_ORDER SET PAYMENT_COMPLETED_AT = ? WHERE ORDER_ID = ?", t, ORDER);
    }

    private void due(LocalDate d) {
        // 적용 기한 SHIP_DUE_DT는 법정 기한에서 나오는 생성 컬럼이다
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET LEGAL_SHIP_DUE_BASE_DT = ?, LEGAL_SHIP_DUE_DT = ? WHERE SHIPMENT_REQUEST_ID = ?", d.minusDays(1), d, REQUEST);
        assertThat(jdbc.queryForObject("SELECT SHIP_DUE_DT FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", LocalDate.class, REQUEST)).isEqualTo(d);
    }

    private static ShipmentSearch search(boolean dueSoon, boolean cutoff) {
        return new ShipmentSearch(null, null, null, null, null, null, null, null, null, false, false, false, dueSoon, false, false, false, cutoff, null);
    }

    private boolean listed(ShipmentSearch s, List<Long> warehouses) {
        return queries.shipments(s, new Paging(1, 100), warehouses).items().stream()
                .anyMatch(r -> ((Number) r.get("SHIPMENT_REQUEST_ID")).longValue() == REQUEST);
    }

    private boolean soon() {
        return listed(search(true, false), null);
    }

    private boolean missed() {
        return listed(search(false, true), null);
    }

    // ---------------------------------------------------------------- 임박

    @Test
    @DisplayName("기한 임박: 기한일 다음 날 0시까지 남은 시간이 정책값 이하. 24시간이면 오늘 기한만, 48시간이면 내일까지, 1시간이면 23시부터. 지난 기한은 빠짐")
    void dueSoonReadsPolicyHours() {
        clock.set(at(4, 10, 0));
        due(LocalDate.of(2026, 12, 4));
        assertThat(soon()).isTrue();
        due(LocalDate.of(2026, 12, 5));
        assertThat(soon()).as("24시간인데 38시간 남음").isFalse();
        policy("SHIP_DUE_APPROACHING_HOURS", "48");
        assertThat(soon()).isTrue();
        assertThat(queries.shipmentStallCounts(null).dueSoonHours()).isEqualTo(48);
        assertThat(queries.shipments(search(true, false), new Paging(1, 1), null).condition()).contains("48시간");
        due(LocalDate.of(2026, 12, 3));
        assertThat(soon()).as("이미 지난 기한은 기한 초과 조건").isFalse();

        policy("SHIP_DUE_APPROACHING_HOURS", "1");
        due(LocalDate.of(2026, 12, 4));
        clock.set(at(4, 22, 59));
        assertThat(soon()).isFalse();
        clock.set(at(4, 23, 0));
        assertThat(soon()).as("딱 1시간 남음").isTrue();
    }

    // ---------------------------------------------------------------- 당일 출고 마감

    @Test
    @DisplayName("당일 출고 마감: 마감 전에는 없고 마감 시각부터 보임. 마감 정각 결제분은 다음 작업일, 전 작업일 마감 뒤 결제분은 오늘 대상")
    void cutoffWindow() {
        clock.set(at(4, 13, 59));
        paid(at(4, 13, 0));
        assertThat(missed()).isFalse();
        assertThat(queries.shipCutoff().passed()).isFalse();
        clock.set(at(4, 14, 0));
        assertThat(queries.shipCutoff().passed()).isTrue();
        assertThat(missed()).isTrue();
        paid(at(4, 14, 0));
        assertThat(missed()).as("마감 정각 결제는 다음 작업일 대상").isFalse();
        paid(at(3, 14, 0));
        assertThat(missed()).as("어제 마감 뒤 결제는 오늘 대상").isTrue();
        paid(at(3, 13, 59));
        assertThat(missed()).as("어제 대상은 오늘 목록에 없음").isFalse();
    }

    @Test
    @DisplayName("당일 출고 마감: 쉬는 날에는 없고, 금요일 마감 뒤와 주말 결제분은 월요일 마감이 지나면 보임. 마감 시각은 정책값")
    void cutoffAcrossWeekend() {
        paid(at(4, 15, 0));
        clock.set(at(6, 18, 0));
        assertThat(queries.shipCutoff().shipmentWorkDay()).isFalse();
        assertThat(missed()).isFalse();
        clock.set(at(7, 14, 0));
        assertThat(missed()).isTrue();
        paid(at(6, 20, 0));
        assertThat(missed()).isTrue();
        policy("SHIP_CUTOFF_TIME", "16:00");
        assertThat(missed()).as("마감이 16시로 늦춰짐").isFalse();
        clock.set(at(7, 16, 0));
        assertThat(missed()).isTrue();
    }

    @Test
    @DisplayName("당일 출고 마감: 작업 지시한 요청·취소·주문 원인이 아닌 요청은 빠지고 보류 중은 보임. 담당 창고만, 건수는 목록과 같고 엑셀도 같은 조건")
    void cutoffTargetsAndScope() throws Exception {
        clock.set(at(4, 14, 30));
        paid(at(4, 11, 0));
        ShipmentSearch s = search(false, true);
        long n = queries.shipments(s, new Paging(1, 100), null).totalCnt();
        assertThat(queries.shipmentStallCounts(null).cutoffMissedCnt()).isEqualTo(n).isPositive();
        assertThat(listed(s, List.of(1L))).isTrue();
        assertThat(listed(s, List.of(2L))).isFalse();
        assertThat(queries.shipmentStallCounts(List.of()).cutoffMissedCnt()).isZero();
        assertThat(queries.shipments(s, new Paging(1, 100), null).items())
                .allMatch(r -> "ORDER".equals(r.get("SHIPMENT_REQUEST_REASON_CD")));
        byte[] xlsx = queries.exportShipments(s, "마감 점검", null, 1, "127.0.0.1").body();
        try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(xlsx))) {
            assertThat(wb.getSheetAt(0).getLastRowNum()).isEqualTo((int) n);   // 머리줄 아래 n줄
        }

        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_HOLD_REASON_CD = 'ORDER_HOLD', HELD_AT = ?, ACTIVE_HOLD_CNT = 1 WHERE SHIPMENT_REQUEST_ID = ?", at(4, 12, 0), REQUEST);
        assertThat(missed()).isTrue();
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_HOLD_REASON_CD = NULL, HELD_AT = NULL, ACTIVE_HOLD_CNT = 0,"
                + " SHIPMENT_REQUEST_STATUS_CD = 'WAREHOUSE_WORKING', WAREHOUSE_RELEASED_AT = ? WHERE SHIPMENT_REQUEST_ID = ?", at(4, 14, 10), REQUEST);
        assertThat(missed()).as("마감 뒤에라도 지시했으면 할 일이 아님").isFalse();
    }
}
