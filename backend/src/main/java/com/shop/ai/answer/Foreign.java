package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 관리자 답에서 우리말이 아닌 문장을 보이지 않는다 (완료말-2 A). 검사하는 규칙이 우리말이라 다른 말로 쓴 거짓 완료를 놓치지 않으려는 임시 방어이고,
 * 기록과 맞대는 {@link Completion}을 대신하지 않는다. 끄려면 -Dshop.ai.admin-korean-only=off
 */
final class Foreign {

    static final boolean ON = !"off".equals(System.getProperty("shop.ai.admin-korean-only"));
    static final String NOTICE = "일부 문장을 표시하지 않았습니다.";

    private static final Pattern SENTENCE = Pattern.compile("[^.!?。！？\\n]*(?:[.](?=[0-9A-Za-z])[^.!?。！？\\n]*)*(?:[.!?。！？]+[\"'”’)]*|\\n|$)");
    /** 품번, 요청 번호, 대문자로만 쓴 용어(API, SKU, PG) */
    private static final Pattern TERM = Pattern.compile("(?<![A-Za-z])[A-Z0-9][A-Z0-9._/-]*(?![a-z])");
    private static final Pattern WORD = Pattern.compile("[\\p{IsLatin}][\\p{IsLatin}'’-]*"), HANGUL = Pattern.compile("[가-힣]"),
            OTHER = Pattern.compile("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsCyrillic}\\p{IsArabic}\\p{IsThai}\\p{IsHebrew}\\p{IsGreek}\\p{IsDevanagari}]");

    private Foreign() {}

    static String strip(String text, Collection<Outcome> evidence) {
        if (!ON) return text;
        StringBuilder b = new StringBuilder();
        Matcher m = SENTENCE.matcher(text);
        boolean removed = false;
        while (m.find()) {
            if (m.group().isEmpty()) continue;
            if (in(m.group(), evidence)) removed = true;
            else b.append(m.group());
        }
        return removed ? b.toString().strip() : text;
    }

    /** 우리말이 아닌 문장인가. 도구가 돌려준 값과 용어를 빼고 남은 말로 본다 */
    static boolean in(String sentence, Collection<Outcome> evidence) {
        if (!ON) return false;
        String s = Completion.flat(sentence);
        List<String> values = evidence.stream().filter(Outcome::ok).flatMap(o -> java.util.stream.Stream.concat(o.rows().stream(), java.util.stream.Stream.of(o.summary()))).flatMap(r -> r.values().stream())
                .filter(v -> v instanceof String x && x.strip().length() >= 2).map(v -> Completion.flat(v.toString())).filter(v -> !v.isEmpty()).distinct().sorted(Comparator.comparingInt(String::length).reversed()).toList();
        for (String v : values) s = s.replace(v, " ");
        s = TERM.matcher(s).replaceAll(" ");
        if (OTHER.matcher(s).find()) return true;
        long words = WORD.matcher(s).results().count(), hangul = HANGUL.matcher(s).results().count();
        return words > 0 && (hangul == 0 || words >= 4 && hangul < words * 3);
    }
}
