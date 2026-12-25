package com.shop.ai.search;

import com.shop.ai.search.SearchState.Kind;
import com.shop.product.domain.CategoryNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 고객의 글에서 서버가 직접 읽은 조건 (STB-159, 사진조건-1 A). 모델이 빠뜨리거나 바꿔도 이것으로 찾는다.
 * 또렷한 것(values), 뜻이 갈려 물어야 하는 것(unclear), 우리가 거르지 못하는 것(notes)을 나눈다.
 * 조건이 아닌 말("M 입는 친구 선물", "흰 셔츠랑 입을", "30만 원짜리 말고")은 먼저 지우고 읽는다. 읽을 수 없으면 읽지 않는다.
 */
public final class Stated {

    private static final String NUM = "₩?\\s*[0-9][0-9,]*(?:\\.[0-9]+)?(?:\\s*(?:k|m|million|thousand)\\b)?(?:\\s*(?:원|won\\b|krw\\b))?";
    private static final String PEOPLE = "친구|남편|아내|와이프|남친|여친|남자|여자|엄마|아빠|어머니|아버지|부모님|언니|누나|오빠|형|동생|딸|아들|조카|동료|상사|사람|분";
    private static final String PERSON = "friend|husband|wife|boyfriend|girlfriend|partner|mom|mum|mother|dad|father|sister|brother|son|daughter|cousin|colleague|boss|roommate|he|she|who|that";

    /** 색이나 소재의 낱말이 들었지만 다른 뜻인 말 */
    private static final Pattern IDIOM = Pattern.compile("\\bblack friday\\b|\\bblack[- ]tie\\b|\\bred carpet\\b|\\bwhite collar\\b|\\bgreen (?:tea|light)\\b|\\bpink slip\\b|블랙 ?프라이데이|블랙 ?타이|레드 ?카펫|블루투스|와인 ?(?:파티|모임|바|잔)|보라(?=고|는|면|니)|화이트 ?크리스마스"
            + "|\\b(?:faux|fake|vegan|artificial)[- ](?:leather|fur|suede|down)\\b|(?:인조|페이크|비건|에코) ?(?:가죽|퍼|레더|스웨이드)");
    /** 상품이 아니라 부분의 색 */
    private static final Pattern DETAIL = Pattern.compile("\\S+ (?:buttons?|logos?|lining|zips?|zippers?|trims?|stitching|embroidery|laces?)\\b|\\S+ ?(?:단추|버튼|로고|안감|지퍼|자수|배색)(?:이|가|는|은|의)?(?=\\s|$)");
    private static final List<Pattern> CONTEXT = List.of(
            Pattern.compile("\\b(?:go|goes|going|pairs?|paired|match|matches|matching|wear|wearing|worn|layer|style)\\b(?: \\w+){0,2}? (?:with|under|over|to)\\b(?!\\s*₩?\\s*[0-9]).*$"),
            Pattern.compile("\\b(?:with|matching) (?:my|the|his|her|a pair of)\\b.*$"),
            Pattern.compile("^(?!.*\\bbudget\\b)(?:.*?)\\b(?:i|we|he|she|they)(?:'ve)? (?:already |just |also |recently |usually )?(?:have|has|had|own|owns|bought|got|ordered|returned|paid|spent|wore|tried|saw)\\b(?!\\s*₩?\\s*[0-9]).*$"),
            Pattern.compile("\\bi (?:already |just |recently )?(?:paid|spent)\\b.*$"),
            Pattern.compile("\\b(?:" + PERSON + ") (?:usually |always |normally )?(?:wears?|is|likes?|loves?|has)\\b.*$"),
            Pattern.compile("(?<!'d )(?<!would )(?<!\\bi )(?<!\\bwe )(?<!n't )\\b(?:than|like|unlike|similar to)\\s+(?:the|my|this|that|those|these)\\b(?!\\s*₩?\\s*[0-9]).*$"),
            Pattern.compile("(?<!look )(?<!looking )(?<!search )(?<!searching )(?<!shopping )(?<!asking )(?<!ask )\\bfor (?:a |an |the |my |his |her )?(?:[a-z'-]+ ){0,3}?(?:part(?:y|ies)|weddings?|dinner|event|gala|work|office|interview|dates?|trip|travel|ceremony|funeral|concert|birthday|christmas|graduation)\\b"),
            Pattern.compile("\\S+(?:\\s*사이즈)?(?:를|을|인|이신)?\\s*(?:입는|입으시는|신는|신으시는|쓰는)\\s+(?:" + PEOPLE + ")\\S*"),
            Pattern.compile("\\bfor (?:a |an |my |his |her )?(?:size )?[a-z0-9]+[- ](?:sized? )?(?:" + PERSON + ")\\b"),
            Pattern.compile("(?:" + PEOPLE + ")(?:이|가|은|는|께서)\\s+\\S+(?:\\s*사이즈)?(?:를|을)?\\s*(?:입|신)(?:는데|어요|거든|습니다|으세요|으시)\\S*"),
            Pattern.compile("\\S+(?:\\s*사이즈)?(?:인|이신)\\s+(?:" + PEOPLE + ")\\S*"));
    /** 앞의 말까지 함께 지울 자리: "흰 셔츠랑 입을", "검정 코트보다", "캐시미어 같은" */
    private static final Pattern BEFORE = Pattern.compile("\\S*(?:이랑|랑|와|과|하고|에|위에|안에|밑에|아래)\\s*(?:잘 |같이 |함께 )*(?:어울|매치|코디|받쳐|입을|입기|입고|입는|신을|맞는|맞춰|걸칠)[가-힣]*|\\S+보다(?=\\s|$)|\\S*(?:처럼|(?<=\\S)같은|\\s같은)(?=\\s|$)");
    private static final Pattern OWNED = Pattern.compile("(?:있는데|있고|있어서|샀는데|샀고|샀어요|샀습니다|산 적|입어 ?봤\\S*|주문했\\S*)\\s*$");

    private static final Pattern NOT = Pattern.compile("\\b(?:not|no|nor|without|except(?: for)?|avoid|hate|dislike|exclude|skip|hide|remove|other than|anything but|instead of|rather than|allergic to|\\w+n'?t (?:want|like|need|wear|do|show(?: me)?)|(?:is|are|was|were)n'?t)(?=\\s|$)");
    private static final Pattern NOT_KO = Pattern.compile("((?:(?:첫|두|세|네)\\s+(?=번째))?\\S+(?:\\s+(?:건|거|것|색|계열|종류|거는|건은|사이즈)(?:은|는)?)?)\\s*(?:말고\\S*|빼고\\S*|빼\\S*|제외\\S*|싫\\S*|별로\\S*|아닌|아니고|됐고|됐어\\S*|안 ?좋아\\S*|피하\\S*|(?<!상관)없는|(?<!상관)없이|알레르기\\S*|알러지\\S*|(?:너무 )?(?:작아|작은데|작았|커서|컸)\\S*)(?=\\s|$)");
    /** 꼭 그것이 아니어도 된다는 말: 조건도 거절도 아니다 */
    private static final Pattern EITHER = Pattern.compile("\\b(?:doesn't|does not|don't|do not|needn't|need not|not) (?:necessarily|(?:(?:have|need) to )?(?:necessarily )?be)(?=\\s)"), EITHER_KO = Pattern.compile("(\\S+(?:\\s+(?:상품|제품|색|사이즈|거|것|건))?)\\s*(?:아니어도|아니여도|아니라도|안 ?(?:해도|이어도|여도))\\S*(?: ?(?:돼|되|괜찮|좋|상관)\\S*)?");
    private static final Pattern MEN = Pattern.compile("(?<![a-z'-])(?:men(?:'?s)?|man's|male)(?![a-z'])|(?:남성|남자)(?!친구|답|스러|분|사람)"), WOMEN = Pattern.compile("(?<![a-z'-])(?:women(?:'?s)?|woman's|female|ladies'?)(?![a-z'])|(?:여성|여자)(?!친구|답|스러|분|사람)");
    /** 받을 사람: "for my dad", "아빠 선물", "여자친구가 입을" */
    private static final Pattern FOR = Pattern.compile("\\bfor (?:(him|her)|my ([a-z]+))(?![a-z'])|(남편|남친|남자 ?친구|아빠|아버지|오빠|아들|할아버지|아내|와이프|여친|여자 ?친구|엄마|어머니|언니|누나|딸|할머니)(?:께|한테|에게)?\\s*(?:생일 ?)?(?:선물|드릴|줄(?=\\s)|(?:이|가|께서)\\s*(?:입을|신을))");
    private static final Pattern MINE = Pattern.compile("\\bfor (?:me|myself)\\b|\\bmy own\\b|(?:제|내) ?(?:옷|꺼|것|거)(?![가-힣]{2})|(?:제가|내가|저도|나도) ?(?:입|신|쓸)"), UNISEX = Pattern.compile("\\bunisex\\b|유니섹스|남녀 ?공용");
    private static final Pattern SALE = Pattern.compile("\\bon sale\\b|\\b(?:sale|discounted|marked[- ]down) (?:items?|products?|ones|only|pieces?)\\b|\\bdiscounted\\b|\\bmarked[- ]down\\b|(?:세일|할인) ?(?:상품|제품|품목|하는|된|되는|중인(?=\\s)|만(?=\\s|$)|인 것만)"), SALE_ASKED = Pattern.compile("\\b(?:is|are) (?:it|this|that|they|these|those)\\b|\\b(?:when|will|goes?|going)\\b.*\\bon sale\\b|언제");
    private static final Set<String> LINK = Set.of("a", "an", "the", "in", "any", "really", "or", "and", "of", "for", "me", "anything", "something", "ones", "one", "this", "that", "made", "with", "colour", "color", "size");

    private static final Pattern AMOUNT = Pattern.compile("(?<![a-z0-9.,])" + NUM);
    private static final Pattern MONEY = Pattern.compile("₩|원|won|krw|[0-9]\\s*(?:k|m|million|thousand)$");
    private static final Pattern NOT_PRICE = Pattern.compile("shipping|delivery|coupon|voucher|points?\\b|refund|deposit|\\boff\\b|배송|쿠폰|적립|포인트|환불|할인 ?(?:받|권)");
    private static final Pattern ANY_PRICE = Pattern.compile("상관 ?없|무관|상관 ?안|(?:doesn't|does not|don't|do not) (?:matter|care|mind)|no (?:limit|budget)|any price|whatever|money is no object");
    private static final Pattern RANGE = Pattern.compile("(?:between |from )?(" + NUM + ")\\s*(?:to|and|-|–|~|부터|에서)\\s*(" + NUM + ")");
    private static final Pattern BELOW_BEFORE = Pattern.compile("\\b(?:under|below|less than|cheaper than|lower than)\\s*(?:about |around )?$"), CAP_BEFORE = Pattern.compile("(?:\\b(?:up to|within|at most|max(?:imum)?(?: of)?|limit(?: of| is)?|budget(?: is| of|:|'s)?(?: about| around)?)|예산(?:은|이|을)?(?: 약| 한| 최대| 총)?|최대)\\s*$");
    private static final Pattern CAP_AFTER = Pattern.compile("^\\s*(?:으로|로|정도)?\\s*(?:이하|까지|이내|안쪽|안으로|안에서|내에서|한도)|^\\s*(?:or (?:less|under|below)|max\\b|maximum|at most|tops\\b)"), BELOW_AFTER = Pattern.compile("^\\s*(?:미만|아래|밑|언더)");
    private static final Pattern FLOOR_BEFORE = Pattern.compile("(?:\\b(?:over|above|more than|at least|from|starting(?: at| from)?|min(?:imum)?(?: of)?)|최소)\\s*$"), FLOOR_AFTER = Pattern.compile("^\\s*(?:이상|부터|초과|넘는|or (?:more|above|over)|and up|\\+)"), BAND = Pattern.compile("^\\s*대(?=\\s|$|의|로|에|인|이|면|\\p{Punct})");

    private static final Pattern LETTER = Pattern.compile("(?<![a-z0-9'’&./-])(?<![0-9] )(xs|s|m|l|xl|xxl|2xl)(?![a-z0-9'’&-])(?!\\.[a-z])");
    private static final Pattern SIZE_WORD = Pattern.compile("(?:\\b(?:in|size|wears?|i'm|i am)\\s+(?:an? )?(?:size )?|^(?:an? )?)(extra[- ]extra[- ]large|xx-large|extra[- ]small|x-small|extra[- ]large|x-large|small|medium|large)(?=$|\\s+(?:please|size|sized|or|and)\\b|\\s*[,/])"), SIZE_KO = Pattern.compile("(투엑스라지|엑스라지|엑스스몰|스몰|미디엄|미듐|라지)(?=$|\\s*사이즈|\\s|로|으로|이요|요|이에요|예요)");
    private static final Pattern FREE = Pattern.compile("\\b(?:free|one)[- ]size\\b|프리 ?사이즈"), WAIST = Pattern.compile("(?:\\bw|\\bwaist(?: size)?\\s*|허리(?:는|가)?\\s*)([2-4][0-9])(?![0-9,.])|(?<![0-9,.])([2-4][0-9])\\s*(?:인치|inch(?:es)?\\b|waist\\b)"), NUMBERED = Pattern.compile("(?:\\bsize|사이즈)\\s*(2[4-9]|3[0-9]|4[0-4])(?![0-9,.])|(?<![0-9,.])(2[4-9]|3[0-9]|4[0-4])\\s*사이즈"), BARE_SHOE = Pattern.compile("(?<![0-9,.])(2[0-9][05])(?![0-9,.])(?!\\s*(?:원|won|krw|개|명|만|k\\b))"), SHOE = Pattern.compile("\\bs(2[0-9][05])\\b|(?<![0-9,.])(2[0-9][05])\\s*(?:mm\\b|미리|사이즈|신어|신는)|(?:\\bsize|사이즈)\\s*(2[0-9][05])(?![0-9,.])"), OTHER_SIZE = Pattern.compile("\\b(?:us|uk|eu|it|fr)\\s*[0-9]{1,2}(?:\\.5)?\\b|\\bsize [0-9]{1,2}(?:\\.5)?\\b(?![0-9,])");

    /** 거르지 못하는 조건 → 화면에 적을 이름 */
    private static final Map<String, Pattern> UNSUPPORTED = new LinkedHashMap<>();
    static {
        UNSUPPORTED.put("Fit", Pattern.compile("\\b(?:slim|loose|oversized?|relaxed|skinny|baggy|boxy|tailored|cropped|wide[- ]leg|straight[- ]leg)\\b|오버 ?핏|오버 ?사이즈|슬림 ?핏|루즈 ?핏|와이드|크롭|세미 ?오버"));
        UNSUPPORTED.put("Pattern", Pattern.compile("\\b(?:striped?|stripes|plaid|checked|checkered|tartan|floral|polka[- ]dots?|houndstooth|herringbone|solid colou?r|patterned|logo-?less)\\b|줄무늬|스트라이프|체크 ?무늬|체크 ?패턴|꽃무늬|플로럴|도트|무지(?=\\s|로|$)|무늬"));
        UNSUPPORTED.put("Length", Pattern.compile("\\b(?:knee[- ]length|ankle[- ]length|full[- ]length|midi|maxi|mini|long[- ]sleeved?|short[- ]sleeved?|sleeveless)\\b|긴팔|민소매|롱 ?기장|숏 ?기장|무릎 ?길이"));
        UNSUPPORTED.put("Function", Pattern.compile("\\b(?:waterproof|water[- ]resistant|windproof|machine[- ]washable|reversible|packable|breathable)\\b|방수|방풍|물세탁|세탁기|양면"));
        UNSUPPORTED.put("Material detail", Pattern.compile("\\b(?:faux|fake|vegan|artificial)[- ](?:leather|fur|suede|down)\\b|(?:인조|페이크|비건|에코) ?(?:가죽|퍼|레더|스웨이드)|\\b(?:velvet|corduroy|tweed|satin|fleece|flannel|canvas)\\b|벨벳|코듀로이|트위드|새틴|플리스"));
        UNSUPPORTED.put("Country of origin", Pattern.compile("\\bmade in [a-z]+|국산|원산지"));
    }
    /** 그 낱말이면 이 값으로 읽어도 맞다고 보는 것. 모델이 고른 값을 지우지 않는 데만 쓴다 */
    private static final Map<Pattern, Set<String>> SHADES = Map.ofEntries(shade("dark blue|deep blue|짙은 파란|진한 파란|진청|indigo|인디고", "NAVY", "BLUE"), shade("off[- ]?white|ivory|cream|ecru|오프 ?화이트|아이보리|크림", "WHITE", "BEIGE"), shade("camel|taupe|tan|sand|카멜|샌드", "BEIGE", "BROWN"),
            shade("charcoal|dark gr[ae]y|차콜|먹색|짙은 회색", "GRAY", "BLACK"), shade("burgundy|wine|maroon|버건디|와인", "RED", "PURPLE", "BROWN"), shade("olive|moss|sage|올리브", "KHAKI", "GREEN"), shade("mint|teal|turquoise|민트|청록", "GREEN", "BLUE"), shade("mustard|gold|머스터드|골드", "YELLOW", "BROWN"), shade("lavender|lilac|라벤더", "PURPLE", "PINK"),
            shade("coral|peach|코랄|피치", "PINK", "ORANGE"));

    private static Map.Entry<Pattern, Set<String>> shade(String words, String... values) { return Map.entry(Pattern.compile("(?<![a-z])(?:" + words + ")(?![a-z])"), Set.of(values)); }

    /** 분류를 가리키는 말 한 자리 */
    private record Word(int from, int to, Set<String> paths) {}

    private final Said said;
    private final String full;
    private final List<String> clean = new ArrayList<>(), whole = new ArrayList<>(), denied = new ArrayList<>(), either = new ArrayList<>(), refused = new ArrayList<>();
    private final Map<Kind, List<String>> values = new EnumMap<>(Kind.class), unclear = new EnumMap<>(Kind.class);

    Stated(Said said, String text) {
        this.said = said;
        this.full = text;
        for (String c : normal(text).split("[!?;\\n]+|[.,](?=\\s|$)|\\bbut\\b|(?<=는데|은데|인데|한데|지만)\\s")) if (!c.isBlank()) clause(c.strip());
        prices();
        genders();
        sale();
        colors();
        materials();
        categories();
        sizes();
    }

    /** 또렷이 말한 값. 같은 종류가 여럿이면 "그중 하나" */
    public List<String> values(Kind k) { return values.getOrDefault(k, List.of()); }

    /** 말하기는 했으나 조건인지 뜻이 갈리는 값. 넣지 않고 단추로 묻는다 */
    public List<String> unclear(Kind k) { return unclear.getOrDefault(k, List.of()); }

    /** 모델이 준 값이 고객의 말과 어긋나지 않는가 */
    public boolean fits(Kind k, String v) {
        if (values(k).contains(v) || unclear(k).contains(v)) return true;
        return switch (k) {
            case COLOR -> SHADES.entrySet().stream().anyMatch(e -> e.getValue().contains(v) && clean.stream().anyMatch(c -> e.getKey().matcher(c).find()));
            case CATEGORY -> values(k).stream().anyMatch(x -> v.startsWith(x + "/") || x.startsWith(v + "/") && words(String.join(" , ", clean)).stream().anyMatch(w -> w.paths.contains(v)));
            default -> false;
        };
    }

    /** 싫다고 한 자리에만 나온 값 */
    public boolean denied(Kind k, String v) { return !values(k).contains(v) && denied.stream().anyMatch(d -> said.has(d, k, v)) && (k == Kind.GENDER || clean.stream().noneMatch(c -> said.has(c, k, v))) || !values(k).contains(v) && either.stream().anyMatch(d -> said.has(d, k, v)) && (k == Kind.GENDER || clean.stream().noneMatch(c -> said.has(c, k, v))); }

    /** 앞의 조건에 더하는 말: "cotton is fine too", "면도 괜찮아요" */
    public boolean widens() { return Pattern.compile("\\b(?:too|also|as well)\\b|[가-힣]도 (?:괜찮|좋|돼|되|보여|같이)").matcher(full).find(); }

    /** 예산은 상관없다고 했다 */
    public boolean anyPrice() { return ANY_PRICE.matcher(full).find(); }

    /** 빼 달라고 한 상품: 품번으로, 또는 화면에 보인 차례로 */
    public List<String> excluded(SearchState s) {
        Set<String> out = new LinkedHashSet<>();
        for (String d : refused) {
            for (String w : d.toUpperCase(java.util.Locale.ROOT).split("[^A-Z0-9]+")) if (SearchState.STYLE_NO.matcher(w).matches() && w.matches(".*[0-9].*")) out.add(w);
            for (int i = 0; i < s.last().size() && i < ORDER.size(); i++) if (ORDER.get(i).matcher(d).find()) out.add(s.last().get(i));
            if (s.last().size() == 1 && THIS.matcher(d).find()) out.add(s.last().getFirst());
        }
        return List.copyOf(out);
    }

    private static final List<Pattern> ORDER = List.of(Pattern.compile("\\b(?:first|1st)\\b|첫 ?번째|1번"), Pattern.compile("\\b(?:second|2nd)\\b|두 ?번째|2번"), Pattern.compile("\\b(?:third|3rd)\\b|세 ?번째|3번"), Pattern.compile("\\b(?:fourth|4th)\\b|네 ?번째|4번"));
    private static final Pattern THIS = Pattern.compile("\\b(?:this|that)\\b|(?:이|그|저)(?:거|건|것)|^(?:이|그|저) ");

    /** 거르지 못한 말. 화면에 적용하지 않았다고 적는다. now는 마지막에 쓴 조건 */
    public List<String> notes(SearchState now, Map<String, String> categories) {
        List<String> out = new ArrayList<>();
        for (Kind k : List.of(Kind.CATEGORY, Kind.GENDER, Kind.COLOR, Kind.MATERIAL, Kind.SIZE, Kind.ON_SALE)) for (String v : in(k, denied)) {
            if (denied(k, v) && (!now.has(k) || now.values(k).contains(v))) out.add("Not " + SearchAnswer.label(k, v, categories));   // 다른 값으로 좁혔으면 이미 나오지 않는다
        }
        String t = String.join(" , ", clean);
        UNSUPPORTED.forEach((name, p) -> {
            Matcher m = p.matcher(t + " , " + idioms());
            if (m.find()) out.add(name.equals("Material detail") ? "Material detail" : name);
        });
        if (UNISEX.matcher(t).find()) out.add("Unisex");
        if (values(Kind.SIZE).isEmpty() && OTHER_SIZE.matcher(t).find()) out.add("Size");
        return out.stream().distinct().toList();
    }

    private String idioms() {
        StringBuilder b = new StringBuilder();
        IDIOM.matcher(full).results().forEach(m -> b.append(m.group()).append(" , "));
        return b.toString();
    }

    // ---- 읽기 전에 지우는 것

    private static String normal(String t) {
        t = IDIOM.matcher(t).replaceAll(" , ").replaceAll("\\b(?:anything|everything|any) but\\b", "except");
        t = t.replaceAll("([0-9]+)\\s*(?:~|-|–)\\s*([0-9]+)\\s*만", "$1만 ~ $2만").replaceAll("([0-9]+)\\s*(?:~|-|–)\\s*([0-9]+)\\s*(k)\\b", "$1k ~ $2k");
        t = Amounts.spelledOut(t).replaceAll("(?<=[0-9])\\s+(?=원)", "");
        t = t.replaceAll("\\b(?:no|not|never) (?:more than|over|above|higher than|exceeding)\\b|\\b\\w+n'?t (?:go over|exceed|be over|cost more than|be more than)\\b|\\b(?:not|to) exceed\\b", "up to").replaceAll("\\b(?:no|not) (?:less than|under|below)\\b", "at least");
        t = t.replaceAll("(?:이상|초과|넘는|넘어가는)\\s*(?:거|건|것|상품|제품)?(?:은|는)?\\s*(?:말고|빼고|빼\\S*|제외\\S*|싫\\S*|안 ?돼\\S*|안 ?되\\S*)", " 이하 ").replaceAll("(?:을|를|은|이)?\\s*(?:안 ?넘|넘지 ?(?:않|안|말)|넘기지 ?않|초과하지 ?않|넘으면 ?안)\\S*(?: ?(?:돼|되)\\S*)?", " 이하 ").replaceAll("(?<=[0-9원])\\s*보다\\s*(?:싼|저렴|낮|적|아래)\\S*", " 미만 ");
        return t;
    }

    private void clause(String c) {
        if (OWNED.matcher(c).find() && !c.contains("예산")) return;
        whole.add(c);
        c = DETAIL.matcher(c).replaceAll(" , ");
        for (Pattern p : CONTEXT) c = p.matcher(c).replaceAll(" , ");
        for (Matcher m = BEFORE.matcher(c); m.find(); m = BEFORE.matcher(c)) c = cut(c, left(c, m.start(), true), m.end());
        clean.add(refuse(c).strip());
    }

    /** 싫다는 말과 "아니어도 된다"는 말을 따로 담고 지운다 */
    private String refuse(String c) {
        for (Matcher m = EITHER_KO.matcher(c); m.find(); m = EITHER_KO.matcher(c)) {
            int from = left(c, m.start(1), true);
            either.add(c.substring(from, m.end(1)));
            c = cut(c, from, m.end());
        }
        for (Matcher m = NOT_KO.matcher(c); m.find(); m = NOT_KO.matcher(c)) {
            int from = left(c, m.start(1), true);
            String d = c.substring(from, m.end(1)).strip();
            if (d.isBlank()) break;
            if (!d.matches("(?:이|그|저) .*")) denied.add(d);   // "이 코트 말고"는 그 상품이 싫다는 말이다
            if (!m.group().matches(".*(?:없는|없이|알레르기|알러지).*")) refused.add(d);
            c = cut(c, from, m.end());
        }
        c = refuse(c, EITHER, either, null);
        return refuse(c, NOT, denied, refused);
    }

    private String refuse(String c, Pattern p, List<String> to1, List<String> to2) {
        for (Matcher m = p.matcher(c); m.find(); m = p.matcher(c)) {
            int to = m.end();
            Matcher w = Pattern.compile("\\s+([^\\s,]+)").matcher(c);
            boolean any = false;
            while (w.find(to) && w.start() == to && (LINK.contains(w.group(1)) || c.startsWith("on sale", w.start(1)) || w.group(1).equals("sale") || value(w.group(1)) || w.group(1).matches("[a-z]+[0-9]+[a-z]*[0-9]+") || ORDER.stream().anyMatch(o -> o.matcher(w.group(1)).find()))) {
                to = w.end();
                any = true;
            }
            if (any) {
                to1.add(c.substring(m.end(), to));
                if (to2 != null) to2.add(c.substring(m.end(), to));
            }
            c = cut(c, m.start(), to);
        }
        return c;
    }

    private static String cut(String c, int from, int to) { return c.substring(0, from) + " , " + c.substring(to); }

    /** 이 자리의 왼쪽으로 조건의 낱말이 이어지는 데까지. 금액은 넘지 않는다. "30만 원 이하 말고"처럼 바로 붙은 "이하"만 금액까지 */
    private int left(String c, int at, boolean own) {
        Matcher cap = Pattern.compile("(?:이하|미만|이상|초과|까지|이내|짜리|정도|대)(?:는|은|인)?$").matcher(c.substring(0, wordEnd(c, at)));
        if (cap.find() && cap.start() >= at) {
            Matcher n = Pattern.compile("\\S*[0-9]\\S*\\s*$").matcher(c.substring(0, at));
            return n.find() ? n.start() : at;
        }
        while (true) {
            Matcher m = Pattern.compile("(\\S+)\\s+$").matcher(c.substring(0, at));
            if (!m.find() || !(value(m.group(1)) || own && m.group(1).matches("제|내|우리|이|그|저|지금"))) return at;
            at = m.start();
        }
    }

    private static int wordEnd(String c, int at) {
        int i = at;
        while (i < c.length() && !Character.isWhitespace(c.charAt(i))) i++;
        return i;
    }

    /** 이 낱말이 색, 사이즈, 소재, 분류를 가리키는가 */
    private boolean value(String w) {
        String x = w.replaceAll("^\\p{Punct}+|\\p{Punct}+$", "");
        if (x.isEmpty() || x.matches(".*[0-9].*(?:원|won|krw|k).*") || x.equals(",")) return false;
        return Said.COLORS.values().stream().anyMatch(p -> p.matcher(x).find()) || Said.SIZES.values().stream().anyMatch(p -> p.matcher(x).find()) || Said.GENDERS.values().stream().anyMatch(p -> p.matcher(x).find()) || Said.ON_SALE.matcher(x).find() || !Materials.claims(x).isEmpty() || !words(x).isEmpty() || x.matches("색|컬러|계열|사이즈");
    }

    // ---- 종류마다

    private List<String> in(Kind k, Collection<String> texts) {
        List<String> all = switch (k) {
            case COLOR -> List.copyOf(Said.COLORS.keySet());
            case SIZE -> List.copyOf(Said.SIZES.keySet());
            case GENDER -> List.of("MALE", "FEMALE");
            case ON_SALE -> List.of("Y");
            case MATERIAL -> List.copyOf(Materials.WORDS.keySet());
            default -> texts.stream().flatMap(t -> words(t).stream()).flatMap(w -> w.paths.stream()).distinct().toList();
        };
        return all.stream().filter(v -> texts.stream().anyMatch(t -> said.has(t, k, v))).toList();
    }

    private void put(Map<Kind, List<String>> to, Kind k, Collection<String> vs) {
        if (vs.isEmpty()) return;
        List<String> all = new ArrayList<>(to.getOrDefault(k, List.of()));
        vs.stream().filter(v -> !all.contains(v)).forEach(all::add);
        if (all.size() > SearchState.MAX_VALUES) {   // 다 담을 수 없으면 좁히지 않고 묻는다
            to.remove(k);
            unclear.put(k, List.copyOf(all.subList(0, SearchState.MAX_VALUES)));
        } else to.put(k, List.copyOf(all));
    }

    /** 옷의 성별. "남자친구 선물인데 제 옷"처럼 자기 옷이라고 하면 받을 사람을 보지 않는다. 남녀를 함께 말하면 거르지 않는다 */
    private void genders() {
        Set<String> out = new LinkedHashSet<>();
        for (String c : clean) if (!UNISEX.matcher(c).find()) {
            if (MEN.matcher(c).find()) out.add("MALE");
            if (WOMEN.matcher(c).find()) out.add("FEMALE");
        }
        boolean mine = whole.stream().anyMatch(c -> MINE.matcher(c).find());
        if (out.isEmpty()) for (String c : whole) for (MatchResult m : FOR.matcher(c).results().toList()) {
            String who = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3).replace(" ", "").replace("남자친구", "남친").replace("여자친구", "여친").replace("와이프", "아내");
            Said.GENDERS.entrySet().stream().filter(e -> e.getValue().matcher(who).find()).map(Map.Entry::getKey).forEach(v -> { if (mine) either.add(who); else out.add(v); });
        }
        if (out.size() == 1) values.put(Kind.GENDER, List.copyOf(out));
    }

    private void sale() {
        if (clean.stream().anyMatch(c -> SALE.matcher(c).find() && !SALE_ASKED.matcher(c).find())) values.put(Kind.ON_SALE, List.of("Y"));
        else if (said.prefers() && clean.stream().anyMatch(c -> Pattern.compile("(?:세일|할인)이면").matcher(c).find())) values.put(Kind.ON_SALE, List.of("Y"));
    }

    private void prices() {
        List<Map.Entry<Kind, Long>> found = new ArrayList<>();
        List<Long> loose = new ArrayList<>();
        for (String c : clean) {
            if (NOT_PRICE.matcher(c).find() || ANY_PRICE.matcher(c).find()) continue;
            String t = c.replaceAll("[0-9][0-9.,]*\\s*(?:%|퍼센트|percent)", " ");
            Matcher r = RANGE.matcher(t);
            if (r.find()) {
                long a = won(r.group(1)), b = won(r.group(2));
                if (a >= 1_000 && b > a) {
                    found.add(Map.entry(Kind.MIN_PRICE, a));
                    found.add(Map.entry(Kind.MAX_PRICE, b));
                    continue;
                }
            }
            for (MatchResult m : AMOUNT.matcher(t).results().toList()) {
                long v = won(m.group());
                if (v < 1_000 || v > 999_999_999) continue;
                String before = t.substring(0, m.start()), after = t.substring(m.end());
                if (BAND.matcher(after).find()) {
                    long unit = 1;
                    while (v % (unit * 10) == 0) unit *= 10;
                    found.add(Map.entry(Kind.MIN_PRICE, v));
                    found.add(Map.entry(Kind.PRICE_BELOW, v + unit));
                } else if (BELOW_BEFORE.matcher(before).find() || BELOW_AFTER.matcher(after).find()) found.add(Map.entry(Kind.PRICE_BELOW, v));
                else if (CAP_BEFORE.matcher(before).find() || CAP_AFTER.matcher(after).find()) found.add(Map.entry(Kind.MAX_PRICE, v));
                else if (FLOOR_BEFORE.matcher(before).find() || FLOOR_AFTER.matcher(after).find()) found.add(Map.entry(Kind.MIN_PRICE, v));
                else if (MONEY.matcher(m.group().strip()).find()) loose.add(v);
            }
        }
        List<Map.Entry<Kind, Long>> caps = found.stream().filter(e -> e.getKey().alwaysMust()).distinct().toList(), floors = found.stream().filter(e -> !e.getKey().alwaysMust()).distinct().toList();
        if (caps.size() == 1) values.put(caps.getFirst().getKey(), List.of(caps.getFirst().getValue().toString()));
        else for (var e : caps) put(unclear, Kind.MAX_PRICE, List.of(e.getValue().toString()));   // 서로 다른 예산을 말했다
        if (floors.size() == 1) values.put(Kind.MIN_PRICE, List.of(floors.getFirst().getValue().toString()));
        if (caps.isEmpty() && floors.isEmpty() && new HashSet<>(loose).size() == 1) unclear.put(Kind.MAX_PRICE, List.of(loose.getFirst().toString()));   // "30만 원짜리 코트": 상한인지 그 값인지 모른다
    }

    private static long won(String s) { return Amounts.in(s).stream().mapToLong(Long::longValue).max().orElse(0); }

    private void colors() {
        for (String c : clean) {
            String t = c.replaceAll("블루종", " ");
            put(values, Kind.COLOR, Said.COLORS.keySet().stream().filter(v -> (v.equals("MULTI") ? MULTI : Said.COLORS.get(v)).matcher(t).find()).sorted(java.util.Comparator.comparing(v -> first(v.equals("MULTI") ? MULTI : Said.COLORS.get(v), t))).toList());
        }
    }

    private static final Pattern MULTI = Pattern.compile("\\bmulti-?colou?r(?:ed)?\\b|\\bcolou?rful\\b|멀티 ?컬러|여러 색|알록달록");

    private static int first(Pattern p, String t) { Matcher m = p.matcher(t); return m.find() ? m.start() : Integer.MAX_VALUE; }

    private void sizes() {
        for (String c : clean) {
            List<String> out = new ArrayList<>();
            for (MatchResult m : LETTER.matcher(c).results().toList()) {
                String v = m.group(1).equals("2xl") ? "XXL" : m.group(1).toUpperCase(java.util.Locale.ROOT), before = c.substring(0, m.start());
                if (v.equals("S") && before.matches(".*\\b(?:men|women|it|let|what|that|there|he|she|who|how)\\s*$")) continue;   // 아포스트로피를 빠뜨린 말
                out.add(v);
            }
            for (Pattern p : List.of(SIZE_WORD, SIZE_KO)) for (MatchResult m : p.matcher(c).results().toList()) Said.SIZES.entrySet().stream().filter(e -> e.getValue().matcher(m.group(1)).find()).map(Map.Entry::getKey).findFirst().ifPresent(out::add);
            if (FREE.matcher(c).find()) out.add("FREE");
            for (MatchResult m : WAIST.matcher(c).results().toList()) out.add("W" + (m.group(1) != null ? m.group(1) : m.group(2)));
            boolean shoes = values(Kind.CATEGORY).stream().anyMatch(v -> v.startsWith("SHOES"));
            if (!shoes) for (MatchResult m : NUMBERED.matcher(c).results().toList()) out.add("W" + (m.group(1) != null ? m.group(1) : m.group(2)));
            else for (MatchResult m : BARE_SHOE.matcher(c).results().toList()) out.add("S" + m.group(1));
            for (MatchResult m : SHOE.matcher(c).results().toList()) out.add("S" + (m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3)));
            put(values, Kind.SIZE, out);
        }
    }

    private void materials() {
        for (String c : clean) {
            String t = c.replaceAll("(?<=울|양모|면|코튼|실크|캐시미어|린넨|리넨|모헤어|알파카|가죽|스웨이드|나일론)(?:이면|이었으면|였으면|이나|나|이고|라면|만)(?=\\s|$)", " ");
            List<String> out = new ArrayList<>(Materials.claims(t).stream().filter(Materials.WORDS::containsKey).sorted().toList());
            if (Pattern.compile("\\bdown (?:jacket|coat|vest|parka|puffer|filled|filling)|\\bgoose down\\b|다운 ?(?:재킷|자켓|코트|패딩|점퍼|베스트|충전)|구스").matcher(c).find()) out.add("DOWN");
            put(values, Kind.MATERIAL, out);
        }
    }

    /** 붙어 있으면 뒤의 말이 상품이다("데님 재킷", "니트 원피스"). "코트나 재킷"은 그중 하나. 떨어져 둘이 나오면 뜻이 갈린다 */
    private void categories() {
        List<Set<String>> heads = new ArrayList<>();
        boolean apart = false;
        for (String c : clean) {
            Word last = null;
            for (Word w : words(c)) {
                String gap = last == null ? null : c.substring(last.to, w.from);
                if (last != null && gap.matches("\\s*|\\s*-\\s*")) heads.removeLast();
                else if (last != null && !gap.matches("(?:이나|나|이랑|랑|와|과|하고|이|도)?\\s*(?:or|and|/|&|또는|혹은|아니면|그리고)?\\s*(?:an? |some )?\\s*")) apart = true;
                heads.add(w.paths);
                last = w;
            }
        }
        Set<String> all = new LinkedHashSet<>();
        heads.forEach(all::addAll);
        List<String> top = all.stream().filter(p -> all.stream().noneMatch(q -> p.startsWith(q + "/"))).toList();
        put(apart ? unclear : values, Kind.CATEGORY, top);
    }

    /** 분류의 말들, 앞에서부터. 겹치면 긴 것만("티셔츠" 안의 "셔츠") */
    private List<Word> words(String t) {
        Map<List<Integer>, Set<String>> at = new LinkedHashMap<>();
        for (CategoryNode n : Said.flat(said.tree())) for (Pattern p : Said.names(n)) p.matcher(t).results().forEach(m -> { if (m.end() > m.start()) at.computeIfAbsent(List.of(m.start(), m.end()), x -> new LinkedHashSet<>()).add(n.pathKey); });
        return at.entrySet().stream().map(e -> new Word(e.getKey().get(0), e.getKey().get(1), e.getValue()))
                .filter(w -> at.keySet().stream().noneMatch(o -> o.get(1) - o.get(0) > w.to - w.from && o.get(0) <= w.from && o.get(1) >= w.to)).sorted(java.util.Comparator.comparingInt(Word::from)).toList();
    }
}
