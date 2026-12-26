package com.shop.ai.model;

import com.shop.ai.model.AiModelClient.*;
import com.shop.ai.search.Said;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SpokenBag;
import com.shop.ai.search.Stated;
import com.shop.product.domain.CategoryNode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** 외부 호출 없는 음성 체험. 말뜻과 도구 선택만 맡고 상품 확인과 담기 판단은 기존 서버에 맡긴다. */
final class DemoVoiceShopping {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String LABEL = "테스트 모델입니다. ";
    private static final Map<String, String> CATEGORY_NAMES = Map.ofEntries(
            Map.entry("COAT", "코트"), Map.entry("JACKET", "재킷&자켓"), Map.entry("KNIT", "니트"),
            Map.entry("TSHIRT", "티셔츠"), Map.entry("PANTS", "바지"), Map.entry("DRESS", "원피스"),
            Map.entry("SHOES", "신발"), Map.entry("BAG", "가방"), Map.entry("BAGS", "가방"), Map.entry("ACC", "액세서리"));
    private static final Map<Kind, String> PARAMS = Map.of(Kind.CATEGORY, "categories", Kind.COLOR, "colors", Kind.SIZE, "sizes",
            Kind.GENDER, "gender", Kind.MIN_PRICE, "minPrice", Kind.MAX_PRICE, "maxPrice", Kind.PRICE_BELOW, "priceBelow");

    static Reply call(Request r, Usage usage) {
        String prompt = r.messages().getFirst().text();
        int at = prompt.lastIndexOf("[지금 ");
        String text = at < 0 ? prompt : prompt.substring(prompt.indexOf('\n', at) + 1);
        // SearchState.describe()는 현재 질문 앞에 한 줄로 붙는다.
        if (text.startsWith("[Current filters: ") || text.startsWith("[Products on screen in order: ")
                || text.startsWith("[Not wanted: ")) {
            int noteEnd = text.indexOf("]\n");
            if (noteEnd >= 0) text = text.substring(noteEnd + 2);
        }
        if (text.startsWith("[고른 상품 ")) {
            int labelEnd = text.indexOf("]\n");
            if (labelEnd >= 0) text = text.substring(labelEnd + 2);
        }
        SpokenBag spoken = new SpokenBag(text);
        Said said = new Said(spoken.text(), () -> categories(prompt));
        Stated stated = said.stated();
        List<String> shown = shown(prompt);
        String no = spoken.ordered() ? spoken.nth(shown) : screen(prompt);
        if (no == null) {
            var waiting = Pattern.compile("\\[(?:담기 대기 상품|고른 담기 상품)] ([A-Z][A-Z0-9]{7,11})").matcher(prompt);
            if (waiting.find()) no = waiting.group(1);
        }
        if (no == null && !spoken.ordered() && shown.size() == 1) no = shown.getFirst();
        boolean add = spoken.asks();
        boolean checkout = text.matches("(?s).*(주문|결제|구매|체크아웃).*");
        boolean bag = text.contains("장바구니") || text.contains("쇼핑백");
        List<String> sizeValues = stated.values(Kind.SIZE);
        if (sizeValues.isEmpty()) sizeValues = List.of("XS", "S", "M", "L", "XL", "XXL", "FREE").stream()
                .filter(v -> said.mentions(Kind.SIZE, v)).toList();
        if (sizeValues.isEmpty()) {
            var numeric = Pattern.compile("(?<![0-9,.])([2-4][0-9]|2[0-9][05])(?![0-9,.]|\\s*(?:원|만|천|개|벌))").matcher(text);
            List<String> numbers = numeric.results().map(m -> (m.group(1).length() == 3 ? "S" : "W") + m.group(1)).distinct().toList();
            if (numbers.size() == 1) sizeValues = numbers;
        }
        boolean sizes = !sizeValues.isEmpty();
        boolean searching = !stated.values(Kind.CATEGORY).isEmpty() || !stated.values(Kind.MAX_PRICE).isEmpty()
                || text.matches("(?s).*(찾아|추천|다른|더 싼|더 저렴).*");
        boolean pending = prompt.contains("[담기 대기 상품] ");
        boolean continuation = spoken.qty() != null || sizes || add || pending && !searching;
        if (no == null && !spoken.ordered() && continuation) no = previousSelection(prompt, shown);

        if (r.messages().size() == 1) {
            if (spoken.refuses()) return end("어떤 상품을 찾거나 고를까요?", List.of(), List.of(), usage);
            if (checkout) return end("주문과 결제는 화면에서 직접 눌러 주세요.", List.of(), List.of(action("OPEN_CHECKOUT", null)), usage);
            if (bag && !add) return end("장바구니를 열게요.", List.of(), List.of(action("OPEN_BAG", null)), usage);
            if (spoken.ordered() || add || !searching && (continuation || no != null && text.matches("(?s).*(이거|이 상품|이걸|보여|열어).*"))) {
                if (no == null) return end("어떤 상품인지 순서나 상품 화면에서 골라 주시겠어요?", List.of(), List.of(), usage);
                Map<String, Object> args = new LinkedHashMap<>();
                args.put("styleNo", no);
                if (stated.values(Kind.COLOR).size() == 1) args.put("color", stated.values(Kind.COLOR).getFirst());
                if (sizeValues.size() == 1) args.put("size", sizeValues.getFirst());
                if (spoken.qty() != null) args.put("qty", spoken.qty());
                return tool(r, "choose_item", args, usage);
            }
            Map<String, Object> args = new LinkedHashMap<>();
            for (var e : PARAMS.entrySet()) {
                List<String> values = stated.values(e.getKey());
                if (values.isEmpty()) continue;
                if (e.getKey() == Kind.MIN_PRICE || e.getKey() == Kind.MAX_PRICE || e.getKey() == Kind.PRICE_BELOW)
                    args.put(e.getValue(), Integer.valueOf(values.getFirst()));
                else args.put(e.getValue(), String.join(",", values.stream().limit(3).toList()));
            }
            if (sizes) args.put("sizes", String.join(",", sizeValues));
            if (text.matches("(?s).*(싼|저렴|낮은 가격).*")) args.put("sort", "PRICE_ASC");
            if (text.matches("(?s).*(다른|다음|더 보여).*")) args.put("more", "Y");
            if (args.isEmpty() && !text.matches("(?s).*(보여|찾아|추천|상품|옷).*"))
                return end("어떤 종류나 색의 상품을 찾으시나요?", List.of(), List.of(), usage);
            return tool(r, "find_products", args, usage);
        }

        Message last = r.messages().getLast();
        ToolCall called = r.messages().stream().flatMap(m -> m.calls().stream()).reduce((a, b) -> b).orElse(null);
        if (called == null || last.results().isEmpty()) return end("다시 말씀해 주시겠어요?", List.of(), List.of(), usage);
        ToolResult result = last.results().getFirst();
        if (result.error()) return end("조건을 다시 말씀해 주시겠어요?", List.of(), List.of(), usage);
        JsonNode rows = JSON.readTree(result.json()).path("rows");
        if (rows.isEmpty()) return end("조회 결과가 없어요. 다른 조건으로 찾아볼까요?", List.of(), List.of(), usage);
        List<Map<String, Object>> products = new ArrayList<>(), actions = new ArrayList<>();
        if (called.name().equals("find_products")) {
            for (JsonNode row : rows) if (row.hasNonNull("styleNo") && products.size() < 4)
                products.add(Map.of("styleNo", row.path("styleNo").asString(), "why", "조회한 상품이에요."));
            if (!products.isEmpty()) actions.add(action("HIGHLIGHT", (String) products.getFirst().get("styleNo")));
            return end("조회한 상품을 보여 드려요. 어떤 상품을 볼까요?", products, actions, usage);
        }
        JsonNode row = rows.get(0);
        String chosen = row.path("styleNo").asString(null);
        if (chosen == null) return end("상품을 다시 골라 주시겠어요?", List.of(), List.of(), usage);
        products.add(Map.of("styleNo", chosen, "why", "고르신 상품이에요."));
        // 이어서 말한 수량·사이즈도 기존 도구가 앞의 부탁과 함께 검증한다.
        if (add || continuation && (pending || previousAsked(prompt))) actions.add(action("ADD_TO_BAG", chosen));
        else actions.add(action("OPEN_PRODUCT", chosen));
        if (!add && !pending && !previousAsked(prompt) && sizes && row.path("needs").valueStream().noneMatch(n -> n.asString().equals("SIZE")) && row.hasNonNull("size")) {
            actions.clear();
            actions.add(action("SELECT_SIZE", chosen));
        }
        String reply = row.hasNonNull("problem") ? "선택 조건을 확인해 주시겠어요?"
                : !row.path("needs").isEmpty() ? "색상, 사이즈와 수량을 알려 주시겠어요?" : "고르신 상품을 확인해 주세요.";
        return end(reply, products, actions, usage);
    }

    private static Reply tool(Request r, String name, Map<String, Object> args, Usage usage) {
        if (r.tools().stream().noneMatch(t -> t.name().equals(name))) return end("어떤 상품을 찾으시나요?", List.of(), List.of(), usage);
        return new Reply(null, List.of(new ToolCall("demo-voice-" + name, name, args)), Stop.TOOL_USE, usage, "demo", "demo");
    }

    private static Map<String, Object> action(String type, String no) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        m.put("styleNo", no);
        return m;
    }

    private static Reply end(String text, List<Map<String, Object>> products, List<Map<String, Object>> actions, Usage usage) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("text", LABEL + text);
        out.put("products", products);
        out.put("actions", actions);
        out.put("choices", null);
        for (String k : List.of("tables", "links", "checkPoints", "drafts", "sources")) out.put(k, List.of());
        return new Reply(JSON.writeValueAsString(out), List.of(), Stop.END, usage, "demo", "demo");
    }

    private static List<CategoryNode> categories(String prompt) {
        var m = Pattern.compile("\\[Categories: ([^\\]]*)]").matcher(prompt);
        List<CategoryNode> out = new ArrayList<>();
        if (m.find()) for (String part : m.group(1).split(", ")) {
            int space = part.indexOf(' ');
            if (space < 1) continue;
            CategoryNode c = new CategoryNode();
            c.pathKey = part.substring(0, space);
            c.name = part.substring(space + 1);
            c.nameKo = CATEGORY_NAMES.get(c.pathKey.substring(c.pathKey.lastIndexOf('/') + 1));
            out.add(c);
        }
        return out;
    }

    private static List<String> shown(String prompt) {
        int at = prompt.lastIndexOf("[앞선 답에 보인 상품] ");
        if (at < 0) return List.of();
        String line = prompt.substring(at).lines().findFirst().orElse("");
        return Pattern.compile("[0-9]+\\) ([A-Z][A-Z0-9]{7,11})(?=,|$)").matcher(line).results().map(m -> m.group(1)).toList();
    }

    private static String screen(String prompt) {
        int at = prompt.lastIndexOf("[지금 ");
        if (at < 0) return null;
        var m = Pattern.compile("화면 VOICE_PRODUCT ([A-Z][A-Z0-9]{7,11})]").matcher(prompt.substring(at).lines().findFirst().orElse(""));
        return m.find() ? m.group(1) : null;
    }

    private static boolean previousAsked(String prompt) {
        int at = prompt.lastIndexOf("[앞선 질문] ");
        if (at < 0) return false;
        String previous = prompt.substring(at);
        return new SpokenBag(previousQuestion(prompt)).asks()
                || previous.contains("[앞선 답] 사이즈는 무엇으로 할까요?")
                || previous.contains("[앞선 답] 색은 무엇으로 할까요?")
                || previous.contains("[앞선 답] 몇 개 담을까요?");
    }

    private static String previousSelection(String prompt, List<String> shown) {
        return new SpokenBag(previousQuestion(prompt)).nth(shown);
    }

    /** 화면 선택 설명 다음 줄에 있는 고객의 말까지 읽고, 답과 이번 질문은 제외한다. */
    private static String previousQuestion(String prompt) {
        String marker = "[앞선 질문] ";
        int at = prompt.lastIndexOf(marker);
        if (at < 0) return "";
        int end = prompt.indexOf("\n[앞선 답]", at);
        return end < 0 ? "" : prompt.substring(at + marker.length(), end);
    }
}
