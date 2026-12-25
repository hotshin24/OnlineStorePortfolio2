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
import java.util.stream.Stream;

/**
 * 고객의 글에서 서버가 직접 읽은 조건 (STB-159, 사진조건-1 A). 모델이 빠뜨리거나 바꿔도 이것으로 찾는다.
 * 또렷한 것(values), 뜻이 갈려 물어야 하는 것(unclear), 우리가 거르지 못하는 것(notes)을 나눈다.
 * 조건이 아닌 말("M 입는 친구 선물", "흰 셔츠랑 입을", "30만 원짜리 말고")은 먼저 지우고 읽는다. 읽을 수 없으면 읽지 않는다.
 */
public final class Stated {

    private static final String NUM = "₩?\\s*[0-9][0-9,]*(?:\\.[0-9]+)?(?:(?:k|m)\\b|\\s*(?:million|thousand)\\b)?(?:\\s*(?:원|won\\b|krw\\b))?";
    private static final String PEOPLE = "친구|남편|아내|와이프|남친|여친|남자|여자|엄마|아빠|어머니|아버지|부모님|언니|누나|오빠|형|동생|딸|아들|조카|동료|상사|사람|분";
    private static final String PERSON = "friend|husband|wife|boyfriend|girlfriend|partner|mom|mum|mother|dad|father|sister|brother|son|daughter|cousin|colleague|boss|roommate|he|she|who|that";

    /** 색이나 소재의 낱말이 들었지만 다른 뜻인 말 */
    private static final Pattern IDIOM = Pattern.compile("\\bblack friday\\b|\\bblack[- ]tie\\b|\\bred carpet\\b|\\bwhite collar\\b|\\bgreen (?:tea|light)\\b|\\bpink slip\\b|블랙 ?프라이데이|블랙 ?타이|레드 ?카펫|블루투스|와인 ?(?:파티|모임|바|잔)|보라(?=고|는|면|니)|화이트 ?크리스마스|블랙 ?핑크|\\bblack ?pink\\b|코트디부아르|(?:테니스|농구|배드민턴) ?코트|니트족"
            + "|\\b(?:faux|fake|vegan|artificial)[- ](?:leather|fur|suede|down)\\b|(?:인조|페이크|비건|에코) ?(?:가죽|퍼|레더|스웨이드)");
    /** 상품이 아니라 부분의 색 */
    private static final Pattern DETAIL = Pattern.compile("\\S+ (?:buttons?|logos?|lining|zips?|zippers?|trims?|stitching|embroidery|laces?)\\b|\\S+ ?(?:단추|버튼|로고|안감|지퍼|자수|배색)(?:이|가|는|은|의)?(?=\\s|$)");
    private static final List<Pattern> CONTEXT = List.of(
            Pattern.compile("\\b(?:go|goes|going|pairs?|paired|match|matches|matching|wear|wearing|worn|layer|style)\\b(?: \\w+){0,2}? (?:with|under|over|to)\\b(?!\\s*₩?\\s*[0-9]).*$"),
            Pattern.compile("\\b(?:with|matching) (?:my|the|his|her|a pair of)\\b.*$"),
            Pattern.compile("^(?!.*\\bbudget\\b)(?:.*?)\\b(?:i|we|he|she|they)(?:'ve)? (?:already |just |also |recently |usually )?(?:have|has|had|own|owns|bought|got|ordered|returned|paid|spent|wore|tried|saw)\\b(?!\\s*₩?\\s*[0-9]).*?(?=\\s(?:so|and (?:now |i |we )*(?:want|need|looking)|need|now|looking|show|find|what about|how about)\\b|$)"),
            Pattern.compile("^(?:just |already |recently )?(?:bought (?:a|an|my|the|some)|got (?:my|the)|got (?=.*\\b(?:on sale|on discount|last|ago|yesterday)\\b))\\b.*?(?=\\s(?:so|need|now|looking|show|find)\\b|$)"),
            Pattern.compile("\\bmy (?!size|budget|max|limit|price|waist)(?:[a-z]+ ){1,4}(?:was|were)\\b.*?(?=\\s(?:so|need|now|looking|show|find)\\b|$)"),
            Pattern.compile("\\b(?:my |our |the )?(?:" + PERSON + "|parents|aunt|uncle|grandma|grandpa|family) (?:just |already |recently |once )?(?:bought|got|gave|knitted|knit|made|sent|gifted|handed)\\b.*?(?=\\s(?:so|need|now|looking|show|find)\\b|$)"),
            Pattern.compile("(?:사 ?(?:준|주신)|선물(?:해 ?준|해 ?주신|한|받은)|떠 ?준|물려받은|물려준)\\s+[^,]*?(?:이|가|은|는|을|를|이랑|랑|하고|말고|인데|있\\S*)(?=\\s|$)"),
            Pattern.compile("(?<!like )(?<!to )\\bthe [a-z]+(?: [a-z]+)? (?:that )?(?:i|we) (?:bought|got|ordered)\\b.*?(?=\\s(?:so|need|now|looking|show|find)\\b|$)"),
            Pattern.compile("^(?!.*(?:비슷|같은|처럼|스타일)).*(?:지난|저번|작년|예전|전에|어제|엊그제|먼저|처음)\\S*(?:\\s\\S+){0,2}?\\s?산\\s.*?(?:(?:이랑|랑|와|과|하고|에)\\s*(?:잘 |같이 |함께 )*(?:어울|매치|코디|받쳐|입을|입기|신을|맞는|맞춰|걸칠|들)[가-힣]*|(?=\\s(?:이번|이제|다른|새)|$))"),
            Pattern.compile("\\bi (?:already |just |recently )?(?:paid|spent)\\b.*$"),
            Pattern.compile("\\b(?:" + PERSON + ") (?:usually |always |normally )?(?:wears?|is|likes?|loves?|has)\\b.*$"),
            Pattern.compile("(?<!'d )(?<!would )(?<!\\bi )(?<!\\bwe )(?<!n't )\\b(?:than|like|unlike|similar to)\\s+(?:(?:this|that|these|those)(?: one)?(?=\\s*(?:$|[,–—-]|in\\b|but\\b|and\\b|with\\b|under\\b|below\\b|up to\\b|less\\b|for\\b|only\\b|please\\b|size\\b|at\\b|within\\b|max\\b|₩|[0-9]))|(?:the|my|this|that|those|these)\\b(?!\\s*₩?\\s*[0-9]).*$)"),
            Pattern.compile("(?<!look )(?<!looking )(?<!search )(?<!searching )(?<!shopping )(?<!asking )(?<!ask )\\bfor (?:a |an |the |my |his |her )?(?:[a-z'-]+ ){0,3}?(?:part(?:y|ies)|weddings?|dinner|event|gala|work|office|interview|dates?|trip|travel|ceremony|funeral|concert|birthday|christmas|graduation)\\b"),
            Pattern.compile("\\S+(?:\\s*사이즈)?(?:를|을|인|이신)?\\s*(?:입는|입으시는|신는|신으시는|쓰는)\\s+(?:" + PEOPLE + ")\\S*"),
            Pattern.compile("\\bfor (?:a |an |my |his |her )?(?:size )?[a-z0-9]+[- ](?:sized? )?(?:" + PERSON + ")\\b"),
            Pattern.compile("(?:" + PEOPLE + ")(?:이|가|은|는|께서)\\s+\\S+(?:\\s*사이즈)?(?:를|을)?\\s*(?:입|신)(?:는데|어요|거든|습니다|으세요|으시)\\S*"),
            Pattern.compile("\\S+(?:\\s*사이즈)?(?:인|이신)\\s+(?:" + PEOPLE + ")\\S*"));
    /** 앞의 말까지 함께 지울 자리: "흰 셔츠랑 입을", "검정 코트보다", "캐시미어 같은" */
    private static final Pattern BEFORE = Pattern.compile("\\S*(?:이랑|랑|와|과|하고|에|위에|안에|밑에|아래)\\s*(?:잘 |같이 |함께 )*(?:어울|매치|코디|받쳐|입을|입기|입고|입는|신을|맞는|맞춰|걸칠)[가-힣]*|\\S+보다(?=\\s|$)|\\S*(?:처럼|(?<=\\S)같은|\\s같은)(?=\\s|$)");
    private static final Pattern OWNED = Pattern.compile("(?:있는데|있고|있어서|있으니|있으니까|샀으니|샀으니까|샀는데|샀고|샀어요|샀습니다|산 적|입어 ?봤\\S*|주문했\\S*)\\s*$");

    private static final Pattern NOT = Pattern.compile("\\b(?:not (?:really )?(?:a fan of|into|keen on|fond of)|no more|not (?:looking for|searching for|after|interested in|have|get|see|wear|buy|pick|want|go for)(?! to\\b)|not|nothing|none|no|nor|without|except(?: for)?|avoid|hate|dislike|(?:tired|sick|bored|weary) (?:of|with)|fed up with|can't stand|enough(?: of)?|steer clear of|stay away from|anti|exclude|skip|hide|forget(?: about)?|ditch|no longer|remove|other than|anything but|instead of|rather than|allergic to|\\w+n'?t (?:want|like|need|wear|do|show(?: me)?)|(?:is|are|was|were)n'?t)(?=\\s|$)");
    private static final Pattern NOT_KO = Pattern.compile("((?:(?:첫|두|세|네)\\s+(?=번째))?\\S+(?:\\s+(?:건|거|것|색|계열|종류|거는|건은|사이즈)(?:은|는)?)?)\\s*(?:말고\\S*|말구\\S*|보단|보다는|빼고\\S*|빼\\S*|제외\\S*|싫\\S*|별로\\S*|아닌|아니고|아니라|대신에?|아니면 ?(?:돼|되|다(?=\\s|$)|다 |상관|뭐|뭘|괜찮|좋|아무)\\S*|됐고|됐어\\S*|안 ?좋아\\S*|피하\\S*|(?<!상관)없는|(?<!상관)없이|알레르기\\S*|알러지\\S*|안 ?(?:어울|땡|당|입|맞|끌|예쁘|이쁘)\\S*|못 ?입\\S*|그만\\S*|물렸\\S*|질렸\\S*|부담\\S*|꺼려\\S*|피해\\S*|사절\\S*|금지\\S*|노노|안 ?받\\S*|지겨\\S*|질려\\S*|(?:너무 )?(?:작아|작은데|작았|커서|컸)\\S*)(?=\\s|$)");
    private static final Pattern AFTER_NOT = Pattern.compile("([a-z-]+)(?: (?:colou?rs?|ones?|coats?|clothes|stuff|size))? (?:(?:isn't|aren't|is not|are not|doesn't|don't|does not|do not|won't|never)(?! (?:bad|necessary|required|essential|a must|available|important|matter|in stock|have|need|that bad|only))|looks? (?:bad|terrible|awful|horrible)|washes me|makes me look|is (?:too (?!expensive|pricey)|boring|not for|overdone|out\\b|a no))\\b(?: (?!in\\b|show|but|so\\b)[a-z']+){0,4}");
    /** 꼭 그것이 아니어도 된다는 말: 조건도 거절도 아니다 */
    private static final Pattern EITHER = Pattern.compile("\\b(?:doesn't|does not|don't|do not|needn't|need not|not) (?:necessarily|(?:(?:have|need) to )?(?:necessarily )?be)(?=\\s)"), EITHER_KO = Pattern.compile("(\\S+(?:\\s+(?:상품|제품|색|사이즈|거|것|건))?)\\s*(?:아니어도|아니여도|아니라도|안 ?(?:해도|이어도|여도))\\S*(?: ?(?:돼|되|괜찮|좋|상관)\\S*)?");
    private static final Pattern MEN = Pattern.compile("(?<![a-z'-])(?:men(?:'?s)?|man's|menswear|gentlemen(?:'s)?|male)(?![a-z'])|신사(?:용|복|화| ?의류)|맨즈|(?:남성|남자)(?!친구|답|스러|분|사람)"), WOMEN = Pattern.compile("(?<![a-z'-])(?:women(?:'?s)?|woman's|womenswear|female|ladies'?|ladieswear)(?![a-z'])|숙녀(?:용|복|화| ?의류)|우먼즈|(?:여성|여자)(?!친구|답|스러|분|사람)");
    /** 받을 사람: "for my dad", "아빠 선물", "여자친구가 입을" */
    private static final Pattern FOR = Pattern.compile("\\bfor (?:(him|her)|my ([a-z]+))(?![a-z'])|(남편|남친|남자 ?친구|아빠|아버지|오빠|아들|할아버지|아내|와이프|여친|여자 ?친구|엄마|어머니|언니|누나|딸|할머니)(?:께|한테|에게)?\\s*(?:생일 ?)?(?:선물|드릴|줄(?=\\s)|(?:이|가|께서)\\s*(?:입을|신을)|(?:거|것|꺼|옷)(?:로|를|을|요|이요)?(?=\\s|$))");
    private static final Pattern MINE = Pattern.compile("\\bfor (?:me|myself)\\b|\\bmy own\\b|(?:제|내) ?(?:옷|꺼|것|거)(?![가-힣]{2})|(?:제가|내가|저도|나도) ?(?:입|신|쓸)"), UNISEX = Pattern.compile("\\bunisex\\b|유니섹스|남녀 ?공용");
    private static final Pattern SALE = Pattern.compile("\\bon sale\\b|\\b(?:sale|discounted|marked[- ]down) (?:items?|products?|ones|only|pieces?)\\b|\\bdiscounted\\b|\\bmarked[- ]down\\b|(?:세일|할인) ?(?:상품|제품|품목|하는|된|되는|중인(?=\\s)|만(?=\\s|$)|인 것만)"), SALE_ASKED = Pattern.compile("\\b(?:is|are) (?:it|this|that|they|these|those)\\b|\\b(?:when|will|goes?|going)\\b.*\\bon sale\\b|언제");
    private static final Set<String> LINK = Set.of("a", "an", "the", "those", "these", "in", "any", "really", "or", "and", "of", "for", "me", "anything", "something", "ones", "one", "this", "that", "made", "with", "colour", "color", "size");

    private static final Pattern AMOUNT = Pattern.compile("(?<![a-z0-9.,])" + NUM);
    private static final Pattern MONEY = Pattern.compile("₩|원|won|krw|[0-9]\\s*(?:k|m|million|thousand)$");
    private static final Pattern NOT_PRICE = Pattern.compile("shipping|delivery|coupon|voucher|points?\\b|refund|deposit|\\boff\\b|배송|쿠폰|적립|포인트|환불|할인 ?(?:받|권)");
    private static final Pattern ANY_PRICE = Pattern.compile("상관 ?없|무관|상관 ?안|(?:doesn't|does not|don't|do not) (?:matter|care|mind(?! (?:paying|spending|going) (?:up to|as much as|under|around|about|at most)))|no (?:limit|budget)|any price|whatever|money is no object");
    private static final Pattern RANGE = Pattern.compile("(?:between |from )?(" + NUM + ")\\s*(?:to|and|-|–|~|부터|에서)\\s*(" + NUM + ")");
    private static final Pattern BELOW_BEFORE = Pattern.compile("\\b(?:under|below|less than|cheaper than|lower than)\\s*(?:about |around )?$"), CAP_BEFORE = Pattern.compile("(?:\\b(?:up to|within|at most|max(?:imum)?(?: of)?|limit(?: of| is)?|budget(?: is| of|:|'s)?(?: about| around)?|(?:stretch|go|up|bump|raise|increase|push|bring|move|extend)\\b(?: \\w+){0,3}? (?:up |as high as )?to|as high as)|(?:예산|budget|버젯)(?:은|는|이|을)?(?: 약| 한| 최대| 총)?|최대|맥스|맥시멈)\\s*$");
    private static final Pattern CAP_AFTER = Pattern.compile("^\\s*(?:으로|로|정도)?\\s*(?:이하|까지|이내|안쪽|안으로|안에서|내에서|한도|예산|맥스)|^\\s*budget\\b|^\\s*(?:or (?:less|under|below)|max\\b|maximum|at most|tops\\b)"), BELOW_AFTER = Pattern.compile("^\\s*(?:미만|아래|밑|언더|under\\b(?!\\s*₩?[0-9]))");
    private static final Pattern FLOOR_BEFORE = Pattern.compile("(?:\\b(?:over|above|more than|at least|from|starting(?: at| from)?|min(?:imum)?(?: of)?)|최소)\\s*$"), FLOOR_AFTER = Pattern.compile("^\\s*(?:이상|부터|초과|넘는|or (?:more|above|over)|and up|\\+)"), BAND = Pattern.compile("^\\s*대(?=\\s|$|의|로|에|인|이|면|\\p{Punct})");

    private static final Pattern LETTER = Pattern.compile("(?<![a-z0-9'’&./-])(?<!(?<![0-9,])[0-9]{1,3} )(xs|s|m|l|xl|xxl|2xl)(?![a-z0-9'’&-])(?!\\.[a-z])");
    private static final Pattern SIZE_WORD = Pattern.compile("(?:\\b(?:in|size|wears?|i'm|i am)\\s+(?:an? )?(?:size )?|^(?:an? )?)(extra[- ]extra[- ]large|xx-large|extra[- ]small|x-small|extra[- ]large|x-large|small|medium|large)(?=$|\\s+(?:please|size|sized|or|and)\\b|\\s*[,/])"), SIZE_KO = Pattern.compile("(투엑스라지|엑스라지|엑스스몰|스몰|미디엄|미듐|라지)(?=$|\\s*사이즈|\\s|로|으로|이요|요|이에요|예요)");
    /** 글자가 사이즈가 아니라 등급인 말 */
    private static final Pattern GRADE = Pattern.compile("등급|학점|[a-z] ?급(?![가-힣])|[a-z]급|\\b(?:grade|tier|rank|class)\\b(?!.*\\bsize\\b)");
    private static final Pattern FREE = Pattern.compile("\\b(?:free|one)[- ]size\\b|프리 ?사이즈"), WAIST = Pattern.compile("(?:\\bw|\\bwaist(?: size)?\\s*|허리(?:는|가)?\\s*)([2-4][0-9])(?![0-9,.])|(?<![0-9,.])([2-4][0-9])\\s*(?:인치|inch(?:es)?\\b|waist\\b)"), NUMBERED = Pattern.compile("(?:\\bsize|사이즈)\\s*(2[4-9]|3[0-9]|4[0-4])(?![0-9,.])|(?<![0-9,.])(2[4-9]|3[0-9]|4[0-4])\\s*사이즈"), BARE_SHOE = Pattern.compile("(?<![0-9,.])(2[0-9][05])(?![0-9,.])(?!\\s*(?:원|won|krw|개|명|만|k\\b))"), SHOE = Pattern.compile("\\bs(2[0-9][05])\\b|(?<![0-9,.])(2[0-9][05])\\s*(?:mm\\b|미리|사이즈|신어|신는)|(?:\\bsize|사이즈)\\s*(2[0-9][05])(?![0-9,.])"), OTHER_SIZE = Pattern.compile("\\b(?:us|uk|eu|it|fr)\\s*[0-9]{1,2}(?:\\.5)?\\b|\\bsize [0-9]{1,2}(?:\\.5)?\\b(?![0-9,])");

    /** "코트에서 재킷으로 바꿔", "change black to navy": 앞의 것은 거두는 값이다 */
    private static final Pattern FROM_TO = Pattern.compile("(\\S+)에서(?=\\s+\\S+로\\s*(?:바꿔|바꾸|변경|교체))|\\b(?:switch|change|swap)(?: from)? (?:the |my |a |an )?([a-z]+(?: [a-z]+)?) (?:to|for|with)(?=\\s)");

    /** 거르지 못하는 조건 → 화면에 적을 이름 */
    private static final Map<String, Pattern> UNSUPPORTED = new LinkedHashMap<>();
    static {
        UNSUPPORTED.put("Fit", Pattern.compile("\\b(?:slim|loose|oversized?|relaxed|skinny|baggy|boxy|tailored|cropped|wide[- ]leg|straight[- ]leg)\\b|오버 ?핏|오버 ?사이즈|슬림 ?핏|루즈 ?핏|와이드|크롭|세미 ?오버"));
        UNSUPPORTED.put("Pattern", Pattern.compile("\\b(?:striped?|stripes|plaid|checked|checkered|tartan|floral|polka[- ]dots?|houndstooth|herringbone|solid colou?r|patterned|logo-?less)\\b|줄무늬|스트라이프|체크 ?무늬|체크 ?패턴|꽃무늬|플로럴|도트|무지(?=\\s|로|$)|무늬"));
        UNSUPPORTED.put("Length", Pattern.compile("\\b(?:knee[- ]length|ankle[- ]length|full[- ]length|midi|maxi|mini|long[- ]sleeved?|short[- ]sleeved?|sleeveless)\\b|긴팔|민소매|롱 ?기장|숏 ?기장|무릎 ?길이"));
        UNSUPPORTED.put("Water resistance", Pattern.compile("\\b(?:waterproof|water[- ]resistant)\\b|방수"));
        UNSUPPORTED.put("Wind resistance", Pattern.compile("\\bwindproof\\b|방풍"));
        UNSUPPORTED.put("Machine washing", Pattern.compile("\\bmachine[- ]washable\\b|물세탁|세탁기"));
        UNSUPPORTED.put("Reversible design", Pattern.compile("\\breversible\\b|양면"));
        UNSUPPORTED.put("Packable design", Pattern.compile("\\bpackable\\b"));
        UNSUPPORTED.put("Breathability", Pattern.compile("\\bbreathable\\b"));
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

    // ---- 색과 한 글자 사이즈는 다른 말의 일부일 수 있다("Orange County", "보라카이", "S급"). 옷의 조건으로 쓴 자리일 때만 또렷하다

    private static final Pattern KO_TAIL = Pattern.compile("(?:색|색상|컬러|계열|톤|빛)?(?:으로|로|은|는|이|을|를|도|만|나|이나|이랑|랑|요|이요|이에요|예요|이예요|입니다|이고|이고요|이면|면|이면은|인|인데|이든|든|의|한|으로요|로요|으로만|로만|쪽|쪽으로|이라면|라면|이면서|가)?");
    private static final Pattern KO_STOP = Pattern.compile(".*(?:을|를|에|에서|러|때|갈|할|볼|마실|먹을|는|은|이|가|의|씨|님|한테|에게|고|서)");
    private static final Pattern KO_NEXT = Pattern.compile("(?:앤|있|남(?:아|았|은|는)|재고|찾|보|추천|좋|중|위주|계열|톤|색|컬러|사이즈|되|정도|쪽|주세|줘|부탁|원하|원해|선호|사고|입|신|아니|그리고|또는|혹은|이하|한|하나|요|네|같|괜찮|어울|구해|구합|필요|부터|사려|살|고르|골라|둘|없|품절|다른|더|만|제품|상품|걸|거|것|건|옷|여름|겨울|봄|가을|옵션|버전|말|대신|₩|[0-9]).*");
    private static final Pattern EN_NEXT = Pattern.compile("[&/+].*|with|that|which|if|shade|tone|toned|version|pair|option|options|preferably|ideally|but|size|sized|as|by|everything|clothes|clothing|outfit|because|since|when|not|without|has|have|looks?|suits?|works?|goes|too|again|today|here|thx|next|so|any|coloured|colored|both|either|there|got|under|up|less|style|styles|[₩0-9].*");
    private static final Pattern EN_BEFORE = Pattern.compile("[&/+]|dark|light|deep|bright|pale|off|plain|solid|classic|jet|all|mostly|nice|new|long|short|simple|basic|formal|casual|warm|good|maybe|perhaps|prefer|preferably|ideally|with|as|bit|got|have|has|different|other|another|cheap|cheaper|cute|elegant|same|very|really|definitely|pure|matte|soft|favou?rite|wearing|wear|buy|need|either|both|not|but|than|pair|pairs|real|genuine|fine|heavy|thick|thin|light");

    /** 색이기보다 물건이나 먹을 것의 이름일 때가 많은 말. 색이라는 표시가 있어야 한다 */
    private static final Pattern THING = Pattern.compile("wine|cream|olive|mint|chocolate|orange|gold|sand|camel|oatmeal|sage|와인|크림|올리브|민트|오렌지|골드|카멜|오트밀|머스터드");
    /** 분류의 이름은 아니지만 옷을 가리키는 말 */
    private static final Pattern GARMENT = Pattern.compile("tops?|bags?|suits?|polos?|boots?|bottoms?|socks|leggings|gloves|(?:코트|니트|재킷|자켓|점퍼|패딩|셔츠|티셔츠|바지|팬츠|스커트|치마|원피스|스웨터|카디건|가디건|머플러|스카프|모자|티|슈트|수트|정장|가방|백|양말|폴로|부츠|레깅스|상의|하의|장갑)(?:를|을|는|은|이|가|로|으로|요|이요|도)?");

    /**
     * 상품 이야기가 아닌 문장인가("저 블랙야크 다녀요. 니트 보여주세요"의 앞 문장). 다른 문장이 상품을 말하고, 이 문장에는 상품도 색·소재·사이즈라는 말도 없이 모르는 말이 있다.
     * 그런 문장의 색, 소재, 글자는 이름의 일부일 수 있어 넣지 않는다. 모델이 넣었으면 그대로 둔다
     */
    private boolean aside(String c) {
        if (garment(c) || c.matches(".*(?:색|컬러|소재|재질|사이즈|colou?r|material|fabric|\\bsize).*") || clean.stream().noneMatch(o -> o != c && garment(o))) return false;
        int unknown = 0;
        for (String w : c.split("[\\s,.()\"/]+")) if (!w.isEmpty() && !value(w) && !asks(w) && !EN_NEXT.matcher(w).matches() && !EN_BEFORE.matcher(w).matches() && !KO_NEXT.matcher(w).matches() && !w.matches("was|were|we|he|she|they|than|if|so|when|really|very|제가|저|제|나|내|난|전|저는|나는|이번엔|이번에|되도록|가능하면|꼭|진짜|정말")) unknown++;
        return unknown >= (c.matches(".*[가-힣].*") ? 1 : 2);
    }

    private boolean garment(String c) { return !words(c).isEmpty() || java.util.Arrays.stream(c.split("[\\s,.]+")).anyMatch(w -> GARMENT.matcher(w).matches()); }

    private boolean asks(String w) { return Said.ASKING.matcher(w).matches() || w.matches(Said.KOREAN_ASKING); }

    /** c의 from~to에 있는 낱말이 옷의 조건으로 쓰였는가. 확실하지 않으면 거짓 */
    private boolean used(String c, int from, int to, boolean letter) {
        int a = from, b = to;
        while (a > 0 && !cutAt(c.charAt(a - 1))) a--;
        while (b < c.length() && !cutAt(c.charAt(b))) b++;
        String head = c.substring(a, from), tail = c.substring(to, b).replaceAll("^[)\\]\"']+|[)\\]\"']+$", ""), word = c.substring(from, to);
        boolean ko = word.matches(".*[가-힣].*") || tail.matches(".*[가-힣].*");
        if (named.contains(word) || before(c, a).equals("in") && THING.matcher(word).matches() && aside(c) || !before(c, a).equals("in") && aside(c)) return false;
        if (!head.isEmpty() && !value(head) && !head.matches(".*(?:이하|미만|이상|까지|원|원대|안쪽|이내)") && !head.matches("[(\\[\"'/-]*|.*[/-]|연|진|다크|딥|라이트|올|쿨|웜|애쉬|오프|톤")) return false;
        if (ko && !KO_TAIL.matcher(tail).matches() && !(value(tail) && !THING.matcher(tail).lookingAt())) return false;
        if (!ko && !tail.isEmpty() && !tail.matches("[-/].*|ish|er|'s")) return false;
        if (word.equals("보라") && !tail.matches("색.*|로.*|컬러.*|계열.*|빛.*") && !near(c, b)) return false;
        if (Pattern.compile("\\b(?:name|surname|call me|named|called)\\b|이름|성함|성은 |성이 |라고 ?(?:해|합|불)").matcher(c).find() && !garment(c)) return false;
        if (before(c, a).matches("mr|mrs|ms|miss|dr|prof|mister|professor|surname") || after(c, b).matches("family|residence|씨|님|양|군|선생님?|대리|과장|팀장|부장")) return false;
        if (STAGE.matcher(c).find() && stage(c, b)) return false;
        if (ko && !tail.isEmpty() && value(tail) && Said.COLORS.values().stream().anyMatch(p -> p.matcher(tail).lookingAt()) && STAGE.matcher(c).find()) return false;
        String next = after(c, b), before = before(c, a);
        if (THING.matcher(word).matches()) return tail.matches("(?:색|컬러|빛|으로|로|이요|요).*") || next.matches("색.*|컬러.*|colou?r.*|shade|tone") || near(c, b) || asks(next) || (next.isEmpty() || before.equals("in") && EN_NEXT.matcher(next).matches()) && (before.isEmpty() || before.matches("in|or|and|이나|또는|/") || !words(before).isEmpty());
        if (ko || next.matches("[가-힣].*")) {
            if (!letter && ko && !tail.isEmpty()) return true;
            return next.isEmpty() || GARMENT.matcher(next).matches() || KO_NEXT.matcher(next).matches() && !next.matches("사(?:이다|탕|람).*|등급.*") || value(next) && !THING.matcher(next).lookingAt() || asks(next) || near(c, b);
        }
        if (near(c, b)) return true;
        boolean ends = next.isEmpty() || asks(next) || EN_NEXT.matcher(next).matches() || GARMENT.matcher(next).matches() || value(next) && !THING.matcher(next).matches();
        return ends && (before.isEmpty() || asks(before) || EN_BEFORE.matcher(before).matches() || value(before) || before.matches(".*[0-9가-힣].*"));
    }

    private static final Pattern STAGE = Pattern.compile("\\b(?:concerts?|bands?|tour|albums?|songs?|singers?|fans?|gig|musical|movie|film)\\b|콘서트|가수|밴드|노래|앨범|팬(?!츠)|공연|멤버|뮤지컬|영화|블랙핑크");

    /** 바로 뒤 몇 낱말 안에 공연이나 가수의 말이 있다 */
    private static boolean stage(String c, int at) {
        String[] ws = c.substring(at).strip().split("\\s+");
        for (int i = 0; i < Math.min(3, ws.length); i++) if (STAGE.matcher(ws[i]).find()) return true;
        return false;
    }

    private static boolean cutAt(char ch) { return Character.isWhitespace(ch) || ch == ',' || ch == '.' || ch == '(' || ch == ')'; }

    /** 바로 뒤나 몇 낱말 뒤에 상품의 말이 있다: "black slim wool coat", "네이비 더블 롱 코트" */
    private boolean near(String c, int at) {
        String[] ws = c.substring(at).split("(?=,)|\\s+");
        int n = 0;
        for (String w : ws) {
            if (w.isEmpty()) continue;
            if (w.startsWith(",") || ++n > 4) return false;
            if (!Materials.claims(w).isEmpty() || !words(w).isEmpty()) return true;
            if (w.matches("[가-힣].*") ? KO_STOP.matcher(w).matches() : w.matches("at|to|in|on|for|by|from|is|was|and|or|with|of|the|a|an|party|tour|concert|show|event|day|'.*")) return false;
        }
        return false;
    }

    private static String after(String c, int at) { Matcher m = Pattern.compile("^\\s+([^\\s,]+)").matcher(c.substring(at)); return m.find() ? m.group(1).replaceAll("[.)\"']+$", "") : ""; }

    private static String before(String c, int at) { Matcher m = Pattern.compile("([^\\s,]+)\\s+$").matcher(c.substring(0, at)); return m.find() ? m.group(1) : ""; }

    /** 사람이나 곳의 이름으로 쓴 색: 문장 가운데의 대문자가 색도 상품도 아닌 대문자 낱말과 붙어 있다 */
    private static final Pattern CAPITALS = Pattern.compile("(?:\\b(?:Mr|Mrs|Ms|Miss|Dr)\\.? )?\\b[A-Z][a-z']+(?: [A-Z][a-z']+)*");

    private Set<String> names(String original) {
        Set<String> out = new HashSet<>();
        for (MatchResult m : CAPITALS.matcher(original).results().toList()) {
            String[] ws = m.group().split("[ .]+");
            boolean start = original.substring(0, m.start()).strip().matches("|.*[.!?\\n]");
            for (int i = 0; i < ws.length; i++) {
                String w = ws[i].toLowerCase(java.util.Locale.ROOT).replaceAll("'s$", "");
                if (Said.COLORS.values().stream().noneMatch(p -> p.matcher(w).matches()) && !Materials.isName(w) && Said.SIZES.values().stream().noneMatch(p -> p.matcher(w).matches())) continue;
                boolean by = i > 0 && i == ws.length - 1 && ws[i - 1].equalsIgnoreCase("I'm");
                for (int j = Math.max(0, i - 1); j <= Math.min(ws.length - 1, i + 1); j++) if (j != i && !(start && j == 0) && !value(ws[j].toLowerCase(java.util.Locale.ROOT)) && !asks(ws[j].toLowerCase(java.util.Locale.ROOT))) by = true;
                if (ws.length == 1 && original.substring(0, m.start()).toLowerCase(java.util.Locale.ROOT).matches("(?s).*\\b(?:name is|named|called|friend|sister|brother|daughter|son|wife|husband|i'm|i am|this is|call me|it's|surname(?: is)?|last name(?: is)?|by)\\s+")) by = true;
                if (by) out.add(w);
            }
        }
        return out;
    }

    // ---- 조건을 빼 달라는 말 (조건철회-1 A): 또렷하면 바로 빼고, 묻는 말이나 뜻이 갈리는 말이면 단추로 묻고, 남의 말과 부정문은 읽지 않는다

    private static final Map<Kind, String> NOUNS = new EnumMap<>(Map.of(Kind.MAX_PRICE, "가격대?|예산|금액|prices?|budget", Kind.SIZE, "사이즈|치수|sizes?|sizing", Kind.COLOR, "색상|색깔|색|컬러|colou?rs?", Kind.MATERIAL, "소재|재질|원단|materials?|fabrics?", Kind.GENDER, "성별|genders?", Kind.ON_SALE, "세일|할인|sales?|discounts?", Kind.CATEGORY, "종류|카테고리|분류|category|categories|types?"));
    private static final String KO_CLEAR = "상관 ?(?:없|안)|무관|아무거나|신경 ?(?:안|쓰지 ?않)|빼 ?(?:줘|주|줄|달|도|버|자|볼|고 ?(?:다시 |그냥 |좀 )?(?:찾|보여|검색|골라|추천))|제외 ?(?:해|하고 ?(?:다시 )?(?:찾|보여|검색))|없애|지워|풀어|취소|해제|안 ?중요|중요하지 ?않|필요 ?없|안 ?(?:봐|볼|보)|안 ?따|아무래도|넘어가|무시|삭제|빼면 ?(?:돼|됩|좋겠)|됐어요|제한 ?없|꺼 ?(?:줘|주|도)|끄|(?:다|전부|모두|뭐든) ?(?:괜찮|좋|돼|상관)",
            EN_CLEAR = "doesn't (?:really )?matter|does not matter|don't matter|isn't (?:important|an issue|a problem|a concern)|is not (?:important|an issue|a problem)|(?:no longer|never) matters?|isn't (?:a factor|a big deal|relevant)|(?:is|are) (?:flexible|irrelevant|not a factor|no concern|unimportant|not important|no object|no issue|no problem|negotiable)|no object";
    private static final Pattern QUOTED = Pattern.compile("(?:없|괜찮|좋|된|한|란|래|댄|달|않는|안 ?한)(?:대|댔|다고|다는데|다던|다네|래|랬|라고|라는데|라던)\\S*|(?:이|)라(?:고|는|던)(?=\\s|$)|\\b(?:says?|(?<!\\bi )(?<!i just )said|(?<!\\bi )(?<!i just )told|(?<!you )tells?|thinks?|thought|claims?|according to|asked)\\b");
    private static final Pattern KEPT = Pattern.compile("(?:빼|없애|지우|풀|취소하|제외하|해제하)지 ?(?:마|말|않)|빼면 ?안|상관 ?있|(?:없|않)(?:은|는|던) ?(?:건|게|것)\\S* ?(?:아니|아닙)|\\b(?:don't|do not|never|can't|cannot|shouldn't) (?:remove|drop|ignore|forget|lose|clear|cancel|change|touch)\\b|\\bnot (?:that|saying|true)\\b|\\bkeep\\b|그대로");
    private static final Pattern IF = Pattern.compile("(?:빼|없으|없애|지우|풀|없다|않으|제외하|상관없으|해제하|취소하)면(?! ?(?:돼|됩|좋겠))|\\bif\\b|\\bsuppose\\b|\\bwould (?:there|it|that|we|i)\\b|\\bwere (?:gone|dropped|removed)\\b|\\bhow many\\b|\\bwhat (?:happens|about)\\b|몇 ?(?:개|벌|가지)|얼마나"), PLEASE = Pattern.compile("줄래|줄 수|주실|주시겠|주세|줘|\\b(?:can|could|would|will) you\\b|\\bplease\\b|\\blet's\\b");

    private final Map<Kind, Integer> free = new EnumMap<>(Kind.class);
    private static final Pattern NOUN = Pattern.compile(String.join("|", NOUNS.values()));

    /** 0 아니다, 1 묻는다, 2 또렷하다 */
    private int free(Kind k) { return free.computeIfAbsent(k, this::level); }

    private static final String ANY_NOUN = NOUNS.values().stream().reduce((x, y) -> x + "|" + y).orElse(""), SUFFIX = "(?:\\s*(?:조건|제한|필터|한도|filters?|limits?|conditions?))?";
    /** "가격이랑 사이즈", "price, size and color" */
    private static final Pattern LIST = Pattern.compile("(?<![a-z가-힣])(?:the |my |either |both )?(?:" + ANY_NOUN + ")" + SUFFIX + "(?:\\s*(?:이랑|랑|하고|과|와|도|이나|나|,|/|&|\\band\\b|\\bor\\b|\\bnor\\b|그리고|또)+\\s*(?:the |my )?(?:" + ANY_NOUN + ")" + SUFFIX + ")+(?![a-z])");
    private static final Map<Kind, Pattern> CLEAR = new java.util.concurrent.ConcurrentHashMap<>(), LOOSE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Pattern TURN = Pattern.compile("상관|안 |않|못 |없이|빼|말고|바꾸|바꿔|그만|포기|양보|괜찮|넓|\\b(?:\\w+n't|not|no longer|never mind|change|changed|flexible|open|optional|whatever|either|remove|drop|without|give up|compromise)\\b");
    private static final Pattern VAGUE = Pattern.compile("(?:조건|필터|filters?|conditions?|restrictions?)\\S*\\s*(?:을|를|은|는)?\\s*(?:다|전부|모두|좀|하나|하나만|몇 개|몇개)?\\s*(?:빼|없애|지워|풀|초기화|줄여|줄이|완화|느슨|넓)|\\b(?:remove|clear|reset|drop|relax|loosen|ease|lose|fewer|widen|broaden|lift)\\b(?: \\w+){0,3}? (?:filters?|conditions?|restrictions?|requirements?|search)\\b|\\b(?:loosen|widen|broaden|relax) (?:it|this|that|things)\\b|\\b(?:too|less|not so) (?:strict|narrow|picky|specific)\\b|(?:넓게|느슨하게|폭넓게|널널하게)|하나만? (?:빼|풀|없애)|(?:그거|그건|그것|저거|이거|그 ?조건|이 ?조건)(?:은|는|을|를|도)? ?(?:빼|없애|지워|풀어|취소)|\\b(?:remove|drop|forget|lose|ignore|scrap|take) (?:that|it|this|one|one of (?:them|those|these))(?: off| out)?(?=\\s*$|\\s+(?:please|filter|one|condition)|\\s*,)|너무 (?:까다|좁)|잊어|처음부터|새로 시작|리셋|초기화|\\bstart (?:over|fresh|again)\\b|\\b(?:forget|scratch|ignore|disregard|never mind|drop|cancel)(?: about)? (?:everything|all|anything|whatever)\\b|\\b(?:forget|scratch|ignore|disregard|never mind)(?: about)? (?:what|the things?|the stuff) (?:i|we)(?:'ve)? (?:just )?(?:said|told|asked|mentioned|wrote|typed)\\b|\\bfrom scratch\\b|\\bclean slate\\b|\\bwipe (?:it|everything|all)\\b|\\breset\\b");

    private static Pattern clear(Kind k) {
        return CLEAR.computeIfAbsent(k, x -> {
            String n = noun(x), ko = "(?:" + n + ")(?:은|는|이|가|을|를|도|이야|야|에|대로)?(?:\\s*(?:조건|제한|필터|한도))?(?:은|는|이|가|을|를|도)?\\s*(?:[가-힣a-z0-9]{1,4}\\s){0,1}", en = "\\b(?:" + n + ")\\b";
            return Pattern.compile(ko + "(?:" + KO_CLEAR + "|빼고(?=\\s*(?:" + ANY_NOUN + "))|없이(?=\\s*(?:다시 |그냥 )?(?:찾|보여|검색|골라|추천)))\\S*|(?:아무|어떤|무슨) ?(?:" + n + ")(?:이나|나|이든|든|이라도|라도|도)\\S*|" + en + "(?: \\w+){0,2}? (?:" + EN_CLEAR + ")|\\b(?:any|whatever|no matter the|regardless of(?: the)?|(?:open|flexible) (?:to|on|with|about)(?: any| the)?|don't need (?:a|any|the)|no longer need (?:a|any|the)|without (?:a|any|the)|doesn't matter what|don't care what) (?:" + n + ")\\b(?: (?:limit|filter|cap|range))?" + (x == Kind.SIZE ? "(?!\\s+(?:xs|s|m|l|xl|xxl|small|medium|large|[0-9]))" : "")
                    + "|\\b(?:forget|remove|drop|ignore|lose|clear|cancel|scrap|lift|skip|ditch|disregard|delete|take (?:off|out|away)|get rid of|leave out|turn off|never ?mind|don't (?:worry|care|mind)|do not (?:care|mind|worry))(?: (?:what|everything) i said)?(?: about)?(?: what)?(?: the| my| that| any| this)? (?:\\w+ )?" + en + "(?: (?:filter|limit|cap|range|condition|restriction))?|\\b(?:take|turn|leave) (?:the |my |that )?" + en + "(?: (?:filter|limit|cap|range|condition))? (?:off|out|away)\\b|\\bno (?:" + n + ")(?: (?:limit|cap|restrictions?|preference|filter|range))\\b"
                    + (x == Kind.MAX_PRICE ? "|\\bmoney is no object\\b|\\bdon't care (?:about )?how much\\b|\\bhowever much\\b|\\bwhatever it costs\\b" : ""));
        });
    }

    private static Pattern loose(Kind k) {
        return LOOSE.computeIfAbsent(k, x -> Pattern.compile("(?:" + noun(x) + ")(?:은|는|이|가|을|를|도)?(?:\\s*(?:조건|제한|필터|한도))?(?:은|는|이|가|을|를|도)?\\s*(?:빼|제외|없이|됐|그만|넓|풀|느슨)|\\bwithout (?:" + noun(x) + ")\\b" + (x == Kind.MAX_PRICE ? "|비싸도 (?:돼|되|괜찮|좋|상관)|얼마든|얼마여도" : "")));
    }

    private static String noun(Kind k) { return NOUNS.get(k.price() ? Kind.MAX_PRICE : k); }

    private int level(Kind kind) {
        Kind k = kind.price() ? Kind.MAX_PRICE : kind;
        Pattern mine = Pattern.compile("(?:" + noun(k) + ")");
        int level = 0;
        // "price, size and color don't matter"의 쉼표에서 끊지 않는다
        String t = LIST.matcher(full).replaceAll(m -> java.util.regex.Matcher.quoteReplacement(mine.matcher(m.group()).results().map(MatchResult::group).findFirst().orElse(m.group().replace(",", " "))));
        for (String c : sentences(t)) {
            if (KEPT.matcher(c).find() || QUOTED.matcher(c).find()) continue;
            boolean clear = clear(k).matcher(c).find(), loose = loose(k).matcher(c).find() || !NOUN.matcher(c).find() && VAGUE.matcher(c).find() && NAMED_ANY.matcher(c).results().noneMatch(m -> java.util.Arrays.stream(m.group().split("\\s+")).anyMatch(this::value));
            if (clear && !asked(c)) return 2;
            if (clear || loose || mine.matcher(c).find() && TURN.matcher(c).find()) level = 1;   // 그 종류를 말하며 바꾸거나 거두려는 듯한데 읽지 못했다
        }
        return level;
    }

    /** 묻거나 가정하는 문장인가. "빼면 어때?"와 "빼 줘"가 확실히 갈리지 않으면 묻는 것으로 본다 */
    private static boolean asked(String c) { return IF.matcher(c).find() || c.contains("?") && !(PLEASE.matcher(c).find() && !TELL.matcher(c).find()); }

    private static final Pattern TELL = Pattern.compile("\\b(?:tell|know|let me know|happen|would there|are there|is there|how|what|which|more if)\\b|알려|어때|어떨|어떻|있을까|될까|궁금");

    /** 고객이 직접 시킨 문장들. 남의 말, 부정문, 물음은 뺀다 */
    private String orders() {
        StringBuilder b = new StringBuilder();
        for (String c : sentences(full)) if (!QUOTED.matcher(c).find() && !KEPT.matcher(c).find() && !asked(c)) b.append(c).append(" ; ");
        return b.toString();
    }

    private static String[] sentences(String t) { return t.replaceAll("\\?+", " ? ;").split("[!;\\n]+|[.](?=\\s|$)|,(?=\\s)|\\bbut\\b|(?<=는데|은데|인데|한데|지만)\\s"); }

    private boolean restated(Kind k) { return k.name().contains("PRICE") ? !values(Kind.MAX_PRICE).isEmpty() || !values(Kind.PRICE_BELOW).isEmpty() || !values(Kind.MIN_PRICE).isEmpty() || !unclear(Kind.MAX_PRICE).isEmpty() : !values(k).isEmpty(); }

    private boolean named(String t, Kind k, String v) { return !KEPT.matcher(t).find() && NAMED_ANY.matcher(t).results().anyMatch(m -> said.has(m.group(), k, v)); }

    private static final Pattern NAMED_ANY = Pattern.compile("\\S+(?:\\s?색)?\\s?(?:조건|필터|요구|요건|제한)\\S*\\s*(?:빼|없|풀|끄|꺼)|\\b(?:drop|remove|lose|without|lift|skip|ignore|forget|take off|turn off|relax)(?: the| my| that)? [a-z0-9,₩' -]{1,30}? (?:filter|limit|cap|requirement|condition|restriction|preference)\\b|\\b[a-z]+ (?:filter|requirement|condition|restriction) (?:were|was|is|can|off|gone)\\b");
    private static final Pattern NAMED = Pattern.compile("((?:[0-9]?x{0,2}[sml]|xs|[a-z]?[0-9]{2,3}|프리|스몰|미디엄|미듐|라지|엑스라지|투엑스라지|엑스스몰)\\s?(?:사이즈|치수)|(?:울|양모|면|코튼|실크|캐시미어|린넨|리넨|모헤어|알파카|가죽|스웨이드|나일론|폴리에스터)\\s?(?:소재|재질)|\\S*[0-9]\\S*\\s?(?:가격|예산|금액)|\\S+(?:\\s?(?:색상|색깔|색|컬러))?)\\s?(?:조건|필터|요구|요건|제한|옵션)(?:은|는|이|가|을|를|도)?\\s*(?:이제 |그냥 |좀 )?(?:" + KO_CLEAR + "|빼고)|\\b(?:forget|remove|drop|ignore|lose|clear|cancel|scrap|lift|skip|ditch|disregard|delete|get rid of|take (?:off|away|out)|(?:turn|switch) off|undo|kill|don't need|no longer need)(?: about)?(?: the| my| that| any| a)? ([a-z0-9,₩' -]{1,30}?) (?:filter|limit|cap|requirement|condition|restriction|preference|criteri(?:a|on)|constraint|part)\\b|(?:^|[;,.]\\s*|\\b(?:the|my|that) )([a-z0-9,₩' -]{1,30}?) (?:filter|limit|cap|requirement|condition|restriction|preference|constraint) (?:can|should|has to|needs to|must) (?:go|come off|be (?:removed|dropped|lifted))\\b");
    private static final Pattern ANY_GENDER = Pattern.compile("남녀 ?(?:상관|구분|무관|안 ?가리|다|모두)|(?:남성|여성|남자|여자)(?:용|것|거|옷)?도 ?(?:괜찮|좋|돼|되|상관|보여|같이)|\\b(?:either|any) (?:gender|sex)\\b|\\bboth men'?s? and women'?s?\\b|\\b(?:men|women)'?s? (?:is|are|ones|stuff|clothes)? ?(?:is |are )?(?:fine|ok|okay|good) too\\b|\\bmen'?s? or women'?s?,? (?:doesn't matter|either|whatever|is fine)");
    private static final Pattern FULL_PRICE = Pattern.compile("\\bsale or not\\b|세일이든 ?아니든|(?:세일|할인) ?여부|(?:정가|신상)(?: ?(?:상품|제품|품목|옷|거|것|건))?(?:도|여도|라도|이어도|이라도)|(?:세일|할인) ?(?:상품|하는 ?거|품목|제품|것)?(?:만)? ?(?:말고도|아닌 ?것도|아닌 ?거도|안 ?하는 ?것도|안 ?하는 ?거도|이? ?아니어도)|\\b(?:full|regular)[- ]price(?:d)?(?: \\w+)? (?:is|are|items? (?:is|are)) (?:fine|ok|okay|good)|\\bnot (?:just|only) (?:sale|discounted|on sale)|\\binclude (?:full|regular)[- ]price");

    /** 또렷이 빼 달라고 한 값들. now는 지금 그 종류의 조건. 새 값을 함께 말했으면 빼는 것이 아니라 바꾸는 것이다 */
    public List<String> removed(Kind k, List<String> now) {
        if (now.isEmpty() || restated(k)) return List.of();
        if (free(k) == 2) return now;
        String told = orders();
        if (k == Kind.GENDER && ANY_GENDER.matcher(told).find() || k == Kind.ON_SALE && FULL_PRICE.matcher(told).find()) return now;
        List<String> named = NAMED.matcher(Amounts.spelledOut(told).replaceAll("(?<=[0-9])\\s*(?:원|won)", "원").replaceAll("\\s+", " ")).results().filter(m -> !m.group().contains("지 ")).map(m -> m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3)).toList();   // "검정 조건은 빼 주세요", "drop the black filter"
        List<String> of = now.stream().filter(v -> named.stream().anyMatch(d -> said.has(d, k, v))).toList();
        if (!of.isEmpty()) return of;
        return now.stream().filter(v -> either.stream().anyMatch(d -> said.has(d, k, v) && !QUOTED.matcher(d).find()) && !QUOTED.matcher(full).find() && java.util.Arrays.stream(sentences(full)).noneMatch(c -> asked(c) && said.has(c, k, v))).toList();   // "검정 아니어도 돼요"
    }

    /** 빼 달라는 것인지 뜻이 갈린다. 넣거나 빼지 않고 묻는다 */
    public boolean takesBack(Kind k, List<String> now) {
        return !now.isEmpty() && !restated(k) && (free(k) > 0 || now.stream().anyMatch(v -> denied(k, v) && !(k == Kind.ON_SALE && FULL_PRICE.matcher(full).find()) || either.stream().anyMatch(d -> said.has(d, k, v)) || named(full, k, v)) && !QUOTED.matcher(full).find()
                || k == Kind.ON_SALE && FULL_PRICE.matcher(full).find() && !QUOTED.matcher(full).find() && !KEPT.matcher(full).find());
    }

    /** 앞의 값을 거두며 새 값을 말했다: "검정 빼고 네이비로", "forget navy, black please". 다른 종류를 빼며 이 종류를 바꾸는 말과, 또렷한 새 예산도 */
    public boolean replaces(Kind k, SearchState s, List<String> to) {
        if (to.isEmpty() || !values(k).equals(to)) return false;
        List<String> now = s.values(k);
        if (k == Kind.GENDER || k.price() && !NEVER.matcher(full.replaceAll("\\b\\w*(?:n't|not|never)\\b(?: \\w+){0,4}? (?:more than|over|above|exceed)", " ")).find()) return true;
        if (now.isEmpty()) return false;
        if (free(k) > 0 || now.stream().allMatch(v -> Stream.concat(denied.stream(), either.stream()).anyMatch(d -> said.has(d, k, v)) && !values(k).contains(v))) return true;
        String rest = full;
        for (Kind o : NOUNS.keySet()) if (o != k && free(o) == 2) rest = clear(o).matcher(rest).replaceAll(" , ");
        if (rest.equals(full)) return false;
        Said left = said.about(rest.replaceAll("^\\s*(?:그리고|하고|and)\\b|(?<=,)\\s*(?:고|요|and|then)(?=\\s)", " "));
        return to.stream().allMatch(v -> left.wants(k, v));
    }

    private static final Pattern NEVER = Pattern.compile("\\b(?:never|not|won't|can't|cannot|couldn't)\\b|못 ?(?:써|쓰|올)");

    /** 이번 말에서 싫다고 한 값. 다음 말에서도 모델이 되살리지 못하게 기억한다 */
    public List<String> refused(Kind k) {
        if (k != Kind.COLOR && k != Kind.MATERIAL && k != Kind.SIZE) return List.of();
        return in(k, denied).stream().filter(v -> denied(k, v) && k.accepts(v)).toList();
    }

    /** 고객이 이번에 이 값을 말했다 */
    public boolean told(Kind k, List<String> to) { return to.stream().allMatch(v -> values(k).contains(v) || unclear(k).contains(v)) || values(k).isEmpty() && to.stream().allMatch(v -> said.mentions(k, v)) && !maybe.getOrDefault(k, Set.of()).containsAll(to); }

    /** 색이나 사이즈로 쓴 것인지 확실하지 않은 말. 넣지 않고, 모델이 넣었으면 그대로 둔다 */
    private final Map<Kind, Set<String>> maybe = new EnumMap<>(Map.of(Kind.COLOR, new HashSet<>(), Kind.SIZE, new HashSet<>(), Kind.MATERIAL, new HashSet<>()));
    private final Set<String> named;
    private final Said said;
    private final String full;
    private final List<String> clean = new ArrayList<>(), whole = new ArrayList<>(), denied = new ArrayList<>(), either = new ArrayList<>(), refused = new ArrayList<>();
    private final Map<Kind, List<String>> values = new EnumMap<>(Kind.class), unclear = new EnumMap<>(Kind.class);

    Stated(Said said, String text, String original) {
        this.said = said;
        this.named = names(original);
        this.full = text;
        for (MatchResult m : PRICED_OUT.matcher(text).results().toList()) denied.add(m.group(1) != null ? m.group(1) : m.group(2));   // "30만 원짜리 상품은 빼 주세요": 상한이 아니다
        text = PRICED_OUT.matcher(text).replaceAll(" , ");
        for (MatchResult m : FROM_TO.matcher(text).results().toList()) denied.add(m.group(1) != null ? m.group(1) : m.group(2));
        for (String c : normal(FROM_TO.matcher(text).replaceAll(" ")).replaceAll("\\?+", " ? ;").split("[!;\\n]+|[.,](?=\\s|$)|\\bbut\\b|\\s[-–—](?=\\s)|(?<=는데|은데|인데|한데|지만|니까|으니|거든요|거든|있어서|있고|샀고)\\s")) if (!c.isBlank()) clause(c.strip());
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

    /** 가진 옷이나 지난 이야기를 뺀 말에 나온 값. 조건인지는 가르지 않는다 */
    public List<String> mentioned(Kind k) { return in(k, whole); }

    /** 말하기는 했으나 조건인지 뜻이 갈리는 값. 넣지 않고 단추로 묻는다 */
    public List<String> unclear(Kind k) { return unclear.getOrDefault(k, List.of()); }

    /** 모델이 준 값이 고객의 말과 어긋나지 않는가 */
    public boolean fits(Kind k, String v) {
        if (values(k).contains(v) || unclear(k).contains(v) || maybe.getOrDefault(k, Set.of()).contains(v)) return true;
        return switch (k) {
            case COLOR -> SHADES.entrySet().stream().anyMatch(e -> e.getValue().contains(v) && clean.stream().anyMatch(c -> e.getKey().matcher(c).find()));
            case CATEGORY -> values(k).stream().anyMatch(x -> v.startsWith(x + "/") || x.startsWith(v + "/") && words(String.join(" , ", clean)).stream().anyMatch(w -> w.paths.contains(v)));
            default -> false;
        };
    }

    /** 싫다고 한 자리에만 나온 값 */
    public boolean denied(Kind k, String v) { return !values(k).contains(v) && denied.stream().anyMatch(d -> said.has(d, k, v)) && (k == Kind.GENDER || clean.stream().noneMatch(c -> said.has(c, k, v))) || !values(k).contains(v) && either.stream().anyMatch(d -> said.has(d, k, v)) && (k == Kind.GENDER || clean.stream().noneMatch(c -> said.has(c, k, v))); }

    /** 부정이 섞인 마디에만 나왔는데 뜻을 읽지 못한 값. 모델이 넣어도 쓰지 않고 적용하지 않았다고 적는다 */
    public boolean doubted(Kind k, String v) {
        if (k == Kind.ON_SALE) return values(k).isEmpty() && Said.ON_SALE.matcher(full).find() && whole.stream().noneMatch(c -> Said.ON_SALE.matcher(c).find());   // "세일 때 산 코트는 있어요"
        if (k == Kind.GENDER) return values(k).isEmpty() && unclear(k).isEmpty() && (OTHERS.matcher(full).find() || STYLE.matcher(full).find()) && !WEARER.matcher(full).find();
        return (k == Kind.COLOR || k == Kind.MATERIAL || k == Kind.SIZE) && !values(k).contains(v) && !unclear(k).contains(v) && !denied(k, v)
                && clean.stream().filter(c -> said.has(c, k, v)).findAny().isPresent() && clean.stream().filter(c -> said.has(c, k, v)).allMatch(c -> Said.DOUBT.matcher(c).find());
    }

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
            if (denied(k, v) && !(k == Kind.ON_SALE && FULL_PRICE.matcher(full).find()) && (!now.has(k) || now.values(k).contains(v))) out.add("Not " + SearchAnswer.label(k, v, categories));   // 다른 값으로 좁혔으면 이미 나오지 않는다
        }
        String t = String.join(" , ", clean);
        others(out);
        UNSUPPORTED.forEach((name, p) -> {
            Matcher m = p.matcher(t + " , " + idioms());
            if (m.find()) out.add(name.equals("Material detail") ? "Material detail" : name);
        });
        for (Kind k : List.of(Kind.COLOR, Kind.MATERIAL, Kind.SIZE)) for (String v : in(k, clean)) if (doubted(k, v) && !now.values(k).contains(v)) out.add(SearchAnswer.label(k, v, categories));
        if (UNISEX.matcher(t).find()) out.add("Unisex");
        if (values(Kind.SIZE).isEmpty() && OTHER_SIZE.matcher(t).find()) out.add("Size");
        return out.stream().distinct().toList();
    }

    /** 거르지 못하는 다른 말들. 지운 맥락까지 본다 */
    private void others(List<String> out) {
        String t = String.join(" , ", whole);
        if (LENGTH.matcher(t).find()) out.add("Length");
        if (MADE.matcher(t).find()) out.add("Country of origin");
        if (PART.matcher(t).find()) out.add("Details");
        if (WARMTH.matcher(t).find()) out.add("Season or weight");
        if (STRETCH.matcher(t).find()) out.add("Stretch");
        boolean occasion = OCCASION_KO.matcher(t).find();
        for (MatchResult m : OCCASION_EN.matcher(t).results().toList()) {
            boolean plain = true;
            for (String w : (m.group(1) != null ? m.group(1) : m.group(2) != null ? "" : m.group(3)).split("\\s+")) {
                String x = w.replaceAll("'s$", "");
                if (Said.GENDERS.values().stream().anyMatch(p -> p.matcher(x).find()) || x.matches(PERSON + "|someone|somebody|everyone|people|parents|kids?|baby|friends") || value(x) || x.matches("[₩0-9].*|less|more|under|sale|free|something|anything|one|ones|it|this|that|these|those|now|sure|example|instance|real|me|you|us|them|myself|summer|winter|spring|fall|autumn|any|clothes|help|price|budget|all|good|both|new|gift|present|won|krw")) plain = false;
            }
            occasion |= plain;
        }
        if (occasion) out.add("Occasion");
    }

    private static final Pattern LENGTH = Pattern.compile("(?<!키 )(?<!키가 )(?<!키는 )(?<!신장 )(?<!i'm )(?<!i am )(?<![0-9.])[0-9]{2,3}(?:\\.[0-9])?\\s*(?:cm|센티|센치|㎝)(?!\\s*(?:tall|키))|[0-9]+\\s*(?:inch(?:es)?|in) long|(?<!no )\\b(?:longer|shorter|floor[- ]length|above the knees?|below the knees?)\\b|\\b(?:long|short) (?!sleeve)(?:\\w+ )?(?:coat|dress|skirt|jacket|shirt|pants)|기장|총장|(?:^|\\s)(?:긴|짧은|롱|숏) |길이|무릎");
    private static final String LANDS = "한국|국내|이탈리아|이태리|프랑스|영국|일본|미국|중국|독일|스페인|포르투갈|베트남|인도|터키|튀르키예|유럽|해외|외국";
    private static final Pattern MADE = Pattern.compile("(?:에서|서)\\s*(?:만든|만들|제조|생산|제작|온 )|메이드 ?인|(?:" + LANDS + ")\\s?(?:산|제)(?![가-힣]{2})|(?:" + LANDS + ")\\s*(?:제조|생산|제작|브랜드)|제조국|\\b(?:made|produced|manufactured|sewn|crafted) in\\b|\\b[a-z]+-made\\b|\\bimported\\b|수입(?:산|품| )");
    private static final Pattern PART = Pattern.compile("\\b(?:pockets?|hoods?|hooded|belts?|belted|collars?|collared|cuffs?|buttons?|zips?|zippers?|zip-up|lining|lined|turtlenecks?|v-neck|crew ?neck|straps?|logos?)\\b|주머니|포켓|단추|버튼|지퍼|카라|깃|벨트|안감|로고|소매|넥라인|브이넥|터틀넥|목폴라|(?:모자|후드)(?:가|는)? ?(?:달린|있는|없는|붙은)");
    private static final Pattern WARMTH = Pattern.compile("\\b(?:thick|thicker|thin|thinner|light-?weight|heavy-?weight|heavy|warm|warmer|breezy|summer|winter|spring|autumn|fall|padded lining|cozy|cosy)\\b|두꺼|두껍|두툼|도톰|얇은|얇고|얇게|얇았|두께|따뜻|따듯|보온|시원|가벼운|가볍|기모|겨울|여름|봄(?=\\s|용|에|$)|봄가을|가을|간절기|환절기|사계절|한겨울");
    private static final Pattern STRETCH = Pattern.compile("\\bstretch(?:y|able)?\\b(?! to)|\\belastic(?:ated)?\\b|신축|스판|늘어나|쭉쭉|탄력");
    private static final Pattern OCCASION_EN = Pattern.compile("(?<!look )(?<!looking )(?<!search )(?<!searching )(?<!shopping )(?<!hunting )(?<!asking )(?<!ask )\\bfor (?:(?:an?|the|my|our|his|her|going to(?: an?| the)?|wear(?:ing)? (?:to|at|on)(?: an?| the)?) )?([a-z'-]+(?: [a-z'-]+)?)|\\b(?:wedding|party|concert|interview|gym|beach|funeral|graduation|holiday|vacation)\\b()|\\bwear (?:to|at|on|while) (?:an? |the |my )?([a-z'-]+)");
    private static final Pattern OCCASION_KO = Pattern.compile("[가-힣]{0,4}[을할갈볼탈칠뛸쓸일릴실킬] ?때|(?<![가-힣])(?!신사|숙녀|남성|여성|남자|여자|남녀|공용|겨울|여름|봄가을|가을|아동)[가-힣]{2,3}용(?=\\s|$|으로)|\\S룩(?=\\s|$|으로|에)|출근|퇴근|하객|면접|여행|데이트|결혼식|웨딩|파티|등산|캠핑|운동|모임|행사|졸업|입학|학교|회사|상견례|장례|돌잔치|소풍|나들이|공연|콘서트|골프|낚시|바닷가|휴가");

    private String idioms() {
        StringBuilder b = new StringBuilder();
        IDIOM.matcher(full).results().forEach(m -> b.append(m.group()).append(" , "));
        return b.toString();
    }

    // ---- 읽기 전에 지우는 것

    private static final Pattern ONLY_KO = Pattern.compile("(\\S+?)(?:이|가)?\\s*(?:아니면|아니고(?:서는|선)|말고는|말곤|외에는|외엔|이외에는|빼고는|빼곤|밖에)\\s*(?:다 |절대 |전부 |아무것도 |잘 |거의 )?(?:안 ?(?:입|사|신|쓰|써|봐|볼|살|돼|되|어울|맞)|못 ?(?:입|신|쓰|써)|싫|필요 ?없|관심 ?없|눈에 ?안)\\S*");
    private static final Pattern PRICED_OUT = Pattern.compile("(₩?\\s*[0-9][0-9,.]*\\s*(?:만|천)?\\s*원?)\\s*(?:짜리|대)\\s*(?:(?:상품|제품|옷|거|것|건)(?:은|는|을|를|들은)?|은|는|을|를)?\\s*(?:다 |전부 |모두 |좀 )?(?:말고|빼|제외|싫|별로|필요 ?없|안 ?(?:볼|봐|사|살))\\S*|\\b(?:not|no|skip|exclude|except(?: for)?|other than|anything but|remove|hide|leave out|(?:don't|do not) (?:show|give|want|need|like)(?: me)?)(?: the| any| that| those| these)?(?: ones? (?:that costs?|that (?:is|are)|costing|priced at|at|for))? (₩?[0-9][0-9,.]*\\s*k?\\s*(?:won|krw|원)?)(?:(?<=ones? (?:that costs?|costing|priced at|at|for) .{1,14})(?=\\s*(?:$|[.,!;]))| (?:items?|ones?|products?|pieces?|clothes|stuff|things?)\\b| (?=(?:[a-z]+ )?(?:coats?|jackets?|knits?|sweaters?|shirts?|pants|trousers|jeans|skirts?|dress(?:es)?|bags?|hats?|scarf|scarves|shoes)\\b))");

    private static final Pattern OVER_NOT = Pattern.compile("\\b(?:(?:don't|do not|never|no need to) (?:show|give|send|include|want|need|list)(?: me)?|no|nothing|none|exclude|skip|hide|leave out|without|remove)((?: (?!up |to )[a-z'-]+){0,3}?) (?:that (?:is|are|cost|costs) |costing |priced )?(?:over|above|more than|higher than|exceeding)\\s+(?=₩?\\s*[0-9])");

    private static String normal(String t) {
        t = t.replaceAll("\\b(mr|mrs|ms|dr|prof)\\.\\s*", "$1 ").replaceAll("\\s+", " ").replaceAll("\\s*,(?![0-9])\\s*", ", ").strip();
        t = ONLY_KO.matcher(t).replaceAll("$1 , ");   // "울 아니면 안 입어요": 싫다는 말이 아니라 꼭 그것이라는 말이다
        t = t.replaceAll("\\b(?:\\w+n't|do not|will not|never|cannot) (?:ever |really )?(?:wear|want|buy|like|need|take|consider|do) (?:anything|any \\w+|a thing) (?:but|except|other than|besides)\\b", "only").replaceAll("\\bwhy (?:not|don't (?:you|we|i))\\b", " , ").replaceAll("\\b\\w+n't mind (?=(?:paying|spending|going))", " ");
        t = IDIOM.matcher(t).replaceAll(" , ").replaceAll("\\b(?:anything|everything|any) but\\b", "except");
        t = t.replaceAll("([0-9]+)\\s*(?:~|-|–)\\s*([0-9]+)\\s*만", "$1만 ~ $2만").replaceAll("([0-9]+)\\s*(?:~|-|–)\\s*([0-9]+)\\s*(k)\\b", "$1k ~ $2k");
        t = Amounts.spelledOut(t).replaceAll("(?<=[0-9])\\s*(?:won|krw)(?![a-z])", "원").replaceAll("(?<=[0-9])\\s+(?=원)", "");
        t = t.replaceAll("\\b(?:not|nothing|none|never)(?: any)? (?:more expensive than|pricier than|over|above|more than)\\b", "up to");
        t = t.replaceAll("\\b(?:no|not|never) (?:more than|over|above|higher than|exceeding)\\b|\\b\\w+n'?t (?:go over|exceed|be over|cost more than|be more than)\\b|\\b(?:not|to) exceed\\b", "up to").replaceAll("\\b(?:no|not) (?:less than|under|below)\\b", "at least");
        // "50만 원 넘는 코트는 빼고", "don't show me coats over 500,000": 상품이 아니라 그 값을 넘는 것을 빼라는 말이다
        t = t.replaceAll("(?<=[0-9원])(?:을|를|이)?\\s*(?:이상|초과|넘는|넘어가는|넘는데)(?:인|하는|되는)?\\s+((?:[가-힣a-z]+\\s+){0,2}?[가-힣a-z]+?)(?:은|는|을|를|들은)?\\s*(?:말고|빼고|빼\\S*|제외\\S*|싫\\S*|안 ?돼\\S*|보여주지 ?마\\S*|보여 주지 ?마\\S*|필요 ?없\\S*)", " 이하 $1 ");
        t = t.replaceAll("(?:<=|≤|≦)\\s*(?=₩?\\s*[0-9])", " up to ").replaceAll("<\\s*(?=₩?\\s*[0-9])", " under ").replaceAll("(?:>=|≥|≧)\\s*(?=₩?\\s*[0-9])", " at least ").replaceAll("(?<![0-9원만]\\s{0,3})~\\s*(?=₩?\\s*[0-9])", " up to ").replaceAll("(?<=[0-9])\\s*₩", "원");
        t = t.replaceAll("(?<=[0-9원])\\s*(?:보다 ?(?:더|많이)|이상|넘게|초과)(?:는|은|으로|로)?\\s*(?:안 |못 |쓰고 ?싶지 ?않|쓰기 ?싫|쓸 ?수 ?없|부담|무리|곤란|힘들|어려)\\S*(?: ?(?:써|쓰|쓸|돼|되|내)\\S*)?", " 이하 ").replaceAll("\\b(?:\\w+n't|do not|not|never|no) (?:[a-z]+ ){0,4}?(?:spend(?:ing)?|pay(?:ing)?|go(?:ing)?|cost(?:ing)?|be) (?:[a-z]+ )?(?:more than|over|above)\\s+(?=₩?\\s*[0-9])", "up to ");
        t = OVER_NOT.matcher(t).replaceAll(m -> java.util.regex.Matcher.quoteReplacement(Said.COLORS.values().stream().anyMatch(p -> p.matcher(m.group(1)).find()) || !Materials.claims(m.group(1)).isEmpty() ? m.group() : m.group(1) + " up to "));
        t = t.replaceAll("(?:이상|초과|넘는|넘어가는)\\s*(?:거|건|것|상품|제품)?(?:은|는)?\\s*(?:말고|빼고|빼\\S*|제외\\S*|싫\\S*|안 ?돼\\S*|안 ?되\\S*)", " 이하 ").replaceAll("(?:을|를|은|이)?\\s*(?:안 ?넘|넘지 ?(?:않|안|말)|넘기지 ?않|초과하지 ?않|넘으면 ?안)\\S*(?: ?(?:돼|되)\\S*)?", " 이하 ").replaceAll("(?<=[0-9원])(?:도|이|가)?\\s*안 ?(?:되는|돼는|되게|되면|되고|된)\\S*", " 미만 ").replaceAll("(?<=[0-9원])\\s*보다\\s*(?:싼|저렴|낮|적|아래)\\S*", " 미만 ");
        return NAMED.matcher(t.replaceAll("(?<=[가-힣])(?=[a-z])", " ")).replaceAll(" , ");   // "25만 원 제한 빼 주세요"의 금액은 새 조건이 아니다
    }

    /** "검정 코트는 이미 있어요": 묻는 말("코트 있어요?")과 가르려면 이미, 집에, 은/는, 개수 가운데 하나가 있어야 한다 */
    private static final Pattern OWNED_ENDS = Pattern.compile("(?:이미|벌써|집에|갖고|가지고|저한테|제게|저는|나는|전 |난 |(?:^|\\s)산\\s|\\S{2,}[은는]\\s|하나|한 ?벌|두 ?벌|여러|많이|몇).*(?:있|많)(?:어요|습니다|음|거든요?|네요|어|다|아요|지만|으니까?|으니)\\s*$|(?:샀|구매했|구입했|주문했|선물 ?받았|장만했|사 ?(?:줬|주셨|주신)|선물(?:해 ?(?:줬|주셨)|했)|물려받았)(?:어요|습니다|음|거든요?|네요|어|다|으니까?)\\s*$|(?:갖고|가지고) ?(?:있는|있던)\\s.*$");

    private void clause(String c) {
        boolean asks = c.contains("?");
        c = c.replace("?", " ").strip();
        if (c.isEmpty() || (OWNED.matcher(c).find() || !asks && OWNED_ENDS.matcher(c).find()) && !c.contains("예산")) return;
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
            if (!d.matches("(?:이|그|저) .*|.*(?:조건|필터|요구|요건|제한|옵션).*")) denied.add(d);   // "이 코트 말고"는 그 상품이 싫다는 말이다
            if (!m.group().matches(".*(?:없는|없이|알레르기|알러지).*")) refused.add(d);
            c = cut(c, from, m.end());
        }
        c = refuse(c, EITHER, either, null);
        for (Matcher m = AFTER_NOT.matcher(c); m.find(); ) if (value(m.group(1))) {   // "black doesn't suit me"
            int from = left(c, m.start(1), false);
            denied.add(c.substring(from, m.end(1)));
            c = cut(c, from, m.end());
            m = AFTER_NOT.matcher(c);
        }
        return refuse(c, NOT, denied, refused);
    }

    private String refuse(String c, Pattern p, List<String> to1, List<String> to2) {
        for (Matcher m = p.matcher(c); m.find(); m = p.matcher(c)) {
            int to = m.end();
            Matcher w = Pattern.compile("\\s+([^\\s,]+)").matcher(c);
            boolean any = false;
            while (w.find(to) && w.start() == to && (LINK.contains(w.group(1)) || w.group(1).matches("₩?[0-9][0-9,.]*(?:k|m)?(?:won|krw|원)?(?:짜리)?") || c.startsWith("on sale", w.start(1)) || w.group(1).equals("sale") || value(w.group(1)) || w.group(1).matches("[a-z]+[0-9]+[a-z]*[0-9]+") || ORDER.stream().anyMatch(o -> o.matcher(w.group(1)).find()))) {
                to = w.end();
                any = true;
            }
            if (any && !c.substring(to).matches("(?s)\\s+(?:filter|requirement|condition|restriction|preference|constraint)\\b.*")) {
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
        for (String x : clean) if (!UNISEX.matcher(x).find() && !aside(x)) {
            String c = STYLE.matcher(OTHERS.matcher(x).replaceAll(" ")).replaceAll(" ");
            if (MEN.matcher(c).find()) out.add("MALE");
            if (WOMEN.matcher(c).find()) out.add("FEMALE");
        }
        boolean mine = whole.stream().anyMatch(c -> MINE.matcher(c).find());
        if (out.isEmpty()) for (String c : whole) for (MatchResult m : FOR.matcher(c).results().toList()) {
            String who = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3).replace(" ", "").replace("남자친구", "남친").replace("여자친구", "여친").replace("와이프", "아내");
            Said.GENDERS.entrySet().stream().filter(e -> e.getValue().matcher(who).find()).map(Map.Entry::getKey).forEach(v -> { if (mine) either.add(who); else out.add(v); });
        }
        if (out.size() > 1) out.removeIf(v -> denied.stream().anyMatch(d -> said.has(d, Kind.GENDER, v)));   // "not for him, for her"
        if (out.size() > 1) {   // "a boyish coat for women": 받을 사람을 말한 쪽이 진짜다
            Set<String> to = new LinkedHashSet<>();
            for (String c : whole) WEARER.matcher(c).results().forEach(m -> to.add(m.group(1) != null || m.group(3) != null ? "MALE" : "FEMALE"));
            if (to.size() == 1) out.retainAll(to);
        }
        if (out.size() == 1 && ALSO.matcher(full).find()) unclear.put(Kind.GENDER, List.copyOf(out));   // "여성용도 있나요?"는 바꿔 달라는 말이 아니다
        else if (out.size() == 1) values.put(Kind.GENDER, List.copyOf(out));
        else if (out.size() == 2 && !ANY_GENDER.matcher(full).find()) unclear.put(Kind.GENDER, List.copyOf(out));
    }

    /** 누가 입는지가 아니라 옷의 풍을 말한 성별 */
    private static final Pattern STYLE = Pattern.compile("(?:남성|여성|남자|여자|신사|숙녀)(?:복|용|옷|미|스러운|스럽고)? ?(?:느낌|스타일|풍|핏|분위기|무드|감성|같은|처럼|st(?![a-z]))\\S*|(?:남성|여성|남자|여자)(?:스러운|스럽고|스럽게|다운)|\\b(?:men'?s?|man's|menswear|women'?s?|womenswear|boyfriend|girlfriend|masculine|feminine)[- ]?(?:inspired|styled?|looking|look|like|fit|cut|vibes?|feel|type|esque|ish)\\b");
    private static final Pattern WEARER = Pattern.compile("\\bfor (?:(men|man|him)|(women|woman|her|ladies))\\b|(?:(남성|남자)|(여성|여자))(?:용|이 ?입|가 ?입|분이 ?입|한테|에게)");
    private static final Pattern ALSO = Pattern.compile("(?:남성|여성|남자|여자|신사|숙녀)\\S*(?: ?(?:것|거|옷))?도 ?(?:있|나오|되나|파나|팔)\\S*|\\b(?:do you (?:have|sell|carry)|is there|are there|any)\\b[^.!;]*\\b(?:men|women)'?s?\\b[^.!;]*\\b(?:too|also|as well)\\b|\\balso (?:have|sell|carry)\\b[^.!;]*\\b(?:men|women)'?s?\\b");
    /** 옷이 아니라 사람이나 가게를 말한 성별 */
    private static final Pattern OTHERS = Pattern.compile("(?:여성|남성|여자|남자)(?:이|가|분이)? ?(?:세운|만든|창업|설립|운영|경영|대표|디자이너)\\S*|\\b(?:women|woman|men|man|female|male)[- ](?:owned|led|run|founded|founders?|designers?)\\b|\\b(?:by|from) (?:a )?(?:woman|women|man|men)\\b|(?:여성|남성|여자|남자) ?(?:매장|가게|점원|직원|사장|손님|고객|대학|학교|의류 ?매장|전용 ?(?:매장|층)|팀장|동료|잡지|화장실)|\\b(?:men|women|man|woman|male|female)(?:'?s)? (?:stores?|shops?|shelter|college|university|magazine|boss|doctor|team|colleague|staff|room|floor|section|department)\\b");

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
                    found.add(Map.entry(Kind.MIN_PRICE, Math.min(a, TOP)));
                    if (b <= TOP) found.add(Map.entry(Kind.MAX_PRICE, b));
                    continue;
                }
            }
            for (MatchResult m : AMOUNT.matcher(t).results().toList()) {
                long v = won(m.group());
                String before = t.substring(0, m.start()), after = t.substring(m.end());
                if (v < 1_000 || !m.group().contains("원") && !m.group().contains("₩") && COUNTED.matcher(after).find()) continue;
                if (v > TOP) {   // 그런 상품은 없다. 상한이면 거를 것이 없고, 하한이면 아무것도 맞지 않는다
                    if (BAND.matcher(after).find() || FLOOR_BEFORE.matcher(before).find() || FLOOR_AFTER.matcher(after).find()) found.add(Map.entry(Kind.MIN_PRICE, TOP));
                    continue;
                }
                if (BAND.matcher(after).find()) {
                    long unit = 1;
                    while (v % (unit * 10) == 0) unit *= 10;
                    found.add(Map.entry(Kind.MIN_PRICE, v));
                    if (v + unit <= TOP) found.add(Map.entry(Kind.PRICE_BELOW, v + unit));
                } else if (BELOW_BEFORE.matcher(before).find() || BELOW_AFTER.matcher(after).find()) found.add(Map.entry(Kind.PRICE_BELOW, v));
                else if (CAP_BEFORE.matcher(before).find() || CAP_AFTER.matcher(after).find()) found.add(Map.entry(Kind.MAX_PRICE, v));
                else if (FLOOR_BEFORE.matcher(before).find() || FLOOR_AFTER.matcher(after).find()) found.add(Map.entry(Kind.MIN_PRICE, v));
                else if (MONEY.matcher(m.group().strip()).find() || v >= 10_000 && c.matches(".*(?:budget|예산).*")) loose.add(v);
            }
        }
        List<Map.Entry<Kind, Long>> caps = found.stream().filter(e -> e.getKey().alwaysMust()).distinct().toList(), floors = found.stream().filter(e -> !e.getKey().alwaysMust()).distinct().toList();
        if (caps.size() == 1) values.put(caps.getFirst().getKey(), List.of(caps.getFirst().getValue().toString()));
        else for (var e : caps) put(unclear, Kind.MAX_PRICE, List.of(e.getValue().toString()));   // 서로 다른 예산을 말했다
        if (floors.size() == 1) values.put(Kind.MIN_PRICE, List.of(floors.getFirst().getValue().toString()));
        if (caps.isEmpty() && floors.isEmpty()) unclear.putAll(loose.isEmpty() ? Map.of() : Map.of(Kind.MAX_PRICE, loose.stream().filter(v -> v <= TOP).distinct().limit(SearchState.MAX_VALUES).map(String::valueOf).toList()));   // "30만 원짜리 코트": 상한인지 그 값인지 모른다
    }

    /** 금액이 아닌 수 */
    private static final Pattern COUNTED = Pattern.compile("^\\s*(?:runs?|race|marathon|steps?|followers|people|fans|users|views|miles|km|kg|years?|reviews|gold|명|보(?![가-힣])|번|개|걸음|km|팔로워|년|회|킬로|점|포인트)");

    /** 조건에 담을 수 있는 가장 큰 금액 */
    private static final long TOP = 999_999_999;

    private static long won(String s) { return Amounts.in(s).stream().mapToLong(Long::longValue).max().orElse(0); }

    private void colors() {
        for (String c : clean) {
            String t = c.replaceAll("블루종", " ");
            put(values, Kind.COLOR, Said.COLORS.keySet().stream().filter(v -> v.equals("MULTI") ? MULTI.matcher(t).find() : sure(t, v)).sorted(java.util.Comparator.comparing(v -> first(v.equals("MULTI") ? MULTI : Said.COLORS.get(v), t))).toList());
        }
    }

    private boolean sure(String t, String v) {
        boolean any = false;
        for (MatchResult m : Said.COLORS.get(v).matcher(t).results().toList()) {
            if (used(t, m.start(), m.end(), false)) return true;
            any = true;
        }
        if (any) maybe.get(Kind.COLOR).add(v);
        return false;
    }

    private static final Pattern MULTI = Pattern.compile("\\bmulti-?colou?r(?:ed)?\\b|\\bcolou?rful\\b|멀티 ?컬러|여러 색|알록달록");

    private static int first(Pattern p, String t) { Matcher m = p.matcher(t); return m.find() ? m.start() : Integer.MAX_VALUE; }

    private void sizes() {
        for (String c : clean) {
            List<String> out = new ArrayList<>();
            for (MatchResult m : LETTER.matcher(c).results().toList()) {
                String v = m.group(1).equals("2xl") ? "XXL" : m.group(1).toUpperCase(java.util.Locale.ROOT), before = c.substring(0, m.start());
                if (v.equals("S") && before.matches(".*\\b(?:men|women|it|let|what|that|there|he|she|who|how)\\s*$")) continue;   // 아포스트로피를 빠뜨린 말
                if (GRADE.matcher(c).find() || !used(c, m.start(), m.end(), true)) {
                    maybe.get(Kind.SIZE).add(v);
                    continue;
                }
                out.add(v);
            }
            for (Pattern p : List.of(SIZE_WORD, SIZE_KO)) for (MatchResult m : p.matcher(c).results().toList()) if (p == SIZE_WORD ? !named.contains(m.group(1)) && !aside(c) : used(c, m.start(1), m.end(1), true)) Said.SIZES.entrySet().stream().filter(e -> e.getValue().matcher(m.group(1)).find()).map(Map.Entry::getKey).findFirst().ifPresent(out::add);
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
            List<String> out = new ArrayList<>();
            for (String k : Materials.claims(t).stream().filter(Materials.WORDS::containsKey).sorted().toList()) {
                boolean ok = Materials.WORDS.get(k).matcher(t).results().anyMatch(m -> used(t, m.start(), m.end(), false)) || Materials.KOREAN_WORD.matcher(t).results().anyMatch(m -> Materials.KOREAN.get(m.group(1)).equals(k) && used(t, m.start(1), m.end(1), false));
                if (ok) out.add(k);
                else maybe.get(Kind.MATERIAL).add(k);
            }
            if (Pattern.compile("\\bdown (?:jacket|coat|vest|parka|puffer|filled|filling)|\\bgoose down\\b|다운 ?(?:재킷|자켓|코트|패딩|점퍼|베스트|충전)|구스").matcher(c).find()) out.add("DOWN");
            put(values, Kind.MATERIAL, out);
        }
    }

    /** 붙어 있으면 뒤의 말이 상품이다("데님 재킷", "니트 원피스"). "코트나 재킷"은 그중 하나. 떨어져 둘이 나오면 뜻이 갈린다 */
    private static final Pattern MOST = Pattern.compile("[0-9](?:k|m)?\\s*(?:원)?\\s*tops$");

    private void categories() {
        List<Set<String>> heads = new ArrayList<>();
        boolean apart = false;
        for (String c : clean) {
            Word last = null;
            for (Word w : words(c)) {
                if (MOST.matcher(c.substring(0, w.to)).find() && clean.stream().flatMap(x -> words(x).stream()).anyMatch(x -> !x.paths.equals(w.paths))) continue;   // "a hat, 100,000 won tops"의 tops는 최대라는 말이다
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
