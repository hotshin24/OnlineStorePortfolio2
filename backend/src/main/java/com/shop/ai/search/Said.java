package com.shop.ai.search;

import com.shop.ai.search.SearchState.Kind;
import com.shop.product.domain.CategoryNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 고객이 이번 글에서 그 값을 직접 말했는가 (AI-104 B, 검토서 01의 5-7). 필수 조건은 이것이 참이거나 단추를 눌렀을 때만 바뀐다.
 * 낱말표에 없는 말이면 거짓이다. 그때는 바꾸지 않고 단추로 묻는다. 부정한 말("not black", "검정 말고")은 말한 것으로 치지 않는다.
 */
public final class Said {

    private static final Pattern NOT = Pattern.compile("\\b(?:no|not|without|except|but not|instead of|rather than|other than|anything but|(?:don'?t|do not) (?:want|like|need))\\s+(?:(?:a|an|any|the|in)\\s+)?[\\w,.'-]+(?:\\s*(?:,|\\bor\\b|\\band\\b)\\s*[\\w,.'-]+)*"
            + "|\\S+\\s*(?:은|는|이|가|을|를|도)?\\s*(?:말고|빼고|빼줘|제외|아닌|아니고|없이|싫)");
    private static final Pattern PREFERS = Pattern.compile("\\b(?:ideally|if possible|prefer\\w*|would be nice|nice to have|maybe|perhaps|if you (?:can|have))\\b|되도록|가능하면|가능하다면|가급적|이왕이면|있으면|좋겠|선호");
    private static final Pattern SOLD_OUT = Pattern.compile("\\bsold[- ]?out\\b|\\bout of stock\\b|\\bunavailable\\b|품절|매진");

    private static final Map<String, Pattern> COLORS = Map.ofEntries(
            word("BLACK", "black", "블랙|검정|검은|까만"), word("WHITE", "white|ivory", "화이트|흰|하얀|아이보리"), word("GRAY", "gr[ae]y|charcoal", "그레이|회색|차콜"),
            word("BEIGE", "beige|cream|ecru|oatmeal|camel|sand", "베이지|크림|오트밀|카멜"), word("BROWN", "brown|chocolate|tan|taupe|camel", "브라운|갈색|밤색|카멜"), word("NAVY", "navy", "네이비|남색|곤색"),
            word("BLUE", "blue|cobalt|indigo", "블루|파란|파랑|하늘색"), word("GREEN", "green|emerald|mint|sage|teal", "그린|초록|녹색|민트"), word("KHAKI", "khaki|olive|moss", "카키|올리브"), word("RED", "red|burgundy|wine", "레드|빨간|빨강|버건디|와인"),
            word("PINK", "pink", "핑크|분홍"), word("PURPLE", "purple|violet|lavender", "퍼플|보라"), word("YELLOW", "yellow|mustard|gold", "옐로|노란|노랑|머스터드|골드"), word("ORANGE", "orange", "오렌지|주황"),
            word("MULTI", "multi(?:colou?r(?:ed)?)?|colou?rful|patterned|plaid|striped", "멀티|여러 색|무늬"));
    private static final Map<String, Pattern> GENDERS = Map.ofEntries(
            word("MALE", "men|man|mens|male|guys?|boys?|him|his|husband|boyfriend|dad|father|brother|son|grandpa|grandfather|uncle", "남자|남성|남편|남친|아빠|아버지|오빠|아들|할아버지"),
            word("FEMALE", "women|woman|womens|female|lady|ladies|girls?|her|hers|wife|girlfriend|mom|mum|mother|sister|daughter|grandma|grandmother|aunt", "여자|여성|아내|여친|엄마|어머니|언니|누나|딸|할머니"));
    private static final Map<String, Pattern> SIZES = Map.ofEntries(
            word("XS", "xs|extra[- ]small|x-small", "엑스스몰"), word("S", "s|(?<!extra[- ])(?<!x-)small", "(?<!엑스)스몰"), word("M", "m|medium", "미디엄|미듐"), word("L", "l|(?<!extra[- ])(?<!x-)large", "(?<!엑스)라지"),
            word("XL", "xl|(?<!extra[- ])extra[- ]large|(?<!x)x-large", "(?<!엑스)엑스라지"), word("XXL", "xxl|2xl|extra[- ]extra[- ]large|xx-large", "투엑스라지"), word("FREE", "free size|one[- ]size", "프리"));
    /** 분류 경로의 마지막 칸 → 고객이 쓰는 말. 분류의 영문·한글 이름은 따로 본다 */
    private static final Map<String, Pattern> CATEGORIES = Map.ofEntries(
            word("OUTER", "outerwear", "겉옷"), word("COAT", "trench", "트렌치"), word("JACKET", "blazers?", "자켓|블레이저"), word("JUMPER", "puffers?|padded|parkas?|bombers?", "점퍼|패딩|파카"), word("VEST", "gilets?", "조끼"),
            word("TSHIRT", "tees?|t shirts?|tshirts?", "티셔츠|반팔"), word("SHIRT", "blouses?", "셔츠|블라우스"), word("KNIT", "knits?|sweaters?|cardigans?|pullovers?|jumpers?", "스웨터|카디건|가디건"), word("SWEAT", "sweatshirts?|hoodies?", "후드|맨투맨"),
            word("PANTS", "trousers|slacks|shorts", "바지|슬랙스"), word("DENIM", "jeans|denim", "청바지"), word("SHOES", "footwear", "신발"), word("SNEAKERS", "trainers", "운동화"), word("FORMAL", "oxfords?|heels|pumps", "구두|로퍼"), word("SANDALS", "mules?", "샌들|슬리퍼"),
            word("TOTE", "totes?", "토트"), word("SHOULDER", "shoulder|cross[- ]?body", "숄더|크로스"), word("BACKPACK", "rucksacks?", "배낭"), word("SCARF", "scarf|scarves|mufflers?", "목도리|스카프|머플러"), word("HAT", "caps?|beanies?", "캡|비니"), word("ACC", "accessor(?:y|ies)", "잡화|액세서리|악세사리"));

    private static Map.Entry<String, Pattern> word(String key, String english, String korean) { return Map.entry(key, Pattern.compile("(?<![a-z0-9'])(?:" + english + ")(?![a-z0-9])|" + korean)); }

    private final String text;
    private final java.util.Set<Long> amounts;

    public Said(String said) {
        text = NOT.matcher((said == null ? "" : said).toLowerCase(Locale.ROOT).replace('’', '\'')).replaceAll(" ");
        amounts = Amounts.in(text.replaceAll("[0-9][0-9.,]*\\s*(?:%|퍼센트|percent)", " "));
    }

    /** 1,000원보다 작은 수는 금액이 아니라 사이즈나 개수다 */
    private boolean amount(String won) { return Long.parseLong(won) >= 1_000 && amounts.contains(Long.parseLong(won)); }

    public boolean prefers() { return PREFERS.matcher(text).find(); }

    public boolean soldOut() { return SOLD_OUT.matcher(text).find(); }

    public boolean styleNo(String no) { return Pattern.compile("(?<![a-z0-9])" + no.toLowerCase(Locale.ROOT) + "(?![a-z0-9])").matcher(text).find(); }

    /** @param categories 분류 트리. 분류를 볼 때만 쓴다 */
    public boolean value(Kind kind, String value, List<CategoryNode> categories) {
        return switch (kind) {
            case MIN_PRICE, MAX_PRICE, PRICE_BELOW -> amount(value);
            case COLOR -> COLORS.get(value).matcher(text).find();
            case GENDER -> GENDERS.get(value).matcher(text).find();
            case MATERIAL -> value.equals("DOWN") ? Pattern.compile("\\bdown\\b|다운|구스").matcher(text).find() : Materials.claims(text).contains(value);
            case SIZE -> size(value);
            case CATEGORY -> category(value, categories);
            case ON_SALE -> true;
        };
    }

    private boolean size(String v) {
        if (SIZES.containsKey(v)) return SIZES.get(v).matcher(text).find();
        String n = v.replaceAll("^[A-Z]+", "");
        return !n.isEmpty() && Pattern.compile("(?<![0-9,.])" + n + "(?![0-9,.]*[0-9%])").matcher(text).find();
    }

    /** 그 분류나 그 위의 분류를 말했으면 된다: "코트"라고 했으면 코트의 하위 분류도 말한 것 안에 든다 */
    private boolean category(String path, List<CategoryNode> tree) {
        for (CategoryNode n : flat(tree)) if (path.equals(n.pathKey) || path.startsWith(n.pathKey + "/")) {
            for (String part : ((n.name == null ? "" : n.name) + "&" + (n.nameKo == null ? "" : n.nameKo)).toLowerCase(Locale.ROOT).split("\\s*[&·,/]\\s*")) if (!part.isBlank() && Pattern.compile("(?<![a-z0-9])" + Pattern.quote(part.strip()) + "(?:s|es)?(?![a-z0-9])").matcher(text).find()) return true;
            Pattern more = CATEGORIES.get(n.pathKey.substring(n.pathKey.lastIndexOf('/') + 1));
            if (more != null && more.matcher(text).find()) return true;
        }
        return false;
    }

    private static List<CategoryNode> flat(List<CategoryNode> tree) {
        List<CategoryNode> out = new ArrayList<>();
        for (CategoryNode n : tree) {
            out.add(n);
            out.addAll(flat(n.children));
        }
        return out;
    }
}
