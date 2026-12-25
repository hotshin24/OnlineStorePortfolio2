package com.shop.scenario;

import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.FieldCipher;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 관리자 화면이 읽는 응답 칸 가운데 DB에 값이 없어 확인하지 못한 것 (STB-20, 6번의 "값 없음" 67개, 4번).
 * 칸에 값을 넣고 실제 API를 불러 같은 이름의 칸으로 같은 값이 오는지 본다. 값은 시험마다 되돌린다.
 * 67개 중 3개(INVALIDATION_REASON_CD, RETIRED_KEY_TYPE_CD, RETIRED_KEY_VAL)는 서버 안에서만 읽는 칸이라 응답에 오지 않는다.
 * 경우 하나 = 넣을 자료, 부를 주소, 와야 하는 칸과 값. 실제 처리로 만들 수 있으면 처리 API로 만든다(불량 전환).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ResponseKeyClock.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
class ResponseKeyTest {

    static final String PW = "Shop!Pass2026", PHONE = "01090000001";
    static final List<String> REPORT = new ArrayList<>(List.of("키\t주소\t넣은 값\t온 값\t판정"));
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    Cookie session, csrf;

    @BeforeAll
    void login() throws Exception {
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = 1", passwords.encode(PW), cipher.encrypt(PHONE));
        // 시험 자료의 암호문은 표시용 글자라 회원 상세가 풀지 못한다. 읽는 회원만 진짜 암호문으로
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET EMAIL_ENC = ?, MOBILE_PHONE_NUMBER_ENC = ? WHERE MEMBER_ID = 1", cipher.encrypt("key@example.com"), cipher.encrypt("01000000000"));
        MockHttpServletResponse r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"loginId\": \"admin.root\", \"password\": \"" + PW + "\"}")).andReturn().getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        session = r.getCookie("SHOP_ADMIN_SESSION");
        csrf = r.getCookie("SHOP_ADMIN_CSRF");
        assertThat(mvc.perform(with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON).content("{\"code\": \"" + sms.lastCode(PHONE) + "\"}")).andReturn().getResponse().getStatus()).isEqualTo(204);
    }

    @AfterAll
    void report() throws Exception {
        Path p = Path.of("build/test-results/test/response_keys.tsv");
        Files.createDirectories(p.getParent());
        Files.write(p, REPORT, StandardCharsets.UTF_8);
    }

    MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
        return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue()).header("X-Access-Reason", "ORDER_DELIVERY");
    }

    /** @param sql 넣을 자료(; 로 여러 개). POST로 시작하면 처리 API와 본문 @param path {SQL}은 그 조회의 값으로 바뀐다 */
    record Case(String name, String sql, String path, Map<String, String> keys) {
        @Override public String toString() { return name; }
    }

    static Case c(String name, String sql, String path, String... kv) {
        Map<String, String> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return new Case(name, sql, path, m);
    }

    static Stream<Case> cases() {
        String style = "/api/admin/styles/1", at = "2027-03-01 10:00:00", at2 = "2027-03-01T10:00";
        return Stream.of(
                c("SKU 칸 7개", "UPDATE PRD_SKU SET ADVERTISING_FEED_ITEM_NO = 'FEED-KEY-1', BARCODE_NO = '8801234567893', BARCODE_ASSIGNED_AT = '2026-12-01 10:00:00', SALE_END_AT = '" + at + "', SHIPMENT_EXPECTED_START_DT = '2027-01-11',"
                                + " SHIPMENT_EXPECTED_END_DT = '2027-01-15', SIZE_MEASUREMENT_OVERRIDE_JSON = '{\"chest\": 58}', SIZE_NOTICE_CN = '응답 확인 사이즈 안내' WHERE SKU_ID = 1", style,
                        "ADVERTISING_FEED_ITEM_NO", "FEED-KEY-1", "BARCODE_NO", "8801234567893", "SALE_END_AT", at2, "SHIPMENT_EXPECTED_START_DT", "2027-01-11", "SHIPMENT_EXPECTED_END_DT", "2027-01-15",
                        "SIZE_MEASUREMENT_OVERRIDE_JSON", "58", "SIZE_NOTICE_CN", "응답 확인 사이즈 안내"),
                c("상세 콘텐츠 칸 2개", "UPDATE PRD_STYLE_CONTENT SET CERTIFICATION_VALID_TO_DT = '2028-05-31', THICKNESS_CD = 'THICK' WHERE STYLE_ID = 1", style, "CERTIFICATION_VALID_TO_DT", "2028-05-31", "THICKNESS_CD", "THICK"),
                c("컬러 칸 5개", "UPDATE PRD_STYLE_COLOR SET COLOR_SWATCH_HEX_VAL = '#1A2B3C', DISPLAY_END_AT = '" + at + "', FITTING_MODEL_WEIGHT_KG_VAL = 53, PREORDER_START_AT = '2027-02-01 09:00:00', PREORDER_END_AT = '2027-02-10 09:00:00' WHERE STYLE_COLOR_ID = 1", style,
                        "COLOR_SWATCH_HEX_VAL", "#1A2B3C", "DISPLAY_END_AT", at2, "FITTING_MODEL_WEIGHT_KG_VAL", "53", "PREORDER_START_AT", "2027-02-01T09:00", "PREORDER_END_AT", "2027-02-10T09:00"),
                c("판매 조건 칸 4개", "UPDATE PRD_STYLE_SALE_DETAIL SET CONSUMER_WITHDRAWAL_RESTRICTION_NOTICE_CN = '응답 확인 철회 안내', DAILY_LIMIT_QTY = 7, PURCHASE_TARGET_CD = 'GRADE_OR_ABOVE', MIN_PURCHASE_GRADE_CD = 'GOLD', PER_MEMBER_TOTAL_LIMIT_QTY = 9 WHERE STYLE_ID = 1", style,
                        "CONSUMER_WITHDRAWAL_RESTRICTION_NOTICE_CN", "응답 확인 철회 안내", "DAILY_LIMIT_QTY", "7", "MIN_PURCHASE_GRADE_CD", "GOLD", "PER_MEMBER_TOTAL_LIMIT_QTY", "9"),
                c("스타일의 현재 가격 종료", "UPDATE PRD_STYLE SET CURRENT_PRICE_APPLY_END_AT = '" + at + "' WHERE STYLE_ID = 1", style, "CURRENT_PRICE_APPLY_END_AT", at2),
                c("재출시 연결", "UPDATE PRD_STYLE SET ORIGINAL_STYLE_ID = 1 WHERE STYLE_ID = 2", "/api/admin/styles/2", "ORIGINAL_YN", "Y"),
                c("사진의 초점·채널·사용 허용", "UPDATE PRD_STYLE_MEDIA SET FOCAL_X_RATIO_VAL = 0.25, FOCAL_Y_RATIO_VAL = 0.75, MALL_DISPLAY_CHANNEL_CD = 'APP', USAGE_RIGHTS_NOTE_CN = '응답 확인 사용 조건', USAGE_VALID_FROM_AT = '2026-01-01 00:00:00', USAGE_VALID_TO_AT = '" + at + "' WHERE STYLE_MEDIA_ID = 2", style,
                        "FOCAL_X_RATIO_VAL", "0.25", "FOCAL_Y_RATIO_VAL", "0.75", "MALL_DISPLAY_CHANNEL_CD", "APP", "USAGE_RIGHTS_NOTE_CN", "응답 확인 사용 조건", "USAGE_VALID_FROM_AT", "2026-01-01T00:00", "USAGE_VALID_TO_AT", at2),
                c("사진 사용 중지", "UPDATE PRD_STYLE_MEDIA SET USAGE_STOPPED_AT = '2026-12-05 09:30:00', USAGE_STOP_REASON_CD = 'FILE_DEFECT' WHERE STYLE_MEDIA_ID = 2", style, "USAGE_STOPPED_AT", "2026-12-05T09:30"),
                c("사진 검수 반려", "UPDATE PRD_STYLE_MEDIA SET FILE_REVIEW_STATUS_CD = 'FAILED', FILE_REVIEW_FAILURE_REASON_CN = '응답 확인 반려 사유' WHERE STYLE_MEDIA_ID = 2", style, "FILE_REVIEW_FAILURE_REASON_CN", "응답 확인 반려 사유"),
                c("세트 구성의 표시 순서", "UPDATE PRD_SET_COMPONENT SET COMPONENT_DISPLAY_SORT_SN = 41 WHERE SET_SKU_ID = 6 AND COMPONENT_SKU_ID = 7", "/api/admin/skus/6/set-components", "COMPONENT_DISPLAY_SORT_SN", "41"),
                c("세트 풀기 작업 순서", "UPDATE PRD_SET_COMPONENT SET BREAKDOWN_WORK_SORT_SN = 42 WHERE SET_SKU_ID = 6 AND COMPONENT_SKU_ID = 7", "/api/admin/stocks/set-skus/6?warehouseId=1", "BREAKDOWN_WORK_SORT_SN", "42"),
                c("가격 종료 변경 번호", "", "/api/admin/price-change-requests/{SELECT PRICE_CHANGE_REQUEST_NO FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_ID = 7}", "PRICE_APPLY_END_CHANGE_ID", "3"),
                c("출고 요청의 지연 안내와 약정일", "UPDATE DLV_SHIPMENT_REQUEST SET LAST_DELAY_NOTIFIED_AT = '2026-12-05 09:30:00', INITIAL_PROMISED_SUPPLY_DT = '2027-01-20', CURRENT_PROMISED_SUPPLY_DT = '2027-01-22', PROMISED_SUPPLY_BASIS_CD = 'OTHER' WHERE SHIPMENT_REQUEST_ID = 1", "/api/admin/shipments/1",
                        "LAST_DELAY_NOTIFIED_AT", "2026-12-05T09:30", "CURRENT_PROMISED_SUPPLY_DT", "2027-01-22"),
                c("비주문 출고", "UPDATE DLV_SHIPMENT_REQUEST SET NON_ORDER_REASON_CN = '응답 확인 비주문 사유' WHERE SHIPMENT_REQUEST_ID = 3", "/api/admin/shipments/3", "NON_ORDER_REASON_CN", "응답 확인 비주문 사유", "NON_ORDER_TYPE_CD", "SPONSORSHIP"),
                c("출고 예외 표시", "UPDATE DLV_SHIPMENT SET SHIPMENT_MANUAL_CHECK_REASON_CD = 'STOCK_MISMATCH', MANUAL_CHECK_FLAGGED_AT = '2026-12-05 09:30:00' WHERE SHIPMENT_ID = 1", "/api/admin/shipments/1", "SHIPMENT_MANUAL_CHECK_REASON_CD", "STOCK_MISMATCH", "MANUAL_CHECK_FLAGGED_AT", "2026-12-05T09:30"),
                c("출고 요청의 사은품", "UPDATE DLV_SHIPMENT_REQUEST_ITEM SET SKU_ID = NULL, FREEBIE_ITEM_ID = 901 WHERE SHIPMENT_REQUEST_ID = 3 LIMIT 1", "/api/admin/shipments/3", "FREEBIE_ITEM_ID", "901"),
                c("도착 대기 반품", "UPDATE CLM_CLAIM SET CLAIM_STATUS_CD = 'APPROVED', COMPLETED_AT = NULL, REQUESTED_AT = REQUESTED_AT WHERE CLAIM_ID = 1; UPDATE CLM_CLAIM_ITEM SET REQUESTED_QTY = 2, ITEM_RESULT_CD = 'PENDING', INSPECTED_AT = NULL, INSPECTED_BY_ADMIN_USER_ID = NULL, INSPECTED_NORMAL_QTY = 0,"
                        + " INSPECTED_SELLER_DEFECT_QTY = 0, INSPECTED_CUSTOMER_REJECT_QTY = 0, INSPECTED_NOT_ARRIVED_QTY = 0 WHERE CLAIM_ITEM_ID = 1", "/api/admin/shipments/1", "RETURN_REQUESTED_AT", "2026-"),
                c("입고 지연 사유", "UPDATE INV_INBOUND_PLAN SET DELAY_REASON_CD = 'OTHER' WHERE INBOUND_PLAN_ID = 5", "/api/admin/stock-transfers/5", "DELAY_REASON_CD", "OTHER"),
                c("불량 전환 원장", "POST /api/admin/stocks/1/defect-transfers {\"qty\": 1, \"defectReasonCd\": \"STAIN\", \"reasonNoteCn\": \"응답 확인\"}", "/api/admin/stocks/1", "DEFECT_REASON_CD", "STAIN"),
                c("안전 재고 수동 지정과 등급", "UPDATE INV_STOCK SET SAFETY_STOCK_MANUAL_YN = 'Y', SAFETY_STOCK_MANUAL_END_DT = '2027-02-28', STOCK_GRADE_CANDIDATE_CD = NULL, STOCK_GRADE_CANDIDATE_MONTH_CNT = NULL, STOCK_GRADE_CD = 'B', STOCK_GRADE_EVALUATION_YM = '202611' WHERE STOCK_ID = 1", "/api/admin/stocks/1",
                        "SAFETY_STOCK_MANUAL_END_DT", "2027-02-28", "STOCK_GRADE_CD", "B", "STOCK_GRADE_EVALUATION_YM", "202611"),
                c("개인정보 접속 사유", "UPDATE SYS_PII_ACCESS_LOG SET ACCESS_REASON_CN = '응답 확인 열람 사유' ORDER BY PII_ACCESS_LOG_ID LIMIT 1", "/api/admin/pii-access-logs/{SELECT MIN(PII_ACCESS_LOG_ID) FROM SYS_PII_ACCESS_LOG}", "ACCESS_REASON_CN", "응답 확인 열람 사유"),
                c("관리자 작업 사유", "INSERT INTO SYS_ADMIN_ACTION_LOG (LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, REQUEST_IP, ACTION_REASON_CN, RESULT_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('2026-12-09 10:00:00', 1, 'UPDATE', 'PRD_STYLE', '127.0.0.1', '응답 확인 작업 사유', 'SUCCESS', 'ADMIN', '1')",
                        "/api/admin/admin-action-logs/{SELECT MAX(ADMIN_ACTION_LOG_ID) FROM SYS_ADMIN_ACTION_LOG}", "ACTION_REASON_CN", "응답 확인 작업 사유"),
                c("등급별 회원 수 (GRADE_ACTIVE_MEMBER_CNT_JSON을 풀어 gradeMemberCount로 줌)", "", "/api/admin/stats/members?from=2026-12-01&to=2026-12-09", "GRADE_MEMBER_COUNT", ""),
                c("대체 발송", "", "/api/admin/notification-sends/4", "FALLBACK_OF_NOTIFICATION_SEND_ID", "3"),
                c("보내지 않은 알림의 까닭", "", "/api/admin/notification-sends/7", "SUPPRESS_REASON_CD", ""),
                c("취소의 환불 계좌·지연 일수·예외 처리자", "UPDATE PAY_PAYMENT_REFUND_DETAIL SET MASKED_REFUND_ACCOUNT_NO = '110-***-456789', REFUND_DELAY_DAY_CNT = 6, MANUAL_CHECK_REQUIRED_YN = 'Y', REFUND_MANUAL_CHECK_REASON_CD = 'OTHER', MANUAL_CHECK_RESOLVED_AT = '2026-12-05 09:30:00', MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID = 1 WHERE PAYMENT_REFUND_ID = 1;"
                        + " UPDATE PAY_PAYMENT_REFUND SET NEXT_RETRY_AT = '" + at + "' WHERE PAYMENT_REFUND_ID = 1", "/api/admin/payments/20261110-K7Q2MA002",
                        "MASKED_REFUND_ACCOUNT_NO", "110-***-456789", "REFUND_DELAY_DAY_CNT", "6", "MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID", "1", "NEXT_RETRY_AT", at2),
                c("결제의 이체 계좌와 휴대폰", "UPDATE PAY_PAYMENT_METHOD_DETAIL SET MASKED_TRANSFER_ACCOUNT_NO = '220-***-456789', MASKED_MOBILE_PHONE_NO = '010-****-4321' WHERE PAYMENT_ID = 2",
                        "/api/admin/payments/20261110-K7Q2MA002", "MASKED_TRANSFER_ACCOUNT_NO", "220-***-456789", "MASKED_MOBILE_PHONE_NO", "010-****-4321"),
                c("결제의 다음 조회와 만료", "UPDATE PAY_PAYMENT SET NEXT_INQUIRY_AT = '" + at + "', EXPIRED_AT = '2026-12-05 09:30:00' WHERE PAYMENT_ID = 5", "/api/admin/payments/20261120-B5N7WE001", "NEXT_INQUIRY_AT", at2, "EXPIRED_AT", "2026-12-05T09:30"),
                c("환불 요청의 근거 클레임", "UPDATE PAY_REFUND_REQUEST SET SOURCE_CLAIM_ID = 1, PAYMENT_REFUND_REASON_CD = NULL WHERE REFUND_REQUEST_ID = 1", "/api/admin/refund-requests/1", "SOURCE_CLAIM_ID", "1"),
                c("웹훅의 마지막 실패", "UPDATE PAY_PG_WEBHOOK_INBOX SET WEBHOOK_PROCESSING_STATUS_CD = 'NEEDS_REVIEW', WEBHOOK_PROCESSING_REASON_CD = 'TARGET_MISMATCH', REVIEW_REQUIRED_AT = '2026-12-05 09:00:00', LAST_FAILURE_STAGE_CD = 'INQUIRY', LAST_FAILURE_CODE_VAL = 'KEYTEST_TIMEOUT', NEXT_RETRY_AT = NULL, REVIEW_RESOLVED_AT = NULL, REVIEW_RESOLVED_BY_ADMIN_USER_ID = NULL WHERE PG_WEBHOOK_INBOX_ID = 4",
                        "/api/admin/pg-webhooks/reviews", "LAST_FAILURE_STAGE_CD", "INQUIRY", "LAST_FAILURE_CODE_VAL", "KEYTEST_TIMEOUT"),
                c("처리를 마친 웹훅 검토", "UPDATE PAY_PG_WEBHOOK_INBOX SET REVIEW_REQUIRED_AT = '2026-12-05 09:00:00', REVIEW_RESOLVED_AT = '2026-12-05 09:30:00', REVIEW_RESOLVED_BY_ADMIN_USER_ID = 1 WHERE PG_WEBHOOK_INBOX_ID = 1", "/api/admin/pg-webhooks/reviews?includeResolved=true",
                        "REVIEW_RESOLVED_AT", "2026-12-05T09:30", "REVIEW_RESOLVER_ADMIN_NM", ""),
                c("휴면 전환과 해제", "UPDATE MBR_MEMBER SET DORMANT_CONVERTED_AT = '2026-11-20 09:30:00', DORMANT_RELEASED_AT = '2026-11-25 09:30:00' WHERE MEMBER_ID = 1", "/api/admin/members/M4821097365", "DORMANT_CONVERTED_AT", "2026-11-20T09:30", "DORMANT_RELEASED_AT", "2026-11-25T09:30"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    @Transactional
    @DisplayName("값을 넣고 관리자 API를 부르면 같은 칸에 같은 값이 온다")
    void key(Case k) throws Exception {
        String path = k.path;
        try {
            if (k.sql.startsWith("POST ")) {
                String[] p = k.sql.split(" ", 3);
                MockHttpServletResponse r = mvc.perform(with(post(p[1])).header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(p[2])).andReturn().getResponse();
                assertThat(r.getStatus()).as(r.getContentAsString(StandardCharsets.UTF_8)).isBetween(200, 201);
            } else for (String q : k.sql.split(";")) if (!q.isBlank()) assertThat(jdbc.update(q)).as("바뀐 행: " + q.strip()).isEqualTo(1);
            int a = path.indexOf('{');
            if (a >= 0) path = path.substring(0, a) + jdbc.queryForObject(path.substring(a + 1, path.length() - 1), String.class);
            MockHttpServletResponse r = mvc.perform(with(get(path))).andReturn().getResponse();
            String text = r.getContentAsString(StandardCharsets.UTF_8);
            assertThat(r.getStatus()).as(path + " → " + text.substring(0, Math.min(400, text.length()))).isEqualTo(200);
            JsonNode body = JsonMapper.builder().build().readTree(text);
            List<String> bad = new ArrayList<>();
            for (var e : k.keys.entrySet()) {
                List<String> got = new ArrayList<>();
                collect(body, e.getKey(), camel(e.getKey()), got);
                boolean ok = got.stream().anyMatch(v -> !v.isEmpty() && v.contains(e.getValue()));
                REPORT.add(String.join("\t", e.getKey(), path, e.getValue().isEmpty() ? "(원래 있는 값)" : e.getValue(), got.stream().filter(v -> !v.isEmpty()).findFirst().orElse("없음").replaceAll("\\s+", " "), ok ? "확인" : "틀림"));
                if (!ok) bad.add(e.getKey() + " 온 값 " + got);
            }
            assertThat(bad).as(path).isEmpty();
        } catch (Throwable t) {
            if (k.keys.keySet().stream().noneMatch(x -> REPORT.stream().anyMatch(l -> l.startsWith(x + "\t"))))
                k.keys.forEach((x, v) -> REPORT.add(String.join("\t", x, k.path, v, String.valueOf(t.getMessage()).replaceAll("\\s+", " "), "준비 실패")));
            throw t;
        }
    }

    static String camel(String key) {
        String[] p = key.toLowerCase().split("_");
        return p[0] + Arrays.stream(p).skip(1).map(x -> Character.toUpperCase(x.charAt(0)) + x.substring(1)).reduce("", String::concat);
    }

    static void collect(JsonNode n, String upper, String camel, List<String> out) {
        if (n.isObject()) n.properties().forEach(e -> {
            if ((e.getKey().equals(upper) || e.getKey().equals(camel)) && !e.getValue().isNull()) out.add(e.getValue().isValueNode() ? e.getValue().asString() : e.getValue().toString());
            collect(e.getValue(), upper, camel, out);
        });
        else if (n.isArray()) n.forEach(x -> collect(x, upper, camel, out));
    }
}

@TestConfiguration(proxyBeanMethods = false)
class ResponseKeyClock {
    @Bean
    @Primary
    Clock responseKeyClock() {
        ZoneId z = ZoneId.of("Asia/Seoul");
        return Clock.fixed(LocalDateTime.of(2026, 12, 10, 12, 0).atZone(z).toInstant(), z);
    }
}
