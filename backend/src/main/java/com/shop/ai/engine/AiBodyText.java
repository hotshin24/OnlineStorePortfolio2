package com.shop.ai.engine;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * 몸 치수나 이름으로 보이는 글 (치수-글 A). 고객이 글로 묻는 도우미가 접수할 때 본다: 가려서 보내지 않고 글 전체를 거절하며, 저장하지 않는다.
 * <p>글자 모양으로만 알아보므로 놓치는 것이 있다(말로 돌려 적은 치수, 소개하는 말 없이 적은 이름). 그래서 이것만으로 외부로 나가지 않는다고 보지 않고,
 * 실제 모델을 고객에게 여는 것은 따로 막아 둔다(shop.ai.customer-open).
 */
public final class AiBodyText {

    private static final String PRICE = " ?(?:만|천|원|won|krw|usd|dollars?|%|개|벌|장|장바구니|years?|살|세)";
    /** 두세 자리 수. 값, 개수, 나이, 긴 번호의 일부는 아니다 */
    private static final String N = "(?<![0-9.,₩$A-Za-z-])(?<!(?:under|below|over|above|than|within) )(?<!(?:under|below|over|above|than|within) [₩$])[0-9]{2,3}(?:[.,][0-9])?(?![0-9]|[.,][0-9]|" + PRICE + ")";
    private static final String EN = "(?<![a-z-])(?:chest|bust|waist(?!coat)|hips?|heights?|weights?|weigh|tall|shoulders?|inseam|thighs?|neck|arms?|calf|calves|measurements?|body)(?![a-z])";
    private static final String KO = "(?:가슴|둘레|허리|엉덩이|허벅지|종아리|몸무게|체중|신장|어깨|발길이|발볼|치수|신체|(?<![가-힣])(?:키|목|팔|발)(?=[ 은는이가:]|[0-9]))";
    private static final String BODY = "(?:" + EN + "|" + KO + ")";
    private static final String UNIT = " ?(?:cm|mm|kg|kgs|kilos?|lbs?|pounds?|inch(?:es)?|in(?![a-z])|ft|feet|foot|[\"'′″’]|센티|센치|킬로|키로|인치)(?![a-z])";
    private static final String SPOKEN = "(?:forty|fifty|sixty|seventy|eighty|ninety|hundred|(?:[일이삼사오육칠팔구]?백)?[이삼사오육칠팔구]?십[일이삼사오육칠팔구]?|아흔|여든|일흔|예순|쉰|마흔)";

    private static final Pattern MEASURE = Pattern.compile("(?i)" + BODY + "[^0-9\\n]{0,20}" + N
            + "|" + N + "[^0-9\\n]{0,8}" + BODY
            + "|(?<![0-9.,/-])[0-9]{2,3}(?:[.,][0-9])? ?[-/x~] ?[0-9]{2,3}(?:[.,][0-9])?(?: ?[-/x] ?[0-9]{2,3})?(?![0-9]|[-/][0-9]|" + PRICE + ")(?:" + UNIT + ")?"
            + "|(?<![0-9.,])[12][.][0-9]{1,2} ?m(?:et(?:er|re)s?)?(?![a-z])|(?<![0-9])1m ?[0-9]{2}(?![0-9])"
            + "|(?<![0-9.,])[4-7] ?(?:ft|feet|foot|['′’]) ?[0-9]{1,2}"
            + "|(?<![0-9.,])[0-9]{2,3}(?:[.,][0-9])?" + UNIT
            + "|(?:\\bi(?:'|’| a)m|\\bi am|저는|나는|제가|내가) (?:about |around |약 )?" + N
            + "|(?<![0-9])[0-9]{3}(?:에|의|,) ?[0-9]{2,3}(?![0-9]|" + PRICE + ")"
            + "|" + BODY + "[^0-9\\n]{0,12}" + SPOKEN);
    /** 굽 높이는 상품의 치수다 */
    private static final Pattern HEEL = Pattern.compile("(?i)(?:heels?|굽|힐)[^0-9\\n]{0,12}[0-9]{1,2}(?:[.][0-9])? ?(?:cm|센티|센치)|[0-9]{1,2}(?:[.][0-9])? ?(?:cm|센티|센치)[^0-9\\n]{0,6}(?:heels?|굽|힐)");
    private static final Pattern NAME = Pattern.compile("(?i)\\b(?:my (?:full |real )?name(?:'s| is)|name ?:|call me|this is mr|this is ms) ?\\S|(?:제|내|저의|나의) ?이름[은는이]? ?\\S|이름 ?: ?\\S|(?:저는|나는) ?[가-힣]{2,4}(?:입니다|이에요|예요|라고)");

    private AiBodyText() {}

    public static boolean measured(String text) { return MEASURE.matcher(HEEL.matcher(plain(text)).replaceAll(" ")).find(); }

    public static boolean named(String text) { return NAME.matcher(plain(text)).find(); }

    private static String plain(String s) { return Normalizer.normalize(s, Normalizer.Form.NFKC).replaceAll("[\\u200B-\\u200D\\u2060\\uFEFF]", "").replaceAll("[ \\t]+", " "); }
}
