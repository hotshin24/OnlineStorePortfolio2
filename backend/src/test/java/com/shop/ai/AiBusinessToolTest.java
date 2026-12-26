package com.shop.ai;

import com.shop.ai.agent.AdReviewChecks;
import com.shop.ai.agent.AgentRules;
import com.shop.ai.agent.AgentTexts;
import com.shop.ai.agent.PriceTools;
import com.shop.ai.agent.SizeTools;
import com.shop.ai.agent.StatTools;
import com.shop.ai.agent.StyleTools;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.common.code.CodeCache;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.ProductQueryService;
import com.shop.product.service.StyleAdminService;
import com.shop.stat.StatProperties;
import com.shop.stat.service.StatService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static com.shop.ai.tool.AiTool.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 업무 도구의 계산과 결과 모양 (구현 명세 3-0). 서비스는 가짜다: 실제 값과 권한은 AiBusinessToolDbTest가 본다 */
class AiBusinessToolTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    private static final Clock CLOCK = Clock.fixed(NOW.atZone(KST).toInstant(), KST);
    private static final AiSubject.Admin ME = new AiSubject.Admin(7, 1);

    private final StatService stats = mock(StatService.class);
    private final CodeCache codes = mock(CodeCache.class);
    private final PriceChangeService prices = mock(PriceChangeService.class);
    private final StyleAdminService styles = mock(StyleAdminService.class);
    private final ProductQueryService products = mock(ProductQueryService.class);

    @org.junit.jupiter.api.BeforeEach
    void coverageFixture() {
        // 기존 서비스 대역의 날짜 자료를 실제 서비스의 공통 누락 계산에 연결한다. 숫자 기대값은 유지한다.
        com.shop.stat.mapper.StatMapper mapper = mock(com.shop.stat.mapper.StatMapper.class);
        when(mapper.salesDates(any(), any())).thenAnswer(a -> stats.sales(a.getArgument(0), a.getArgument(1), null).stream()
                .map(r -> (LocalDate) r.get("salesDt")).distinct().toList());
        StatService coverage = new StatService(mapper, new StatProperties(366, 366, 92, 500), null, null, null, CLOCK);
        when(stats.salesCoverage(any(), any())).thenAnswer(a -> coverage.salesCoverage(a.getArgument(0), a.getArgument(1)));
        when(stats.productCoverage(any(), any())).thenReturn(new StatService.Coverage(List.of(), null));
        when(mapper.memberDates(any(), any())).thenAnswer(a -> stats.members(a.getArgument(0), a.getArgument(1), null).stream()
                .map(r -> (LocalDate) r.get("statDt")).distinct().map(d -> Map.<String, Object>of("STAT_DT", d, "CREATED_DT", d.plusDays(1))).toList());
        when(stats.memberCoverage(any(), any())).thenAnswer(a -> coverage.memberCoverage(a.getArgument(0), a.getArgument(1)));
    }

    private static final AiTool.Brands BRAND_1 = new AiTool.Brands(false, List.of(1L));

    private static Map<String, Object> args(Object... kv) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static Rows run(List<AiTool> all, String name, Object... args) {
        return all.stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow().query().run(new Call(ME, args(args), null, BRAND_1));
    }

    private List<AiTool> stat(int productMax) { return new StatTools(stats, new StatProperties(366, 366, 92, productMax), codes, CLOCK).all(); }

    private static Map<String, Object> sale(String date, String channel, long net, long cnt, long refund) {
        Map<String, Object> m = row("salesChannelCd", channel, "paidOrderCnt", cnt, "refundTotalAmt", refund, "netSalesAmt", net, "gradeDiscountAmt", 100L, "couponDiscountAmt", 20L,
                "promotionDiscountAmt", 0L, "employeeDiscountAmt", 0L, "paymentMethodDiscountAmt", 3L);
        m.put("salesDt", LocalDate.parse(date));
        return m;
    }

    @Test
    @DisplayName("매출: 날짜별로 채널을 더하고, 합계·가장 높은 날·앞 기간과의 차이와 비율을 서버가 낸다")
    void sales() {
        when(stats.sales(day("2026-11-29"), day("2026-12-05"), null)).thenReturn(full("2026-11-29", 7, sale("2026-12-04", "PC", 100_000, 2, 0), sale("2026-12-04", "APP", 50_000, 1, 0),
                sale("2026-12-05", "PC", 300_000, 3, 40_000)));
        when(stats.sales(day("2026-11-22"), day("2026-11-28"), null)).thenReturn(full("2026-11-22", 7, sale("2026-11-25", "PC", 600_000, 8, 0)));
        Rows r = run(stat(500), "sales_stat", "compare", "Y");
        assertThat(r.rows()).hasSize(7).endsWith(row("date", "2026-12-04", "netSales", 150_000L, "orderCnt", 3L, "discount", 246L, "canceled", 0L),
                row("date", "2026-12-05", "netSales", 300_000L, "orderCnt", 3L, "discount", 123L, "canceled", 40_000L));
        assertThat(r.summary()).containsEntry("netSales", 450_000L).containsEntry("bestDate", "2026-12-05").containsEntry("previousNetSales", 600_000L).containsEntry("netSalesDiff", -150_000L)
                .containsEntry("netSalesDiffRt", new BigDecimal("-25.0")).containsEntry("orderCntDiff", -2L).containsEntry("canceledDiff", 40_000L);
        // 실제로 쓴 기간을 날짜로 풀어 적는다
        assertThat(cond(r)).containsEntry("from", "2026-11-29").containsEntry("to", "2026-12-05").containsEntry("previousFrom", "2026-11-22").containsEntry("channel", "전체");
        assertUnits(r);
        // 앞 기간이 0원이면 비율을 만들지 않고, 자료가 없으면 비교하지 않는다
        when(stats.sales(LocalDate.parse("2026-11-22"), LocalDate.parse("2026-11-28"), null)).thenReturn(full("2026-11-22", 7));
        assertThat(run(stat(500), "sales_stat", "compare", "Y").summary()).containsEntry("netSalesDiffRt", null).containsEntry("netSalesDiff", 450_000L);
        when(stats.sales(LocalDate.parse("2026-11-22"), LocalDate.parse("2026-11-28"), null)).thenReturn(List.of());
        Rows none = run(stat(500), "sales_stat", "compare", "Y");
        assertThat(none.summary()).doesNotContainKey("netSalesDiff");
        assertThat(cond(none)).containsKey("previousNote");
    }

    /** 집계가 날마다 있는 기간: 말하지 않은 날은 0원인 줄 (집계 작업이 그렇게 넣는다) */
    @SafeVarargs
    private static List<Map<String, Object>> full(String from, int days, Map<String, Object>... sold) {
        List<Map<String, Object>> l = new ArrayList<>(List.of(sold));
        for (LocalDate d = day(from); d.isBefore(day(from).plusDays(days)); d = d.plusDays(1)) {
            LocalDate x = d;
            if (l.stream().noneMatch(r -> x.equals(r.get("salesDt")))) {
                Map<String, Object> m = sale(x.toString(), "PC", 0, 0, 0);
                m.replaceAll((k, v) -> k.endsWith("DiscountAmt") ? (Object) 0L : v);
                l.add(m);
            }
        }
        return l;
    }

    private static final String[] COMPARED = {"previousNetSales", "netSalesDiff", "netSalesDiffRt", "previousOrderCnt", "orderCntDiff", "orderCntDiffRt", "previousCanceled", "canceledDiff"};

    @Test
    @DisplayName("비교(IM-1090): 두 기간 가운데 하나라도 집계가 빠진 날이 있으면 차이를 내지 않고 며칠만 있는지 알린다. 이번 값은 그대로 준다")
    void compareNeedsWholePeriods() {
        when(stats.sales(day("2026-11-29"), day("2026-12-05"), null)).thenReturn(full("2026-11-29", 7, sale("2026-12-05", "PC", 300_000, 3, 0)));
        when(stats.sales(day("2026-11-22"), day("2026-11-28"), null)).thenReturn(full("2026-11-27", 2, sale("2026-11-28", "PC", 50_000, 1, 0)));
        Rows part = run(stat(500), "sales_stat", "compare", "Y");
        assertThat(part.summary()).containsEntry("netSales", 300_000L).doesNotContainKeys(COMPARED);
        assertThat(cond(part).get("previousNote").toString()).contains("이번 기간은 7일 가운데 7일", "앞 기간은 7일 가운데 2일");
        when(stats.sales(day("2026-11-29"), day("2026-12-05"), null)).thenReturn(full("2026-12-01", 5));
        when(stats.sales(day("2026-11-22"), day("2026-11-28"), null)).thenReturn(full("2026-11-22", 7));
        assertThat(run(stat(500), "sales_stat", "compare", "Y").summary()).as("이번 기간이 빠짐").doesNotContainKeys(COMPARED);
    }

    @Test
    @DisplayName("비교(IM-1090): 오늘이 든 기간은 오늘을 빼고 끝난 날끼리 비교한다. 합계에는 오늘이 들어 있다")
    void compareWithoutToday() {
        when(stats.sales(day("2026-12-03"), day("2026-12-06"), null)).thenReturn(full("2026-12-03", 4, sale("2026-12-05", "PC", 300_000, 3, 0), sale("2026-12-06", "PC", 70_000, 1, 0)));
        when(stats.sales(day("2026-12-03"), day("2026-12-05"), null)).thenReturn(full("2026-12-03", 3, sale("2026-12-05", "PC", 300_000, 3, 0)));
        when(stats.sales(day("2026-11-26"), day("2026-11-28"), null)).thenReturn(full("2026-11-26", 3, sale("2026-11-27", "PC", 200_000, 2, 0)));
        Rows r = run(stat(500), "sales_stat", "from", day("2026-12-03"), "to", day("2026-12-06"), "compare", "Y");
        assertThat(r.summary()).containsEntry("netSales", 370_000L).containsEntry("previousNetSales", 200_000L).containsEntry("netSalesDiff", 100_000L).containsEntry("orderCntDiff", 1L);
        assertThat(cond(r)).containsEntry("previousFrom", "2026-11-26").containsEntry("previousTo", "2026-11-28").doesNotContainKey("previousNote");
        assertThat(cond(r).get("compareNote").toString()).contains("오늘을 뺀 2026-12-03~2026-12-05");
        // 오늘 하루만 물으면 비교하지 않는다
        when(stats.sales(day("2026-12-06"), day("2026-12-06"), null)).thenReturn(full("2026-12-06", 1));
        Rows one = run(stat(500), "sales_stat", "from", day("2026-12-06"), "compare", "Y");
        assertThat(cond(one)).containsEntry("from", "2026-12-06").containsEntry("to", "2026-12-06").containsKey("previousNote");
        assertThat(one.summary()).doesNotContainKeys(COMPARED);
    }

    @Test
    @DisplayName("기간(IM-1090): 시작일만 말하면 어제까지 본다. 어제까지 92일은 되고 93일은 거절한다")
    void openEndIsYesterday() {
        assertThat(cond(run(stat(500), "sales_stat", "from", day("2026-12-01")))).containsEntry("from", "2026-12-01").containsEntry("to", "2026-12-05");
        assertThat(cond(run(stat(500), "product_stat", "from", day("2026-09-05")))).containsEntry("to", "2026-12-05");
        assertThatThrownBy(() -> run(stat(500), "sales_stat", "from", day("2026-09-04"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("상품 비교(IM-1090): 집계가 빠진 기간과는 비교하지 않고, 오늘이 들었으면 오늘을 뺀 금액으로 비교한다")
    void compareProducts() {
        List<Map<String, Object>> sold = List.of(row("rank", 1, "keyId", 1L, "keyCd", "MW26FWCT001", "keyNm", "코트", "orderQty", 3L, "orderAmt", 9000L, "canceledQty", 0L, "canceledAmt", 0L));
        when(stats.products(day("2026-12-03"), day("2026-12-06"), "STYLE", 500)).thenReturn(sold);
        when(stats.products(day("2026-12-03"), day("2026-12-05"), "STYLE", 500)).thenReturn(List.of(row("keyId", 1L, "orderAmt", 6000L)));
        when(stats.products(day("2026-11-26"), day("2026-11-28"), "STYLE", 500)).thenReturn(List.of(row("keyId", 1L, "orderAmt", 4000L)));
        Object[] a = {"from", day("2026-12-03"), "to", day("2026-12-06"), "compare", "Y"};
        when(stats.unconfirmedProductDays(day("2026-11-26"), day("2026-11-28"))).thenReturn(1);
        Rows none = run(stat(500), "product_stat", a);   // 앞 기간에 확인하지 못한 날이 있음
        assertThat(none.rows()).singleElement().satisfies(r -> assertThat(r).containsEntry("salesAmt", 9000L).doesNotContainKeys("previousSalesAmt", "salesAmtDiff", "salesAmtDiffRt"));
        assertThat(cond(none)).containsKey("previousNote").doesNotContainKey("compareNote");
        assertThat(cond(none).get("previousNote").toString()).contains("상품 판매 집계", "앞 기간은 3일 가운데 2일");
        assertThat(none.summary()).doesNotContainKey("movers");
        when(stats.unconfirmedProductDays(day("2026-11-26"), day("2026-11-28"))).thenReturn(0);
        Rows ok = run(stat(500), "product_stat", a);
        assertThat(ok.rows()).singleElement().satisfies(r -> assertThat(r).containsEntry("salesAmt", 9000L).containsEntry("previousSalesAmt", 4000L).containsEntry("salesAmtDiff", 2000L).containsEntry("salesAmtDiffRt", new BigDecimal("50.0")));
        assertThat(cond(ok).get("compareNote").toString()).contains("오늘을 뺀", "movers는 앞 기간에만 팔린 것까지");
    }

    @Test
    @DisplayName("기간: 앞뒤가 바뀐 기간, 내일, 92일 초과는 거절하고 서비스를 부르지 않는다")
    void badPeriod() {
        for (Object[] a : new Object[][]{{"from", day("2026-12-05"), "to", day("2026-12-01")}, {"to", day("2026-12-07")}, {"from", day("2026-09-01"), "to", day("2026-12-05")}})
            assertThatThrownBy(() -> run(stat(500), "sales_stat", a)).as(List.of(a).toString()).isInstanceOf(IllegalArgumentException.class);
        org.mockito.Mockito.verifyNoInteractions(stats);
    }

    @Test
    @DisplayName("상품 순위: 다 읽지 못했으면 전체 합계를 내지 않고, 앞 기간에 없던 상품은 0원에서 늘어난 것으로 준다")
    void products() {
        List<Map<String, Object>> now = IntStream.range(0, 3).mapToObj(i -> row("rank", i + 1, "keyId", (long) i, "keyCd", "MW26FWCT00" + i, "keyNm", "상품" + i, "orderQty", 2L, "orderAmt", 1000L * (3 - i), "canceledQty", 0L, "canceledAmt", 0L)).toList();
        when(stats.products(eq(LocalDate.parse("2026-11-29")), any(), eq("STYLE"), anyInt())).thenReturn(now);
        when(stats.products(eq(LocalDate.parse("2026-11-22")), any(), eq("STYLE"), anyInt())).thenReturn(List.of(row("keyId", 0L, "orderAmt", 4000L)));
        Rows r = run(stat(500), "product_stat", "compare", "Y", "limit", 2);
        assertUnits(r);
        assertThat(r.rows()).hasSize(2);
        assertThat(r.totalCnt()).isEqualTo(3);
        assertThat(r.summary()).containsEntry("salesAmt", 6000L);
        assertThat(r.rows().get(0)).containsEntry("salesAmtDiff", -1000L).containsEntry("salesAmtDiffRt", new BigDecimal("-25.0")).containsEntry("styleNo", "MW26FWCT000");
        assertThat(r.rows().get(1)).containsEntry("previousSalesAmt", 0L).containsEntry("salesAmtDiffRt", null);
        assertThat(run(stat(3), "product_stat").summary()).doesNotContainKey("salesAmt");
    }

    @Test
    @DisplayName("매출: 채널마다의 합을 더하면 전체와 같다. 가장 높은 날이 둘이면 앞선 날, 팔린 것이 없으면 가장 높은 날도 없다. 채널을 고르면 채널 표를 주지 않는다")
    void salesChannelsAndBestDay() {
        when(stats.sales(day("2026-12-03"), day("2026-12-05"), null)).thenReturn(full("2026-12-03", 3, sale("2026-12-03", "PC", 50_000, 1, 0), sale("2026-12-04", "PC", 60_000, 2, 0),
                sale("2026-12-04", "APP", 40_000, 1, 0), sale("2026-12-05", "APP", 100_000, 3, 0)));
        Rows r = run(stat(500), "sales_stat", "from", day("2026-12-03"));
        assertThat(r.summary()).containsEntry("netSales", 250_000L).containsEntry("bestDate", "2026-12-04").containsEntry("bestNetSales", 100_000L);
        @SuppressWarnings("unchecked") List<Map<String, Object>> channels = (List<Map<String, Object>>) r.summary().get("channels");
        assertThat(channels).extracting(c -> c.get("netSales")).containsExactlyInAnyOrder(110_000L, 140_000L);
        assertThat(channels.stream().mapToLong(c -> (Long) c.get("orderCnt")).sum()).isEqualTo(r.summary().get("orderCnt"));
        // 환불만 있던 기간: 음수인 날을 가장 높은 날로 말하지 않는다
        when(stats.sales(day("2026-12-03"), day("2026-12-05"), "APP")).thenReturn(List.of(sale("2026-12-03", "APP", -30_000, 0, 30_000)));
        Rows app = run(stat(500), "sales_stat", "from", day("2026-12-03"), "channel", "APP");
        assertThat(app.summary()).containsEntry("netSales", -30_000L).doesNotContainKeys("bestDate", "bestNetSales", "channels");
        assertThat(cond(app)).doesNotContainKey("coverageNote");
        assertThat(cond(app).get("missingDates")).isEqualTo(List.of());
    }

    @Test
    @DisplayName("비교: 앞 기간의 순매출이 0보다 작으면 차이만 주고 비율은 비운다")
    void compareWithNegativeBase() {
        when(stats.sales(day("2026-12-05"), day("2026-12-05"), null)).thenReturn(List.of(sale("2026-12-05", "PC", 100_000, 1, 0)));
        when(stats.sales(day("2026-11-28"), day("2026-11-28"), null)).thenReturn(List.of(sale("2026-11-28", "PC", -20_000, 0, 20_000)));
        assertThat(run(stat(500), "sales_stat", "from", day("2026-12-05"), "compare", "Y").summary()).containsEntry("previousNetSales", -20_000L).containsEntry("netSalesDiff", 120_000L)
                .containsEntry("netSalesDiffRt", null).containsEntry("orderCntDiffRt", null).containsEntry("canceledDiff", -20_000L);
    }

    @Test
    @DisplayName("상품 비교: 앞 기간 목록을 다 읽지 못했으면 목록에 없는 상품을 0원이라고 하지 않는다. 묶음 기준을 바꾸면 품번이 없다")
    void productsPreviousCut() {
        List<Map<String, Object>> now = List.of(row("rank", 1, "keyId", 1L, "keyCd", "OUTER", "keyNm", "코트", "orderQty", 1L, "orderAmt", 5000L, "canceledQty", 0L, "canceledAmt", 0L),
                row("rank", 2, "keyId", 2L, "keyCd", "KNIT", "keyNm", "니트", "orderQty", 1L, "orderAmt", 3000L, "canceledQty", 0L, "canceledAmt", 0L));
        when(stats.products(day("2026-12-05"), day("2026-12-05"), "CATEGORY", 3)).thenReturn(now);
        when(stats.products(day("2026-11-28"), day("2026-11-28"), "CATEGORY", 3)).thenReturn(List.of(row("keyId", 1L, "orderAmt", 4000L), row("keyId", 8L, "orderAmt", 900L), row("keyId", 9L, "orderAmt", 800L)));
        when(stats.sales(day("2026-12-05"), day("2026-12-05"), null)).thenReturn(full("2026-12-05", 1));
        when(stats.sales(day("2026-11-28"), day("2026-11-28"), null)).thenReturn(full("2026-11-28", 1));
        Rows r = run(stat(3), "product_stat", "from", day("2026-12-05"), "groupBy", "CATEGORY", "compare", "Y");
        assertThat(cond(r)).containsEntry("groupBy", "소분류");
        assertThat(r.rows()).noneMatch(m -> m.containsKey("styleNo"));
        assertThat(r.rows().get(0)).containsEntry("previousSalesAmt", 4000L).containsEntry("salesAmtDiff", 1000L).containsEntry("salesAmtDiffRt", new BigDecimal("25.0"));
        assertThat(r.rows().get(1)).containsEntry("previousSalesAmt", null).containsEntry("salesAmtDiff", null).containsEntry("salesAmtDiffRt", null);
    }

    @Test
    @DisplayName("가입: 날짜마다 채널을 더하고, 집계가 빠진 날이 있으면 알린다")
    void members() {
        when(stats.members(day("2026-12-03"), day("2026-12-05"), null)).thenReturn(List.of(Map.of("statDt", day("2026-12-03"), "joinCnt", 2L, "withdrawalConfirmedCnt", 0L),
                Map.of("statDt", day("2026-12-03"), "joinCnt", 3L, "withdrawalConfirmedCnt", 1L), Map.of("statDt", day("2026-12-05"), "joinCnt", 4L, "withdrawalConfirmedCnt", 0L)));
        Rows r = run(stat(500), "member_stat", "from", day("2026-12-03"));
        assertThat(r.rows()).containsExactly(row("date", "2026-12-03", "joinCnt", 5L, "withdrawnCnt", 1L), row("date", "2026-12-05", "joinCnt", 4L, "withdrawnCnt", 0L));
        assertThat(r.summary()).containsEntry("joinCnt", 9L).containsEntry("withdrawnCnt", 1L);
        assertThat(cond(r).get("coverageNote")).isEqualTo("이 기간 가운데 1일은 집계가 없어 빠졌습니다");
        assertThat(cond(r).get("note").toString()).doesNotContain("오늘");
        assertThat(cond(run(stat(500), "member_stat", "from", day("2026-12-06"))).get("note").toString()).contains("마지막 날은 오늘");
    }

    @Test
    @DisplayName("유입 경로: 줄을 줄여도 합계와 전체 개수는 모두 센 값이고, 이름에 든 이메일은 가린다. 기본은 가입 직전의 출처")
    void attribution() {
        when(stats.attribution(day("2026-11-29"), day("2026-12-05"), "JOIN", "SOURCE")).thenReturn(List.of(row("sourceNm", "kakao", "joinCnt", 6L, "joinRt", new BigDecimal("60.0")),
                row("sourceNm", "someone@example.com", "joinCnt", 3L, "joinRt", new BigDecimal("30.0")), row("sourceNm", "(direct)", "joinCnt", 1L, "joinRt", new BigDecimal("10.0"))));
        Rows r = run(stat(500), "attribution_stat", "limit", 2);
        assertThat(r.rows()).extracting(m -> m.get("group")).containsExactly("kakao", "#");
        assertThat(r.totalCnt()).isEqualTo(3);
        assertThat(r.summary()).containsEntry("joinCnt", 10L);
        assertThat(cond(r)).containsEntry("basis", "가입 직전");
        when(stats.attribution(day("2026-11-29"), day("2026-12-05"), "FIRST_VISIT", "SOURCE_MEDIUM")).thenReturn(List.of(row("sourceNm", "naver", "mediumNm", "cpc", "joinCnt", 1L, "joinRt", new BigDecimal("100.0"))));
        Rows f = run(stat(500), "attribution_stat", "basis", "FIRST_VISIT", "groupBy", "SOURCE_MEDIUM");
        assertThat(f.rows()).singleElement().satisfies(m -> assertThat(m).containsEntry("group", "naver / cpc"));
        assertThat(cond(f)).containsEntry("basis", "첫 방문");
    }

    @Test
    @DisplayName("상품의 큰 변화 셋 (AI-209): 앞 기간에만 팔린 상품도 0원으로 넣고 차이가 큰 순으로 준다. 다 읽지 못했으면 두 기간에 모두 나온 것에서만 고른다")
    @SuppressWarnings("unchecked")
    void movers() {
        when(stats.products(eq(day("2026-11-29")), any(), eq("STYLE"), anyInt())).thenReturn(List.of(item(1, 200_000), item(2, 500), item(3, 90)));
        when(stats.products(eq(day("2026-11-22")), any(), eq("STYLE"), anyInt())).thenReturn(List.of(item(4, 800_000), item(1, 100_000), item(2, 500)));
        Rows r = run(stat(500), "product_stat", "compare", "Y");
        assertUnits(r);
        List<Map<String, Object>> m = (List<Map<String, Object>>) r.summary().get("movers");
        assertThat(m).extracting(x -> x.get("styleNo")).containsExactly("MW26FWCT004", "MW26FWCT001", "MW26FWCT003");
        assertThat(m.getFirst()).containsEntry("salesAmt", 0L).containsEntry("previousSalesAmt", 800_000L).containsEntry("salesAmtDiff", -800_000L).containsEntry("salesAmtDiffRt", new BigDecimal("-100.0"));
        assertThat(m.get(2)).containsEntry("previousSalesAmt", 0L).containsEntry("salesAmtDiffRt", null);
        Rows cut = run(stat(3), "product_stat", "compare", "Y");
        assertThat((List<Map<String, Object>>) cut.summary().get("movers")).extracting(x -> x.get("styleNo")).containsExactly("MW26FWCT001");
        assertThat(cond(cut).get("compareNote").toString()).contains("두 기간에 모두 나온 것에서만");
    }

    @Test
    @DisplayName("상품의 수량 셋 (STB-111): 판매 수량은 그대로 두고, 반품 수량과 취소·반품을 뺀 순판매 수량을 따로 준다. 합계도 같다")
    void soldReturnedNet() {
        Map<String, Object> a = item(1, 900_000), b = item(2, 100_000);
        a.put("orderQty", 10L); a.put("canceledQty", 2L); a.put("returnedQty", 3L);
        b.put("orderQty", 4L); b.put("returnedQty", 5L);   // 앞 기간에 판 것이 이번에 반품됨: 순판매는 음수일 수 있다
        when(stats.products(eq(day("2026-11-29")), any(), eq("STYLE"), anyInt())).thenReturn(List.of(a, b));
        Rows r = run(stat(500), "product_stat");
        assertUnits(r);
        assertThat(r.rows().get(0)).containsEntry("soldQty", 10L).containsEntry("returnedQty", 3L).containsEntry("netQty", 5L);
        assertThat(r.rows().get(1)).containsEntry("netQty", -1L);
        assertThat(r.summary()).containsEntry("soldQty", 14L).containsEntry("returnedQty", 8L).containsEntry("netQty", 4L);
        assertThat(cond(r).get("note").toString()).contains("netQty만 취소와 반품을 뺀");
    }

    private static Map<String, Object> item(long id, long amt) {
        return row("rank", 1, "keyId", id, "keyCd", "MW26FWCT00" + id, "keyNm", "상품" + id, "orderQty", 1L, "orderAmt", amt, "canceledQty", 0L, "canceledAmt", 0L);
    }

    @Test
    @DisplayName("차이의 몫 (AI-208): 주문 수, 주문당 금액, 취소로 나눈 값을 더하면 순매출 차이와 같고, 채널마다 앞 기간의 값도 준다")
    @SuppressWarnings("unchecked")
    void salesParts() {
        when(stats.sales(day("2026-11-22"), day("2026-11-28"), null)).thenReturn(full("2026-11-22", 7, sale("2026-11-23", "PC", 6_500_000, 12, 500_000), sale("2026-11-24", "APP", 3_000_000, 8, 0)));
        when(stats.sales(day("2026-11-29"), day("2026-12-05"), null)).thenReturn(full("2026-11-29", 7, sale("2026-12-01", "PC", 7_940_000, 17, 900_000)));
        Rows r = run(stat(500), "sales_stat", "compare", "Y");
        assertUnits(r);
        assertThat(r.summary()).containsEntry("paidAmt", 8_840_000L).containsEntry("previousPaidAmt", 10_000_000L).containsEntry("netSalesDiff", -1_560_000L)
                .containsEntry("orderPart", -1_500_000L).containsEntry("perOrderPart", 340_000L).containsEntry("cancelPart", -400_000L);
        assertThat((List<Map<String, Object>>) r.summary().get("channels")).hasSize(2).anySatisfy(c -> assertThat(c).containsEntry("netSales", 0L).containsEntry("previousNetSales", 3_000_000L).containsEntry("netSalesDiff", -3_000_000L));
        assertThat(cond(r)).doesNotContainKey("compareNote");
        // 앞 기간에 주문이 없으면 몫을 만들지 않는다
        when(stats.sales(day("2026-11-22"), day("2026-11-28"), null)).thenReturn(full("2026-11-22", 7));
        Rows zero = run(stat(500), "sales_stat", "compare", "Y");
        assertThat(zero.summary()).containsEntry("netSalesDiff", 7_940_000L).doesNotContainKeys("orderPart", "perOrderPart", "cancelPart");
        assertThat(cond(zero).get("compareNote").toString()).contains("10건보다 적은");
    }

    @Test
    @DisplayName("오늘 할 일의 순서 (AI-119): 서버가 정한 급한 순서대로 주고, 0건은 순번 없이 뒤에, 모르는 칸은 맨 뒤에 준다")
    void urgentOrder() {
        Map<String, Long> counts = new java.util.LinkedHashMap<>();
        for (String[] x : new String[][]{{"ORDER_SHIPPED", "9"}, {"PRICE_APPROVAL", "1"}, {"NEW_BOX", "4"}, {"SHIPMENT_HOLD", "2"}, {"REFUND_DUE", "0"}, {"SUPPLY_OVERDUE", "3"}, {"PAYMENT_EXCEPTION", "5"}}) counts.put(x[0], Long.valueOf(x[1]));
        List<Map<String, Object>> r = AgentRules.urgent(counts);
        assertThat(r).extracting(m -> m.get("code")).containsExactly("공급 기한 지남", "결제 예외 미처리", "출고 보류", "가격 결재 대기", "배송 중", "NEW_BOX", "환불 기한 오늘까지");
        assertThat(r).extracting(m -> m.get("order")).containsExactly(1, 2, 3, 4, 5, 6, null);
        assertThat(r.getFirst()).containsEntry("urgency", "법정 기한이 지남").containsEntry("count", 3L);
        assertUnits(new Rows(r, r.size(), row()));
    }

    @Test
    @DisplayName("가격 결재의 확인할 점 (가격-2): 서버의 규칙이 고르고, 걸린 것이 없으면 비어 있다. 경계는 24시간")
    void priceChecks() {
        LocalDateTime now = LocalDateTime.parse("2026-12-06T12:00:00");
        Map<String, Object> ok = row("state", "예약", "startAt", "2026-12-07T12:01", "endAt", "2026-12-20T00:00", "returnPrice", 1000L, "otherPlannedCnt", 0L);
        assertThat(AgentRules.checks(List.of(ok), row("overLimitStyleCnt", 0), now)).isEmpty();
        Map<String, Object> soon = new java.util.LinkedHashMap<>(ok), past = new java.util.LinkedHashMap<>(ok);
        soon.putAll(row("startAt", "2026-12-07T12:00", "returnPrice", null, "otherPlannedCnt", 2L));
        past.put("startAt", "2026-12-06T12:00");
        assertThat(AgentRules.checks(List.of(ok, soon), row("overLimitStyleCnt", 3), now)).containsExactly("할인 한도를 넘는 상품 3개", "적용 시작까지 24시간이 남지 않음. 가장 이른 시작 2026-12-07T12:00",
                "끝나는 때가 있는데 돌아올 가격을 찾지 못한 줄 1개", "같은 대상에 다른 요청의 예약이 있는 줄 1개");
        assertThat(AgentRules.checks(List.of(past), row("overLimitStyleCnt", null), now)).containsExactly("적용 시작이 지난 가격 있음. 가장 이른 시작 2026-12-06T12:00");
        past.put("state", "적용 중");
        assertThat(AgentRules.checks(List.of(past), row("overLimitStyleCnt", null), now)).isEmpty();
    }

    @Test
    @DisplayName("기간의 이름 (AI-207): 지난주는 월~일, 이번 달은 1일~어제이고 지난달 같은 날짜와 비교한다. 날짜와 함께 쓰면 거절한다")
    void namedPeriods() {
        LocalDate sunday = day("2026-12-06");
        String[][] cases = {{"LAST_WEEK", "2026-11-23", "2026-11-29"}, {"THIS_WEEK", "2026-11-30", "2026-12-05"}, {"LAST_7_DAYS", "2026-11-29", "2026-12-05"}, {"LAST_MONTH", "2026-11-01", "2026-11-30"}, {"THIS_MONTH", "2026-12-01", "2026-12-05"}};
        for (String[] x : cases) assertThat(cond(run(stat(500), "sales_stat", "period", x[0]))).as(x[0] + " " + sunday).containsEntry("from", x[1]).containsEntry("to", x[2]);
        when(stats.sales(any(), any(), any())).thenAnswer(i -> full(i.getArgument(0).toString(), (int) java.time.temporal.ChronoUnit.DAYS.between(i.getArgument(0), (LocalDate) i.getArgument(1)) + 1));
        assertThat(cond(run(stat(500), "sales_stat", "period", "THIS_MONTH", "compare", "Y"))).containsEntry("previousFrom", "2026-11-01").containsEntry("previousTo", "2026-11-05");
        Rows month = run(stat(500), "sales_stat", "period", "LAST_MONTH", "compare", "Y");   // 30일과 31일
        assertThat(cond(month)).containsEntry("previousFrom", "2026-10-01").containsEntry("previousTo", "2026-10-31");
        assertThat(cond(month).get("compareNote").toString()).contains("날 수가 다르다");
        assertThat(month.summary()).containsEntry("dailyNetSales", 0L).containsEntry("previousDailyNetSales", 0L);
        assertThatThrownBy(() -> run(stat(500), "sales_stat", "period", "LAST_WEEK", "from", day("2026-12-01"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("가격 요청: 담당하지 않는 브랜드가 하나라도 있으면 없는 번호와 똑같이 0건이다")
    void priceRequestScope() {
        List<AiTool> t = new PriceTools(prices, styles, codes, CLOCK).all();
        when(prices.brandsOfRequest("PCR-20261201-001")).thenReturn(List.of(1L, 2L));
        when(prices.brandsOfRequest("PCR-20261201-999")).thenThrow(new BusinessException(ErrorCode.PRICE_REQUEST_NOT_FOUND, "없음"));
        Rows hidden = run(t, "price_request", "requestNo", "PCR-20261201-001"), missing = run(t, "price_request", "requestNo", "PCR-20261201-999");
        assertThat(hidden.rows()).isEmpty();
        assertThat(hidden.totalCnt()).isZero();
        assertThat(List.of(missing.rows(), missing.totalCnt(), missing.summary())).as("D20").isEqualTo(List.of(hidden.rows(), hidden.totalCnt(), hidden.summary()));
        assertThat(hidden.conditions().keySet()).isEqualTo(missing.conditions().keySet());
        org.mockito.Mockito.verify(prices, org.mockito.Mockito.never()).detail(any());
    }

    @Test
    @DisplayName("D22: 상품 200개짜리 가격 요청도 돌려줄 50줄의 상품만 읽고, 전체 개수는 200으로 알린다")
    void bigPriceRequest() {
        String no = "PCR-20261201-001";
        List<Map<String, Object>> lines = IntStream.range(0, 200).mapToObj(i -> with(price(i, "SALE_PRICE", null, 80_000, "2026-12-10T00:00", null, "MARKDOWN", null, no), "styleId", 1000L + i)).toList();
        when(prices.brandsOfRequest(no)).thenReturn(List.of(1L));
        when(prices.detail(no)).thenReturn(row("title", "큰 요청", "rows", lines, "endChanges", List.of(row("styleNo", "MW26FWKN103", "styleId", 1L))));
        Rows r = run(new PriceTools(prices, styles, codes, CLOCK).all(), "price_request", "requestNo", no);
        assertThat(r.rows()).hasSize(50);
        assertThat(r.totalCnt()).isEqualTo(201);
        org.mockito.Mockito.verify(prices, org.mockito.Mockito.times(50)).stylePrices(anyLong());
    }

    @Test
    @DisplayName("D21: 없거나 감춘 상품은 예외를 내는 상세 조회를 부르지 않고 0건이다")
    void hiddenProduct() {
        List<AiTool> t = new SizeTools(products, codes).all();
        for (Rows r : List.of(run(t, "product_info", "styleNo", "MW26FWKN999")))
            assertThat(r.rows()).isEmpty();
        org.mockito.Mockito.verify(products, org.mockito.Mockito.never()).detail(any(), any());
    }

    private static Map<String, Object> price(long id, String type, Long color, long amt, String start, String end, String reason, String applied, String requestNo) {
        return with(row("priceHistId", id, "priceRowTypeCd", type, "styleId", 9L, "styleNo", "MW26FWKN103", "styleColorId", color, "colorNm", color == null ? null : "NV Navy", "skuId", null,
                "amount", BigDecimal.valueOf(amt), "requestNo", requestNo, "priceChangeReasonCd", reason, "endedAt", null, "revokedAt", null),
                "applyStartAt", time(start), "applyEndAt", time(end), "appliedAt", time(applied));
    }

    private static LocalDate day(String s) { return LocalDate.parse(s); }

    private static LocalDateTime time(String s) { return s == null ? null : LocalDateTime.parse(s); }

    private static Map<String, Object> with(Map<String, Object> m, Object... kv) {
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    @DisplayName("가격 요청: 지금 가격, 할인율, 돌아올 가격, 다른 예약을 한 줄에 주고 한도 초과는 저장된 근거를 옮긴다")
    void priceRequest() {
        String no = "PCR-20261201-001";
        var special = price(3, "SALE_PRICE", null, 80_000, "2026-12-10T00:00", "2026-12-20T00:00", "MARKDOWN", null, no);
        var restore = price(4, "SALE_PRICE", null, 120_000, "2026-12-20T00:00", null, "RESTORE", null, no);
        var color = price(5, "SALE_PRICE", 31L, 60_000, "2026-12-12T00:00", "2026-12-15T00:00", "MARKDOWN", null, no);
        List<Map<String, Object>> all = List.of(price(1, "LIST_PRICE", null, 120_000, "2026-09-01T00:00", null, "INITIAL", "2026-09-01T00:00", "PCR-20260901-001"),
                price(2, "SALE_PRICE", null, 120_000, "2026-09-01T00:00", null, "INITIAL", "2026-09-01T00:00", "PCR-20260901-001"), special, restore, color,
                price(6, "SALE_PRICE", null, 90_000, "2026-12-25T00:00", null, "MARKDOWN", null, "PCR-20261202-001"));
        when(prices.brandsOfRequest(no)).thenReturn(List.of(1L));
        when(prices.stylePrices(9)).thenReturn(all);
        when(prices.detail(no)).thenReturn(row("title", "연말 특가", "approvalStatusCd", "PENDING", "approvalRequired", true, "maxRequestedDiscountRt", 50, "requestDefaultDiscountLimitRt", 40, "overLimitStyleCnt", 1,
                "targetStyleCnt", 1, "requestedByAdminNm", "김하늘", "approvalComment", "비밀", "approvalBasis", JsonMapper.builder().build().readTree("[{\"스타일 ID\":9,\"최대 할인율\":50.0,\"적용 한도\":40,\"한도 초과\":\"Y\"}]"),
                "rows", List.of(special, restore, color), "endChanges", List.of()));
        AiTool tool = new PriceTools(prices, styles, codes, CLOCK).all().get(1);
        Rows r = tool.query().run(new Call(ME, Map.of("requestNo", no), null, BRAND_1));
        assertUnits(r);
        assertThat(r.rows()).hasSize(2);   // 돌아오는 줄은 따로 세지 않는다
        assertThat(r.rows().get(0)).containsEntry("currentPrice", 120_000L).containsEntry("newPrice", 80_000L).containsEntry("discountRt", new BigDecimal("33.3")).containsEntry("returnPrice", 120_000L)
                .containsEntry("returnAt", "2026-12-20T00:00").containsEntry("overLimit", "예").containsEntry("otherPlannedCnt", 1L);
        // 컬러 특가가 끝나는 12-15에는 상품 전체 특가가 돌고 있어 그 가격으로 돌아간다
        assertThat(r.rows().get(1)).containsEntry("currentPrice", 120_000L).containsEntry("returnPrice", 80_000L).containsEntry("otherPlannedCnt", 0L);
        assertThat(new PriceTools(prices, styles, codes, CLOCK).all()).allSatisfy(t -> assertThat(t.fields()).as("사람이 적은 글은 모델에도 표에도 가지 않는다").doesNotContain("title", "requestedByAdminNm", "approvalComment"));
        assertThat(r.toString()).doesNotContain("연말 특가", "비밀", "김하늘");
        assertThat(r.toString()).doesNotContain("김하늘").doesNotContain("비밀");
    }

    @Test
    @DisplayName("가격 요청: 다른 요청이 특가의 끝을 바꿨으면 그 요청의 복귀 가격을 주고, 복귀 줄이 없으면 옛 가격을 지어내지 않는다 (4번 V1)")
    void returnPriceFromAnotherRequest() {
        String no = "PCR-20261201-001", later = "PCR-20261203-002";
        var usual = price(2, "SALE_PRICE", null, 120_000, "2026-09-01T00:00", null, "INITIAL", "2026-09-01T00:00", "PCR-20260901-001");
        var special = price(3, "SALE_PRICE", null, 80_000, "2026-12-02T00:00", "2026-12-27T00:00", "MARKDOWN", "2026-12-02T00:00", no);   // 끝이 20일에서 27일로 늘었다
        var oldBack = with(price(4, "SALE_PRICE", null, 120_000, "2026-12-20T00:00", null, "RESTORE", null, no), "revokedAt", time("2026-12-03T00:00"));
        var newBack = price(5, "SALE_PRICE", null, 110_000, "2026-12-27T00:00", null, "RESTORE", null, later);
        when(prices.brandsOfRequest(no)).thenReturn(List.of(1L));
        when(prices.detail(no)).thenReturn(row("title", "특가", "rows", List.of(special, oldBack), "endChanges", List.of()));
        AiTool tool = new PriceTools(prices, styles, codes, CLOCK).all().get(1);
        when(prices.stylePrices(9)).thenReturn(List.of(newBack, oldBack, special, usual));
        assertThat(tool.query().run(new Call(ME, Map.of("requestNo", no), null, BRAND_1)).rows().getFirst()).containsEntry("returnPrice", 110_000L).containsEntry("returnAt", "2026-12-27T00:00");
        when(prices.stylePrices(9)).thenReturn(List.of(oldBack, special, usual));
        assertThat(tool.query().run(new Call(ME, Map.of("requestNo", no), null, BRAND_1)).rows().getFirst()).containsEntry("returnPrice", null).containsEntry("returnAt", null);
    }

    @Test
    @DisplayName("표시·광고 점검: 찾은 것 전부를 서버가 갖고, 모델에는 8개와 전체 개수만 간다")
    void adReview() {
        when(styles.list(anyLong(), any(), any(), any())).thenReturn(new StyleAdminService.Page(1, 20, 1, List.of(row("STYLE_NO", "MW26FWKN103", "STYLE_ID", 9L))));
        when(styles.detail(9)).thenReturn(row("style", row("STYLE_NO", "MW26FWKN103", "STYLE_NM", "Cardigan"), "content", row("SUMMARY_DESC", "Guaranteed. ".repeat(30)), "colors", List.of(),
                "missing", List.of("제조자", "실측 M", "고시 항목")));
        AdReviewChecks c = new AdReviewChecks(styles, products, prices, codes, CLOCK);
        List<AdReviewChecks.Check> checks = c.run(7, "MW26FWKN103");
        assertThat(checks.get(0).findings()).hasSize(30);
        assertThat(checks.get(1).findings()).extracting(m -> m.get("item")).containsExactly("제조자", "고시 항목");
        assertThat(checks.get(2).note()).contains("보이지 않는 상품");
        Rows r = run(c.all(), "scan_copy", "styleNo", "MW26FWKN103");
        assertThat(r.rows()).hasSize(8);
        assertThat(r.totalCnt()).isEqualTo(30);
        assertThat(c.run(7, "MW26FWKN999")).isNull();
    }

    @Test
    @DisplayName("비교 기준가: 앞 20일의 더 낮은 가격이 있었으면 다르다고 알린다")
    void priceDisplay() {
        when(styles.list(anyLong(), any(), any(), any())).thenReturn(new StyleAdminService.Page(1, 20, 1, List.of(row("STYLE_NO", "MW26FWKN103", "STYLE_ID", 9L))));
        when(styles.detail(9)).thenReturn(row("style", row("STYLE_NO", "MW26FWKN103"), "content", Map.of(), "colors", List.of(), "missing", List.of()));
        ProductDetail d = new ProductDetail();
        d.styleId = 9L;
        ProductDetail.Color col = new ProductDetail.Color();
        col.styleColorId = 31L;
        col.colorDisplayNm = "Navy";
        col.salePriceAmt = BigDecimal.valueOf(80_000);
        col.comparisonBasePriceAmt = BigDecimal.valueOf(120_000);
        d.colors.add(col);
        when(products.cards(any(), any())).thenReturn(List.of(new com.shop.product.domain.ProductCard()));
        when(products.detail(any(), any())).thenReturn(d);
        var usual = with(price(2, "SALE_PRICE", null, 120_000, "2026-09-01T00:00", null, "INITIAL", "2026-09-01T00:00", null), "endedAt", time("2026-12-01T00:00"));
        var now = price(7, "SALE_PRICE", null, 80_000, "2026-12-01T00:00", null, "MARKDOWN", "2026-12-01T00:00", null);
        AdReviewChecks c = new AdReviewChecks(styles, products, prices, codes, CLOCK);
        when(prices.stylePrices(9)).thenReturn(List.of(now, usual));
        assertThat(c.run(7, "MW26FWKN103").get(2).findings()).containsExactly(row("color", "Navy", "shownPrice", 80_000L, "basePrice", 120_000L, "lowestIn20Days", 120_000L, "ok", "맞음"));
        // 11-20~11-22에 그 컬러만 90,000원이었다: 화면의 120,000원은 앞 20일 최저가가 아니다
        var dip = with(price(8, "SALE_PRICE", 31L, 90_000, "2026-11-20T00:00", "2026-11-22T00:00", "MARKDOWN", "2026-11-20T00:00", null), "endedAt", time("2026-11-22T00:00"));
        when(prices.stylePrices(9)).thenReturn(List.of(now, dip, usual));
        assertThat(c.run(7, "MW26FWKN103").get(2).findings().getFirst()).containsEntry("lowestIn20Days", 90_000L).containsEntry("ok", "다름");
        // 21일 전에 끝난 특가는 세지 않는다
        var old = with(price(8, "SALE_PRICE", 31L, 90_000, "2026-11-01T00:00", "2026-11-11T00:00", "MARKDOWN", "2026-11-01T00:00", null), "endedAt", time("2026-11-11T00:00"));
        when(prices.stylePrices(9)).thenReturn(List.of(now, old, usual));
        assertThat(c.run(7, "MW26FWKN103").get(2).findings().getFirst()).containsEntry("ok", "맞음");
    }

    @Test
    @DisplayName("사이즈: 화면의 표와 같은 상품 실측으로만 답하고 컬러별 예외는 쓰지 않는다 (STB-74, 컬러별 표시 기록 결정 전)")
    void sizesByColor() {
        ProductDetail d = new ProductDetail();
        d.styleNo = "MW26FWKN103";
        d.sizeMeasurementJson = "{\"M\":{\"TOTAL_LENGTH\":64},\"XL\":{\"TOTAL_LENGTH\":68}}";
        for (String nm : List.of("Navy", "Cream")) {
            ProductDetail.Color c = new ProductDetail.Color();
            c.colorDisplayNm = nm;
            if (nm.equals("Navy")) c.sizeMeasurementJson = "{\"M\":{\"TOTAL_LENGTH\":64},\"XL\":{\"TOTAL_LENGTH\":66}}";
            ProductDetail.Sku k = new ProductDetail.Sku();
            k.sizeCd = "XL";
            k.purchasable = nm.equals("Cream");
            k.salePriceAmt = new BigDecimal("118000");
            c.skus.add(k);
            d.colors.add(c);
        }
        when(products.cards(SalesChannel.PC, List.of("MW26FWKN103"))).thenReturn(List.of(new com.shop.product.domain.ProductCard()));
        when(products.detail(SalesChannel.PC, "MW26FWKN103")).thenReturn(d);
        List<AiTool> t = new SizeTools(products, codes).all();
        assertThat(run(t, "product_info", "styleNo", "MW26FWKN103").rows().getFirst().get("measurements").toString()).contains("68").doesNotContain("66");
    }

    @Test
    @DisplayName("상품 정보와 비교: 실측과 소재를 주고, 모델의 몸무게는 어디에도 없다")
    void sizes() {
        ProductDetail d = new ProductDetail();
        d.styleNo = "MW26FWKN103";
        d.sizeMeasurementJson = "{\"S\":{\"CHEST_WIDTH\":52},\"M\":{\"CHEST_WIDTH\":55.5},\"L\":{\"CHEST_WIDTH\":59},\"XL\":{\"CHEST_WIDTH\":63}}";
        d.itemNoticeJson = "{\"소재\":\"Wool 100%\"}";
        ProductDetail.Color c = new ProductDetail.Color();
        c.colorDisplayNm = "Navy";
        c.fittingModelHeightCmVal = 178;
        c.fittingModelWeightKgVal = 77;
        c.fittingSizeCd = "M";
        for (String z : List.of("S", "M", "L")) {
            ProductDetail.Sku k = new ProductDetail.Sku();
            k.sizeCd = z;
            k.purchasable = !z.equals("L");
            k.salePriceAmt = new BigDecimal(z.equals("S") ? "120000" : "118000");
            c.skus.add(k);
        }
        d.colors.add(c);
        when(products.cards(SalesChannel.PC, List.of("MW26FWKN103"))).thenReturn(List.of(new com.shop.product.domain.ProductCard()));
        when(products.detail(SalesChannel.PC, "MW26FWKN103")).thenReturn(d);
        List<AiTool> t = new SizeTools(products, codes).all();
        assertUnits(run(t, "product_info", "styleNo", "MW26FWKN103"));
        assertThat(run(t, "product_info", "styleNo", "MW26FWKN103").toString()).contains("178").contains("Wool 100%").doesNotContain("77").doesNotContain("Weight");

        Rows one = run(t, "compare_products", "styleNos", "MW26FWKN103,MW26FWKN999");
        assertUnits(one);
        assertThat(one.rows()).as("보이지 않는 상품은 빠진다").singleElement().satisfies(m -> {
            assertThat(m).containsEntry("size", "S").containsEntry("sizesInStock", "S, M").containsEntry("materials", "Wool 100%").containsEntry("price", 118_000L);
            assertThat(m.get("measurements").toString()).endsWith(" cm");
        });
        assertThat(run(t, "compare_products", "styleNos", "MW26FWKN103,MW26FWKN999", "size", "XXL").rows().getFirst()).as("없는 사이즈의 실측은 비운다").doesNotContainEntry("size", "XXL");
    }

    @Test
    @DisplayName("모든 도구: 칸마다 이름표가 있고, 사람 정보 칸이 없고, 상품과 가격은 담당 브랜드 범위로 돈다")
    void contract() {
        List<AiTool> all = new ArrayList<>(stat(500));
        all.addAll(new PriceTools(prices, styles, codes, CLOCK).all());
        all.addAll(new StyleTools(styles, codes).all());
        all.addAll(new AdReviewChecks(styles, products, prices, codes, CLOCK).all());
        all.addAll(new SizeTools(products, codes).all());
        all.addAll(new com.shop.ai.agent.SimulationTools(null).all());
        assertThat(all).hasSize(16).extracting(AiTool::name).doesNotHaveDuplicates();
        for (AiTool t : all) {
            java.util.Set<String> own = t.fields();
            assertThat(AgentTexts.labels().keySet()).as(t.name()).containsAll(own);
            assertThat(own).as(t.name()).noneMatch(f -> f.matches("(?i).*(memberNo|phone|address|email|adminNm|weight).*"));
            assertThat(t.maxRows()).isBetween(1, 92);
        }
        assertThat(all).filteredOn(t -> t.menu() == null).extracting(AiTool::name).containsExactlyInAnyOrder("product_info", "compare_products");
        assertThat(all).filteredOn(t -> t.menu() != null && t.menu().startsWith("PRD_")).hasSize(8).allMatch(t -> t.scope() == AiTool.Scope.BRAND);
        assertThat(all).filteredOn(t -> !t.readOnly()).extracting(AiTool::name).containsExactlyInAnyOrder("sales_stat", "product_stat", "member_stat", "simulate_sales");
    }

    @Test
    @DisplayName("지시문이 말하는 도구는 모두 있고, 초안 칸의 이름과 글자 수가 답 검사와 같다")
    void promptsMatchTools() {
        java.util.Set<String> names = new java.util.HashSet<>(java.util.Set.of("find_products", "search_docs", "read_doc", "give_up"));
        for (List<AiTool> l : List.of(stat(500), new PriceTools(prices, styles, codes, CLOCK).all(), new StyleTools(styles, codes).all(), new SizeTools(products, codes).all(),
                new com.shop.ai.agent.OperationsTools(null, null, null, null, null, null).all(), new com.shop.ai.agent.BatchTools(null, null, Map.of(), null, null).all(), new com.shop.ai.agent.SimulationTools(null).all(), AgentRules.styleFacts())) l.forEach(t -> names.add(t.name()));
        for (String a : List.of("OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "DESIGN_DOC", "SALES_ANALYST", "BUSINESS_SIMULATOR", "PRODUCT_FINDER", "SIZE_HELPER", "PRODUCT_DRAFT", "PRICE_REVIEW", "AD_LABEL_REVIEW", "OPERATIONS_MEETING", "VIRTUAL_CUSTOMER"))
            assertThat(java.util.regex.Pattern.compile("\\b[a-z]+(?:_[a-z]+)+\\b").matcher(AgentTexts.system(a)).results().map(java.util.regex.MatchResult::group).toList()).as(a).isSubsetOf(names);
        assertThat(StyleTools.DRAFTS).hasSize(5).allSatisfy((k, f) -> assertThat(AgentTexts.system("PRODUCT_DRAFT")).contains(k + "(" + f.label() + ") " + f.maxLength()));
    }

    private static Map<String, Object> cond(Rows r) { return r.conditions(); }

    /** 숫자 칸에는 모두 단위가 있다 (구현 명세 3-0) */
    static void assertUnits(Rows r) {
        assertUnits(r.summary());
        r.rows().forEach(AiBusinessToolTest::assertUnits);
    }

    private static void assertUnits(Object v) {
        if (v instanceof Map<?, ?> m) m.forEach((k, x) -> {
            if (x instanceof Number) assertThat(AgentTexts.labels().get(k.toString())).as("단위: " + k).isNotNull().satisfies(l -> assertThat(l.unit()).as("단위: " + k).isNotNull());
            assertUnits(x);
        });
        else if (v instanceof Iterable<?> l) l.forEach(AiBusinessToolTest::assertUnits);
    }
}
