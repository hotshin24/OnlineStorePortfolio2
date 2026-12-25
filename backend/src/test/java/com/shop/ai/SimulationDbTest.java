package com.shop.ai;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.service.AdminSessionService;
import com.shop.ai.agent.SimulationTools;
import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiSubjects;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate;
import com.shop.ai.tool.AiToolGate.Denial;
import com.shop.ai.tool.AiToolGate.Outcome;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.member.service.MemberGuard;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.stat.service.SalesSimulation.Assumption;
import com.shop.stat.service.SimulationService;
import com.shop.stat.service.SimulationService.Scenario;
import com.shop.stat.service.SimulationService.View;
import com.shop.stat.service.StatService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 할인 시뮬레이터를 실제 DB로 (AI-206 A). 시각 2026-12-06 12:00 고정, 실적은 어제까지 28일(11-08~12-05)이라 테스트 데이터의 11-10 상품 판매가 들어간다. 11-21~11-28은 집계 프로시저로 실제 주문을 집계한다.
 * 관리자 1 = 최고 관리자, 7 = MD(브랜드 1·2, 창고 담당 없음), 12 = MD(브랜드 3), 21 = 이천 물류(통계 권한 없음).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiToolDbTest.FixedClock.class})
class SimulationDbTest {

    private static final LocalDateTime NOW = AiToolDbTest.NOW;
    private static final LocalDate FROM = LocalDate.of(2026, 11, 8), TO = LocalDate.of(2026, 12, 5);
    private static final String COAT = "MW26FWCT001", PW = "Shop!Pass2026";
    private static final List<Assumption> ONE = List.of(new Assumption(20, 30));

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tx;
    @Autowired AdminAuthorization authz;
    @Autowired AdminSessionService sessions;
    @Autowired MemberGuard members;
    @Autowired SimulationService simulation;
    @Autowired StatService stats;
    @Autowired Clock clock;
    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired FakeNotificationVendorClient sms;

    long maxSession, maxCode, maxSend, maxAccess, maxRun;
    Map<String, Object> admin7;

    @BeforeEach
    void save() {
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxAccess = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        for (String p : List.of("SYS_STAT_DAILY_AGGREGATE_RUN", "PRD_SALES_AGGREGATE_RUN")) jdbc.update("CALL " + p + "('SCHEDULED', NULL, '2026-11-28', NULL)");
        admin7 = jdbc.queryForMap("SELECT PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, PASSWORD_CHANGED_AT, LAST_LOGIN_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 7");
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID IN (1, 7, 12, 21)", NOW.minusDays(1));
    }

    @AfterEach
    void restore() {
        for (String t : List.of("SYS_STAT_DAILY_SALES WHERE SALES_DT", "PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT", "SYS_STAT_DAILY_MEMBER WHERE STAT_DT")) jdbc.update("DELETE FROM " + t + " BETWEEN '2026-11-21' AND '2026-11-28'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSend);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxAccess);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, PASSWORD_CHANGED_AT = ?, LAST_LOGIN_AT = ? WHERE ADMIN_USER_ID = 7",
                admin7.get("PASSWORD_HASH"), admin7.get("MOBILE_PHONE_NUMBER_ENC"), admin7.get("PASSWORD_CHANGED_AT"), admin7.get("LAST_LOGIN_AT"));
    }

    private long max(String col, String table) { return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class); }

    private long sql(String q, Object... a) { return ((Number) jdbc.queryForObject(q, Object.class, a)).longValue(); }

    @Test
    @DisplayName("상품: 실적은 집계 행과, 기준값은 지금 판매가로 다시 곱한 값과, 재고는 사용 중인 창고의 합계와 같다")
    void productMatchesTables() {
        View v = simulation.product(1, COAT, null, null, ONE, null);
        assertThat(v.from()).isEqualTo(FROM);
        assertThat(v.to()).isEqualTo(TO);
        assertThat(v.days()).isEqualTo(28);
        String sold = " FROM PRD_SKU_SALES_DAILY_STAT d JOIN PRD_STYLE s ON s.STYLE_ID = d.STYLE_ID WHERE s.STYLE_NO = ? AND d.SALES_DT BETWEEN ? AND ?";
        assertThat(v.actual().soldQty()).isPositive().isEqualTo(sql("SELECT SUM(d.ORDER_QTY)" + sold, COAT, FROM, TO));
        assertThat(v.actual().productSalesAmt()).isEqualTo(sql("SELECT SUM(d.ORDER_AMT)" + sold, COAT, FROM, TO));
        String selling = " JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID AND s.STYLE_NO = ?"
                + " WHERE s.SALE_STATUS_CD = 'ON_SALE' AND c.SALE_STATUS_CD = 'ON_SALE' AND k.SALE_STATUS_CD = 'ON_SALE'";
        long base = sql("SELECT SUM(d.ORDER_QTY * (COALESCE(c.CURRENT_SALE_PRICE_AMT, s.CURRENT_SALE_PRICE_AMT) + k.EXTRA_PRICE_AMT)) FROM PRD_SKU_SALES_DAILY_STAT d JOIN PRD_SKU k ON k.SKU_ID = d.SKU_ID"
                + selling + " AND d.SALES_DT BETWEEN ? AND ?", COAT, FROM, TO);
        assertThat(v.base().amt()).isEqualTo(base);
        assertThat(v.actual().orderableQty()).isEqualTo(sql("SELECT SUM(st.GENERAL_ORDERABLE_QTY) FROM INV_STOCK st JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID = st.WAREHOUSE_ID AND w.USE_YN = 'Y'"
                + " JOIN PRD_SKU k ON k.SKU_ID = st.SKU_ID" + selling, COAT));
        assertThat(v.actual().listPriceAmt()).isEqualTo(sql("SELECT LIST_PRICE_AMT FROM PRD_STYLE WHERE STYLE_NO = ?", COAT));
        Scenario s = v.scenarios().getFirst();
        // 추가 금액이 붙은 사이즈는 팔리지 않았으므로 기준값 × 0.8 × 1.3
        assertThat(s.projectedAmt()).isEqualTo(BigDecimal.valueOf(base).multiply(new BigDecimal("1.04")).setScale(0, java.math.RoundingMode.HALF_UP).longValue());
        assertThat(s.diffAmt()).isEqualTo(s.projectedAmt() - base);
        assertThat(s.breakEvenRt()).isEqualByComparingTo("25");
        assertThat(v.sizes()).extracting(SimulationService.SizeRow::soldQty).anyMatch(q -> q > 0);
        // 가격 결재의 사실도 같은 표를 읽는다. 권한이 없는 값은 0이 아니라 비어 있다
        assertThat(List.of(simulation.factsVisible(1), simulation.factsVisible(7))).containsOnly(true);
        for (long id : List.of(1L, 7L, 21L)) { SimulationService.Facts x = simulation.facts(id, COAT); assertThat(simulation.factsVisible(id)).as("관리자 " + id).isEqualTo(x.soldQty() != null || x.orderableQty() != null); }
        SimulationService.Facts f = simulation.facts(1, COAT), md = simulation.facts(7, COAT), none = simulation.facts(21, COAT);
        assertThat(f.from()).isEqualTo(LocalDate.of(2026, 11, 6));
        assertThat(f.soldQty()).isEqualTo(v.actual().soldQty()).isEqualTo(md.soldQty());
        assertThat(f.orderableQty()).isNotNull();
        assertThat(md.orderableQty()).isNull();
        assertThat(none.soldQty()).isNull();
        assertThat(none.orderableQty()).isNull();
        assertThat(simulation.facts(1, "MW26FWZZ999")).isNull();
        // 작업 성공 기록이 없는 날은 확인하지 못한 날이라고 말한다
        assertThat(String.join(" ", v.notes())).contains("확인하지 못한 날이");
        assertThat(simulation.product(1, "MW26FWZZ999", null, null, ONE, null)).isNull();
    }

    @Test
    @DisplayName("전체 매출: 통계 행의 합계와 같고, 집계가 없는 날의 수를 말한다")
    void salesMatchesTables() {
        View v = simulation.sales(null, null, ONE, 40);
        String t = " FROM SYS_STAT_DAILY_SALES WHERE SALES_DT BETWEEN ? AND ?";
        assertThat(v.actual().soldQty()).isPositive().isEqualTo(sql("SELECT SUM(PAID_ITEM_QTY)" + t, FROM, TO));
        assertThat(v.actual().productSalesAmt()).isEqualTo(v.base().amt()).isEqualTo(sql("SELECT SUM(PRODUCT_SALES_AMT)" + t, FROM, TO));
        assertThat(v.actual().netSalesAmt()).isEqualTo(sql("SELECT SUM(NET_SALES_AMT)" + t, FROM, TO));
        assertThat((long) v.actual().missingDays()).isEqualTo(28 - 8 - 1);   // 집계한 8일과, 아직 집계 전이라 원천에서 바로 센 어제
        assertThat(String.join(" ", v.notes())).contains("매출 집계가 없는 날이 " + v.actual().missingDays() + "일");
        assertThat(v.base().afterCostAmt()).isNotNull();
    }

    @Test
    @DisplayName("상품 집계의 확인: 매출 집계의 상품 금액과 날마다 같은 날만 확인된 날이다. 상품 줄이 빠지거나 매출 집계가 없으면 확인하지 못한 날이다")
    void unconfirmedProductDays() {
        LocalDate a = LocalDate.of(2026, 11, 21), b = LocalDate.of(2026, 11, 28);
        assertThat(stats.unconfirmedProductDays(a, b)).isZero();
        assertThat(stats.unconfirmedProductDays(a.minusDays(2), b)).isEqualTo(2);
        LocalDate sold = jdbc.queryForObject("SELECT MAX(SALES_DT) FROM PRD_SKU_SALES_DAILY_STAT WHERE ORDER_QTY > 0 AND SALES_DT BETWEEN ? AND ?", LocalDate.class, a, b);
        assertThat(sold).isNotNull();
        jdbc.update("DELETE FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT = ?", sold);
        assertThat(stats.unconfirmedProductDays(a, b)).isEqualTo(1);
    }

    @Test
    @DisplayName("보이는 칸: 창고 담당이 없으면 재고와 소진일이, 담당 브랜드가 아니면 정가와 한도가 비고 까닭을 적는다")
    void scopes() {
        View all = simulation.product(1, COAT, null, null, ONE, null), md = simulation.product(7, COAT, null, null, ONE, null), other = simulation.product(12, COAT, null, null, ONE, null);
        assertThat(all.actual().discountLimitRt()).isNotNull();
        // 날마다의 판매: 기간의 날이 빠짐없이 있고 합이 기간의 합과 같다
        assertThat(all.daily()).hasSize((int) all.days()).extracting(SimulationService.Day::date).isSorted().startsWith(all.from()).endsWith(all.to());
        assertThat(all.daily().stream().mapToLong(SimulationService.Day::soldQty).sum()).isEqualTo(all.actual().soldQty());
        assertThat(all.daily().stream().mapToLong(SimulationService.Day::salesAmt).sum()).isEqualTo(all.actual().productSalesAmt());
        assertThat(all.scenarios().getFirst().stockLimitedAmt()).isNotNull();
        for (View v : List.of(md, other)) {
            assertThat(v.actual().orderableQty()).isNull();
            assertThat(v.scenarios().getFirst().stockLimitedAmt()).isNull();
            assertThat(v.scenarios().getFirst().firstSoldOut()).isNull();
            assertThat(v.scenarios().getFirst().sellOut()).isNotEmpty().allSatisfy(x -> assertThat(List.of(x.qty() == null, x.amt() == null)).containsOnly(true));
            assertThat(v.sizes()).extracting(SimulationService.SizeRow::orderableQty).containsOnlyNulls();
            assertThat(String.join(" ", v.notes())).contains("재고와 소진일은 보이지 않습니다");
            assertThat(v.scenarios().getFirst().projectedAmt()).isEqualTo(all.scenarios().getFirst().projectedAmt());
        }
        assertThat(md.actual().listPriceAmt()).isEqualTo(all.actual().listPriceAmt());
        assertThat(other.actual().listPriceAmt()).isNull();
        assertThat(other.actual().discountLimitRt()).isNull();
        assertThat(other.scenarios().getFirst().prices()).allMatch(p -> p.overLimit() == null && p.fromListPriceRt() == null);
        assertThat(String.join(" ", other.notes())).contains("결재가 필요한지는 알 수 없습니다");
    }

    // ---------------------------------------------------------------- AI 도구

    private Outcome call(long adminId, String name, Object... kv) {
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'ADMIN', ?)", adminId, NOW.minusHours(1), NOW.plusHours(8), NOW.minusMinutes(5), NOW.minusHours(1), adminId);
        AiSubject.Admin who = new AiSubject.Admin(adminId, max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION"));
        AiEngineLimits l = new AiEngineLimits(new AiEngineLimits.Lane(2, 2), new AiEngineLimits.Lane(1, 1), 2, 1, Duration.ofMillis(500), Duration.ofSeconds(5), Duration.ofSeconds(2), false);
        AiToolGate gate = new AiToolGate(new AiCallPermits(l, tx), authz, new AiSubjects(sessions, members, clock), clock);
        Map<String, AiTool> tools = AiToolGate.index(new SimulationTools(simulation).all());
        Map<String, Object> a = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) a.put((String) kv[i], kv[i + 1]);
        return ActorContext.callAs(who.actor(), () -> {
            try { return gate.call(who, tools, name, a); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        });
    }

    private String footprint() {
        StringBuilder b = new StringBuilder();
        for (String t : List.of("PRD_STYLE", "PRD_STYLE_COLOR", "PRD_SKU", "PRD_PRICE_HIST", "PRD_PRICE_CHANGE_REQUEST", "PRD_SKU_SALES_DAILY_STAT", "SYS_STAT_DAILY_SALES", "INV_STOCK", "SYS_ADMIN_ACTION_LOG",
                "SYS_PII_ACCESS_LOG")) b.append(jdbc.queryForMap("CHECKSUM TABLE " + t).get("Checksum")).append(',');
        return b.toString();
    }

    @Test
    @DisplayName("AI 도구: 화면과 같은 값이고, 통계 권한이 없으면 거절하고, 없는 품번은 0건이고, 자료를 바꾸지 않는다")
    void tools() {
        String before = footprint();
        Scenario p = simulation.product(1, COAT, null, null, ONE, null).scenarios().getFirst(), t = simulation.sales(null, null, ONE, null).scenarios().getFirst();
        Outcome product = call(1, "simulate_product", "styleNo", COAT, "discountRt", 20, "qtyChangeRt", 30), sales = call(1, "simulate_sales", "discountRt", 20, "qtyChangeRt", 30);
        assertThat(product.denial()).isNull();
        assertThat(sales.denial()).isNull();
        assertThat(product.rows().getFirst()).containsEntry("projectedSalesAmt", p.projectedAmt()).containsEntry("stockLimitedAmt", p.stockLimitedAmt());
        assertThat(sales.rows().getFirst()).containsEntry("projectedSalesAmt", t.projectedAmt()).containsEntry("stockLimitedAmt", null);
        assertThat(call(12, "simulate_product", "styleNo", COAT, "discountRt", 20, "qtyChangeRt", 30).summary()).containsEntry("listPrice", null).containsEntry("orderableQty", null);
        Outcome none = call(1, "simulate_product", "styleNo", "MW26FWZZ999", "discountRt", 20, "qtyChangeRt", 30);
        assertThat(none.denial()).isNull();
        assertThat(none.rows()).isEmpty();
        for (String n : List.of("simulate_sales", "simulate_product")) assertThat(call(21, n, "styleNo", COAT, "discountRt", 20, "qtyChangeRt", 30).denial()).as(n).isIn(Denial.PERMISSION, Denial.ARGUMENT);
        assertThat(call(21, "simulate_sales", "discountRt", 20, "qtyChangeRt", 30).denial()).isEqualTo(Denial.PERMISSION);
        assertThat(call(1, "simulate_sales", "discountRt", 95, "qtyChangeRt", 30).denial()).isEqualTo(Denial.ARGUMENT);
        assertThat(call(1, "simulate_sales", "discountRt", 20).denial()).isEqualTo(Denial.ARGUMENT);
        assertThat(call(1, "simulate_sales", "discountRt", 20, "qtyChangeRt", 30, "to", "2026-12-06").denial()).isEqualTo(Denial.ARGUMENT);
        assertThat(footprint()).isEqualTo(before);
    }

    // ---------------------------------------------------------------- HTTP

    private MvcResult http(Cookie session, String path, String... params) throws Exception {
        var r = get(path);
        if (session != null) r.cookie(session);
        for (int i = 0; i < params.length; i += 2) r.param(params[i], params[i + 1]);
        return mvc.perform(r).andReturn();
    }

    @Test
    @DisplayName("HTTP: 서비스와 같은 값, 로그인 없음 401, 권한 없음 403, 없는 품번 404, 틀린 가정과 오늘은 400")
    void http() throws Exception {
        String sales = "/api/admin/stats/sales/simulation", product = "/api/admin/stats/products/" + COAT + "/simulation";
        assertThat(http(null, sales, "scenarios", "20:30").getResponse().getStatus()).isEqualTo(401);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = 7", passwords.encode(PW), cipher.encrypt("01090000007"));
        MvcResult in = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"loginId\": \"md.kim\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(in.getResponse().getStatus()).as(in.getResponse().getContentAsString()).isEqualTo(200);
        Cookie s = in.getResponse().getCookie("SHOP_ADMIN_SESSION"), csrf = in.getResponse().getCookie("SHOP_ADMIN_CSRF");
        assertThat(mvc.perform(post("/api/admin/auth/mfa").cookie(s, csrf).header("X-CSRF-Token", csrf.getValue()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"" + sms.lastCode("01090000007") + "\"}")).andReturn().getResponse().getStatus()).isEqualTo(204);

        MvcResult ok = http(s, product, "scenarios", "20:30,30:50,0:-10", "costRt", "40");
        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
        String body = ok.getResponse().getContentAsString(StandardCharsets.UTF_8);
        View v = simulation.product(7, COAT, null, null, List.of(new Assumption(20, 30), new Assumption(30, 50), new Assumption(0, -10)), 40);
        assertThat(((Number) JsonPath.read(body, "$.base.amt")).longValue()).isEqualTo(v.base().amt());
        for (int i = 0; i < 3; i++) assertThat(((Number) JsonPath.read(body, "$.scenarios[" + i + "].projectedAmt")).longValue()).isEqualTo(v.scenarios().get(i).projectedAmt());
        assertThat((String) JsonPath.read(body, "$.from")).isEqualTo("2026-11-08");
        assertThat(http(s, sales, "scenarios", "20:30").getResponse().getStatus()).isEqualTo(200);

        MvcResult none = http(s, "/api/admin/stats/products/MW26FWZZ999/simulation", "scenarios", "20:30");
        assertThat(none.getResponse().getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(none.getResponse().getContentAsString(), "$.code")).isEqualTo("STYLE_NOT_FOUND");
        for (String bad : List.of("", "20", "20:30,", "91:0", "20:-91", "20:501", "20.5:30", "20:30,20:30,20:30,20:30", "a:b")) assertThat(http(s, sales, "scenarios", bad).getResponse().getStatus()).as(bad).isEqualTo(400);
        assertThat(http(s, sales).getResponse().getStatus()).isEqualTo(400);
        assertThat(http(s, sales, "scenarios", "20:30", "to", "2026-12-06").getResponse().getStatus()).isEqualTo(400);
        assertThat(http(s, sales, "scenarios", "20:30", "costRt", "100").getResponse().getStatus()).isEqualTo(400);

        // 같은 로그인에서 통계 권한만 거두면 403
        jdbc.update("UPDATE SYS_ADMIN_USER_ROLE SET VALID_TO_AT = ? WHERE ADMIN_USER_ID = 7 AND VALID_TO_AT IS NULL AND REVOKED_AT IS NULL", NOW.minusHours(1));
        try {
            assertThat(http(s, sales, "scenarios", "20:30").getResponse().getStatus()).isEqualTo(403);
            assertThat(http(s, product, "scenarios", "20:30").getResponse().getStatus()).isEqualTo(403);
        } finally {
            jdbc.update("UPDATE SYS_ADMIN_USER_ROLE SET VALID_TO_AT = NULL WHERE ADMIN_USER_ID = 7 AND VALID_TO_AT = ?", NOW.minusHours(1));
        }
    }
}
