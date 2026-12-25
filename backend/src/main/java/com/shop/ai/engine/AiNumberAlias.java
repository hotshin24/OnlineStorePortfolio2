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

    /** 우리가 붙인 때와 화면, 품번, 이미 바꾼 이름. 이것만 남기고 고객이 쓴 수는 모두 바꾼다 */
    private static final String KEEP = "\\[지금 20[0-9]{2}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2} KST[^\\]]*\\]|REF-[A-Z0-9]+|(?<![A-Z0-9])[A-Z]{2}[0-9]{2}[A-Z]{4}[0-9]{3}(?![0-9A-Z])";
    /** 자릿수를 나누는 쉼표가 든 수와 소수는 한 덩어리. 전각 숫자도 숫자다 */
    private static final String ANY_NUMBER = "\\p{Nd}+(?:,\\p{Nd}{3}(?!\\p{Nd}))*(?:\\.\\p{Nd}+)?";
    /** 말로 쓴 수. 값으로 바꾸지 않고 가리기만 한다: 모델이 숫자로 적어 달라고 되묻는다 */
    private static final String SPOKEN = "(?<![A-Z])(?:(?:one |a )?hundred(?: and)?[ -]?)?(?:twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)(?:[ -]?(?:one|two|three|four|five|six|seven|eight|nine))?(?![A-Z])|(?<![A-Z])(?:one |a )hundred(?![A-Z])"
            + "|(?:스물|서른|마흔|쉰|예순|일흔|여든|아흔)(?:하나|한|둘|두|셋|세|넷|네|다섯|여섯|일곱|여덟|아홉)?|(?<![가-힣])[이삼사오육칠팔구]?백 ?[일이삼사오육칠팔구]?십? ?[일이삼사오육칠팔구]?(?= ?(?:cm|센|인치|이에|이야|이고|정도|이요))|(?<![가-힣])[이삼사오육칠팔구]십[일이삼사오육칠팔구]?";
    private static final Pattern MEASURE = Pattern.compile("(?i)(?<keep>" + KEEP + ")|(?<number>" + ANY_NUMBER + ")|(?<spoken>" + SPOKEN + ")");
    /** 치수를 받지 않는 고객 도우미에서도 몸 치수로 보이는 수: 몸을 말하는 낱말 뒤, 길이나 무게 단위 앞, 셋을 이어 적은 것. 가격과 품번은 그대로 두어야 상품을 찾는다 */
    private static final String SMALL = "\\p{Nd}{1,3}(?:\\.\\p{Nd}{1,2})?(?!\\p{Nd}|,\\p{Nd})(?! ?(?:만|천|원|won|krw|usd|dollars?|%))";
    private static final String AFTER_BODY = "(?<=(?:chest|bust|waist|hips?|height|weight|weigh|tall|shoulders?|inseam|bra|foot|feet|thighs?|neck|arms?|calf|calves|measurements?|around|가슴|둘레|허리|엉덩이|허벅지|종아리|목|팔|키|몸무게|체중|어깨|발길이|발볼|치수|신체)[^\\p{Nd}\\n]{0,12})(?<!(?:under|over|below|above|than) )";
    private static final String UNIT = " ?(?:cm|mm|met(?:er|re)s?|m(?![a-z])|m\\p{Nd}|kg|kilos?|lbs?|pounds?|inch|inches|in(?![a-z])|ft|feet|foot|['\"\u2019\u2032\u2033]|센티|센치|킬로|키로|인치|tall|의 ?\\p{Nd}{2})", TWO = "\\p{Nd}{2,3}", SEP = "(?:[-/ ,]|, ?| and |, and | x )", END = "(?!\\p{Nd})", START = "(?<!\\p{Nd})";
    private static final Pattern BODY = Pattern.compile("(?i)(?<keep>" + KEEP + ")|(?<number>" + AFTER_BODY + SMALL
            + "|(?<![\\p{Nd},.])" + SMALL + "(?=(?:[-~] ?\\p{Nd}{1,3}(?:\\.\\p{Nd})?)?" + UNIT + ")|(?<=\\p{Nd}(?:m|의|의 ))\\p{Nd}{2}" + END   // 96cm, 95-97 cm, 1m75
            + "|(?<![\\p{Nd},.])" + TWO + "(?=/" + TWO + END + ")|(?<=" + START + TWO + "/)" + TWO + END                              // 175/65
            + "|(?<![\\p{Nd},.])" + TWO + "(?=" + SEP + TWO + SEP + TWO + END + ")|(?<=" + START + TWO + SEP + ")" + TWO + "(?=" + SEP + TWO + END + ")|(?<=" + START + TWO + SEP + TWO + SEP + ")" + TWO + END   // 96-64-92
            + ")|(?<spoken>" + AFTER_BODY + "(?:" + SPOKEN + "))");

    private static final Pattern DIGITS_ONLY = Pattern.compile("(?<![A-Za-z0-9.-])[0-9]+(?:\\.[0-9]+)?(?![A-Za-z0-9-]|\\.[0-9])");

    private final RandomGenerator random;
    private final java.util.Set<String> measured = new java.util.HashSet<>();
    private final Map<String, String> aliasOf = new HashMap<>(), numberOf = new HashMap<>();

    AiNumberAlias() { this(new SecureRandom()); }

    AiNumberAlias(RandomGenerator random) { this.random = random; }

    /** 모델에 보낼 글. 같은 번호는 이 실행에서 늘 같은 이름이다(사람이 소문자나 빈칸으로 적은 것도). 번호가 없으면 받은 글 그대로 */
    String hide(String text) {
        if (text == null) return null;
        String s = NUMBER.matcher(text).replaceAll(m -> Matcher.quoteReplacement(m.group("invoice") == null ? alias(m.group(), key(m.group())) : alias(m.group(), digits(m.group()))));
        return BARE_INVOICE.matcher(s).replaceAll(m -> Matcher.quoteReplacement(aliasOf.getOrDefault(digits(m.group()), m.group())));
    }

    /**
     * 치수를 받는 도구가 있는 도우미: 고객이 쓴 글의 수를 모두 바꾼다. 어떤 수가 치수인지 고르려 하면 놓치는 모양이 생긴다.
     * 모델은 이름을 도구에 넘기고 계산은 서버가 진짜 값으로 한다. 치수가 아닌 수가 바뀌어도 답에서 되돌아온다 (AI-114)
     */
    String hideAllNumbers(String text) { return replace(MEASURE, text); }

    /** 치수를 받지 않는 고객 도우미: 몸 치수로 보이는 수만 */
    String hideBody(String text) { return replace(BODY, text); }

    private String replace(Pattern p, String text) {
        return p.matcher(text).replaceAll(m -> {
            if (m.group("keep") != null) return Matcher.quoteReplacement(m.group());
            if (m.group("spoken") != null) return "(a number in words)";
            // 이름에 영문이나 숫자가 이어지면 되돌릴 때 다른 이름으로 본다. 붙어 있으면 한 칸 띄운다
            String s = measure(java.text.Normalizer.normalize(m.group(), java.text.Normalizer.Form.NFKC));
            return Matcher.quoteReplacement((m.start() > 0 && glued(text.charAt(m.start() - 1)) ? " " : "") + s + (m.end() < text.length() && glued(text.charAt(m.end())) ? " " : ""));
        });
    }

    private static boolean glued(char c) { return c < 128 && Character.isLetterOrDigit(c); }

    /**
     * 도구 결과의 조건. 모델이 임시 이름을 글 인자에 넣으면 관문이 진짜 값으로 되돌려 찾고 그 글이 조건으로 돌아온다. 이 실행에서 이름을 준 치수는 그때도 이름으로 보낸다
     */
    Object hideAgain(Object v) {
        if (measured.isEmpty()) return v;
        if (v instanceof Map<?, ?> m) {
            Map<Object, Object> out = new java.util.LinkedHashMap<>();
            m.forEach((k, x) -> out.put(k, hideAgain(x)));
            return out;
        }
        if (v instanceof java.util.Collection<?> c) return c.stream().map(this::hideAgain).toList();
        return v instanceof String s ? DIGITS_ONLY.matcher(s).replaceAll(m -> Matcher.quoteReplacement(measured.contains(m.group()) ? aliasOf.get(m.group()) : m.group())) : v;
    }

    /** 되돌리면 그대로 이 값이 되는 이름 */
    String measure(String value) {
        measured.add(value);
        return alias(value, value);
    }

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
