package com.shop.stat;

import com.shop.ai.agent.StatTools;
import com.shop.ai.answer.MeetingWords;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate.Outcome;
import com.shop.common.code.CodeCache;
import com.shop.stat.api.AdminStatController;
import com.shop.stat.mapper.StatMapper;
import com.shop.stat.service.StatService;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** 누락된 날짜와 실제 0건 날짜를 구분하고 API와 사람에게 같은 한계를 알린다. DB·모델 없이. */
class StatCoverageTest {
    private static final LocalDate FROM = LocalDate.of(2026, 12, 14), TO = FROM.plusDays(6), TODAY = LocalDate.of(2026, 12, 26);
    private static final Clock CLOCK = Clock.fixed(TODAY.atTime(12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul"));
    private final StatMapper mapper = mock(StatMapper.class);
    private final StatProperties props = new StatProperties(366, 366, 92, 500);
    private final StatService stats = new StatService(mapper, props, null, null, null, CLOCK);

    private List<LocalDate> dates() { return FROM.datesUntil(TO.plusDays(1)).toList(); }
    private static Map<String, Object> sale(LocalDate date, long amount) {
        return Map.of("SALES_DT", date, "SALES_CHANNEL_CD", "PC", "NET_SALES_AMT", amount, "PAID_ORDER_CNT", amount == 0 ? 0L : 1L);
    }
    private AiTool.Rows sales(boolean compare) {
        return new StatTools(stats, props, mock(CodeCache.class), CLOCK).all().stream().filter(t -> t.name().equals("sales_stat")).findFirst().orElseThrow()
                .query().run(new AiTool.Call(null, compare ? Map.of("from", FROM, "to", TO, "compare", "Y") : Map.of("from", FROM, "to", TO), null, null));
    }
    private Outcome outcome(String tool, AiTool.Rows r) {
        return new Outcome(tool, null, Map.of(), null, null, null, LocalDateTime.now(CLOCK), r.rows(), r.summary(), r.conditions(), r.totalCnt(), false);
    }

    @Test
    void salesLateDatesExposeReaggregationAndDoNotInventZeroRows() {
        when(mapper.salesDates(FROM, TO)).thenReturn(List.of(FROM));
        when(mapper.salesCreationDates(FROM, TO)).thenReturn(List.of(Map.of("STAT_DT", FROM, "CREATED_DT", TODAY)));
        var report = stats.salesReport(FROM, TO, "APP");
        assertThat(report.rows()).isEmpty();
        assertThat(report.coverage().missingDates()).containsExactlyElementsOf(dates().subList(1, 7));
        assertThat(report.lateDates()).containsExactly(new StatService.LateDate(FROM, TODAY));
    }

    @Test
    void productLateDatesExposeStoredRowsEvenWithEmptyRanking() {
        when(mapper.productDates(FROM, TO)).thenReturn(dates());
        when(mapper.productCreationDates(FROM, TO)).thenReturn(List.of(Map.of("STAT_DT", TO, "CREATED_DT", TODAY)));
        var report = stats.productsReport(FROM, TO, "STYLE", 10);
        assertThat(report.rows()).isEmpty();
        assertThat(report.coverage().missingDates()).isEmpty();
        assertThat(report.lateDates()).containsExactly(new StatService.LateDate(TO, TODAY));
    }

    @Test
    void fourMissingDaysAreVisibleInApiToolAndMeeting() {
        List<LocalDate> present = dates().subList(4, 7);
        when(mapper.salesDates(FROM, TO)).thenReturn(present);
        when(mapper.findSales(FROM, TO)).thenReturn(present.stream().map(d -> sale(d, 100L)).toList());
        var report = new AdminStatController(stats).sales(FROM, TO, null);
        assertThat(report.coverage().missingDates()).containsExactlyElementsOf(dates().subList(0, 4));
        assertThat(report.rows()).hasSize(3);
        AiTool.Rows r = sales(true);
        assertThat(r.summary()).containsEntry("netSales", 300L).doesNotContainKeys("netSalesDiffRt", "orderCntDiffRt", "previousNetSales");
        String warning = "이 기간 가운데 4일은 집계가 없어 빠졌습니다";
        assertThat(r.conditions().get("coverageNote")).isEqualTo(warning);
        Outcome o = outcome("sales_stat", r);
        assertThat(MeetingWords.text(List.of(o), n -> MeetingWords.Goods.UNKNOWN)).contains(warning, "300원").doesNotContain("%");
        assertThat(MeetingWords.key(List.of(o), n -> MeetingWords.Goods.UNKNOWN)).contains(warning);
    }

    @Test
    void zeroOrdersAndChannelWithoutSalesAreCovered() {
        when(mapper.salesDates(FROM, TO)).thenReturn(dates());
        when(mapper.findSales(FROM, TO)).thenReturn(dates().stream().map(d -> sale(d, 0)).toList());
        assertThat(new AdminStatController(stats).sales(FROM, TO, "APP").coverage().missingDates()).isEmpty();
        AiTool.Rows r = sales(false);
        assertThat(r.summary()).containsEntry("netSales", 0L);
        assertThat(r.conditions()).doesNotContainKey("coverageNote");
        assertThat(MeetingWords.text(List.of(outcome("sales_stat", r)), n -> MeetingWords.Goods.UNKNOWN)).contains("집계된 매출이 없습니다").doesNotContain("빠졌습니다");
    }

    @Test
    void completeSalesKeepAmountsAndComparison() {
        LocalDate beforeFrom = FROM.minusDays(7), beforeTo = FROM.minusDays(1);
        when(mapper.salesDates(FROM, TO)).thenReturn(dates());
        when(mapper.salesDates(beforeFrom, beforeTo)).thenReturn(beforeFrom.datesUntil(FROM).toList());
        when(mapper.findSales(FROM, TO)).thenReturn(dates().stream().map(d -> sale(d, 200)).toList());
        when(mapper.findSales(beforeFrom, beforeTo)).thenReturn(beforeFrom.datesUntil(FROM).map(d -> sale(d, 100)).toList());
        AiTool.Rows r = sales(true);
        assertThat(r.summary()).containsEntry("netSales", 1400L).containsEntry("previousNetSales", 700L)
                .containsEntry("netSalesDiffRt", new java.math.BigDecimal("100.0"));
        assertThat(r.conditions()).doesNotContainKey("coverageNote");
    }

    @Test
    void recalculatedYesterdayMatchesReturnedSalesAndAllowsComparison() {
        // 7일 이하의 비교 대상은 7일 전 같은 요일이다(AI-207). 금액 기대값은 유지한다.
        LocalDate yesterday = TODAY.minusDays(1), before = yesterday.minusDays(7);
        when(mapper.calcSales(eq(yesterday), eq(yesterday), any())).thenReturn(List.of(sale(yesterday, 10_000L)));
        when(mapper.salesDates(before, before)).thenReturn(List.of(before));
        when(mapper.findSales(before, before)).thenReturn(List.of(sale(before, 5_000L)));
        var report = new AdminStatController(stats).sales(yesterday, yesterday, null);
        assertThat(report.rows()).singleElement().satisfies(r -> assertThat(r).containsEntry("netSalesAmt", 10_000L).containsEntry("live", true));
        assertThat(report.coverage().missingDates()).isEmpty();
        assertThat(report.coverage().liveDate()).isNull();
        AiTool.Rows r = new StatTools(stats, props, mock(CodeCache.class), CLOCK).all().stream().filter(t -> t.name().equals("sales_stat")).findFirst().orElseThrow()
                .query().run(new AiTool.Call(null, Map.of("from", yesterday, "to", yesterday, "compare", "Y"), null, null));
        assertThat(r.summary()).containsEntry("netSales", 10_000L).containsEntry("previousNetSales", 5_000L).containsEntry("netSalesDiffRt", new java.math.BigDecimal("100.0"));
        assertThat(r.conditions()).doesNotContainKeys("coverageNote", "previousNote");
        assertThat(r.conditions()).containsEntry("previousFrom", before.toString()).containsEntry("previousTo", before.toString());
        verify(mapper).findSales(before, before);
        assertThat(stats.salesCoverage(yesterday, TODAY).missingDates()).isEmpty();
        assertThat(stats.salesCoverage(yesterday, TODAY).liveDate()).isEqualTo(TODAY);
    }

    @Test
    void recalculatedYesterdayIsAlsoCoveredForMembersAndProducts() {
        LocalDate yesterday = TODAY.minusDays(1);
        assertThat(stats.memberCoverage(yesterday, yesterday).missingDates()).isEmpty();
        assertThat(stats.productCoverage(yesterday, yesterday).missingDates()).isEmpty();
        assertThat(stats.unconfirmedProductDays(yesterday, yesterday)).isZero();
    }

    @Test
    void absentYesterdayRemainsMissingAfterBatchSuccess() {
        LocalDate yesterday = TODAY.minusDays(1);
        when(mapper.aggregated(StatService.JOB_STAT, yesterday)).thenReturn(true);
        assertThat(stats.salesCoverage(yesterday, yesterday).missingDates()).containsExactly(yesterday);
    }

    @Test
    void memberLateDatesUseLatestCreationAcrossChannels() {
        when(mapper.memberDates(FROM, TO)).thenReturn(List.of(
                Map.of("STAT_DT", FROM, "CREATED_DT", FROM.plusDays(1)),
                Map.of("STAT_DT", TO, "CREATED_DT", TODAY)));
        var report = new AdminStatController(stats).members(FROM, TO, "APP");
        assertThat(report.coverage().missingDates()).containsExactlyElementsOf(dates().subList(1, 6));
        assertThat(report.lateDates()).containsExactly(new StatService.LateDate(TO, TODAY));
        assertThat(report.rows()).isEmpty();
    }

    @Test
    void missingProductCoverageWarnsEvenWhenRankingIsEmpty() {
        when(mapper.productDates(FROM, TO)).thenReturn(dates().subList(1, 7));
        assertThat(new AdminStatController(stats).products(FROM, TO, "STYLE", 10).coverage().missingDates()).containsExactly(FROM);
        AiTool.Rows r = new StatTools(stats, props, mock(CodeCache.class), CLOCK).all().stream().filter(t -> t.name().equals("product_stat")).findFirst().orElseThrow()
                .query().run(new AiTool.Call(null, Map.of("from", FROM, "to", TO, "compare", "Y"), null, null));
        assertThat(r.summary()).doesNotContainKey("movers");
        assertThat(MeetingWords.text(List.of(outcome("product_stat", r)), n -> MeetingWords.Goods.UNKNOWN)).contains("이 기간 가운데 1일은 집계가 없어 빠졌습니다").doesNotContain("팔린 상품이 없습니다");
    }
}
