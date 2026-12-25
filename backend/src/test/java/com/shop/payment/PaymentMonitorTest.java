package com.shop.payment;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.notification.service.NotificationService;
import com.shop.payment.service.PaymentMonitorService;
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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 결제 감시 PAY_MONITOR (결제 PYC-217 A, 배치 BT-55 A, 구현 IM-330 A·IM-332 A·IM-333 A·IM-335 A).
 * 기준 건수·최소 실패 수는 시험하기 쉽게 2로 둔다(설정값 기본 5·20). 테스트 데이터의 대기 웹훅 3·4(11-12, 11-20 16:05 수신)가 밀림 2건이다.
 * 결제 1(실패)·5(승인 요청 중)를 잠시 바꾸고 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PaymentMonitorTest.Config.class})
class PaymentMonitorTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 20, 23, 2);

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
            c.set(NOW);
            return c;
        }

        @Bean
        @Primary
        PaymentMonitorPolicy testMonitorPolicy(com.shop.common.code.PolicyValues values) {
            // 밀림 시간 10분·기타 실패 비율 10%는 공통코드 값 그대로, 기준 건수·최소 실패 수만 2 (구현 IM-568 A 뒤)
            return new PaymentMonitorPolicy(values, 2) {
                @Override public int backlogCount() { return 2; }
            };
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired PaymentMonitorService monitor;
    @Autowired NotificationService notifications;

    static final String COLS = "PAYMENT_ID, PAYMENT_STATUS_CD, PAYMENT_FAILURE_REASON_CD, RESULT_CONFIRM_ROUTE_CD,"
            + " FAILED_AT, UNKNOWN_OCCURRED_AT, RESULT_CONFIRMED_AT";
    long maxRun, maxSend;
    List<Map<String, Object>> savedPays;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxRun = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        maxSend = jdbc.queryForObject("SELECT COALESCE(MAX(NOTIFICATION_SEND_ID), 0) FROM SYS_NOTIFICATION_SEND", Long.class);
        savedPays = jdbc.queryForList("SELECT " + COLS + " FROM PAY_PAYMENT WHERE PAYMENT_ID IN (1, 5)");
    }

    @AfterEach
    void restore() {
        for (Map<String, Object> p : savedPays)
            jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_STATUS_CD = ?, PAYMENT_FAILURE_REASON_CD = ?, RESULT_CONFIRM_ROUTE_CD = ?,"
                            + " FAILED_AT = ?, UNKNOWN_OCCURRED_AT = ?, RESULT_CONFIRMED_AT = ? WHERE PAYMENT_ID = ?",
                    p.get("PAYMENT_STATUS_CD"), p.get("PAYMENT_FAILURE_REASON_CD"), p.get("RESULT_CONFIRM_ROUTE_CD"),
                    p.get("FAILED_AT"), p.get("UNKNOWN_OCCURRED_AT"), p.get("RESULT_CONFIRMED_AT"), p.get("PAYMENT_ID"));
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSend);
        jdbc.update("UPDATE SYS_BATCH_JOB SET LOCK_EXPIRES_AT = NULL, LOCK_OWNER_INSTANCE_NM = NULL, CURRENT_BATCH_RUN_ID = NULL WHERE JOB_CD = 'PAY_MONITOR'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
    }

    private List<String> keys(String item) {
        return jdbc.queryForList("SELECT SEND_KEY_VAL FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND SEND_KEY_VAL LIKE ? ORDER BY SEND_KEY_VAL",
                String.class, maxSend, "PAY_MONITOR_ALERT:" + item + ":%");
    }

    @Test
    @DisplayName("밀림: 웹훅 미처리 2건(기준 이상)은 받는 사람마다 1건, 결과 불명 승인 1건(기준 미만)은 없음, 같은 5분 구간 재실행은 중복 없음, 다음 구간은 새로")
    void backlogAlerts() {
        jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_STATUS_CD = 'UNKNOWN', UNKNOWN_OCCURRED_AT = ? WHERE PAYMENT_ID = 5",
                NOW.minusHours(1));
        List<Long> to = notifications.activeAdminsWithPermission("PAY_PAYMENT", "WRITE");
        assertThat(to).isNotEmpty();

        BatchRunRow r = monitor.monitor();
        assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(keys("WEBHOOK_BACKLOG")).hasSize(to.size()).allMatch(k -> k.startsWith("PAY_MONITOR_ALERT:WEBHOOK_BACKLOG:202611202300:"));
        assertThat(keys("UNKNOWN_APPROVAL")).isEmpty();
        assertThat(keys("UNKNOWN_CANCEL")).isEmpty();
        assertThat(keys("REFUND_RETRY_BACKLOG")).isEmpty();
        assertThat(String.valueOf(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, r.batchRunId)))
                .contains("WEBHOOK_BACKLOG");

        clock.set(NOW.plusMinutes(2));   // 같은 5분 구간 (23:00~23:05)
        monitor.monitor();
        assertThat(keys("WEBHOOK_BACKLOG")).hasSize(to.size());

        clock.set(NOW.plusMinutes(5));   // 다음 구간 23:05
        monitor.monitor();
        assertThat(keys("WEBHOOK_BACKLOG")).hasSize(to.size() * 2);
    }

    @Test
    @DisplayName("보관 기한(12개월)이 지난 미처리 웹훅은 1건이라도 하루 한 번, 운영 검토 필요도 센다. 처리가 끝난 행은 세지 않음 (구현 IM-609 A)")
    void webhookOverRetention() {
        List<Map<String, Object>> saved = jdbc.queryForList("SELECT PG_WEBHOOK_INBOX_ID, RECEIVED_AT FROM PAY_PG_WEBHOOK_INBOX WHERE PG_WEBHOOK_INBOX_ID IN (1, 3)");
        try {
            jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET RECEIVED_AT = '2025-11-19 23:59:59' WHERE PG_WEBHOOK_INBOX_ID = 1");   // 적용됨
            jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET RECEIVED_AT = '2025-11-20 00:00:00' WHERE PG_WEBHOOK_INBOX_ID = 3");   // 기한이 된 날
            monitor.monitor();
            assertThat(keys("WEBHOOK_OVER_RETENTION")).isEmpty();
            jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET RECEIVED_AT = '2025-11-19 23:59:59' WHERE PG_WEBHOOK_INBOX_ID = 3");
            clock.set(NOW.plusMinutes(5));
            monitor.monitor();
            int n = notifications.activeAdminsWithPermission("PAY_PAYMENT", "WRITE").size();
            assertThat(keys("WEBHOOK_OVER_RETENTION")).hasSize(n).allMatch(k -> k.startsWith("PAY_MONITOR_ALERT:WEBHOOK_OVER_RETENTION:20261120:"));
            clock.set(NOW.plusMinutes(10));
            monitor.monitor();
            assertThat(keys("WEBHOOK_OVER_RETENTION")).hasSize(n);
        } finally {
            for (Map<String, Object> r : saved)
                jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET RECEIVED_AT = ? WHERE PG_WEBHOOK_INBOX_ID = ?", r.get("RECEIVED_AT"), r.get("PG_WEBHOOK_INBOX_ID"));
        }
    }

    @Test
    @DisplayName("기타 실패 비율: 그날 실패가 최소 수 미만이면 판단 안 함, 넘으면 받는 사람마다 하루 한 번 (구현 IM-333 A)")
    void otherFailureRate() {
        // 그날 실패는 결제 1 한 건(실패 일시를 오늘로) → 기타로 바꿔도 최소 2건 미만이라 판단하지 않음
        jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_FAILURE_REASON_CD = 'OTHER', RESULT_CONFIRM_ROUTE_CD = 'BROWSER_RETURN', FAILED_AT = ? WHERE PAYMENT_ID = 1", NOW.minusHours(3));
        monitor.monitor();
        assertThat(keys("OTHER_FAILURE_RATE")).isEmpty();

        // 두 번째 실패(기타) → 2건 중 2건 = 100% > 10%
        jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_STATUS_CD = 'FAILED', PAYMENT_FAILURE_REASON_CD = 'OTHER',"
                + " RESULT_CONFIRM_ROUTE_CD = 'BROWSER_RETURN', FAILED_AT = ?, RESULT_CONFIRMED_AT = ? WHERE PAYMENT_ID = 5", NOW.minusHours(2), NOW.minusHours(2));
        clock.set(NOW.plusMinutes(5));
        monitor.monitor();
        int n = notifications.activeAdminsWithPermission("PAY_PAYMENT", "WRITE").size();
        assertThat(keys("OTHER_FAILURE_RATE")).hasSize(n).allMatch(k -> k.startsWith("PAY_MONITOR_ALERT:OTHER_FAILURE_RATE:20261120:"));

        clock.set(NOW.plusMinutes(15));   // 같은 날 다음 구간에도 다시 보내지 않음
        monitor.monitor();
        assertThat(keys("OTHER_FAILURE_RATE")).hasSize(n);
    }

    @Test
    @DisplayName("환불 기한 (IM-893 A): 끝나지 않은 환불 요청의 기한이 다음 영업일 안이면 09시 뒤 첫 감시에서 받는 사람마다 하루 1건, 같은 날 다시 보내지 않음, 09시 전에는 보내지 않음")
    void refundDue() {
        Map<String, Object> saved = jdbc.queryForMap("SELECT * FROM PAY_REFUND_REQUEST WHERE REFUND_REQUEST_ID = 2");
        try {
            jdbc.update("UPDATE PAY_REFUND_REQUEST SET REFUND_REQUEST_STATUS_CD = 'REQUESTED', COMPLETED_AT = NULL, REFUND_DUE_DT = '2026-11-23',"
                    + " PAYMENT_REFUND_COMPLETED_AMT = 0, POINT_RESTORE_COMPLETED_AMT = 0, DEPOSIT_RESTORE_COMPLETED_AMT = 0, NEXT_PROCESS_AT = '2026-12-31 00:00:00' WHERE REFUND_REQUEST_ID = 2");   // 11-20(금) 다음 영업일 11-23(월)
            clock.set(LocalDateTime.of(2026, 11, 20, 8, 55));
            monitor.monitor();
            assertThat(keys("REFUND_DUE")).isEmpty();
            clock.set(LocalDateTime.of(2026, 11, 20, 9, 0));
            monitor.monitor();
            int n = notifications.activeAdminsWithPermission("PAY_PAYMENT", "WRITE").size();
            assertThat(keys("REFUND_DUE")).hasSize(n).allMatch(k -> k.startsWith("PAY_MONITOR_ALERT:REFUND_DUE:20261120:"));
            clock.set(LocalDateTime.of(2026, 11, 20, 9, 5));
            monitor.monitor();
            assertThat(keys("REFUND_DUE")).hasSize(n);
        } finally {
            jdbc.update("UPDATE PAY_REFUND_REQUEST SET REFUND_REQUEST_STATUS_CD = ?, COMPLETED_AT = ?, REFUND_DUE_DT = ?, PAYMENT_REFUND_COMPLETED_AMT = ?,"
                    + " POINT_RESTORE_COMPLETED_AMT = ?, DEPOSIT_RESTORE_COMPLETED_AMT = ?, NEXT_PROCESS_AT = ? WHERE REFUND_REQUEST_ID = 2",
                    saved.get("REFUND_REQUEST_STATUS_CD"), saved.get("COMPLETED_AT"), saved.get("REFUND_DUE_DT"), saved.get("PAYMENT_REFUND_COMPLETED_AMT"),
                    saved.get("POINT_RESTORE_COMPLETED_AMT"), saved.get("DEPOSIT_RESTORE_COMPLETED_AMT"), saved.get("NEXT_PROCESS_AT"));
        }
    }

    @Test
    @DisplayName("결과를 오래 모르는 결제 (대기-59 A): 하루 안은 알리지 않고, 하루가 지나면 결제 담당, 이틀이 지나면 최고 관리자에게도. 같은 날 다시 돌아도 한 번, 09시 전에는 없음")
    void unknownTooLong() {
        List<Long> pay = notifications.activeAdminsWithPermission("PAY_PAYMENT", "WRITE"), root = notifications.activeAdminsWithRole("SUPER_ADMIN");
        assertThat(root).isNotEmpty();
        String sql = "UPDATE PAY_PAYMENT SET PAYMENT_STATUS_CD = 'UNKNOWN', UNKNOWN_OCCURRED_AT = ? WHERE PAYMENT_ID = 5";
        jdbc.update(sql, NOW.minusHours(23));
        monitor.monitor();
        assertThat(keys("UNKNOWN_OVER_1D")).isEmpty();

        jdbc.update(sql, NOW.minusHours(25));
        monitor.monitor();
        clock.set(NOW.plusMinutes(5));
        monitor.monitor();
        assertThat(keys("UNKNOWN_OVER_1D")).hasSize(pay.size());
        assertThat(keys("UNKNOWN_OVER_2D")).isEmpty();

        jdbc.update(sql, NOW.minusHours(49));
        clock.set(NOW.plusDays(1).withHour(8));
        monitor.monitor();
        assertThat(keys("UNKNOWN_OVER_2D")).isEmpty();
        clock.set(NOW.plusDays(1).withHour(9));
        monitor.monitor();
        assertThat(keys("UNKNOWN_OVER_1D")).hasSize(pay.size() * 2);
        assertThat(keys("UNKNOWN_OVER_2D")).hasSize(root.size());
        assertThat(jdbc.queryForObject("SELECT PAYMENT_STATUS_CD FROM PAY_PAYMENT WHERE PAYMENT_ID = 5", String.class)).isEqualTo("UNKNOWN");
    }

    @Autowired com.shop.payment.service.WebhookReviewService reviews;

    @Test
    @DisplayName("웹훅 운영 검토 (PYC-130 A): 재처리는 수신으로 되돌리고 재시도 0·다음 처리 = 지금, 종결은 무시·처리 일시, 둘 다 검토 완료 일시·관리자. 검토 필요가 아니면 409")
    void webhookReview() {
        Map<String, Object> saved = jdbc.queryForMap("SELECT * FROM PAY_PG_WEBHOOK_INBOX WHERE PG_WEBHOOK_INBOX_ID = 1");
        String cols = "WEBHOOK_PROCESSING_STATUS_CD, WEBHOOK_PROCESSING_REASON_CD, RETRY_CNT, NEXT_RETRY_AT, PROCESSED_AT, REVIEW_REQUIRED_AT, REVIEW_RESOLVED_AT, REVIEW_RESOLVED_BY_ADMIN_USER_ID";
        try {
            String review = "UPDATE PAY_PG_WEBHOOK_INBOX SET WEBHOOK_PROCESSING_STATUS_CD = 'NEEDS_REVIEW', WEBHOOK_PROCESSING_REASON_CD = 'RETRY_EXHAUSTED', RETRY_CNT = 5,"
                    + " NEXT_RETRY_AT = NULL, PROCESSED_AT = NULL, REVIEW_REQUIRED_AT = '2026-11-20 22:00:00', REVIEW_RESOLVED_AT = NULL, REVIEW_RESOLVED_BY_ADMIN_USER_ID = NULL"
                    + " WHERE PG_WEBHOOK_INBOX_ID = 1";
            jdbc.update(review);
            assertThat(reviews.list(false)).isNotEmpty();
            var r = reviews.reprocess(1, 1);
            assertThat(r.after()).isEqualTo("RECEIVED");
            assertThat(jdbc.queryForMap("SELECT " + cols + " FROM PAY_PG_WEBHOOK_INBOX WHERE PG_WEBHOOK_INBOX_ID = 1"))
                    .containsEntry("WEBHOOK_PROCESSING_STATUS_CD", "RECEIVED").containsEntry("RETRY_CNT", 0).containsEntry("NEXT_RETRY_AT", NOW)
                    .containsEntry("REVIEW_RESOLVED_AT", NOW).containsEntry("WEBHOOK_PROCESSING_REASON_CD", null);
            assertThatThrownBy(() -> reviews.dismiss(1, 1)).isInstanceOf(com.shop.common.web.BusinessException.class);
            jdbc.update(review);
            var d = reviews.dismiss(1, 1);
            assertThat(d.after()).isEqualTo("IGNORED");
            assertThat(jdbc.queryForMap("SELECT " + cols + " FROM PAY_PG_WEBHOOK_INBOX WHERE PG_WEBHOOK_INBOX_ID = 1"))
                    .containsEntry("WEBHOOK_PROCESSING_STATUS_CD", "IGNORED").containsEntry("WEBHOOK_PROCESSING_REASON_CD", "RETRY_EXHAUSTED").containsEntry("PROCESSED_AT", NOW);
        } finally {
            jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET WEBHOOK_PROCESSING_STATUS_CD = ?, WEBHOOK_PROCESSING_REASON_CD = ?, RETRY_CNT = ?, NEXT_RETRY_AT = ?, PROCESSED_AT = ?,"
                            + " REVIEW_REQUIRED_AT = ?, REVIEW_RESOLVED_AT = ?, REVIEW_RESOLVED_BY_ADMIN_USER_ID = ? WHERE PG_WEBHOOK_INBOX_ID = 1",
                    saved.get("WEBHOOK_PROCESSING_STATUS_CD"), saved.get("WEBHOOK_PROCESSING_REASON_CD"), saved.get("RETRY_CNT"), saved.get("NEXT_RETRY_AT"),
                    saved.get("PROCESSED_AT"), saved.get("REVIEW_REQUIRED_AT"), saved.get("REVIEW_RESOLVED_AT"), saved.get("REVIEW_RESOLVED_BY_ADMIN_USER_ID"));
        }
    }
}
