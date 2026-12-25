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

    static final String NONE = "We couldn't find a similar item in our store. Try changing a filter, or use another photo.";

    /**
     * 사진의 옷과 같은 상품이라고 들릴 수 있는 말. 사진을 보낸 답의 글은 서버의 문장이라, 이 목록은 상품마다의 까닭과 이어 물은 답에만 쓴다.
     * 사진을 입에 올리면 모두 뺀다: "사진과 비슷한"도 빠지지만 서버의 문장과 화면이 같은 뜻을 전한다
     */
    private static final Pattern SAME = Pattern.compile("(?i)\\b(?:identical\\w*|exact\\w*|photos?|pictures?|pictured|images?|snapshot|match(?:es|ed)?)\\b|\\bsame\\b(?! (?:colou?r|shade|tone|shape|length|kind|type|category|price))"
            + "|\\b(?:this|that|it|here)(?:'s| is) (?:it|the|your)\\b|\\bthis (?:coat|jacket|knit|shirt|dress|item|piece|one) (?:is|in)\\b|\\bfound (?:it|your|the)\\b|\\b(?:have|got|sell|carry|stock) (?:this|that|it|your)\\b|\\byour (?!budget|size|filters?|search|bag|choices?|price|request)|동일|똑같|같은 (?!색|색상|길이|모양|종류)|사진|이미지|바로 그|그 (?:코트|재킷|니트|셔츠|원피스|상품|제품|옷)");
    private static final Pattern PERSON = Pattern.compile("(?i)\\b(?:she|he|her|his|him|face|skin|hair|(?:wo)?m[ae]n(?!['’]s)|lad(?:y|ies)|gentlem[ae]n|person|people|girls?|boys?|model|wearer|figure|physique|build|age[ds]?|years? old|young\\w*|elderly|tall|petite|curvy|skinny|flatter\\w*|attractive|handsome|beautiful on)\\b"
            + "|\\bbody\\b(?! (?:is|in|of|and|has|fabric|length|with|panel))|\\byour body\\b|\\bsuits? (?:you|your|the|her|him)\\b|\\b(?:you|they)(?:'d| would|'ll| will)? (?:look|seem|appear)\\b|사람|얼굴|몸매|체형|어울리");

    private PhotoWords() {}

    static boolean forbidden(String s) { return SAME.matcher(s).find() || PERSON.matcher(s).find(); }

    private static final Pattern YOU = Pattern.compile("(?i)\\b(?:you|yours?|we|our)\\b");

    /** 상품마다의 까닭은 그 상품만 말한다. 고객이나 가게를 입에 올리면 뺀다 */
    static boolean forbiddenReason(String s) { return forbidden(s) || YOU.matcher(s).find(); }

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
