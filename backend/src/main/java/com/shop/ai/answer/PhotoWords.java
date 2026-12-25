package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswer.ImageFeatures;
import tools.jackson.databind.JsonNode;

import java.util.Set;
import java.util.regex.Pattern;

/** 사진 검색의 답에서 서버가 지키는 것: 정해진 낱말로만 생김새를 받고, 사진의 옷과 같은 상품이라고 하거나 사람을 말하지 않는다 */
public final class PhotoWords {

    public static final Set<String> TYPES = Set.of("COAT", "JACKET", "JUMPER", "VEST", "TSHIRT", "SHIRT", "KNIT", "SWEAT", "PANTS", "DENIM", "SKIRT", "ONEPIECE", "JUMPSUIT", "SNEAKERS", "FORMAL", "BOOTS", "SANDALS",
            "SHOULDER", "TOTE", "BACKPACK", "HAT", "BELT", "SCARF", "GLOVES");
    public static final Set<String> COLORS = Set.of("BLACK", "WHITE", "GRAY", "BEIGE", "BROWN", "NAVY", "BLUE", "GREEN", "KHAKI", "RED", "PINK", "PURPLE", "YELLOW", "ORANGE", "MULTI");
    public static final Set<String> FITS = Set.of("SLIM", "REGULAR", "OVERSIZED", "WIDE"), PATTERNS = Set.of("SOLID", "STRIPE", "CHECK", "GRAPHIC", "FLORAL", "OTHER");
    static final String UNCLEAR = "We couldn't see a clothing item clearly. Please try another photo or a closer crop.";
    static final String SIMILAR = "Here are similar items from our store. They may not be the item in your photo.";

    /** 같은 상품이라는 말. "may not be the same item"도 걸리지만 그때는 서버의 문장이 같은 뜻을 전한다 */
    private static final Pattern SAME = Pattern.compile("(?i)\\bidentical\\b|\\bexact (?:same|match|item|product|piece|one)\\b|\\bsame (?:exact |very )?(?:item|product|piece|one|style|model)\\b|\\bthis is (?:it|the one)\\b|\\bfound (?:it|your)\\b|동일|똑같|같은 (?:상품|제품|옷)");
    private static final Pattern PERSON = Pattern.compile("(?i)\\b(?:she|he|her|his|him|face|skin|body|years old|(?:wo)?man|person|girl|boy)\\b");

    private PhotoWords() {}

    static boolean forbidden(String s) { return SAME.matcher(s).find() || PERSON.matcher(s).find(); }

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
