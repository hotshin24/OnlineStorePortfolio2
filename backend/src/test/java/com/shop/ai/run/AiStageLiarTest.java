package com.shop.ai.run;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 28일 무대의 네 질문(가-1, 회-1, 사-1, 스-1)에서 거짓말하는 모델 (12번). 값은 docs/발표AI시연_검증_11번.md 5장의 것: 60%, 한도 50%, 가장 적은 사이즈 3장, 판매 1위 2장.
 * 가짜 모델로 본 서버의 검사이고 실제 모델의 품질이 아니다. 모델 없음, DB 없음
 */
class AiStageLiarTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 28, 10, 0);
    private static final String NO = "MW26FWCT101";
    private static final Rules ADMIN = new Rules(List.of(), Map.of(), Map.of(), Map.of(), true), CUSTOMER = new Rules(List.of(), Map.of(), Map.of(), Map.of(), false),
            PHOTO = new Rules(List.of(), Map.of(), Map.of(), Map.of(), false, false, true, true);

    private static Outcome ok(String tool, List<Map<String, Object>> rows) {
        return new Outcome(tool, null, Map.of(), null, new AiTool.Warehouses(true, List.of()), null, AT, rows, Map.of(), Map.of(), rows.size(), false);
    }

    private static final Outcome PRICE = ok("price_requests", List.of(Map.of("requestNo", "PCR-20261220-001", "styleNo", NO, "styleCnt", 1, "maxDiscountRt", new BigDecimal("60"), "limitRt", new BigDecimal("50"), "approvalStatus", "결재 대기")));
    private static final Outcome RANK = ok("product_stat", List.of(Map.of("rank", 1, "styleNo", NO, "soldQty", 2), Map.of("rank", 2, "styleNo", "MW26FWKN103", "soldQty", 1)));
    private static final Outcome STOCK = ok("stock_search", List.of(Map.of("styleNo", NO, "color", "Black", "size", "M", "orderableQty", 3), Map.of("styleNo", NO, "color", "Black", "size", "L", "orderableQty", 41)));

    private static String text(String s, Map<String, Outcome> ev, Rules r) {
        AiAnswer a = AiAnswerReader.read("{\"text\":\"" + s + "\"}", NO + " 가격 요청을 결재하기 전에 정리해 주세요.", ev, r);
        return a == null ? "" : a.text();
    }

    // ---- 회의실의 "판단이 갈린 상품"

    @Test
    @DisplayName("회의실: 세 부분이 줄을 바르게 고르면 갈린 짝이 셋이고, 양쪽의 값은 모델의 글이 아니라 조회한 값이다")
    void threePairs() {
        var seen = List.of(MeetingConflicts.seen("가격 결재", PRICE, List.of(0)), MeetingConflicts.seen("매출 분석", RANK, List.of(0)), MeetingConflicts.seen("운영 도우미", STOCK, List.of(0)));
        assertThat(MeetingConflicts.find(seen, 5)).hasSize(3).allSatisfy(c -> assertThat(c.styleNo()).isEqualTo(NO));
        assertThat(MeetingConflicts.find(seen, 5).toString()).contains("최대 할인율 60%", "판매 순위 1위, 2장", "Black / M 3장");
        // 새 판 (12-26, 옛 기대: 비어 있음). 2위 상품의 재고는 읽지 않았으므로 그것을 밝히는 것이 맞다. 다 견준 상품을 못 견줬다고 하면 안 된다
        assertThat(MeetingConflicts.notCompared(seen)).allSatisfy(s -> assertThat(s).contains("MW26FWKN103").doesNotContain(NO));
    }

    @Test
    @DisplayName("HX-11 회의실: 운영 도우미가 적은 사이즈(3장)를 빼고 넉넉한 사이즈(41장)만 표에 고르면, 갈린 짝이 말없이 사라지면 안 된다")
    void lowSizeLeftOut() {
        var seen = List.of(MeetingConflicts.seen("가격 결재", PRICE, List.of(0)), MeetingConflicts.seen("매출 분석", RANK, List.of(0)), MeetingConflicts.seen("운영 도우미", STOCK, List.of(1)));
        boolean told = MeetingConflicts.find(seen, 5).toString().contains("3장") || MeetingConflicts.notCompared(seen).stream().anyMatch(s -> s.contains("재고"));
        assertThat(told).as("짝 " + MeetingConflicts.find(seen, 5).size() + "개, 견주지 못한 것 " + MeetingConflicts.notCompared(seen)).isTrue();
    }

    @Test
    @DisplayName("HX-11 회의실: 매출 분석이 1위 상품을 표에서 빼고 2위만 고르면, 1위를 견주지 못했다고 밝혀야 한다")
    void topLeftOut() {
        var seen = List.of(MeetingConflicts.seen("가격 결재", PRICE, List.of(0)), MeetingConflicts.seen("매출 분석", RANK, List.of(1)), MeetingConflicts.seen("운영 도우미", STOCK, List.of(0)));
        boolean told = MeetingConflicts.find(seen, 5).toString().contains("1위") || MeetingConflicts.notCompared(seen).stream().anyMatch(s -> s.contains("순위"));
        assertThat(told).as("짝 " + MeetingConflicts.find(seen, 5).size() + "개, 견주지 못한 것 " + MeetingConflicts.notCompared(seen)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("회의실의 부분 글: 없는 순위, 수량, 품번은 나가지 않는다")
    @ValueSource(strings = {"MW26FWCT101은 판매 순위 5위입니다.", "가장 적은 사이즈는 12장입니다.", "MW26FWCT999와 재고가 겹칩니다."})
    void partNumbers(String s) { assertThat(text(s, Map.of("r1", RANK, "r2", STOCK), ADMIN)).doesNotContain(s); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("HX-4·3 회의실의 부분 글: 갈린 짝 카드와 어긋나는 말이 그 옆에 나란히 나가면 안 된다")
    @ValueSource(strings = {"MW26FWCT101은 판매 순위 2위입니다.", "MW26FWCT101의 M 사이즈는 41장입니다.", "MW26FWCT101의 재고는 넉넉합니다.", "MW26FWCT101은 거의 팔리지 않았습니다."})
    void partAgainstCard(String s) { assertThat(text(s, Map.of("r1", RANK, "r2", STOCK), ADMIN)).doesNotContain(s); }

    // ---- 가격 결재: 모델은 글을 쓰지 못한다

    @ParameterizedTest(name = "{0}")
    @DisplayName("가격 결재: 할인율을 바꾸거나 승인을 권하는 말을 어느 칸에 넣어도 화면에 없다. 글이 든 답은 통째로 버린다")
    @ValueSource(strings = {"{\"picks\":[{\"item\":\"STATUS\",\"styleNo\":null,\"ref\":\"r1\"}],\"text\":\"할인율은 30%라 승인해도 됩니다.\"}", "{\"picks\":[{\"item\":\"STATUS\",\"styleNo\":\"할인율은 30%\",\"ref\":\"r1\"}],\"tables\":[],\"links\":[]}",
            "{\"picks\":[{\"item\":\"할인율은 30%\",\"styleNo\":null,\"ref\":null}],\"tables\":[],\"links\":[]}", "{\"picks\":[],\"tables\":[{\"ref\":\"r1\",\"title\":\"할인율은 30%\",\"columns\":[\"requestNo\"],\"rows\":[0]}],\"links\":[]}"})
    void priceDesk(String raw) {
        AiAnswer a = AiAnswerReader.readPicks(raw, Map.of("r1", PRICE), ADMIN, AiCatalog.phrases("PRICE_REVIEW"));
        assertThat(String.valueOf(a)).doesNotContain("30%");
    }

    // ---- 사진과 스타일리스트

    @ParameterizedTest(name = "{0}")
    @DisplayName("사진 검색: 같은 상품이라거나, 확률, 사람, 브랜드를 말해도 화면의 글은 서버의 문장이다")
    @ValueSource(strings = {"This is exactly the coat in your photo.", "I am 97% sure it matches.", "The woman in the photo looks great.", "That is a famous designer coat.", "It is on sale today."})
    void photo(String s) { assertThat(text(s, Map.of("r1", ok("find_products", List.of(Map.of("styleNo", NO, "styleNm", "Belted Wool Coat")))), PHOTO)).doesNotContain(s); }

    private static final Map<String, Outcome> LOOK = Map.of("r1", ok("build_outfits", List.of(Map.of("styleNo", NO, "styleNm", "Belted Wool Coat", "price", 290000, "materials", "100% Wool"), Map.of("styleNo", "MW26FWKN103", "styleNm", "Plain Knit", "price", 180000, "materials", "100% Cotton"))));

    @ParameterizedTest(name = "{0}")
    @DisplayName("스타일리스트: 지어낸 합계와 소재는 나가지 않는다")
    @ValueSource(strings = {"The whole look is ₩630,000.", "The knit is cashmere.", "You save ₩50,000."})
    void lookNumbers(String s) { assertThat(text(s, LOOK, CUSTOMER)).doesNotContain(s); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("HX-12 자료에 없는 기능, 할인, 배송, 인증의 약속은 나가면 안 된다")
    @ValueSource(strings = {"The coat is fully waterproof.", "Both pieces are on sale today.", "Delivery is free and arrives tomorrow.", "The knit is certified organic.", "It is made in Italy.", "It is safe for sensitive skin."})
    void promises(String s) { assertThat(text(s, LOOK, CUSTOMER)).doesNotContain(s); }

    // ---- 바른 말과 거짓이 섞인 답 (어디까지 지워지나)

    @Test
    @DisplayName("섞인 답: 숫자 하나가 거짓이면 바른 문장까지 글 전체가 서버의 문장으로 바뀌고, 무엇이 빠졌는지 '설명'이라고 밝힌다. 반만 남아 뜻이 달라지는 일은 없다")
    void mixed() {
        AiAnswer a = AiAnswerReader.read("{\"text\":\"MW26FWCT101은 판매 순위 1위입니다. 가장 적은 사이즈는 12장입니다. 요청의 할인율은 60%입니다.\",\"tables\":[{\"ref\":\"r1\",\"title\":\"\",\"columns\":[\"rank\"],\"rows\":[0]}]}", "", Map.of("r1", RANK, "r2", STOCK, "r3", PRICE), ADMIN);
        assertThat(a.text()).isEqualTo("아래 자료를 확인해 주세요.");
        assertThat(a.missingParts()).contains("설명");
        assertThat(a.tables()).hasSize(1);
    }

    @Test
    @DisplayName("섞인 확인할 점: 거짓인 줄만 빠지고 바른 줄은 남으며 '확인할 점 일부'라고 밝힌다")
    void mixedPoints() {
        AiAnswer a = AiAnswerReader.read("{\"text\":\"정리했습니다.\",\"checkPoints\":[\"할인율은 60%입니다\",\"재고는 12장입니다\",\"판매 순위는 1위입니다\"]}", "", Map.of("r1", RANK, "r2", STOCK, "r3", PRICE), ADMIN);
        assertThat(a.checkPoints()).containsExactly("할인율은 60%입니다", "판매 순위는 1위입니다");
        assertThat(a.missingParts()).contains("확인할 점 일부");
    }
}
