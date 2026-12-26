package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 물은 기간과 조회한 기간 맞대기 (STB-158 HX-18, HX-5). 오늘은 2026-12-26 토요일 */
class PeriodsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 26);

    private static String asked(String q) {
        Periods.Asked a = Periods.asked(q, TODAY);
        return a == null ? null : a.from() + "/" + a.to();
    }

    private static Outcome sales(String from, String to) {
        return new Outcome("sales_stat", null, Map.of(), null, null, null, TODAY.atTime(10, 0), List.of(), Map.of(), Map.of("from", from, "to", to), 0, false);
    }

    @Test
    @DisplayName("질문의 기간: 최근 며칠, 지난주, 이번 달, 날짜 둘, 어제 매출. 기간이 아닌 말은 짐작하지 않는다")
    void questions() {
        assertThat(asked("최근 7일 매출을 정리해 주세요")).isEqualTo("2026-12-19/2026-12-25");
        assertThat(asked("지난 2주 판매는?")).isEqualTo("2026-12-12/2026-12-25");
        assertThat(asked("지난주 매출")).isEqualTo("2026-12-14/2026-12-20");
        assertThat(asked("이번 달 매출")).isEqualTo("2026-12-01/2026-12-31");
        assertThat(asked("12월 1일부터 7일까지")).isEqualTo("2026-12-01/2026-12-07");
        assertThat(asked("2026-11-01 ~ 2026-11-07 매출")).isEqualTo("2026-11-01/2026-11-07");
        assertThat(asked("어제 매출은?")).isEqualTo("2026-12-25/2026-12-25");
        assertThat(asked("오늘 할 일을 알려 주세요")).isNull();
        assertThat(asked("회의 준비해줘")).isNull();
        assertThat(asked("13월 40일부터 50일까지")).isNull();
    }

    @Test
    @DisplayName("같은 기간인가: 최근 7일은 어제나 오늘까지 7일, 끝나지 않은 달은 어제까지만 읽어도 맞다")
    void same() {
        Periods.Asked week = Periods.asked("최근 7일", TODAY), month = Periods.asked("이번 달", TODAY);
        assertThat(week.same(TODAY.minusDays(7), TODAY.minusDays(1), TODAY)).isTrue();
        assertThat(week.same(TODAY.minusDays(6), TODAY, TODAY)).isTrue();
        assertThat(week.same(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 7), TODAY)).isFalse();
        assertThat(week.same(TODAY.minusDays(14), TODAY.minusDays(1), TODAY)).isFalse();
        assertThat(month.same(LocalDate.of(2026, 12, 1), TODAY.minusDays(1), TODAY)).isTrue();
        assertThat(month.same(LocalDate.of(2026, 12, 5), TODAY.minusDays(1), TODAY)).isFalse();
    }

    @Test
    @DisplayName("글의 기간이 조회한 기간과 다르면 실제 날짜로 바꾼다")
    void honest() {
        assertThat(Periods.honest("최근 7일의 매출입니다.", List.of(sales("2026-11-01", "2026-11-07")))).isEqualTo("2026-11-01 ~ 2026-11-07의 매출입니다.");
        assertThat(Periods.honest("오늘 매출은 0원입니다.", List.of(sales("2026-12-18", "2026-12-24")))).doesNotContain("오늘");
        assertThat(Periods.honest("최근 7일의 매출입니다.", List.of(sales("2026-12-19", "2026-12-25")))).isEqualTo("최근 7일의 매출입니다.");
        assertThat(Periods.honest("최근 7일의 매출입니다.", List.of())).isEqualTo("최근 7일의 매출입니다.");
    }
}
