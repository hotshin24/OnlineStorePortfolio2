package com.shop.ai.search;

import com.shop.ai.search.SearchState.Kind;
import com.shop.product.domain.CategoryNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 고객이 이번 글에서 그 값을 말했는가 (AI-104 B, 검토서 01의 5-7).
 * mentions: 낱말이 있다. 새로 더하는 조건을 필수로 볼지 정할 때 쓴다.
 * wants: 이미 정한 필수 조건을 그 값으로 바꿔 달라고 했다. 그 마디가 우리가 아는 부탁의 말로만 되어 있을 때만 참이다.
 * 부정을 하나씩 막으면 새므로("black doesn't suit me") 모르는 말이 하나라도 있으면 거짓이다. 그때는 바꾸지 않고 단추로 묻는다.
 */
public final class Said {

    /** 부정이 하나라도 있으면 바꿔 달라는 말로 보지 않는다 */
    static final Pattern DOUBT = Pattern.compile("\\b(?:no|nope|not|never|without|except|stop|hate|avoid|\\w+n'?t)\\b|\\btoo (?!please|thanks)[a-z]+|\\b(?:is|are|was|were|did|does) (?:it|this|that|these|those|they)\\b|싫|별로|않|아니|말아|말고|마세요|(?:^|\\s)안 |빼|제외|없");
    /** "black instead of navy", "네이비 말고 검정": 바꾸기 전의 값을 지운다. 한국어는 뒤에 오는 말만 본다 */
    private static final Pattern INSTEAD = Pattern.compile("\\b(?:instead of|rather than)\\s+(?:the\\s+)?[a-z'-]+"), LAST_NOT = Pattern.compile("^.*(?:말고는?|대신에?)(?=\\s)", Pattern.DOTALL);
    /** "for a wine party", "for work": 쓰임새. 사람("for my dad", "for men")은 남긴다 */
    private static final Pattern OCCASION = Pattern.compile("\\bfor (?!men\\b|women\\b|him\\b|her\\b|my (?:husband|boyfriend|dad|father|brother|son|grandpa|grandfather|uncle|wife|girlfriend|mom|mum|mother|sister|daughter|grandma|grandmother|aunt)\\b)(?:[a-z'-]+ ?){1,4}$");
    static final Pattern ASKING = Pattern.compile("a|an|the|some|any|i|i'm|i'd|i'll|me|my|you|it|it's|is|are|be|can|could|would|will|want|need|like|love|show|find|see|get|give|in|of|on|to|go|up|down|make|change|switch|raise|increase|lower|try|let's|please|pls|thanks|then|now|instead|only|just|also|too|and|or|ok|okay|fine|yes|hi|hello|budget|price|won|krw|from|at|least|most|under|below|over|above|between|within|less|more|than|around|about|max|maximum|min|minimum|colou?rs?|sizes?|waist|material|ones?|something|items?|products?|for|do|made|100|starting|'s");
    static final String KOREAN_ASKING = "(?:으로|로|은|는|이|가|을|를|도|의|과|와|나|이나|에서|부터|까지|까지는|이하|이상|미만|초과|이요|요|만|원|대|색|색상|컬러|용|거|걸|것|건|된|게|좀|더|제발|사이즈|허리|인치|호|예산|가격|소재|상품|제품|옷|바꿔|바꿀게|올려|올릴게|올리|낮춰|낮출게|주세요|줘|줘요|주실래요|보여|보여주세요|찾아|찾아줘|골라|골라줘|추천|해|해줘|해주세요|할게|할게요|부탁|부탁해요|부탁드려요|좋아|좋아요|좋습니다|괜찮아|괜찮아요|괜찮습니다|돼요|됩니다|그럼|이제|그냥|또는|혹은|그리고|네|한|정도|선물|드릴|입을|볼게요|볼래요|보고|싶어|싶어요|면|이면)+";
    private static final Pattern LOW = Pattern.compile("\\b(?:at least|from|over|more than|above|min(?:imum)?|starting)\\b|이상|부터|초과|넘는"), HIGH = Pattern.compile("\\b(?:up to|under|below|less than|at most|within|max(?:imum)?|budget)\\b|이하|까지|미만|이내|예산");
    private static final Pattern PREFERS = Pattern.compile("\\b(?:ideally|if possible|prefer\\w*|would be nice|nice to have|maybe|perhaps|if you (?:can|have))\\b|되도록|가능하면|가능하다면|가급적|이왕이면|있으면|좋겠|선호");
    static final Pattern ON_SALE = Pattern.compile("\\bsales?\\b|\\bdiscount(?:s|ed)?\\b|\\bmarked down\\b|할인|세일");
    private static final Pattern MONEY = Pattern.compile("₩|\\b(?:won|krw|budget|price|spend|under|below|up to|less than|within|max(?:imum)?|k|million|thousand)\\b|[0-9]k\\b|[0-9일이삼사오육칠팔구십백천만] ?(?:만|천|원)(?!피스)|예산|가격|이하|미만|까지");
    private static final Pattern SOLD_OUT = Pattern.compile("\\bsold[- ]?out\\b|\\bout of stock\\b|\\bunavailable\\b|품절|매진");

    static final Map<String, Pattern> COLORS = Map.ofEntries(
            word("BLACK", "black", "블랙|검정|검은|까만"), word("WHITE", "white|ivory", "화이트|흰|하얀|아이보리"), word("GRAY", "gr[ae]y|charcoal", "그레이|회색|차콜"),
            word("BEIGE", "beige|cream|ecru|oatmeal|camel|sand", "베이지|크림|오트밀|카멜"), word("BROWN", "brown|chocolate|tan|taupe|camel", "브라운|갈색|밤색|카멜"), word("NAVY", "navy", "네이비|남색|곤색"),
            word("BLUE", "blue|cobalt|indigo", "블루|파란|파랑|하늘색"), word("GREEN", "green|emerald|mint|sage|teal", "그린|초록|녹색|민트"), word("KHAKI", "khaki|olive|moss", "카키|올리브"), word("RED", "red|burgundy|wine", "레드|빨간|빨강|버건디|와인"),
            word("PINK", "pink", "핑크|분홍"), word("PURPLE", "purple|violet|lavender", "퍼플|보라"), word("YELLOW", "yellow|mustard|gold", "옐로|노란|노랑|머스터드|골드"), word("ORANGE", "orange", "오렌지|주황"),
            word("MULTI", "multi(?:colou?r(?:ed)?)?|colou?rful|patterned|plaid|striped", "멀티|여러 색|무늬"));
    static final Map<String, Pattern> GENDERS = Map.ofEntries(
            word("MALE", "men|man|mens|menswear|gentlem[ae]n|male|guys?|boys?|him|his|husband|boyfriend|dad|father|brother|son|grandpa|grandfather|uncle", "남자|남성|신사(?!동|역|적|도)|맨즈|남편|남친|아빠|아버지|오빠|아들|할아버지"),
            word("FEMALE", "women|woman|womens|womenswear|female|lady|ladies|girls?|her|hers|wife|girlfriend|mom|mum|mother|sister|daughter|grandma|grandmother|aunt", "여자|여성|숙녀|우먼즈|아내|여친|엄마|어머니|언니|누나|딸|할머니"));
    static final Map<String, Pattern> SIZES = Map.ofEntries(
            word("XS", "xs|extra[- ]small|x-small", "엑스스몰"), word("S", "s|(?<!extra[- ])(?<!x-)small", "(?<!엑스)스몰"), word("M", "m|medium", "미디엄|미듐"), word("L", "l|(?<!extra[- ])(?<!x-)large", "(?<!엑스)라지"),
            word("XL", "xl|(?<!extra[- ])extra[- ]large|(?<!x)x-large", "(?<!엑스)엑스라지"), word("XXL", "xxl|2xl|extra[- ]extra[- ]large|xx-large", "투엑스라지"), word("FREE", "free size|one[- ]size", "프리"));
    /** 분류 경로의 마지막 칸 → 고객이 쓰는 말. 분류의 영문·한글 이름은 따로 본다 */
    private static final Map<String, Pattern> CATEGORIES = Map.ofEntries(
            word("OUTER", "outerwear", "겉옷"), word("COAT", "trench", "트렌치"), word("JACKET", "blazers?", "자켓|블레이저"), word("JUMPER", "puffers?|padded|parkas?|bombers?", "점퍼|패딩|파카"), word("VEST", "gilets?", "조끼"),
            word("TSHIRT", "tees?|t shirts?|tshirts?", "티셔츠|반팔"), word("SHIRT", "blouses?", "셔츠|블라우스"), word("KNIT", "knits?|sweaters?|cardigans?|pullovers?|jumpers?", "스웨터|카디건|가디건"), word("SWEAT", "sweatshirts?|hoodies?", "후드|맨투맨"),
            word("PANTS", "trousers|slacks|shorts", "바지|슬랙스"), word("DENIM", "jeans|denim", "청바지"), word("SHOES", "footwear", "신발"), word("SNEAKERS", "trainers", "운동화"), word("FORMAL", "oxfords?|heels|pumps", "구두|로퍼"), word("SANDALS", "mules?", "샌들|슬리퍼"),
            word("TOTE", "totes?", "토트"), word("SHOULDER", "shoulder|cross[- ]?body", "숄더|크로스"), word("BACKPACK", "rucksacks?", "배낭"), word("SCARF", "scarf|scarves|mufflers?", "목도리|스카프|머플러"), word("HAT", "caps?|beanies?", "캡|비니"), word("ACC", "accessor(?:y|ies)", "잡화|액세서리|악세사리"));

    private static Map.Entry<String, Pattern> word(String key, String english, String korean) { return Map.entry(key, Pattern.compile("(?<![a-z0-9'.])(?:" + english + ")(?![a-z0-9]|\\.[a-z])|" + korean)); }

    private final String text, original;
    private final java.util.function.Supplier<List<CategoryNode>> tree;
    private List<CategoryNode> categories;

    /** @param tree 분류 트리. 분류를 봐야 할 때만 읽는다 */
    public Said(String said, java.util.function.Supplier<List<CategoryNode>> tree) {
        said = said == null ? "" : java.text.Normalizer.normalize(said, java.text.Normalizer.Form.NFKC).replaceAll("↓|⬇", " 이하 ").replaceAll("[\\p{So}\\p{Cs}\\p{Cn}\\x{1F3FB}-\\x{1F3FF}\\uFE0F\\u200D]", " ");   // 전각 숫자, 나뉜 한글
        this.original = said.replace('’', '\'').strip();
        this.text = JOINED.matcher(figures(said.toLowerCase(Locale.ROOT).replace('’', '\'').strip())).replaceAll(m -> (m.start() > 0 ? " " : "") + (m.group(1) == null ? "" : m.group(1) + " ") + m.group(2) + " ").replaceAll("(?<=\\s) +", "");
        this.tree = tree;
    }

    /** 붙여 쓴 소재: "울코트", "검은색울니트". 소재와 옷의 이름이 바로 이어지고 앞에 다른 글자가 없거나 색일 때만 뗀다("서울코트", "겨울코트"는 아니다) */
    private static final Pattern JOINED = Pattern.compile("(?:(?<![가-힣])|(?<=이하|미만|까지|이내|여성|남성|여자|남자))((?:검정|검은|까만|블랙|흰|하얀|화이트|아이보리|회색|그레이|차콜|베이지|크림|카멜|갈색|브라운|네이비|남색|파란|블루|초록|그린|카키|빨간|레드|버건디|분홍|핑크|보라|노란|주황)(?:색)?)?(울|양모|면|코튼|실크|캐시미어|린넨|리넨|모헤어|알파카|가죽|스웨이드|나일론|폴리에스터)(?=(?:롱|숏|하프|오버|브이넥|라운드|반팔|긴팔)?(?:코트|니트|재킷|자켓|점퍼|패딩|셔츠|티셔츠|바지|팬츠|슬랙스|스커트|치마|원피스|스웨터|카디건|가디건|조끼|베스트|머플러|목도리|스카프|모자|비니|장갑|가방|블라우스|후드|양말|블레이저|트렌치|블루종))");

    /** "삼십만 원", "오십만 이하": 금액을 우리말로 쓴 것(음성)을 숫자로. "이만하면"은 두지 않는다 */
    private static final Pattern KOREAN_MAN = Pattern.compile("(?<![가-힣0-9])([일이삼사오육칠팔구]?천)?\\s*([일이삼사오육칠팔구]?백)?\\s*([일이삼사오육칠팔구]?십)?\\s*([일이삼사오육칠팔구])?\\s*만(?=\\s*(?:원|이하|미만|이내|이상|까지|대(?![가-힣])|아래|안쪽|안으로|정도|짜리|넘|[일이삼사오육칠팔구]?천\\s*(?:원|이하|미만|이내)))");

    /** "오천 원", "삼만 오천 원"의 만 아래 자리 */
    private static final String AFTER = "(?=\\s*(?:원(?!피스)|이하|미만|이내|이상|까지|대(?![가-힣])|아래|안쪽|안으로|정도|짜리|넘))";
    private static final Pattern KOREAN_REST = Pattern.compile("(?:(?<=만)|(?<=만\\s)|(?<![가-힣0-9]))(?=[일이삼사오육칠팔구천백십])([일이삼사오육칠팔구]?천)?\\s*([일이삼사오육칠팔구]?백)?\\s*([일이삼사오육칠팔구]?십)?" + AFTER);
    private static final Pattern EOK = Pattern.compile("([0-9]+(?:\\.[0-9]+)?|(?<![가-힣])[일이삼사오육칠팔구]?십?[일이삼사오육칠팔구]?)억(?:\\s*([0-9]+)\\s*만)?(?=\\s*(?:원|이하|미만|이내|이상|까지|대(?![가-힣])|아래|안쪽|정도|짜리|넘|에서|부터|~|-))");

    private static String figures(String t) {
        t = t.replaceAll("\\b(?:a |one )?half (?:a )?million\\b", "500,000").replaceAll("\\b(?:a |one )?quarter (?:of )?(?:a )?million\\b", "250,000").replaceAll("\\b(?:a|one) million\\b(?! and\\b)", "1,000,000").replaceAll("\\b(?:a|one) million and a half\\b", "1,500,000");
        t = Pattern.compile("([0-9]+)\\s*(천|백|십)\\s*만").matcher(t).replaceAll(m -> Long.parseLong(m.group(1).length() > 6 ? "0" : m.group(1)) * (m.group(2).equals("천") ? 1000 : m.group(2).equals("백") ? 100 : 10) + "만");
        t = man(t);
        t = KOREAN_REST.matcher(t).replaceAll(m -> {
            int n = digit(m.group(1), 1000) + digit(m.group(2), 100) + digit(m.group(3), 10);
            return n == 0 ? java.util.regex.Matcher.quoteReplacement(m.group()) : String.valueOf(n);
        });
        t = t.replaceAll("(?<![0-9])([1-9])\\s*천" + AFTER, "$1000");
        return EOK.matcher(t).replaceAll(m -> {
            String g = m.group(1);
            int ten = g.indexOf('십');
            double n = g.matches("[0-9.]+") ? Double.parseDouble(g) : g.isEmpty() ? 1 : ten < 0 ? digit(g, 1) : digit(g.substring(0, ten + 1), 10) + digit(g.substring(ten + 1), 1);
            return Math.round(Math.min(n, 1_000_000) * 10_000) + (m.group(2) == null ? 0 : Long.parseLong(m.group(2).length() > 6 ? "0" : m.group(2))) + "만";
        });
    }

    private static String man(String t) {
        return KOREAN_MAN.matcher(t).replaceAll(m -> {
            int n = digit(m.group(1), 1000) + digit(m.group(2), 100) + digit(m.group(3), 10) + digit(m.group(4), 1);
            return n == 0 ? java.util.regex.Matcher.quoteReplacement(m.group().strip().startsWith("만") ? "1만" : m.group()) : n + "만";
        });
    }

    private static int digit(String s, int unit) {
        if (s == null || s.isEmpty()) return 0;
        int i = "일이삼사오육칠팔구".indexOf(s.charAt(0));
        return (i < 0 ? 1 : i + 1) * unit;
    }

    /** 같은 분류로 다른 글을 본다 */
    Said about(String text) { return new Said(text, this::tree); }

    private Stated stated;

    /** 고객의 글에서 서버가 직접 읽은 조건 (STB-159) */
    /** 읽기 좋게 고친 고객의 글: 소문자, 우리말 금액은 숫자로, 붙여 쓴 소재는 떼어서 */
    public String text() { return text; }

    public Stated stated() { return stated == null ? stated = new Stated(this, text, original) : stated; }

    public boolean prefers() { return PREFERS.matcher(text).find(); }

    /** "a cotton hat, preferably cheap"의 모자와 면: 되도록이라는 말보다 먼저 말한 것은 선호가 아니다 */
    public boolean firm(Kind k, String v) {
        java.util.regex.Matcher m = Pattern.compile("\\b(?:preferably|ideally)\\b").matcher(text);
        if (!m.find()) return false;
        String before = text.substring(0, m.start());
        return !PREFERS.matcher(m.replaceAll(" ")).find() && has(before, k, v);
    }

    /** 읽지 못한 금액 이야기가 있는가. "오십만 원"이면 모델이 읽은 값을 믿는다. 읽은 금액이 있으면 그것과 견주면 되므로 거짓이다 */
    public boolean money() { return MONEY.matcher(text).find() && Amounts.in(text).stream().noneMatch(a -> a >= 1_000); }

    /** 품절도 보여 달라고 했는가 (AI-105 B) */
    public boolean soldOut() { return clauses().stream().anyMatch(c -> SOLD_OUT.matcher(c).find() && plain(SOLD_OUT.matcher(c).replaceAll(" "))); }

    /** 상품을 빼 달라는 말이 있는가. 어느 상품인지는 모델이 고른다 */
    public boolean rejects() { return DOUBT.matcher(text).find() || text.matches(".*\\b(?:remove|skip|hide|other than|instead of)\\b.*"); }

    public boolean styleNo(String no) { return Pattern.compile("(?<![a-z0-9])" + no.toLowerCase(Locale.ROOT) + "(?![a-z0-9])").matcher(text).find(); }

    /** 낱말이 있다 */
    public boolean mentions(Kind kind, String value) { return has(text, kind, value); }

    /** 필수 조건을 이 값으로 바꿔 달라고 했다 */
    public boolean wants(Kind kind, String value) { return clauses().stream().anyMatch(c -> has(c, kind, value) && way(c, kind) && plain(c)); }

    /** 부정이 있으면 비어 있다. 마침표는 뒤가 비어야 마디가 끝난 것이다("U.S.", "1.5") */
    private List<String> clauses() {
        String t = LAST_NOT.matcher(INSTEAD.matcher(text.replace("no more than", "under").replaceAll("\\b(?:what|how) about\\b", " ")).replaceAll(" ")).replaceFirst(" ");
        if (DOUBT.matcher(t).find()) return List.of();
        return java.util.Arrays.stream(t.split("[!?;\\n]+|[.,](?=\\s|$)|\\bbut\\b")).map(c -> OCCASION.matcher(c.strip()).replaceAll("").strip()).filter(c -> !c.isEmpty()).toList();
    }

    /** 값의 낱말을 지우고 남는 것이 모두 부탁의 말인가 */
    private boolean plain(String clause) {
        String c = clause;
        for (Map<String, Pattern> m : List.of(COLORS, GENDERS, SIZES, CATEGORIES)) for (Pattern p : m.values()) c = p.matcher(c).replaceAll(" ");
        for (CategoryNode n : flat(tree())) for (Pattern p : names(n)) c = p.matcher(c).replaceAll(" ");
        c = Materials.strip(ON_SALE.matcher(c).replaceAll(" "));
        c = Amounts.spelledOut(c).replaceAll("₩|[0-9][0-9.,]*(?:k|m)?(?![a-z0-9%])", " ").replace("do you have", " ");
        for (String w : c.split("[^a-z0-9'가-힣]+")) if (!w.isEmpty() && !ASKING.matcher(w).matches() && !w.matches(KOREAN_ASKING)) return false;
        return true;
    }

    /** "at least 500,000"은 상한을 올리라는 말이 아니고 "up to"는 하한을 낮추라는 말이 아니다 */
    private static boolean way(String c, Kind kind) {
        return switch (kind) {
            case MIN_PRICE -> !HIGH.matcher(c).find();
            case MAX_PRICE, PRICE_BELOW -> !LOW.matcher(c).find();
            default -> true;
        };
    }

    public boolean has(String t, Kind kind, String value) {
        return switch (kind) {
            case MIN_PRICE, MAX_PRICE, PRICE_BELOW -> Long.parseLong(value) >= 1_000 && Amounts.in(t.replaceAll("[0-9][0-9.,]*\\s*(?:%|퍼센트|percent)", " ")).contains(Long.parseLong(value));   // 작은 수는 사이즈나 개수다
            case COLOR -> COLORS.get(value).matcher(t).find();
            case GENDER -> GENDERS.get(value).matcher(t).find();
            case MATERIAL -> value.equals("DOWN") ? Pattern.compile("\\bdown\\b|다운|구스").matcher(t).find() : Materials.claims(t).contains(value);
            case SIZE -> size(t, value);
            case CATEGORY -> category(t, value);
            case ON_SALE -> ON_SALE.matcher(t).find();
        };
    }

    private static boolean size(String t, String v) {
        if (SIZES.containsKey(v)) return SIZES.get(v).matcher(t).find();
        String n = v.replaceAll("^[A-Z]+", "");
        return !n.isEmpty() && Pattern.compile("(?<![0-9,.])" + n + "(?![0-9,.]*[0-9%])(?!\\s*(?:만|천|원|won|krw|k\\b|days?|weeks?|years?|%|개|일|명|년|살|벌))").matcher(t).find();
    }

    /** 그 분류나 그 위의 분류를 말했으면 된다: "코트"라고 했으면 코트의 하위 분류도 말한 것 안에 든다 */
    private boolean category(String t, String path) {
        for (CategoryNode n : flat(tree())) if (path.equals(n.pathKey) || path.startsWith(n.pathKey + "/")) for (Pattern p : names(n)) if (p.matcher(t).find()) return true;
        return false;
    }

    List<CategoryNode> tree() { return categories == null ? categories = tree.get() : categories; }

    static List<Pattern> names(CategoryNode n) {
        List<Pattern> out = new ArrayList<>();
        for (String part : ((n.name == null ? "" : n.name) + "&" + (n.nameKo == null ? "" : n.nameKo)).toLowerCase(Locale.ROOT).split("\\s*[&·,/]\\s*")) if (!part.isBlank()) {
            String one = part.strip().replaceFirst("(?<=[a-z]{2}[a-rt-z])s$", "");
            out.add(Pattern.compile("(?<![a-z0-9])" + Pattern.quote(one) + (one.matches(".*(?:s|x|z|ch|sh|e)") ? "(?:s|es)?" : "s?") + "(?![a-z0-9])"));   // "hates"는 모자가 아니다
        }
        Pattern more = CATEGORIES.get(n.pathKey.substring(n.pathKey.lastIndexOf('/') + 1));
        if (more != null) out.add(more);
        return out;
    }

    static List<CategoryNode> flat(List<CategoryNode> tree) {
        List<CategoryNode> out = new ArrayList<>();
        for (CategoryNode n : tree) {
            out.add(n);
            out.addAll(flat(n.children));
        }
        return out;
    }
}
