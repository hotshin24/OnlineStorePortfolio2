package com.shop.ai.engine;

import java.util.regex.Pattern;

/**
 * 모양으로 알아볼 수 있는 이메일, 인증정보, 주소 (결정 대기 25번 A). {@link AiPhoneNumber}와 같은 두 곳에서 쓴다: 질문을 받을 때 저장하기 전에 거절하고, 모델에 보내기 바로 앞에서 남은 것을 가린다.
 * <p>막지 못하는 것: 이름, 번지나 동·호가 없는 주소("역삼동 스타벅스 옆"), "비밀번호"라는 말 없이 적은 비밀번호. 글의 모양만으로는 보통 말과 가를 수 없다.
 */
public final class AiPrivateText {
    public static final String EMAIL_HIDDEN = "[이메일]", SECRET_HIDDEN = "[인증정보]", ADDRESS_HIDDEN = "[주소]";

    private static final Pattern EMAIL = Pattern.compile("(?<!\\\\)[A-Za-z0-9._%+-]+ ?(?:@|\\(at\\)|\\[at\\]|골뱅이) ?[A-Za-z0-9-]+(?: ?(?:[.]|\\(dot\\)|\\[dot\\]|닷|점) ?[A-Za-z0-9-]+)* ?(?:[.]|\\(dot\\)|\\[dot\\]|닷|점) ?(?:[A-Za-z]{2,}|컴|넷)",
            Pattern.CASE_INSENSITIVE);

    /** 토큰·API 키의 모양, 그리고 "비밀번호", "인증번호" 같은 말 바로 뒤에 적은 값. 날짜와 "90일", "3건"은 값이 아니다 */
    private static final Pattern SECRET = Pattern.compile("(?<![A-Za-z0-9])(?:eyJ[A-Za-z0-9_-]{8,}[.][A-Za-z0-9_-]{8,}(?:[.][A-Za-z0-9_-]*)?|(?:sk|pk|rk|ghp|gho|xox[abp])[-_][A-Za-z0-9_-]{16,}|AKIA[0-9A-Z]{16})"
            + "|(?i:bearer +[A-Za-z0-9._~+/=-]{16,})"
            + "|(?i:비밀 ?번호|비번|패스워드|(?<![a-z])(?:password|passwd|passcode|pwd))(?: ?(?:은|는|이|가|is(?![a-z])))? ?[:=]? ?[\"']?(?!20[0-9]{2}[-./])(?=[A-Za-z0-9!@#$%^&*()_+=.~?/-]*[0-9!@#$%^&*])[A-Za-z0-9!@#$%^&*()_+=.~?/-]{4,}"
            + "|(?i:인증 ?번호|인증 ?코드|(?<![a-z])(?:otp|cvc|cvv|pin|verification code|security code))(?: ?(?:은|는|이|가|is(?![a-z])))? ?[:=]? ?[\"']?[0-9]{3,8}(?![0-9])(?! ?(?:건|개|번|일|원|명|회|%))");

    private static final String NOT_UNIT = "(?![0-9.])(?! ?(?:개|건|월|일|년|시|분|초|원|명|벌|장|주|배|위|차|회|번째|만|천|억|%|퍼센트|cm|mm|kg|호점))";
    private static final Pattern ADDRESS = Pattern.compile("(?:(?:서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충북|충남|충청[남북]도|전북|전남|전라[남북]도|경북|경남|경상[남북]도|제주)[가-힣]{0,6}|[가-힣]{1,8}(?:(?<![다역요])시|군|구))"
            + "(?: ?[가-힣]{1,8}[시군구읍면])* ?[가-힣0-9]{1,12}(?:(?<![으고가세])로|길) ?[0-9]{1,4}(?:-[0-9]{1,4})?" + NOT_UNIT
            + "|(?<![0-9])[0-9]{1,4} ?동 ?[0-9]{1,5} ?호(?!점)"
            + "|[가-힣]{1,6}[0-9]{0,2}[동리] ?(?:산 ?)?[0-9]{1,4}(?:-[0-9]{1,4})? ?번지"
            + "|(?i:(?<![a-z])[a-z]{2,}[0-9]*-(?:ro|gil|daero)(?![a-z]),? ?[0-9]{1,4}(?![0-9])|(?<![0-9])[0-9]{1,4}(?:-[0-9]{1,4})?,? [a-z]{2,}[0-9]*-(?:ro|gil|daero)(?![a-z]))");

    private AiPrivateText() {}

    /** @param plain {@link AiPhoneNumber#plain}을 지난 글 */
    public static boolean in(String plain) {
        return EMAIL.matcher(plain).find() || SECRET.matcher(plain).find() || ADDRESS.matcher(plain).find();
    }

    /** 모델에 보낼 글에서 그 모양만 바꾼다. 나머지 글자는 그대로다 */
    public static String hide(String text) {
        if (text == null) return null;
        String s = SECRET.matcher(text).replaceAll(java.util.regex.Matcher.quoteReplacement(SECRET_HIDDEN));
        s = EMAIL.matcher(s).replaceAll(java.util.regex.Matcher.quoteReplacement(EMAIL_HIDDEN));
        return ADDRESS.matcher(s).replaceAll(java.util.regex.Matcher.quoteReplacement(ADDRESS_HIDDEN));
    }
}
