package com.shop.ai;

import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 답 검사: 자료에 있는 날짜는 날짜로만 쓸 수 있고, 날짜나 번호에 든 숫자가 업무 수치로 통과하지 않는다 (E11 후속) */
class AiAnswerDateTest {

    private static final Outcome SALES = new Outcome("sales_stat", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 9, 10, 41, 7),
            List.of(AiTool.row("date", "2026-12-05", "netSales", 300_000L, "requestNo", "PCR-20261128-017")), AiTool.row("netSales", 450_000L, "previousNetSales", 600_000L, "netSalesDiffRt", new java.math.BigDecimal("-25.0"), "cutoffTime", "14:00"),
            AiTool.row("from", "2026-11-29", "to", "2026-12-05", "previousFrom", "2026-11-22", "previousTo", "2026-11-28"), 1, false);

    private static boolean kept(String text) {
        var a = AiAnswerReader.read("{\"text\":\"" + text + "\"}", "매출 알려줘", Map.of("r1", SALES), new Rules(List.of(), Map.of(), Map.of(), Map.of(), true));
        return a != null && a.text().equals(text);
    }

    @Test
    @DisplayName("조회한 기간과 자료에 있는 날짜, 시각은 여러 가지로 써도 남는다")
    void datesAreKept() {
        for (String t : List.of("2026-11-29부터 2026-12-05까지 순매출은 450,000원입니다.", "11월 29일부터 12월 5일까지 450000원", "2026년 12월 5일이 300,000원으로 가장 높습니다.", "11월 29일~12월 5일, 7일 동안 450,000원",
                "앞 기간(2026-11-22~2026-11-28)의 600,000원보다 25% 줄었습니다.", "12월 매출은 5일에 가장 높았습니다.", "당일 출고 마감은 14:00입니다.", "오후 2시 마감입니다.", "10:41 기준", "10시 41분 기준입니다.", "12/5에 300,000원", "12-05에 300,000원"))
            assertThat(kept(t)).as(t).isTrue();
    }

    @Test
    @DisplayName("자료에 없는 날짜와 날수는 빠진다")
    void unknownDates() {
        for (String t : List.of("2026-11-30에 300,000원", "11월 30일부터 450,000원", "2025년 12월 5일", "10월 매출", "14일 동안 450,000원", "12월 29일", "15:00 마감"))
            assertThat(kept(t)).as(t).isFalse();
    }

    @Test
    @DisplayName("날짜, 시각, 요청 번호에 든 숫자를 건수나 금액으로 쓰면 빠진다")
    void datesAreNotFigures() {
        for (String t : List.of("주문은 29건입니다.", "취소가 11건 있었습니다.", "회원 2026명이 가입했습니다.", "주문 41건", "17건이 대기 중입니다.", "할인율은 12%입니다.", "22개를 팔았습니다.", "20261128원"))
            assertThat(kept(t)).as(t).isFalse();
    }

    @Test
    @DisplayName("조건의 기간에 시각이 붙어 있거나 날짜가 아니어도 답 전체를 잃지 않는다 (E11-2)")
    void conditionsWithTime() {
        for (String[] p : new String[][]{{"2026-11-29T00:00", "2026-12-05T00:00"}, {"전체", "전체"}}) {
            Outcome o = new Outcome("x", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 9, 10, 0), List.of(AiTool.row("cnt", 3)), Map.of(), AiTool.row("from", p[0], "to", p[1]), 1, false);
            var a = AiAnswerReader.read("{\"text\":\"3건입니다.\"}", "", Map.of("r1", o), new Rules(List.of(), Map.of(), Map.of(), Map.of(), true));
            assertThat(a).isNotNull();
        }
    }
}
