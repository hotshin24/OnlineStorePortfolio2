package com.shop.ai.engine;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * 몸 치수나 이름으로 보이는 글 (치수-글 A). 고객이 글로 묻는 도우미가 접수할 때 본다: 가려서 보내지 않고 글 전체를 거절하며, 저장하지 않는다.
 * <p>글자 모양으로만 알아보므로 놓치는 것이 있다(말로 돌려 적은 치수, 소개하는 말 없이 적은 이름). 그래서 이것만으로 외부로 나가지 않는다고 보지 않고,
 * 실제 모델을 고객에게 여는 것은 따로 막아 둔다(shop.ai.customer-open).
 */
public final class AiBodyText {

    private static final String PRICE = " ?(?:만|천|원|won|krw|usd|dollars?|달러|ml|%|개|벌|장|장바구니|years?|살|세|thousand|k(?![a-z]))";
    /** 두세 자리 수. 값, 개수, 나이, 긴 번호의 일부는 아니다 */
    private static final String N = "(?<![0-9.,₩$A-Za-z-])(?<!(?:under|below|over|above|than|within) )(?<!(?:under|below|over|above|than|within) [₩$])[0-9]{2,3}(?:[.,][0-9])?(?![0-9]|[.,][0-9]|" + PRICE + ")";
    private static final String EN = "(?<![a-z-])(?:chest|bust|waist(?!coat)|hips?|heights?|weights?|weigh|tall|shoulders?|inseam|thighs?|neck|arms?|calf|calves|measurements?|bra|body(?! ?(?:lotion|suit|wash|cream|bag)))(?![a-z])";
    private static final String KO = "(?:가슴|둘레|허리|엉덩이|허벅지|종아리|몸무게|체중|신장|어깨|발길이|발볼|치수|신체|(?<![가-힣])(?:키|목|팔|발)(?=[ 은는이가:]|[0-9]))|身高|体重|體重|胸[围圍]|腰[围圍]|臀[围圍]|身長|胸囲";
    private static final String BODY = "(?:" + EN + "|" + KO + ")";
    private static final String UNIT = " ?(?:cm|mm|kg|kgs|kilos?|lbs?|pounds?|inch(?:es)?|in(?![a-z])|ft|feet|foot|[\"'′″’]|센티|센치|킬로|키로|인치)(?![a-z])";
    private static final String SPOKEN = "(?:forty|fifty|sixty|seventy|eighty|ninety|(?:thirty|twenty)[ -](?:one|two|three|four|five|six|seven|eight|nine)|hundred|(?:[일이삼사오육칠팔구]?백)?[이삼사오육칠팔구]?십[일이삼사오육칠팔구]?|아흔|여든|일흔|예순|쉰|마흔)";

    /** 셋을 이어 적은 치수의 하나: 50~139 */
    private static final String ONE = "(?:[5-9][0-9]|1[0-3][0-9])(?:[.][0-9])?";

    private static final Pattern MEASURE = Pattern.compile("(?i)" + BODY + "[^0-9\\n]{0,20}" + N
            + "|" + N + "[^0-9\\n]{0,8}" + BODY
            + "|(?<![0-9.,/-])1[4-9][0-9](?:[.][0-9])? ?[-/x~] ?[0-9]{2,3}(?:[.][0-9])?(?![0-9]|[-/][0-9]|" + PRICE + ")"
            + "|(?<![0-9.,/-])" + ONE + " ?[-/x~] ?" + ONE + " ?[-/x~] ?" + ONE + "(?![0-9]|[-/][0-9]|" + PRICE + ")"
            + "|(?<![0-9.,])[12][.][0-9]{1,2} ?m(?:et(?:er|re)s?)?(?![a-z])|(?<![0-9])1m ?[0-9]{2}(?![0-9])"
            + "|(?<![0-9.,])[4-7] ?(?:ft|feet|foot|['′’])(?: ?[0-9]{1,2}|(?![a-z]))"
            + "|(?<![0-9A-Za-z.,-])[0-9]{2,3}(?:[.,][0-9])?" + UNIT
            + "|(?<![0-9.,])-[0-9]{2,3}(?:[.,][0-9])?" + UNIT
            + "|(?:\\bi(?:'|’| a)m|\\bi am|저는|나는|제가|내가) (?:about |around |약 )?1[4-9][0-9](?![0-9]|[.,][0-9]{2}|" + PRICE + ")"
            + "|(?<![0-9])1[4-9][0-9](?:에|의|, | ) ?[0-9]{2,3}(?![0-9,.]|" + PRICE + ")"
            + "|(?<![0-9.,])" + ONE + "(?:, ?| and |, and | )" + ONE + "(?:, ?| and |, and | )" + ONE + "(?![0-9]|[.,][0-9]|" + PRICE + ")"
            + "|\\bfor (?:a )?1[4-9][0-9](?![0-9]|[.,][0-9]|" + PRICE + ")|(?<![0-9])[67][05][A-H](?![A-Za-z0-9])"
            + "|" + SPOKEN + "[ -]{1,3}(?:[a-z]+ ){0,2}" + EN
            + "|" + BODY + "[^0-9\\n]{0,12}" + SPOKEN);
    /** 치수가 아닌 수: 값(천 단위 쉼표, 통화 기호), 상품의 크기(굽, 신발, 가방, 스카프). 먼저 지우고 본다 */
    private static final String GOODS = "(?:heels?|shoes?|boots?|sneakers?|loafers?|sandals?|slides|bags?|totes?|backpacks?|laptops?|scarf|scarves|굽|힐|신발|구두|부츠|운동화|스니커즈|로퍼|샌들|가방|백팩|노트북|스카프|목도리|머플러)",
            SIZE = "[0-9]{1,3}(?:[.][0-9]{1,2})? ?(?:cm|mm|m|inch(?:es)?|in|센티|센치|인치)(?![a-z])";
    private static final Pattern NOT_BODY = Pattern.compile("(?i)[₩$] ?[0-9][0-9,.]*|(?<![0-9.,])[0-9]{1,3}(?:,[0-9]{3})+(?![0-9])|" + GOODS + "[^0-9\\n]{0,12}" + SIZE + "|" + SIZE + "[^0-9\\n]{0,10}" + GOODS);
    private static final Pattern NAME = Pattern.compile("(?i)\\b(?:my (?:full |real )?name(?:'s| is)|name ?:|this is mr|this is ms) ?\\S|\\b(?-i:[Cc]all me [A-Z][a-z]+)[.!]?(?! [a-z])|(?:제|내|저의|나의) ?이름[은는이] ?\\S|이름 ?: ?\\S|(?:저는|나는) ?(?!학생|직장인|회사원|남자|여자|남성|여성|처음|초보|주부|고객|회원)[가-힣]{2,4}(?:입니다|이에요|예요|라고)");

    private AiBodyText() {}

    public static boolean measured(String text) { return MEASURE.matcher(NOT_BODY.matcher(plain(text)).replaceAll(" # ")).find(); }

    public static boolean named(String text) { return NAME.matcher(plain(text)).find(); }

    private static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFKC).replaceAll("[\\u200B-\\u200D\\u2060\\uFEFF]", "").replaceAll("[ \\t]+", " "); }
}
