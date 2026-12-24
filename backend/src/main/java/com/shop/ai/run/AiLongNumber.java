package com.shop.ai.run;

import com.shop.ai.engine.AiPhoneNumber;

import java.util.regex.Pattern;

/**
 * 이용자가 적은 글에 카드번호, 전화번호, 계좌번호 같은 긴 숫자가 있는지 (AI-80, 구현 IM-1028, 관리자 질문은 IM-1030). 있으면 저장하기 전에 거절한다. 화면도 먼저 알려 주지만 기준은 여기다.
 * 금액, 날짜, 주문번호는 뺀다. 한글이나 영어로 읽은 번호도 본다(음성으로 받은 글).
 * 관리자는 업무 번호와 수량으로 묻는 일이 많아 회원번호, 결제번호, 요청 번호, 실행 번호(UUID), 송장번호, 바코드, 기간, 수량, 빈칸으로 늘어놓은 연도와 세 자리 수를 더 뺀다. 전화번호 모양이면 무엇이라고 적었든 막는다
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
    /** 관리자만 더 빼는 것. 송장번호와 바코드는 그 말과 함께 적었을 때만 */
    private static final Pattern WORK = Pattern.compile("(?<![A-Za-z0-9])(?:[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}|M[0-9]{10}|[A-Z]?20[0-9]{6}-[A-Z0-9]{3,9}(?:-C[0-9]{3})?|(?:PCR|PIB)-?20[0-9]{6}-[0-9]{2,3})(?![A-Za-z0-9])"
            + "|(?:송장|바코드)(?: ?번호)?[^0-9A-Za-z]{0,4}[1-9][0-9]{2,3}-?[0-9]{4}-?[0-9]{3,6}(?![0-9-])"
            + "|(?<![0-9-])(?:19|20)[0-9]{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12][0-9]|3[01]) ?[~-] ?(?:19|20)[0-9]{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12][0-9]|3[01])(?![0-9-])"
            + "|(?<![0-9])(?<![0-9][ -])(?:(?:19|20)[0-9]{2}(?: (?:19|20)[0-9]{2})+|[1-9][0-9]{2}(?: [1-9][0-9]{2})+)(?![ -]?[0-9])"
            + "|(?<![0-9-])(?:19|20)[0-9]{2}[-./](?:0?[1-9]|1[0-2])(?![0-9-])"
            + "|(?<![0-9-])(?:[1-9][0-9]{0,6}-)?[1-9][0-9]{0,6} ?(?:개|건|명|장|벌|원|%|퍼센트|만|천|년)", Pattern.CASE_INSENSITIVE);
    private static final Pattern FOUR = Pattern.compile("(?<![0-9])[0-9]{3,4}-[0-9]{4}(?![0-9])");
    /** 네 자리씩 네 묶음을 쉼표나 빗금으로 나눈 것. 업무 번호 목록과 구별하려고 카드번호의 검사 숫자가 맞을 때만 막는다 */
    private static final Pattern CARD = Pattern.compile("(?<![0-9])(?<![0-9] ?[,/] ?)[0-9]{4}(?: ?[,/] ?[0-9]{4}){3}(?![0-9])(?! ?[,/] ?[0-9]{4}(?![0-9]))");
    private static final String KO = "공영일이삼사오육륙칠팔구", KO_DIGIT = "001234566789";

    private AiLongNumber() {}

    static boolean in(String text) {
        String plain = AiPhoneNumber.plain(text), s = SAFE.matcher(plain).replaceAll("#");
        return phone(plain) || tooLong(s) || SEVEN.matcher(s).find();
    }

    /** 관리자 질문. 붙여 쓴 7~8자리는 금액이나 건수로 보고 통과시킨다 */
    static boolean inAdmin(String text) {
        String plain = AiPhoneNumber.plain(text), s = WORK.matcher(SAFE.matcher(WORK.matcher(plain).replaceAll("#")).replaceAll("#")).replaceAll("#");
        return phone(plain) || tooLong(s) || FOUR.matcher(s).find();
    }

    private static boolean phone(String plain) { return AiPhoneNumber.in(plain) || AiPhoneNumber.in(AiPhoneNumber.plain(digits(plain))); }

    private static boolean tooLong(String s) {
        return NINE.matcher(s).find() || READ_KO.matcher(s).find() || READ_EN.matcher(s).find() || NINE.matcher(digits(s)).find() || CARD.matcher(s).results().anyMatch(m -> cardNumber(m.group()));
    }

    /** 카드번호의 검사 숫자(룬 방식)가 맞고 연도 목록이 아닌지 */
    private static boolean cardNumber(String text) {
        if (text.matches("(?:(?:19|20)[0-9]{2}[ ,/]*){4}")) return false;
        String n = text.replaceAll("[^0-9]", "");
        int sum = 0;
        for (int i = 0; i < n.length(); i++) {
            int d = n.charAt(n.length() - 1 - i) - '0';
            if (i % 2 == 1 && (d *= 2) > 9) d -= 9;
            sum += d;
        }
        return sum % 10 == 0;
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
