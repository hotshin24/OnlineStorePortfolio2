package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.notification.vendor.FakeNotificationVendorClient;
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

import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 주문·회원·출고 조회와 접속 기록 (구현 IM-313 A~IM-321 A), 권한 이름 넘김(AD-36 A~AD-45 A)의 조회 권한.
 * 시각 고정 2026-12-06 12:00. 관리자 7 md.kim(MD·고객 응대·결제 운영, 창고 범위 없음), 9 검수·가격 결재, 21 wh.ich(이천 물류), 22 wh.bsn(부산 물류,
 * 이천 임시 범위는 12-05에 끝남). 테스트 데이터 출고 요청 1~4는 모두 이천 창고.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AdminQueryTest.Clocks.class})
class AdminQueryTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String PW = "Shop!Pass2026";
    static final String RANGE = "from=2026-11-01&to=2026-11-30";

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW.atZone(KST).toInstant(), KST);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired Hasher hasher;
    @Autowired com.shop.common.time.BusinessCalendar calendar;
    @Autowired com.shop.common.security.JwtProperties jwtProps;

    long maxSession, maxCode, maxLog, maxSend;
    List<Map<String, Object>> savedAdmins, savedOrderDetail, savedMemberDetail, savedShipments;
    static final String RCPT = "01055501234", MBR_PHONE = "01077712345", MBR_EMAIL = "admin.query@example.com";

    @BeforeEach
    void save() {
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 7, 9, 21, 22)");
        // 테스트 데이터의 암호문 칸은 표시용 값이라 이 테스트가 읽는 행만 실제 암호문·해시로 바꾸고 끝나면 되돌린다
        savedOrderDetail = jdbc.queryForList("SELECT ORDER_ID, RECIPIENT_MOBILE_PHONE_NUMBER_ENC, RECIPIENT_MOBILE_PHONE_NUMBER_HASH, DETAIL_ADDRESS_ENC,"
                + " ENTRANCE_ACCESS_ENC, DELIVERY_REQUEST_ENC FROM ORD_ORDER_DETAIL WHERE ORDER_ID = 1");
        savedMemberDetail = jdbc.queryForList("SELECT MEMBER_ID, EMAIL_ENC, EMAIL_HASH, MOBILE_PHONE_NUMBER_ENC, MOBILE_PHONE_NUMBER_HASH FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = 1");
        savedShipments = jdbc.queryForList("SELECT SHIPMENT_ID, RECIPIENT_MOBILE_PHONE_NUMBER_ENC, DETAIL_ADDRESS_ENC, DELIVERY_REQUEST_ENC FROM DLV_SHIPMENT");
        String v = hasher.currentVersion();
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET RECIPIENT_MOBILE_PHONE_NUMBER_ENC = ?, RECIPIENT_MOBILE_PHONE_NUMBER_HASH = ?, DETAIL_ADDRESS_ENC = ?,"
                + " ENTRANCE_ACCESS_ENC = NULL, DELIVERY_REQUEST_ENC = ? WHERE ORDER_ID = 1",
                cipher.encrypt(RCPT), hasher.hmac(v, RCPT), cipher.encrypt("101동 1203호"), cipher.encrypt("문 앞에 놓아 주세요"));
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET EMAIL_ENC = ?, EMAIL_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, MOBILE_PHONE_NUMBER_HASH = ? WHERE MEMBER_ID = 1",
                cipher.encrypt(MBR_EMAIL), hasher.hmac(v, MBR_EMAIL), cipher.encrypt(MBR_PHONE), hasher.hmac(v, MBR_PHONE));
        jdbc.update("UPDATE DLV_SHIPMENT SET RECIPIENT_MOBILE_PHONE_NUMBER_ENC = ?, DETAIL_ADDRESS_ENC = ?, DELIVERY_REQUEST_ENC = NULL",
                cipher.encrypt(RCPT), cipher.encrypt("101동 1203호"));
        String hash = passwords.encode(PW);
        for (long id : new long[]{1, 7, 9, 21, 22})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        restoreRows("ORD_ORDER_DETAIL", "ORDER_ID", savedOrderDetail);
        restoreRows("MBR_MEMBER_DETAIL", "MEMBER_ID", savedMemberDetail);
        restoreRows("DLV_SHIPMENT", "SHIPMENT_ID", savedShipments);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    // ---------------------------------------------------------------- 주문

    @Test
    @DisplayName("주문 목록: 사유 없으면 400·기록 없음, 기간 상한 400, 쪽 크기 400, 목록은 가린 이름·총건수, 접속 기록 BULK_VIEW 1행(조건·건수)")
    void orderList() throws Exception {
        Login kim = login("md.kim", 7);
        mvc.perform(kim.with(get("/api/admin/orders?" + RANGE)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACCESS_REASON_REQUIRED"));
        mvc.perform(kim.with(get("/api/admin/orders?" + RANGE)).header("X-Access-Reason", "OTHER"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACCESS_REASON_REQUIRED"));
        assertThat(logs()).isEmpty();
        mvc.perform(reason(kim.with(get("/api/admin/orders?from=2026-08-01&to=2026-11-30"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ADMIN_QUERY_INVALID"));
        mvc.perform(reason(kim.with(get("/api/admin/orders?" + RANGE + "&size=101"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ADMIN_QUERY_INVALID"));
        long expected = count("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDERED_AT >= '2026-11-01' AND ORDERED_AT < '2026-12-01'");
        assertThat(expected).isPositive();
        mvc.perform(reason(kim.with(get("/api/admin/orders?" + RANGE + "&size=2"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(expected)).andExpect(jsonPath("$.items.length()").value(Math.min(2, expected)))
                .andExpect(jsonPath("$.items[0].RECIPIENT_NM").value(org.hamcrest.Matchers.containsString("*")));
        // 기본 기간(최근 7일, 11-30~12-06)에는 테스트 데이터 주문이 없다
        mvc.perform(reason(kim.with(get("/api/admin/orders")))).andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(0));
        List<Map<String, Object>> l = logs();
        assertThat(l).hasSize(2).allSatisfy(r -> {
            assertThat(r).containsEntry("ACCESS_TYPE_CD", "BULK_VIEW").containsEntry("SCREEN_FUNCTION_CD", "ORD_ORDER").containsEntry("ACCESS_REASON_CD", "CUSTOMER_INQUIRY")
                    .containsEntry("SUBJECT_TYPE_CD", "NONE").containsEntry("RESULT_CD", "SUCCESS");
            assertThat(r.get("QUERY_BASE_AT")).isNotNull();
        });
        assertThat(((Number) l.get(0).get("SUBJECT_CNT")).longValue()).isEqualTo(expected);
        assertThat((String) l.get(0).get("QUERY_CONDITION_CN")).contains("2026-11-01~2026-11-30");
    }

    @Test
    @DisplayName("주문 목록 추가 조건(IM-555 A): 보류 중·비회원·판매 채널·공급 기한 n영업일 이내가 SQL 건수와 같고, DATE 칸은 \"yyyy-MM-dd\" 글자(IM-554 A)")
    void orderListFilters() throws Exception {
        Login kim = login("md.kim", 7);
        String range = "from=2026-11-01&to=2026-12-06";
        String where = " FROM ORD_ORDER o WHERE o.ORDERED_AT >= '2026-11-01' AND o.ORDERED_AT < '2026-12-07'";
        mvc.perform(reason(kim.with(get("/api/admin/orders?" + range + "&holdOnly=true")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCnt").value(count("SELECT COUNT(*)" + where + " AND o.HOLD_YN = 'Y'")));
        mvc.perform(reason(kim.with(get("/api/admin/orders?" + range + "&guestOnly=true")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCnt").value(count("SELECT COUNT(*)" + where + " AND o.GUEST_ORDER_YN = 'Y'")));
        mvc.perform(reason(kim.with(get("/api/admin/orders?" + range + "&salesChannel=APP")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCnt").value(count("SELECT COUNT(*)" + where + " AND o.SALES_CHANNEL_CD = 'APP'")));
        // 재판매 의심 보류만, 보류 중만과 함께 (구현 IM-853)
        mvc.perform(reason(kim.with(get("/api/admin/orders?" + range + "&resaleOnly=true")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCnt").value(count("SELECT COUNT(*)" + where + " AND o.HOLD_REASON_CD = 'RESALE_SUSPECTED'")));
        // 결제 완료 일자 기간·테스트 계정 제외 (구현 IM-937 B): 주문 일시 기본 기간 없이 결제 완료 일시로만
        String paid = " FROM ORD_ORDER o WHERE o.PAYMENT_COMPLETED_AT >= '2026-11-01' AND o.PAYMENT_COMPLETED_AT < '2026-12-07'";
        mvc.perform(reason(kim.with(get("/api/admin/orders?paidFrom=2026-11-01&paidTo=2026-12-06")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCnt").value(count("SELECT COUNT(*)" + paid)));
        mvc.perform(reason(kim.with(get("/api/admin/orders?paidFrom=2026-11-01&paidTo=2026-12-06&excludeTest=true")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCnt").value(count("SELECT COUNT(*)" + paid
                        + " AND NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL t WHERE t.ORDER_ID = o.ORDER_ID AND t.ORDER_TEST_ACCOUNT_YN = 'Y')")));
        LocalDate dueTo = calendar.plusBusinessDays(NOW.toLocalDate(), 30);
        long due = count("SELECT COUNT(*)" + where + " AND EXISTS (SELECT 1 FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID"
                + " WHERE i.ORDER_ID = o.ORDER_ID AND d.ORDER_ITEM_STATUS_CD IN ('PAID', 'SHIPMENT_REQUESTED') AND d.SUPPLY_ACTION_DUE_DT <= '" + dueTo + "')");
        mvc.perform(reason(kim.with(get("/api/admin/orders?" + range + "&supplyDueDays=30")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCnt").value(due));
        mvc.perform(reason(kim.with(get("/api/admin/orders?" + range + "&supplyDueDays=31"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        String orderNo = jdbc.queryForObject("SELECT o.ORDER_NO FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID"
                + " JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE d.SUPPLY_ACTION_DUE_DT IS NOT NULL ORDER BY o.ORDER_ID LIMIT 1", String.class);
        String dt = jdbc.queryForObject("SELECT DATE_FORMAT(MIN(d.SUPPLY_ACTION_DUE_DT), '%Y-%m-%d') FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID"
                + " JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE o.ORDER_NO = ? AND i.ORDER_ITEM_SN = 1", String.class, orderNo);
        mvc.perform(reason(kim.with(get("/api/admin/orders/" + orderNo)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].SUPPLY_ACTION_DUE_DT").value(dt))
                .andExpect(jsonPath("$.resale.thresholdQty").value(10)).andExpect(jsonPath("$.resale.styles").isArray());
    }

    @Test
    @DisplayName("관리자 홈 (관리자 29, IM-939 A·IM-940 B·IM-941 A): 할 일은 권한 있는 칸만 목록과 같은 건수, 주문 처리 현황은 날짜별 SQL 건수, 발송 실패는 알림 권한")
    void homeNumbers() throws Exception {
        Login kim = login("md.kim", 7);
        var r = mvc.perform(kim.with(get("/api/admin/home/todo"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.baseDt").value("2026-12-06")).andReturn();
        String body = r.getResponse().getContentAsString();
        // 결제 대기 칸 = 주문 목록 결제 대기 (기본 7일) 건수
        if (body.contains("PAYMENT_PENDING"))
            mvc.perform(kim.with(get("/api/admin/home/todo"))).andExpect(jsonPath("$.counts.PAYMENT_PENDING").value(count(
                    "SELECT COUNT(*) FROM ORD_ORDER o WHERE o.ORDERED_AT >= '2026-11-30' AND o.ORDERED_AT < '2026-12-07' AND o.ORDER_STATUS_CD = 'PAYMENT_PENDING'")));
        if (body.contains("REFUND_DUE"))
            mvc.perform(kim.with(get("/api/admin/home/todo"))).andExpect(jsonPath("$.counts.REFUND_DUE").value(count(
                    "SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE REFUND_DUE_DT <= '2026-12-06' AND REFUND_REQUEST_STATUS_CD <> 'COMPLETED'")));
        // 이천 물류 담당: 출고 칸은 이천 창고만, 주문 칸은 없음 (물류 역할에 주문 조회 권한 없음)
        Login wh = login("wh.ich", 21);
        mvc.perform(wh.with(get("/api/admin/home/todo"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.SHIPMENT_READY").value(count(
                        "SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST r WHERE r.WAREHOUSE_ID = 1 AND r.SHIPMENT_REQUEST_STATUS_CD = 'READY'")))
                .andExpect(jsonPath("$.counts.PAYMENT_PENDING").doesNotExist());
        // 반품 목록 (IM-958 A): 주문 조회 또는 출고 조회면 열리고, 홈 칸 = 목록 도착 대기 건수, 둘 다 없으면 403
        mvc.perform(wh.with(get("/api/admin/home/todo"))).andExpect(jsonPath("$.counts.RETURN_WAITING").value(0));
        mvc.perform(wh.with(get("/api/admin/returns?status=WAITING"))).andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(0)).andExpect(jsonPath("$.lateDays").value(7));
        mvc.perform(kim.with(get("/api/admin/returns?status=WRONG"))).andExpect(status().is(body.contains("PAYMENT_PENDING") || body.contains("SHIPMENT_READY") ? 400 : 403));
        // 주문 처리 현황: 7일, 날짜마다 한 줄, 결제 완료는 테스트 계정 제외
        mvc.perform(kim.with(get("/api/admin/home/order-flow?days=7"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(7)).andExpect(jsonPath("$[6].flowDt").value("2026-12-06"))
                .andExpect(jsonPath("$[6].shippedCnt").value(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPPED_AT >= '2026-12-06' AND SHIPPED_AT < '2026-12-07'")))
                .andExpect(jsonPath("$[6].paidOrderCnt").value(count("SELECT COUNT(*) FROM ORD_ORDER o WHERE o.PAYMENT_COMPLETED_AT >= '2026-12-06' AND o.PAYMENT_COMPLETED_AT < '2026-12-07'"
                        + " AND NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL t WHERE t.ORDER_ID = o.ORDER_ID AND t.ORDER_TEST_ACCOUNT_YN = 'Y')")));
        mvc.perform(kim.with(get("/api/admin/home/order-flow?days=32"))).andExpect(status().isBadRequest());
        mvc.perform(wh.with(get("/api/admin/home/order-flow"))).andExpect(status().isForbidden());
        mvc.perform(wh.with(get("/api/admin/home/failed-sends"))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("대시보드 8개 (관리자 33, IM-951~IM-953): 모두 열리고, 숫자는 SQL·목록과 같고, 권한 없는 구역·대시보드는 없음, 최근 가입 회원은 가림")
    void dashboards() throws Exception {
        Login root = login("admin.root", 1);
        for (String n : java.util.List.of("orders", "products", "members", "notifications", "stats", "analytics", "inventory", "security"))
            mvc.perform(root.with(get("/api/admin/dashboards/" + n))).andExpect(status().isOk()).andExpect(jsonPath("$.name").value(n));
        mvc.perform(root.with(get("/api/admin/dashboards/analytics?days=30"))).andExpect(status().isOk()).andExpect(jsonPath("$.sections.period.days").value(30));
        mvc.perform(root.with(get("/api/admin/dashboards/analytics?days=9"))).andExpect(status().isBadRequest());
        mvc.perform(root.with(get("/api/admin/dashboards/nope"))).andExpect(status().isBadRequest());
        // 주문: 오늘 실결제 = 결제 완료일 오늘·테스트 계정 제외, 결제 대기 = 주문 상태 SQL
        mvc.perform(root.with(get("/api/admin/dashboards/orders"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.sections.sales.today.paidCnt").value(count("SELECT COUNT(*) FROM ORD_ORDER o WHERE o.PAYMENT_COMPLETED_AT >= '2026-12-06'"
                        + " AND o.PAYMENT_COMPLETED_AT < '2026-12-07' AND NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL t WHERE t.ORDER_ID = o.ORDER_ID AND t.ORDER_TEST_ACCOUNT_YN = 'Y')")))
                .andExpect(jsonPath("$.sections.todo.PAYMENT_PENDING").value(count(   // 주문 목록이 여는 최근 92일
                        "SELECT COUNT(*) FROM ORD_ORDER WHERE ORDERED_AT >= '2026-09-06' AND ORDER_STATUS_CD = 'PAYMENT_PENDING'")))
                .andExpect(jsonPath("$.sections.listFrom").value("2026-09-06"))
                .andExpect(jsonPath("$.sections.trend.length()").value(14));
        // 상품: 판매 중 = 상품 목록 판매 중 건수
        mvc.perform(root.with(get("/api/admin/dashboards/products"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.sections.status.ON_SALE").value(count("SELECT COUNT(*) FROM PRD_STYLE WHERE SALE_STATUS_CD = 'ON_SALE'")));
        // 이천 물류 담당: 재고·물류만 열리고 주문·상품 대시보드는 403, 재고는 이천 줄만
        Login wh = login("wh.ich", 21);
        mvc.perform(wh.with(get("/api/admin/dashboards/inventory"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.sections.stocks.length()").value(1)).andExpect(jsonPath("$.sections.stocks[0].warehouseId").value(1))
                .andExpect(jsonPath("$.sections.todo.SHIPMENT_READY").value(count(
                        "SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST r WHERE r.WAREHOUSE_ID = 1 AND r.SHIPMENT_REQUEST_STATUS_CD = 'READY'")))
                .andExpect(jsonPath("$.sections.todo.CUTOFF_MISSED").value(0)).andExpect(jsonPath("$.sections.dueSoonHours").value(24))
                .andExpect(jsonPath("$.sections.shipCutoff.time").value("14:00")).andExpect(jsonPath("$.sections.shipCutoff.shipmentWorkDay").value(false));
        mvc.perform(wh.with(get("/api/admin/dashboards/orders"))).andExpect(status().isForbidden());
        mvc.perform(wh.with(get("/api/admin/dashboards/members/recent")).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(status().isForbidden());
        // 최근 가입 회원: 열람 사유 필요, 이름은 가림
        mvc.perform(root.with(get("/api/admin/dashboards/members/recent"))).andExpect(status().isBadRequest());
        mvc.perform(root.with(get("/api/admin/dashboards/members/recent")).header("X-Access-Reason", "CUSTOMER_INQUIRY"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].memberNm").value(org.hamcrest.Matchers.containsString("*")))
                .andExpect(jsonPath("$[0].memberId").doesNotExist());
    }

    @Test
    @DisplayName("출고 목록 조건 (관리자 04, IM-578 A): 원인·서비스 유형·보류 중·미출고만·기한 초과·임박·결품 있음이 SQL 건수와 같고, 기한 순 정렬·상세 상품 이름")
    void shipmentListFilters() throws Exception {
        Login root = login("wh.ich", 21);   // 이천 담당 (창고 범위로 이천만)
        String base = " FROM DLV_SHIPMENT_REQUEST r WHERE r.WAREHOUSE_ID = 1";
        String open = " AND r.SHIPMENT_REQUEST_STATUS_CD NOT IN ('SHIPPED', 'CANCELED')";
        Object[][] cases = {
                {"openOnly=true", open},
                {"openOnly=true&overdue=true", open + " AND r.SHIP_DUE_DT < '2026-12-06'"},
                {"dueSoon=true", open + " AND r.SHIP_DUE_DT = '2026-12-06'"},   // 정책값 24시간: 오늘 기한만 (IM-964 B)
                {"cutoffMissed=true", " AND 1 = 0"},   // 12-06은 일요일이라 당일 출고 마감이 없다
                {"openOnly=true&holdOnly=true", open + " AND r.ACTIVE_HOLD_CNT > 0"},
                {"openOnly=true&reason=ORDER&serviceType=STANDARD", open + " AND r.SHIPMENT_REQUEST_REASON_CD = 'ORDER' AND r.DELIVERY_SERVICE_TYPE_CD = 'STANDARD'"},
                {"openOnly=true&shortageOnly=true", open + " AND EXISTS (SELECT 1 FROM DLV_SHIPMENT_REQUEST_ITEM si WHERE si.SHIPMENT_REQUEST_ID = r.SHIPMENT_REQUEST_ID AND si.OUT_OF_STOCK_QTY > 0)"},
        };
        for (Object[] c : cases)
            mvc.perform(reason(root.with(get("/api/admin/shipments?" + c[0] + "&size=100")))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCnt").value(count("SELECT COUNT(*)" + base + c[1])));
        MvcResult due = mvc.perform(reason(root.with(get("/api/admin/shipments?from=2026-11-01&to=2026-12-06&sort=DUE&size=100"))))
                .andExpect(status().isOk()).andReturn();
        List<String> dues = com.jayway.jsonpath.JsonPath.read(due.getResponse().getContentAsString(), "$.items[*].SHIP_DUE_DT");
        List<String> sorted = new java.util.ArrayList<>(dues);
        sorted.sort(java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()));
        assertThat(dues).isEqualTo(sorted);
        mvc.perform(reason(root.with(get("/api/admin/shipments?sort=BAD")))).andExpect(status().isBadRequest());
        long req = count("SELECT MIN(ri.SHIPMENT_REQUEST_ID) FROM DLV_SHIPMENT_REQUEST_ITEM ri JOIN DLV_SHIPMENT_REQUEST r ON r.SHIPMENT_REQUEST_ID = ri.SHIPMENT_REQUEST_ID"
                + " WHERE ri.ORDER_ITEM_ID IS NOT NULL AND r.WAREHOUSE_ID = 1");
        String styleNm = jdbc.queryForObject("SELECT oi.STYLE_NM FROM DLV_SHIPMENT_REQUEST_ITEM ri JOIN ORD_ORDER_ITEM oi ON oi.ORDER_ITEM_ID = ri.ORDER_ITEM_ID"
                + " WHERE ri.SHIPMENT_REQUEST_ID = ? ORDER BY ri.SHIPMENT_REQUEST_ITEM_ID LIMIT 1", String.class, req);
        mvc.perform(reason(root.with(get("/api/admin/shipments/" + req)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].STYLE_NM").value(styleNm)).andExpect(jsonPath("$.items[0].SIZE_NM").exists());
    }

    @Test
    @DisplayName("주문 휴대폰 검색(해시)·상세 가린 값·가림 해제 원문, 기록은 VIEW·UNMASK 각 1행(정보주체 회원), 조건 원문에 번호 없음")
    void orderDetailAndUnmask() throws Exception {
        Map<String, Object> o = jdbc.queryForMap("SELECT o.ORDER_NO, o.MEMBER_ID, d.RECIPIENT_NM, d.RECIPIENT_MOBILE_PHONE_NUMBER_ENC FROM ORD_ORDER o"
                + " JOIN ORD_ORDER_DETAIL d ON d.ORDER_ID = o.ORDER_ID WHERE o.ORDER_ID = 1");
        String orderNo = (String) o.get("ORDER_NO"), mobile = cipher.decryptToString((byte[]) o.get("RECIPIENT_MOBILE_PHONE_NUMBER_ENC"));
        Login kim = login("md.kim", 7);
        String dashed = mobile.substring(0, 3) + "-" + mobile.substring(3, mobile.length() - 4) + "-" + mobile.substring(mobile.length() - 4);
        mvc.perform(reason(kim.with(get("/api/admin/orders?recipientPhone=" + dashed))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[?(@.ORDER_NO == '" + orderNo + "')]").exists());
        assertThat((String) logs().get(0).get("QUERY_CONDITION_CN")).contains("해시 검색").doesNotContain(mobile.substring(3, 7));

        MvcResult d = mvc.perform(reason(kim.with(get("/api/admin/orders/" + orderNo))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order.RECIPIENT_MOBILE_PHONE_MASKED").value(mobile.substring(0, 3) + "-****-" + mobile.substring(mobile.length() - 4)))
                .andExpect(jsonPath("$.order.RECIPIENT_NM").value(org.hamcrest.Matchers.containsString("*")))
                .andExpect(jsonPath("$.items").isArray()).andExpect(jsonPath("$.payments").isArray()).andExpect(jsonPath("$.shipments").isArray())
                .andExpect(jsonPath("$.itemStatusHists").isArray()).andReturn();
        assertThat(d.getResponse().getContentAsString()).doesNotContain("_ENC").doesNotContain(mobile);

        mvc.perform(reason(kim.with(post("/api/admin/orders/" + orderNo + "/unmask")).contentType(MediaType.APPLICATION_JSON).content("{\"groups\": [\"BAD\"]}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ADMIN_QUERY_INVALID"));
        mvc.perform(reason(kim.with(post("/api/admin/orders/" + orderNo + "/unmask")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"groups\": [\"RECIPIENT_CONTACT\"]}")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.recipientContact.recipientMobilePhone").value(mobile))
                .andExpect(jsonPath("$.recipientContact.recipientNm").value(o.get("RECIPIENT_NM")))
                .andExpect(jsonPath("$.deliveryAddress").doesNotExist());
        List<Map<String, Object>> l = logs();
        assertThat(l).extracting(r -> r.get("ACCESS_TYPE_CD")).containsExactly("BULK_VIEW", "VIEW", "UNMASK");
        assertThat(l.subList(1, 3)).allSatisfy(r -> assertThat(r).containsEntry("SUBJECT_TYPE_CD", "MEMBER")
                .containsEntry("SUBJECT_REF_VAL", String.valueOf(o.get("MEMBER_ID"))).containsEntry("RESULT_CD", "SUCCESS"));
        // 어느 주문을 열었는지와 가림 해제 항목 (주문 OC-382 A)
        assertThat(l.get(1)).containsEntry("QUERY_CONDITION_CN", "order=" + orderNo);
        assertThat(l.get(2)).containsEntry("QUERY_CONDITION_CN", "order=" + orderNo + ", groups=RECIPIENT_CONTACT");
    }

    @Test
    @DisplayName("권한 없음: 가격 결재자의 주문 목록·상세 403과 실패 기록(NO_PERMISSION), 가격 변경 목록은 READ라 200 (AD-39 A)")
    void permissionDenied() throws Exception {
        Login approver = login("qa.park", 9);
        mvc.perform(reason(approver.with(get("/api/admin/orders?" + RANGE))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(reason(approver.with(get("/api/admin/members/M4821097365"))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        List<Map<String, Object>> l = logs();
        assertThat(l).hasSize(2).allSatisfy(r -> assertThat(r).containsEntry("RESULT_CD", "FAILED").containsEntry("FAILURE_REASON_CD", "NO_PERMISSION")
                .containsEntry("SUBJECT_TYPE_CD", "NONE").containsEntry("ADMIN_USER_ID", 9L));
        assertThat(l.get(0)).containsEntry("ACCESS_TYPE_CD", "BULK_VIEW").containsEntry("SCREEN_FUNCTION_CD", "ORD_ORDER");
        assertThat(((Number) l.get(0).get("SUBJECT_CNT")).intValue()).isZero();
        assertThat(l.get(1)).containsEntry("ACCESS_TYPE_CD", "VIEW").containsEntry("SCREEN_FUNCTION_CD", "MBR_MEMBER");
        mvc.perform(approver.with(get("/api/admin/price-change-requests"))).andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- 회원

    @Test
    @DisplayName("회원: 회원번호·이메일 검색(기간 없음), 상세 가린 이메일·휴대폰·생년월일·동의·최근 주문, 가림 해제 원문")
    void members() throws Exception {
        Map<String, Object> m = jdbc.queryForMap("SELECT m.MEMBER_ID, m.MEMBER_NO, m.MEMBER_NM, d.EMAIL_ENC, d.MOBILE_PHONE_NUMBER_ENC FROM MBR_MEMBER m"
                + " JOIN MBR_MEMBER_DETAIL d ON d.MEMBER_ID = m.MEMBER_ID WHERE m.MEMBER_ID = 1");
        String no = (String) m.get("MEMBER_NO"), email = cipher.decryptToString((byte[]) m.get("EMAIL_ENC"));
        String mobile = cipher.decryptToString((byte[]) m.get("MOBILE_PHONE_NUMBER_ENC"));
        Login kim = login("md.kim", 7);
        mvc.perform(reason(kim.with(get("/api/admin/members?memberNo=" + no))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(1)).andExpect(jsonPath("$.items[0].MEMBER_NO").value(no));
        mvc.perform(reason(kim.with(get("/api/admin/members").param("email", email.toUpperCase()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(1));
        mvc.perform(reason(kim.with(get("/api/admin/members?from=2025-01-01&to=2026-12-06"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ADMIN_QUERY_INVALID"));
        MvcResult d = mvc.perform(reason(kim.with(get("/api/admin/members/" + no))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.MOBILE_PHONE_MASKED").value(mobile.substring(0, 3) + "-****-" + mobile.substring(mobile.length() - 4)))
                .andExpect(jsonPath("$.member.EMAIL_MASKED").value(org.hamcrest.Matchers.startsWith(email.substring(0, 2) + "*")))
                .andExpect(jsonPath("$.member.BIRTH_DT").value(org.hamcrest.Matchers.endsWith("-**-**")))
                .andExpect(jsonPath("$.consents").isArray()).andExpect(jsonPath("$.recentOrders").isArray())
                .andExpect(jsonPath("$.activeDeviceCnt").isNumber())
                .andExpect(jsonPath("$.guardianConsent.active").isBoolean()).andExpect(jsonPath("$.guardianConsent.open").value(false)).andReturn();
        assertThat(d.getResponse().getContentAsString()).doesNotContain(email).doesNotContain(mobile);
        mvc.perform(reason(kim.with(post("/api/admin/members/" + no + "/unmask")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"groups\": [\"CONTACT\", \"IDENTITY\"]}")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.contact.email").value(email)).andExpect(jsonPath("$.contact.mobilePhone").value(mobile))
                .andExpect(jsonPath("$.identity.memberNm").value(m.get("MEMBER_NM")));
        mvc.perform(reason(kim.with(get("/api/admin/members/M0000000000")))).andExpect(status().isNotFound());
        assertThat(logs()).extracting(r -> r.get("ACCESS_TYPE_CD")).containsExactly("BULK_VIEW", "BULK_VIEW", "VIEW", "UNMASK");
    }

    @Test
    @DisplayName("관리자 12 회원 목록 조건 (IM-678 A): 이름 부분·등급·테스트 계정 빼기, 목록의 가린 연락처, 조건 문장에 이름 값 없음 / 수동 등급 쪽 API (IM-680 C)")
    void memberListFilters() throws Exception {
        Map<String, Object> m = jdbc.queryForMap("SELECT m.MEMBER_NO, m.MEMBER_NM, DATE(m.JOINED_AT) AS D, g.GRADE_CD, d.EMAIL_ENC FROM MBR_MEMBER m"
                + " JOIN MBR_GRADE g ON g.GRADE_ID = m.GRADE_ID JOIN MBR_MEMBER_DETAIL d ON d.MEMBER_ID = m.MEMBER_ID WHERE m.MEMBER_ID = 1");
        String no = (String) m.get("MEMBER_NO"), name = (String) m.get("MEMBER_NM"), day = m.get("D").toString();
        String email = cipher.decryptToString((byte[]) m.get("EMAIL_ENC"));
        Login kim = login("md.kim", 7);
        MvcResult r = mvc.perform(reason(kim.with(get("/api/admin/members").param("name", name.substring(1)).param("from", day).param("to", day)
                        .param("grade", (String) m.get("GRADE_CD")).param("excludeTest", "true"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[?(@.MEMBER_NO == '" + no + "')]").exists())
                .andExpect(jsonPath("$.items[0].EMAIL_MASKED").exists()).andReturn();
        assertThat(r.getResponse().getContentAsString()).doesNotContain(email).doesNotContain("EMAIL_ENC");
        assertThat(jdbc.queryForObject("SELECT QUERY_CONDITION_CN FROM SYS_PII_ACCESS_LOG WHERE ACCESS_TYPE_CD = 'BULK_VIEW' ORDER BY ACCESSED_AT DESC LIMIT 1", String.class))
                .contains("이름(부분 검색)").doesNotContain(name.substring(1));
        mvc.perform(reason(kim.with(get("/api/admin/members").param("name", "a%").param("from", day).param("to", day)))).andExpect(status().isBadRequest());
        mvc.perform(reason(kim.with(get("/api/admin/members").param("grade", "NO_SUCH").param("from", day).param("to", day))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(0));
        mvc.perform(kim.with(get("/api/admin/members/" + no + "/grade"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.memberNo").value(no)).andExpect(jsonPath("$.baseGradeCd").value((String) m.get("GRADE_CD")));
        mvc.perform(kim.with(get("/api/admin/members/manual-grades"))).andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
    }

    // ---------------------------------------------------------------- 명명 표준화: 운송장 상태 고객 호환

    @Test
    @DisplayName("명명 표준화 운송장 상태: 관리자 출고 상세는 새 값, 고객 주문 상세는 기존 값 (WAYBILL_ISSUED→INVOICE_ISSUED, COURIER_RETURNING→RETURNING, COURIER_RETURNED→RETURNED, 송장 취소는 고객에게 안 보임)")
    void waybillStatusCustomerLegacy() throws Exception {
        Map<String, Object> w = jdbc.queryForMap("SELECT w.SHIPMENT_WAYBILL_ID, w.SHIPMENT_WAYBILL_STATUS_CD, r.SHIPMENT_REQUEST_ID, o.ORDER_NO, o.MEMBER_ID"
                + " FROM DLV_SHIPMENT_WAYBILL w JOIN DLV_SHIPMENT s ON s.SHIPMENT_ID = w.SHIPMENT_ID"
                + " JOIN DLV_SHIPMENT_WAYBILL_ITEM wi ON wi.SHIPMENT_WAYBILL_ID = w.SHIPMENT_WAYBILL_ID"
                + " JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.SHIPMENT_REQUEST_ITEM_ID = wi.SHIPMENT_REQUEST_ITEM_ID"
                + " JOIN DLV_SHIPMENT_REQUEST r ON r.SHIPMENT_REQUEST_ID = ri.SHIPMENT_REQUEST_ID JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID"
                + " WHERE s.SHIPPED_AT IS NOT NULL AND s.SHIPMENT_STATUS_CD NOT IN ('DISPATCH_VOIDED', 'CANCELED_BEFORE_DISPATCH') AND o.MEMBER_ID = 1"
                + " AND r.WAREHOUSE_ID = 1 ORDER BY w.SHIPMENT_WAYBILL_ID LIMIT 1");
        long waybillId = ((Number) w.get("SHIPMENT_WAYBILL_ID")).longValue();
        String orderNo = (String) w.get("ORDER_NO"), before = (String) w.get("SHIPMENT_WAYBILL_STATUS_CD");
        long requestId = ((Number) w.get("SHIPMENT_REQUEST_ID")).longValue();
        String member = "Bearer " + new com.shop.common.security.JwtService(jwtProps, Clock.fixed(NOW.atZone(KST).toInstant(), KST))
                .issue(com.shop.common.security.TokenAudience.MEMBER, ((Number) w.get("MEMBER_ID")).longValue()).value();
        Login ich = login("wh.ich", 21);
        String sel = "$.waybills[?(@.SHIPMENT_WAYBILL_ID == " + waybillId + ")].SHIPMENT_WAYBILL_STATUS_CD";
        try {
            for (String[] c : new String[][]{{"WAYBILL_ISSUED", "INVOICE_ISSUED"}, {"COURIER_RETURNING", "RETURNING"},
                    {"COURIER_RETURNED", "RETURNED"}, {"WAYBILL_CANCELED", null}}) {
                jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL SET SHIPMENT_WAYBILL_STATUS_CD = ? WHERE SHIPMENT_WAYBILL_ID = ?", c[0], waybillId);
                mvc.perform(reason(ich.with(get("/api/admin/shipments/" + requestId)))).andExpect(status().isOk())
                        .andExpect(jsonPath(sel).value(org.hamcrest.Matchers.contains(c[0])));
                String body = mvc.perform(get("/api/members/orders/" + orderNo).header("Authorization", member).header("X-Sales-Channel", "PC"))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
                String tracking = jdbc.queryForObject("SELECT TRACKING_NO FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", String.class, waybillId);
                if (c[1] == null) {   // 송장 취소 운송장은 고객 배송 조회에서 빠진다 (반영 전 INVOICE_CANCELED와 같음)
                    assertThat(body).doesNotContain(tracking).doesNotContain("WAYBILL_CANCELED").doesNotContain("INVOICE_CANCELED");
                    continue;
                }
                List<Object> st = com.jayway.jsonpath.JsonPath.read(body, "$.waybills[?(@.trackingNo == '" + tracking + "')].waybillStatusCd");
                assertThat(st).as(body).containsExactly(c[1]);
                assertThat(body).doesNotContain("shipmentWaybillStatusCd");
            }
        } finally {
            jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL SET SHIPMENT_WAYBILL_STATUS_CD = ? WHERE SHIPMENT_WAYBILL_ID = ?", before, waybillId);
        }
    }

    // ---------------------------------------------------------------- 출고

    @Test
    @DisplayName("출고: 이천 담당은 목록·상세·가림 해제, 부산 담당은 이천 출고 403과 실패 기록, 창고 범위 없는 고객 응대는 빈 목록")
    void shipments() throws Exception {
        long expected = count("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE WAREHOUSE_ID = 1 AND REQUESTED_AT >= '2026-11-01' AND REQUESTED_AT < '2026-12-01'");
        assertThat(expected).isPositive();
        Login ich = login("wh.ich", 21);
        mvc.perform(reason(ich.with(get("/api/admin/shipments?" + RANGE))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(expected));
        MvcResult d = mvc.perform(reason(ich.with(get("/api/admin/shipments/1"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.request.SHIPMENT_REQUEST_ID").value(1))
                .andExpect(jsonPath("$.items").isArray()).andExpect(jsonPath("$.shipments[0].RECIPIENT_NM").value(org.hamcrest.Matchers.containsString("*")))
                .andExpect(jsonPath("$.waybills").isArray()).andExpect(jsonPath("$.statusHists").isArray()).andReturn();
        assertThat(d.getResponse().getContentAsString()).doesNotContain("_ENC");
        mvc.perform(reason(ich.with(post("/api/admin/shipments/1/unmask")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"groups\": [\"RECIPIENT_CONTACT\", \"DELIVERY_ADDRESS\"]}")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.recipients[0].recipientContact.recipientMobilePhone").value(org.hamcrest.Matchers.matchesRegex("01[0-9]{8,9}")))
                .andExpect(jsonPath("$.recipients[0].deliveryAddress.detailAddress").isString());

        Login bsn = login("wh.bsn", 22);
        mvc.perform(reason(bsn.with(get("/api/admin/shipments/1"))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        mvc.perform(reason(bsn.with(get("/api/admin/shipments?" + RANGE + "&warehouseId=1"))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        mvc.perform(reason(bsn.with(get("/api/admin/shipments?" + RANGE)))).andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(0));

        Login kim = login("md.kim", 7);
        mvc.perform(reason(kim.with(get("/api/admin/shipments?" + RANGE)))).andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(0));

        List<Map<String, Object>> l = logs();
        assertThat(l).extracting(r -> r.get("ACCESS_TYPE_CD") + ":" + r.get("RESULT_CD"))
                .containsExactly("BULK_VIEW:SUCCESS", "VIEW:SUCCESS", "UNMASK:SUCCESS", "VIEW:FAILED", "BULK_VIEW:FAILED", "BULK_VIEW:SUCCESS", "BULK_VIEW:SUCCESS");
        assertThat(l).allSatisfy(r -> assertThat(r).containsEntry("SCREEN_FUNCTION_CD", "DLV_SHIPMENT"));
        assertThat(l.get(3)).containsEntry("FAILURE_REASON_CD", "NO_PERMISSION").containsEntry("ADMIN_USER_ID", 22L);
        String orderNo = jdbc.queryForObject("SELECT o.ORDER_NO FROM DLV_SHIPMENT_REQUEST r JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID WHERE r.SHIPMENT_REQUEST_ID = 1", String.class);
        assertThat(l.get(1)).containsEntry("QUERY_CONDITION_CN", "order=" + orderNo);   // 출고 화면도 주문번호 (OC-382 A)
        assertThat(l.get(2)).containsEntry("QUERY_CONDITION_CN", "order=" + orderNo + ", groups=DELIVERY_ADDRESS,RECIPIENT_CONTACT");
    }

    @Test
    @DisplayName("창고 이동 조회도 담당 창고 범위: 담당이 아닌 관리자는 빈 목록 (AD-44 B, IM-313 A)")
    void transferReadScope() throws Exception {
        Login kim = login("md.kim", 7);   // MD는 (INV_STOCK, READ)를 가지나 창고 범위가 없다
        mvc.perform(kim.with(get("/api/admin/stock-transfers"))).andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(0));
        mvc.perform(kim.with(get("/api/admin/stock-exceptions"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    // ---------------------------------------------------------------- 도우미

    private static MockHttpServletRequestBuilder reason(MockHttpServletRequestBuilder b) {
        return b.header("X-Access-Reason", "CUSTOMER_INQUIRY");
    }

    private List<Map<String, Object>> logs() {
        return jdbc.queryForList("SELECT * FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ? AND ACCESS_TYPE_CD IN ('VIEW', 'BULK_VIEW', 'UNMASK')"
                + " ORDER BY PII_ACCESS_LOG_ID", maxLog);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login(String loginId, long adminId) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}")).andExpect(status().isNoContent());
        return l;
    }

    private static String phone(long id) {
        return String.format("0109000%04d", id);
    }

    private void restoreRows(String table, String pk, List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            List<String> cols = r.keySet().stream().filter(c -> !c.equals(pk)).toList();
            List<Object> args = new ArrayList<>();
            cols.forEach(c -> args.add(r.get(c)));
            args.add(r.get(pk));
            jdbc.update("UPDATE " + table + " SET " + cols.stream().map(c -> c + " = ?").collect(Collectors.joining(", ")) + " WHERE " + pk + " = ?", args.toArray());
        }
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }
}
