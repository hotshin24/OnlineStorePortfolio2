package com.shop.ai.search;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** 상품의 표시 이름에 있는 색 낱말을 발음과 뜻으로 견준다. 상품 번호와 색 코드는 사용하지 않는다. */
public final class SpokenColors {
    private SpokenColors() {}
    private static final Map<String, List<String>> WORDS = Map.ofEntries(
            Map.entry("indigo", List.of("인디고")), Map.entry("mid", List.of("미드", "중간")),
            Map.entry("blue", List.of("블루", "파랑", "파란", "파란색")),
            Map.entry("off", List.of("오프")), Map.entry("white", List.of("화이트", "흰색", "하양")),
            Map.entry("orange", List.of("오렌지", "주황", "주황색")),
            Map.entry("green", List.of("그린", "초록", "초록색", "녹색")),
            Map.entry("bright", List.of("브라이트", "밝은")), Map.entry("washed", List.of("워시드", "워시트")));

    public static boolean exact(String text, String displayName) { return matches(text, displayName, true); }
    public static boolean mentions(String text, String displayName) { return matches(text, displayName, false); }

    private static boolean matches(String text, String displayName, boolean exact) {
        if (displayName == null || displayName.isBlank()) return false;
        String name = displayName.toLowerCase(Locale.ROOT).strip();
        if (contains(text, Pattern.quote(name))) return true;
        if (name.equals("off white") && contains(text, "아이보리")) return true;
        String[] words = name.split("[ -]+");
        String translated = java.util.Arrays.stream(words).map(w -> "(?:" + Pattern.quote(w) + (WORDS.containsKey(w) ? "|" : "") +
                WORDS.getOrDefault(w, List.of()).stream().map(Pattern::quote).collect(java.util.stream.Collectors.joining("|")) + ")")
                .collect(java.util.stream.Collectors.joining(" ?"));
        if (contains(text, translated)) return true;
        if (exact) return false;
        String last = words[words.length - 1];
        return WORDS.getOrDefault(last, List.of()).stream().anyMatch(w -> contains(text, Pattern.quote(w)));
    }

    private static boolean contains(String text, String word) {
        return Pattern.compile("(?<![a-z가-힣])(?:" + word + ")(?=$|[^a-z가-힣]|색|으로|로|이요|요|으로요|로요)").matcher(text).find();
    }
}
