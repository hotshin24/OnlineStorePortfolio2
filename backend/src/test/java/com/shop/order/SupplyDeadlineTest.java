package com.shop.order;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.web.BusinessException;
import com.shop.notification.service.NotificationService;
import com.shop.order.service.SupplyDeadlineService;
import com.shop.order.service.SupplyDeadlineService.Item;
import com.shop.order.service.SupplyDeadlineService.Result;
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

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 공급 기한 감시와 목록 (주문 OC-247 A·OC-257 A·OC-361 A, 구현 IM-603 A~IM-606 A·IM-610 A).
 * 테스트 데이터 주문 5(코트 2벌 중 1벌 결품 취소, 출고 요청 4 출고 대기, 기한 2026-12-02)를 쓰고 바꾼 칸을 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, SupplyDeadlineTest.Config.class})
class SupplyDeadlineTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final long ITEM = 6, REQUEST = 4, ORDER = 5;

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
    @Autowired SupplyDeadlineService service;
    @Autowired NotificationService notifications;
    @Autowired com.shop.delivery.service.DelayNoticeService delays;
    @Autowired com.shop.notification.service.NotificationSender sender;
    @Autowired com.shop.common.crypto.FieldCipher cipher;

    long maxRun, maxSend;
    Map<String, Object> request, item, detail;

    @BeforeEach
    void save() {
        maxRun = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        maxSend = jdbc.queryForObject("SELECT COALESCE(MAX(NOTIFICATION_SEND_ID), 0) FROM SYS_NOTIFICATION_SEND", Long.class);
        request = jdbc.queryForMap("SELECT SHIPMENT_REQUEST_STATUS_CD, WAREHOUSE_RELEASED_AT, SHIPMENT_HOLD_REASON_CD, HELD_AT, HOLD_RELEASED_AT, ACTIVE_HOLD_CNT FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", REQUEST);
        item = jdbc.queryForMap("SELECT SUPPLY_ACTION_DUE_DT, ORDER_ITEM_STATUS_CD FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", ITEM);
        detail = jdbc.queryForMap("SELECT CONTRACT_DOCUMENT_ISSUED_AT, CONTRACT_DOCUMENT_CHANNEL_CD, CONTRACT_DOCUMENT_TEMPLATE_VER FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", ORDER);
        contract(true);
        requestState("READY", null, 0);
    }

    @AfterEach
    void restore() {
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = ?, WAREHOUSE_RELEASED_AT = ?, SHIPMENT_HOLD_REASON_CD = ?, HELD_AT = ?, HOLD_RELEASED_AT = ?, ACTIVE_HOLD_CNT = ? WHERE SHIPMENT_REQUEST_ID = ?",
                request.get("SHIPMENT_REQUEST_STATUS_CD"), request.get("WAREHOUSE_RELEASED_AT"), request.get("SHIPMENT_HOLD_REASON_CD"), request.get("HELD_AT"), request.get("HOLD_RELEASED_AT"), request.get("ACTIVE_HOLD_CNT"), REQUEST);
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET SUPPLY_ACTION_DUE_DT = ? WHERE ORDER_ITEM_ID = ?", item.get("SUPPLY_ACTION_DUE_DT"), ITEM);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET CONTRACT_DOCUMENT_ISSUED_AT = ?, CONTRACT_DOCUMENT_CHANNEL_CD = ?, CONTRACT_DOCUMENT_TEMPLATE_VER = ? WHERE ORDER_ID = ?",
                detail.get("CONTRACT_DOCUMENT_ISSUED_AT"), detail.get("CONTRACT_DOCUMENT_CHANNEL_CD"), detail.get("CONTRACT_DOCUMENT_TEMPLATE_VER"), ORDER);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSend);
        jdbc.update("UPDATE SYS_BATCH_JOB SET LOCK_EXPIRES_AT = NULL, LOCK_OWNER_INSTANCE_NM = NULL, CURRENT_BATCH_RUN_ID = NULL WHERE JOB_CD = 'ORD_SUPPLY_DEADLINE_MONITOR'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
    }

    private void contract(boolean issued) {
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET CONTRACT_DOCUMENT_ISSUED_AT = ?, CONTRACT_DOCUMENT_CHANNEL_CD = ?, CONTRACT_DOCUMENT_TEMPLATE_VER = ? WHERE ORDER_ID = ?",
                issued ? LocalDateTime.of(2026, 11, 27, 11, 0) : null, issued ? "ALIMTALK" : null, issued ? "v3" : null, ORDER);
    }

    private void requestState(String status, String hold, int holds) {
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = ?, WAREHOUSE_RELEASED_AT = ?, SHIPMENT_HOLD_REASON_CD = ?, HELD_AT = ?, HOLD_RELEASED_AT = NULL, ACTIVE_HOLD_CNT = ? WHERE SHIPMENT_REQUEST_ID = ?",
                status, "WAREHOUSE_WORKING".equals(status) ? LocalDateTime.of(2026, 12, 1, 9, 0) : null, hold, hold == null ? null : LocalDateTime.of(2026, 12, 1, 9, 0), holds, REQUEST);
    }

    private Optional<Item> find() {
        return service.list(null, 1, 100).items().stream().filter(i -> i.orderItemId() == ITEM).findFirst();
    }

    private String reason() {
        return find().orElseThrow().blockReasonCd();
    }

    @Test
    @DisplayName("기한 범위: 지난 것과 오늘은 모두, 다음 영업일까지는 재고 입고 대기만. 금요일의 다음 영업일은 월요일 (IM-604 A)")
    void range() {
        clock.set(LocalDateTime.of(2026, 12, 4, 9, 0));   // 금요일
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET SUPPLY_ACTION_DUE_DT = '2026-12-03' WHERE ORDER_ITEM_ID = ?", ITEM);
        Item i = find().orElseThrow();
        assertThat(i.timing()).isEqualTo("OVERDUE");
        assertThat(i.remainingQty()).isEqualTo(1);   // 2벌 − 결품 취소 1벌
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET SUPPLY_ACTION_DUE_DT = '2026-12-04' WHERE ORDER_ITEM_ID = ?", ITEM);
        assertThat(find().orElseThrow().timing()).isEqualTo("DUE_TODAY");
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET SUPPLY_ACTION_DUE_DT = '2026-12-07' WHERE ORDER_ITEM_ID = ?", ITEM);
        assertThat(find()).isEmpty();   // 이천에서 작업을 기다리는 주문은 올리지 않음
        requestState("WAITING_STOCK", null, 0);
        assertThat(find().orElseThrow().timing()).isEqualTo("UPCOMING");
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET SUPPLY_ACTION_DUE_DT = '2026-12-08' WHERE ORDER_ITEM_ID = ?", ITEM);
        assertThat(find()).isEmpty();
    }

    @Test
    @DisplayName("차단 사유: 서면 미교부, 보류, 재고 입고 대기, 작업 지시 전, 창고 작업 중. 다 출고된 주문 상품은 나오지 않음, 사유 조건 (IM-606 A)")
    void reasons() {
        clock.set(LocalDateTime.of(2026, 12, 4, 9, 0));
        assertThat(reason()).isEqualTo("NOT_RELEASED");
        requestState("READY", "ORDER_HOLD", 1);
        assertThat(reason()).isEqualTo("REQUEST_HELD");
        assertThat(find().orElseThrow().holdReasonCd()).isEqualTo("ORDER_HOLD");
        contract(false);
        assertThat(reason()).isEqualTo("CONTRACT_NOT_ISSUED");
        contract(true);
        requestState("WAITING_STOCK", null, 0);
        assertThat(reason()).isEqualTo("WAITING_STOCK");
        requestState("WAREHOUSE_WORKING", null, 0);
        assertThat(reason()).isEqualTo("WAREHOUSE_WORKING");
        assertThat(service.list(null, 1, 100).items()).noneMatch(i -> i.orderItemId() == 3);   // 주문 2: 전량 출고

        Result held = service.list("REQUEST_HELD", 1, 100);
        assertThat(held.items()).allMatch(i -> "REQUEST_HELD".equals(i.blockReasonCd())).hasSize(held.totalCnt());
        assertThat(held.reasonCnts()).containsKey("WAREHOUSE_WORKING");   // 건수는 조건과 상관없이 전체
        assertThatThrownBy(() -> service.list("NO_SUCH", 1, 50)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.list(null, 1, 101)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("감시 배치: 주문 쓰기·출고 쓰기 권한이 있는 관리자마다 하루 1건, 건수가 목록과 같음, 대상이 없으면 보내지 않음 (IM-603 A, IM-605 A)")
    void monitor() {
        clock.set(LocalDateTime.of(2026, 12, 4, 9, 0));
        Result r = service.list(null, 1, 100);
        assertThat(r.overdueCnt()).isPositive();
        Set<Long> to = new TreeSet<>(notifications.activeAdminsWithPermission("ORD_ORDER", "WRITE"));
        to.addAll(notifications.activeAdminsWithPermission("DLV_SHIPMENT", "WRITE"));
        assertThat(to).isNotEmpty();
        BatchRunRow run = service.monitor();
        assertThat(run.batchRunStatusCd).isEqualTo("SUCCEEDED");
        List<Map<String, Object>> sends = jdbc.queryForList("SELECT ADMIN_USER_ID, SEND_KEY_VAL, TEMPLATE_VARIABLE_JSON, NOTIFICATION_CHANNEL_CD FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSend);
        assertThat(sends).extracting(s -> ((Number) s.get("ADMIN_USER_ID")).longValue()).containsExactlyInAnyOrderElementsOf(to);
        assertThat(sends).allSatisfy(s -> {
            assertThat((String) s.get("SEND_KEY_VAL")).startsWith("ORD_SUPPLY_DEADLINE_ALERT:20261204:");
            assertThat(s.get("NOTIFICATION_CHANNEL_CD")).isEqualTo("EMAIL");
            assertThat(s.get("TEMPLATE_VARIABLE_JSON").toString()).contains("\"지난건수\": \"" + r.overdueCnt() + "\"").contains("작업 지시 전");
        });
        assertThat(service.monitor().batchRunStatusCd).isEqualTo("SKIPPED");   // 같은 날 두 번째 (BT-14 A)

        clock.set(LocalDateTime.of(2026, 11, 2, 9, 0));   // 모든 주문보다 앞선 날
        assertThat(service.list(null, 1, 100).items()).isEmpty();
        long before = jdbc.queryForObject("SELECT MAX(NOTIFICATION_SEND_ID) FROM SYS_NOTIFICATION_SEND", Long.class);
        assertThat(service.monitor().batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("SELECT MAX(NOTIFICATION_SEND_ID) FROM SYS_NOTIFICATION_SEND", Long.class)).isEqualTo(before);
    }

    @Test
    @DisplayName("배송 지연 안내: 기한 당일 회원 주문마다 한 번(보류 중이어도), 문구에 주문번호·기한, 도달하면 안내 일시, 관리자 다시 보내기는 차수 +1, 다 나갔으면 409")
    void delayNotice() {
        String due = jdbc.queryForObject("SELECT LEGAL_SHIP_DUE_DT FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, REQUEST);
        assertThat(due).isEqualTo("2026-12-02");
        clock.set(LocalDateTime.of(2026, 12, 1, 9, 0));
        delays.noticeDueToday(LocalDate.of(2026, 12, 1));
        assertThat(delayKeys()).isEmpty();   // 기한 전날

        requestState("READY", "ORDER_HOLD", 1);
        clock.set(LocalDateTime.of(2026, 12, 2, 9, 0));
        assertThat(service.monitor().batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(delayKeys()).containsExactly("DLV_DELAYED:4:1");
        delays.noticeDueToday(LocalDate.of(2026, 12, 2));
        assertThat(delayKeys()).hasSize(1);
        String orderNo = jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, ORDER);
        assertThat(jdbc.queryForObject("SELECT TEMPLATE_VARIABLE_JSON FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = 'DLV_DELAYED:4:1'", String.class)).contains(orderNo, "12월 2일");
        try {
            com.shop.notification.NotificationTestSupport.deliver(sender, jdbc, cipher, ORDER, "DLV_DELAYED:4:1");
            assertThat(jdbc.queryForObject("SELECT LAST_DELAY_NOTIFIED_AT FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", LocalDateTime.class, REQUEST)).isEqualTo(LocalDateTime.of(2026, 12, 2, 9, 0));
            assertThat(delays.resend(REQUEST, 1)).isEqualTo(2);
            assertThatThrownBy(() -> delays.resend(REQUEST, 1)).isInstanceOfSatisfying(BusinessException.class,
                    e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.ROW_VERSION_CONFLICT));   // 같은 요청이 다시 옴 (STB-94)
            assertThat(delayKeys()).containsExactly("DLV_DELAYED:4:1", "DLV_DELAYED:4:2");
            long nonOrder = jdbc.queryForObject("SELECT MIN(SHIPMENT_REQUEST_ID) FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_REASON_CD = 'NON_ORDER'", Long.class);
            long shipped = jdbc.queryForObject("SELECT MIN(SHIPMENT_REQUEST_ID) FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_STATUS_CD = 'SHIPPED' AND SHIPMENT_REQUEST_REASON_CD = 'ORDER'", Long.class);
            for (long id : new long[]{nonOrder, shipped})
                assertThatThrownBy(() -> delays.resend(id)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code().name()).isEqualTo("DELAY_NOTICE_NOT_ALLOWED"));
        } finally {
            jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET LAST_DELAY_NOTIFIED_AT = NULL WHERE SHIPMENT_REQUEST_ID = ?", REQUEST);
        }
    }

    private List<String> delayKeys() {
        return jdbc.queryForList("SELECT SEND_KEY_VAL FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE 'DLV_DELAYED:4:%' ORDER BY NOTIFICATION_SEND_ID", String.class);
    }
}
