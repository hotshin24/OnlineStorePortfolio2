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
        GROUPS.put("효능", Pattern.compile("\\b(?:health(?:y|ier)?|dermatologist\\w*|clinically|medical|therapeutic|anti[- ]?bacterial|anti[- ]?microbial|anti[- ]?odou?r|hypo[- ]?allergenic)\\b|항균|치료|의료|건강", F));
        GROUPS.put("기능", Pattern.compile("\\b(?:100% )?(?:(?:water|wind|fire|stain)[- ]?proof|(?:water|wind|fire|flame|stain|wrinkle|crease|odou?r|uv)[- ]?(?:resistant|repellent|retardant|free|blocking|protecti(?:ve|on))|breathab(?:le|ility)|moisture[- ]?wicking|quick[- ]?dry(?:ing)?|insulat(?:ed|ing|ion)|upf ?[0-9]*|sun[- ]?protect\\w+|(?:iron|crease)[- ]?free|(?:machine|hand)[- ]?wash(?:able)?|washable|dry[- ]?clean(?:able)?(?! only)|pill(?:ing)?[- ]?(?:free|resistant)|anti[- ]?pilling|shrink[- ]?(?:proof|resistant|free))\\b|방수|방풍|발수|방염|투습|통기성|보온성|구김 ?방지|자외선 차단", F));
        GROUPS.put("보증", Pattern.compile("\\b(?:guaranteed?|100% safe|lifetime warranty|for life|never fades?)\\b|완벽|보장|평생", F));
        GROUPS.put("최상급", Pattern.compile("\\b(?:the best|best[- ]?sell(?:ing|ers?)|world'?s first|the only|award[- ]?winning|limited[- ]edition|in (?:its |the |our )?class|(?:warmest|softest|lightest|finest|strongest|most \\w+) (?:in|of|on)|celebrit(?:y|ies)|as seen (?:on|in)|no\\. ?1|number one)\\b|최고|유일|최초|1위", F));
        GROUPS.put("비교", Pattern.compile("\\b(?:than other brands|better than|unlike other)\\b|타사 대비|다른 브랜드보다", F));
        GROUPS.put("환경", Pattern.compile("\\b(?:eco(?:-friendly)?|sustainabl[ey]|organic|carbon neutral|recycled)\\b|친환경|유기농|재활용", F));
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

    private static void walk(String field, Object v, List<Map<String, Object>> out) {
        if (v instanceof Map<?, ?> m) m.values().forEach(x -> walk(field, x, out));
        else if (v instanceof Iterable<?> l) l.forEach(x -> walk(field, x, out));
        else if (v instanceof String s) for (String line : SENTENCE.split(s)) GROUPS.forEach((group, p) -> {
            Matcher m = p.matcher(line);
            while (m.find()) out.add(row("field", field, "sentence", line.strip(), "word", m.group(), "group", group));
        });
    }
}
