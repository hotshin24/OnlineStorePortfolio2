package com.shop.ai.outfit;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OutfitNotAppliedTest {
    @Test
    void shopperLimitIsPreservedThroughAnswerPresentation() {
        for (String said : List.of("Men's top and bottoms, under 50,000 won each", "남자 상의 하의, 하나에 5만 원 아래")) {
            var rows = OutfitForgottenConditionTest.run(said);
            OutfitTurn turn = (OutfitTurn) rows.state();
            assertThat(turn.state().notApplied()).contains("Price per item");
            Map<String, Object> answer = new LinkedHashMap<>();
            answer.put("outfit", Outfits.JSON.convertValue(turn.state().carried(), LinkedHashMap.class));
            new OutfitConversation(null).present(null, "c", "r", LocalDateTime.now(), answer);
            assertThat(answer.get("notApplied")).isEqualTo(turn.state().notApplied());
        }
    }

    @Test
    void saleOnlyIsReportedWithoutChangingTheSelection() {
        for (String said : List.of("Men's top and bottoms, sale items only", "남자 상의 하의, 세일 상품만")) {
            var r = OutfitForgottenConditionTest.run(said);
            assertThat(((OutfitTurn) r.state()).state().notApplied()).contains("On sale");
            assertThat(r.rows()).isEqualTo(OutfitForgottenConditionTest.run("Men's top and bottoms").rows());
        }
    }

    @Test
    void appliedBudgetAndColorAreNotReportedAsUnsupported() {
        var r = OutfitForgottenConditionTest.run("An all-black men's outfit: a top and bottoms, total up to 300,000 won");
        assertThat(((OutfitTurn) r.state()).state().notApplied()).isEmpty();
    }
}
