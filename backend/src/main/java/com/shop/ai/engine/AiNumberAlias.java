package com.shop.ai.engine;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 고객과 이어지는 번호를 모델에 보내지 않는다 (대기-20의 사용자 조건, 2026-12-25). 실행 하나에서만 쓰는 임시 이름으로 바꿔 보내고 답에서 되돌린다.
 * 짝은 메모리에만 있고 저장하지 않는다. 이름은 실행마다 무작위라 다른 실행의 이름과 이어지지 않는다.
 * <p>다른 주문을 가리키지 않게: ① "주문 1"처럼 보통 말과 섞이는 이름을 쓰지 않는다("주문 1건") ② 한 실행의 이름끼리는 두 글자 이상 다르다. 모델이 한 글자를 잘못 옮겨도 다른 주문이 되지 않는다
 * ③ 모르는 이름은 되돌리지 않고 그대로 둔다. 답 검사가 자료에 없는 번호로 보고 그 글을 뺀다.
 */
final class AiNumberAlias {

    /** 주문번호와 거기서 나온 번호(결제, 취소, 출고, 문의, 클레임), 회원번호, "송장번호"라고 적은 뒤의 숫자. 사람이 소문자나 빈칸, 긴 줄표로 적은 것도 본다 */
    private static final Pattern NUMBER = Pattern.compile("(?<![A-Za-z0-9])(?:[A-Za-z]?20[0-9]{6}(?:[\\p{Pd}\\u2212]| (?=[A-Z0-9]*[A-Z]))[A-Za-z0-9]{6}(?:[0-9]{3})?(?:-C[0-9]{3})?|[Mm][0-9]{10})(?![A-Za-z0-9])"
            + "|(?<=(?:송장|송장번호|송장 번호)[^0-9A-Za-z]{0,4})" + "(?<invoice>[1-9][0-9]{2,3}-?[0-9]{4}-?[0-9]{3,6})(?![0-9-])");
    /** "송장"이라는 말 없이 적은 같은 모양. 이 실행에서 이미 송장번호로 알아본 값일 때만 바꾼다. 회의실의 자식 질문이나 앞선 답에는 번호만 옮겨진다 (5번이 찾음) */
    private static final Pattern BARE_INVOICE = Pattern.compile("(?<![0-9A-Za-z-])[1-9][0-9]{2,3}-?[0-9]{4}-?[0-9]{3,6}(?![0-9A-Za-z-])");
    private static final Pattern DASH = Pattern.compile("[\\p{Pd}\\u2212 ]");
    private static final String PREFIX = "REF-";
    private static final Pattern ALIAS = Pattern.compile("(?<![A-Za-z0-9])REF-[A-Z0-9]+(?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE);
    /** 헷갈리는 0·O·1·I·L은 뺀다. 이름마다 글자 셋 + 숫자 하나라 답 검사가 번호로 알아본다 */
    private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ", DIGITS = "23456789";

    /**
     * 고객이 사이즈를 물으며 적은 치수: 두세 자리 수와 5'9" 같은 키. 몸의 것인지 옷의 것인지는 글만 보고 알 수 없어 모두 바꾼다 (AI-114 조건, 2026-12-25).
     * 날짜, 시각, 금액, 품번의 일부와 "size 30"처럼 사이즈 이름으로 적은 수는 그대로 둔다
     */
    private static final Pattern MEASURE = Pattern.compile("(?i)(?<![0-9A-Z.,:/\\-\u20a9$])(?:[4-7] ?(?:'|\u2019|\u2032|ft|feet) ?[0-9]{1,2}(?![0-9])|(?<!size |sizes |사이즈 |사이즈는 )[1-9][0-9]{1,2}(?:\\.[0-9]{1,2})?(?![0-9:/\\-]|[.,][0-9]|년|월|일|시|분|번|장|개|원|%| ?(?:won|krw|usd)))");

    private final RandomGenerator random;
    private final Map<String, String> aliasOf = new HashMap<>(), numberOf = new HashMap<>();

    AiNumberAlias() { this(new SecureRandom()); }

    AiNumberAlias(RandomGenerator random) { this.random = random; }

    /** 모델에 보낼 글. 같은 번호는 이 실행에서 늘 같은 이름이다(사람이 소문자나 빈칸으로 적은 것도). 번호가 없으면 받은 글 그대로 */
    String hide(String text) {
        if (text == null) return null;
        String s = NUMBER.matcher(text).replaceAll(m -> Matcher.quoteReplacement(m.group("invoice") == null ? alias(m.group(), key(m.group())) : alias(m.group(), digits(m.group()))));
        return BARE_INVOICE.matcher(s).replaceAll(m -> Matcher.quoteReplacement(aliasOf.getOrDefault(digits(m.group()), m.group())));
    }

    /** 치수를 받는 도구가 있는 도우미의 질문. 모델은 이름을 도구에 넘기고 계산은 서버가 진짜 값으로 한다 */
    String hideMeasures(String text) {
        // "96cm"처럼 단위가 붙어 있으면 한 칸 띄운다: 이름에 글자가 이어지면 되돌릴 때 다른 이름으로 본다
        return MEASURE.matcher(text).replaceAll(m -> Matcher.quoteReplacement(measure(m.group()) + (m.end() < text.length() && Character.isLetter(text.charAt(m.end())) && text.charAt(m.end()) < 128 ? " " : "")));
    }

    /** 되돌리면 그대로 이 값이 되는 이름 */
    String measure(String value) { return alias(value, value); }

    /** 모델이 준 글. 모르는 이름은 대문자로만 바꿔 그대로 둔다 */
    String restore(String text) {
        if (text == null || numberOf.isEmpty() && !ALIAS.matcher(text).find()) return text;
        return ALIAS.matcher(text).replaceAll(m -> {
            String a = m.group().toUpperCase(Locale.ROOT);
            return Matcher.quoteReplacement(numberOf.getOrDefault(a, a));
        });
    }

    /** 도구 인자. 글로 된 값만 되돌린다. 목록이나 묶음을 받는 인자는 지금 없고, 생기면 여기도 고친다 (AiNumberAliasTest가 지킴) */
    Map<String, Object> restore(Map<String, Object> args) {
        if (args == null || args.values().stream().noneMatch(String.class::isInstance)) return args;
        Map<String, Object> out = new java.util.LinkedHashMap<>(args);
        out.replaceAll((k, v) -> v instanceof String s ? restore(s) : v);
        return out;
    }

    /** 되돌릴 때는 자료에 있는 모양을 쓴다. 자료에 없으면 사람이 처음 적은 그대로 */
    private String alias(String written, String key) {
        String a = aliasOf.computeIfAbsent(key, k -> name());
        if (written.equals(key)) numberOf.put(a, written);
        else numberOf.putIfAbsent(a, written);
        return a;
    }

    private static String key(String written) { return DASH.matcher(written.toUpperCase(Locale.ROOT)).replaceAll("-"); }

    private static String digits(String written) { return written.replace("-", ""); }

    /** 이 실행의 다른 이름과 두 글자 이상 다른 새 이름 */
    private String name() {
        while (true) {
            char[] c = new char[4];
            int digit = random.nextInt(4);
            for (int i = 0; i < 4; i++) c[i] = i == digit ? DIGITS.charAt(random.nextInt(DIGITS.length())) : LETTERS.charAt(random.nextInt(LETTERS.length()));
            String a = PREFIX + new String(c);
            if (numberOf.keySet().stream().allMatch(b -> differs(a, b) >= 2)) return a;
        }
    }

    private static int differs(String a, String b) {
        int n = 0;
        for (int i = 0; i < a.length(); i++) if (a.charAt(i) != b.charAt(i)) n++;
        return n;
    }
}
