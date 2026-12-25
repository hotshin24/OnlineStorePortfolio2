package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 낱말로 쓴 수를 숫자로 바꾼다 (HX-1): "다섯 건" = 5건, "백이십육만 원" = 1260000원, "five coats" = 5 coats, 전각 숫자.
 * 막을 낱말을 모으는 것이 아니다. 숫자로 바꾼 뒤에는 "5건"과 똑같이 이번 실행의 자료와 맞대어, 자료에 있으면 남고 없으면 빠진다.
 * 배수와 어림("두 배", "절반", "half price", "dozens")은 바꿀 숫자가 없으므로 자료의 비율이나 건수가 받쳐 주는지를 따로 본다({@link #vague}).
 */
final class SpokenNumbers {

    // ---- 우리말

    private static final Map<String, Integer> TENS = Map.of("열", 10, "스물", 20, "스무", 20, "서른", 30, "마흔", 40, "쉰", 50, "예순", 60, "일흔", 70, "여든", 80, "아흔", 90);
    private static final Map<String, Integer> ONES = Map.ofEntries(Map.entry("한", 1), Map.entry("하나", 1), Map.entry("두", 2), Map.entry("둘", 2), Map.entry("세", 3), Map.entry("셋", 3), Map.entry("석", 3), Map.entry("네", 4), Map.entry("넷", 4), Map.entry("넉", 4),
            Map.entry("다섯", 5), Map.entry("여섯", 6), Map.entry("일곱", 7), Map.entry("여덟", 8), Map.entry("아홉", 9));
    private static final String UNIT = "(?:건|개(?!월)|명|벌|장(?!바구니)|켤레|곳|종류|분(?![가-힣])|퍼센트|프로|%)";
    private static final Pattern NATIVE = Pattern.compile("(?<![가-힣])(열|스물|스무|서른|마흔|쉰|예순|일흔|여든|아흔)?(하나|한|둘|두|셋|세|석|넷|네|넉|다섯|여섯|일곱|여덟|아홉)? ?(" + UNIT + ")");
    private static final Pattern SINO = Pattern.compile("(?<![가-힣0-9])([일이삼사오육륙칠팔구십백천만억]+)(?: ?(원)| ?(" + UNIT + ")| ?(위)(?![가-힣]*[하치]))");
    private static final String DIGITS = "일이삼사오육칠팔구";

    // ---- 영어

    private static final Map<String, Integer> WORDS = Map.ofEntries(Map.entry("two", 2), Map.entry("three", 3), Map.entry("four", 4), Map.entry("five", 5), Map.entry("six", 6), Map.entry("seven", 7), Map.entry("eight", 8), Map.entry("nine", 9), Map.entry("ten", 10),
            Map.entry("eleven", 11), Map.entry("twelve", 12), Map.entry("thirteen", 13), Map.entry("fourteen", 14), Map.entry("fifteen", 15), Map.entry("sixteen", 16), Map.entry("seventeen", 17), Map.entry("eighteen", 18), Map.entry("nineteen", 19),
            Map.entry("twenty", 20), Map.entry("thirty", 30), Map.entry("forty", 40), Map.entry("fifty", 50), Map.entry("sixty", 60), Map.entry("seventy", 70), Map.entry("eighty", 80), Map.entry("ninety", 90), Map.entry("one", 1), Map.entry("a", 1));
    private static final String SMALL = String.join("|", WORDS.keySet().stream().filter(w -> !w.equals("a")).sorted(java.util.Comparator.comparingInt(String::length).reversed()).toList());
    private static final Pattern ENGLISH = Pattern.compile("(?i)(?<![\\w-])((?:a|" + SMALL + ")(?:[- ](?:and )?(?:" + SMALL + "|hundred|thousand|million)\\b)*)(?![\\w-])");
    /** 뒤에 오면 상품이나 값을 센 말이 아닌 것: "two in one", "all four seasons", "in two ways" */
    private static final Pattern NOT_COUNT = Pattern.compile("(?i)^ (?:in one|of a kind|(?:\\w+ )?(?:seasons?|ways?|things?|reasons?|steps?|ideas?|questions?|words?|sides?|tones?|times|looks?|moods?|occasions?)\\b)");
    private static final Pattern DOZEN = Pattern.compile("(?i)\\b(?:(half a )|a |one )dozen\\b");
    private static final Pattern ONLY_ONE = Pattern.compile("(?i)\\b(?:only|just|exactly|found|have) (?:the )?$");

    private SpokenNumbers() {}

    /** @param counts 자료의 목록을 센 수(컬러 2개, 코디의 부위 3개). 이 수를 낱말로 말한 것은 맞는 말이라 그대로 둔다 */
    static String digits(String text, Set<BigDecimal> counts) {
        String s = DOZEN.matcher(ascii(text)).replaceAll(m -> m.group(1) != null ? "6" : "12");
        s = SINO.matcher(s).replaceAll(m -> {
            String w = m.group(1), unit = m.group().substring(w.length());
            if (m.group(2) == null && (w.length() == 1 || w.equals("이천") || w.equals("일이") || w.equals("이삼") || w.equals("삼사"))) return Matcher.quoteReplacement(m.group());   // "이 건", "이천 창고", "이삼 일"
            Long v = sino(w);
            return Matcher.quoteReplacement(v == null || counts.contains(BigDecimal.valueOf(v)) ? m.group() : v + unit);
        });
        s = NATIVE.matcher(s).replaceAll(m -> {
            if (m.group(1) == null && m.group(2) == null) return Matcher.quoteReplacement(m.group());
            int v = (m.group(1) == null ? 0 : TENS.get(m.group(1))) + (m.group(2) == null ? 0 : ONES.get(m.group(2)));
            if (v == 1 && !m.group(3).equals("건") && !m.group(3).equals("명")) return Matcher.quoteReplacement(m.group());   // "코디 한 벌", "한 개 담을까요"
            return Matcher.quoteReplacement(counts.contains(BigDecimal.valueOf(v)) || none(m) ? m.group() : v + m.group(3));
        });
        String t = s;
        return ENGLISH.matcher(s).replaceAll(m -> {
            String w = m.group(1).toLowerCase(Locale.ROOT);
            boolean big = w.matches(".*\\b(?:hundred|thousand|million)\\b.*");
            if (w.equals("a") || !big && w.startsWith("a ") || !big && NOT_COUNT.matcher(t.substring(m.end())).find()) return Matcher.quoteReplacement(m.group());
            if (w.equals("one") && !ONLY_ONE.matcher(t.substring(0, m.start())).find()) return m.group();   // "this one", "the one in black"
            BigDecimal v = BigDecimal.valueOf(english(w));
            return counts.contains(v) ? m.group() : v.toPlainString();
        });
    }

    /** "한 건도 없습니다"는 하나를 센 말이 아니다 */
    private static boolean none(MatchResult m) { return m.group(1) == null && m.group(2).equals("한"); }

    private static String ascii(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            out.append(Character.isDigit(c) ? (char) ('0' + Character.digit(c, 10)) : c == '，' && i > 0 && Character.isDigit(s.charAt(i - 1)) ? ',' : c == '％' ? '%' : c == '．' && i > 0 && Character.isDigit(s.charAt(i - 1)) ? '.' : c);
        }
        return out.toString();
    }

    /** 백이십육만 = 1,260,000. 차례가 맞지 않으면 null */
    private static Long sino(String w) {
        long total = 0, part = 0, digit = 0;
        for (char c : w.replace('륙', '육').toCharArray()) {
            int d = DIGITS.indexOf(c);
            if (d >= 0) {
                if (digit != 0) return null;
                digit = d + 1;
                continue;
            }
            long unit = switch (c) { case '십' -> 10; case '백' -> 100; case '천' -> 1_000; case '만' -> 10_000; default -> 100_000_000; };
            if (unit < 10_000) part += Math.max(digit, 1) * unit;
            else {
                total += Math.max(part + digit, 1) * unit;
                part = 0;
            }
            digit = 0;
        }
        return total + part + digit;
    }

    private static long english(String w) {
        long total = 0, part = 0;
        for (String x : w.split("[- ]+")) switch (x) {
            case "and" -> {}
            case "hundred" -> part = Math.max(part, 1) * 100;
            case "thousand", "million" -> {
                total += Math.max(part, 1) * (x.equals("thousand") ? 1_000 : 1_000_000);
                part = 0;
            }
            default -> part += WORDS.get(x);
        }
        return total + part;
    }

    // ---- 배수와 어림

    private static final Pattern HALF = Pattern.compile("(?i)\\bhalf[- ](?:price|off)\\b|\\bhalf (?:the|of|as)\\b|\\b(?:by|in) half\\b|\\bhalved\\b|절반|반값|반으로 (?:줄|떨)|반토막"), OTHER_PART = Pattern.compile("(?i)\\b(?:a |one[- ])?(third|quarter)[- ](?:off|less|more|of)\\b");
    private static final Pattern TIMES = Pattern.compile("(?i)\\b(twice|double[sd]?|triple[sd]?)\\b(?=(?: (?:the|as|in|since|to|from|that|what)\\b|[.,!?]|$))|(?<![가-힣])(두|세|네|다섯|열|몇|수|[0-9]+) ?배(?![가-힣]*송)");
    private static final Pattern MANY = Pattern.compile("(?i)\\b(dozens|scores|hundreds|thousands)\\b|(?<![가-힣])(수십|수백|수천|수만|몇십|몇백) ?(?:건|개|명|벌|장|켤레|종|가지)");
    private static final Map<String, Integer> LEAST = Map.of("dozens", 24, "scores", 40, "hundreds", 200, "thousands", 2_000, "수십", 20, "수백", 200, "수천", 2_000, "수만", 20_000, "몇십", 20, "몇백", 200);

    /** 배수나 어림한 수를 말했는데 자료가 받쳐 주지 않는가. 비율은 이름이 Rt로 끝나는 값과, 건수는 가장 큰 전체 건수와 맞댄다 */
    static boolean vague(String text, Collection<Outcome> outcomes) {
        Set<BigDecimal> rates = new HashSet<>();
        long most = 0;
        for (Outcome o : outcomes) if (o.ok()) {
            most = Math.max(most, Math.max(o.totalCnt(), o.rows().size()));
            rates(o.summary(), rates);
            o.rows().forEach(r -> rates(r, rates));
        }
        if (HALF.matcher(text).find() && !rates.contains(BigDecimal.valueOf(50))) return true;
        for (Matcher m = OTHER_PART.matcher(text); m.find(); ) if (!rates.contains(BigDecimal.valueOf(m.group(1).equalsIgnoreCase("third") ? 33 : 25))) return true;
        for (Matcher m = TIMES.matcher(text); m.find(); ) {
            String w = (m.group(1) != null ? m.group(1) : m.group(2)).toLowerCase(Locale.ROOT);
            int x = w.startsWith("t") && w.contains("ripl") || w.equals("세") ? 3 : w.equals("네") ? 4 : w.equals("다섯") ? 5 : w.equals("열") ? 10 : w.matches("[0-9]{1,4}") ? Integer.parseInt(w) : w.equals("몇") || w.equals("수") ? -1 : 2;
            if (x < 0 || !rates.contains(BigDecimal.valueOf((x - 1) * 100L))) return true;   // 두 배 = 100% 늘어남
        }
        for (Matcher m = MANY.matcher(text); m.find(); ) if (most < LEAST.get((m.group(1) != null ? m.group(1) : m.group(2)).toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    private static void rates(Map<String, Object> values, Set<BigDecimal> out) {
        values.forEach((k, v) -> { if (k.endsWith("Rt") && v instanceof Number n) out.add(new BigDecimal(n.toString()).abs().setScale(0, java.math.RoundingMode.HALF_UP)); });
    }

    /** 자료에 든 목록의 크기: 그 상품의 컬러 수, 사이즈 수 */
    static Set<BigDecimal> counts(Collection<Outcome> outcomes) {
        Set<BigDecimal> out = new HashSet<>();
        for (Outcome o : outcomes) if (o.ok()) for (Map<String, Object> r : o.rows()) r.values().forEach(v -> { if (v instanceof Collection<?> l) out.add(BigDecimal.valueOf(l.size())); });
        return out;
    }

}
