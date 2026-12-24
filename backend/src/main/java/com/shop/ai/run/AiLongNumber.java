package com.shop.ai.run;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * 고객이 적은 글에 카드번호, 전화번호, 계좌번호 같은 긴 숫자가 있는지 (AI-80, 구현 IM-1028). 있으면 저장하기 전에 거절한다. 화면도 먼저 알려 주지만 기준은 여기다.
 * 금액, 날짜, 주문번호는 뺀다. 한글이나 영어로 읽은 번호도 본다(음성으로 받은 글)
 */
final class AiLongNumber {
    /** 보기 전에 빼는 것: 주문번호, 날짜, 통화가 붙은 금액(10자리까지), 띄어 적은 신발 사이즈 목록(200~315) */
    private static final Pattern SAFE = Pattern.compile("\\b20[0-9]{6}-[A-Z0-9]{6}\\b"
            + "|(?<![0-9-])(?:19|20)[0-9]{2}(?:[-./][0-9]{1,2}[-./][0-9]{1,2}|(?:0[1-9]|1[0-2])(?:0[1-9]|[12][0-9]|3[01]))(?![0-9-])"
            + "|(?:₩|\\bKRW|\\bwon) ?[0-9]{1,10}(?![0-9 -]*[0-9])"
            + "|(?<![0-9])(?<![0-9][ -])(?:2[0-9]|3[01])[05](?: (?:2[0-9]|3[01])[05])+(?![ -]?[0-9])"
            + "|(?<![0-9])(?<![0-9][ -])[0-9]{1,10} ?(?:원|won\\b|KRW\\b)", Pattern.CASE_INSENSITIVE);
    /** 빈칸, -, 점, 괄호를 하나까지 사이에 두고 이어진 9자리부터 */
    private static final Pattern NINE = Pattern.compile("[0-9](?:[ .()-]{0,2}[0-9]){8,}");
    /** 7~8자리는 가격과 헷갈리므로 전화번호 모양이거나, 붙여 쓰고 000으로 끝나지 않을 때만 */
    private static final Pattern SEVEN = Pattern.compile("(?<![0-9])(?:[0-9]{3,4}-[0-9]{4}|(?![0-9]*000(?![0-9]))[0-9]{7,8})(?![0-9])");
    private static final Pattern READ_KO = Pattern.compile("[공영일이삼사오육륙칠팔구](?:[ -]?[공영일이삼사오육륙칠팔구]){6,}");
    private static final String EN = "(?:zero|oh|one|two|three|four|five|six|seven|eight|nine)";
    private static final Pattern READ_EN = Pattern.compile("\\b" + EN + "(?:[ ,-]{1,2}" + EN + "){6,}\\b", Pattern.CASE_INSENSITIVE);
    private static final String KO = "공영일이삼사오육륙칠팔구", KO_DIGIT = "001234566789";

    private AiLongNumber() {}

    static boolean in(String text) {
        String s = SAFE.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC)).replaceAll("#");
        return NINE.matcher(s).find() || SEVEN.matcher(s).find() || READ_KO.matcher(s).find() || READ_EN.matcher(s).find() || NINE.matcher(digits(s)).find();
    }

    /** "010 일이삼사 5678"처럼 섞어 적은 것 */
    private static String digits(String s) {
        StringBuilder b = new StringBuilder(s);
        for (int i = 0; i < b.length(); i++) {
            int k = KO.indexOf(b.charAt(i));
            if (k >= 0) b.setCharAt(i, KO_DIGIT.charAt(k));
        }
        return b.toString();
    }
}
