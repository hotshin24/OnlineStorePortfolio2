package com.shop.ai.search;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 글에 적힌 금액. 300,000 = 30만 = 300k = 0.3m, 1만 5천 = 15,000 */
public final class Amounts {

    private static final Pattern MAN = Pattern.compile("([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*만(?:\\s*([0-9]{1,4})\\s*(천)?)?");
    private static final Pattern PLAIN = Pattern.compile("([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*(k|m|million|thousand|천)?(?![a-z])");

    private Amounts() {}

    /** 만 단위로 적은 것을 숫자로 바꾼 글 */
    public static String spelledOut(String s) {
        return MAN.matcher(s).replaceAll(m -> " " + man(m).toPlainString() + " ");
    }

    private static BigDecimal man(java.util.regex.MatchResult m) {
        BigDecimal v = number(m.group(1)).multiply(BigDecimal.valueOf(10_000));
        if (m.group(2) != null) v = v.add(number(m.group(2)).multiply(BigDecimal.valueOf(m.group(3) == null ? 1 : 1_000)));
        return v.stripTrailingZeros().scale() < 0 ? v.setScale(0) : v.stripTrailingZeros();
    }

    public static Set<Long> in(String s) {
        Set<Long> out = new HashSet<>();
        Matcher m = PLAIN.matcher(spelledOut(s.toLowerCase(Locale.ROOT)));
        while (m.find()) {
            long unit = m.group(2) == null ? 1 : m.group(2).startsWith("m") ? 1_000_000 : 1_000;
            out.add(number(m.group(1)).multiply(BigDecimal.valueOf(unit)).longValue());
        }
        return out;
    }

    private static BigDecimal number(String s) { return new BigDecimal(s.replace(",", "")); }
}
