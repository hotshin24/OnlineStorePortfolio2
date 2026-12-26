package com.shop.stat;

import com.shop.stat.mapper.StatMapper;
import com.shop.stat.service.StatExcel;
import com.shop.stat.service.StatService;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/** DB 없이 출처 범위의 전달·날짜 경계와 실제 XLSX 내용을 확인한다. */
public class StatisticsOnlyNoticeTest {
    private static final LocalDate FROM = LocalDate.of(2023, 12, 30), TO = LocalDate.of(2024, 1, 2);
    private final AtomicInteger sourceCalls = new AtomicInteger();
    private StatService service(List<LocalDate> source) {
        StatMapper mapper = (StatMapper) Proxy.newProxyInstance(StatMapper.class.getClassLoader(), new Class<?>[]{StatMapper.class}, (p, m, a) -> {
            if (m.getName().equals("statisticsOnlyDates")) {
                sourceCalls.incrementAndGet();
                LocalDate from = (LocalDate) a[0], to = (LocalDate) a[1];
                return source.stream().filter(d -> !d.isBefore(from) && !d.isAfter(to)).toList();
            }
            if (m.getReturnType() == boolean.class) return true;
            return List.of();
        });
        return new StatService(mapper, new StatProperties(366,366,92,500), null,null,null,
                Clock.fixed(Instant.parse("2026-12-27T03:00:00Z"), ZoneOffset.UTC));
    }
    @Test
    public void mixedYearRangeKeepsOnlyServerDatesForAllThreeReports() {
        var stats = service(List.of(FROM.plusDays(1), FROM, FROM));
        var expected = List.of(new StatService.SourceRange(FROM, FROM.plusDays(1)));
        assertEquals(expected, stats.salesReport(FROM, TO, null).coverage().statisticsOnlyRanges());
        assertEquals(expected, stats.membersReport(FROM, TO, null).coverage().statisticsOnlyRanges());
        assertEquals(expected, stats.productsReport(FROM, TO, "STYLE", 10).coverage().statisticsOnlyRanges());
        assertEquals(List.of(), stats.salesCoverage(TO, TO).statisticsOnlyRanges());
    }
    @Test
    public void disjointDatesDoNotLabelTheGapAndMissingIsSeparate() {
        var coverage = service(List.of(FROM, TO)).salesCoverage(FROM, TO);
        assertEquals(List.of(new StatService.SourceRange(FROM, FROM), new StatService.SourceRange(TO, TO)), coverage.statisticsOnlyRanges());
        assertEquals(4, coverage.missingDates().size());
        assertNull(coverage.liveDate());
    }
    @Test
    public void todayDoesNotQueryStoredSourceAndEmptyMeansNoNotice() {
        assertTrue(service(List.of()).salesCoverage(FROM, TO).statisticsOnlyRanges().isEmpty());
        int previous = sourceCalls.get();
        LocalDate today = LocalDate.of(2026,12,27);
        var coverage = service(List.of(today)).salesCoverage(today,today);
        assertEquals(previous, sourceCalls.get());
        assertTrue(coverage.statisticsOnlyRanges().isEmpty());
        assertEquals(today, coverage.liveDate());
    }
    @Test
    public void workbookPreservesNumbersAndAddsNoticeOnlyWhenProvided() throws Exception {
        var cols = List.of(new StatExcel.Col("amount", "금액"));
        List<Map<String,Object>> rows = List.of(Map.of("amount", 123L));
        String note = "2023-12-30 ~ 2023-12-31: 이 기간은 통계만 있는 가상 자료입니다.";
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(StatExcel.write("sales",cols,rows,List.of(note))))) {
            assertEquals(2, wb.getNumberOfSheets());
            assertEquals(123d, wb.getSheetAt(0).getRow(1).getCell(0).getNumericCellValue());
            assertEquals(note, wb.getSheet("자료 안내").getRow(1).getCell(0).getStringCellValue());
        }
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(StatExcel.write("sales",cols,rows)))) {
            assertEquals(1, wb.getNumberOfSheets());
        }
    }
    public static void main(String[] args) throws Exception {
        var test = new StatisticsOnlyNoticeTest();
        test.mixedYearRangeKeepsOnlyServerDatesForAllThreeReports();
        test.disjointDatesDoNotLabelTheGapAndMissingIsSeparate();
        test.todayDoesNotQueryStoredSourceAndEmptyMeansNoNotice();
        test.workbookPreservesNumbersAndAddsNoticeOnlyWhenProvided();
        System.out.println("StatisticsOnlyNoticeTest: 4 passed (no DB)");
    }
}
