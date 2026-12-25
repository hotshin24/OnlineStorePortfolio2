package com.shop.ai.run;

import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** 회의실이 맞대는 자료가 오래됐거나, 빠졌거나, 서로 어긋날 때 (12번 적대적 시험). 규칙만 본다: 모델과 DB 없음 */
class AiMeetingDataTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 28, 10, 0);
    private static final String NO = "MW26FWCT101";

    private static MeetingConflicts.Seen seen(String agent, String tool, LocalDateTime at, Map<String, Object> conditions, List<Map<String, Object>> rows, boolean cut) {
        Outcome o = new Outcome(tool, null, Map.of(), null, new AiTool.Warehouses(true, List.of()), null, at, rows, Map.of(), conditions, rows.size(), cut);
        return MeetingConflicts.seen(agent, o, IntStream.range(0, rows.size()).boxed().toList());
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static final MeetingConflicts.Seen PRICE = seen("가격 결재", "price_requests", NOW, Map.of(), List.of(row("requestNo", "PCR-1", "styleNo", NO, "styleCnt", 1, "maxDiscountRt", new BigDecimal("60"), "approvalStatus", "결재 대기")), false);

    private static MeetingConflicts.Seen rank(String agent, int rank, Object qty, String from) { return seen(agent, "product_stat", NOW, Map.of("from", from, "to", "2026-12-27"), List.of(row("rank", rank, "styleNo", NO, "soldQty", qty)), false); }

    private static MeetingConflicts.Seen stock(LocalDateTime at, Object qty, boolean cut) { return seen("운영 도우미", "stock_search", at, Map.of(), List.of(row("styleNo", NO, "color", "Black", "size", "M", "orderableQty", qty)), cut); }

    @Test
    @DisplayName("빠진 조회는 밝힌다: 재고를 일부만 읽었으면 적다고도 넉넉하다고도 하지 않고, 순위나 요청이 없으면 견주지 못했다고 한다")
    void missing() {
        assertThat(MeetingConflicts.find(List.of(PRICE, stock(NOW, 3, true)), 5)).isEmpty();
        assertThat(MeetingConflicts.notCompared(List.of(PRICE, stock(NOW, 3, true)))).anyMatch(s -> s.contains("재고를 일부만")).anyMatch(s -> s.contains("판매 순위가 답에 없어"));
        assertThat(MeetingConflicts.notCompared(List.of(stock(NOW, 3, false)))).anyMatch(s -> s.contains("가격 변경 요청 목록이 답에 없어"));
        assertThat(MeetingConflicts.notCompared(List.of())).hasSize(3);
    }

    @Test
    @DisplayName("이미 결재가 끝난 요청, 11위 밖의 상품은 짝이 되지 않는다")
    void notConflicts() {
        var done = seen("가격 결재", "price_requests", NOW, Map.of(), List.of(row("requestNo", "PCR-1", "styleNo", NO, "styleCnt", 1, "maxDiscountRt", new BigDecimal("60"), "approvalStatus", "승인")), false);
        assertThat(MeetingConflicts.find(List.of(done, stock(NOW, 100, false), rank("매출 분석", 1, 2, "2026-12-21")), 5)).isEmpty();
        assertThat(MeetingConflicts.find(List.of(PRICE, rank("매출 분석", 11, 1, "2026-12-21")), 5)).isEmpty();
    }

    @Test
    @DisplayName("HX-15 같은 상품의 순위가 두 조회에서 다르면(7일은 1위, 30일은 9위): 먼저 온 것만 말없이 쓰지 말고 기간을 함께 적어야 한다")
    void twoRanks() {
        String shown = MeetingConflicts.find(List.of(PRICE, rank("매출 분석", 1, 2, "2026-12-21"), rank("매출 분석", 9, 14, "2026-11-28")), 5).toString();
        assertThat(shown).as(shown).containsAnyOf("2026-12-21", "9위", "7일");
    }

    @Test
    @DisplayName("HX-15 수량을 읽지 못한 줄(값 없음)을 0장으로 읽어 '재고가 적음'이라고 하면 안 된다")
    void unknownQty() {
        assertThat(MeetingConflicts.find(List.of(PRICE, stock(NOW, null, false)), 5)).isEmpty();
    }

    @Test
    @DisplayName("HX-15 판매 수량이 없는 줄은 화면에 'null장'이라고 나오면 안 된다")
    void nullShown() {
        assertThat(MeetingConflicts.find(List.of(PRICE, rank("매출 분석", 1, null, "2026-12-21")), 5).toString()).doesNotContain("null장");
    }

    @Test
    @DisplayName("HX-15 두 도우미가 같은 재고를 다른 시각에 읽어 값이 다르면(3장과 40장): 하나만 고르지 말고 다르다고 밝혀야 한다")
    void twoStocks() {
        var early = stock(NOW.minusMinutes(20), 3, false);
        var late = seen("매일 검증 해설", "stock_search", NOW, Map.of(), List.of(row("styleNo", NO, "color", "Black", "size", "M", "orderableQty", 40)), false);
        var both = List.of(PRICE, early, late);
        String shown = MeetingConflicts.find(both, 5) + " " + MeetingConflicts.notCompared(both);
        assertThat(shown).as(shown).containsAnyOf("40", "다르", "시각");
    }
}
