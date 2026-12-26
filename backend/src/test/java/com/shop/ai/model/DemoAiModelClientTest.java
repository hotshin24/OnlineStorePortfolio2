package com.shop.ai.model;

import com.shop.ai.model.AiModelClient.Message;
import com.shop.ai.model.AiModelClient.Options;
import com.shop.ai.model.AiModelClient.Reply;
import com.shop.ai.model.AiModelClient.Request;
import com.shop.ai.model.AiModelClient.Stop;
import com.shop.ai.model.AiModelClient.ToolResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class DemoAiModelClientTest {

    private static Request ask(String agent, Message... m) { return new Request(agent, "fake", "", List.of(m), List.of(), 100, Duration.ofMillis(300), Options.DEFAULT, null); }

    @Test
    void voiceSelectedLabelKeepsScreenOptions() {
        for (String label : List.of("MW26FWCT101, 코트 26, Black, M", "MW26FWCT101, 코트, Navy, S")) {
            Reply r = DemoVoiceShopping.call(voice("[고른 담기 상품] MW26FWCT101\n[지금 오늘, 화면 VOICE_PRODUCT MW26FWCT101]\n[고른 상품 " + label + "]\n이거 담아 줘"), FakeAiModelClient.USAGE);
            assertThat(r.calls()).singleElement().satisfies(c -> assertThat(c.args())
                    .containsEntry("styleNo", "MW26FWCT101").doesNotContainKeys("size", "color", "qty"));
        }
        Reply explicit = DemoVoiceShopping.call(voice("[지금 오늘, 화면 VOICE_PRODUCT MW26FWCT101]\n[고른 상품 MW26FWCT101, 코트 26, Black, M]\n라지 두 개 담아 줘"), FakeAiModelClient.USAGE);
        assertThat(explicit.calls()).singleElement().satisfies(c -> assertThat(c.args())
                .containsEntry("size", "L").containsEntry("qty", 2));
    }

    @Test
    void voiceSelectionWithSearchStateKeepsCustomerRequest() {
        var state = new com.shop.ai.search.SearchState(List.of(), List.of("MW26FWCT101"),
                List.of("MW26FWCT101"), List.of(), com.shop.ai.search.SearchState.Sort.MATCH);
        for (String note : List.of(state.describe(), "[Current filters: COLOR=BLACK. Products on screen in order: 1) MW26FWCT101]",
                "[Not wanted: MW26FWCT102]")) {
            for (String screen : List.of("VOICE_PRODUCT MW26FWCT101", "VOICE_LIST")) {
                String prompt = "[고른 담기 상품] MW26FWCT101\n[지금 오늘, 화면 " + screen + "]\n"
                        + note + "\n[고른 상품 MW26FWCT101, 코트 26, Black, M]\n";
                Reply ask = DemoVoiceShopping.call(voice(prompt + "이거 담아 줘"), FakeAiModelClient.USAGE);
                assertThat(ask.calls()).singleElement().satisfies(c -> assertThat(c.args())
                        .containsEntry("styleNo", "MW26FWCT101").doesNotContainKeys("size", "color", "qty"));
                Reply explicit = DemoVoiceShopping.call(voice(prompt + "라지 두 개 담아 줘"), FakeAiModelClient.USAGE);
                assertThat(explicit.calls()).singleElement().satisfies(c -> assertThat(c.args())
                        .containsEntry("size", "L").containsEntry("qty", 2).doesNotContainKey("color"));
            }
        }
    }

    @Test
    void voicePendingColorReplies() {
        for (String text : List.of("인디고", "스몰", "네", "미드 블루")) {
            Reply r = DemoVoiceShopping.call(voice("[담기 대기 상품] ABCD1234\n[앞선 질문] 28 사이즈로 한 벌 담아 줘\n[앞선 답] \n[지금 오늘, 화면 VOICE_PRODUCT ABCD1234]\n" + text), FakeAiModelClient.USAGE);
            assertThat(r.calls()).as(text).singleElement().satisfies(c -> assertThat(c.name()).isEqualTo("choose_item"));
        }
        Reply more = DemoVoiceShopping.call(voice("[고른 담기 상품] ABCD1234\n[지금 오늘, 화면 VOICE_LIST]\n하나 더"), FakeAiModelClient.USAGE);
        assertThat(more.calls()).singleElement().satisfies(c -> assertThat(c.args()).containsEntry("styleNo", "ABCD1234").containsEntry("qty", 1));
        assertThat(new com.shop.ai.search.SpokenBag("하나 더").asks()).isTrue();
    }

    @Test
    void voiceRepeatSelectionRequest() {
        Reply more = DemoVoiceShopping.call(voice("[고른 담기 상품] ABCD1234\n[지금 오늘, 화면 VOICE_LIST]\n하나 더 추가해 줘"), FakeAiModelClient.USAGE);
        assertThat(more.calls()).singleElement().satisfies(c -> assertThat(c.args())
                .containsEntry("styleNo", "ABCD1234").containsEntry("qty", 1));
    }

    @Test
    @DisplayName("대본: 이번 질문에 든 글로 고르고, 첫 차례는 도구, 다음은 정한 답. 늦은 답과 답하지 않음도 된다. 앞선 질문에 든 글로는 고르지 않고, 맞는 줄이 없으면 기본 답")
    void script(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("script.json");
        Files.writeString(f, """
                [{"agent": "PRODUCT_FINDER", "contains": "coat", "tools": [{"name": "find_products", "args": {"maxPrice": 1000}}], "reply": {"text": "ok"}, "delayMs": 50},
                 {"contains": "hang", "silent": true}]""");
        DemoAiModelClient m = new DemoAiModelClient(f.toString());
        long t = System.nanoTime();
        Reply first = m.call(ask("PRODUCT_FINDER", Message.user("[지금 2026-12-24 10:00 KST]\ncoat please")));
        assertThat(System.nanoTime() - t).isGreaterThan(Duration.ofMillis(440).toNanos());
        assertThat(first.calls()).singleElement().satisfies(c -> assertThat(c.args()).isEqualTo(Map.of("maxPrice", 1000)));
        assertThat(m.call(ask("PRODUCT_FINDER", Message.user("coat"), Message.model(first), Message.tools(List.of(new ToolResult("script-0", false, "{}"))))).text()).isEqualTo("{\"text\":\"ok\"}");
        assertThat(m.call(ask("SIZE_HELPER", Message.user("coat"))).text()).contains("테스트 모델");
        assertThat(m.call(ask("PRODUCT_FINDER", Message.user("[앞선 질문] coat\n[지금 2026-12-24 10:00 KST]\nhat"))).calls()).isEmpty();
        assertThat(catchThrowableOfType(AiModelException.class, () -> m.call(ask("X", Message.user("hang")))).kind()).isEqualTo(AiModelException.Kind.TIMEOUT);
    }

    @Test
    @DisplayName("가상 고객: 목록의 첫 행동을 고르고 세 번째 단계에서 끝낸다")
    void customer() throws Exception {
        DemoAiModelClient m = new DemoAiModelClient("");
        assertThat(m.call(ask("VIRTUAL_CUSTOMER", Message.user("Step 1 of 40\n화면\n- a7: Coat\n- a8: Hat"))).text()).contains("a7");
        Reply last = m.call(ask("VIRTUAL_CUSTOMER", Message.user("Step 3 of 40\n- a7: Coat")));
        assertThat(last.text()).contains("done");
        assertThat(last.stop()).isEqualTo(Stop.END);
    }
    @Test
    @DisplayName("음성 테스트 모델은 대본보다 현재 말을 읽고 등록된 조회 도구만 선택한다")
    void voiceUsesSpeech(@TempDir Path dir) throws Exception {
        Path script = dir.resolve("voice.json");
        Files.writeString(script, "[{\"agent\":\"VOICE_SHOPPING\",\"reply\":{\"text\":\"고정 답\"}}]");
        DemoAiModelClient model = new DemoAiModelClient(script.toString());
        var tool = new AiModelClient.ToolSpec("find_products", "", Map.of(), List.of());
        Request r = new Request("VOICE_SHOPPING", "demo", "", List.of(Message.user(
                "[Categories: OUTER/COAT Coat]\n[지금 2026-12-26 21:00 KST, 화면 VOICE_LIST]\n여성 검은색 코트 50만 원 이하로 보여 주세요")),
                List.of(tool), 1000, Duration.ofSeconds(5), Options.DEFAULT, null);
        Reply reply = model.call(r);
        assertThat(reply.calls()).singleElement().satisfies(c -> {
            assertThat(c.name()).isEqualTo("find_products");
            assertThat(c.args()).containsEntry("categories", "OUTER/COAT").containsEntry("colors", "BLACK")
                    .containsEntry("gender", "FEMALE").containsEntry("maxPrice", 500000);
        });
        Reply end = model.call(new Request(r.agent(), r.model(), r.system(), List.of(r.messages().getFirst(), Message.model(reply),
                Message.tools(List.of(new ToolResult(reply.calls().getFirst().id(), false,
                "{\"rows\":[{\"styleNo\":\"ABCD1234\",\"price\":123000}]}")))), r.tools(), 1000, r.timeout(), r.options(), null));
        assertThat(end.text()).contains("테스트 모델", "ABCD1234", "HIGHLIGHT").doesNotContain("고정 답");
        assertThat(model.call(ask("VOICE_SHOPPING", Message.user("아무거나 알아서"))).text()).contains("?");
    }

    private static Request voice(String text, Message... after) {
        var messages = new java.util.ArrayList<Message>();
        messages.add(Message.user(text));
        messages.addAll(List.of(after));
        return new Request("VOICE_SHOPPING", "demo", "", messages,
                List.of(new AiModelClient.ToolSpec("find_products", "", Map.of(), List.of()),
                        new AiModelClient.ToolSpec("choose_item", "", Map.of(), List.of("styleNo"))),
                1000, Duration.ofSeconds(5), Options.DEFAULT, null);
    }

    @Test
    void voiceCategoriesAndSizes() {
        String tree = "[Categories: OUTER/COAT Coat, OUTER/JACKET Jacket, TOP/KNIT Knit, TOP/TSHIRT T-shirt, BOTTOM/PANTS Pants, DRESS Dress, SHOES Shoes, BAG Bag, ACC Accessories]\n";
        var names = Map.of("코트", "OUTER/COAT", "재킷", "OUTER/JACKET", "니트", "TOP/KNIT", "티셔츠", "TOP/TSHIRT",
                "바지", "BOTTOM/PANTS", "원피스", "DRESS", "신발", "SHOES", "가방", "BAG", "액세서리", "ACC");
        for (var e : names.entrySet()) {
            Reply r = DemoVoiceShopping.call(voice(tree + "[지금 오늘, 화면 VOICE_LIST]\n" + e.getKey() + " 찾아 주세요"), FakeAiModelClient.USAGE);
            assertThat(r.calls()).as(e.getKey()).singleElement().satisfies(c -> assertThat(c.args()).containsEntry("categories", e.getValue()));
        }
        for (String size : List.of("S", "M", "L", "XL", "28", "250", "엠", "엑스 라지")) {
            Reply r = DemoVoiceShopping.call(voice("[지금 오늘, 화면 VOICE_PRODUCT ABCD1234]\n" + size + "으로 두 개 담아 주세요"), FakeAiModelClient.USAGE);
            String expected = size.equals("28") ? "W28" : size.equals("250") ? "S250" : size.equals("엠") ? "M" : size.equals("엑스 라지") ? "XL" : size;
            assertThat(r.calls()).as(size).singleElement().satisfies(c -> assertThat(c.args())
                    .containsEntry("styleNo", "ABCD1234").containsEntry("size", expected).containsEntry("qty", 2));
        }
    }

    @Test
    void voiceActionsAndContinuation() {
        String history = "[앞선 질문] 상품 보여 줘\n[앞선 답에 보인 상품] 1) ABCD1234, 2) EFGH5678\n";
        for (var e : Map.of("첫 번째", "ABCD1234", "두 번째 거", "EFGH5678").entrySet()) {
            Request r = voice(history + "[지금 오늘, 화면 VOICE_LIST]\n" + e.getKey());
            Reply first = DemoVoiceShopping.call(r, FakeAiModelClient.USAGE);
            assertThat(first.calls()).singleElement().satisfies(c -> assertThat(c.args()).containsEntry("styleNo", e.getValue()));
            var result = new ToolResult(first.calls().getFirst().id(), false,
                    "{\"rows\":[{\"styleNo\":\"" + e.getValue() + "\",\"needs\":[\"SIZE\"],\"ready\":false}]}");
            Reply end = DemoVoiceShopping.call(voice(r.messages().getFirst().text(), Message.model(first), Message.tools(List.of(result))), FakeAiModelClient.USAGE);
            assertThat(end.text()).contains("OPEN_PRODUCT", e.getValue(), "테스트 모델").doesNotContain("ADD_TO_BAG");
        }
        for (String said : List.of("장바구니 열어 주세요", "이제 주문할게", "결제 화면 열어 줘", "그냥 주문까지 해 줘")) {
            Reply r = DemoVoiceShopping.call(voice(said), FakeAiModelClient.USAGE);
            assertThat(r.calls()).isEmpty();
            assertThat(r.text()).contains(said.contains("장바구니") ? "OPEN_BAG" : "OPEN_CHECKOUT").doesNotContain("PLACE_ORDER");
        }
        for (String said : List.of("담지 마", "취소", "첫 번째랑 두 번째 담아 줘", "아홉 번째 담아 줘")) {
            Reply r = DemoVoiceShopping.call(voice(history + "[지금 오늘]\n" + said), FakeAiModelClient.USAGE);
            assertThat(r.calls()).as(said).isEmpty();
            assertThat(r.text()).contains("?").doesNotContain("ADD_TO_BAG");
        }
        Reply cheap = DemoVoiceShopping.call(voice(history + "[지금 오늘]\n더 싼 거 보여 줘"), FakeAiModelClient.USAGE);
        assertThat(cheap.calls().getFirst().args()).containsEntry("sort", "PRICE_ASC");
        Reply more = DemoVoiceShopping.call(voice(history + "[지금 오늘]\n다른 거 보여 줘"), FakeAiModelClient.USAGE);
        assertThat(more.calls().getFirst().args()).containsEntry("more", "Y");
        String select = "[지금 오늘, 화면 VOICE_PRODUCT ABCD1234]\nXL로 골라 줘";
        Reply selecting = DemoVoiceShopping.call(voice(select), FakeAiModelClient.USAGE);
        var sizeResult = new ToolResult(selecting.calls().getFirst().id(), false,
                "{\"rows\":[{\"styleNo\":\"ABCD1234\",\"needs\":[\"QTY\"],\"size\":\"XL\"}]}");
        assertThat(DemoVoiceShopping.call(voice(select, Message.model(selecting), Message.tools(List.of(sizeResult))), FakeAiModelClient.USAGE).text())
                .contains("SELECT_SIZE").doesNotContain("ADD_TO_BAG");
        String pending = history + "[앞선 질문] 두 번째 하나 담아 줘\n[앞선 답] 사이즈는 무엇으로 할까요?\n[지금 오늘]\nM이요";
        Reply first = DemoVoiceShopping.call(voice(pending), FakeAiModelClient.USAGE);
        assertThat(first.calls().getFirst().args()).containsEntry("styleNo", "EFGH5678").containsEntry("size", "M");
        var result = new ToolResult(first.calls().getFirst().id(), false, "{\"rows\":[{\"styleNo\":\"EFGH5678\",\"needs\":[],\"ready\":true,\"size\":\"M\"}]}");
        assertThat(DemoVoiceShopping.call(voice(pending, Message.model(first), Message.tools(List.of(result))), FakeAiModelClient.USAGE).text()).contains("ADD_TO_BAG");
    }

    @Test
    void voiceContinuesSelectedQuestion() {
        for (String answer : List.of("", "몇 개 담을까요?")) {
            String prompt = "[앞선 질문] [고른 상품 테스트 상품 M]\n이거 담아 줘\n[앞선 답] " + answer
                    + "\n[앞선 답에 보인 상품] 1) ABCD1234\n[지금 오늘, 화면 VOICE_PRODUCT ABCD1234]\n하나";
            Reply first = DemoVoiceShopping.call(voice(prompt), FakeAiModelClient.USAGE);
            assertThat(first.calls()).singleElement().satisfies(c -> assertThat(c.args())
                    .containsEntry("styleNo", "ABCD1234").containsEntry("qty", 1));
            var result = new ToolResult(first.calls().getFirst().id(), false,
                    "{\"rows\":[{\"styleNo\":\"ABCD1234\",\"needs\":[],\"ready\":true}]}");
            assertThat(DemoVoiceShopping.call(voice(prompt, Message.model(first), Message.tools(List.of(result))),
                    FakeAiModelClient.USAGE).text()).contains("ADD_TO_BAG");
        }
        String prompt = "[앞선 질문] [고른 상품 테스트 상품 M]\n어떤 옷이야?\n[앞선 답] \n"
                + "[앞선 답에 보인 상품] 1) ABCD1234\n[지금 오늘, 화면 VOICE_PRODUCT ABCD1234]\n하나";
        Reply first = DemoVoiceShopping.call(voice(prompt), FakeAiModelClient.USAGE);
        var result = new ToolResult(first.calls().getFirst().id(), false,
                "{\"rows\":[{\"styleNo\":\"ABCD1234\",\"needs\":[],\"ready\":true}]}");
        assertThat(DemoVoiceShopping.call(voice(prompt, Message.model(first), Message.tools(List.of(result))),
                FakeAiModelClient.USAGE).text()).doesNotContain("ADD_TO_BAG");
    }

}
