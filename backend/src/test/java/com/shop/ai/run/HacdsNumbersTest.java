package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.home.AdminHomeService;
import com.shop.admin.query.AdminQueryService;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.service.AdminSessionService;
import com.shop.ai.agent.OperationsTools;
import com.shop.ai.agent.SimulationTools;
import com.shop.ai.agent.StatTools;
import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiSubjects;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate.Outcome;
import com.shop.ai.tool.AiToolGate;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.member.service.MemberGuard;
import com.shop.order.service.SupplyDeadlineService;
import com.shop.stat.StatProperties;
import com.shop.stat.service.SimulationService;
import com.shop.stat.service.StatService;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest
@ActiveProfiles("testdata")
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Import({TestcontainersConfiguration.class, HacdsNumbersTest.Time.class})
class HacdsNumbersTest {
    static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 0, 1);
    static final String COAT = "MW26FWCT001";

    @TestConfiguration(proxyBeanMethods = false)
    static class Time {
        @Bean
        @Primary
        Clock fixed() {
            var korea = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(korea).toInstant(), korea);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tx;
    @Autowired AdminAuthorization authz;
    @Autowired AdminSessionService sessions;
    @Autowired MemberGuard members;
    @Autowired StatService stats;
    @Autowired StatProperties props;
    @Autowired CodeCache codes;
    @Autowired Clock clock;
    @Autowired SimulationService simulation;
    @Autowired AdminHomeService home;
    @Autowired SupplyDeadlineService supply;
    @Autowired AdminQueryService queries;
    @Autowired com.shop.admin.query.AdminPaymentQueryService payments;
    @Autowired com.shop.admin.query.AdminStockQueryService stocks;
    AiToolGate gate;
    Map<String,AiTool> tools;
    AiSubject.Admin root;

    @BeforeEach
    void setup() {
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT=? WHERE ADMIN_USER_ID=1", NOW.minusDays(1));
        root = login(1);
        var l = new AiEngineLimits(new AiEngineLimits.Lane(2,2), new AiEngineLimits.Lane(1,1), 2, 1,
                Duration.ofMillis(500), Duration.ofSeconds(5), Duration.ofSeconds(2), false);
        gate = new AiToolGate(new AiCallPermits(l, tx), authz, new AiSubjects(sessions, members, clock), clock);
        List<AiTool> all = new ArrayList<>(new StatTools(stats, props, codes, clock).all());
        all.addAll(new OperationsTools(home, supply, queries, payments, stocks, codes).all());
        all.addAll(new SimulationTools(simulation).all());
        tools = AiToolGate.index(all);
    }

    private MeetingConflicts.Seen seen(Outcome o) {
        assertThat(o.ok()).as(o.tool() + " " + o.denial()).isTrue();
        assertThat(o.truncated()).isFalse();
        var h = o.conditions();
        String period = h.containsKey("from") ? h.get("from") + " ~ " + h.get("to") : null;
        return new MeetingConflicts.Seen("SQL", o.tool(), o.rows(), true, period, o.asOf(), h);
    }

    @Test
    void sevenKoreanDates() {
        // 결제일 통계만을 위한 합성 자료. 니트의 반품(1)과 취소(6) 주문을 양 끝에 둔다.
        var start = NOW.toLocalDate().minusDays(7).atStartOfDay();
        var end = NOW.toLocalDate().atStartOfDay();
        Map.of(1, start, 2, start.minusSeconds(1), 3, end, 5, start.plusDays(2),
               6, end.minusSeconds(1), 7, start.plusDays(3)).forEach((id,at) ->
                assertThat(jdbc.update("UPDATE ORD_ORDER SET PAYMENT_COMPLETED_AT=? WHERE ORDER_ID=?", at, id)).isOne());
        assertThat(jdbc.update("UPDATE ORD_MEMBER_ORDER_DETAIL SET ORDER_TEST_ACCOUNT_YN='Y' WHERE ORDER_ID=5")).isOne();
        assertThat(jdbc.update("""
                UPDATE ORD_ORDER_ITEM SET SALE_PRICE_AMT=29000, UNIT_PRICE_AMT=29000, PRODUCT_AMT=29000
                WHERE ORDER_ID=7 AND SKU_ID=7
                """)).isOne();
        jdbc.update("CALL PRD_SALES_AGGREGATE_RUN('SCHEDULED', NULL, '2026-11-28', NULL)");
        var expected = jdbc.queryForList("""
                SELECT i.STYLE_NO, SUM(i.ORDER_QTY) qty, SUM(i.ORDER_QTY*i.UNIT_PRICE_AMT) amt,
                       SUM(d.CANCELED_QTY) cancels, SUM(d.RETURNED_QTY) returnsQty
                FROM ORD_ORDER_ITEM i JOIN ORD_ORDER o USING (ORDER_ID)
                JOIN ORD_ORDER_ITEM_DETAIL d USING (ORDER_ITEM_ID)
                WHERE o.PAYMENT_COMPLETED_AT >= ? AND o.PAYMENT_COMPLETED_AT < ?
                  AND NOT EXISTS (SELECT 1 FROM ORD_MEMBER_ORDER_DETAIL t
                                  WHERE t.ORDER_ID=o.ORDER_ID AND t.ORDER_TEST_ACCOUNT_YN='Y')
                GROUP BY i.STYLE_NO ORDER BY amt DESC
                """, start, end);
        assertThat(expected).hasSize(4);
        assertThat(expected.stream().filter(r -> n(r,"amt")==29000).count()).isEqualTo(2);
        assertThat(expected.stream().anyMatch(r -> n(r,"cancels")>0 && n(r,"returnsQty")>0)).isTrue();
        var sales = seen(call(root, "product_stat", "period","LAST_7_DAYS"));
        assertThat(sales.rows()).hasSize(expected.size());
        for (var r : expected) {
            var ranks = MeetingConflicts.rankOf(List.of(sales), r.get("STYLE_NO").toString());
            assertThat(ranks).hasSize(1);
            var rank = ranks.getFirst();
            assertThat(rank.from()).isEqualTo("2026-11-22");
            assertThat(rank.to()).isEqualTo("2026-11-28");
            assertThat(rank.soldQty()).isEqualTo(n(r,"qty"));
            assertThat(rank.salesAmt()).isEqualTo(n(r,"amt"));
            long better = expected.stream().filter(x -> n(x,"amt")>n(r,"amt")).count();
            long tied = expected.stream().filter(x -> n(x,"amt")==n(r,"amt")).count();
            assertThat(rank.rank()).isBetween(better+1, better+tied);
        }
    }

    private long n(Map<String,Object> r, String key) {
        return ((Number) r.get(key)).longValue();
    }

    @Test
    void stockAndSale() {
        var skus = jdbc.queryForList("""
                SELECT k.SKU_NO, k.SIZE_CD, SUM(GREATEST(0, s.NORMAL_QTY-s.RESERVED_QTY-s.ALLOCATED_QTY-s.SAFETY_STOCK_QTY)) qty,
                       (p.LIST_PRICE_AMT*80/100+k.EXTRA_PRICE_AMT) price
                FROM INV_STOCK s JOIN SCM_WAREHOUSE w USING(WAREHOUSE_ID)
                JOIN PRD_SKU k USING(SKU_ID) JOIN PRD_STYLE_COLOR c USING(STYLE_COLOR_ID)
                JOIN PRD_STYLE p ON p.STYLE_ID=c.STYLE_ID
                WHERE p.STYLE_NO=? AND w.USE_YN='Y' AND k.SALE_STATUS_CD='ON_SALE'
                  AND c.SALE_STATUS_CD='ON_SALE' AND p.SALE_STATUS_CD='ON_SALE'
                GROUP BY k.SKU_NO,k.SIZE_CD,p.LIST_PRICE_AMT,k.EXTRA_PRICE_AMT
                """, COAT);
        assertThat(skus.stream().map(r -> r.get("SIZE_CD")).distinct().count()).isGreaterThan(1);
        var stock = seen(call(root, "stock_search", "styleNo",COAT));
        for (var s : skus) {
            long qty = stock.rows().stream().filter(r -> s.get("SKU_NO").equals(r.get("skuNo")))
                    .mapToLong(r -> n(r,"orderableQty")).sum();
            assertThat(qty).as(s.get("SKU_NO").toString()).isEqualTo(n(s,"qty"));
        }
        long total = skus.stream().mapToLong(r -> n(r,"qty")).sum();
        assertThat(MeetingConflicts.stock(List.of(stock), COAT).totalQty()).isEqualTo(total);
        var sim = call(root, "simulate_product", "styleNo",COAT,"discountRt",20,"qtyChangeRt",0);
        assertThat(sim.ok()).as(String.valueOf(sim.denial())).isTrue();
        var out = MeetingFacts.sellOut(sim);
        assertThat(out).isNotNull();
        assertThat(out.qty()).isEqualTo(total);
        assertThat(out.amt()).isEqualTo(skus.stream().mapToLong(r -> n(r,"qty")*n(r,"price")).sum());
    }
    private AiSubject.Admin login(long id) {
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'ADMIN', ?)", id, NOW.minusHours(1), NOW.plusHours(8), NOW.minusMinutes(5), NOW.minusHours(1), id);
        return new AiSubject.Admin(id, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, id));
    }

    private Outcome call(AiSubject who, String name, Object... kv) {
        Map<String, Object> a = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) a.put((String) kv[i], kv[i + 1]);
        Outcome o = ActorContext.callAs(who.actor(), () -> {
            try { return gate.call(who, tools, name, a); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        });
        return o;
    }

}
