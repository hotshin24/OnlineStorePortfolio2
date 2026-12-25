package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswer.ImageFeatures;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.SearchAnswer.Button;
import com.shop.ai.search.SearchAnswer.Choices;
import com.shop.ai.search.SearchState;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Locale;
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

    private PhotoWords() {}

    /** 상품마다의 까닭. 모델의 글은 쓰지 않고, 사진에서 읽은 컬러로 찾아 그 컬러가 실제로 있는 상품일 때만 말한다. 비슷한 까닭을 지어내지 않는다 */
    static String reason(ImageFeatures seen, String colorCd, ProductSearch.Result found) {
        if (seen == null || seen.color() == null || seen.color().equals("MULTI") || colorCd == null || found == null || !found.state().values(SearchState.Kind.COLOR).equals(List.of(seen.color()))) return "";
        return "Available in " + seen.color().toLowerCase(Locale.ROOT) + ".";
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
