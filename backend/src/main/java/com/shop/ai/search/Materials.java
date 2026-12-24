package com.shop.ai.search;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 고시의 소재 글에서 소재를 찾는다 (AI-103). "Main: 90% Wool | 10% Cashmere; Lining: 100% Cupro"
 * 겉감만 본다: 안감이나 밑창에만 있는 울은 "울 코트"가 아니다. 충전재(다운)만 충전재에서 찾는다.
 */
final class Materials {

    /** 고객이 말할 수 있는 소재 → 소재 글의 낱말. Lambswool과 Yak Wool은 울이다 */
    static final Map<String, Pattern> WORDS = new LinkedHashMap<>();
    static {
        for (String w : new String[]{"COTTON", "SILK", "CASHMERE", "LINEN", "MOHAIR", "ALPACA", "VISCOSE", "POLYESTER", "ACRYLIC", "CUPRO", "LEATHER", "SUEDE"}) word(w, "\\b" + w + "\\b");
        word("WOOL", "\\b(?:lambs)?wool\\b");
        word("NYLON", "\\b(?:nylon|polyamide)\\b");
        word("DOWN", "\\bdown\\b");
    }

    private static void word(String key, String regex) { WORDS.put(key, Pattern.compile(regex, Pattern.CASE_INSENSITIVE)); }

    private static final Pattern PART = Pattern.compile("^\\s*([A-Za-z][A-Za-z ]*?)\\s*[0-9]?\\s*:\\s*(.+)$", Pattern.DOTALL);

    private Materials() {}

    static boolean matches(String text, String material) {
        if (text == null) return false;
        Pattern p = WORDS.get(material);
        for (String seg : text.split(";")) {
            var m = PART.matcher(seg);
            String part = m.matches() ? m.group(1).toLowerCase() : "main", what = m.matches() ? m.group(2) : seg;
            boolean shell = part.equals("main") || part.equals("outer") || part.equals("shell");
            if ((shell || material.equals("DOWN") && part.equals("padding")) && p.matcher(what).find()) return true;
        }
        return false;
    }
}
