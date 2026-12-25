package com.shop.review.domain;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 글에 든 연락처·계좌·웹 주소 모양 (PM-116 A). 하나라도 있으면 저장하되 숨긴 상태로 시작하고 작성자는 이의를 낼 수 있다.
 * 모양만 보므로 놓치거나 잘못 걸릴 수 있다. 그래서 거절이 아니라 숨김이다.
 */
public final class PersonalInfoPatterns {

    private static final String SEP = "[\\s.\\-·)]{0,3}";
    private static final List<Pattern> PATTERNS = List.of(
            Pattern.compile("(?<!\\d)01[016789]" + SEP + "\\d{3,4}" + SEP + "\\d{4}(?!\\d)"),          // 휴대폰
            Pattern.compile("(?<!\\d)0(?:2|[3-6]\\d|70)" + SEP + "\\d{3,4}" + SEP + "\\d{4}(?!\\d)"),   // 일반 전화
            Pattern.compile("(?<!\\d)\\d{2,6}-\\d{2,6}-\\d{2,7}(?:-\\d{1,3})?(?!\\d)"),                 // 계좌번호처럼 줄표로 나눈 숫자
            Pattern.compile("[\\w.+\\-]+@[\\w\\-]+\\.[\\w.\\-]+"),                                       // 이메일
            Pattern.compile("(?i)(?:https?://|www\\.)\\S+"),
            Pattern.compile("(?i)(?<![\\w@.])[a-z0-9\\-]{2,}\\.(?:com|net|org|kr|shop|store|me|io)(?![a-z0-9])"));

    private PersonalInfoPatterns() {}

    public static boolean found(String text) {
        if (text == null) return false;
        String t = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC);   // 전각 숫자로 피하는 것
        String body = DATE.matcher(t).replaceAll(" ");   // 2026-12-25 같은 날짜는 계좌번호 모양에서 뺌
        return PATTERNS.stream().anyMatch(p -> p.matcher(body).find());
    }

    private static final Pattern DATE = Pattern.compile("(?<!\\d)(?:19|20)\\d{2}-\\d{1,2}-\\d{1,2}(?!\\d)");
}
