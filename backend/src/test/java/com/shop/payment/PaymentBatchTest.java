package com.shop.payment;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.common.web.SalesChannel;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.payment.pg.FakePgClient;
import com.shop.payment.pg.PgCancel;
import com.shop.payment.pg.PgPayment;
import com.shop.payment.pg.PgUnknownResultException;
import com.shop.payment.service.PaymentBatchService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.payment.service.PgWebhookService;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 결제 마무리 배치 (IM-71 B~IM-79 C): 결제 기한 경과 주문 만료, 결과 불명 승인 조회, PG 웹훅 수신·처리, 공통 실행기.
 * 주문은 회원 1이 코트 블랙 M 1벌(351,820원). 시각은 2026-12-06(일) 12:00 KST 고정, 정기 실행은 꺼 두고 작업을 직접 부른다.
 * 테스트 데이터의 대상(승인 요청 중인 주문 4·결제 5, 대기 웹훅 3·4)은 테스트마다 잠시 비켜 두고 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PaymentBatchTest.FixedClock.class})
class PaymentBatchTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long MEMBER = 1;
    static final long AMOUNT = 351_820;
    static final List<String> JOBS = List.of("ORD_PAYMENT_EXPIRY", "PAY_APPROVAL_INQUIRY", "PAY_WEBHOOK_PROCESS");

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(ZonedDateTime.of(NOW, kst).toInstant(), kst);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired com.shop.common.code.CodeCache codes;
    @Autowired org.springframework.transaction.PlatformTransactionManager tm;
    @Autowired org.testcontainers.mysql.MySQLContainer mysql;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired PaymentBatchService batch;
    @Autowired PgWebhookService webhooks;
    @Autowired BatchRunner runner;
    @Autowired FakePgClient pg;

    long maxOrderId, maxRunId, maxInboxId;
    List<Map<String, Object>> savedStock, savedJobs, savedInbox;
    Object savedApprovalRequestedAt;

    @BeforeEach
    void save() {
        maxOrderId = jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class);
        maxRunId = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        maxInboxId = jdbc.queryForObject("SELECT COALESCE(MAX(PG_WEBHOOK_INBOX_ID), 0) FROM PAY_PG_WEBHOOK_INBOX", Long.class);
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT FROM INV_STOCK");
        savedJobs = jdbc.queryForList("SELECT * FROM SYS_BATCH_JOB WHERE JOB_CD IN ('ORD_PAYMENT_EXPIRY', 'PAY_APPROVAL_INQUIRY', 'PAY_WEBHOOK_PROCESS')");
        savedInbox = jdbc.queryForList("SELECT PG_WEBHOOK_INBOX_ID, NEXT_RETRY_AT FROM PAY_PG_WEBHOOK_INBOX WHERE NEXT_RETRY_AT IS NOT NULL");
        savedApprovalRequestedAt = jdbc.queryForObject("SELECT APPROVAL_REQUESTED_AT FROM PAY_PAYMENT WHERE PAYMENT_ID = 5", Object.class);
        // 테스트 데이터 대상 비켜 두기: 결제 5는 방금 승인 요청한 것으로(멈춘 인증 완료가 아님), 대기 웹훅은 내일 처리로
        jdbc.update("UPDATE PAY_PAYMENT SET APPROVAL_REQUESTED_AT = ? WHERE PAYMENT_ID = 5", NOW);
        jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET NEXT_RETRY_AT = ? WHERE NEXT_RETRY_AT IS NOT NULL", NOW.plusDays(1));
    }

    @AfterEach
    void restore() {
        // 근거: V322 FK·V340 정리 순서 — 정정 자식부터 지워 환불·반품·출고 부모를 보호한다.
        jdbc.update("DELETE FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?) ORDER BY CORRECTION_SN DESC", maxOrderId);
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM PAY_PG_WEBHOOK_INBOX WHERE PG_WEBHOOK_INBOX_ID > ?", maxInboxId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE d FROM PAY_PAYMENT_REFUND_DETAIL d JOIN PAY_PAYMENT_REFUND c ON c.PAYMENT_REFUND_ID = d.PAYMENT_REFUND_ID WHERE c.PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST WHERE ORDER_ID > ?", maxOrderId);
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
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRunId);
        for (Map<String, Object> r : savedStock)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?, STOCK_QUANTITY_CHANGED_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"), r.get("SOLD_OUT_AT"),
                    r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("STOCK_ID"));
        for (Map<String, Object> j : savedJobs)
            jdbc.update("UPDATE SYS_BATCH_JOB SET USE_YN = ?, USE_STATUS_CHANGED_AT = ?, STOP_REASON_CN = ?, LOCK_EXPIRES_AT = ?, LOCK_OWNER_INSTANCE_NM = ?,"
                            + " CURRENT_BATCH_RUN_ID = ?, UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE BATCH_JOB_ID = ?",
                    j.get("USE_YN"), j.get("USE_STATUS_CHANGED_AT"), j.get("STOP_REASON_CN"), j.get("LOCK_EXPIRES_AT"), j.get("LOCK_OWNER_INSTANCE_NM"),
                    j.get("CURRENT_BATCH_RUN_ID"), j.get("UPDATED_BY_TYPE_CD"), j.get("UPDATED_BY"), j.get("UPDATED_AT"), j.get("BATCH_JOB_ID"));
        for (Map<String, Object> w : savedInbox)
            jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET NEXT_RETRY_AT = ? WHERE PG_WEBHOOK_INBOX_ID = ?", w.get("NEXT_RETRY_AT"), w.get("PG_WEBHOOK_INBOX_ID"));
        jdbc.update("UPDATE PAY_PAYMENT SET APPROVAL_REQUESTED_AT = ? WHERE PAYMENT_ID = 5", savedApprovalRequestedAt);
    }

    // ---------------------------------------------------------------- 도우미

    private String newOrder() {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        OrderCreateRequest req = new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(1L, 1)), AMOUNT, ad, "TERMS-2026-11");
        return orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", req).orderNo();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private String startCard(String orderNo) {
        return payments.start(MEMBER, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
    }

    /** 승인 응답을 받지 못해 결과 불명이 된 결제. 돌려주는 값 = 결제 키 */
    private String unknownPayment(String paymentNo) {
        String pk = "pk-" + key();
        pg.prepare(pk, r -> { throw new PgUnknownResultException("read timeout"); });
        assertThat(payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest(pk, AMOUNT)).paymentStatusCd).isEqualTo("UNKNOWN");
        jdbc.update("UPDATE PAY_PAYMENT SET APPROVAL_REQUESTED_AT = ? WHERE PAYMENT_NO = ?", NOW.minusMinutes(5), paymentNo);   // 요청이 가는 중인 시간(2분)은 지남
        return pk;
    }

    private static PgPayment approval(String pk, String paymentNo) {
        return FakePgClient.cardApproval(new FakePgClient.Request("TOSS_PAYMENTS", pk, paymentNo, AMOUNT), OffsetDateTime.parse("2026-12-06T11:58:00+09:00"));
    }

    private void overdue(String orderNo) {
        jdbc.update("UPDATE ORD_ORDER SET ORDERED_AT = ?, PAYMENT_DUE_AT = ? WHERE ORDER_NO = ?", NOW.minusMinutes(40), NOW.minusMinutes(10), orderNo);
    }

    private Map<String, Object> payment(String paymentNo) {
        return jdbc.queryForMap("SELECT p.*, pr.MANUAL_CHECK_REQUIRED_YN, pr.MANUAL_CHECK_REASON_CD, pr.PG_RESULT_CODE_RAW_VAL, pr.PG_PAYMENT_STATUS_RAW_VAL"
                + " FROM PAY_PAYMENT p JOIN PAY_PAYMENT_PROCESSING pr USING (PAYMENT_ID) WHERE p.PAYMENT_NO = ?", paymentNo);
    }

    private String orderStatus(String orderNo) {
        return jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_NO = ?", String.class, orderNo);
    }

    private Map<String, Object> run(BatchRunRow r) {
        return jdbc.queryForMap("SELECT * FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", r.batchRunId);
    }

    private Map<String, Object> job(String code) {
        return jdbc.queryForMap("SELECT * FROM SYS_BATCH_JOB WHERE JOB_CD = ?", code);
    }

    private String webhookBody(String paymentKey, String paymentNo, String status, String createdAt) {
        return "{\"eventType\":\"PAYMENT_STATUS_CHANGED\",\"createdAt\":\"" + createdAt + "\",\"data\":{\"paymentKey\":\"" + paymentKey
                + "\",\"orderId\":\"" + paymentNo + "\",\"status\":\"" + status + "\"}}";
    }

    private int postWebhook(String body) throws Exception {
        return mvc.perform(post("/api/pg/webhooks/TOSS_PAYMENTS").header("tosspayments-webhook-transmission-id", "wh-" + key())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
    }

    private Map<String, Object> inbox(String paymentNo) {
        return jdbc.queryForMap("SELECT * FROM PAY_PG_WEBHOOK_INBOX WHERE PAYMENT_NO = ? AND PG_WEBHOOK_INBOX_ID > ? ORDER BY PG_WEBHOOK_INBOX_ID LIMIT 1", paymentNo, maxInboxId);
    }

    private static long n(Object v) {
        return ((Number) v).longValue();
    }

    // ---------------------------------------------------------------- 결제 기한 경과 주문 만료

    @Test
    @DisplayName("만료 배치: 기한 지난 주문과 준비 결제를 만료하고 재고를 풀며, 이력에 계기 EXPIRY_BATCH와 실행 ID, 실행 행은 성공·잠금 해제")
    void expireOverdueOrder() {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        overdue(orderNo);
        jdbc.update("UPDATE ORD_ORDER_DETAIL d JOIN ORD_ORDER o ON o.ORDER_ID = d.ORDER_ID SET d.ENTRANCE_ACCESS_METHOD_CD = 'PASSWORD', d.ENTRANCE_ACCESS_ENC = X'01',"
                + " d.DELIVERY_REQUEST_ENC = X'01' WHERE o.ORDER_NO = ?", orderNo);
        BatchRunRow r = batch.expireOverdueOrders();

        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_EXPIRED");
        // 출고 없이 끝나면 공동현관 출입·배송 요청을 바로 지운다 (주문 5-8 B)
        assertThat(jdbc.queryForMap("SELECT d.ENTRANCE_ACCESS_ENC, d.DELIVERY_REQUEST_ENC FROM ORD_ORDER_DETAIL d JOIN ORD_ORDER o ON o.ORDER_ID = d.ORDER_ID WHERE o.ORDER_NO = ?", orderNo))
                .containsEntry("ENTRANCE_ACCESS_ENC", null).containsEntry("DELIVERY_REQUEST_ENC", null);
        Map<String, Object> p = payment(no);
        assertThat(p.get("PAYMENT_STATUS_CD")).isEqualTo("EXPIRED");
        assertThat(p.get("PAYMENT_FAILURE_REASON_CD")).isEqualTo("ORDER_EXPIRED");
        assertThat(p.get("RESULT_CONFIRM_ROUTE_CD")).isEqualTo("INTERNAL_DECISION");
        Map<String, Object> h = jdbc.queryForMap("SELECT h.* FROM ORD_ORDER_ITEM_STATUS_HIST h JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = h.ORDER_ITEM_ID"
                + " JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ? ORDER BY h.ORDER_ITEM_STATUS_HIST_ID DESC LIMIT 1", orderNo);
        assertThat(h.get("STATUS_CHANGE_REASON_CD")).isEqualTo("PAYMENT_TIMEOUT");
        assertThat(h.get("PAYMENT_EXPIRY_TRIGGER_CD")).isEqualTo("EXPIRY_BATCH");
        assertThat(n(h.get("SOURCE_BATCH_RUN_ID"))).isEqualTo(r.batchRunId);
        assertThat(jdbc.queryForObject("SELECT c.STOCK_COMMITMENT_STATUS_CD FROM INV_STOCK_COMMITMENT c JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = c.ORDER_ITEM_ID"
                + " JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ?", String.class, orderNo)).isEqualTo("CLOSED");   // 전량 해제
        assertThat(jdbc.queryForObject("SELECT e.EVENT_KEY_VAL FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID"
                + " JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = c.ORDER_ITEM_ID JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ?", String.class, orderNo))
                .isEqualTo("ORD_HIST:" + h.get("ORDER_ITEM_STATUS_HIST_ID") + ":");

        Map<String, Object> run = run(r);
        assertThat(run.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
        assertThat(n(run.get("SUCCESS_CNT"))).isEqualTo(1);
        assertThat(n(run.get("SKIP_CNT"))).isEqualTo(1);   // 테스트 데이터 주문 4: 승인 요청 중 결제가 있어 건너뜀 (3-7 A)
        assertThat(run.get("EXECUTION_SERVER_NM")).isEqualTo("test-batch");
        assertThat(run.get("CREATED_BY_TYPE_CD")).isEqualTo("BATCH");
        assertThat(run.get("CREATED_BY")).isEqualTo("ORD_PAYMENT_EXPIRY");
        assertThat(job("ORD_PAYMENT_EXPIRY").get("LOCK_EXPIRES_AT")).isNull();
    }

    @Test
    @DisplayName("결제 만료 주문: 보유 사유 EXPIRED_ORDER·만료일 + 30일, 예정일이 지나면 삭제 작업이 주문·결제를 지우고 번호를 재사용 금지 값으로. 알림이 가리키면 건너뜀 (구현 IM-457 A·IM-458 A)")
    void expiredOrderPurge() {
        String a = newOrder();
        startCard(a);
        overdue(a);
        String b = newOrder();
        startCard(b);
        overdue(b);
        batch.expireOverdueOrders();
        long aId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, a);
        long bId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, b);
        assertThat(jdbc.queryForMap("SELECT PII_RETENTION_REASON_CD, PII_RETENTION_BASE_DT, PII_RETENTION_END_DT FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", aId))
                .containsEntry("PII_RETENTION_REASON_CD", "EXPIRED_ORDER")
                .containsEntry("PII_RETENTION_BASE_DT", java.sql.Date.valueOf(NOW.toLocalDate()))
                .containsEntry("PII_RETENTION_END_DT", java.sql.Date.valueOf(NOW.toLocalDate().plusDays(30)));
        List<String> payNos = jdbc.queryForList("SELECT PAYMENT_NO FROM PAY_PAYMENT WHERE ORDER_ID = ?", String.class, aId);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET PII_RETENTION_END_DT = '2025-01-01' WHERE ORDER_ID IN (?, ?)", aId, bId);
        // b는 알림 발송 행이 가리킨다 (테스트 데이터 주문 알림 행을 복사)
        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'SYS_NOTIFICATION_SEND'"
                + " AND COLUMN_NAME <> 'NOTIFICATION_SEND_ID' AND EXTRA NOT LIKE '%GENERATED%' ORDER BY ORDINAL_POSITION", String.class);
        String sel = String.join(", ", cols.stream().map(c -> c.equals("ORDER_ID") ? String.valueOf(bId) : c.equals("SEND_KEY_VAL") ? "'PURGE-TEST'" : c.equals("VENDOR_REQUEST_NO") ? "NULL" : c).toList());
        long maxSend = jdbc.queryForObject("SELECT COALESCE(MAX(NOTIFICATION_SEND_ID), 0) FROM SYS_NOTIFICATION_SEND", Long.class);
        jdbc.update("INSERT INTO SYS_NOTIFICATION_SEND (" + String.join(", ", cols) + ") SELECT " + sel
                + " FROM SYS_NOTIFICATION_SEND WHERE ORDER_ID IS NOT NULL ORDER BY NOTIFICATION_SEND_ID LIMIT 1");
        try {
            jdbc.execute("CALL ORD_EXPIRED_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID = ?", Integer.class, aId)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_PAYMENT WHERE ORDER_ID = ?", Integer.class, aId)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Integer.class, aId)).isZero();
            assertThat(jdbc.queryForList("SELECT CONCAT(RETIRED_KEY_TYPE_CD, ':', RETIRED_KEY_VAL) FROM SYS_RETIRED_KEY WHERE RETIREMENT_REASON_CD = 'PAYMENT_EXPIRED_DELETE'"
                    + " AND (RETIRED_KEY_VAL = ? OR RETIRED_KEY_VAL IN (" + String.join(",", payNos.stream().map(x -> "'" + x + "'").toList()) + "))", String.class, a))
                    .hasSize(1 + payNos.size()).contains("ORDER_NO:" + a);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID = ?", Integer.class, bId)).isEqualTo(1);
            Map<String, Object> run = jdbc.queryForMap("SELECT BATCH_RUN_STATUS_CD, RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"
                    + " WHERE j.JOB_CD = 'ORD_EXPIRED_ORDER_PURGE' ORDER BY r.BATCH_RUN_ID DESC LIMIT 1");
            assertThat(run.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
            assertThat(String.valueOf(run.get("RESULT_SUMMARY_JSON"))).contains("\"deletedOrders\": 1").contains("\"skippedReferencedOrders\": 1");
        } finally {
            jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSend);
            jdbc.update("DELETE FROM SYS_RETIRED_KEY WHERE RETIREMENT_REASON_CD = 'PAYMENT_EXPIRED_DELETE' AND SOURCE_TABLE_NM IN ('ORD_ORDER', 'PAY_PAYMENT')"
                    + " AND CREATED_BY = 'ORD_EXPIRED_ORDER_PURGE'");
        }
    }

    @Test
    @DisplayName("만료 배치: 결과 불명 결제가 있는 주문은 기한이 지나도 만료하지 않는다")
    void expirySkipsUnknown() {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        unknownPayment(no);
        overdue(orderNo);
        BatchRunRow r = batch.expireOverdueOrders();
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_PENDING");
        assertThat(payment(no).get("PAYMENT_STATUS_CD")).isEqualTo("UNKNOWN");
        assertThat(n(run(r).get("SKIP_CNT"))).isEqualTo(2);
        assertThat((String) run(r).get("RESULT_SUMMARY_JSON")).contains("\"skipped_waiting_result\": 2");
    }

    private String commitment(String orderNo) {
        return jdbc.queryForObject("SELECT c.STOCK_COMMITMENT_STATUS_CD FROM INV_STOCK_COMMITMENT c JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = c.ORDER_ITEM_ID"
                + " JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ?", String.class, orderNo);
    }

    /** 주문 시각과 결제 기한을 옮긴다 (고정 시계라 시간이 지난 것을 이렇게 만든다) */
    private void dueAt(String orderNo, LocalDateTime due) {
        jdbc.update("UPDATE ORD_ORDER SET ORDERED_AT = ?, PAYMENT_DUE_AT = ? WHERE ORDER_NO = ?", due.minusMinutes(30), due, orderNo);
    }

    private void inquiryDue(String paymentNo) {
        jdbc.update("UPDATE PAY_PAYMENT SET NEXT_INQUIRY_AT = ? WHERE PAYMENT_NO = ?", NOW, paymentNo);
    }

    private List<String> refundRequests(String paymentNo) {
        return jdbc.queryForList("SELECT CONCAT(r.REFUND_REQUEST_KEY_VAL, '/', r.REFUND_REQUEST_STATUS_CD) FROM PAY_REFUND_REQUEST r JOIN PAY_PAYMENT p ON p.PAYMENT_ID = r.TARGET_PAYMENT_ID WHERE p.PAYMENT_NO = ?",
                String.class, paymentNo);
    }

    @Test
    @DisplayName("재고 풀기 (재고풀기 A): 결제 기한 뒤 24시간 전에는 재고를 지키고, 24시간이 되면 주문을 끝내고 재고를 푼다. 결제는 결과 불명 그대로이고 조회 한도 뒤에도 1시간마다 묻는다")
    void unknownReleasesStockAfterADay() {
        String orderNo = newOrder(), no = startCard(orderNo);
        String pk = unknownPayment(no);
        pg.prepareInquiry(pk, req -> { throw new PgUnknownResultException("timeout"); });
        jdbc.update("UPDATE PAY_PAYMENT SET INQUIRY_CNT = 9, NEXT_INQUIRY_AT = ? WHERE PAYMENT_NO = ?", NOW, no);
        batch.inquireUnknownApprovals();

        dueAt(orderNo, NOW.minusHours(24).plusSeconds(1));
        batch.expireOverdueOrders();
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_PENDING");
        assertThat(commitment(orderNo)).isEqualTo("RESERVED");

        dueAt(orderNo, NOW.minusHours(24));
        BatchRunRow r = batch.expireOverdueOrders();
        assertThat((String) run(r).get("RESULT_SUMMARY_JSON")).contains("\"released_unknown_orders\": 1");
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_EXPIRED");
        assertThat(commitment(orderNo)).isEqualTo("CLOSED");
        assertThat(payment(no)).containsEntry("PAYMENT_STATUS_CD", "UNKNOWN").containsEntry("FAILED_AT", null).containsEntry("EXPIRED_AT", null)
                .containsEntry("NEXT_INQUIRY_AT", NOW.plusHours(1)).containsEntry("MANUAL_CHECK_REQUIRED_YN", "Y");
        assertThat(refundRequests(no)).isEmpty();
        batch.expireOverdueOrders();   // 다시 돌아도 재고를 두 번 풀지 않는다
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID"
                + " JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = c.ORDER_ITEM_ID JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ?", Integer.class, orderNo)).isEqualTo(1);
        // 끝난 주문에서 PG가 실패라고 답하면 결제만 실패로
        pg.prepareInquiry(pk, req -> { throw new com.shop.payment.pg.PgNotFoundException("없음"); });
        inquiryDue(no);
        batch.inquireUnknownApprovals();
        assertThat(payment(no)).containsEntry("PAYMENT_STATUS_CD", "FAILED");
        assertThat(refundRequests(no)).isEmpty();
    }

    @Test
    @DisplayName("재고를 푼 뒤 다른 주문이 그 상품을 샀는데 늦은 승인이 오면: 뒤에 산 주문은 그대로, 늦은 승인은 전액 자동 취소 1건. 취소가 끝나기 전에는 완료로 적지 않고, 같은 웹훅이 거듭 와도 1건")
    void lateApprovalAfterStockResold() throws Exception {
        // 창고마다 팔 수 있는 수량을 합쳐 1장으로: 풀리지 않으면 뒤 주문이 품절로 막힌다
        jdbc.update("UPDATE INV_STOCK SET SOLD_OUT_AT = COALESCE(SOLD_OUT_AT, NOW(6)), RESERVED_QTY = 0, ALLOCATED_QTY = 0, NORMAL_QTY = 0 WHERE SKU_ID = 1");
        long stock = jdbc.queryForObject("SELECT s.STOCK_ID FROM INV_STOCK s JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID = s.WAREHOUSE_ID WHERE s.SKU_ID = 1 AND w.CUSTOMER_SHIPMENT_YN = 'Y'", Long.class);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = SAFETY_STOCK_QTY + 1, SOLD_OUT_AT = NULL WHERE STOCK_ID = ?", stock);
        String first = newOrder(), no = startCard(first), pk = unknownPayment(no);
        org.assertj.core.api.Assertions.assertThatThrownBy(this::newOrder).isInstanceOfSatisfying(com.shop.common.web.BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.OUT_OF_STOCK));
        dueAt(first, NOW.minusHours(24));
        batch.expireOverdueOrders();

        String second = newOrder(), no2 = startCard(second), pk2 = "pk-" + key();
        assertThat(payments.confirm(MEMBER, no2, new PaymentConfirmRequest(pk2, AMOUNT)).paymentStatusCd).isEqualTo("APPROVED");

        String cancelNo = no + "-C001";
        pg.prepareCancel(cancelNo, q -> { throw new PgUnknownResultException("응답 지연"); });
        pg.prepareInquiry(pk, req -> approval(pk, no));
        postWebhook(webhookBody(pk, no, "DONE", "2026-12-06T11:59:00.000+09:00"));
        postWebhook(webhookBody(pk, no, "DONE", "2026-12-06T11:59:00.000+09:00"));
        postWebhook(webhookBody(pk, no, "DONE", "2026-12-06T11:59:30.000+09:00"));
        webhooks.processInbox();

        long id = ((Number) payment(no).get("PAYMENT_ID")).longValue();
        assertThat(payment(no)).containsEntry("PAYMENT_STATUS_CD", "APPROVED").containsEntry("ABNORMAL_APPROVAL_YN", "Y").containsEntry("PAYMENT_FAILURE_REASON_CD", "ORDER_EXPIRED");
        assertThat(refundRequests(no)).hasSize(1).allMatch(x -> x.startsWith("ABNORMAL:" + id + "/") && !x.endsWith("/COMPLETED"));   // 응답을 못 받은 취소는 완료가 아니다
        assertThat(orderStatus(first)).isEqualTo("PAYMENT_EXPIRED");
        assertThat(commitment(first)).isEqualTo("CLOSED");
        assertThat(orderStatus(second)).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(commitment(second)).isEqualTo("ALLOCATED");

        // 다시 켜진 서버의 취소 조회 배치가 이어서 끝낸다
        pg.prepareCancelInquiry(cancelNo, q -> new com.shop.payment.pg.PgCancel("DONE", "tx-" + cancelNo, AMOUNT, null, 0, 0, 0, null, null));
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_INQUIRY_AT = ? WHERE CANCEL_NO = ?", NOW, cancelNo);
        refunds.inquireCancel(jdbc.queryForObject("SELECT PAYMENT_REFUND_ID FROM PAY_PAYMENT_REFUND WHERE CANCEL_NO = ?", Long.class, cancelNo));
        assertThat(refundRequests(no)).containsExactly("ABNORMAL:" + id + "/COMPLETED");
        assertThat(n(payment(no).get("PG_CANCELED_AMT"))).isEqualTo(AMOUNT);
        assertThat(jdbc.queryForObject("SELECT NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY - SAFETY_STOCK_QTY FROM INV_STOCK WHERE STOCK_ID = ?", Integer.class, stock)).isZero();
    }

    @Test
    @DisplayName("동시성: 재고를 푸는 배치와 승인을 확인하는 조회가 동시에 돌면 둘 중 하나만: 정상 결제(재고 할당, 환불 없음) 아니면 주문 종료(재고 해제, 전액 자동 취소 1건)")
    void releaseVsInquiry() throws Exception {
        for (int i = 0; i < 3; i++) {
            String orderNo = newOrder(), no = startCard(orderNo), pk = unknownPayment(no);
            dueAt(orderNo, NOW.minusHours(24));
            pg.prepareInquiry(pk, req -> approval(pk, no));
            inquiryDue(no);
            CountDownLatch go = new CountDownLatch(1);
            ExecutorService ex = Executors.newFixedThreadPool(2);
            try {
                Future<BatchRunRow> a = ex.submit(() -> { go.await(); return batch.expireOverdueOrders(); });
                Future<BatchRunRow> b = ex.submit(() -> { go.await(); return batch.inquireUnknownApprovals(); });
                go.countDown();
                a.get(60, TimeUnit.SECONDS);
                b.get(60, TimeUnit.SECONDS);
            } finally {
                ex.shutdown();
            }
            assertThat(payment(no)).containsEntry("PAYMENT_STATUS_CD", "APPROVED");
            if ("PAYMENT_EXPIRED".equals(orderStatus(orderNo))) {
                assertThat(commitment(orderNo)).isEqualTo("CLOSED");
                assertThat(refundRequests(no)).hasSize(1);
            } else {
                assertThat(orderStatus(orderNo)).isEqualTo("SHIPMENT_REQUESTED");
                assertThat(commitment(orderNo)).isEqualTo("ALLOCATED");
                assertThat(refundRequests(no)).isEmpty();
            }
        }
    }

    @Autowired com.shop.payment.service.RefundProcessor refunds;

    @Test
    @DisplayName("실행기: 작업이 사용 중지면 건너뜀 실행 행만 남기고 대상을 처리하지 않는다")
    void stoppedJobSkips() {
        String orderNo = newOrder();
        startCard(orderNo);
        overdue(orderNo);
        jdbc.update("UPDATE SYS_BATCH_JOB SET USE_YN = 'N', STOP_REASON_CN = '점검' WHERE JOB_CD = 'ORD_PAYMENT_EXPIRY'");
        BatchRunRow r = batch.expireOverdueOrders();
        assertThat(run(r).get("BATCH_RUN_STATUS_CD")).isEqualTo("SKIPPED");
        assertThat(run(r).get("ENDED_AT")).isNotNull();
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_PENDING");
    }

    // ---------------------------------------------------------------- 결과 불명 승인 조회

    @Test
    @DisplayName("결과 불명 조회: PG가 승인이면 결제 완료·출고 요청까지 반영 (확정 경로 PG_INQUIRY)")
    void inquiryApproves() {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String pk = unknownPayment(no);
        pg.prepareInquiry(pk, req -> approval(pk, no));
        BatchRunRow r = batch.inquireUnknownApprovals();

        Map<String, Object> p = payment(no);
        assertThat(p.get("PAYMENT_STATUS_CD")).isEqualTo("APPROVED");
        assertThat(p.get("RESULT_CONFIRM_ROUTE_CD")).isEqualTo("PG_INQUIRY");
        assertThat(n(p.get("INQUIRY_CNT"))).isEqualTo(1);
        assertThat(p.get("NEXT_INQUIRY_AT")).isNull();
        assertThat(orderStatus(orderNo)).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(pg.inquiries(pk)).isEqualTo(1);
        assertThat(run(r).get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
    }

    @Test
    @DisplayName("결과 불명 조회: PG에 거래가 없으면 실패(PG_ERROR), 응답이 없으면 다음 조회로 미루고 한도에 닿으면 예외 수동 처리")
    void inquiryNotFoundAndLimit() {
        String o1 = newOrder();
        String no1 = startCard(o1);
        unknownPayment(no1);   // 조회 결과를 정하지 않음 → 가짜 PG는 거래 없음
        String o2 = newOrder();
        String no2 = startCard(o2);
        String pk2 = unknownPayment(no2);
        pg.prepareInquiry(pk2, req -> { throw new PgUnknownResultException("timeout"); });
        BatchRunRow r = batch.inquireUnknownApprovals();

        Map<String, Object> p1 = payment(no1);
        assertThat(p1.get("PAYMENT_STATUS_CD")).isEqualTo("FAILED");
        assertThat(p1.get("PAYMENT_FAILURE_REASON_CD")).isEqualTo("PG_ERROR");
        assertThat(p1.get("RESULT_CONFIRM_ROUTE_CD")).isEqualTo("PG_INQUIRY");
        assertThat(p1.get("PG_RESULT_CODE_RAW_VAL")).isEqualTo("NOT_FOUND_PAYMENT");
        Map<String, Object> p2 = payment(no2);
        assertThat(p2.get("PAYMENT_STATUS_CD")).isEqualTo("UNKNOWN");
        assertThat(n(p2.get("INQUIRY_CNT"))).isEqualTo(1);
        assertThat(p2.get("NEXT_INQUIRY_AT")).isEqualTo(NOW.plusMinutes(1));
        Map<String, Object> run = run(r);
        assertThat(run.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
        assertThat(n(run.get("FAILURE_CNT"))).isEqualTo(1);
        assertThat((String) run.get("FAILED_ITEM_JSON")).contains("PAYMENT:" + no2).contains("PG_NO_RESPONSE");

        // 한도: 9번 조회한 행이 10번째에도 응답이 없으면 예외 수동 처리로 넘기고 1시간마다 조회
        jdbc.update("UPDATE PAY_PAYMENT SET INQUIRY_CNT = 9, NEXT_INQUIRY_AT = ? WHERE PAYMENT_NO = ?", NOW, no2);
        batch.inquireUnknownApprovals();
        p2 = payment(no2);
        assertThat(n(p2.get("INQUIRY_CNT"))).isEqualTo(10);
        assertThat(p2.get("NEXT_INQUIRY_AT")).isEqualTo(NOW.plusHours(1));   // 넘긴 뒤에도 1시간마다 (재고풀기 A)
        assertThat(p2.get("MANUAL_CHECK_REQUIRED_YN")).isEqualTo("Y");
        assertThat(p2.get("MANUAL_CHECK_REASON_CD")).isEqualTo("INQUIRY_LIMIT_EXCEEDED");
    }

    private static PgCancel canceled(String key, long amt) {
        return new PgCancel("DONE", key, amt, NOW.minusMinutes(1).atZone(java.time.ZoneId.of("Asia/Seoul")).toOffsetDateTime(), 0, 0, 0, null, null);
    }

    private List<String> refundRows(String no) {
        return jdbc.queryForList("SELECT CONCAT(c.REFUND_EXECUTION_REASON_CD, '/', c.PAYMENT_REFUND_PROCESS_STATUS_CD, '/', c.REFUND_AMT, '/', c.PG_CANCEL_TRANSACTION_NO) FROM PAY_PAYMENT_REFUND c"
                + " JOIN PAY_PAYMENT p ON p.PAYMENT_ID = c.PAYMENT_ID WHERE p.PAYMENT_NO = ? ORDER BY c.REFUND_SN", String.class, no);
    }

    private Map<String, Object> processing(String no) {
        return jdbc.queryForMap("SELECT pr.* FROM PAY_PAYMENT_PROCESSING pr JOIN PAY_PAYMENT p ON p.PAYMENT_ID = pr.PAYMENT_ID WHERE p.PAYMENT_NO = ?", no);
    }

    @Autowired com.shop.payment.service.RefundQueryService refundQuery;

    private long orderIdOf(String orderNo) {
        return jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
    }

    @Test
    @DisplayName("PG가 취소됨이라고 답함: 승인과 전액 취소가 모두 확인되면 각각 적는다. PG에 취소를 다시 보내지 않고, 주문은 결제 완료가 되지 않고, 두 번 물어도 한 번만 적는다 (PYC-242)")
    void pgCanceledWithEvidence() {
        String orderNo = newOrder(), no = startCard(orderNo), pk = unknownPayment(no);
        pg.prepareInquiry(pk, req -> approval(pk, no).canceledBy("CANCELED", List.of(canceled("tx_a_" + no, 1000), canceled("tx_b_" + no, AMOUNT - 1000))));
        batch.inquireUnknownApprovals();
        Map<String, Object> p = payment(no);
        assertThat(p).containsEntry("PAYMENT_STATUS_CD", "APPROVED").containsEntry("ABNORMAL_APPROVAL_YN", "Y").containsEntry("PAYMENT_REFUND_STATUS_CD", "FULL").containsEntry("NEXT_INQUIRY_AT", null);
        assertThat(n(p.get("APPROVED_AMT"))).isEqualTo(AMOUNT);
        assertThat(n(p.get("PG_CANCELED_AMT"))).isEqualTo(AMOUNT);
        assertThat(refundRequests(no)).containsExactly("PG_CONSOLE:" + n(p.get("PAYMENT_ID")) + "/COMPLETED");
        assertThat(refundRows(no)).containsExactly("PG_CONSOLE_CANCEL/COMPLETED/1000/tx_a_" + no, "PG_CONSOLE_CANCEL/COMPLETED/" + (AMOUNT - 1000) + "/tx_b_" + no);
        assertThat(jdbc.queryForObject("SELECT SUM(c.TAXABLE_SUPPLY_AMT + c.VAT_AMT + c.TAX_EXEMPT_AMT) FROM PAY_PAYMENT_REFUND c JOIN PAY_PAYMENT p ON p.PAYMENT_ID = c.PAYMENT_ID WHERE p.PAYMENT_NO = ?",
                Long.class, no)).isEqualTo(AMOUNT);
        assertThat(pg.cancelCalls(no + "-C001") + pg.cancelCalls(no + "-C002")).isZero();
        assertThat(processing(no)).containsEntry("PG_PAYMENT_STATUS_RAW_VAL", "CANCELED").containsEntry("PG_APPROVAL_TRANSACTION_NO", null);
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_PENDING");
        assertThat(commitment(orderNo)).isEqualTo("RESERVED");
        assertThat(refundQuery.hasUnconfirmedPayment(orderIdOf(orderNo))).isFalse();
        assertThat(refundQuery.canceledWithoutCharge(orderIdOf(orderNo))).isTrue();
        jdbc.update("UPDATE PAY_PAYMENT SET NEXT_INQUIRY_AT = ? WHERE PAYMENT_NO = ?", NOW, no);
        batch.inquireUnknownApprovals();
        assertThat(refundRows(no)).hasSize(2);
        List<String> bad = new java.util.ArrayList<>();
        for (String rule : List.of("APPROVED_TRANSACTION", "CARD_APPROVAL_COLUMNS", "CARD_IDENTITY_METHOD", "CANCEL_REASON_BASIS")) bad.addAll(checks.allKeys(rule));
        assertThat(bad).noneMatch(k -> k.equals("PAY_PAYMENT:" + n(p.get("PAYMENT_ID"))));
    }

    @Autowired com.shop.payment.mapper.PaymentCheckMapper checks;

    @Test
    @DisplayName("PG가 취소됨이라고 답함: 승인 시각이나 취소 내역을 모르면 지어내지 않는다. 결과 불명 그대로 두고 확인할 수 없는 항목을 남기며, 조회 한도에 닿아도 그 글을 덮지 않는다 (PYC-242)")
    void pgCanceledWithoutEvidence() {
        String orderNo = newOrder(), no = startCard(orderNo), pk = unknownPayment(no);
        pg.prepareInquiry(pk, req -> new PgPayment("CANCELED", pk, null, null, null, AMOUNT, 0L, null, null, null, null, null, no));
        jdbc.update("UPDATE PAY_PAYMENT SET INQUIRY_CNT = 9 WHERE PAYMENT_NO = ?", no);
        batch.inquireUnknownApprovals();
        assertThat(payment(no)).containsEntry("PAYMENT_STATUS_CD", "UNKNOWN").containsEntry("APPROVED_AT", null).containsEntry("APPROVED_AMT", new java.math.BigDecimal(0)).containsEntry("NEXT_INQUIRY_AT", NOW.plusHours(1));
        assertThat(processing(no)).containsEntry("PG_PAYMENT_STATUS_RAW_VAL", "CANCELED").containsEntry("MANUAL_CHECK_REASON_CD", "STATUS_MISMATCH");
        assertThat((String) processing(no).get("RESULT_CONFIRM_REASON_CN")).contains("남은 금액 0원", "확인 불가: 승인 시각, 취소 내역");
        assertThat(refundRequests(no)).isEmpty();
        assertThat(refundQuery.hasUnconfirmedPayment(orderIdOf(orderNo))).isFalse();
        assertThat(refundQuery.retryBlocked(orderIdOf(orderNo))).isTrue();   // 결과 불명이라 새 결제는 막힌다. 화면도 결제 단추를 숨긴다
        assertThat(refundQuery.canceledWithoutCharge(orderIdOf(orderNo))).isTrue();   // 남은 청구 0원은 PG가 답한 사실이다
    }

    @Autowired com.shop.payment.service.PaymentExceptionService exceptions;
    @Autowired com.shop.payment.mapper.PaymentMonitorMapper monitors;

    private void inquireAt(String no) {
        jdbc.update("UPDATE PAY_PAYMENT SET NEXT_INQUIRY_AT = ? WHERE PAYMENT_NO = ?", NOW, no);
        batch.inquireUnknownApprovals();
    }

    private long unknownAlerts() {
        return ((Number) monitors.unknownCounts(NOW.plusDays(1)).get("PAYMENTS")).longValue();
    }

    @Test
    @DisplayName("전액 취소라는 답이 있을 때만 담당자가 확인을 끝낸다: 결제 상태는 결과 불명 그대로, 알림에서 빠지고, 같은 답이면 다시 열리지 않고, 답이 달라지면 다시 열린다 (PYC-243)")
    void closeCanceledCheckAndReopen() {
        var memo = new com.shop.payment.service.PaymentExceptionService.ManualConfirm("NONE", "PG 관리자 화면에서 전액 취소와 남은 금액 0원 확인", "UNKNOWN");
        String no = startCard(newOrder()), pk = unknownPayment(no);
        PgPayment canceled = new PgPayment("CANCELED", pk, null, null, null, AMOUNT, 0L, null, null, null, null, null, no);
        pg.prepareInquiry(pk, req -> { throw new PgUnknownResultException("timeout"); });
        jdbc.update("UPDATE PAY_PAYMENT SET INQUIRY_CNT = 9 WHERE PAYMENT_NO = ?", no);
        inquireAt(no);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> exceptions.manualConfirm(1, no, memo)).hasMessageContaining("승인됐는지 모르는 결제");   // 증빙이 없으면 끝낼 수 없다

        pg.prepareInquiry(pk, req -> canceled);
        inquireAt(no);
        long before = unknownAlerts();
        assertThat(exceptions.manualConfirm(1, no, memo).resolved()).isTrue();
        assertThat(payment(no)).containsEntry("PAYMENT_STATUS_CD", "UNKNOWN");
        assertThat(processing(no).get("MANUAL_CHECK_RESOLVED_AT")).isNotNull();
        assertThat(unknownAlerts()).isEqualTo(before - 1);

        inquireAt(no);   // 같은 답
        assertThat(processing(no).get("MANUAL_CHECK_RESOLVED_AT")).isNotNull();
        assertThat(payment(no)).containsEntry("NEXT_INQUIRY_AT", NOW.plusHours(24));
        pg.prepareInquiry(pk, req -> { throw new PgUnknownResultException("timeout"); });
        inquireAt(no);   // 응답이 없는 것은 새 불일치가 아니다
        assertThat(processing(no).get("MANUAL_CHECK_RESOLVED_AT")).isNotNull();

        pg.prepareInquiry(pk, req -> approval(pk, no));   // 이제 승인이라고 답함
        inquireAt(no);
        assertThat(payment(no)).containsEntry("PAYMENT_STATUS_CD", "UNKNOWN");
        assertThat(processing(no)).containsEntry("MANUAL_CHECK_RESOLVED_AT", null).containsEntry("MANUAL_CHECK_REASON_CD", "STATUS_MISMATCH").containsEntry("PG_RESULT_CODE_RAW_VAL", "CANCELED_CONTRADICTED");
        assertThat(unknownAlerts()).isEqualTo(before);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> exceptions.manualConfirm(1, no, memo)).hasMessageContaining("승인됐는지 모르는 결제");
        inquireAt(no);   // 자동 조회는 몇 번을 물어도, 다시 "취소됨"이라고 해도 정하지 않는다
        pg.prepareInquiry(pk, req -> approval(pk, no).canceledBy("CANCELED", List.of(canceled("tx_" + no, AMOUNT))));
        inquireAt(no);
        assertThat(payment(no)).containsEntry("PAYMENT_STATUS_CD", "UNKNOWN").containsEntry("PG_RESULT_CODE_RAW_VAL", "CANCELED_CONTRADICTED");
        assertThat(refundRequests(no)).isEmpty();
        pg.prepareInquiry(pk, req -> approval(pk, no));
        assertThat(exceptions.inquire(1, no).paymentStatusCd()).isEqualTo("APPROVED");   // 담당자가 확인하고 다시 조회하면 지금 답을 따른다
    }

    @Test
    @DisplayName("담당자가 끝낸 취소 결제에 남은 금액이 생겼거나 거래가 없다고 답하면 다시 연다. 실패로 정하지 않는다 (PYC-243)")
    void closedCanceledCheckReopens() {
        var memo = new com.shop.payment.service.PaymentExceptionService.ManualConfirm("NONE", "PG 확인", "UNKNOWN");
        for (boolean notFound : new boolean[] {false, true}) {
            String no = startCard(newOrder()), pk = unknownPayment(no);
            pg.prepareInquiry(pk, req -> new PgPayment("CANCELED", pk, null, null, null, AMOUNT, 0L, null, null, null, null, null, no));
            inquireAt(no);
            exceptions.manualConfirm(1, no, memo);
            pg.prepareInquiry(pk, req -> {
                if (notFound) throw new com.shop.payment.pg.PgNotFoundException("NOT_FOUND_PAYMENT");
                return new PgPayment("CANCELED", pk, null, null, null, AMOUNT, 1000L, null, null, null, null, null, no);
            });
            inquireAt(no);
            assertThat(payment(no)).containsEntry("PAYMENT_STATUS_CD", "UNKNOWN");
            assertThat(processing(no)).containsEntry("MANUAL_CHECK_RESOLVED_AT", null).containsEntry("MANUAL_CHECK_REASON_CD", "STATUS_MISMATCH");
        }
    }

    @Test
    @DisplayName("PG가 일부만 취소됐다고 답하거나, 취소됨인데 남은 금액이 있으면 0원이라고 말하지 않는다 (PYC-242)")
    void pgCanceledWithBalance() {
        for (String status : List.of("CANCELED", "PARTIAL_CANCELED")) {
            String orderNo = newOrder(), no = startCard(orderNo), pk = unknownPayment(no);
            pg.prepareInquiry(pk, req -> approval(pk, no).canceledBy(status, List.of(canceled("tx_" + no, 1000))));
            batch.inquireUnknownApprovals();
            assertThat(payment(no)).containsEntry("PAYMENT_STATUS_CD", "UNKNOWN");
            assertThat(processing(no)).containsEntry("PG_PAYMENT_STATUS_RAW_VAL", status);
            assertThat(refundRequests(no)).isEmpty();
            assertThat(refundQuery.canceledWithoutCharge(orderIdOf(orderNo))).isFalse();
            assertThat(refundQuery.hasUnconfirmedPayment(orderIdOf(orderNo))).isTrue();
        }
    }

    @Test
    @DisplayName("결과 불명 조회: PG에 거래가 없어 실패한 결제는 취소된 결제가 아니라 처음부터 결제되지 않은 것이다 (PYC-242)")
    void neverPaidIsNotCanceled() {
        String orderNo = newOrder(), no = startCard(orderNo);
        unknownPayment(no);
        batch.inquireUnknownApprovals();
        assertThat(payment(no)).containsEntry("PAYMENT_STATUS_CD", "FAILED");
        assertThat(refundQuery.canceledWithoutCharge(orderIdOf(orderNo))).isFalse();
        assertThat(refundQuery.hasUnconfirmedPayment(orderIdOf(orderNo))).isFalse();
    }

    @Test
    @DisplayName("결과 불명 조회: 앞 예외를 운영자가 끝낸 결제도 조회 한도에 닿으면 예외를 다시 연다 (완료 일시·처리자를 비움)")
    void inquiryLimitReopensResolvedException() {
        String no = startCard(newOrder());
        String pk = unknownPayment(no);
        pg.prepareInquiry(pk, req -> { throw new PgUnknownResultException("timeout"); });
        jdbc.update("UPDATE PAY_PAYMENT_PROCESSING pr JOIN PAY_PAYMENT p ON p.PAYMENT_ID = pr.PAYMENT_ID SET pr.MANUAL_CHECK_REQUIRED_YN = 'Y', pr.MANUAL_CHECK_REASON_CD = 'OTHER',"
                + " pr.MANUAL_CHECK_RESOLVED_AT = ?, pr.MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID = 1 WHERE p.PAYMENT_NO = ?", NOW, no);
        jdbc.update("UPDATE PAY_PAYMENT SET INQUIRY_CNT = 9, NEXT_INQUIRY_AT = ? WHERE PAYMENT_NO = ?", NOW, no);
        batch.inquireUnknownApprovals();
        Map<String, Object> pr = jdbc.queryForMap("SELECT pr.* FROM PAY_PAYMENT_PROCESSING pr JOIN PAY_PAYMENT p ON p.PAYMENT_ID = pr.PAYMENT_ID WHERE p.PAYMENT_NO = ?", no);
        assertThat(pr).containsEntry("MANUAL_CHECK_REASON_CD", "INQUIRY_LIMIT_EXCEEDED").containsEntry("MANUAL_CHECK_RESOLVED_AT", null)
                .containsEntry("MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID", null);
    }

    @Test
    @DisplayName("결과 불명 조회: 승인 요청 뒤 2분 넘게 인증 완료에 머문 결제를 결과 불명으로 바꾸고 같은 실행에서 조회")
    void stuckAuthenticated() {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String pk = unknownPayment(no);
        // 승인 요청 뒤 T2가 돌지 못한 경우를 만든다
        jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_STATUS_CD = 'AUTHENTICATED', UNKNOWN_OCCURRED_AT = NULL, NEXT_INQUIRY_AT = NULL, APPROVAL_REQUESTED_AT = ?"
                + " WHERE PAYMENT_NO = ?", NOW.minusMinutes(3), no);
        pg.prepareInquiry(pk, req -> approval(pk, no));
        BatchRunRow r = batch.inquireUnknownApprovals();
        Map<String, Object> p = payment(no);
        assertThat(p.get("UNKNOWN_OCCURRED_AT")).isEqualTo(NOW);
        assertThat(p.get("PAYMENT_STATUS_CD")).isEqualTo("APPROVED");
        assertThat((String) run(r).get("RESULT_SUMMARY_JSON")).contains("\"to_unknown\": 1").contains("\"confirmed_approved\": 1");
    }

    // ---------------------------------------------------------------- 웹훅

    @Test
    @DisplayName("웹훅: 받으면 수신함에 넣고 200, 같은 웹훅은 중복 수신 횟수만, 처리기가 PG 조회로 승인 반영(확정 경로 WEBHOOK)")
    void webhookApplies() throws Exception {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String pk = unknownPayment(no);
        pg.prepareInquiry(pk, req -> approval(pk, no));
        String body = webhookBody(pk, no, "DONE", "2026-12-06T11:59:00.000+09:00");
        assertThat(postWebhook(body)).isEqualTo(200);
        assertThat(postWebhook(body)).isEqualTo(200);
        Map<String, Object> w = inbox(no);
        assertThat(w.get("WEBHOOK_PROCESSING_STATUS_CD")).isEqualTo("RECEIVED");
        assertThat(n(w.get("DUPLICATE_RECEIPT_CNT"))).isEqualTo(1);
        assertThat(w.get("WEBHOOK_VERIFICATION_METHOD_CD")).isEqualTo("NONE");
        assertThat(w.get("PG_EVENT_OCCURRED_AT")).isEqualTo(NOW.minusMinutes(1));
        assertThat(w.get("CREATED_BY_TYPE_CD")).isEqualTo("EXTERNAL");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_PG_WEBHOOK_INBOX WHERE PG_WEBHOOK_INBOX_ID > ?", Integer.class, maxInboxId)).isEqualTo(1);

        BatchRunRow r = webhooks.processInbox();
        w = inbox(no);
        assertThat(w.get("WEBHOOK_PROCESSING_STATUS_CD")).isEqualTo("APPLIED");
        assertThat(w.get("NEXT_RETRY_AT")).isNull();
        assertThat(w.get("PROCESSED_AT")).isEqualTo(NOW);
        assertThat(n(w.get("MATCHED_PAYMENT_ID"))).isEqualTo(n(payment(no).get("PAYMENT_ID")));
        Map<String, Object> p = payment(no);
        assertThat(p.get("PAYMENT_STATUS_CD")).isEqualTo("APPROVED");
        assertThat(p.get("RESULT_CONFIRM_ROUTE_CD")).isEqualTo("WEBHOOK");
        assertThat(orderStatus(orderNo)).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(run(r).get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");

        // 같은 결제의 다른 웹훅(다른 시각)은 이미 반영된 것으로 무시
        postWebhook(webhookBody(pk, no, "DONE", "2026-12-06T11:59:30.000+09:00"));
        webhooks.processInbox();
        assertThat(jdbc.queryForObject("SELECT CONCAT(WEBHOOK_PROCESSING_STATUS_CD, ':', WEBHOOK_PROCESSING_REASON_CD) FROM PAY_PG_WEBHOOK_INBOX"
                + " WHERE PAYMENT_NO = ? ORDER BY PG_WEBHOOK_INBOX_ID DESC LIMIT 1", String.class, no)).isEqualTo("IGNORED:ALREADY_APPLIED");
    }

    /** 반영을 막는 승인: 할부 개월이 음수라 결제 수단 상세의 CHECK에 걸린다 */
    private static PgPayment unapplicable(PgPayment a) {
        PgPayment.Card c = a.card();
        return new PgPayment(a.status(), a.paymentKey(), a.lastTransactionKey(), a.method(), a.approvedAt(), a.totalAmount(), a.balanceAmount(), a.discountAmount(), a.isPartialCancelable(),
                new PgPayment.Card(c.amount(), c.issuerCode(), c.acquirerCode(), c.number(), -1, c.isInterestFree(), c.interestPayer(), c.approveNo(), c.useCardPoint(), c.cardType(), c.ownerType(), c.authMethod()),
                a.easyPay(), a.receiptUrl(), a.orderId());
    }

    @Test
    @DisplayName("결과 불명 조회: PG 답은 받았는데 반영이 거듭 실패하면 결제와 주문은 그대로 두고, 조회 한도에 닿으면 예외 수동 처리로 올리고 1시간마다 다시 묻는다")
    void inquiryApplyErrorReachesLimit() {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String pk = unknownPayment(no);
        pg.prepareInquiry(pk, req -> unapplicable(approval(pk, no)));
        jdbc.update("UPDATE PAY_PAYMENT SET INQUIRY_CNT = 8, NEXT_INQUIRY_AT = ? WHERE PAYMENT_NO = ?", NOW, no);
        BatchRunRow r = batch.inquireUnknownApprovals();
        assertThat((String) run(r).get("FAILED_ITEM_JSON")).contains("PAYMENT:" + no).contains("APPLY_");
        assertThat(payment(no)).containsEntry("PAYMENT_STATUS_CD", "UNKNOWN").containsEntry("MANUAL_CHECK_REQUIRED_YN", "N").containsEntry("NEXT_INQUIRY_AT", NOW.plusMinutes(1));
        jdbc.update("UPDATE PAY_PAYMENT SET NEXT_INQUIRY_AT = ? WHERE PAYMENT_NO = ?", NOW, no);
        batch.inquireUnknownApprovals();
        Map<String, Object> p = payment(no);
        assertThat(n(p.get("INQUIRY_CNT"))).isEqualTo(10);
        assertThat(p).containsEntry("PAYMENT_STATUS_CD", "UNKNOWN").containsEntry("MANUAL_CHECK_REQUIRED_YN", "Y").containsEntry("MANUAL_CHECK_REASON_CD", "INQUIRY_LIMIT_EXCEEDED")
                .containsEntry("NEXT_INQUIRY_AT", NOW.plusHours(1));
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_PENDING");
    }

    @Test
    @DisplayName("웹훅: 결제에 반영하다 오류가 나면 결제는 그대로 두고 횟수를 세어 다시 하고, 한도를 넘으면 운영 검토 필요. 원인이 사라진 뒤 재처리하면 반영 (정책명세 50조 5항)")
    void webhookApplyErrorCounted() throws Exception {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String pk = unknownPayment(no);
        jdbc.update("UPDATE PAY_PAYMENT SET NEXT_INQUIRY_AT = ? WHERE PAYMENT_NO = ?", NOW.plusDays(1), no);
        pg.prepareInquiry(pk, req -> unapplicable(approval(pk, no)));
        postWebhook(webhookBody(pk, no, "DONE", "2026-12-06T11:59:00.000+09:00"));
        for (int i = 1; i <= 5; i++) {
            BatchRunRow r = webhooks.processInbox();
            assertThat(run(r).get("BATCH_RUN_STATUS_CD")).isNotEqualTo("SUCCEEDED");
            Map<String, Object> w = inbox(no);
            assertThat(n(w.get("RETRY_CNT"))).isEqualTo(i);
            assertThat(w).containsEntry("WEBHOOK_PROCESSING_STATUS_CD", "INQUIRY_FAILED").containsEntry("LAST_FAILURE_STAGE_CD", "APPLY").containsEntry("PROCESSED_AT", null);
            assertThat(w.get("NEXT_RETRY_AT")).isEqualTo(NOW.plusMinutes(1));
            assertThat(payment(no).get("PAYMENT_STATUS_CD")).isEqualTo("UNKNOWN");
            jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET NEXT_RETRY_AT = ? WHERE PAYMENT_NO = ?", NOW, no);
        }
        webhooks.processInbox();
        assertThat(inbox(no)).containsEntry("WEBHOOK_PROCESSING_STATUS_CD", "NEEDS_REVIEW").containsEntry("WEBHOOK_PROCESSING_REASON_CD", "RETRY_EXHAUSTED").containsEntry("NEXT_RETRY_AT", null);
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_PENDING");

        pg.prepareInquiry(pk, req -> approval(pk, no));
        jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET WEBHOOK_PROCESSING_STATUS_CD = 'RECEIVED', WEBHOOK_PROCESSING_REASON_CD = NULL, RETRY_CNT = 0, NEXT_RETRY_AT = ? WHERE PAYMENT_NO = ?", NOW, no);
        webhooks.processInbox();
        assertThat(inbox(no)).containsEntry("WEBHOOK_PROCESSING_STATUS_CD", "APPLIED");
        assertThat(payment(no).get("PAYMENT_STATUS_CD")).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("웹훅: 결제사가 알려 준 거래가 다른 주문의 것이면 결제를 바꾸지 않고 운영 검토로 (대기-27 A)")
    void webhookOtherOrder() throws Exception {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String pk = unknownPayment(no);
        pg.prepareInquiry(pk, r -> approval(pk, "20260101-AAAAAA001"));
        assertThat(postWebhook(webhookBody(pk, no, "DONE", "2026-12-06T11:59:00+09:00"))).isEqualTo(200);
        webhooks.processInbox();
        assertThat(inbox(no)).containsEntry("WEBHOOK_PROCESSING_STATUS_CD", "NEEDS_REVIEW").containsEntry("WEBHOOK_PROCESSING_REASON_CD", "TARGET_MISMATCH");
        assertThat(payment(no).get("PAYMENT_STATUS_CD")).isEqualTo("UNKNOWN");
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_PENDING");
    }

    @Test
    @DisplayName("웹훅: 결제를 못 찾으면 대상 매칭 대기로 다시, 한도를 넘으면 운영 검토 필요, 모르는 이벤트는 무시")
    void webhookWaitingAndUnsupported() throws Exception {
        String ghost = "20261206-ZZZZZZ001";
        postWebhook(webhookBody("pk-" + key(), ghost, "DONE", "2026-12-06T11:59:00+09:00"));
        mvc.perform(post("/api/pg/webhooks/TOSS_PAYMENTS").contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventType\":\"PAYOUT_STATUS_CHANGED\",\"createdAt\":\"2026-12-06T11:59:00+09:00\",\"data\":{}}"));
        assertThat(mvc.perform(post("/api/pg/webhooks/toss").contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse().getStatus())
                .isEqualTo(400);
        assertThat(postWebhook("{\"eventType\":\"" + "x".repeat(300_000) + "\"}")).isEqualTo(413);   // 너무 큰 본문은 풀지 않고 거절

        BatchRunRow r = webhooks.processInbox();
        Map<String, Object> w = inbox(ghost);
        assertThat(w.get("WEBHOOK_PROCESSING_STATUS_CD")).isEqualTo("WAITING_MATCH");
        assertThat(w.get("WEBHOOK_PROCESSING_REASON_CD")).isEqualTo("TARGET_NOT_FOUND");
        assertThat(n(w.get("RETRY_CNT"))).isEqualTo(1);
        assertThat(w.get("NEXT_RETRY_AT")).isEqualTo(NOW.plusMinutes(1));
        assertThat(w.get("LAST_FAILURE_STAGE_CD")).isEqualTo("MATCH");
        assertThat(jdbc.queryForObject("SELECT CONCAT(WEBHOOK_PROCESSING_STATUS_CD, ':', WEBHOOK_PROCESSING_REASON_CD) FROM PAY_PG_WEBHOOK_INBOX"
                + " WHERE WEBHOOK_EVENT_TYPE_RAW_VAL = 'PAYOUT_STATUS_CHANGED' AND PG_WEBHOOK_INBOX_ID > ?", String.class, maxInboxId)).isEqualTo("IGNORED:UNSUPPORTED_EVENT");
        assertThat(run(r).get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");

        jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET RETRY_CNT = 5, NEXT_RETRY_AT = ? WHERE PG_WEBHOOK_INBOX_ID = ?", NOW, w.get("PG_WEBHOOK_INBOX_ID"));
        webhooks.processInbox();
        w = inbox(ghost);
        assertThat(w.get("WEBHOOK_PROCESSING_STATUS_CD")).isEqualTo("NEEDS_REVIEW");
        assertThat(w.get("WEBHOOK_PROCESSING_REASON_CD")).isEqualTo("RETRY_EXHAUSTED");
        assertThat(w.get("REVIEW_REQUIRED_AT")).isEqualTo(NOW);
        assertThat(w.get("NEXT_RETRY_AT")).isNull();
    }

    @Test
    @DisplayName("이상 승인: 만료 배치가 만료한 결제가 웹훅 뒤 조회로 승인이 확인되면 이상 승인(이전 사유·경로 유지)과 자동 전액 취소, 주문은 만료 그대로")
    void lateApprovalIsAbnormal() throws Exception {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        overdue(orderNo);
        batch.expireOverdueOrders();
        assertThat(payment(no).get("PAYMENT_STATUS_CD")).isEqualTo("EXPIRED");

        String pk = "pk-" + key();
        pg.prepareInquiry(pk, req -> approval(pk, no));
        postWebhook(webhookBody(pk, no, "DONE", "2026-12-06T11:59:00+09:00"));
        webhooks.processInbox();

        Map<String, Object> p = payment(no);
        assertThat(p.get("PAYMENT_STATUS_CD")).isEqualTo("APPROVED");
        assertThat(p.get("ABNORMAL_APPROVAL_YN")).isEqualTo("Y");
        assertThat(p.get("PAYMENT_FAILURE_REASON_CD")).isEqualTo("ORDER_EXPIRED");
        assertThat(p.get("EXPIRED_AT")).isNotNull();
        assertThat(p.get("RESULT_CONFIRM_ROUTE_CD")).isEqualTo("WEBHOOK");
        assertThat(p.get("BEFORE_ABNORMAL_APPROVAL_RESULT_CONFIRM_ROUTE_CD")).isEqualTo("INTERNAL_DECISION");
        assertThat(p.get("MANUAL_CHECK_REQUIRED_YN")).isEqualTo("N");   // 예외 수동 처리 대신 자동 전액 취소 (IM-92 A)
        assertThat(((Number) p.get("PG_CANCELED_AMT")).longValue()).isEqualTo(AMOUNT);
        assertThat(jdbc.queryForObject("SELECT CONCAT(PAYMENT_REFUND_REASON_CD, ':', REFUND_REQUEST_STATUS_CD, ':', REFUND_REQUEST_KEY_VAL)"
                + " FROM PAY_REFUND_REQUEST WHERE TARGET_PAYMENT_ID = ?", String.class, p.get("PAYMENT_ID")))
                .isEqualTo("ABNORMAL_APPROVAL_AUTO_CANCEL:COMPLETED:ABNORMAL:" + p.get("PAYMENT_ID"));
        assertThat(orderStatus(orderNo)).isEqualTo("PAYMENT_EXPIRED");
        assertThat(inbox(no).get("WEBHOOK_PROCESSING_STATUS_CD")).isEqualTo("APPLIED");
        // 이상 승인 자동 취소 안내 1건: 판정 트랜잭션의 대기 행, 회원, 변수 주문번호·결제금액 (구현 IM-261 A, IM-263 A)
        Map<String, Object> n = jdbc.queryForMap("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", "PAY_ABNORMAL_APPROVAL_CANCELED:" + p.get("PAYMENT_ID"));
        assertThat(n).containsEntry("NOTIFICATION_CHANNEL_CD", "ALIMTALK").containsEntry("RECIPIENT_TYPE_CD", "MEMBER")
                .containsEntry("BUSINESS_REF_TYPE_CD", "PAY_PAYMENT");
        assertThat(n.get("TEMPLATE_VARIABLE_JSON").toString()).contains(orderNo).contains(String.format("%,d원", AMOUNT));
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성: 같은 작업을 두 실행기가 동시에 시작하면 작업 행 잠금으로 하나만 실행 행을 남긴다")
    void concurrentSameJob() throws Exception {
        CountDownLatch inBody = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(1);
        try {
            Future<BatchRunRow> first = ex.submit(() -> runner.run("ORD_PAYMENT_EXPIRY", ctx -> {
                inBody.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertThat(inBody.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(job("ORD_PAYMENT_EXPIRY").get("LOCK_OWNER_INSTANCE_NM")).isEqualTo("test-batch");
            BatchRunRow second = batch.expireOverdueOrders();   // 잠금을 못 잡아 시작하지 않음
            assertThat(second).isNull();
            release.countDown();
            assertThat(first.get().batchRunStatusCd).isEqualTo("SUCCEEDED");
        } finally {
            ex.shutdown();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", Integer.class, maxRunId)).isEqualTo(1);
        assertThat(job("ORD_PAYMENT_EXPIRY").get("LOCK_EXPIRES_AT")).isNull();
        BatchRunRow third = batch.expireOverdueOrders();   // 잠금이 풀린 뒤에는 다시 실행
        assertThat(third).isNotNull();
    }

    @Test
    @DisplayName("동시성: 만료 배치가 고른 주문의 기한을 결제 시작이 먼저 늘리면 배치는 기다렸다 건너뛰고, 배치가 먼저 만료하면 결제 시작은 거부 (IM-963 A)")
    void expiryVsPaymentStart() throws Exception {
        String easyDue = "UPDATE SYS_CODE SET ATTR1_VAL = ? WHERE CODE_GROUP_CD = 'ORDER_POLICY' AND CODE_CD = 'PAYMENT_DUE_EASY_PAY'";
        PaymentStartRequest easy = new PaymentStartRequest("EASY_PAY", "KAKAO_PAY");
        ExecutorService ex = Executors.newFixedThreadPool(1);
        try {
            jdbc.update(easyDue, "60");
            codes.reload();
            String a = newOrder();
            overdue(a);   // 주문한 지 40분, 저장된 기한은 10분 전
            Future<BatchRunRow> f = new org.springframework.transaction.support.TransactionTemplate(tm).execute(s -> {
                payments.start(MEMBER, a, SalesChannel.APP, key(), "127.0.0.1", easy);   // 주문 행을 잠근 채 기한을 늘림 (커밋 전)
                Future<BatchRunRow> b = ex.submit(() -> batch.expireOverdueOrders());
                assertThat(someoneWaits(10_000)).as("배치가 주문 행을 기다림").isTrue();
                return b;
            });
            BatchRunRow r = f.get(30, TimeUnit.SECONDS);
            assertThat(orderStatus(a)).isEqualTo("PAYMENT_PENDING");
            assertThat(jdbc.queryForObject("SELECT PAYMENT_DUE_AT FROM ORD_ORDER WHERE ORDER_NO = ?", LocalDateTime.class, a)).isEqualTo(NOW.plusMinutes(20));
            assertThat(n(run(r).get("SKIP_CNT"))).isEqualTo(2);   // 이 주문 + 테스트 데이터 주문 4

            String b = newOrder();
            overdue(b);
            batch.expireOverdueOrders();
            assertThat(orderStatus(b)).isEqualTo("PAYMENT_EXPIRED");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> payments.start(MEMBER, b, SalesChannel.APP, key(), "127.0.0.1", easy))
                    .isInstanceOfSatisfying(com.shop.common.web.BusinessException.class, e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.ORDER_NOT_PAYABLE));
        } finally {
            ex.shutdown();
            jdbc.update(easyDue, "30");
            codes.reload();
        }
    }

    /** 잠금을 기다리는 트랜잭션이 생길 때까지 최대 ms 동안 본다 */
    private boolean someoneWaits(long ms) {
        long end = System.currentTimeMillis() + ms;
        try {
            while (System.currentTimeMillis() < end) {
                try (java.sql.Connection c = java.sql.DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword());
                     java.sql.ResultSet rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM information_schema.INNODB_TRX WHERE trx_state = 'LOCK WAIT'")) {
                    rs.next();
                    if (rs.getInt(1) > 0) return true;
                }
                Thread.sleep(150);   // INNODB_TRX는 0.1초 안에 다시 읽으면 예전 값을 돌려주고, 자주 읽는 동안은 갱신되지 않는다
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return false;
    }

    @Test
    @DisplayName("동시성: 승인이 PG 응답을 기다리는 동안 기한이 지나 만료 배치가 돌면 그 주문은 건너뛰고, 승인이 끝나면 결제 완료")
    void expiryVsApproval() throws Exception {
        String orderNo = newOrder();
        String no = startCard(orderNo);
        String pk = "pk-" + key();
        CountDownLatch inPg = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        pg.prepare(pk, r -> {
            inPg.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return FakePgClient.cardApproval(r, OffsetDateTime.parse("2026-12-06T12:00:00+09:00"));
        });
        ExecutorService ex = Executors.newFixedThreadPool(1);
        List<String> st = new ArrayList<>();
        try {
            Future<String> f = ex.submit(() -> payments.confirm(MEMBER, no, new PaymentConfirmRequest(pk, AMOUNT)).paymentStatusCd);
            assertThat(inPg.await(10, TimeUnit.SECONDS)).isTrue();   // T1 커밋(승인 요청 일시 선점) 뒤 PG 호출 중
            overdue(orderNo);
            BatchRunRow r = batch.expireOverdueOrders();
            st.add(orderStatus(orderNo));
            assertThat(n(run(r).get("SKIP_CNT"))).isEqualTo(2);   // 이 주문 + 테스트 데이터 주문 4
            release.countDown();
            st.add(f.get());
        } finally {
            ex.shutdown();
        }
        assertThat(st).containsExactly("PAYMENT_PENDING", "APPROVED");
        assertThat(orderStatus(orderNo)).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER_ITEM_STATUS_HIST h JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = h.ORDER_ITEM_ID"
                + " JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ? AND h.STATUS_CHANGE_REASON_CD = 'PAYMENT_TIMEOUT'", Integer.class, orderNo)).isZero();
    }

    @Test
    @DisplayName("도서산간 (IM-993): 막기 전에 제주로 만든 미결제 주문은 결제를 시작할 수 없고, 결제 기한이 지나면 만료 배치가 주문을 만료하고 재고를 처음 수량으로 되돌린다")
    void remoteAreaOrderExpires() {
        String avail = "SELECT SUM(GENERAL_ORDERABLE_QTY) FROM INV_STOCK WHERE SKU_ID = 1";
        long before = jdbc.queryForObject(avail, Long.class);
        String no = newOrder();
        assertThat(jdbc.queryForObject(avail, Long.class)).isEqualTo(before - 1);
        jdbc.update("UPDATE ORD_ORDER_DETAIL d JOIN ORD_ORDER o ON o.ORDER_ID = d.ORDER_ID SET d.POSTAL_CODE_VAL = '63309', d.ROAD_ADDR = '제주특별자치도 제주시 첨단로 242' WHERE o.ORDER_NO = ?", no);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> startCard(no)).hasMessageContaining("도서산간");
        assertThat(orderStatus(no)).isEqualTo("PAYMENT_PENDING");
        overdue(no);
        batch.expireOverdueOrders();
        assertThat(orderStatus(no)).isEqualTo("PAYMENT_EXPIRED");
        assertThat(jdbc.queryForObject(avail, Long.class)).isEqualTo(before);
    }
}
