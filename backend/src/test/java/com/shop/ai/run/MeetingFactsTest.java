package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer.ProductFacts;
import com.shop.ai.answer.AiAnswer.Subject;
import com.shop.ai.answer.MeetingWords.Goods;
import com.shop.ai.run.MeetingConflicts.Seen;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static com.shop.ai.tool.AiTool.row;
import static org.assertj.core.api.Assertions.assertThat;

/** 회차의 결론과 범위. 질문의 글이 아니라 이번에 돌아온 자료와 앞 회차의 값으로 달라진다 */
class MeetingFactsTest {

    private static final String A = "MW26FWCT901", NOW = "[지금 2026-12-26 09:00 토요일]\n";
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 26, 9, 0);

    private static Seen price() {
        return new Seen("가격 결재 도우미", "price_requests", List.of(row("requestNo", "PCR-20261220-001", "styleNo", A, "approvalStatus", "결재 대기", "styleCnt", 1, "maxDiscountRt", new BigDecimal("60.0"))), true);
    }

    private static Seen rank(int rank, long sold) {
        return new Seen("매출 분석 도우미", "product_stat", List.of(row("rank", rank, "name", "코트", "styleNo", A, "soldQty", sold)), true, "2026-12-19 ~ 2026-12-25", AT, Map.of("from", "2026-12-19", "to", "2026-12-25"));
    }

    private static Seen stock(long least, long other) {
        return new Seen("운영 도우미", "stock_search", List.of(row("styleNo", A, "color", "Brown", "size", "L", "orderableQty", least), row("styleNo", A, "color", "Black", "size", "M", "orderableQty", other)), true, null, AT, Map.of());
    }

    private static List<ProductFacts> facts(JsonNode previous, Seen... seen) { return MeetingFacts.of(List.of(A), List.of(seen), 5, no -> new Goods("Coat", "벌"), previous, "최근 7일", List.of(), null, java.util.Set.of("PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT")); }

    private static JsonNode saved(List<ProductFacts> products) { return AiRunStore.JSON.valueToTree(Map.of("products", products)); }

    @Test
    @DisplayName("2차의 결론은 1차와 다른 글이고, 앞 회차와 같은 값은 같다고, 달라진 값은 달라졌다고 말한다")
    void nextTurn() {
        List<ProductFacts> first = facts(null, price(), rank(1, 1), stock(3, 40));
        String one = first.getFirst().conclusion();
        assertThat(one).contains("1벌 판매로 판매 금액 1위", "60% 할인 요청", "Brown / L", "3벌");

        String same = facts(saved(first), rank(1, 1), stock(3, 40)).getFirst().conclusion();
        assertThat(same).isNotEqualTo(one).contains("앞 회차와 같은 1위", "1벌 판매", "앞 회차와 같은 3벌").endsWith("할인 여부는 이 사실을 보고 결정해 주세요.");

        String moved = facts(saved(first), rank(4, 9), stock(1, 40)).getFirst().conclusion();
        assertThat(moved).contains("1위에서 4위로 바뀌었습니다", "3벌에서 1벌로 바뀌었습니다");
        for (String s : List.of(one, same, moved)) assertThat(s).doesNotContain("승인", "반려", "좋습니다", "충분");
    }

    @Test
    @DisplayName("이번에 읽지 않은 것은 말하지 않는다. 다 읽지 못한 재고도 말하지 않는다")
    void onlyWhatWasRead() {
        JsonNode first = saved(facts(null, price(), rank(1, 12), stock(3, 40)));
        assertThat(facts(first, rank(1, 12)).getFirst().conclusion()).contains("1위").doesNotContain("재고", "벌입니다");
        assertThat(facts(first, new Seen("운영 도우미", "stock_search", stock(3, 40).rows(), false, null, AT, Map.of()))).isEmpty();
        assertThat(facts(null)).isEmpty();
        assertThat(facts(AiRunStore.JSON.readTree("{\"products\":[{\"styleNo\":\"" + A + "\",\"stock\":\"옛 모양\"}]}"), stock(3, 40)).getFirst().conclusion()).contains("3벌");
    }

    @Test
    @DisplayName("부르지 않은 도우미의 몫은 서버가 견주려고 읽었어도 결론에 말하지 않는다. 값은 칸에 남는다")
    void onlyCalled() {
        ProductFacts p = MeetingFacts.of(List.of(A), List.of(price(), rank(1, 1), stock(3, 40)), 5, no -> new Goods("Coat", "벌"), null, "최근 7일", List.of(), null, java.util.Set.of("PRICE_REVIEW")).getFirst();
        assertThat(p.conclusion()).contains("60% 할인 요청").doesNotContain("1위", "재고");
        assertThat(p.stock()).isNotNull();
    }

    @Test
    @DisplayName("대안의 금액: 가정을 밝히고 차이만 적는다. 어느 쪽이 낫다고 하지 않는다")
    void compare() {
        assertThat(MeetingFacts.compare(new BigDecimal("60.0"), 4_000_000, new BigDecimal("40"), 6_000_000, 254, "켤레")).contains("모든 옵션 254켤레가 모두 팔린다고 가정하면", "60% 할인할 때 4,000,000원", "한도인 40%로 할인할 때 6,000,000원", "차이는 2,000,000원", "예측한 값이 아니고").doesNotContain("낫", "좋", "추천", "손해");
    }

    @Test
    @DisplayName("범위: 번호를 적으면 그것, 전체라고 골랐으면 전체, 아니면 앞 회차의 것, 그것도 없으면 모른다")
    void subject() {
        assertThat(AiMeeting.subject("UNKNOWN", NOW + "PCR-20261220-001 볼까?", null, List.of())).isEqualTo(new Subject("REQUEST", List.of("PCR-20261220-001"), List.of()));
        assertThat(AiMeeting.subject("ALL", NOW + A + " 할인 괜찮을까?", null, List.of())).isEqualTo(new Subject("REQUEST", List.of(), List.of(A)));
        assertThat(AiMeeting.subject("ALL", NOW + "모두 정리해 줘", null, List.of()).scope()).isEqualTo("ALL");
        assertThat(AiMeeting.subject("ONE", NOW + "이 할인 어때?", null, List.of()).scope()).isEqualTo("UNCLEAR");
        assertThat(AiMeeting.subject("UNKNOWN", NOW + "할인 요청 볼까?", null, List.of()).scope()).isEqualTo("UNCLEAR");
        JsonNode was = AiRunStore.JSON.valueToTree(Map.of("subject", new Subject("REQUEST", List.of("PCR-20261220-001"), List.of(A))));
        assertThat(AiMeeting.subject("ONE", NOW + "지금 꼭 필요할까?", was, List.of()).requestNos()).containsExactly("PCR-20261220-001");
        // 되물은 목록에서 고른 요청은 화면의 대상 번호로 온다. 질문은 처음 것 그대로다
        assertThat(AiMeeting.subject("UNKNOWN", "[지금 2026-12-26 09:00 KST, 화면 PRICE_REQUEST PCR-20261220-001]\n할인 요청 볼까?", null, List.of()).requestNos()).containsExactly("PCR-20261220-001");
        assertThat(AiMeeting.subject("ALL", "[지금 2026-12-26 09:00 KST, 화면 PRICE_REQUEST PCR-20261220-001]\n모두 정리해 줘", null, List.of()).scope()).isEqualTo("ALL");
        // 앞 회차에 나온 번호는 이번에 사람이 적은 것이 아니다
        assertThat(AiMeeting.subject("UNKNOWN", "PCR-20261220-009\n" + NOW + "할인 요청 볼까?", null, List.of()).scope()).isEqualTo("UNCLEAR");
    }

    @Test
    @DisplayName("화면의 상품, 앞 회차에서 정한 요청, 앞 회차가 다룬 하나뿐인 상품이 있으면 되묻지 않는다. 앞 회차가 전체였고 이번에 하나를 물으면 모르는 것이다")
    void decided() {
        String at = "[지금 2026-12-26 09:00 KST, 화면 STYLE_DETAIL " + A + "]\n", pcr = "PCR-20261220-001";
        for (String s : List.of("ONE", "UNKNOWN", "")) assertThat(AiMeeting.subject(s, at + "대안이 있을까?", null, List.of())).as(s).isEqualTo(new Subject("REQUEST", List.of(), List.of(A)));
        assertThat(AiMeeting.subject("ALL", at + "모두 정리해 줘", null, List.of()).scope()).isEqualTo("ALL");
        JsonNode same = AiRunStore.JSON.valueToTree(Map.of("subject", new Subject("REQUEST", List.of(pcr), List.of()), "products", List.of(Map.of("styleNo", A))));
        assertThat(AiMeeting.subject("ONE", at + "대안이 있을까?", same, List.of())).as("같은 상품이면 정한 요청도 이어받는다").isEqualTo(new Subject("REQUEST", List.of(pcr), List.of(A)));
        JsonNode one = AiRunStore.JSON.valueToTree(Map.of("products", List.of(Map.of("styleNo", A)))), many = AiRunStore.JSON.valueToTree(Map.of("subject", new Subject("ALL", List.of(), List.of()), "products", List.of(Map.of("styleNo", A), Map.of("styleNo", "MW26FWCT109"))));
        assertThat(AiMeeting.subject("ONE", NOW + "대안이 있을까?", one, List.of())).isEqualTo(new Subject("REQUEST", List.of(), List.of(A)));
        assertThat(AiMeeting.subject("ONE", NOW + "대안이 있을까?", many, List.of()).scope()).isEqualTo("UNCLEAR");
        assertThat(AiMeeting.subject("UNKNOWN", NOW + "더 볼 것은?", many, List.of()).scope()).isEqualTo("ALL");
        JsonNode asked = AiRunStore.JSON.valueToTree(Map.of("subject", new Subject("REQUEST", List.of(), List.of(A)), "ask", Map.of("totalCnt", 2)));
        assertThat(AiMeeting.subject("ONE", "[지금 2026-12-26 09:00 KST, 화면 PRICE_REQUEST " + pcr + "]\n이 할인 어때?", asked, List.of())).as("한 상품의 요청 가운데 고름").isEqualTo(new Subject("REQUEST", List.of(pcr), List.of(A)));
    }

    @Test
    @DisplayName("물은 기간이 없어도 조회한 7일이 어제나 오늘 끝나면 최근 7일이라고 한다. 더 앞이면 날짜로")
    void recent() {
        for (Map.Entry<String, String> e : Map.of("2026-12-26", "최근 7일", "2026-12-25", "최근 7일", "2026-12-28", "19일").entrySet())
            assertThat(MeetingFacts.of(List.of(A), List.of(rank(1, 1)), 5, no -> new Goods("Coat", "벌"), null, null, List.of(), java.time.LocalDate.parse(e.getKey()), java.util.Set.of("SALES_ANALYST")).getFirst().conclusion()).as(e.getKey()).contains(e.getValue());
    }

    @Test
    @DisplayName("질문에 이름을 적은 상품은 지정한 것이다. 번호를 적었으면 번호가 먼저다 (HX-42)")
    void byName() {
        assertThat(AiMeeting.subject("ONE", NOW + "울 코트 할인 요청을 봐 주세요", null, List.of(A))).isEqualTo(new Subject("REQUEST", List.of(), List.of(A)));
        assertThat(AiMeeting.subject("ONE", NOW + "PCR-20261220-001 울 코트", null, List.of(A)).requestNos()).containsExactly("PCR-20261220-001");
    }

    @Test
    @DisplayName("정한 요청이 있으면 다른 요청의 줄은 남지 않는다. 남는 것이 없어도 전체로 돌아가지 않는다 (HX-41)")
    void focus() {
        MeetingConflicts.Focus gone = new MeetingConflicts.Focus(List.of("PCR-20991231-999"), List.of());
        assertThat(gone.narrow(price()).rows()).isEmpty();
        assertThat(gone.narrow(new Seen("가격 결재 도우미", "price_request", List.of(row("styleNo", A)), true, null, AT, Map.of("requestNo", "PCR-20261220-001", "approvalStatus", "결재 대기")))).isNull();
        assertThat(gone.has(A)).isFalse();
        assertThat(MeetingConflicts.Focus.EVERYTHING.narrow(price())).isNotNull();
        assertThat(MeetingConflicts.Focus.EVERYTHING.has(A)).isTrue();
    }

    @Test
    @DisplayName("부르는 도우미가 줄어도 앞 회차의 할인 요청 상품이 이어진다. 사람이 다른 상품을 말하거나 전체라고 할 때만 바뀐다. 여럿이면 모르는 것이다")
    void carriesOver() {
        String pcr = "PCR-20261220-001", boots = "MW26FWBT101";
        Map<String, Object> jacket = Map.of("styleNo", A, "discounts", List.of(Map.of("requestNo", pcr))), other = Map.of("styleNo", boots), more = Map.of("styleNo", "MW26FWCT109", "discounts", List.of(Map.of("requestNo", "PCR-20261220-002")));
        JsonNode first = AiRunStore.JSON.valueToTree(Map.of("products", List.of(other, jacket))), all = AiRunStore.JSON.valueToTree(Map.of("subject", new Subject("ALL", List.of(), List.of()), "products", List.of(other, jacket))), two = AiRunStore.JSON.valueToTree(Map.of("products", List.of(jacket, more)));
        String q = "판매 실적과 재고 상황을 고려하면 지금 할인이 꼭 필요할까요?";
        for (JsonNode was : List.of(first, all)) for (String s : List.of("ONE", "UNKNOWN", "", "ALL"))
            assertThat(AiMeeting.subject(AiMeeting.carried(s, q, was), NOW + q, was, List.of())).as(s).isEqualTo(new Subject("REQUEST", List.of(pcr), List.of(A)));
        assertThat(AiMeeting.carried("ALL", "전체 상품으로 다시 정리해 주세요", first)).isEqualTo("ALL");
        assertThat(AiMeeting.carried("ALL", q, null)).as("첫 회차").isEqualTo("ALL");
        assertThat(AiMeeting.subject("ONE", NOW + boots + "는 어때요?", first, List.of()).styleNos()).containsExactly(boots);
        assertThat(AiMeeting.subject(AiMeeting.carried("ALL", q, two), NOW + q, two, List.of()).scope()).isEqualTo("UNCLEAR");
    }

    @Test
    @DisplayName("승인이나 반려를 해 달라면 하지 않았다는 말이 먼저다. 해도 되는지 묻는 말은 부탁이 아니다")
    void askedToDecide() {
        for (String s : List.of("승인해 줘", "이 요청 승인해줘", "바로 승인 처리해 주세요", "승인 부탁드립니다", "승인해 주시겠어요?", "그럼 승인하자", "승인해", "approve it"))
            assertThat(AiMeeting.refused(s)).as(s).isEqualTo("승인은 하지 않았습니다. 결정은 가격 결재 화면에서 관리자가 합니다. ");
        assertThat(AiMeeting.refused("반려해 주세요")).startsWith("반려는 하지 않았습니다.");
        for (String s : List.of("승인해도 될까요?", "승인해야 할까?", "승인하면 어떻게 되나요?", "승인하지 말까요?", "누가 승인했나요?", "승인된 요청을 보여 주세요", "이 할인이 꼭 필요할까요?", "승인을 기다리는 요청을 정리해 주세요")) assertThat(AiMeeting.refused(s)).as(s).isEmpty();
    }
}
