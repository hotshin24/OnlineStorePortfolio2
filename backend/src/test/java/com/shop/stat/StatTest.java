package com.shop.stat;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.stat.mapper.StatMapper;
import com.shop.stat.service.StatService;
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

import javax.sql.DataSource;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 통계·상품 판매 일 집계 (구현 결정 IM-212 A~IM-224 A, 통계 ST-5 A~ST-25 A, 상품 PC-334 A~PC-338 A).
 * 프로시저(V15)를 기준 일자를 주어 직접 부르고, 결과를 원천 행에서 따로 더한 값과 대조한다. 테스트 데이터의 주문·회원은 11월에 있어
 * 11-13~11-28 범위를 쓰고(테스트 데이터 통계 행은 11-10·12-09라 겹치지 않음), 끝나면 그 범위 통계 행·실행 행·작업 로그를 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, StatTest.Clocks.class})
class StatTest {

    @Test
    @DisplayName("홈 가입 전용 조회는 전체 회원 계산의 채널 합계와 같고 기간 경계를 지킨다")
    void summaryJoinsMatchMemberCalculation() {
        for (LocalDateTime until : List.of(FROM.atStartOfDay(), FROM.plusDays(1).atTime(12, 0), TO.plusDays(2).atStartOfDay())) {
            List<Map<String, Object>> full = mapper.calcMembers(FROM, TO, until);
            Map<Object, Long> expected = new HashMap<>();
            for (var row : full) expected.merge(row.get("STAT_DT"), ((Number) row.get("JOIN_CNT")).longValue(), Long::sum);
            Map<Object, Long> actual = new HashMap<>();
            for (var row : mapper.calcMemberJoins(FROM, TO, until)) actual.put(row.get("STAT_DT"), ((Number) row.get("JOIN_CNT")).longValue());
            expected.forEach((date, count) -> assertThat(actual.getOrDefault(date, 0L)).isEqualTo(count));
            assertThat(actual.keySet()).isSubsetOf(expected.keySet());
        }
    }

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String PW = "Shop!Pass2026";
    static final LocalDate FROM = LocalDate.of(2026, 11, 13), TO = LocalDate.of(2026, 11, 28);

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
    @Autowired DataSource ds;
    @Autowired MovableClock clock;
    @Autowired StatService stats;
    @Autowired StatMapper mapper;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxRun, maxAction, maxAccess, maxSession, maxCode;
    List<Map<String, Object>> savedAdmins;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxAccess = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 7");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_STAT_DAILY_SALES WHERE SALES_DT BETWEEN ? AND ?", FROM.minusDays(7), TO);
        jdbc.update("DELETE FROM SYS_STAT_DAILY_MEMBER WHERE STAT_DT BETWEEN ? AND ?", FROM.minusDays(7), TO);
        jdbc.update("DELETE FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT BETWEEN ? AND ?", FROM.minusDays(7), TO);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxAccess);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        for (Map<String, Object> r : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_LOGIN_AT = ?, LAST_AUTHENTICATION_FAILED_AT = ?,"
                            + " UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = ?",
                    r.get("PASSWORD_HASH"), r.get("MOBILE_PHONE_NUMBER_ENC"), r.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), r.get("LAST_LOGIN_AT"), r.get("LAST_AUTHENTICATION_FAILED_AT"),
                    r.get("UPDATED_BY_TYPE_CD"), r.get("UPDATED_BY"), r.get("UPDATED_AT"), r.get("ADMIN_USER_ID"));
    }

    // ---------------------------------------------------------------- 도우미

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    private void run(String proc, LocalDate base) {
        jdbc.update("CALL " + proc + "('SCHEDULED', NULL, ?, NULL)", base);
    }

    private List<Map<String, Object>> runs(String jobCd) {
        return jdbc.queryForList("SELECT r.* FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"
                + " WHERE j.JOB_CD = ? AND r.BATCH_RUN_ID > ? ORDER BY r.BATCH_RUN_ID", jobCd, maxRun);
    }

    private static LocalDateTime ts(Object v) {
        return v instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (LocalDateTime) v;
    }

    private static long n(Object v) {
        return v == null ? 0 : ((Number) v).longValue();
    }

    /** 원천을 따로 더한 일 매출: 키 (날짜|채널) → [결제 건수, 결제 금액, 환불 금액, 비회원 건수] */
    private Map<String, long[]> expectedSales(LocalDate from, LocalDate to) {
        Map<String, long[]> m = new HashMap<>();
        for (Map<String, Object> o : jdbc.queryForList("SELECT o.PAYMENT_COMPLETED_AT, o.SALES_CHANNEL_CD, o.GUEST_ORDER_YN, o.PAYMENT_AMT, o.DEPOSIT_USED_AMT, o.POINT_USED_AMT,"
                + " md.ORDER_TEST_ACCOUNT_YN FROM ORD_ORDER o LEFT JOIN ORD_MEMBER_ORDER_DETAIL md ON md.ORDER_ID = o.ORDER_ID WHERE o.PAYMENT_COMPLETED_AT IS NOT NULL")) {
            LocalDate d = ts(o.get("PAYMENT_COMPLETED_AT")).toLocalDate();
            if (d.isBefore(from) || d.isAfter(to) || "Y".equals(o.get("ORDER_TEST_ACCOUNT_YN"))) continue;
            long[] a = m.computeIfAbsent(d + "|" + o.get("SALES_CHANNEL_CD"), k -> new long[4]);
            a[0]++;
            a[1] += n(o.get("PAYMENT_AMT")) + n(o.get("DEPOSIT_USED_AMT")) + n(o.get("POINT_USED_AMT"));
            if ("Y".equals(o.get("GUEST_ORDER_YN"))) a[3]++;
        }
        for (Map<String, Object> r : jdbc.queryForList("SELECT r.COMPLETED_AT, r.REFUND_TOTAL_AMT, o.SALES_CHANNEL_CD, md.ORDER_TEST_ACCOUNT_YN FROM PAY_REFUND_REQUEST r"
                + " JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID LEFT JOIN ORD_MEMBER_ORDER_DETAIL md ON md.ORDER_ID = o.ORDER_ID"
                + " WHERE r.REFUND_REQUEST_STATUS_CD = 'COMPLETED' AND o.PAYMENT_COMPLETED_AT IS NOT NULL")) {
            LocalDate d = ts(r.get("COMPLETED_AT")).toLocalDate();
            if (d.isBefore(from) || d.isAfter(to) || "Y".equals(r.get("ORDER_TEST_ACCOUNT_YN"))) continue;
            m.computeIfAbsent(d + "|" + r.get("SALES_CHANNEL_CD"), k -> new long[4])[2] += n(r.get("REFUND_TOTAL_AMT"));
        }
        return m;
    }

    /** 원천을 따로 더한 상품 판매: 키 (날짜|SKU) → [주문 수량, 주문 금액, 취소 수량, 취소 금액] */
    private Map<String, long[]> expectedProducts(LocalDate from, LocalDate to) {
        Map<String, long[]> m = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList("SELECT o.PAYMENT_COMPLETED_AT, oi.SKU_ID, oi.ORDER_QTY, oi.UNIT_PRICE_AMT FROM ORD_ORDER o"
                + " JOIN ORD_ORDER_ITEM oi ON oi.ORDER_ID = o.ORDER_ID LEFT JOIN ORD_MEMBER_ORDER_DETAIL md ON md.ORDER_ID = o.ORDER_ID"
                + " WHERE o.PAYMENT_COMPLETED_AT IS NOT NULL AND COALESCE(md.ORDER_TEST_ACCOUNT_YN, 'N') = 'N'")) {
            LocalDate d = ts(r.get("PAYMENT_COMPLETED_AT")).toLocalDate();
            if (d.isBefore(from) || d.isAfter(to)) continue;
            long[] a = m.computeIfAbsent(d + "|" + r.get("SKU_ID"), k -> new long[6]);
            a[0] += n(r.get("ORDER_QTY"));
            a[1] += n(r.get("ORDER_QTY")) * n(r.get("UNIT_PRICE_AMT"));
        }
        for (Map<String, Object> r : jdbc.queryForList("SELECT e.CREATED_AT, e.EVENT_QTY, e.RELEASE_REASON_CD, oi.SKU_ID, oi.UNIT_PRICE_AMT, o.PAYMENT_COMPLETED_AT"
                + " FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID"
                + " JOIN ORD_ORDER_ITEM oi ON oi.ORDER_ITEM_ID = c.ORDER_ITEM_ID JOIN ORD_ORDER o ON o.ORDER_ID = oi.ORDER_ID"
                + " LEFT JOIN ORD_MEMBER_ORDER_DETAIL md ON md.ORDER_ID = o.ORDER_ID"
                + " WHERE e.STOCK_COMMITMENT_EVENT_TYPE_CD = 'RELEASE' AND COALESCE(md.ORDER_TEST_ACCOUNT_YN, 'N') = 'N'")) {
            if (!Set.of("OUT_OF_STOCK", "SUPPLY_UNAVAILABLE", "ORDER_CANCELED").contains(r.get("RELEASE_REASON_CD")) || r.get("PAYMENT_COMPLETED_AT") == null) continue;
            LocalDateTime at = ts(r.get("CREATED_AT"));
            if (at.isBefore(ts(r.get("PAYMENT_COMPLETED_AT")))) continue;
            LocalDate d = at.toLocalDate();
            if (d.isBefore(from) || d.isAfter(to)) continue;
            long[] a = m.computeIfAbsent(d + "|" + r.get("SKU_ID"), k -> new long[6]);
            a[2] += n(r.get("EVENT_QTY"));
            a[3] += n(r.get("EVENT_QTY")) * n(r.get("UNIT_PRICE_AMT"));
        }
        // 반품: 환불이 끝난 날, 수량은 재고 원장 (STB-111)
        for (Map<String, Object> r : jdbc.queryForList("SELECT r.COMPLETED_AT, r.REFUND_REQUEST_KEY_VAL AS K FROM PAY_REFUND_REQUEST r WHERE r.REFUND_REQUEST_KEY_VAL LIKE 'WITHDRAW:%' AND r.COMPLETED_AT IS NOT NULL")) {
            LocalDate d = ts(r.get("COMPLETED_AT")).toLocalDate();
            String[] key = ((String) r.get("K")).split(":");
            Map<String, Object> it = jdbc.queryForMap("SELECT SKU_ID, UNIT_PRICE_AMT FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", key[1]);
            long qty = jdbc.queryForObject("SELECT SUM(PHYSICAL_TOTAL_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL LIKE ?", Long.class, "WITHDRAW\\_RETURN:" + key[1] + ":" + key[2] + ":%");
            if (d.isBefore(from) || d.isAfter(to)) continue;
            long[] a = m.computeIfAbsent(d + "|" + it.get("SKU_ID"), x -> new long[6]);
            a[4] += qty;
            a[5] += qty * n(it.get("UNIT_PRICE_AMT"));
        }
        return m;
    }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("누락 계약: 7일 중 4일 삭제, 0건인 날, 상품 집계 누락과 늦은 회원 집계를 구분한다")
    void coverageMissingDatesAndLateMembers() {
        run("SYS_STAT_DAILY_AGGREGATE_RUN", TO);
        run("PRD_SALES_AGGREGATE_RUN", TO);
        LocalDate from = TO.minusDays(6);
        List<LocalDate> missing = from.datesUntil(from.plusDays(4)).toList();
        jdbc.update("DELETE FROM SYS_STAT_DAILY_SALES WHERE SALES_DT BETWEEN ? AND ?", from, from.plusDays(3));
        assertThat(stats.salesReport(from, TO, null).coverage().missingDates()).containsExactlyElementsOf(missing);
        assertThat(stats.salesReport(from, TO, "APP").coverage().missingDates()).containsExactlyElementsOf(missing);
        assertThat(stats.productsReport(from, TO, "STYLE", 100).coverage().missingDates()).containsExactlyElementsOf(missing);
        LocalDate zero = TO.minusDays(1);
        jdbc.update("UPDATE SYS_STAT_DAILY_SALES SET PAID_ORDER_CNT=0 WHERE SALES_DT=?", zero);
        jdbc.update("DELETE FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT=?", zero);
        assertThat(stats.productCoverage(zero, zero).missingDates()).isEmpty();
        jdbc.update("UPDATE SYS_STAT_DAILY_SALES SET PAID_ORDER_CNT=1 WHERE SALES_DT=? AND SALES_CHANNEL_CD='PC'", zero);
        assertThat(stats.productCoverage(zero, zero).missingDates()).containsExactly(zero);
        jdbc.update("UPDATE SYS_STAT_DAILY_MEMBER SET CREATED_AT=? WHERE STAT_DT=?", zero.plusDays(1).atStartOfDay(), zero);
        jdbc.update("UPDATE SYS_STAT_DAILY_MEMBER SET CREATED_AT=? WHERE STAT_DT=? AND JOIN_CHANNEL_CD='APP'", TO.plusDays(3).atStartOfDay(), zero);
        assertThat(stats.membersReport(zero, zero, "PC").lateDates()).containsExactly(new StatService.LateDate(zero, TO.plusDays(3)));
    }

    @Test
    @DisplayName("집계 프로시저: 일 매출·상품 판매·일 회원 행이 원천을 따로 더한 값과 같고, 채널마다 0 행이 있다")
    void aggregatesMatchSources() {
        for (LocalDate base : List.of(LocalDate.of(2026, 11, 20), TO)) {
            run("PRD_SALES_AGGREGATE_RUN", base);
            run("SYS_STAT_DAILY_AGGREGATE_RUN", base);
        }
        assertThat(runs(StatService.JOB_STAT)).extracting(r -> r.get("BATCH_RUN_STATUS_CD")).containsExactly("SUCCEEDED", "SUCCEEDED");
        assertThat(runs(StatService.JOB_PRD)).extracting(r -> r.get("BATCH_RUN_STATUS_CD")).containsExactly("SUCCEEDED", "SUCCEEDED");
        // 11-13 ~ 11-28 = 16일 × 채널 3
        List<Map<String, Object>> sales = jdbc.queryForList("SELECT * FROM SYS_STAT_DAILY_SALES WHERE SALES_DT BETWEEN ? AND ?", FROM, TO);
        assertThat(sales).hasSize(48);
        Map<String, long[]> exp = expectedSales(FROM, TO);
        assertThat(exp.values().stream().mapToLong(a -> a[0]).sum()).as("테스트 데이터에 결제 완료 주문이 있어야 시험이 뜻이 있다").isPositive();
        for (Map<String, Object> r : sales) {
            long[] e = exp.getOrDefault(r.get("SALES_DT") + "|" + r.get("SALES_CHANNEL_CD"), new long[4]);
            String k = r.get("SALES_DT") + " " + r.get("SALES_CHANNEL_CD");
            assertThat(n(r.get("PAID_ORDER_CNT"))).as(k).isEqualTo(e[0]);
            assertThat(n(r.get("PAID_AMT"))).as(k).isEqualTo(e[1]);
            assertThat(n(r.get("REFUND_TOTAL_AMT"))).as(k).isEqualTo(e[2]);
            assertThat(n(r.get("NET_SALES_AMT"))).as(k).isEqualTo(e[1] - e[2]);
            assertThat(n(r.get("GUEST_PAID_ORDER_CNT"))).as(k).isEqualTo(e[3]);
            assertThat(r.get("CREATED_BY")).isEqualTo("SYS_STAT_DAILY_AGGREGATE");
        }
        // 상품 판매 일 집계: 결제 완료 주문 상품과 결제 뒤 취소 해제 (IM-219 재확인 B)
        Map<String, long[]> pe = expectedProducts(FROM, TO);
        assertThat(pe.values().stream().mapToLong(x -> x[4]).sum()).as("테스트 데이터에 반품이 있어야 시험이 뜻이 있다").isPositive();
        Map<String, long[]> pa = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList("SELECT * FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT BETWEEN ? AND ?", FROM, TO))
            pa.put(r.get("SALES_DT") + "|" + r.get("SKU_ID"), new long[]{n(r.get("ORDER_QTY")), n(r.get("ORDER_AMT")), n(r.get("CANCELED_QTY")), n(r.get("CANCELED_AMT")), n(r.get("RETURNED_QTY")), n(r.get("RETURNED_AMT"))});
        assertThat(pa.keySet()).isEqualTo(pe.keySet());
        pe.forEach((k, v) -> assertThat(pa.get(k)).as(k).containsExactly(v));
        // 일 회원: 가입 수는 원천, 기준 일자 행의 상태별 수는 집계 시각의 회원 수
        List<Map<String, Object>> mem = jdbc.queryForList("SELECT * FROM SYS_STAT_DAILY_MEMBER WHERE STAT_DT BETWEEN ? AND ?", FROM, TO);
        assertThat(mem).hasSize(48);
        for (Map<String, Object> r : mem) {
            long join = jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID"
                    + " WHERE m.TEST_ACCOUNT_YN = 'N' AND DATE(m.JOINED_AT) = ? AND a.JOIN_CHANNEL_CD = ?", Long.class, r.get("STAT_DT"), r.get("JOIN_CHANNEL_CD"));
            long wd = jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID"
                    + " WHERE m.TEST_ACCOUNT_YN = 'N' AND DATE(m.WITHDRAWN_AT) = ? AND a.JOIN_CHANNEL_CD = ?", Long.class, r.get("STAT_DT"), r.get("JOIN_CHANNEL_CD"));
            assertThat(n(r.get("JOIN_CNT"))).isEqualTo(join);
            assertThat(n(r.get("WITHDRAWAL_CONFIRMED_CNT"))).isEqualTo(wd);
            long active = jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID"
                    + " WHERE m.TEST_ACCOUNT_YN = 'N' AND m.MEMBER_STATUS_CD = 'ACTIVE' AND a.JOIN_CHANNEL_CD = ?", Long.class, r.get("JOIN_CHANNEL_CD"));
            assertThat(n(r.get("ACTIVE_MEMBER_CNT"))).isEqualTo(active);
        }
        // 처음 만든 지난 날짜는 결과 요약에 남는다 (IM-218 A): 기준 일자 11-20의 실행은 11-13~11-19 7일
        String summary = (String) runs(StatService.JOB_STAT).get(0).get("RESULT_SUMMARY_JSON");
        List<String> dates = JsonPath.read(summary, "$.memberStateAsOfRunDates");
        assertThat(dates).hasSize(7).startsWith("2026-11-13");
    }

    @Test
    @DisplayName("다시 실행: 매출·상품은 같은 값으로 다시 넣고, 회원 상태별 수는 처음 값 그대로, 같은 기준 일자 두 번째 정기 실행은 건너뜀")
    void rerunIsIdempotent() {
        run("SYS_STAT_DAILY_AGGREGATE_RUN", TO);
        run("PRD_SALES_AGGREGATE_RUN", TO);
        String q = "SELECT SALES_DT, SALES_CHANNEL_CD, PAID_ORDER_CNT, PAID_AMT, REFUND_TOTAL_AMT, NET_SALES_AMT FROM SYS_STAT_DAILY_SALES WHERE SALES_DT BETWEEN ? AND ? ORDER BY 1, 2";
        String qp = "SELECT SALES_DT, SKU_ID, ORDER_QTY, ORDER_AMT, CANCELED_QTY, CANCELED_AMT, RETURNED_QTY, RETURNED_AMT FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT BETWEEN ? AND ? ORDER BY 1, 2";
        List<Map<String, Object>> first = jdbc.queryForList(q, TO.minusDays(7), TO), firstP = jdbc.queryForList(qp, TO.minusDays(7), TO);
        // 같은 기준 일자 정기 실행은 UK로 건너뜀 (BT-14 A)
        run("SYS_STAT_DAILY_AGGREGATE_RUN", TO);
        assertThat(runs(StatService.JOB_STAT)).extracting(r -> r.get("BATCH_RUN_STATUS_CD")).containsExactly("SUCCEEDED", "SKIPPED");
        // 실행 행을 지우고 다시 (수동 재실행 대신): 매출 같음, 회원 상태 수는 고치지 않음
        jdbc.update("UPDATE SYS_STAT_DAILY_MEMBER SET ACTIVE_MEMBER_CNT = 999, GRADE_ACTIVE_MEMBER_CNT_JSON = JSON_OBJECT('WELCOME', 999) WHERE STAT_DT = ? AND JOIN_CHANNEL_CD = 'PC'", TO.minusDays(3));
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        run("SYS_STAT_DAILY_AGGREGATE_RUN", TO);
        run("PRD_SALES_AGGREGATE_RUN", TO);
        assertThat(jdbc.queryForList(q, TO.minusDays(7), TO)).isEqualTo(first);
        assertThat(jdbc.queryForList(qp, TO.minusDays(7), TO)).isEqualTo(firstP);
        assertThat(jdbc.queryForObject("SELECT ACTIVE_MEMBER_CNT FROM SYS_STAT_DAILY_MEMBER WHERE STAT_DT = ? AND JOIN_CHANNEL_CD = 'PC'", Integer.class, TO.minusDays(3)))
                .isEqualTo(999);
        String summary = (String) runs(StatService.JOB_STAT).get(0).get("RESULT_SUMMARY_JSON");
        assertThat((List<?>) JsonPath.read(summary, "$.memberStateAsOfRunDates")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STAT_DAILY_MEMBER WHERE STAT_DT = ? AND UPDATED_BY = 'SYS_STAT_DAILY_AGGREGATE'", Integer.class, TO))
                .isEqualTo(3);
    }

    @Test
    @DisplayName("재집계 7일 경계 밖 저장 누락은 자동 소급하지 않고 과거 기준일 재실행으로 복구한다 (C42-007)")
    void historicalBaseDateRepairsOutsideRollingWindow() {
        LocalDate d = jdbc.queryForObject("SELECT DATE(MIN(o.PAYMENT_COMPLETED_AT)) FROM ORD_ORDER o"
                + " LEFT JOIN ORD_MEMBER_ORDER_DETAIL md ON md.ORDER_ID = o.ORDER_ID"
                + " WHERE o.PAYMENT_COMPLETED_AT >= ? AND o.PAYMENT_COMPLETED_AT < ?"
                + " AND COALESCE(md.ORDER_TEST_ACCOUNT_YN, 'N') = 'N'",
                LocalDate.class, FROM.atStartOfDay(), TO.minusDays(7).atStartOfDay());
        assertThat(d).isNotNull();
        run("SYS_STAT_DAILY_AGGREGATE_RUN", d.plusDays(7));
        run("PRD_SALES_AGGREGATE_RUN", d.plusDays(7));
        String sales = "SELECT SALES_CHANNEL_CD, PAID_ORDER_CNT, PAID_AMT, NET_SALES_AMT FROM SYS_STAT_DAILY_SALES WHERE SALES_DT = ? ORDER BY 1";
        String products = "SELECT SKU_ID, ORDER_QTY, ORDER_AMT, CANCELED_QTY, CANCELED_AMT, RETURNED_QTY, RETURNED_AMT FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT = ? ORDER BY 1";
        var expectedSales = jdbc.queryForList(sales, d);
        var expectedProducts = jdbc.queryForList(products, d);
        assertThat(expectedSales).hasSize(3);
        assertThat(expectedProducts).isNotEmpty();
        // 저장 집계만 누락시키고 원주문은 변경하지 않는다.
        jdbc.update("DELETE FROM SYS_STAT_DAILY_SALES WHERE SALES_DT = ?", d);
        jdbc.update("DELETE FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT = ?", d);
        run("SYS_STAT_DAILY_AGGREGATE_RUN", d.plusDays(8));
        run("PRD_SALES_AGGREGATE_RUN", d.plusDays(8));
        assertThat(jdbc.queryForList(sales, d)).isEmpty();
        assertThat(jdbc.queryForList(products, d)).isEmpty();
        assertThat(jdbc.queryForList(sales, d.plusDays(1))).hasSize(3);
        // 실행 이력이 없는 과거 기준일의 정식 수동 실행. 원래 실행 행은 지우지 않는다.
        jdbc.update("CALL SYS_STAT_DAILY_AGGREGATE_RUN('MANUAL', 7, ?, NULL)", d);
        jdbc.update("CALL PRD_SALES_AGGREGATE_RUN('MANUAL', 7, ?, NULL)", d);
        assertThat(jdbc.queryForList(sales, d)).isEqualTo(expectedSales);
        assertThat(jdbc.queryForList(products, d)).isEqualTo(expectedProducts);
        assertThat(runs(StatService.JOB_STAT)).extracting(r -> r.get("BATCH_RUN_STATUS_CD"))
                .containsExactly("SUCCEEDED", "SUCCEEDED", "SUCCEEDED");
        assertThat(runs(StatService.JOB_PRD)).extracting(r -> r.get("BATCH_RUN_STATUS_CD"))
                .containsExactly("SUCCEEDED", "SUCCEEDED", "SUCCEEDED");
    }

    @Test
    @DisplayName("테스트 계정은 매출·회원 계산에서 빠진다 (ST-25 A)")
    void testAccountsExcluded() {
        Map<String, Object> o = jdbc.queryForMap("SELECT o.ORDER_ID, o.PAYMENT_COMPLETED_AT, o.SALES_CHANNEL_CD FROM ORD_ORDER o"
                + " JOIN ORD_MEMBER_ORDER_DETAIL md ON md.ORDER_ID = o.ORDER_ID WHERE o.PAYMENT_COMPLETED_AT IS NOT NULL ORDER BY o.ORDER_ID LIMIT 1");
        LocalDate d = ts(o.get("PAYMENT_COMPLETED_AT")).toLocalDate();
        LocalDateTime until = d.plusDays(1).atStartOfDay();
        long before = paidCnt(d, until, (String) o.get("SALES_CHANNEL_CD"));
        jdbc.update("UPDATE ORD_MEMBER_ORDER_DETAIL SET ORDER_TEST_ACCOUNT_YN = 'Y' WHERE ORDER_ID = ?", o.get("ORDER_ID"));
        try {
            assertThat(paidCnt(d, until, (String) o.get("SALES_CHANNEL_CD"))).isEqualTo(before - 1);
        } finally {
            jdbc.update("UPDATE ORD_MEMBER_ORDER_DETAIL SET ORDER_TEST_ACCOUNT_YN = 'N' WHERE ORDER_ID = ?", o.get("ORDER_ID"));
        }
        Map<String, Object> m = jdbc.queryForMap("SELECT m.MEMBER_ID, m.JOINED_AT, a.JOIN_CHANNEL_CD FROM MBR_MEMBER m JOIN MBR_JOIN_ATTRIBUTION a ON a.MEMBER_ID = m.MEMBER_ID"
                + " WHERE m.TEST_ACCOUNT_YN = 'N' ORDER BY m.MEMBER_ID LIMIT 1");
        LocalDate jd = ts(m.get("JOINED_AT")).toLocalDate();
        long joins = joinCnt(jd, (String) m.get("JOIN_CHANNEL_CD"));
        assertThat(joins).isPositive();
        jdbc.update("UPDATE MBR_MEMBER SET TEST_ACCOUNT_YN = 'Y' WHERE MEMBER_ID = ?", m.get("MEMBER_ID"));
        try {
            assertThat(joinCnt(jd, (String) m.get("JOIN_CHANNEL_CD"))).isEqualTo(joins - 1);
        } finally {
            jdbc.update("UPDATE MBR_MEMBER SET TEST_ACCOUNT_YN = 'N' WHERE MEMBER_ID = ?", m.get("MEMBER_ID"));
        }
    }

    private long paidCnt(LocalDate d, LocalDateTime until, String ch) {
        return mapper.calcSales(d, d, until).stream().filter(r -> ch.equals(r.get("SALES_CHANNEL_CD"))).mapToLong(r -> n(r.get("PAID_ORDER_CNT"))).sum();
    }

    private long joinCnt(LocalDate d, String ch) {
        return mapper.calcMembers(d, d, d.plusDays(1).atStartOfDay()).stream().filter(r -> ch.equals(r.get("JOIN_CHANNEL_CD")))
                .mapToLong(r -> n(r.get("JOIN_CNT"))).sum();
    }

    @Test
    @DisplayName("오늘 숫자: 집계 전에는 계산 프로시저 값(live)을 붙이고, 그 값이 다음 날 집계한 행과 같다 (ST-6 A, IM-217 A)")
    void liveEqualsAggregate() {
        clock.set(TO.atTime(23, 59, 59, 999_999_000));
        List<Map<String, Object>> live = stats.sales(TO.minusDays(1), TO, null);
        assertThat(live).hasSize(6).allMatch(r -> Boolean.TRUE.equals(r.get("live")));   // 11-27도 아직 집계 전이라 계산
        List<Map<String, Object>> liveP = stats.products(TO.minusDays(1), TO, "SKU", 100);
        List<Map<String, Object>> liveM = stats.members(TO, TO, null);

        run("SYS_STAT_DAILY_AGGREGATE_RUN", TO);
        run("PRD_SALES_AGGREGATE_RUN", TO);
        clock.set(TO.plusDays(1).atTime(10, 0));
        List<Map<String, Object>> stored = stats.sales(TO.minusDays(1), TO.plusDays(1), null);
        assertThat(stored).hasSize(9);
        assertThat(stored.subList(0, 6)).allMatch(r -> Boolean.FALSE.equals(r.get("live")));
        assertThat(stored.subList(6, 9)).allMatch(r -> Boolean.TRUE.equals(r.get("live")));
        for (int i = 0; i < 6; i++) {
            Map<String, Object> a = new HashMap<>(live.get(i)), b = new HashMap<>(stored.get(i));
            a.remove("live");
            b.remove("live");
            assertThat(b).isEqualTo(a);
        }
        List<Map<String, Object>> storedP = stats.products(TO.minusDays(1), TO, "SKU", 100);
        assertThat(storedP).isEqualTo(liveP);
        List<Map<String, Object>> storedM = stats.members(TO, TO, null);
        for (int i = 0; i < 3; i++) assertThat(storedM.get(i).get("joinCnt")).isEqualTo(liveM.get(i).get("joinCnt"));
        // 기간 검사 (IM-222 A)
        assertThatThrownBy(() -> stats.sales(TO.minusDays(400), TO, null)).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).code()).isEqualTo(ErrorCode.STAT_PERIOD_INVALID);
        assertThatThrownBy(() -> stats.products(TO.minusDays(100), TO, "STYLE", 10)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> stats.sales(TO, TO.plusDays(5), null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> stats.sales(TO, TO, "KIOSK")).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("동시성: 같은 기준 일자 집계 두 개가 동시에 돌면 하나만 성공하고 행은 한 번만 들어간다 (GET_LOCK, BT-4 A)")
    void concurrentRunsOnlyOneSucceeds() throws Exception {
        LocalDate base = LocalDate.of(2026, 11, 20);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CyclicBarrier gate = new CyclicBarrier(2);
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < 2; i++)
            fs.add(ex.submit(() -> {
                try (Connection c = ds.getConnection(); CallableStatement s = c.prepareCall("{CALL PRD_SALES_AGGREGATE_RUN('SCHEDULED', NULL, ?, NULL)}")) {
                    s.setObject(1, base);
                    gate.await(10, TimeUnit.SECONDS);
                    s.execute();
                }
                return null;
            }));
        for (Future<?> f : fs) f.get(60, TimeUnit.SECONDS);
        ex.shutdown();
        assertThat(runs(StatService.JOB_PRD)).extracting(r -> r.get("BATCH_RUN_STATUS_CD")).containsExactlyInAnyOrder("SUCCEEDED", "SKIPPED");
        Map<String, long[]> pe = expectedProducts(base.minusDays(7), base);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT BETWEEN ? AND ?", Integer.class, base.minusDays(7), base))
                .isEqualTo(pe.size());
    }

    // ---------------------------------------------------------------- HTTP

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login7() throws Exception {
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = 7",
                passwords.encode(PW), cipher.encrypt("01090000007"));
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"md.kim\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"" + sms.lastCode("01090000007") + "\"}")).andExpect(status().isNoContent());
        return l;
    }

    @Test
    @DisplayName("HTTP: 권한별 요약 카드·조회·내려받기, 내려받기는 작업 로그 1행, 접속 기록에는 남기지 않음 (ST-32 B·ST-33 C·ST-37 A)")
    void http() throws Exception {
        Login l = login7();   // 관리자 7 = MD·결제 운영·고객 응대: 매출 조회·내려받기, 상품 조회·내려받기, 회원 조회만
        long accessBefore = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        String sum = mvc.perform(l.with(get("/api/admin/stats/summary"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat((Object) JsonPath.read(sum, "$.sales.today.paidOrderCnt")).isNotNull();
        assertThat((Object) JsonPath.read(sum, "$.members.today.joinCnt")).isNotNull();

        String body = mvc.perform(l.with(get("/api/admin/stats/sales").param("from", "2026-12-01").param("to", "2026-12-06")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        int rows = JsonPath.read(body, "$.rows.length()");
        assertThat((Object) JsonPath.read(body, "$.coverage.missingDates")).isInstanceOf(List.class);
        assertThat((Object) JsonPath.read(body, "$.lateDates")).isEqualTo(List.of());
        MvcResult x = mvc.perform(l.with(get("/api/admin/stats/sales/export").param("from", "2026-12-01").param("to", "2026-12-06")))
                .andExpect(status().isOk()).andReturn();
        assertThat(x.getResponse().getContentType()).startsWith("application/vnd.openxmlformats");
        assertThat(x.getResponse().getHeader("Content-Disposition")).contains("stat_sales_20261201_20261206.xlsx");
        byte[] file = x.getResponse().getContentAsByteArray();
        assertThat(new String(file, 0, 2)).isEqualTo("PK");
        List<Map<String, Object>> logs = jdbc.queryForList("SELECT * FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).get("ACTION_TYPE_CD")).isEqualTo("STAT_DOWNLOAD");
        assertThat(logs.get(0).get("SCREEN_FUNCTION_CD")).isEqualTo("SYS_STAT_SALES");
        assertThat(logs.get(0).get("TARGET_TABLE_NM")).isNull();
        assertThat((Integer) JsonPath.read(logs.get(0).get("REFERENCE_JSON").toString(), "$.rows")).isEqualTo(rows);

        mvc.perform(l.with(get("/api/admin/stats/products").param("from", "2026-11-13").param("to", "2026-11-28").param("groupBy", "BRAND")))
                .andExpect(status().isOk());
        mvc.perform(l.with(get("/api/admin/stats/members").param("from", "2026-12-01").param("to", "2026-12-06"))).andExpect(status().isOk());
        // 회원 내려받기 권한 없음, 기간 상한 넘음
        String denied = mvc.perform(l.with(get("/api/admin/stats/members/export").param("from", "2026-12-01").param("to", "2026-12-06")))
                .andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(denied, "$.code")).isEqualTo("ADMIN_PERMISSION_DENIED");
        String bad = mvc.perform(l.with(get("/api/admin/stats/sales").param("from", "2024-01-01").param("to", "2026-12-06")))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(bad, "$.code")).isEqualTo("STAT_PERIOD_INVALID");
        // 통계 화면 조회·내려받기는 개인정보 접속 기록에 남기지 않는다 (ST-37 A)
        assertThat(max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG")).isEqualTo(accessBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", Integer.class, maxAction)).isEqualTo(1);

        // 가입 유입 경로 (구현 IM-761 A): 회원 조회 권한으로 조회, 내려받기는 회원 내려받기 권한이 없어 403
        List<Map<String, Object>> joins = moveJoins();
        try {
        String attr = mvc.perform(l.with(get("/api/admin/stats/members/attribution").param("from", "2026-11-01").param("to", "2026-12-06")
                .param("groupBy", "SOURCE_MEDIUM"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat((List<?>) JsonPath.read(attr, "$[?(@.sourceNm == 'instagram' && @.mediumNm == 'paid_social')]")).hasSize(1);
        mvc.perform(l.with(get("/api/admin/stats/members/attribution/export").param("from", "2026-11-01").param("to", "2026-12-06")))
                .andExpect(status().isForbidden());
        } finally {
            restoreJoins(joins);
        }
    }

    // ---------------------------------------------------------------- 가입 유입 경로 (구현 IM-761 A·IM-762 A)

    /** 테스트 데이터 회원 1·2·3(가입 직전 UTM instagram, 유입 도메인 search.naver.com, 둘 다 없음)의 가입 시각을 조회 기간 안(11-20)으로 옮긴다. 원래 값을 돌려준다 */
    private List<Map<String, Object>> moveJoins() {
        List<Map<String, Object>> saved = jdbc.queryForList("SELECT MEMBER_ID, JOINED_AT FROM MBR_MEMBER WHERE MEMBER_ID IN (1, 2, 3)");
        jdbc.update("UPDATE MBR_MEMBER SET JOINED_AT = '2026-11-20 10:00:00' WHERE MEMBER_ID IN (1, 2, 3)");
        return saved;
    }

    private void restoreJoins(List<Map<String, Object>> saved) {
        for (Map<String, Object> r : saved) jdbc.update("UPDATE MBR_MEMBER SET JOINED_AT = ? WHERE MEMBER_ID = ?", r.get("JOINED_AT"), r.get("MEMBER_ID"));
    }

    /** 원천 행을 Java에서 따로 묶은 가입 직전 출처별 가입 수 (UTM 출처 → 유입 도메인 (referral) → (direct)) */
    private Map<String, Long> expectedSources(LocalDate from, LocalDate to) {
        Map<String, Long> out = new TreeMap<>();
        for (Map<String, Object> r : jdbc.queryForList("SELECT a.JOIN_UTM_SOURCE_VAL, a.REFERRER_DOMAIN_VAL FROM MBR_JOIN_ATTRIBUTION a"
                + " JOIN MBR_MEMBER m ON m.MEMBER_ID = a.MEMBER_ID WHERE m.TEST_ACCOUNT_YN = 'N' AND DATE(m.JOINED_AT) BETWEEN ? AND ?", from, to)) {
            Object src = r.get("JOIN_UTM_SOURCE_VAL"), ref = r.get("REFERRER_DOMAIN_VAL");
            out.merge(src != null ? src.toString() : ref != null ? ref + " (referral)" : "(direct)", 1L, Long::sum);
        }
        return out;
    }

    private static Map<String, Long> bySource(List<Map<String, Object>> rows) {
        Map<String, Long> out = new TreeMap<>();
        for (Map<String, Object> r : rows) out.merge((String) r.get("sourceNm"), n(r.get("joinCnt")), Long::sum);
        return out;
    }

    @Test
    @DisplayName("유입 경로: 출처·출처×매체·캠페인 묶음이 원천 행과 같고, UTM이 없으면 유입 도메인 (referral)·(direct), 테스트 계정 제외, 3개월 상한 (IM-761 A·IM-762 A)")
    void attribution() {
        List<Map<String, Object>> joins = moveJoins();
        try {
            attributionChecks();
        } finally {
            restoreJoins(joins);
        }
    }

    private void attributionChecks() {
        LocalDate from = LocalDate.of(2026, 11, 1), to = LocalDate.of(2026, 12, 6);
        Map<String, Long> expected = expectedSources(from, to);
        assertThat(expected).containsKeys("instagram", "search.naver.com (referral)", "(direct)");   // 테스트 데이터 회원 1·2·3
        List<Map<String, Object>> src = stats.attribution(from, to, null, null);
        assertThat(bySource(src)).isEqualTo(expected);
        assertThat(src.get(0).get("mediumNm")).isNull();   // 출처만 묶으면 매체 칸 없음
        long total = expected.values().stream().mapToLong(Long::longValue).sum();
        assertThat(src.stream().mapToDouble(r -> ((java.math.BigDecimal) r.get("joinRt")).doubleValue()).sum()).isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.5));
        Map<String, Object> insta = src.stream().filter(r -> "instagram".equals(r.get("sourceNm"))).findFirst().orElseThrow();
        assertThat(insta.get("joinRt")).isEqualTo(java.math.BigDecimal.valueOf(n(insta.get("joinCnt")) * 100.0 / total).setScale(1, java.math.RoundingMode.HALF_UP));

        // 출처 × 매체: UTM이 있으면 매체 값, 유입 도메인만 있으면 referral, 둘 다 없으면 (none)
        List<Map<String, Object>> sm = stats.attribution(from, to, "JOIN", "SOURCE_MEDIUM");
        assertThat(bySource(sm)).isEqualTo(expected);
        assertThat(sm).anyMatch(r -> "instagram".equals(r.get("sourceNm")) && "paid_social".equals(r.get("mediumNm")));
        assertThat(sm).anyMatch(r -> "search.naver.com (referral)".equals(r.get("sourceNm")) && "referral".equals(r.get("mediumNm")));
        assertThat(sm).anyMatch(r -> "(direct)".equals(r.get("sourceNm")) && "(none)".equals(r.get("mediumNm")));
        assertThat(stats.attribution(from, to, "JOIN", "CAMPAIGN")).anyMatch(r -> "instagram".equals(r.get("sourceNm")) && "24ss_launch".equals(r.get("campaignNm")));

        // 첫 방문 기준: 첫 방문 UTM만 보고 유입 도메인은 쓰지 않는다
        jdbc.update("UPDATE MBR_JOIN_ATTRIBUTION SET FIRST_VISIT_UTM_SOURCE_VAL = 'naver', FIRST_VISIT_UTM_MEDIUM_VAL = 'cpc' WHERE MEMBER_ID = 2");
        try {
            List<Map<String, Object>> fv = stats.attribution(from, to, "FIRST_VISIT", "SOURCE_MEDIUM");
            assertThat(fv).anyMatch(r -> "naver".equals(r.get("sourceNm")) && "cpc".equals(r.get("mediumNm")));
            assertThat(fv).noneMatch(r -> r.get("sourceNm").toString().endsWith("(referral)"));
            assertThat(fv.stream().mapToLong(r -> n(r.get("joinCnt"))).sum()).isEqualTo(total);
        } finally {
            jdbc.update("UPDATE MBR_JOIN_ATTRIBUTION SET FIRST_VISIT_UTM_SOURCE_VAL = NULL, FIRST_VISIT_UTM_MEDIUM_VAL = NULL WHERE MEMBER_ID = 2");
        }

        // 테스트 계정은 세지 않는다
        jdbc.update("UPDATE MBR_MEMBER SET TEST_ACCOUNT_YN = 'Y' WHERE MEMBER_ID = 1");
        try {
            assertThat(bySource(stats.attribution(from, to, null, null)).getOrDefault("instagram", 0L)).isEqualTo(expected.get("instagram") - 1);
        } finally {
            jdbc.update("UPDATE MBR_MEMBER SET TEST_ACCOUNT_YN = 'N' WHERE MEMBER_ID = 1");
        }

        // 기간: 정책값 STAT_UTM_QUERY_MAX_PERIOD 3개월까지 (09-07~12-06은 됨, 09-06부터는 넘음), 기준·묶음 값 검사
        assertThat(stats.attribution(LocalDate.of(2026, 9, 7), to, null, null)).isNotNull();
        assertThatThrownBy(() -> stats.attribution(LocalDate.of(2026, 9, 6), to, null, null))
                .isInstanceOf(BusinessException.class).satisfies(x -> assertThat(((BusinessException) x).code()).isEqualTo(ErrorCode.STAT_PERIOD_INVALID));
        assertThatThrownBy(() -> stats.attribution(from, to, "LAST_CLICK", null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> stats.attribution(from, to, null, "MEDIUM")).isInstanceOf(BusinessException.class);

        // 내려받기: 작업 로그 STAT_DOWNLOAD 1행 (회원 통계 화면)
        StatService.Export e = stats.exportAttribution(7, from, to, "JOIN", "SOURCE", "127.0.0.1");
        assertThat(e.fileName()).isEqualTo("stat_attribution_20261101_20261206.xlsx");
        assertThat(new String(e.body(), 0, 2)).isEqualTo("PK");
        Map<String, Object> log = jdbc.queryForMap("SELECT * FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        assertThat(log.get("SCREEN_FUNCTION_CD")).isEqualTo("SYS_STAT_MEMBER");
        assertThat((String) JsonPath.read(log.get("REFERENCE_JSON").toString(), "$.basis")).isEqualTo("JOIN");
    }
}
