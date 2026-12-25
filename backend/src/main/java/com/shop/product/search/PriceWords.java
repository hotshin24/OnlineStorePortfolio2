package com.shop.product.search;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 검색어 안의 값: "30만원 이하", "10만원대", "under 300,000". 1,000원보다 작은 수는 사이즈나 품번일 수 있어 값으로 보지 않는다 */
record PriceWords(StyleFinder.PriceRange range, String rest) {

    private static final String NUMBER = "([0-9]{1,9}(?:,[0-9]{3})*(?:\\.[0-9])?)", UNIT = " ?(만|천|k(?![a-z]))? ?(?:원|won|krw)?";
    private static final Pattern KO = Pattern.compile("(?<![0-9a-z.,])₩? ?" + NUMBER + UNIT + " ?(이하|미만|까지|이내|안으로|이상|초과|넘는|부터|대(?![가-힣]))(?:의|로)?");
    private static final Pattern EN = Pattern.compile("(?<![a-z])(under|below|less than|up to|within|at most|over|above|more than|at least|from) ?₩? ?" + NUMBER + UNIT);

    static PriceWords read(String query) {
        String s = SearchDictionary.plain(query);
        BigDecimal[] r = new BigDecimal[3];   // min, max, below
        s = take(KO, s, 1, 2, 3, r);
        s = take(EN, s, 2, 3, 1, r);
        return new PriceWords(new StyleFinder.PriceRange(r[0], r[1], r[2]), s);
    }

    private static String take(Pattern p, String s, int number, int unit, int word, BigDecimal[] r) {
        Matcher m = p.matcher(s);
        StringBuilder rest = new StringBuilder();
        while (m.find()) {
            String u = m.group(unit);
            BigDecimal step = BigDecimal.valueOf(u == null ? 1 : u.equals("만") ? 10_000 : 1_000), v = new BigDecimal(m.group(number).replace(",", "")).multiply(step);
            if (v.compareTo(BigDecimal.valueOf(1_000)) < 0) { m.appendReplacement(rest, Matcher.quoteReplacement(m.group())); continue; }
            switch (m.group(word)) {
                case "이하", "까지", "이내", "안으로", "up to", "within", "at most" -> r[1] = v;
                case "미만", "under", "below", "less than" -> r[2] = v;
                case "대" -> { r[0] = v; r[2] = v.add(width(v)); }
                default -> r[0] = v;
            }
            m.appendReplacement(rest, " ");
        }
        return m.appendTail(rest).toString();
    }

    /** "10만원대"는 20만원 앞까지, "15만원대"는 16만원 앞까지 */
    private static BigDecimal width(BigDecimal v) {
        BigDecimal w = BigDecimal.ONE;
        while (v.remainder(w.multiply(BigDecimal.TEN)).signum() == 0) w = w.multiply(BigDecimal.TEN);
        return w;
    }
}
