package com.shop.ai;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.service.AdminSessionService;
import com.shop.ai.agent.AdReviewChecks;
import com.shop.ai.agent.PriceTools;
import com.shop.ai.agent.SizeTools;
import com.shop.ai.agent.StatTools;
import com.shop.ai.agent.StyleTools;
import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiSubjects;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate;
import com.shop.ai.tool.AiToolGate.Denial;
import com.shop.ai.tool.AiToolGate.Outcome;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.common.web.SalesChannel;
import com.shop.member.service.MemberGuard;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.ProductQueryService;
import com.shop.product.service.StyleAdminService;
import com.shop.stat.StatProperties;
import com.shop.stat.service.StatService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 업무 도구 14개를 실제 DB와 관문으로 (작업 경계 6장: 권한, 담당 브랜드, 개인정보 칸, 화면과 같은 값, 자료를 바꾸지 않음). 연결 풀 1개, 시각 2026-12-06 12:00 고정.
 * 관리자 1 = 최고 관리자, 7 = MD(브랜드 1·2), 12 = MD(브랜드 3), 21 = 이천 물류.
 */
@SpringBootTest(properties = {"spring.datasource.hikari.maximum-pool-size=1", "spring.datasource.hikari.connection-timeout=2000"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiToolDbTest.FixedClock.class})
class AiBusinessToolDbTest {

    private static final LocalDateTime NOW = AiToolDbTest.NOW;
    private static final String COAT = "MW26FWCT001", KNIT = "MW26FWKN002";

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tx;
    @Autowired AdminAuthorization authz;
    @Autowired AdminSessionService sessions;
    @Autowired MemberGuard members;
    @Autowired StatService stats;
    @Autowired StatProperties props;
    @Autowired PriceChangeService prices;
    @Autowired StyleAdminService styles;
    @Autowired ProductQueryService products;
    @Autowired CodeCache codes;
    @Autowired Clock clock;
    @Autowired com.shop.common.crypto.FieldCipher cipher;

    AiToolGate gate;
    Map<String, AiTool> tools;
    AdReviewChecks checks;
    AiSubject.Admin root, md, otherMd, ich;
    long maxSession;

    @BeforeEach
    void ready() {
        maxSession = jdbc.queryForObject("SELECT COALESCE(MAX(ADMIN_SESSION_ID), 0) FROM SYS_ADMIN_SESSION", Long.class);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID IN (1, 7, 12, 21)", NOW.minusDays(1));
        AiEngineLimits l = new AiEngineLimits(new AiEngineLimits.Lane(2, 2), new AiEngineLimits.Lane(1, 1), 2, 1, Duration.ofMillis(500), Duration.ofSeconds(5), Duration.ofSeconds(2), false);
        gate = new AiToolGate(new AiCallPermits(l, tx), authz, new AiSubjects(sessions, members, clock), clock);
        checks = new AdReviewChecks(styles, products, prices, codes, clock);
        List<AiTool> all = new ArrayList<>(new StatTools(stats, props, codes, clock).all());
        all.addAll(new PriceTools(prices, styles, codes, clock).all());
        all.addAll(new StyleTools(styles, codes).all());
        all.addAll(checks.all());
        all.addAll(new SizeTools(products, codes).all());
        tools = AiToolGate.index(all);
        root = login(1);
        md = login(7);
        otherMd = login(12);
        ich = login(21);
    }

    @AfterEach
    void restore() { jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession); }

    private AiSubject.Admin login(long id) {
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'ADMIN', ?)", id, NOW.minusHours(1), NOW.plusHours(8), NOW.minusMinutes(5), NOW.minusHours(1), id);
        return new AiSubject.Admin(id, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, id));
    }

    private Outcome call(AiSubject who, String name, Object... kv) {
        Map<String, Object> a = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) a.put((String) kv[i], kv[i + 1]);
        Outcome o = ActorContext.callAs(who.actor(), () -> {
            try { return gate.call(who, tools, name, a); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        });
        if (o.ok()) AiBusinessToolTest.assertUnits(new AiTool.Rows(o.rows(), o.totalCnt(), o.summary()));
        return o;
    }

    @Test
    @DisplayName("최고 관리자는 14개 모두 연결 하나로 부를 수 있고, 부른 뒤 업무 자료와 기록이 그대로다")
    void allRunAndChangeNothing() {
        String before = footprint();
        Map<String, Object[]> args = Map.of("price_request", new Object[]{"requestNo", "PCR-20261105-002"}, "style_prices", new Object[]{"styleNo", KNIT}, "style_info", new Object[]{"styleNo", COAT},
                "scan_copy", new Object[]{"styleNo", COAT}, "check_notice", new Object[]{"styleNo", COAT}, "check_price_display", new Object[]{"styleNo", KNIT}, "product_info", new Object[]{"styleNo", COAT},
                "closest_size", new Object[]{"styleNo", COAT, "part", "가슴단면", "measuredOn", "GARMENT", "cm", 60}, "compare_products", new Object[]{"styleNos", COAT + "," + KNIT});
        for (String t : tools.keySet()) {
            Outcome o = call(root, t, args.getOrDefault(t, new Object[0]));
            assertThat(o.denial()).as(t).isNull();
            assertThat(o.conditions()).as(t).isNotEmpty();
            assertThat(o.rows().toString() + o.summary()).as(t).doesNotContain("LocalDate").doesNotContainPattern("01[016789]-?[0-9]{3,4}-?[0-9]{4}").doesNotContain("@");
        }
        assertThat(footprint()).isEqualTo(before);
    }

    private String footprint() {
        StringBuilder b = new StringBuilder();
        for (String t : List.of("PRD_STYLE", "PRD_STYLE_CONTENT", "PRD_STYLE_COLOR", "PRD_PRICE_HIST", "PRD_PRICE_CHANGE_REQUEST", "PRD_SKU_SALES_DAILY_STAT", "SYS_STAT_DAILY_SALES", "SYS_STAT_DAILY_MEMBER",
                "SYS_ADMIN_ACTION_LOG", "SYS_PII_ACCESS_LOG", "SYS_STATUS_HIST", "INV_STOCK")) b.append(jdbc.queryForMap("CHECKSUM TABLE " + t).get("Checksum")).append(',');
        return b.toString();
    }

    @Test
    @DisplayName("메뉴 권한이 없으면 거절하고, 없는 인자는 받지 않는다")
    void permission() {
        for (String t : List.of("sales_stat", "product_stat", "member_stat", "attribution_stat", "price_requests")) assertThat(call(ich, t).denial()).as(t).isEqualTo(Denial.PERMISSION);
        assertThat(call(ich, "style_prices", "styleNo", COAT).denial()).isEqualTo(Denial.PERMISSION);
        // 물류는 상품 메뉴를 볼 수 있지만 담당 브랜드가 없다: 전체가 아니라 거절
        assertThat(call(ich, "styles").denial()).isEqualTo(Denial.SCOPE);
        assertThat(call(ich, "check_price_display", "styleNo", COAT).denial()).isEqualTo(Denial.PERMISSION);
        for (String t : List.of("style_info", "scan_copy", "check_notice")) assertThat(call(ich, t, "styleNo", COAT).denial()).as(t).isEqualTo(Denial.SCOPE);
        assertThat(call(root, "sales_stat", "memberNo", "M1").denial()).isEqualTo(Denial.ARGUMENT);
        assertThat(call(root, "sales_stat", "from", "2026-02-30").denial()).isEqualTo(Denial.ARGUMENT);
        assertThat(call(root, "price_request", "requestNo", "1 OR 1=1").denial()).isEqualTo(Denial.ARGUMENT);
        assertThat(call(root, "style_info").denial()).isEqualTo(Denial.ARGUMENT);
    }

    @Test
    @DisplayName("다른 브랜드 MD에게는 남의 상품과 요청이 없는 번호와 똑같이 0건이다")
    void brandScope() {
        for (String t : List.of("style_info", "style_prices", "scan_copy", "check_notice", "check_price_display")) {
            assertThat(call(md, t, "styleNo", COAT).denial()).as(t).isNull();
            Outcome hidden = call(otherMd, t, "styleNo", COAT), none = call(otherMd, t, "styleNo", "MW26FWZZ999");
            assertThat(hidden.denial()).as(t).isNull();
            assertThat(hidden.rows()).as(t).isEmpty();
            assertThat(List.of(hidden.totalCnt(), hidden.summary(), hidden.conditions().keySet())).as(t).isEqualTo(List.of(none.totalCnt(), none.summary(), none.conditions().keySet()));
        }
        assertThat(call(md, "price_request", "requestNo", "PCR-20261105-002").rows()).isNotEmpty();
        Outcome others = call(otherMd, "price_request", "requestNo", "PCR-20261105-002"), missing = call(otherMd, "price_request", "requestNo", "PCR-20261105-999");
        assertThat(others.denial()).isNull();
        assertThat(missing.denial()).as("D20: 없는 번호도 조회 실패가 아니다").isNull();
        assertThat(List.of(missing.rows(), missing.totalCnt(), missing.summary())).isEqualTo(List.of(others.rows(), others.totalCnt(), others.summary()));
        assertThat(others.rows()).isEmpty();
        assertThat(call(otherMd, "styles").rows()).noneMatch(r -> r.get("styleNo").equals(COAT));
        assertThat(call(otherMd, "price_requests").rows()).noneMatch(r -> r.get("requestNo").equals("PCR-20261105-002"));
        assertThat(call(md, "styles").conditions()).containsEntry("scope", "담당 브랜드");
        assertThat(call(root, "styles").conditions()).containsEntry("scope", "전체");
    }

    @Test
    @DisplayName("D21: 고객에게 감춘 상품에서 도구가 실패하지 않는다. 사이즈 도구는 0건, 가격 점검은 보지 않은 까닭을 준다")
    void hiddenProduct() {
        for (String no : List.of(COAT, "MW26FWZZ999")) {
            if (no.equals(COAT)) jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'SUSPENDED' WHERE STYLE_NO = ?", COAT);
            try {
                for (Outcome o : List.of(call(root, "product_info", "styleNo", no), call(root, "closest_size", "styleNo", no, "part", "가슴단면", "measuredOn", "GARMENT", "cm", 60), call(root, "check_price_display", "styleNo", no))) {
                    assertThat(o.denial()).as(no + " " + o.tool()).isNull();
                    assertThat(o.rows()).as(no + " " + o.tool()).isEmpty();
                }
                if (no.equals(COAT)) assertThat(call(root, "check_price_display", "styleNo", COAT).conditions().get("note").toString()).contains("보이지 않는 상품");
            } finally {
                jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD = 'ON_SALE' WHERE STYLE_NO = ?", COAT);
            }
        }
    }

    @Test
    @DisplayName("도중에 담당 브랜드, 역할, 로그인을 거두면 바로 다음 호출부터 막힌다")
    void revokedInTheMiddle() {
        assertThat(call(md, "styles").denial()).isNull();
        try {
            jdbc.update("UPDATE SYS_ADMIN_USER_SCOPE SET VALID_FROM_AT = VALID_FROM_AT + INTERVAL 100 YEAR WHERE ADMIN_USER_ID = 7 AND SCOPE_TYPE_CD = 'BRAND'");
            assertThat(call(md, "styles").denial()).isEqualTo(Denial.SCOPE);
            assertThat(call(md, "style_info", "styleNo", COAT).denial()).isEqualTo(Denial.SCOPE);
            jdbc.update("UPDATE SYS_ADMIN_USER_ROLE SET VALID_FROM_AT = VALID_FROM_AT + INTERVAL 100 YEAR WHERE ADMIN_USER_ID = 7");
            assertThat(call(md, "styles").denial()).isEqualTo(Denial.PERMISSION);
        } finally {
            jdbc.update("UPDATE SYS_ADMIN_USER_SCOPE SET VALID_FROM_AT = VALID_FROM_AT - INTERVAL 100 YEAR WHERE ADMIN_USER_ID = 7 AND VALID_FROM_AT > '2100-01-01'");
            jdbc.update("UPDATE SYS_ADMIN_USER_ROLE SET VALID_FROM_AT = VALID_FROM_AT - INTERVAL 100 YEAR WHERE ADMIN_USER_ID = 7 AND VALID_FROM_AT > '2100-01-01'");
        }
        assertThat(call(md, "styles").denial()).isNull();
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID = ?", md.adminSessionId());
        assertThat(call(md, "styles").denial()).isEqualTo(Denial.SUBJECT);
    }

    @Test
    @DisplayName("상한: 기간 92일, 줄 20개를 넘게 달라고 하면 거절하고, 내일과 뒤집힌 기간은 인자 거절이다")
    void limits() {
        assertThat(call(root, "sales_stat", "from", "2026-09-06", "to", "2026-12-06").denial()).isNull();   // 꼭 92일
        for (Object[] a : new Object[][]{{"from", "2026-09-05", "to", "2026-12-06"}, {"to", "2026-12-07"}, {"from", "2026-12-05", "to", "2026-12-01"}})
            for (String t : List.of("sales_stat", "product_stat", "member_stat", "attribution_stat")) assertThat(call(root, t, a).denial()).as(t + List.of(a)).isEqualTo(Denial.ARGUMENT);
        for (String t : List.of("product_stat", "attribution_stat", "price_requests", "styles")) assertThat(call(root, t, "limit", 21).denial()).as(t).isEqualTo(Denial.ARGUMENT);
        assertThat(call(root, "closest_size", "styleNo", COAT, "part", "가슴단면", "measuredOn", "GARMENT", "cm", 301).denial()).isEqualTo(Denial.ARGUMENT);
        Outcome one = call(root, "styles", "limit", 1);
        assertThat(one.rows()).hasSize(1);
        assertThat(one.truncated()).isTrue();
        assertThat(one.totalCnt()).isEqualTo(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_STYLE", Long.class));
        assertThat(call(root, "sales_stat", "from", "2020-01-01", "to", "2020-01-07").rows()).isEmpty();   // 자료가 없는 기간은 오류가 아니라 0건
    }

    @Test
    @DisplayName("사람 정보: 원래 응답에는 있는 관리자 이름, 결재 의견이 도구 결과에는 없다. 글 인자는 길이만 남는다")
    void noPeople() {
        List<String> names = jdbc.queryForList("SELECT ADMIN_NM FROM SYS_ADMIN_USER WHERE ADMIN_NM IS NOT NULL", String.class);
        assertThat(prices.detail("PCR-20261113-002").toString()).containsAnyOf(names.toArray(String[]::new));
        for (Outcome o : List.of(call(root, "price_request", "requestNo", "PCR-20261113-002"), call(root, "price_requests"), call(root, "style_prices", "styleNo", COAT), call(root, "style_info", "styleNo", COAT), call(root, "styles")))
            assertThat(o.rows().toString() + o.summary() + o.conditions()).as(o.tool()).doesNotContain(names);
        Outcome k = call(root, "styles", "keyword", "코트");
        assertThat(k.rows()).isNotEmpty();
        assertThat(k.args().toString() + k.conditions()).doesNotContain("코트");
        assertThat(k.freeTextChars()).isEqualTo(2);
        // 번호나 코드 자리에 쓴 사람 정보: 품번에는 휴대폰 번호가 들어갈 수 없고, 부위 자리의 글은 기록할 인자에도 조건에도 남지 않는다
        assertThat(call(root, "style_info", "styleNo", "01012345678").denial()).isEqualTo(Denial.ARGUMENT);
        Outcome part = call(root, "closest_size", "styleNo", COAT, "part", "김하늘", "measuredOn", "GARMENT", "cm", 60);
        assertThat(part.ok()).isTrue();
        assertThat(part.args().toString() + part.conditions()).doesNotContain("김하늘");
    }

    @Test
    @DisplayName("표시·광고 점검: 문구에 40곳을 심으면 저장할 목록은 40곳 모두, 모델에는 8곳과 전체 개수 40이 간다")
    void findingsAreKept() {
        Map<String, Object> was = jdbc.queryForMap("SELECT STORY_JSON, SUMMARY_DESC FROM PRD_STYLE_CONTENT c JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE s.STYLE_NO = ?", COAT);
        int base = checks.run(1, COAT).getFirst().findings().size();
        try {
            jdbc.update("UPDATE PRD_STYLE_CONTENT c JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID SET c.STORY_JSON = JSON_OBJECT('intro', REPEAT('Waterproof. ', 39)), c.SUMMARY_DESC = 'Guaranteed.' WHERE s.STYLE_NO = ?", COAT);
            List<Map<String, Object>> all = checks.run(1, COAT).getFirst().findings();
            assertThat(all).hasSize(base + 40);
            var json = JsonMapper.builder().build();
            // 실제로 저장하는 칸처럼: 답 JSON → 암호문 → 다시 읽기. 40곳이 그대로 남고, 저장한 글에는 평문이 없다
            var answer = new com.shop.ai.answer.AiAnswer("점검 결과", AdReviewChecks.tables(checks.run(1, COAT)), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
            byte[] stored = cipher.encrypt(json.writeValueAsString(answer));
            assertThat(new String(stored, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("Waterproof");
            var back = json.readTree(cipher.decrypt(stored)).path("tables").path(0);
            assertThat(back.path("rows").size()).isEqualTo(base + 40);
            assertThat(back.path("title").asString()).isEqualTo("문구 " + (base + 40) + "건");
            Outcome o = call(root, "scan_copy", "styleNo", COAT);
            assertThat(o.rows()).hasSize(8);
            assertThat(o.totalCnt()).isEqualTo(base + 40);
            assertThat(o.truncated()).isTrue();
        } finally {
            jdbc.update("UPDATE PRD_STYLE_CONTENT c JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID SET c.STORY_JSON = ?, c.SUMMARY_DESC = ? WHERE s.STYLE_NO = ?", was.get("STORY_JSON"), was.get("SUMMARY_DESC"), COAT);
        }
    }

    @Test
    @DisplayName("통계: 집계 표를 직접 더한 값, 화면이 쓰는 서비스의 값과 같다")
    void statValues() {
        Outcome p = call(root, "product_stat", "from", "2026-11-10", "to", "2026-11-10");
        List<Map<String, Object>> db = jdbc.queryForList("SELECT s.STYLE_NO, SUM(d.ORDER_QTY) QTY, SUM(d.ORDER_AMT) AMT FROM PRD_SKU_SALES_DAILY_STAT d JOIN PRD_STYLE s ON s.STYLE_ID = d.STYLE_ID"
                + " WHERE d.SALES_DT = '2026-11-10' GROUP BY s.STYLE_NO ORDER BY AMT DESC");
        assertThat(db).isNotEmpty();
        assertThat(p.rows()).extracting(r -> r.get("styleNo") + ":" + r.get("soldQty") + ":" + r.get("salesAmt")).isEqualTo(db.stream().map(r -> r.get("STYLE_NO") + ":" + r.get("QTY") + ":" + r.get("AMT")).toList());
        LocalDate from = LocalDate.of(2026, 11, 20), to = LocalDate.of(2026, 12, 6);
        Outcome s = call(root, "sales_stat", "from", "2026-11-20", "to", "2026-12-06", "compare", "Y");
        assertThat(s.summary().get("netSales")).isEqualTo(stats.sales(from, to, null).stream().mapToLong(r -> (Long) r.get("netSalesAmt")).sum());
        assertThat(s.conditions().get("note").toString()).contains("오늘");
        assertThat(call(root, "member_stat", "from", "2026-11-20", "to", "2026-12-06").summary().get("joinCnt")).isEqualTo(stats.members(from, to, null).stream().mapToLong(r -> (Long) r.get("joinCnt")).sum());
        Outcome a = call(root, "attribution_stat", "from", "2026-10-01", "to", "2026-12-06");
        assertThat(a.rows()).hasSize(stats.attribution(LocalDate.of(2026, 10, 1), to, "JOIN", "SOURCE").size());
    }

    @Test
    @DisplayName("가격: 결재 근거, 할인율, 비교 기준가가 저장된 값과 같다")
    void priceValues() {
        Outcome o = call(md, "price_request", "requestNo", "PCR-20261105-002");
        assertThat(o.rows()).hasSize(2).allSatisfy(r -> assertThat(r.get("overLimit")).isEqualTo("예"));
        assertThat(o.rows()).filteredOn(r -> KNIT.equals(r.get("styleNo"))).singleElement().satisfies(r -> assertThat(r.get("styleMaxDiscountRt")).isEqualTo(new BigDecimal("46.5")));
        assertThat(o.summary()).containsEntry("overLimitStyleCnt", 2).containsEntry("limitRt", 40);
        assertThat(call(md, "price_requests").totalCnt()).isEqualTo(prices.list(7, "ACTIVE", null, false, null, null, null, 1, 20).totalCnt());
        assertThat(call(md, "style_prices", "styleNo", KNIT).totalCnt()).isEqualTo(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_PRICE_HIST h JOIN PRD_STYLE s ON s.STYLE_ID = h.STYLE_ID"
                + " WHERE s.STYLE_NO = ? AND h.REVOKED_AT IS NULL", Long.class, KNIT));
        // 고객 화면의 비교 기준가(가격 배치의 계산)와 이력에서 따로 구한 값이 같다
        for (String no : List.of(COAT, KNIT)) assertThat(call(md, "check_price_display", "styleNo", no).rows()).as(no).allSatisfy(r -> assertThat(r.get("ok")).isEqualTo("맞음"));
    }

    @Test
    @DisplayName("상품과 사이즈: 화면의 빠진 항목과 실측을 그대로 옮긴다")
    void productValues() {
        long id = jdbc.queryForObject("SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_NO = ?", Long.class, KNIT);
        Outcome i = call(md, "style_info", "styleNo", KNIT);
        assertThat(i.rows().getFirst().get("missingCnt")).isEqualTo(((List<?>) styles.detail(id).get("missing")).size());
        assertThat(i.rows().getFirst().get("rowVer")).isEqualTo(jdbc.queryForObject("SELECT ROW_VER FROM PRD_STYLE_CONTENT WHERE STYLE_ID = ?", Long.class, id));
        assertThat(checks.run(7, KNIT)).hasSize(3);
        assertThat(checks.run(12, KNIT)).isNull();
        // 코트 실측: M 58, L 61
        Outcome z = call(root, "closest_size", "styleNo", COAT, "part", "가슴단면", "measuredOn", "GARMENT", "cm", 60);
        assertThat(z.rows()).extracting(r -> r.get("size")).containsExactly("L", "M");
        assertThat(z.rows().getFirst().get("differenceCm")).isEqualTo(new BigDecimal("1.0"));
        assertThat(products.detail(SalesChannel.PC, COAT).styleNo).isEqualTo(COAT);
        assertThat(call(root, "product_info", "styleNo", "MW26FWZZ999").rows()).isEmpty();
    }
}
