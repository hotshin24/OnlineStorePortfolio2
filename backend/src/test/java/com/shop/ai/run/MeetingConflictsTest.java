package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer.Conflict;
import com.shop.ai.answer.AiAnswer.Side;
import com.shop.ai.run.MeetingConflicts.Seen;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.shop.ai.tool.AiTool.row;
import static org.assertj.core.api.Assertions.assertThat;

/** 갈린 판단의 규칙. 정답은 docs/AI서비스검토/13_기술검토.md 11장의 C1~C9다 */
class MeetingConflictsTest {

    private static final String A = "MW26FWCT901", B = "MW26FWCT902";
    private static final String LOW = "할인 요청이 있는데 재고가 적음", WELL = "할인 요청이 있는데 이미 잘 팔림", BOTH = "잘 팔리는데 재고가 적음";

    private static Seen price(String no, String status) {
        return new Seen("가격 결재 도우미", "price_requests", List.of(row("requestNo", "PCR-20261220-001", "styleNo", no, "approvalStatus", status, "styleCnt", 1, "maxDiscountRt", new BigDecimal("60.0"))), true);
    }

    private static Seen rank(String no, int rank) { return new Seen("매출 분석 도우미", "product_stat", List.of(row("rank", rank, "name", "코트", "styleNo", no, "soldQty", 12L)), true); }

    private static Seen stock(String no, boolean complete, long... qty) {
        List<Map<String, Object>> l = new ArrayList<>();
        for (int i = 0; i < qty.length; i++) l.add(row("warehouse", "이천", "styleNo", no, "color", "Black", "size", "S" + i, "orderableQty", qty[i]));
        return new Seen("운영 도우미", "stock_search", l, complete);
    }

    private static List<String> pairs(Seen... s) { return MeetingConflicts.find(List.of(s), 5).stream().map(Conflict::pair).toList(); }

    @Test
    @DisplayName("C1~C5, C9: 짝마다 맞음과 안 맞음. 경계(10위, 5장)는 들어가고, 승인된 요청은 빠지고, 품절도 적은 재고다")
    void pairs() {
        assertThat(pairs(price(A, "결재 대기"), rank(A, 1), stock(A, true, 3, 40, 52))).containsExactly(LOW, WELL, BOTH);
        assertThat(pairs(price(A, "결재 대기"), stock(A, true, 80, 120, 129))).isEmpty();
        assertThat(pairs(rank(A, 10), stock(A, true, 5, 30))).containsExactly(BOTH);
        assertThat(pairs(rank(A, 11), stock(A, true, 6, 30))).isEmpty();
        assertThat(pairs(rank(A, 11), stock(A, true, 5))).isEmpty();
        assertThat(pairs(price(A, "승인"), rank(A, 1), stock(A, true, 3))).containsExactly(BOTH);
        assertThat(pairs(price(A, "결재 대기"), rank(A, 1), stock(A, true, 0, 40))).containsExactly(LOW, WELL, BOTH);
    }

    @Test
    @DisplayName("C6~C8: 일부 창고만 봤거나 다 읽지 못한 재고, 빠진 부분, 이름만 같은 상품으로는 만들지 않는다")
    void notEnough() {
        assertThat(pairs(price(A, "결재 대기"), rank(A, 1), stock(A, false, 3))).containsExactly(WELL);
        assertThat(pairs(rank(A, 1), stock(A, true, 3))).containsExactly(BOTH);
        assertThat(pairs(price(A, "결재 대기"), rank(B, 1), stock(A, true, 100))).isEmpty();
        assertThat(MeetingConflicts.find(List.of(), 5)).isEmpty();
    }

    private static com.shop.ai.tool.AiToolGate.Outcome outcome(boolean all, boolean truncated, Map<String, Object> args, List<Map<String, Object>> rows) {
        return new com.shop.ai.tool.AiToolGate.Outcome("stock_search", null, args, null, new com.shop.ai.tool.AiTool.Warehouses(all, List.of(1L)), null, null, rows, Map.of(), Map.of(), rows.size(), truncated);
    }

    @Test
    @DisplayName("조회 결과에서 꺼내기: 답이 고른 줄이 아니라 조회한 줄 모두를 견준다 (HX-11). 품절만, 일부 창고, 잘린 조회는 다 본 것이 아니다")
    void seen() {
        List<Map<String, Object>> rows = List.of(row("warehouse", "이천", "styleNo", A, "color", "Black", "size", "L", "orderableQty", 0L), row("warehouse", "부산", "styleNo", A, "color", "Black", "size", "L", "orderableQty", 60L),
                row("warehouse", "이천", "styleNo", B, "color", "Black", "size", "L", "orderableQty", 1L));
        Seen s = MeetingConflicts.seen("운영 도우미", outcome(true, false, Map.of(), rows), List.of(0));
        assertThat(s.complete()).isTrue();
        assertThat(s.rows()).hasSize(3);
        assertThat(pairs(price(A, "결재 대기"), s)).isEmpty();
        assertThat(MeetingConflicts.seen("운영 도우미", outcome(true, false, Map.of("soldOut", "Y"), rows), List.of(0)).complete()).isFalse();
        assertThat(MeetingConflicts.seen("운영 도우미", outcome(false, false, Map.of(), rows), List.of(0)).complete()).isFalse();
        assertThat(MeetingConflicts.seen("운영 도우미", outcome(true, true, null, rows), List.of(0)).complete()).isFalse();
    }

    @Test
    @DisplayName("견주지 못한 것: 빠진 자료마다 까닭을 적고, 다 있으면 비어 있다")
    void notCompared() {
        assertThat(MeetingConflicts.notCompared(List.of())).hasSize(3);
        assertThat(MeetingConflicts.notCompared(List.of(price(A, "결재 대기"), rank(A, 1), stock(A, false, 3)))).singleElement().satisfies(x -> assertThat(x).contains("일부 창고만"));
        assertThat(MeetingConflicts.notCompared(List.of(price(A, "결재 대기"), rank(A, 1), stock(A, true, 3)))).isEmpty();
        assertThat(MeetingConflicts.notCompared(List.of(price(A, "승인"), rank(A, 1), stock(A, true, 3)))).as("결재를 기다리는 요청이 없으면 그렇다고 적는다").singleElement().satisfies(x -> assertThat(x).contains("결재를 기다리는 것이 없어"));
    }

    @Test
    @DisplayName("같은 사이즈는 창고를 더해서 보고, 사실의 글은 서버가 조회한 값으로 만든다")
    void sumsWarehouses() {
        Seen two = new Seen("운영 도우미", "stock_search", List.of(row("warehouse", "이천", "styleNo", A, "color", "Black", "size", "L", "orderableQty", 3L), row("warehouse", "부산", "styleNo", A, "color", "Black", "size", "L", "orderableQty", 60L),
                row("warehouse", "이천", "styleNo", A, "color", "Black", "size", "M", "orderableQty", 1L), row("warehouse", "부산", "styleNo", A, "color", "Black", "size", "M", "orderableQty", 2L)), true);
        assertThat(MeetingConflicts.find(List.of(price(A, "결재 대기"), two), 5)).singleElement().satisfies(c -> {
            assertThat(c.styleNo()).isEqualTo(A);
            assertThat(c.sides()).extracting(Side::fact).containsExactly("가격 변경 요청 PCR-20261220-001, 최대 할인율 60.0%, 결재 대기", "재고 Black / M 3장 (주문 가능)");
            assertThat(c.sides().getLast().stock()).as("옵션 하나의 수와 상품 전체의 수를 따로 준다").satisfies(s -> {
                assertThat(s.options()).containsExactly(new com.shop.ai.answer.AiAnswer.Option("Black", "M", 3));
                assertThat(s.totalQty()).isEqualTo(66);
                assertThat(s.optionCnt()).isEqualTo(2);
            });
        });
    }

    @Test
    @DisplayName("할인과 순위의 값도 이름이 있는 칸으로 준다: 한도는 요청 상세를 읽었을 때만 있다")
    void typedValues() {
        Seen one = new Seen("가격 결재", "price_request", List.of(row("styleNo", A, "styleMaxDiscountRt", 60, "styleLimitRt", 50, "overLimit", "예")), true, null, null, row("requestNo", "PCR-20261220-009", "approvalStatus", "결재 대기"));
        Seen rank = new Seen("매출 분석", "product_stat", List.of(row("styleNo", A, "rank", 1, "soldQty", 12, "salesAmt", 900_000)), true, "2026-12-20 ~ 2026-12-26", null, java.util.Map.of());
        assertThat(MeetingConflicts.find(List.of(one, rank), 5)).singleElement().satisfies(c -> {
            assertThat(c.sides().getFirst().discounts()).singleElement().satisfies(d -> assertThat(d.requestNo() + " " + d.maxDiscountRt() + " " + d.limitRt() + " " + d.overLimit()).isEqualTo("PCR-20261220-009 60 50 true"));
            assertThat(c.sides().getLast().ranks()).singleElement().satisfies(r -> assertThat(r.rank() + " " + r.soldQty() + " " + r.salesAmt() + " " + r.from() + " " + r.to()).isEqualTo("1 12 900000 2026-12-20 2026-12-26"));
        });
        assertThat(MeetingConflicts.find(List.of(price(A, "결재 대기"), rank), 5)).singleElement().satisfies(c -> assertThat(c.sides().getFirst().discounts().getFirst().limitRt()).isNull());
        assertThat(MeetingConflicts.waiting(List.of(price(A, "결재 대기"), rank))).hasSize(1);
        assertThat(MeetingConflicts.waiting(List.of(price(A, "승인")))).isEmpty();
        assertThat(MeetingConflicts.rankings(List.of(rank))).singleElement().satisfies(r -> assertThat(r.rows()).singleElement().satisfies(x -> assertThat(x.styleNo() + x.rank()).isEqualTo(A + "1")));
    }
}
