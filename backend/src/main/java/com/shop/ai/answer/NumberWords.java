package com.shop.ai.answer;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 낱말로 쓴 수를 숫자로 바꾼다: 자료와 맞대는 검사가 "다섯 건"과 "백이십육만 원"도 보게 (HX-1). 화면의 글은 바꾸지 않는다 */
final class NumberWords {

    private NumberWords() {}

    private static final Map<String, Integer> ONES = Map.ofEntries(Map.entry("한", 1), Map.entry("두", 2), Map.entry("세", 3), Map.entry("네", 4), Map.entry("다섯", 5), Map.entry("여섯", 6), Map.entry("일곱", 7), Map.entry("여덟", 8), Map.entry("아홉", 9)),
            TENS = Map.ofEntries(Map.entry("열", 10), Map.entry("스물", 20), Map.entry("스무", 20), Map.entry("서른", 30), Map.entry("마흔", 40), Map.entry("쉰", 50), Map.entry("예순", 60), Map.entry("일흔", 70), Map.entry("여든", 80), Map.entry("아흔", 90));
    private static final Pattern NATIVE = Pattern.compile("(?<![가-힣])(열|스물|스무|서른|마흔|쉰|예순|일흔|여든|아흔)?(한|두|세|네|다섯|여섯|일곱|여덟|아홉)? ?(?=(?:건|장|벌|켤레|명|개(?!월))(?![가-힣]*(?:꺼번|번에)))"),
            SINO = Pattern.compile("(?<![가-힣0-9])(?<![0-9] )([일이삼사오육칠팔구십백천만억 ]*[일이삼사오육칠팔구십백천만억]) ?(?=(?:원|건|장|명|퍼센트|프로)(?![가-힣]*(?:래|인)))");
    private static final List<String> DIGIT = List.of("영", "일", "이", "삼", "사", "오", "육", "칠", "팔", "구");

    static String digits(String s) {
        s = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC);
        s = NATIVE.matcher(s).replaceAll(m -> m.group(1) == null && m.group(2) == null ? Matcher.quoteReplacement(m.group()) : String.valueOf((m.group(1) == null ? 0 : TENS.get(m.group(1))) + (m.group(2) == null ? 0 : ONES.get(m.group(2)))));
        return SINO.matcher(s).replaceAll(m -> {
            String w = m.group(1).replace(" ", "");
            return w.length() < 2 && !"십백천만억".contains(w) ? Matcher.quoteReplacement(m.group()) : String.valueOf(sino(w));
        });
    }

    private static long sino(String w) {
        long all = 0, part = 0, digit = 0;
        for (String c : w.split("")) {
            int d = DIGIT.indexOf(c);
            if (d >= 0) digit = d;
            else if (c.equals("만") || c.equals("억")) {
                part += digit;
                all += Math.max(part, 1) * (c.equals("만") ? 10_000L : 100_000_000L);
                part = digit = 0;
            } else {
                part += Math.max(digit, 1) * (c.equals("십") ? 10 : c.equals("백") ? 100 : 1000);
                digit = 0;
            }
        }
        return all + part + digit;
    }
}
