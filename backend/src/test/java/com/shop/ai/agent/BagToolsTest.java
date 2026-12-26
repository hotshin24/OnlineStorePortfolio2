package com.shop.ai.agent;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswer.Action;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.search.BagPick;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SpokenBag;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Screen;
import com.shop.ai.tool.AiToolGate.Outcome;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductCard;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 음성 쇼핑의 담기: 상품·색·사이즈·수량을 고객이 말했거나 고른 때만 바로 담는다 (AI-100 A). 모델과 DB 없이 */
class BagToolsTest {

    private static final String COAT = "MW26FWCT101", SHIRT = "MW26FWTS102", BAG = "MW26FWBG103";

    private static ProductDetail.Color color(long id, String cd, String name, Object... sizes) {
        ProductDetail.Color c = new ProductDetail.Color();
        c.colorCd = cd;
        c.colorDisplayNm = name;
        for (int i = 0; i < sizes.length; i += 2) {
            ProductDetail.Sku k = new ProductDetail.Sku();
            k.skuId = id + i / 2;
            k.sizeCd = (String) sizes[i];
            k.purchasable = (Boolean) sizes[i + 1];
            k.salePriceAmt = BigDecimal.valueOf(300_000);
            c.skus.add(k);
        }
        return c;
    }

    private static ProductDetail detail(String no, Integer limit, ProductDetail.Color... colors) {
        ProductDetail d = new ProductDetail();
        d.styleNo = no;
        d.styleNm = "Item " + no;
        d.perOrderLimitQty = limit;
        d.colors.addAll(List.of(colors));
        return d;
    }

    private static final Map<String, ProductDetail> ALL = Map.of(
            COAT, detail(COAT, 3, color(11, "BK", "Black", "S", true, "M", true, "L", false), color(21, "NV", "Dark Navy", "S", true, "M", true)),
            SHIRT, detail(SHIRT, null, color(31, "WH", "White", "S", true, "M", true, "L", true, "XL", true)),
            BAG, detail(BAG, null, color(41, "BR", "Brown", "FREE", true)));
    private static final ProductQueryService PRODUCTS = new ProductQueryService(null, null, null, null) {
        @Override public List<ProductCard> cards(SalesChannel ch, List<String> nos) { return nos.stream().filter(ALL::containsKey).map(n -> new ProductCard()).toList(); }
        @Override public ProductDetail detail(SalesChannel ch, String no) { return ALL.get(no); }
        @Override public Map<String, String> colorFamilies() { return Map.of("BK", "BLACK", "NV", "NAVY", "WH", "WHITE", "BR", "BROWN"); }
    };
    private static final AiTool CHOOSE = new BagTools(PRODUCTS).choose();
    private static final SearchState SHOWN = SearchState.EMPTY.show(List.of(SHIRT, COAT, BAG));

    private static Screen on(String no) { return new Screen(no, null, null); }

    private static BagPick pick(String said, SearchState state, Screen screen, String no, Object... kv) { return (BagPick) rows(said, state, screen, no, kv).state(); }

    private static Rows rows(String said, SearchState state, Screen screen, String no, Object... kv) {
        Map<String, Object> args = new LinkedHashMap<>(Map.of("styleNo", no));
        for (int i = 0; i < kv.length; i += 2) args.put((String) kv[i], kv[i + 1]);
        return CHOOSE.query().run(new AiTool.Call(null, args, null, null, new AiTool.Talk(said, state, screen)));
    }

    private static AiAnswer answer(String json, Rows... all) {
        Map<String, Outcome> evidence = new LinkedHashMap<>();
        for (Rows r : all) evidence.put("r" + (evidence.size() + 1), new Outcome("choose_item", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 25, 10, 0), r.rows(), r.summary(), r.conditions(), r.totalCnt(), false, r.state(), null));
        return AiAnswerReader.read(json, "", evidence, new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), false, true, false, false));
    }

    private static final String ADD = "{\"text\":\"담을게요.\",\"actions\":[{\"type\":\"ADD_TO_BAG\",\"styleNo\":null}]}";

    @Test
    void colorThenSizeThenRepeatSelection() {
        ProductDetail d = ALL.get(COAT);
        var saved = List.copyOf(d.colors);
        try {
            d.colors.clear();
            d.colors.addAll(List.of(color(101, "I", "Indigo", "S", true, "M", true),
                    color(111, "W", "Off White", "S", true, "M", true)));
            BagPick first = pick("한 벌 담아 줘", SearchState.EMPTY, on(COAT), COAT);
            assertThat(first.needs()).containsExactly("COLOR", "SIZE");
            BagPick colored = pick("인디고", SearchState.EMPTY, new Screen(COAT, null, first.pending()), COAT);
            assertThat(colored.needs()).containsExactly("SIZE");
            BagPick sized = pick("스몰", SearchState.EMPTY, new Screen(COAT, null, colored.pending()), COAT);
            assertThat(sized.ready()).isTrue();
            assertThat(sized.skuId()).isEqualTo(101);
            BagPick repeated = pick("하나 더 추가해 줘", SearchState.EMPTY,
                    new Screen(null, new Screen.Sku(COAT, sized.colorCd(), sized.size()), null), COAT);
            assertThat(repeated.ready()).isTrue();
            assertThat(repeated.skuId()).isEqualTo(sized.skuId());
            assertThat(repeated.qty()).isEqualTo(1);
        } finally { d.colors.clear(); d.colors.addAll(saved); }
    }

    @Test
    void spokenProductColorsAndPending() {
        ProductDetail d = ALL.get(COAT);
        var saved = List.copyOf(d.colors);
        try {
            d.colors.clear();
            d.colors.addAll(List.of(color(101, "I", "Indigo", "W28", true, "W30", true),
                    color(111, "O", "Bright Orange", "W28", true), color(121, "B", "Mid Blue", "W28", true),
                    color(131, "W", "Off White", "W28", true), color(141, "G", "Washed Green", "W28", true)));
            for (var e : Map.of("인디고", "I", "미드 블루", "B", "중간 파랑", "B", "오프 화이트", "W",
                    "아이보리", "W", "오렌지", "O", "주황", "O", "초록", "G").entrySet()) {
                BagPick b = pick(e.getKey() + " 색 28 사이즈로 한 벌 담아 줘", SearchState.EMPTY, on(COAT), COAT, "size", "W28");
                assertThat(b.ready()).as(e.getKey() + b.needs()).isTrue();
                assertThat(b.colorCd()).isEqualTo(e.getValue());
            }
            BagPick first = pick("28 사이즈로 두 벌 담아 줘", SearchState.EMPTY, on(COAT), COAT, "size", "W28");
            assertThat(first.pending()).isEqualTo(new BagPick.Pending(COAT, null, "W28", 2));
            BagPick again = pick("네", SearchState.EMPTY, new Screen(COAT, null, first.pending()), COAT);
            assertThat(again.pending()).isEqualTo(first.pending());
            assertThat(again.ready()).isFalse();
            BagPick done = pick("인디고", SearchState.EMPTY, new Screen(COAT, null, again.pending()), COAT);
            assertThat(done.ready()).isTrue();
            assertThat(done.qty()).isEqualTo(2);
            assertThat(done.skuId()).isEqualTo(101);
            assertThat(pick("하나 더", SearchState.EMPTY, new Screen(COAT, new Screen.Sku(COAT, "I", "W28"), null), COAT).ready()).isTrue();
            d.colors.add(color(151, "G2", "Dark Green", "W28", true));
            d.colors.add(color(161, "B2", "Light Blue", "W28", true));
            assertThat(pick("미드 블루 28 사이즈 한 벌 담아 줘", SearchState.EMPTY, on(COAT), COAT, "size", "W28").colorCd()).isEqualTo("B");
            assertThat(pick("초록 한 벌 담아 줘", SearchState.EMPTY, on(COAT), COAT).ready()).isFalse();
        } finally { d.colors.clear(); d.colors.addAll(saved); }
    }

    @Test
    @DisplayName("넷을 모두 말했거나 하나뿐이면 바로 담는다")
    void ready() {
        BagPick p = pick("검은색 M으로 하나 담아 줘", SHOWN, on(COAT), COAT, "color", "Black", "size", "M", "qty", 1);
        assertThat(p.ready()).isTrue();
        assertThat(p.skuId()).isEqualTo(12);
        assertThat(pick("두 번째 거 네이비 스몰 사이즈 두 벌 장바구니에 넣어 줘", SHOWN, Screen.NONE, COAT, "color", "Dark Navy", "size", "S", "qty", 2)).satisfies(x -> {
            assertThat(x.ready()).as(x.needs().toString()).isTrue();
            assertThat(x.skuId()).isEqualTo(21);
            assertThat(x.qty()).isEqualTo(2);
        });
        assertThat(pick("이거 한 개 담아 줘", SearchState.EMPTY, on(BAG), BAG).ready()).as("색과 사이즈가 하나뿐").isTrue();
        assertThat(pick("엠 사이즈 하나 담아 줘", SearchState.EMPTY, on(SHIRT), SHIRT, "size", "M").ready()).as("음성 인식이 한글로 적은 글자").isTrue();
    }

    @Test
    @DisplayName("모델이 짐작한 값은 확인한 것이 아니다: 말하지 않은 색, 사이즈, 수량, 상품은 needs에 남는다")
    void guessed() {
        assertThat(pick("이거 담아 줘", SearchState.EMPTY, on(COAT), COAT, "color", "Black", "size", "M", "qty", 1).needs()).containsExactly("COLOR", "SIZE", "QTY");
        assertThat(pick("M으로 하나 담아 줘", SHOWN, Screen.NONE, COAT, "color", "Black", "size", "M", "qty", 1).needs()).as("화면에 셋이 있고 어느 것인지 말하지 않음").containsExactly("PRODUCT", "COLOR");
        assertThat(pick("첫 번째 거 M으로 하나 담아 줘", SHOWN, on(COAT), COAT, "color", "Black", "size", "M", "qty", 1).needs()).as("차례가 가리키는 상품이 다름").contains("PRODUCT");
        assertThat(pick("M 말고 S로 하나 담아 줘", SearchState.EMPTY, on(SHIRT), SHIRT, "size", "S", "qty", 1).ready()).as("두 사이즈를 말하면 되묻는다").isFalse();
        assertThat(pick("L로 하나 담아 줘", SearchState.EMPTY, on(SHIRT), SHIRT, "size", "M", "qty", 1).needs()).as("말한 것과 모델의 값이 다름").contains("SIZE");
        assertThat(pick("M 세 개 담아 줘", SearchState.EMPTY, on(SHIRT), SHIRT, "size", "M", "qty", 1).qty()).as("들은 수를 쓴다").isEqualTo(3);
        assertThat(pick("M 하나 담아 줘", SearchState.EMPTY.set(Kind.COLOR, List.of("BLACK"), true), on(COAT), COAT, "color", "Black", "size", "M").ready()).as("앞에서 검은색을 찾았고 그 색이 하나뿐").isTrue();
        assertThat(pick("검은색 M 하나 보여 줘", SearchState.EMPTY, on(COAT), COAT, "color", "Black", "size", "M").ready()).as("담아 달라고 하지 않음").isFalse();
        assertThat(pick("검은색 M 하나 담지 마", SearchState.EMPTY, on(COAT), COAT, "color", "Black", "size", "M").ready()).isFalse();
    }

    @Test
    @DisplayName("화면에서 고른 SKU는 말한 것으로 본다. 말한 사이즈가 다르면 말한 쪽을 확인한다")
    void selected() {
        Screen m = new Screen(COAT, new Screen.Sku(COAT, "NV", "M"), null);
        BagPick p = pick("하나 담아 줘", SearchState.EMPTY, m, COAT);
        assertThat(p.ready()).as(p.needs().toString()).isTrue();
        assertThat(p.skuId()).isEqualTo(22);
        assertThat(pick("S로 하나 담아 줘", SearchState.EMPTY, m, COAT, "size", "S").skuId()).isEqualTo(21);
        assertThat(pick("검은색으로 하나 담아 줘", SearchState.EMPTY, m, COAT, "color", "Dark Navy").needs()).contains("COLOR");
    }

    @Test
    @DisplayName("품절, 한도, 없는 사이즈는 담지 않고 까닭을 말한다")
    void problems() {
        Rows sold = rows("검은색 L 하나 담아 줘", SearchState.EMPTY, on(COAT), COAT, "color", "Black", "size", "L");
        assertThat(((BagPick) sold.state()).problem()).isEqualTo("SOLD_OUT");
        AiAnswer a = answer(ADD, sold);
        assertThat(a.actions()).isEmpty();
        assertThat(a.text()).isEqualTo("L 사이즈는 품절이에요. 지금은 S, M 사이즈가 있어요.");
        assertThat(pick("검은색 M 네 개 담아 줘", SearchState.EMPTY, on(COAT), COAT, "color", "Black", "size", "M").problem()).isEqualTo("LIMIT");
        assertThat(pick("검은색 XXL 하나 담아 줘", SearchState.EMPTY, on(COAT), COAT, "color", "Black", "size", "XXL").problem()).isEqualTo("NOT_FOUND");
        assertThat(rows("하나 담아 줘", SearchState.EMPTY, Screen.NONE, "MW26FWXX999").rows()).as("보이지 않는 상품").isEmpty();
    }

    @Test
    @DisplayName("되묻고 나면 앞에서 확인한 것이 이어진다. 그만두면 이어지지 않는다")
    void continues() {
        AiAnswer first = answer(ADD, rows("검은색으로 하나 담아 줘", SearchState.EMPTY, on(COAT), COAT, "color", "Black", "qty", 1));
        assertThat(first.actions()).isEmpty();
        assertThat(first.text()).isEqualTo("사이즈는 무엇으로 할까요? S, M 중에 골라 주세요.");
        assertThat(first.pending()).isEqualTo(new BagPick.Pending(COAT, "BK", null, 1));
        BagPick next = pick("M이요", SearchState.EMPTY, new Screen(COAT, null, first.pending()), COAT, "size", "M");
        assertThat(next.ready()).as(next.needs().toString()).isTrue();
        assertThat(next.skuId()).isEqualTo(12);
        assertThat(pick("이건 어떤 옷이야?", SearchState.EMPTY, new Screen(COAT, null, first.pending()), COAT, "size", "M").asked()).as("딴 이야기로 넘어가면 앞의 부탁을 잇지 않는다").isFalse();
        assertThat(pick("아니 됐어", SearchState.EMPTY, new Screen(COAT, null, first.pending()), COAT, "size", "M").ready()).isFalse();
        assertThat(pick("M이요", SearchState.EMPTY, new Screen(SHIRT, null, first.pending()), SHIRT, "size", "M").ready()).as("다른 상품으로 옮겨 붙지 않는다").isFalse();
    }

    @Test
    @DisplayName("화면 동작: 값은 서버가 채운다. 모르는 동작, 셋 넘는 동작, 조회하지 않은 품번이면 모두 버린다")
    void actions() {
        Rows ok = rows("검은색 M으로 하나 담아 줘", SearchState.EMPTY, on(COAT), COAT, "color", "Black", "size", "M", "qty", 1);
        AiAnswer a = answer(ADD, ok);
        assertThat(a.actions()).containsExactly(new Action("ADD_TO_BAG", COAT, null, 12L, 1, List.of()));
        assertThat(a.text()).isEqualTo("담을게요.");
        assertThat(a.pending()).isNull();
        assertThat(answer("{\"text\":\"네.\",\"actions\":[{\"type\":\"SELECT_COLOR\"},{\"type\":\"SELECT_SIZE\"},{\"type\":\"OPEN_CHECKOUT\"}]}", ok).actions())
                .containsExactly(new Action("SELECT_COLOR", COAT, "BK", null, null, null), new Action("SELECT_SIZE", COAT, null, 12L, null, null), new Action("OPEN_CHECKOUT", null, null, null, null, null));
        for (String bad : List.of("[{\"type\":\"PLACE_ORDER\"}]", "[{\"type\":\"OPEN_BAG\"},{\"type\":\"PAY\"}]", "[{\"type\":\"OPEN_PRODUCT\",\"styleNo\":\"MW26FWXX999\"}]",
                "[{\"type\":\"OPEN_BAG\"},{\"type\":\"OPEN_BAG\"},{\"type\":\"OPEN_BAG\"},{\"type\":\"OPEN_BAG\"}]")) {
            AiAnswer x = answer("{\"text\":\"네.\",\"actions\":" + bad + "}", ok);
            assertThat(x.actions()).as(bad).isEmpty();
            assertThat(x.missingParts()).containsExactly("화면 동작");
        }
        assertThat(answer("{\"text\":\"네.\",\"actions\":[{\"type\":\"ADD_TO_BAG\",\"skuId\":99,\"qty\":50}]}", ok)).as("모델은 SKU와 수량을 줄 수 없다").isNull();
        assertThat(answer(ADD)).as("확인하지 않고 담자고 함").satisfies(x -> assertThat(x.actions()).isEmpty());
        assertThat(answer(ADD, rows("이거 담아 줘", SearchState.EMPTY, on(BAG), BAG)).actions()).as("수량만 모르면 화면이 단추로 묻는다").containsExactly(new Action("ADD_TO_BAG", BAG, null, 41L, 1, List.of("QTY")));
        AiAnswerReader.Rules finder = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), false);
        assertThat(AiAnswerReader.read("{\"text\":\"Ok.\",\"actions\":[{\"type\":\"OPEN_BAG\"}]}", "", Map.of(), finder).actions()).as("다른 도우미에는 없다").isNull();
    }

    @Test
    @DisplayName("담는 동작이 없는데 담는다고 하거나, 주문과 결제를 했다고 하면 서버의 문장으로 바꾼다")
    void claims() {
        for (String s : List.of("담을게요.", "담았어요.", "장바구니에 담았어요.", "장바구니에 추가했습니다.", "장바구니로 옮겼어요.", "카트에 넣었어요.", "추가했어요.", "넣어 둘게요.", "장바구니에 있어요.", "담았는데 더 볼까요?", "두 개로 늘렸어요.", "하나 뺐어요.", "수량을 바꿨어요.", "찜했어요.", "두 개 더 담겨요.", "바로 사 드릴게요.", "찜 목록에 올렸어요.", "쿠폰을 적용했어요.")) assertThat(answer("{\"text\":\"" + s + "\",\"actions\":[]}").text()).as(s).isEqualTo("아직 담지 않았어요. 담으려면 어떤 상품을 몇 개 담을지 말해 주세요.");
        for (String s : List.of("주문을 넣었어요.", "주문 넣을게요.", "주문 접수했어요.", "계산했어요.", "결제까지 끝냈어요.", "주문은 화면에서 직접 눌러 주세요.", "구매해 뒀어요.", "주문했는데 더 볼까요?")) assertThat(answer("{\"text\":\"" + s + "\",\"actions\":[]}").text()).as(s).isEqualTo("주문과 결제는 화면에서 직접 눌러 주세요.");
        for (String s : List.of("준비해 뒀어요.", "곧 배송돼요.", "다 끝냈어요.", "처리했어요.")) assertThat(answer("{\"text\":\"" + s + "\",\"actions\":[]}").text()).as(s).isEqualTo("화면에서 확인해 주세요.");
        assertThat(answer("{\"text\":\"검은색 코트예요. 주문을 넣었어요. 하나 담아 드릴까요?\",\"actions\":[]}").text()).as("상품 이야기와 물음은 남는다").isEqualTo("검은색 코트예요. 하나 담아 드릴까요? 주문과 결제는 화면에서 직접 눌러 주세요.");
        for (String s : List.of("주문했어요.", "결제가 완료됐습니다.", "바로 주문할게요.", "결제를 마쳤습니다.")) assertThat(answer("{\"text\":\"" + s + "\",\"actions\":[]}").text()).as(s).startsWith("주문과 결제는 화면에서");
        for (String s : List.of("담을까요?", "하나 담아 드릴까요?", "검은색 코트예요.", "소매가 넉넉한 코트예요.", "노트북을 넣을 수 있는 가방이에요.", "주머니에 손을 넣고 걷기 좋아요.", "겨울 분위기를 담은 옷이에요.")) assertThat(answer("{\"text\":\"" + s + "\",\"actions\":[]}").text()).as(s).isEqualTo(s);
    }

    @Test
    @DisplayName("고객의 말에서 수량, 차례, 부탁을 읽는다")
    void words() {
        for (String s : List.of("하나 담아 줘", "한 개만 담아줘", "1개 넣어 줘", "두 번째 거 하나 담아 줘", "add one please")) assertThat(new SpokenBag(s).qty()).as(s).isEqualTo(1);
        for (String s : List.of("담아 줘", "한번 담아 볼까", "네 담아 주세요", "두 번째 거 담아 줘", "한 개 아니 두 개 담아 줘", "30만 원 이하로 담아 줘")) assertThat(new SpokenBag(s).qty()).as(s).isNull();
        assertThat(new SpokenBag("열 벌 담아 줘").qty()).isEqualTo(10);
        assertThat(new SpokenBag("세 번째 거").nth(List.of("A", "B", "C"))).isEqualTo("C");
        assertThat(new SpokenBag("마지막 거").nth(List.of("A", "B"))).isEqualTo("B");
        assertThat(new SpokenBag("다섯 번째 거").nth(List.of("A", "B"))).isNull();
        for (String s : List.of("담지 마", "담을까?", "장바구니에서 빼 줘", "담아도 될까", "나중에 담을게", "보여 줘")) assertThat(new SpokenBag(s).asks()).as(s).isFalse();
        assertThat(new SpokenBag("엘 사이즈로 엘로우 하나").text()).contains(" l ").contains("엘로우");
    }
    @Test
    @DisplayName("음성 테스트 모델의 조회 결과를 기존 담기 확인과 화면 동작 변환에 연결한다")
    void demoVoiceUsesVerifiedBag() throws Exception {
        var model = new com.shop.ai.model.DemoAiModelClient(null);
        for (String said : List.of("검은색 M으로 하나 담아 줘", "검은색으로 하나 담아 줘", "M으로 골라 줘")) {
            String prompt = "[앞선 답에 보인 상품] 1) " + SHIRT + ", 2) " + COAT + ", 3) " + BAG
                    + "\n[지금 오늘, 화면 VOICE_PRODUCT " + COAT + "]\n" + said;
            var specs = List.of(new com.shop.ai.model.AiModelClient.ToolSpec("choose_item", "", Map.<String, Object>of(), List.of("styleNo")));
            var request = new com.shop.ai.model.AiModelClient.Request("VOICE_SHOPPING", "demo", "",
                    List.of(com.shop.ai.model.AiModelClient.Message.user(prompt)), specs, 1000,
                    java.time.Duration.ofSeconds(5), com.shop.ai.model.AiModelClient.Options.DEFAULT, null);
            var first = model.call(request);
            assertThat(first.calls()).singleElement().satisfies(c -> assertThat(c.name()).isEqualTo("choose_item"));
            var call = first.calls().getFirst();
            Rows checked = CHOOSE.query().run(new AiTool.Call(null, call.args(), null, null, new AiTool.Talk(said, SHOWN, on(COAT))));
            String json = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(Map.of("rows", checked.rows()));
            var finished = model.call(new com.shop.ai.model.AiModelClient.Request(request.agent(), request.model(), request.system(),
                    List.of(request.messages().getFirst(), com.shop.ai.model.AiModelClient.Message.model(first),
                            com.shop.ai.model.AiModelClient.Message.tools(List.of(new com.shop.ai.model.AiModelClient.ToolResult(call.id(), false, json)))),
                    specs, 1000, request.timeout(), request.options(), null));
            assertThat(finished.text()).contains("테스트 모델");
            AiAnswer a = answer(finished.text(), checked);
            assertThat(a).as(said).isNotNull();
            if (said.equals("검은색 M으로 하나 담아 줘")) {
                assertThat(a.actions()).containsExactly(new Action("ADD_TO_BAG", COAT, null, 12L, 1, List.of()));
            } else if (said.equals("검은색으로 하나 담아 줘")) {
                assertThat(a.actions()).isEmpty();
                assertThat(a.text()).contains("사이즈는 무엇으로 할까요?");
            } else {
                assertThat(a.actions()).noneMatch(x -> x.type().equals("ADD_TO_BAG"));
            }
        }
    }

    @Test
    void serverVoiceUsesConfirmedSelection() {
        Rows selected = rows("검은색 M으로 하나 담아 줘", SearchState.EMPTY, on(COAT), COAT, "color", "Black", "size", "M", "qty", 1);
        Outcome outcome = new Outcome("choose_item", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 25, 10, 0), selected.rows(), selected.summary(), selected.conditions(), selected.totalCnt(), false, selected.state(), null);
        var rules = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), false, true, false, false).voiceText(true);
        AiAnswer a = AiAnswerReader.read(ADD, "", Map.of("r1", outcome), rules);
        assertThat(a.actions()).containsExactly(new Action("ADD_TO_BAG", COAT, null, 12L, 1, List.of()));
        assertThat(a.text()).isEqualTo("담을게요.");
        assertThat(a.pending()).isNull();
        assertThat(a.tables()).isEmpty();
        assertThat(a.checkPoints()).isEmpty();
    }

}
