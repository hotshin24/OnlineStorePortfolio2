package com.shop.ai.search;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 고시의 소재 글에서 소재를 찾는다 (AI-103). "Main: 90% Wool | 10% Cashmere; Lining: 100% Cupro"
 * 겉감과 안감을 나눠 알려 준다: 안감만 울인 코트도 후보지만 안감이라고 밝힌다. 다운은 충전재에서 찾는다.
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
