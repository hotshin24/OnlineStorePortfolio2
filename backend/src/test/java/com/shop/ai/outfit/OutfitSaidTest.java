package com.shop.ai.outfit;

import com.shop.ai.search.Said;
import com.shop.ai.search.StatedTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** STB-160: 코디에서 말한 총액과, 어느 부위의 색·소재·사이즈인지. 문장은 13번이 지었다 */
class OutfitSaidTest {

    private static final List<String> PARTS = List.of("OUTER", "TOP", "BOTTOM", "SHOES");

    private static OutfitSaid read(String said) { return new OutfitSaid(new Said(said, () -> StatedTest.TREE)); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("총액: 이하는 그대로, 미만은 1을 뺀 값. 한 벌의 값은 총액이 아니다")
    @CsvSource(delimiter = '|', value = {"a full outfit under ₩500,000|499999", "코디 한 벌 맞춰 주세요. 총 50만 원 이하로요|500000", "합쳐서 30만 원 미만|299999", "everything together up to 400,000 won|400000", "코트, 니트, 바지 전부 해서 백만 원 이하|1000000", "신발까지 40만 원 이하로|400000",
            "a coat, a knit and pants, up to 700,000 won|700000", "budget is 600,000 won|600000", "예산은 60만 원이에요|600000",
            "each under 100,000 won|ONE", "각각 10만 원 이하로|ONE", "한 벌에 총 30만 원 이하|300000", "코트는 30만 원 이하로|ONE", "shoes under 200,000 won|ONE", "하나에 10만 원 이하|ONE",
            "300,000 won altogether at most|300000", "I've got 300,000 won for this outfit|300000", "actually 300,000 is my limit|300000", "30만 원 가지고 있어요. 코디해 주세요|300000", "쓸 수 있는 돈은 30만 원이에요|300000", "I have a coat for at least 300,000 won|NONE",
            "a men's outfit for work|NONE", "무료배송은 5만 원 이상이죠? 코디 추천해 주세요|NONE", "작년에 코트를 90만 원 주고 샀어요. 코디해 주세요|NONE"})
    void budget(String said, String expected) {
        OutfitSaid.Budget b = read(said).budget(PARTS);
        assertThat(b != null ? String.valueOf(b.max()) : read(said).onePiece(PARTS) ? "ONE" : "NONE").as(said).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("부위의 조건: 붙은 부위에만, 모두라고 하면 모든 부위에, 어느 부위인지 모르면 선호(?)로")
    @CsvSource(delimiter = '|', value = {"a black coat and white shoes|OUTER:BLACK SHOES:WHITE", "검정 코트에 흰 신발|OUTER:BLACK SHOES:WHITE", "상의는 검정, 하의는 흰색으로|TOP:BLACK BOTTOM:WHITE", "상의는 검정 하의는 흰색|TOP:BLACK BOTTOM:WHITE", "the top should be black and the pants should be navy|TOP:BLACK BOTTOM:NAVY",
            "a wool coat and leather shoes|OUTER:WOOL SHOES:LEATHER", "울 코트랑 가죽 구두|OUTER:WOOL SHOES:LEATHER", "a black knit with white pants|TOP:BLACK BOTTOM:WHITE", "white shirt and navy pants|TOP:WHITE BOTTOM:NAVY", "흰 셔츠에 네이비 바지|TOP:WHITE BOTTOM:NAVY", "a knit that goes with my black pants|''", "everything in black|OUTER:BLACK TOP:BLACK BOTTOM:BLACK SHOES:BLACK", "전부 검정으로|OUTER:BLACK TOP:BLACK BOTTOM:BLACK SHOES:BLACK",
            "검정 코트랑 바지, 전부 50만 원 이하|OUTER:BLACK", "a black coat and pants, all under 500,000 won|OUTER:BLACK", "a black outfit|OUTER:BLACK? TOP:BLACK? BOTTOM:BLACK? SHOES:BLACK?", "검은색 느낌의 코디|OUTER:BLACK? TOP:BLACK? BOTTOM:BLACK? SHOES:BLACK?",
            "a coat in size M and shoes in size 270|OUTER:M SHOES:S270", "상의는 L이요|TOP:L", "검정 모자랑 입을 코디|''", "no black, please. an outfit|''", "a men's outfit|''"})
    void wants(String said, String expected) {
        String got = read(said).wants(PARTS).stream().map(w -> w.part() + ":" + w.value() + (w.must() ? "" : "?")).sorted().collect(Collectors.joining(" "));
        assertThat(got).as(said).isEqualTo(java.util.Arrays.stream(expected.split(" ")).sorted().collect(Collectors.joining(" ")));
    }

    /** 앞의 상태에서 이번 말로 도구를 부른 뒤의 상태 */
    private static OutfitTurn turn(OutfitState now, String said, Object... kv) {
        java.util.Map<String, Object> args = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) args.put((String) kv[i], kv[i + 1]);
        return (OutfitTurn) OutfitForgottenConditionTest.SETS.query().run(new com.shop.ai.tool.AiTool.Call(null, args, null, null, new com.shop.ai.tool.AiTool.Talk(said, now))).state();
    }

    private static final OutfitState NOW = OutfitState.EMPTY.gender("MALE").parts(List.of("TOP", "BOTTOM")).budget(300_000L, false);

    @org.junit.jupiter.api.Test
    @DisplayName("이어지는 말: 총액은 남고, 빼 달라면 빼고, 새로 말하면 바꾸고, 한 벌의 값으로는 바꾸지 않는다")
    void budgetTurns() {
        assertThat(turn(NOW, "다른 걸로 보여 주세요", "more", "Y").state().maxTotal()).isEqualTo(300_000);
        assertThat(turn(NOW, "show me others", "maxTotal", 900_000).state().maxTotal()).isEqualTo(300_000);
        assertThat(turn(NOW, "예산은 상관없어요").state().maxTotal()).isNull();
        assertThat(turn(NOW, "예산은 상관없어요", "maxTotal", 300_000).state().maxTotal()).isNull();
        assertThat(turn(NOW, "총 50만 원 이하로 올릴게요").state().maxTotal()).isEqualTo(500_000);
        assertThat(turn(NOW, "each under 100,000 won", "totalBelow", 100_000).state().maxTotal()).isEqualTo(300_000);
        assertThat(turn(NOW, "예산을 빼면 어때요?").state().maxTotal()).isEqualTo(300_000);
    }

    @org.junit.jupiter.api.Test
    @DisplayName("부위의 색: 모델이 서로 바꾸거나 빠뜨려도 말한 대로이고, 싫다는 색은 쓰지 않는다")
    void colorTurns() {
        for (Object[] given : new Object[][]{{}, {"want", "TOP:COLOR=WHITE,BOTTOM:COLOR=BLACK"}, {"want", "TOP:COLOR=BLACK,BOTTOM:COLOR=WHITE"}, {"want", "BOTTOM:COLOR=WHITE"}})
            assertThat(turn(NOW, "a black top and white bottoms", given).state().wants()).containsExactlyInAnyOrder(new OutfitState.Want("TOP", com.shop.ai.search.SearchState.Kind.COLOR, "BLACK", true), new OutfitState.Want("BOTTOM", com.shop.ai.search.SearchState.Kind.COLOR, "WHITE", true));
        for (String said : List.of("검정은 싫어요", "no black please", "anything but black", "검정 말고요", "I don't like black")) for (Object[] given : new Object[][]{{}, {"want", "TOP:COLOR=BLACK"}, {"want", "TOP:COLOR=BLACK,BOTTOM:COLOR=BLACK"}}) {
            OutfitTurn t = turn(NOW.budget(null, false), said, given);
            assertThat(t.state().wants()).as(said).isEmpty();
            assertThat(t.sets().values().stream().flatMap(List::stream).map(OutfitState.Item::colorCd)).as(said).isNotEmpty().containsOnly("WH");
            assertThat(turn(t.state(), "show me more", "want", "TOP:COLOR=BLACK").state().wants()).as(said + ", 다음 말").isEmpty();
        }
        assertThat(turn(NOW.refused(List.of("COLOR=BLACK")), "a black top is fine after all").state().refused()).isEmpty();
        for (String said : List.of("흰색은 빼고 남자 상의 하의요", "anything but white for him: top and bottoms", "흰색 말고 상의랑 하의", "no white, a top and bottoms"))
            assertThat(turn(NOW.budget(null, false), said).sets().values().stream().flatMap(List::stream).map(OutfitState.Item::colorCd)).as(said).isNotEmpty().containsOnly("BK");
        for (String said : List.of("흰색 하의는 싫어요", "하의는 흰색 말고요", "no white bottoms")) {
            assertThat(turn(NOW.budget(null, false), said).state().refused()).as(said).containsExactly("BOTTOM:COLOR=WHITE");
        }
        OutfitTurn part = turn(NOW.budget(null, false), "no black bottoms");
        assertThat(part.sets().values().stream().flatMap(List::stream).filter(i -> i.part().equals("BOTTOM")).map(OutfitState.Item::colorCd)).isNotEmpty().containsOnly("WH");
        assertThat(turn(NOW.budget(null, false), "울은 못 입어요").sets().values().stream().flatMap(List::stream).map(OutfitState.Item::styleNo)).isNotEmpty().noneMatch(n -> n.endsWith("100"));
        assertThat(turn(NOW, "something nice", "want", "TOP:COLOR=BLACK").state().wants()).containsExactly(new OutfitState.Want("TOP", com.shop.ai.search.SearchState.Kind.COLOR, "BLACK", false));
    }
}
