package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswer.ImageFeatures;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.SearchAnswer.Button;
import com.shop.ai.search.SearchAnswer.Choices;
import com.shop.ai.search.SearchState;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 사진 검색의 답에서 서버가 지키는 것: 정해진 낱말로만 생김새를 받고, 글은 모두 서버가 쓴다. 모델이 고르는 것은 상품과 생김새뿐이다 (AI-251) */
public final class PhotoWords {

    public static final Set<String> TYPES = Set.of("COAT", "JACKET", "JUMPER", "VEST", "TSHIRT", "SHIRT", "KNIT", "SWEAT", "PANTS", "DENIM", "SKIRT", "ONEPIECE", "JUMPSUIT", "SNEAKERS", "FORMAL", "BOOTS", "SANDALS",
            "SHOULDER", "TOTE", "BACKPACK", "HAT", "BELT", "SCARF", "GLOVES");
    public static final Set<String> COLORS = Set.of("BLACK", "WHITE", "GRAY", "BEIGE", "BROWN", "NAVY", "BLUE", "GREEN", "KHAKI", "RED", "PINK", "PURPLE", "YELLOW", "ORANGE", "MULTI");
    public static final Set<String> FITS = Set.of("SLIM", "REGULAR", "OVERSIZED", "WIDE"), PATTERNS = Set.of("SOLID", "STRIPE", "CHECK", "GRAPHIC", "FLORAL", "OTHER");
    static final String UNCLEAR = "We couldn't see a clothing item clearly. Please try another photo or a closer crop.";
    static final String SIMILAR = "Here are similar items from our store. They may not be the item in your photo.";

    static final String NONE = "We couldn't find a similar item in our store. Try changing a filter, or use another photo.";
    static final String FOUND = "Here are items that match your filters.", TABLE = "Here are the details from our store.";

    /** 고객이 "되도록"이라고 한 조건을 빼고 찾은 답 (HX-50) */
    static final String CLOSEST = "Nothing matches every filter, so here are the closest items we found.";

    private PhotoWords() {}

    /** 사진 없이 이어 물은 답의 글. 뺀 조건이 있으면 맞는 상품이라고 하지 않는다 */
    static String found(ProductSearch.Result found) { return found != null && !found.relaxed().isEmpty() ? CLOSEST : FOUND; }

    /** 상품마다의 까닭. 모델의 글은 쓰지 않고, 사진에서 읽은 컬러로 찾아 그 컬러가 실제로 있는 상품일 때만 말한다. 비슷한 까닭을 지어내지 않는다 */
    static String reason(ImageFeatures seen, String colorCd, ProductSearch.Result found) {
        if (seen == null || seen.color() == null || seen.color().equals("MULTI") || colorCd == null || found == null || !found.state().values(SearchState.Kind.COLOR).equals(List.of(seen.color()))) return "";
        return "Available in " + seen.color().toLowerCase(Locale.ROOT) + ".";
    }

    static final String DIFFERENT = "These match your filters, but they may look different from the item in your photo.";
    /** 사진에서 읽은 종류 → 우리 분류. 하위 분류로 찾은 것도 같은 종류다 */
    private static final Map<String, String> CATEGORY = Map.ofEntries(Map.entry("COAT", "OUTER/COAT"), Map.entry("JACKET", "OUTER/JACKET"), Map.entry("JUMPER", "OUTER/JUMPER"), Map.entry("VEST", "OUTER/VEST"), Map.entry("TSHIRT", "TOP/TSHIRT"), Map.entry("SHIRT", "TOP/SHIRT"),
            Map.entry("KNIT", "TOP/KNIT"), Map.entry("SWEAT", "TOP/SWEAT"), Map.entry("PANTS", "BOTTOM/PANTS"), Map.entry("DENIM", "BOTTOM/DENIM"), Map.entry("SKIRT", "BOTTOM/SKIRT"), Map.entry("ONEPIECE", "DRESS/ONEPIECE"), Map.entry("JUMPSUIT", "DRESS/JUMPSUIT"),
            Map.entry("SNEAKERS", "SHOES/SNEAKERS"), Map.entry("FORMAL", "SHOES/FORMAL"), Map.entry("BOOTS", "SHOES/BOOTS"), Map.entry("SANDALS", "SHOES/SANDALS"), Map.entry("SHOULDER", "BAG/SHOULDER"), Map.entry("TOTE", "BAG/TOTE"), Map.entry("BACKPACK", "BAG/BACKPACK"),
            Map.entry("HAT", "ACC/HAT"), Map.entry("BELT", "ACC/BELT"), Map.entry("SCARF", "ACC/SCARF"), Map.entry("GLOVES", "ACC/GLOVES"));

    /** 사진을 보낸 답의 글 (HX-14). 읽은 종류나 색과 다른 조건으로 찾았으면 비슷하다고 하지 않는다: 고객이 글로 바꿔 달라고 했을 수도, 모델이 어긋났을 수도 있어 까닭은 말하지 않는다 */
    static String line(ImageFeatures seen, ProductSearch.Result found) {
        if (seen == null || found == null) return SIMILAR;
        List<String> types = found.state().values(SearchState.Kind.CATEGORY), colors = found.state().values(SearchState.Kind.COLOR);
        String path = seen.type() == null ? null : CATEGORY.get(seen.type());
        boolean type = path == null || types.isEmpty() || types.stream().anyMatch(t -> t.equals(path) || t.startsWith(path + "/") || path.startsWith(t + "/"));
        boolean color = seen.color() == null || seen.color().equals("MULTI") || colors.isEmpty() || colors.contains(seen.color());
        if (found.relaxed().stream().anyMatch(c -> c.source() == SearchState.Source.MESSAGE || c.source() == SearchState.Source.CHOICE)) return CLOSEST;
        return type && color ? SIMILAR : found.relaxed().isEmpty() ? DIFFERENT : CLOSEST;
    }

    /** 모델이 고른 단추에서 서버가 이름을 붙인 것만 남기고 묻는 글은 서버의 문장으로 */
    static Choices plain(Choices c) {
        if (c == null) return null;
        List<Button> out = c.options().stream().filter(b -> !b.kind().equals("TEXT")).toList();
        return out.size() < 2 ? null : new Choices("What would you like to change?", out, c.conditionHash());
    }

    /** 목록에 없는 말은 버린다. 종류도 컬러도 모르면 null */
    static ImageFeatures features(JsonNode f) {
        ImageFeatures x = new ImageFeatures(one(f, "type", TYPES), one(f, "color", COLORS), one(f, "fit", FITS), one(f, "pattern", PATTERNS));
        return x.type() == null && x.color() == null ? null : x;
    }

    private static String one(JsonNode f, String name, Set<String> allowed) {
        String v = f.path(name).asString("");
        return allowed.contains(v) ? v : null;
    }
}
