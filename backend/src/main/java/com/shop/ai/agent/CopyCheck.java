package com.shop.ai.agent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.shop.ai.tool.AiTool.row;

/**
 * 상품 문구에서 사람이 근거를 확인할 낱말을 찾는다 (표시·광고 점검 #16의 scan_copy, 구현 명세 3-4).
 * 법을 어겼는지 판정하지 않는다. 찾은 것은 개수를 줄이지 않고 모두 돌려준다: 모델에 몇 개를 보낼지는 부르는 쪽이 정한다.
 */
public final class CopyCheck {

    private static final int F = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    /** 확인할 낱말 [초안]. 앞에 있는 것이 먼저 보인다 */
    private static final Map<String, Pattern> GROUPS = new LinkedHashMap<>();
    static {
        GROUPS.put("효능", Pattern.compile("\\b(?:health(?:y|ier)?|dermatologist\\w*|clinically|medical|therapeutic|anti[- ]?bacterial|anti[- ]?microbial|anti[- ]?odou?r|hypo[- ]?allergenic|(?:cur|reliev|sooth|heal)(?:e|es|ing|ed) (?:\\w+ ){0,3}\\w+|(?:doctor|physician|expert|dermatologist)s?[- ](?:recommend\\w*|approv\\w*|tested)|(?:recommended|approved|tested) by \\w+|scientific(?:ally)?|proven|kills? (?:\\w+ )?(?:germs|bacteria|viruses|odou?rs?)|non[- ]?toxic|slimming|posture|circulation|back pain|stress)\\b|항균|살균|소독|통증|혈액 ?순환|피로|완화|무독성|안전|치료|의료|건강", F));
        GROUPS.put("기능", Pattern.compile("\\b(?:100% )?(?:(?!fool)\\w+[- ]?proof|keeps? (?:out |you )(?:\\w+ )?(?:wind|rain|water|cold|dry|warm|cool)|blocks? (?:\\w+ )?(?:[0-9]+ ?% (?:of )?)?(?:uv|wind|rain|sun)|(?:down )?to (?:minus ?|[-−])[0-9]+|(?:water|wind|fire|flame|stain|wrinkle|crease|odou?r|uv)[- ]?(?:resistant|repellent|retardant|free|blocking|protecti(?:ve|on))|breathab(?:le|ility)|moisture[- ]?wicking|quick[- ]?dry(?:ing)?|insulat(?:ed|ing|ion)|upf ?[0-9]*|sun[- ]?protect\\w+|(?:iron|crease)[- ]?free|(?:machine|hand)[- ]?wash(?:able)?|washable|dry[- ]?clean(?:able)?(?! only)|pill(?:ing)?[- ]?(?:free|resistant)|anti[- ]?pilling|shrink[- ]?(?:proof|resistant|free))\\b|방수|방풍|발수|방염|투습|통기성|보온성|구김 ?방지|생활 ?방수|자외선 차단", F));
        GROUPS.put("보증", Pattern.compile("\\b(?:guaranteed?|100% safe|lifetime warranty|for life|never (?:fades?|shrinks?|pills?|wrinkles?|loses?)|(?:won't|will not) (?:ever )?(?:fade|shrink|pill|wrinkle|crease|lose)|authentic|genuine|certified)\\b|완벽|정품|인증|보장|평생", F));
        GROUPS.put("최상급", Pattern.compile("\\b(?:the best|best[- ]?sell(?:ing|ers?)|world'?s first|the only|award[- ]?winning|limited[- ]edition|in (?:its |the |our )?class|(?:warmest|softest|lightest|finest|strongest|most \\w+) (?:in|of|on)|celebrit(?:y|ies)|as seen (?:on|in)|no\\. ?1|#1|number one|unrivall?ed|unmatched|nobody (?:else )?makes|one and only|as worn by|loved by)\\b|최고|유일|최초|[0-9]+ ?위(?![가-힣])|1등|하나뿐|하나밖에", F));
        GROUPS.put("비교", Pattern.compile("\\b(?:than other brands|better than|unlike other|(?:lowest|best) price|cheap(?:er|est) than)\\b|최저가|타사 대비|다른 브랜드보다", F));
        GROUPS.put("환경", Pattern.compile("\\b(?:eco(?:-friendly)?|sustainabl[ey]|organic|carbon[- ]neutral|recycled|(?:zero|less)[- ]waste|(?:for|to) the (?:planet|environment|earth)|cruelty[- ]free|vegan|biodegradable|plant[- ]based|ethical\\w*|natural(?:ly)? dyed)\\b|친환경|천연|비건|제로 ?웨이스트|유기농|재활용", F));
    }
    private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?])\\s+|\\R+");

    private CopyCheck() {}

    /** @param copy 칸 이름표 → 문구. 상세 이야기처럼 겹친 자료는 안의 글까지 본다 */
    public static List<Map<String, Object>> scan(Map<String, ?> copy) {
        List<Map<String, Object>> out = new ArrayList<>();
        copy.forEach((field, v) -> walk(field, v, out));
        List<String> order = List.copyOf(GROUPS.keySet());
        out.sort(java.util.Comparator.comparingInt(m -> order.indexOf((String) m.get("group"))));   // 같은 종류 안에서는 칸 차례 그대로
        return out;
    }

    /** 붙임표의 종류, 전각 글자, 보이지 않는 글자를 하나로: water\u2011proof도 waterproof도 같은 말이다 */
    private static String even(String s) { return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).replaceAll("[\\u2010-\\u2013\\u2212]", "-").replaceAll("[\\u00AD\\u200B-\\u200D\\u2060\\uFEFF]", "").replace('\u2019', '\''); }

    private static void walk(String field, Object v, List<Map<String, Object>> out) {
        if (v instanceof Map<?, ?> m) m.values().forEach(x -> walk(field, x, out));
        else if (v instanceof Iterable<?> l) l.forEach(x -> walk(field, x, out));
        else if (v instanceof String s) for (String line : SENTENCE.split(even(s))) GROUPS.forEach((group, p) -> {
            Matcher m = p.matcher(line);
            while (m.find()) out.add(row("field", field, "sentence", line.strip(), "word", m.group(), "group", group));
        });
    }
}
