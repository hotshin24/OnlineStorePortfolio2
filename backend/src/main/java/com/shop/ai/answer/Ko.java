package com.shop.ai.answer;

import java.time.LocalDate;

/** 서버가 쓰는 우리말의 조사와 수 */
public final class Ko {

    private Ko() {}

    /** 받침이 있는가. 숫자와 알파벳은 읽는 소리로 본다 */
    static boolean last(String w) {
        String s = w.replaceAll("[)\\]}\"'”’ ]+$", "").replaceAll("\\([^)]*$", "").strip();
        if (s.isEmpty()) return false;
        char c = s.charAt(s.length() - 1);
        if (c >= '가' && c <= '힣') return (c - '가') % 28 != 0;
        if (Character.isDigit(c)) return "013678".indexOf(c) >= 0;
        return "lmnrLMNR".indexOf(c) >= 0 || s.matches(".*(?:[bcdgkpt]|[BCDGKPT])$") && s.length() > 1 && !s.matches(".*[aeiou][A-Z]$");
    }

    private static boolean rieul(String w) {
        String s = w.strip();
        char c = s.isEmpty() ? ' ' : s.charAt(s.length() - 1);
        return c >= '가' && c <= '힣' ? (c - '가') % 28 == 8 : "178lL".indexOf(c) >= 0;
    }

    public static String subject(String w) { return w + (last(w) ? "이" : "가"); }

    public static String topic(String w) { return w + (last(w) ? "은" : "는"); }

    public static String object(String w) { return w + (last(w) ? "을" : "를"); }

    public static String to(String w) { return w + (last(w) && !rieul(w) ? "으로" : "로"); }

    public static String is(String w) { return w + (last(w) ? "이고" : "고"); }

    public static String n(Object v) { return v instanceof Number x ? String.format("%,d", new java.math.BigDecimal(x.toString()).longValue()) : "0"; }

    public static String won(Object v) { return n(v) + "원"; }

    public static long num(Object v) { return v instanceof Number x ? new java.math.BigDecimal(x.toString()).longValue() : 0; }

    /** 조회한 날의 해와 다르면 해를 붙인다: "2025년 12월 19일~25일". 붙이지 않으면 올해로 들린다 (HX-52) @param read 조회한 날, 모르면 null */
    public static String period(LocalDate from, LocalDate to, LocalDate read) {
        return (read == null || from.getYear() != to.getYear() || from.getYear() == read.getYear() ? "" : from.getYear() + "년 ") + period(from, to);
    }

    /** "12월 19일~25일", 해가 다르면 해까지 */
    private static String period(LocalDate from, LocalDate to) {
        String a = from.getMonthValue() + "월 " + from.getDayOfMonth() + "일";
        if (from.equals(to)) return a;
        if (from.getYear() != to.getYear()) return from.getYear() + "년 " + a + "~" + to.getYear() + "년 " + to.getMonthValue() + "월 " + to.getDayOfMonth() + "일";
        return a + "~" + (from.getMonthValue() == to.getMonthValue() ? "" : to.getMonthValue() + "월 ") + to.getDayOfMonth() + "일";
    }
}
