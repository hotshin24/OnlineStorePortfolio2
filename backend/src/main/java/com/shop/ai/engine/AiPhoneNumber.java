package com.shop.ai.engine;

import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 전화번호 모양 (구현 IM-1030). 두 곳에서 쓴다: 질문을 받을 때 거절하고, 모델에 보내기 바로 앞에서 남은 것을 가린다.
 * 휴대폰은 사이에 무엇이 끼어도(빈칸, 점, 괄호, 빗금, 긴 줄표) 보고, 집·회사 전화는 끊어 적은 것만 본다. 주문번호, 날짜, 시각의 소수점 아래는 전화번호가 아니다.
 */
public final class AiPhoneNumber {
    public static final String HIDDEN = "[전화번호]";
    /** 전화번호로 보지 않는 것: 주문번호 모양과 거기서 나온 번호, 회원번호, 실행 번호(UUID) */
    private static final String NOT = "(?<![A-Za-z0-9])(?:[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}|[A-Z]?20[0-9]{6}-[A-Z0-9]{3,9}(?:-C[0-9]{3})?|M[0-9]{10})(?![A-Za-z0-9])";
    private static final String LINE = "(?<![0-9])(?<![0-9][.-])(?:0(?:2|[3-6][1-5]|70|80|50[0-9]?)|[+]82[ .-]{0,2}(?:2|[3-6][1-5]|70))[ .)-]{1,3}[0-9]{3,4}[ .-]{1,2}[0-9]{4}(?![0-9])";
    /** 받을 때는 쉼표로 끊은 것도 보고, 보낼 때는 숫자 목록을 가리지 않게 쉼표는 잇지 않는다 */
    private static final Pattern ASKED = phone("[^\\p{L}\\p{N}\"]{0,3}"), SENT = phone("[^\\p{L}\\p{N}\",]{0,3}");
    private static final Pattern BETWEEN = Pattern.compile("(?<=[0-9]) ?(?:다시|대시|의|에) ?(?=[0-9])");
    private static final Pattern DASH = Pattern.compile("[\\p{Pd}\\u2212\\u00B7\\u30FB\\u318D\\u119E\\u2022]");
    private static final Pattern SPACE = Pattern.compile("[\\p{Z}\\s]");
    private static final Pattern UNSEEN = Pattern.compile("\\p{Cf}");

    private AiPhoneNumber() {}

    /** @param gap 숫자 사이에 끼어도 되는 것. 나라 번호는 +가 있을 때만 본다. 82로 시작하는 송장번호가 있다 */
    private static Pattern phone(String gap) {
        return Pattern.compile("(" + NOT + ")|(?<![0-9])(?<![0-9][.])(?:0|[+]" + gap + "82" + gap + "0?" + gap + ")1[016789](?:" + gap + "[0-9]){7,8}(?![0-9])|" + LINE);
    }

    /** 전각 숫자, 긴 줄표, 가운뎃점, 보이지 않는 글자, "010 다시 1234"를 한 모양으로 */
    public static String plain(String text) {
        String s = UNSEEN.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC)).replaceAll("");
        return BETWEEN.matcher(SPACE.matcher(DASH.matcher(s).replaceAll("-")).replaceAll(" ")).replaceAll("-");
    }

    /** @param plain {@link #plain}을 지난 글 */
    public static boolean in(String plain) {
        Matcher m = ASKED.matcher(plain);
        while (m.find()) if (m.group(1) == null) return true;
        return false;
    }

    /** 모델에 보낼 글에서 전화번호 모양만 바꾼다. 나머지 글자는 그대로다 */
    public static String hide(String text) {
        return SENT.matcher(text).replaceAll(r -> r.group(1) == null ? Matcher.quoteReplacement(HIDDEN) : Matcher.quoteReplacement(r.group()));
    }
}
