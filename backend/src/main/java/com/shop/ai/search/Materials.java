package com.shop.ai.search;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 고시의 소재 글에서 소재를 찾는다 (AI-103). "Main: 90% Wool | 10% Cashmere; Lining: 100% Cupro"
 * 겉감과 안감을 나눠 알려 준다: 안감만 울인 코트도 후보지만 안감이라고 밝힌다. 다운은 충전재에서 찾는다.
 */
public final class Materials {

    /** 고객이 말할 수 있는 소재 → 소재 글의 낱말. Lambswool과 Yak Wool은 울이다 */
    static final Map<String, Pattern> WORDS = new LinkedHashMap<>();
    static {
        for (String w : new String[]{"COTTON", "SILK", "CASHMERE", "LINEN", "MOHAIR", "ALPACA", "VISCOSE", "POLYESTER", "ACRYLIC", "CUPRO", "LEATHER", "SUEDE", "ACETATE", "MODAL", "LAMBSFUR"}) word(w, "\\b" + w + "\\b");
        word("WOOL", "\\b(?:lambs)?wool\\b");
        word("NYLON", "\\b(?:nylon|polyamide)\\b");
        word("ELASTANE", "\\b(?:elastane|spandex|lycra)\\b");
        word("DOWN", "\\bdown\\b");
    }

    private static void word(String key, String regex) { WORDS.put(key, Pattern.compile(regex, Pattern.CASE_INSENSITIVE)); }

    /** 조건으로는 찾지 못하지만 답이 말하면 자료에 있는지 봐야 하는 천 이름. 목록 밖의 소재를 지어내면 걸러지지 않는다 (4번이 찾음) */
    private static final Pattern CLOTH = Pattern.compile("\\b(canvas|denim|velvet|corduroy|tweed|satin|fleece|flannel|jersey|shearling|fur|hemp|rayon|bamboo|vegan)\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern PART = Pattern.compile("^\\s*([A-Za-z][A-Za-z ]*?)\\s*[0-9]?\\s*:\\s*(.+)$", Pattern.DOTALL);

    static final Map<String, String> KOREAN = Map.ofEntries(Map.entry("울", "WOOL"), Map.entry("양모", "WOOL"), Map.entry("면", "COTTON"), Map.entry("코튼", "COTTON"), Map.entry("실크", "SILK"), Map.entry("캐시미어", "CASHMERE"),
            Map.entry("린넨", "LINEN"), Map.entry("리넨", "LINEN"), Map.entry("모헤어", "MOHAIR"), Map.entry("알파카", "ALPACA"), Map.entry("가죽", "LEATHER"), Map.entry("스웨이드", "SUEDE"), Map.entry("나일론", "NYLON"), Map.entry("폴리에스터", "POLYESTER"));
    static final Pattern KOREAN_WORD = Pattern.compile("(?<![가-힣])(울|양모|면|코튼|실크|캐시미어|린넨|리넨|모헤어|알파카|가죽|스웨이드|나일론|폴리에스터)(?=$|[^가-힣]|(?:이|가|은|는|을|를|로|으로|의|과|와|도|만|소재|100|예요|에요|여서|입니다|이다|라서|라고|라|처럼|인(?=[^가-힣]|데|지|가)|일(?=[^가-힣]|까)|임(?=[^가-힣])|같)(?![가-힣]*면))");

    private Materials() {}

    /** 조건으로 고를 수 있는 소재. 정규식의 "또는" 모양 */
    public static String names() { return String.join("|", WORDS.keySet()); }

    /** 글이 말한 소재. 낱말이 자료에 없으면 지어낸 것이다. "down"은 "calm down"처럼 다른 뜻이 많아 보지 않는다 */
    static java.util.Set<String> claims(String text) {
        java.util.Set<String> out = new java.util.HashSet<>();
        WORDS.forEach((k, p) -> { if (!k.equals("DOWN") && p.matcher(text).find()) out.add(k); });
        var cloth = CLOTH.matcher(text);
        while (cloth.find()) out.add(cloth.group(1).toUpperCase(java.util.Locale.ROOT));
        var m = KOREAN_WORD.matcher(text);
        while (m.find()) out.add(KOREAN.get(m.group(1)));
        return out;
    }

    /** 낱말 하나가 통째로 소재의 이름인가. "down"과 "vegan"은 다른 뜻이 많아 아니라고 본다 */
    public static boolean isName(String word) {
        return !word.equalsIgnoreCase("down") && !word.equalsIgnoreCase("vegan") && (KOREAN.containsKey(word) || CLOTH.matcher(word).matches() || WORDS.values().stream().anyMatch(p -> p.matcher(word).matches()));
    }

    /** 소재 낱말을 지운 글 */
    static String strip(String text) {
        for (Pattern p : WORDS.values()) text = p.matcher(text).replaceAll(" ");
        return KOREAN_WORD.matcher(text).replaceAll(" ").replaceAll("다운|구스", " ");
    }

    /** 글이 말했지만 이 자료에 없는 소재 */
    public static java.util.List<String> unsupported(String text, String source) {
        java.util.Set<String> known = claims(source);
        return claims(text).stream().filter(c -> !known.contains(c)).map(c -> c.toLowerCase(java.util.Locale.ROOT)).sorted().toList();
    }

    /** 글이 말한 소재가 모두 이 자료에 있는가 */
    public static boolean supported(String text, String source) { return claims(source).containsAll(claims(text)); }

    enum Where { SHELL, LINING }

    /** 겉감이 먼저다. 안감에만 있으면 LINING(고객에게 밝힌다), 밑창이나 배색에만 있거나 없으면 null */
    static Where find(String text, String material) {
        if (text == null) return null;
        Pattern p = WORDS.get(material);
        Where found = null;
        for (String seg : text.split(";")) {
            var m = PART.matcher(seg);
            String part = m.matches() ? m.group(1).toLowerCase() : "main", what = m.matches() ? m.group(2) : seg;
            if (!p.matcher(what).find()) continue;
            if (part.equals("main") || part.equals("outer") || part.equals("shell") || material.equals("DOWN") && part.equals("padding")) return Where.SHELL;
            if (part.equals("lining")) found = Where.LINING;
        }
        return found;
    }
}
