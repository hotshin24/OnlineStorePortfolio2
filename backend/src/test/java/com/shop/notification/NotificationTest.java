package com.shop.notification;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.notification.service.NotificationBatchService;
import com.shop.notification.service.NotificationSender;
import com.shop.notification.service.NotificationSender.Claim;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.ContractResendBatchService;
import com.shop.order.service.OrderNoticeAdminService;
import com.shop.order.service.OrderNotices;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import jakarta.servlet.http.Cookie;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 알림 발송 기반과 주문 법정 통지 (구현 IM-225 A~IM-236 A). 회원 1이 코트 블랙 M(SKU 1)을 사서 2026-12-06 12:00에 결제를 마치면
 * 청약 수신 확인·계약 서면 교부 대기 행이 생기고, 발송 → 결과 조회로 주문 행에 일시가 들어간다.
 * 공유 테스트 데이터의 대기·발송 중 행과 다른 테스트가 남긴 대기 행은 미리 먼 뒤로 미뤄 두고 끝나면 되돌린다. 모두 커밋되므로 끝나면 이번 행을 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, NotificationTest.Clocks.class})
class NotificationTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long MEMBER = 1;
    static final String PHONE = NotificationTestSupport.MEMBER_PHONE;
    static final String EMAIL = NotificationTestSupport.MEMBER_EMAIL;
    static final String PW = "Shop!Pass2026";
    static final LocalDateTime FAR = LocalDateTime.of(2099, 1, 1, 0, 0);

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired OrderNotices notices;
    @Autowired ContractResendBatchService contractResend;
    @Autowired OrderNoticeAdminService noticeAdmin;
    @Autowired NotificationSender sender;
    @Autowired NotificationBatchService batch;
    @Autowired FakeNotificationVendorClient vendor;
    @Autowired FieldCipher cipher;
    @Autowired PasswordEncoder passwords;
    @Autowired PlatformTransactionManager tm;

    long maxOrderId, maxSendId, maxRunId, maxLedgerId, maxCodeId, maxSessionId, maxAccessId;
    List<Map<String, Object>> savedStock, savedJobs, savedDeferred, savedAdmins;
    Map<String, Object> savedMember;

    @BeforeEach
    void save() {
        clock.set(NOW);
        vendor.clearPrepared();
        maxOrderId = max("ORDER_ID", "ORD_ORDER");
        maxSendId = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxRunId = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxLedgerId = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxCodeId = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxSessionId = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxAccessId = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, SAFETY_STOCK_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT,"
                + " STOCK_QUANTITY_CHANGED_AT, LAST_OUTBOUND_AT FROM INV_STOCK");
        savedJobs = jdbc.queryForList("SELECT * FROM SYS_BATCH_JOB WHERE JOB_CD LIKE 'SYS_NOTIFICATION_%' OR JOB_CD = 'ORD_WRITTEN_NOTICE_RESEND'");
        jdbc.update("UPDATE SYS_BATCH_JOB SET USE_YN = 'Y', STOP_REASON_CN = NULL WHERE JOB_CD = 'ORD_WRITTEN_NOTICE_RESEND'");   // 테스트 데이터는 사용 중지 사례
        // 이번 테스트가 만들지 않은 보낼 행은 먼 뒤로 미룬다 (발송 배치가 잡지 않게)
        savedDeferred = jdbc.queryForList("SELECT NOTIFICATION_SEND_ID, SCHEDULED_SEND_AT, LOCK_EXPIRES_AT FROM SYS_NOTIFICATION_SEND"
                + " WHERE NOTIFICATION_SEND_STATUS_CD IN ('PENDING', 'SENDING')");
        for (Map<String, Object> r : savedDeferred)
            jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET SCHEDULED_SEND_AT = ?, LOCK_EXPIRES_AT = CASE WHEN LOCK_EXPIRES_AT IS NULL THEN NULL ELSE ? END"
                    + " WHERE NOTIFICATION_SEND_ID = ?", FAR, FAR, r.get("NOTIFICATION_SEND_ID"));
        savedMember = jdbc.queryForMap("SELECT MOBILE_PHONE_NUMBER_ENC, EMAIL_ENC FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", MEMBER);
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET MOBILE_PHONE_NUMBER_ENC = ?, EMAIL_ENC = ? WHERE MEMBER_ID = ?", cipher.encrypt(PHONE), cipher.encrypt(EMAIL), MEMBER);
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, EMAIL_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER");
    }

    @AfterEach
    void restore() {
        clock.set(NOW);
        vendor.clearPrepared();
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND FALLBACK_OF_NOTIFICATION_SEND_ID IS NOT NULL ORDER BY SEND_ATTEMPT_SN DESC", maxSendId);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSendId);
        for (Map<String, Object> r : savedDeferred)
            jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET SCHEDULED_SEND_AT = ?, LOCK_EXPIRES_AT = ? WHERE NOTIFICATION_SEND_ID = ?",
                    r.get("SCHEDULED_SEND_AT"), r.get("LOCK_EXPIRES_AT"), r.get("NOTIFICATION_SEND_ID"));
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET MOBILE_PHONE_NUMBER_ENC = ?, EMAIL_ENC = ? WHERE MEMBER_ID = ?",
                savedMember.get("MOBILE_PHONE_NUMBER_ENC"), savedMember.get("EMAIL_ENC"), MEMBER);
        for (Map<String, Object> r : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, EMAIL_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_LOGIN_AT = ?,"
                            + " LAST_AUTHENTICATION_FAILED_AT = ?, UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = ?",
                    r.get("PASSWORD_HASH"), r.get("MOBILE_PHONE_NUMBER_ENC"), r.get("EMAIL_ENC"), r.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), r.get("LAST_LOGIN_AT"),
                    r.get("LAST_AUTHENTICATION_FAILED_AT"), r.get("UPDATED_BY_TYPE_CD"), r.get("UPDATED_BY"), r.get("UPDATED_AT"), r.get("ADMIN_USER_ID"));
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxAccessId);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCodeId);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSessionId);
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedgerId);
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
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRunId);
        for (Map<String, Object> r : savedStock)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, SAFETY_STOCK_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?,"
                            + " STOCK_QUANTITY_CHANGED_AT = ?, LAST_OUTBOUND_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("SAFETY_STOCK_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"),
                    r.get("SOLD_OUT_AT"), r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("LAST_OUTBOUND_AT"), r.get("STOCK_ID"));
        for (Map<String, Object> j : savedJobs)
            jdbc.update("UPDATE SYS_BATCH_JOB SET USE_YN = ?, STOP_REASON_CN = ?, LOCK_EXPIRES_AT = ?, LOCK_OWNER_INSTANCE_NM = ?, CURRENT_BATCH_RUN_ID = ?, LAST_ALERTED_AT = ?,"
                            + " UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE BATCH_JOB_ID = ?",
                    j.get("USE_YN"), j.get("STOP_REASON_CN"), j.get("LOCK_EXPIRES_AT"), j.get("LOCK_OWNER_INSTANCE_NM"), j.get("CURRENT_BATCH_RUN_ID"), j.get("LAST_ALERTED_AT"),
                    j.get("UPDATED_BY_TYPE_CD"), j.get("UPDATED_BY"), j.get("UPDATED_AT"), j.get("BATCH_JOB_ID"));
    }

    // ---------------------------------------------------------------- 통합

    @Test
    @DisplayName("결제 승인 트랜잭션이 청약 수신 확인·계약 서면 대기 행을 만들고, 발송 배치 → 결과 조회 배치가 도달 시각을 주문 행에 쓴다 (IM-230 A, NT-18 A·NT-19 A)")
    void paidOrderNotices() {
        Paid p = paidOrder();
        List<Map<String, Object>> rows = sends(p.orderId());
        assertThat(rows).extracting(r -> r.get("SEND_KEY_VAL"))
                .containsExactlyInAnyOrder("ORD_ORDER_RECEIPT:" + p.orderId(), "ORD_CONTRACT_DOCUMENT:" + p.orderId());
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.get("NOTIFICATION_SEND_STATUS_CD")).isEqualTo("PENDING");
            assertThat(r.get("NOTIFICATION_CHANNEL_CD")).isEqualTo("ALIMTALK");
            assertThat(r.get("BUSINESS_APPLY_REQUIRED_YN")).isEqualTo("Y");
            assertThat(r.get("SEND_PRIORITY_SN")).isEqualTo(2);
        });

        BatchRunRow run = batch.send();
        assertThat(run.batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(sends(p.orderId())).allSatisfy(r -> {
            assertThat(r.get("NOTIFICATION_SEND_STATUS_CD")).isEqualTo("ACCEPTED");
            assertThat(r.get("RESULT_CONFIRMED_AT")).isNull();   // 알림톡은 도달 결과를 기다린다
            assertThat(r.get("EXTERNAL_VENDOR_ID")).isEqualTo(5L);
            assertThat(r.get("RECIPIENT_HASH")).isNotNull();
        });
        assertThat(vendor.calls()).filteredOn(c -> c.requestKey().equals(Long.toString(sendId(p.orderId(), "ORD_ORDER_RECEIPT"))))
                .singleElement().satisfies(c -> assertThat(c.body()).contains(p.orderNo()).doesNotContain("#{"));

        clock.set(NOW.plusMinutes(4));
        batch.inquire();   // 결과 조회 대기 시간(5분) 전이라 대상 없음
        assertThat(sends(p.orderId())).allSatisfy(r -> assertThat(r.get("NOTIFICATION_SEND_STATUS_CD")).isEqualTo("ACCEPTED"));

        clock.set(NOW.plusMinutes(6));
        batch.inquire();
        Map<String, Object> contract = send(sendId(p.orderId(), "ORD_CONTRACT_DOCUMENT"));
        assertThat(contract.get("NOTIFICATION_SEND_STATUS_CD")).isEqualTo("DELIVERED");
        LocalDateTime at = ts(contract.get("RESULT_CONFIRMED_AT"));
        assertThat(ts(contract.get("RETAIN_UNTIL_AT"))).isEqualTo(at.plusMonths(60));   // 법정 통지 60개월 (NT-32 A)
        assertThat(contract.get("BUSINESS_APPLIED_AT")).isNotNull();
        Map<String, Object> d = jdbc.queryForMap("SELECT * FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", p.orderId());
        assertThat(ts(d.get("CONTRACT_DOCUMENT_ISSUED_AT"))).isEqualTo(at);
        assertThat(d.get("CONTRACT_DOCUMENT_CHANNEL_CD")).isEqualTo("ALIMTALK");
        assertThat(d.get("CONTRACT_DOCUMENT_TEMPLATE_VER")).isEqualTo("v3");   // 테스트 데이터 템플릿 4 = 계약 서면 알림톡 v3
        assertThat(d.get("ORDER_RECEIPT_NOTIFIED_AT")).isNotNull();
    }

    @Test
    @DisplayName("일시 오류는 같은 채널 재시도, 결과 실패는 LMS → 이메일 대체 행, 이메일 접수가 결과라 교부 채널 EMAIL·버전 v1 (NT-6 A, NT-20 A, NT-22 A)")
    void retryAndFallback() {
        Paid p = paidOrder();
        String scope = "ORD_CONTRACT_DOCUMENT:" + p.orderId();
        vendor.prepareSendFailure(PHONE, "ALIMTALK", "TEMPORARY_ERROR");
        sendScope(scope);
        Map<String, Object> first = send(sendId(p.orderId(), "ORD_CONTRACT_DOCUMENT"));
        assertThat(first.get("NOTIFICATION_SEND_STATUS_CD")).isEqualTo("PENDING");
        assertThat(first.get("RETRY_CNT")).isEqualTo(1);
        assertThat(ts(first.get("SCHEDULED_SEND_AT"))).isEqualTo(NOW.plusMinutes(1));
        sendScope(scope);   // 재시도 간격 전이라 잡히지 않음
        assertThat(send(sendId(p.orderId(), "ORD_CONTRACT_DOCUMENT")).get("NOTIFICATION_SEND_STATUS_CD")).isEqualTo("PENDING");

        clock.set(NOW.plusMinutes(1));
        vendor.prepareResultFailure(PHONE, "ALIMTALK", "CHANNEL_UNAVAILABLE");
        vendor.prepareSendFailure(PHONE, "LMS", "RECIPIENT_INVALID");
        sendScope(scope);
        long firstId = sendId(p.orderId(), "ORD_CONTRACT_DOCUMENT");
        sender.inquire(firstId);   // 알림톡 결과 실패 → LMS 행
        sendScope(scope);          // LMS 접수 거절 → 이메일 행 → 이메일 접수
        List<Map<String, Object>> chain = jdbc.queryForList("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ? ORDER BY SEND_ATTEMPT_SN", scope);
        assertThat(chain).extracting(r -> r.get("NOTIFICATION_CHANNEL_CD")).containsExactly("ALIMTALK", "LMS", "EMAIL");
        assertThat(chain).extracting(r -> r.get("NOTIFICATION_SEND_STATUS_CD")).containsExactly("FAILED", "FAILED", "ACCEPTED");
        assertThat(chain).extracting(r -> r.get("FAILURE_REASON_CD")).containsExactly("CHANNEL_UNAVAILABLE", "RECIPIENT_INVALID", null);
        assertThat(chain.get(1).get("FALLBACK_OF_NOTIFICATION_SEND_ID")).isEqualTo(chain.get(0).get("NOTIFICATION_SEND_ID"));
        assertThat(chain.get(2).get("FALLBACK_OF_NOTIFICATION_SEND_ID")).isEqualTo(chain.get(1).get("NOTIFICATION_SEND_ID"));
        assertThat(chain.get(2).get("RESULT_CONFIRMED_AT")).isNotNull();
        assertThat(chain.get(2).get("EXTERNAL_VENDOR_ID")).isEqualTo(6L);
        Map<String, Object> d = jdbc.queryForMap("SELECT * FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", p.orderId());
        assertThat(d.get("CONTRACT_DOCUMENT_CHANNEL_CD")).isEqualTo("EMAIL");
        assertThat(d.get("CONTRACT_DOCUMENT_TEMPLATE_VER")).isEqualTo("v1");
        assertThat(ts(d.get("CONTRACT_DOCUMENT_ISSUED_AT"))).isEqualTo(ts(chain.get(2).get("VENDOR_ACCEPTED_AT")));
        assertThat(vendor.calls()).filteredOn(c -> c.channelCd().equals("EMAIL")).extracting(c -> c.recipient()).contains(EMAIL);
    }

    @Test
    @DisplayName("모든 채널이 실패한 법정 통지는 알림 발송 조회 권한이 있는 관리자마다 최종 실패 알림 대기 행 (NT-20 A, IM-232 A)")
    void finalFailureAlert() {
        Paid p = paidOrder();
        String scope = "ORD_ORDER_RECEIPT:" + p.orderId();
        vendor.prepareSendFailure(PHONE, "ALIMTALK", "RECIPIENT_REJECTED");
        vendor.prepareSendFailure(PHONE, "LMS", "RECIPIENT_REJECTED");
        vendor.prepareSendFailure(EMAIL, "EMAIL", "RECIPIENT_INVALID");
        sendScope(scope);
        List<Map<String, Object>> chain = jdbc.queryForList("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ? ORDER BY SEND_ATTEMPT_SN", scope);
        assertThat(chain).extracting(r -> r.get("NOTIFICATION_SEND_STATUS_CD")).containsExactly("FAILED", "FAILED", "FAILED");
        long last = ((Number) chain.get(2).get("NOTIFICATION_SEND_ID")).longValue();
        List<Long> admins = jdbc.queryForList("SELECT DISTINCT u.ADMIN_USER_ID FROM SYS_ADMIN_USER u"
                + " JOIN SYS_ADMIN_USER_ROLE ur ON ur.ADMIN_USER_ID = u.ADMIN_USER_ID AND ur.REVOKED_AT IS NULL AND ur.VALID_FROM_AT <= ?"
                + " AND (ur.VALID_TO_AT IS NULL OR ur.VALID_TO_AT > ?)"
                + " JOIN SYS_ADMIN_ROLE_PERMISSION rp ON rp.ADMIN_ROLE_ID = ur.ADMIN_ROLE_ID JOIN SYS_ADMIN_PERMISSION pm ON pm.ADMIN_PERMISSION_ID = rp.ADMIN_PERMISSION_ID"
                + " WHERE u.ADMIN_USER_STATUS_CD = 'ACTIVE' AND pm.MENU_CD = 'SYS_NOTIFICATION' AND pm.PERMISSION_ACTION_CD = 'READ'", Long.class, NOW, NOW);
        assertThat(admins).isNotEmpty();
        List<Map<String, Object>> alerts = jdbc.queryForList("SELECT * FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'SYS_NOTIFICATION_FINAL_FAILURE_ALERT'"
                + " AND NOTIFICATION_SEND_ID > ?", maxSendId);
        assertThat(alerts).extracting(r -> ((Number) r.get("ADMIN_USER_ID")).longValue()).containsExactlyInAnyOrderElementsOf(admins);
        assertThat(alerts).allSatisfy(a -> {
            assertThat((String) a.get("SEND_KEY_VAL")).startsWith("SYS_NOTIFICATION_FINAL_FAILURE_ALERT:" + last + ":");
            assertThat(a.get("BUSINESS_REF_TYPE_CD")).isEqualTo("SYS_NOTIFICATION_SEND");
            assertThat(((Number) a.get("BUSINESS_REF_ID")).longValue()).isEqualTo(last);
            assertThat(a.get("NOTIFICATION_CHANNEL_CD")).isEqualTo("EMAIL");
        });
        assertThat(jdbc.queryForObject("SELECT CONTRACT_DOCUMENT_ISSUED_AT FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", LocalDateTime.class, p.orderId())).isNull();
    }

    @Test
    @DisplayName("업체를 부르기 전 오류도 재시도 횟수를 세고, 한도 뒤 다음 채널 → 최종 실패 알림. 업체는 한 번도 부르지 않는다 (STB-71)")
    void errorBeforeVendorCall() {
        Paid p = paidOrder();
        String scope = "ORD_ORDER_RECEIPT:" + p.orderId();
        jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET TEMPLATE_VARIABLE_JSON = '[1]' WHERE SEND_KEY_VAL = ?", scope);   // 읽을 수 없는 변수
        for (int i = 0; i < 16; i++) {
            clock.set(NOW.plusMinutes(i));
            sendScope(scope);
        }
        List<Map<String, Object>> chain = jdbc.queryForList("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ? ORDER BY SEND_ATTEMPT_SN", scope);
        assertThat(chain).extracting(r -> r.get("NOTIFICATION_CHANNEL_CD")).containsExactly("ALIMTALK", "LMS", "EMAIL");
        assertThat(chain).allSatisfy(r -> {
            assertThat(r.get("NOTIFICATION_SEND_STATUS_CD")).isEqualTo("FAILED");
            assertThat(r.get("FAILURE_REASON_CD")).isEqualTo("VENDOR_ERROR");
            assertThat(r.get("RETRY_CNT")).isEqualTo(3);
            assertThat(vendor.calls()).noneMatch(c -> c.requestKey().equals(r.get("NOTIFICATION_SEND_ID").toString()));
        });
        assertThat(finalAlerts(((Number) chain.get(2).get("NOTIFICATION_SEND_ID")).longValue())).isPositive();
    }

    @Test
    @DisplayName("결과를 저장하지 못한 행은 같은 요청 키로만 다시 보내고, 한도 뒤에는 다른 채널 없이 실패와 관리자 알림으로 끝난다 (STB-71)")
    void resultNeverSaved() {
        Paid p = paidOrder();
        String scope = "ORD_ORDER_RECEIPT:" + p.orderId();
        long id = sendId(p.orderId(), "ORD_ORDER_RECEIPT");
        // 접수까지 됐는데 결과 저장이 되돌아간 모양: 발송 중, 접수 값 없음, 잠금 만료
        sender.claim(1, scope).forEach(sender::send);
        jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET NOTIFICATION_SEND_STATUS_CD = 'SENDING', VENDOR_ACCEPTED_AT = NULL, EXTERNAL_VENDOR_ID = NULL, VENDOR_REQUEST_NO = NULL,"
                + " CONTENT_HASH = NULL, RECIPIENT_HASH = NULL, RECIPIENT_HASH_KEY_VER = NULL, LOCK_EXPIRES_AT = ?, LOCK_OWNER_INSTANCE_NM = 'other:1'"
                + " WHERE NOTIFICATION_SEND_ID = ?", NOW.minusMinutes(1), id);
        List<Claim> again = sender.claim(1, scope);
        assertThat(again).singleElement().satisfies(c -> assertThat(c.exhausted()).isFalse());
        assertThat(send(id).get("RETRY_CNT")).isEqualTo(1);
        assertThat(sender.send(again.getFirst())).isTrue();
        assertThat(vendor.calls()).filteredOn(c -> c.requestKey().equals(Long.toString(id))).hasSize(2);   // 같은 요청 키 = 업체에는 같은 접수

        // 다른 주문: 잡기만 하고 결과를 한 번도 남기지 못함 (서버가 계속 멈춤)
        Paid q = paidOrder();
        String stuck = "ORD_ORDER_RECEIPT:" + q.orderId();
        long sid = sendId(q.orderId(), "ORD_ORDER_RECEIPT");
        LocalDateTime t = NOW;
        for (int i = 0; i < 4; i++) {   // 첫 시도 + 재시도 3번
            clock.set(t);
            assertThat(sender.claim(1, stuck)).singleElement().satisfies(c -> assertThat(c.exhausted()).isFalse());
            t = t.plusMinutes(10);
        }
        clock.set(t);
        List<Claim> last = sender.claim(1, stuck);
        assertThat(last).singleElement().satisfies(c -> assertThat(c.exhausted()).isTrue());
        assertThat(sender.send(last.getFirst())).isFalse();
        assertThat(jdbc.queryForList("SELECT NOTIFICATION_SEND_STATUS_CD FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", String.class, stuck)).containsExactly("FAILED");
        assertThat(send(sid).get("RETRY_CNT")).isEqualTo(3);
        assertThat(vendor.calls()).noneMatch(c -> c.requestKey().equals(Long.toString(sid)));
        assertThat(finalAlerts(sid)).isPositive();
        assertThat(sender.claim(1, stuck)).isEmpty();
    }

    @Test
    @DisplayName("응답 없음(일시 오류)은 재시도 3번 뒤 다음 채널로 간다 (NT-22 A, NT-20 A). 결과 유실 1번 뒤 호출 전 오류로 끝나도 마지막 결과를 따라 다음 채널로 (STB-71)")
    void noResponseAndMixedFailures() {
        Paid p = paidOrder();
        String scope = "ORD_ORDER_RECEIPT:" + p.orderId();
        for (int i = 0; i < 4; i++) vendor.prepareNoResponse(PHONE, "ALIMTALK");
        for (int i = 0; i < 4; i++) {
            clock.set(NOW.plusMinutes(i));
            sendScope(scope);
        }
        List<Map<String, Object>> chain = jdbc.queryForList("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ? ORDER BY SEND_ATTEMPT_SN", scope);
        assertThat(chain).extracting(r -> r.get("NOTIFICATION_CHANNEL_CD")).containsExactly("ALIMTALK", "LMS");
        assertThat(chain).extracting(r -> r.get("NOTIFICATION_SEND_STATUS_CD")).containsExactly("FAILED", "ACCEPTED");
        assertThat(chain.getFirst().get("RETRY_CNT")).isEqualTo(3);

        clock.set(NOW);
        Paid q = paidOrder();
        String mixed = "ORD_ORDER_RECEIPT:" + q.orderId();
        assertThat(sender.claim(1, mixed)).hasSize(1);   // 잡은 뒤 결과를 남기지 못함
        jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET TEMPLATE_VARIABLE_JSON = '[1]' WHERE SEND_KEY_VAL = ?", mixed);   // 그 뒤로는 호출 전 오류
        for (int i = 1; i <= 3; i++) {
            clock.set(NOW.plusMinutes(10L * i));
            for (Claim c : sender.claim(1, mixed)) sender.send(c);
        }
        assertThat(jdbc.queryForList("SELECT NOTIFICATION_CHANNEL_CD FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ? ORDER BY SEND_ATTEMPT_SN", String.class, mixed))
                .containsExactly("ALIMTALK", "LMS");
        assertThat(send(sendId(q.orderId(), "ORD_ORDER_RECEIPT")).get("RETRY_CNT")).isEqualTo(3);
    }

    private int finalAlerts(long failedId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ?", Integer.class,
                "SYS_NOTIFICATION_FINAL_FAILURE_ALERT:" + failedId + ":%");
    }

    @Test
    @DisplayName("공급 곤란 통지는 통지 차수마다 새 발송 키, 도달 시각을 주문 상품 상세에 쓰고 행 버전을 올린다 (OC-324 A)")
    void supplyDifficulty() {
        Paid p = paidOrder();
        long itemId = jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, p.orderId());
        long ver = jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", Long.class, itemId);
        TransactionTemplate tx = new TransactionTemplate(tm);
        tx.executeWithoutResult(s -> notices.requestSupplyDifficulty(itemId, p.orderNo(), MEMBER, 1));
        tx.executeWithoutResult(s -> notices.requestSupplyDifficulty(itemId, p.orderNo(), MEMBER, 1));
        assertThat(jdbc.queryForList("SELECT SEND_KEY_VAL FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ? ORDER BY 1", String.class,
                "ORD_SUPPLY_DIFFICULTY:" + itemId + ":%"))
                .containsExactly("ORD_SUPPLY_DIFFICULTY:" + itemId + ":1", "ORD_SUPPLY_DIFFICULTY:" + itemId + ":2");
        NotificationTestSupport.deliver(sender, jdbc, cipher, p.orderId(), "ORD_SUPPLY_DIFFICULTY:" + itemId);
        Map<String, Object> d = jdbc.queryForMap("SELECT SUPPLY_DIFFICULTY_NOTIFIED_AT, ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", itemId);
        assertThat(d.get("SUPPLY_DIFFICULTY_NOTIFIED_AT")).isNotNull();
        assertThat(((Number) d.get("ROW_VER")).longValue()).isGreaterThan(ver);
        assertThat(vendor.calls()).filteredOn(c -> c.body().contains("공급하기 어려워")).isNotEmpty();
    }

    @Test
    @DisplayName("업무 반영이 빠진 행은 업무 반영 다시 처리 배치가 채우고, 잠금이 만료된 인증번호 행은 다시 보내지 않고 업체 오류로 끝낸다")
    void applyRetryAndExpiredVerificationLock() {
        Paid p = paidOrder();
        NotificationTestSupport.issueContract(sender, jdbc, cipher, p.orderId());
        long id = sendId(p.orderId(), "ORD_CONTRACT_DOCUMENT");
        jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET BUSINESS_APPLIED_AT = NULL WHERE NOTIFICATION_SEND_ID = ?", id);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET CONTRACT_DOCUMENT_ISSUED_AT = NULL, CONTRACT_DOCUMENT_CHANNEL_CD = NULL, CONTRACT_DOCUMENT_TEMPLATE_VER = NULL"
                + " WHERE ORDER_ID = ?", p.orderId());
        BatchRunRow run = batch.applyRetry();
        assertThat(run.successCnt).isGreaterThanOrEqualTo(1);
        assertThat(send(id).get("BUSINESS_APPLIED_AT")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT CONTRACT_DOCUMENT_ISSUED_AT FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", LocalDateTime.class, p.orderId()))
                .isEqualTo(ts(send(id).get("RESULT_CONFIRMED_AT")));

        // 인증번호 행이 발송 중으로 남은 채 잠금이 만료됨 (커밋 뒤 업체 호출 전에 서버가 멈춘 경우)
        jdbc.update("INSERT INTO SYS_NOTIFICATION_SEND (SEND_KEY_VAL, SEND_ATTEMPT_SN, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, NOTIFICATION_TEMPLATE_ID,"
                + " NOTIFICATION_SEND_STATUS_CD, STATUS_CHANGED_AT, SCHEDULED_SEND_AT, RECIPIENT_TYPE_CD, ADMIN_USER_ID, SEND_PRIORITY_SN, LOCK_EXPIRES_AT,"
                + " LOCK_OWNER_INSTANCE_NM, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('SYS_VERIFICATION_CODE:999999', 1, 'SYS_VERIFICATION_CODE', 'SMS', 11,"
                + " 'SENDING', ?, ?, 'ADMIN', 7, 1, ?, 'other:1', 'ADMIN', '7')", NOW.minusMinutes(5), NOW.minusMinutes(5), NOW.minusMinutes(3));
        batch.send();
        Map<String, Object> v = jdbc.queryForMap("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = 'SYS_VERIFICATION_CODE:999999'");
        assertThat(v.get("NOTIFICATION_SEND_STATUS_CD")).isEqualTo("FAILED");
        assertThat(v.get("FAILURE_REASON_CD")).isEqualTo("VENDOR_ERROR");
        assertThat(vendor.calls()).noneMatch(c -> c.requestKey().equals(v.get("NOTIFICATION_SEND_ID").toString()));
    }

    @Test
    @DisplayName("보관 기한 정리 DB 이벤트 프로시저는 발송 키의 모든 행이 기한을 넘었을 때만 대체 행부터 지운다 (NT-23 A, IM-225 A)")
    void purge() {
        Paid p = paidOrder();
        String scope = "ORD_CONTRACT_DOCUMENT:" + p.orderId();
        vendor.prepareSendFailure(PHONE, "ALIMTALK", "RECIPIENT_REJECTED");
        sendScope(scope);   // 알림톡 실패 → LMS 접수 (결과 대기)
        jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET RETAIN_UNTIL_AT = '2000-01-01' WHERE SEND_KEY_VAL = ? AND RETAIN_UNTIL_AT IS NOT NULL", scope);
        jdbc.update("CALL SYS_NOTIFICATION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", Integer.class, scope)).isEqualTo(2);   // LMS 결과 전이라 남김
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRunId);   // 기준 일자마다 한 번만 도는 작업 (BT-14 A)
        jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET NOTIFICATION_SEND_STATUS_CD = 'DELIVERED', RESULT_CONFIRMED_AT = '1999-12-01', RETAIN_UNTIL_AT = '2000-01-01'"
                + " WHERE SEND_KEY_VAL = ? AND SEND_ATTEMPT_SN = 2", scope);
        jdbc.update("CALL SYS_NOTIFICATION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", Integer.class, scope)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID <= ?", Integer.class, maxSendId))
                .isGreaterThan(0);   // 테스트 데이터 행은 기한 전이라 그대로
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성 ①: 두 발송 실행이 같은 대기 행을 동시에 잡아도 SKIP LOCKED로 한쪽만 잡고 업체 호출은 1번")
    void concurrentClaim() throws Exception {
        Paid p = paidOrder();
        String scope = "ORD_CONTRACT_DOCUMENT:" + p.orderId();
        long id = sendId(p.orderId(), "ORD_CONTRACT_DOCUMENT");
        CyclicBarrier gate = new CyclicBarrier(2);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            List<Future<List<Claim>>> fs = new ArrayList<>();
            for (int i = 0; i < 2; i++)
                fs.add(ex.submit(() -> {
                    gate.await(10, TimeUnit.SECONDS);
                    List<Claim> cs = sender.claim(10, scope);
                    for (Claim c : cs) sender.send(c);
                    return cs;
                }));
            List<Claim> all = new ArrayList<>();
            for (Future<List<Claim>> f : fs) all.addAll(f.get(60, TimeUnit.SECONDS));
            assertThat(all).extracting(Claim::id).containsExactly(id);
        } finally {
            ex.shutdownNow();
        }
        assertThat(vendor.calls()).filteredOn(c -> c.requestKey().equals(Long.toString(id))).hasSize(1);
        assertThat(send(id).get("NOTIFICATION_SEND_STATUS_CD")).isEqualTo("ACCEPTED");
    }

    @Test
    @DisplayName("동시성 ②: 같은 행의 업무 반영 다시 처리가 동시에 두 번 와도 발송 행 잠금으로 한 번만 반영한다")
    void concurrentApplyRetry() throws Exception {
        Paid p = paidOrder();
        NotificationTestSupport.issueContract(sender, jdbc, cipher, p.orderId());
        long id = sendId(p.orderId(), "ORD_CONTRACT_DOCUMENT");
        jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET BUSINESS_APPLIED_AT = NULL WHERE NOTIFICATION_SEND_ID = ?", id);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET CONTRACT_DOCUMENT_ISSUED_AT = NULL, CONTRACT_DOCUMENT_CHANNEL_CD = NULL, CONTRACT_DOCUMENT_TEMPLATE_VER = NULL"
                + " WHERE ORDER_ID = ?", p.orderId());
        CyclicBarrier gate = new CyclicBarrier(2);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        List<Boolean> done = new ArrayList<>();
        try {
            List<Future<Boolean>> fs = new ArrayList<>();
            for (int i = 0; i < 2; i++)
                fs.add(ex.submit(() -> {
                    gate.await(10, TimeUnit.SECONDS);
                    return sender.applyRetry(id);
                }));
            for (Future<Boolean> f : fs) done.add(f.get(60, TimeUnit.SECONDS));
        } finally {
            ex.shutdownNow();
        }
        assertThat(done).containsExactlyInAnyOrder(true, false);
        assertThat(jdbc.queryForObject("SELECT CONTRACT_DOCUMENT_ISSUED_AT FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", LocalDateTime.class, p.orderId()))
                .isEqualTo(ts(send(id).get("RESULT_CONFIRMED_AT")));
    }

    // ---------------------------------------------------------------- 계약 서면 자동 재발송 (구현 IM-600 A~IM-602 A)

    private void failAllChannels(String scope) {
        vendor.prepareSendFailure(PHONE, "ALIMTALK", "RECIPIENT_REJECTED");
        vendor.prepareSendFailure(PHONE, "LMS", "RECIPIENT_REJECTED");
        vendor.prepareSendFailure(EMAIL, "EMAIL", "RECIPIENT_INVALID");
        sendScope(scope);
    }

    private List<String> contractKeys(long orderId) {
        return jdbc.queryForList("SELECT SEND_KEY_VAL FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ? AND SEND_ATTEMPT_SN = 1 ORDER BY NOTIFICATION_SEND_ID",
                String.class, "ORD_CONTRACT_DOCUMENT:" + orderId + "%");
    }

    private int failureAlerts() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'SYS_NOTIFICATION_FINAL_FAILURE_ALERT' AND NOTIFICATION_SEND_ID > ?",
                Integer.class, maxSendId);
    }

    @Test
    @DisplayName("계약 서면 자동 재발송: 마지막 실패 뒤 1시간·6시간·24시간, 3번까지. 최종 실패 알림은 한도를 다 쓴 때만, 그 뒤 관리자 재발송은 따로 3번 (IM-600 A~IM-602 A)")
    void contractAutoResend() {
        Paid p = paidOrder();
        String first = "ORD_CONTRACT_DOCUMENT:" + p.orderId();
        contractResend.resend();   // 아직 보내는 중
        assertThat(contractKeys(p.orderId())).containsExactly(first);
        failAllChannels(first);
        assertThat(failureAlerts()).isZero();   // 자동 재발송이 남아 있음

        LocalDateTime at = NOW;
        long[] hours = {1, 6, 24};
        for (int i = 0; i < 3; i++) {
            clock.set(at.plusHours(hours[i]).minusSeconds(1));
            contractResend.resend();
            assertThat(contractKeys(p.orderId())).hasSize(i + 1);
            at = at.plusHours(hours[i]);
            clock.set(at);
            BatchRunRow run = contractResend.resend();
            assertThat(run.successCnt).isEqualTo(1);
            assertThat(contractKeys(p.orderId())).hasSize(i + 2).last().isEqualTo(first + ":" + (i + 1));
            contractResend.resend();   // 보내는 중이면 또 만들지 않음
            assertThat(contractKeys(p.orderId())).hasSize(i + 2);
            failAllChannels(first + ":" + (i + 1));
            if (i < 2) assertThat(failureAlerts()).isZero();
        }
        int alerted = failureAlerts();
        assertThat(alerted).isPositive();
        clock.set(at.plusDays(10));
        contractResend.resend();
        assertThat(contractKeys(p.orderId())).hasSize(4);   // 한도 3번

        // 관리자 재발송은 따로 센다. 실패하면 그때마다 알림
        Actor admin = Actor.admin(7);
        ActorContext.runAs(admin, () -> noticeAdmin.resendContract(p.orderNo()));
        assertThat(contractKeys(p.orderId())).last().isEqualTo(first + ":4");
        failAllChannels(first + ":4");
        assertThat(failureAlerts()).isEqualTo(alerted * 2);
        // 다시 보낸 것이 도달하면 교부로 끝나고 대상에서 빠진다
        ActorContext.runAs(admin, () -> noticeAdmin.resendContract(p.orderNo()));
        vendor.clearPrepared();
        NotificationTestSupport.deliver(sender, jdbc, cipher, p.orderId(), first + ":5");
        assertThat(jdbc.queryForObject("SELECT CONTRACT_DOCUMENT_ISSUED_AT FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", LocalDateTime.class, p.orderId())).isNotNull();
        clock.set(at.plusDays(20));
        contractResend.resend();
        assertThat(contractKeys(p.orderId())).hasSize(6);
    }

    private <A, B> List<Object> race(Callable<A> a, Callable<B> b) throws Exception {
        CyclicBarrier gate = new CyclicBarrier(2);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            Future<Object> fa = ex.submit(() -> { gate.await(10, TimeUnit.SECONDS); return a.call(); });
            Future<Object> fb = ex.submit(() -> { gate.await(10, TimeUnit.SECONDS); return b.call(); });
            return Arrays.asList(fa.get(60, TimeUnit.SECONDS), fb.get(60, TimeUnit.SECONDS));
        } finally {
            ex.shutdownNow();
        }
    }

    @Test
    @DisplayName("동시성 ③: 자동 재발송과 관리자 재발송이 동시에 와도 차수가 겹치지 않고 둘 다 실패하지 않는다 (IM-610 A ①)")
    void concurrentAutoAndAdminResend() throws Exception {
        Paid p = paidOrder();
        String first = "ORD_CONTRACT_DOCUMENT:" + p.orderId();
        failAllChannels(first);
        clock.set(NOW.plusHours(1));
        List<Object> r = race(() -> contractResend.resend(), () -> ActorContext.callAs(Actor.admin(7), () -> noticeAdmin.resendContract(p.orderNo())));
        BatchRunRow run = (BatchRunRow) r.get(0);
        assertThat(run.batchRunStatusCd).isEqualTo("SUCCEEDED");
        List<String> keys = contractKeys(p.orderId());
        assertThat(keys).doesNotHaveDuplicates().startsWith(first, first + ":1").hasSize(run.successCnt == 1 ? 3 : 2);   // 관리자가 먼저면 배치는 건너뜀
    }

    @Test
    @DisplayName("동시성: 화면에서 같은 수를 보고 누른 계약 서면 다시 보내기 두 건이 함께 오면 하나만 나간다 (STB-94)")
    void concurrentSameResend() throws Exception {
        Paid p = paidOrder();
        java.util.concurrent.Callable<Object> request = () -> ActorContext.callAs(Actor.admin(7), () -> {
            try {
                return noticeAdmin.resendContract(p.orderNo(), 0);
            } catch (BusinessException e) {
                return e.code();
            }
        });
        List<Object> r = race(request, request);
        assertThat(r).filteredOn(ErrorCode.ROW_VERSION_CONFLICT::equals).hasSize(1);
        assertThat(contractKeys(p.orderId())).hasSize(2);
    }

    @Test
    @DisplayName("동시성 ④: 자동 재발송과 교부 성공 반영이 동시에 와도 새 발송이 생기지 않고 교부 일시가 남는다 (IM-610 A ②)")
    void concurrentAutoResendAndDelivery() throws Exception {
        Paid p = paidOrder();
        String first = "ORD_CONTRACT_DOCUMENT:" + p.orderId();
        failAllChannels(first);
        ActorContext.runAs(Actor.admin(7), () -> noticeAdmin.resendContract(p.orderNo()));
        vendor.clearPrepared();
        sendScope(first + ":1");
        long id = jdbc.queryForObject("SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", Long.class, first + ":1");
        clock.set(NOW.plusHours(2));
        List<Object> r = race(() -> contractResend.resend(), () -> { sender.inquire(id); return true; });
        assertThat(((BatchRunRow) r.get(0)).batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(contractKeys(p.orderId())).containsExactly(first, first + ":1");
        assertThat(jdbc.queryForObject("SELECT CONTRACT_DOCUMENT_ISSUED_AT FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", LocalDateTime.class, p.orderId())).isNotNull();
    }

    // ---------------------------------------------------------------- HTTP

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    @Test
    @DisplayName("HTTP: 로그인 인증번호는 알림 모듈 발송 행(발송 중 → 접수)으로 남고, 주문 알림 조회·계약 서면 다시 보내기(최대 3번 뒤 409) (IM-233 A, IM-234 A)")
    void http() throws Exception {
        Paid p = paidOrder();
        String adminPhone = "01090000007";
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = 7",
                passwords.encode(PW), cipher.encrypt(adminPhone));
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"md.kim\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        long codeId = jdbc.queryForObject("SELECT MAX(VERIFICATION_CODE_ID) FROM SYS_VERIFICATION_CODE", Long.class);
        Map<String, Object> v = jdbc.queryForMap("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", "SYS_VERIFICATION_CODE:" + codeId);
        assertThat(v.get("NOTIFICATION_SEND_STATUS_CD")).isEqualTo("ACCEPTED");
        assertThat(v.get("NOTIFICATION_CHANNEL_CD")).isEqualTo("SMS");
        assertThat(v.get("TEMPLATE_VARIABLE_JSON").toString()).doesNotContain(vendor.lastCode(adminPhone));   // 번호 원문은 남기지 않음 (SY-47 A)
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"" + vendor.lastCode(adminPhone) + "\"}")).andExpect(status().isNoContent());

        String body = mvc.perform(l.with(get("/api/admin/orders/" + p.orderNo() + "/notifications")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> keys = JsonPath.read(body, "$[*].sendKey");
        assertThat(keys).containsExactlyInAnyOrder("ORD_ORDER_RECEIPT:" + p.orderId(), "ORD_CONTRACT_DOCUMENT:" + p.orderId());
        assertThat(body).doesNotContain(PHONE);

        for (int i = 1; i <= 3; i++) {
            String res = mvc.perform(l.with(post("/api/admin/orders/" + p.orderNo() + "/contract-document/resend?seenCnt=" + (i - 1))))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            assertThat((String) JsonPath.read(res, "$.sendKey")).isEqualTo("ORD_CONTRACT_DOCUMENT:" + p.orderId() + ":" + i);
            // 같은 요청이 다시 오면 고객에게 또 보내지 않는다 (STB-94)
            String again = mvc.perform(l.with(post("/api/admin/orders/" + p.orderNo() + "/contract-document/resend?seenCnt=" + (i - 1))))
                    .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
            assertThat((String) JsonPath.read(again, "$.code")).isEqualTo(ErrorCode.ROW_VERSION_CONFLICT.name());
            assertThat(contractKeys(p.orderId())).hasSize(1 + i);
        }
        String over = mvc.perform(l.with(post("/api/admin/orders/" + p.orderNo() + "/contract-document/resend?seenCnt=3")))
                .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(over, "$.code")).isEqualTo(ErrorCode.CONTRACT_DOC_RESEND_LIMIT.name());
        mvc.perform(l.with(get("/api/admin/orders/NO-SUCH/notifications"))).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- 도우미

    record Paid(long orderId, String orderNo) {}

    /** 회원 1이 코트 블랙 M 1벌을 사서 결제를 마친다 (결제 승인 트랜잭션이 알림 대기 행 2개를 만든다) */
    private Paid paidOrder() {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, 1));
        long amount;
        try {
            orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, 1L, ad, "TERMS-2026-11"));
            throw new IllegalStateException("금액 1원 주문이 통과됨");
        } catch (BusinessException e) {
            amount = ((Number) e.properties().get("paymentAmt")).longValue();
        }
        String orderNo = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1",
                new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + key(), amount));
        return new Paid(jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo), orderNo);
    }

    /** 그 발송 키 범위의 보낼 행을 잡아 보낸다 (배치와 같은 발송기, 범위만 좁힘) */
    private void sendScope(String scope) {
        for (int round = 0; round < 5; round++) {
            List<Claim> cs = sender.claim(10, scope);
            if (cs.isEmpty()) return;
            for (Claim c : cs) sender.send(c);
        }
    }

    private List<Map<String, Object>> sends(long orderId) {
        return jdbc.queryForList("SELECT * FROM SYS_NOTIFICATION_SEND WHERE BUSINESS_REF_TYPE_CD = 'ORD_ORDER' AND BUSINESS_REF_ID = ? ORDER BY NOTIFICATION_SEND_ID", orderId);
    }

    private long sendId(long orderId, String type) {
        return jdbc.queryForObject("SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ? AND SEND_ATTEMPT_SN = 1",
                Long.class, type + ":" + orderId);
    }

    private Map<String, Object> send(long id) {
        return jdbc.queryForMap("SELECT * FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID = ?", id);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static LocalDateTime ts(Object v) {
        return v instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (LocalDateTime) v;
    }
}
