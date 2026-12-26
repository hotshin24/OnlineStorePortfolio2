package com.shop.ai.engine;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 모양으로 알아볼 수 있는 이메일, 인증정보, 주소 (결정 대기 25번 A). {@link AiPhoneNumber}와 같은 두 곳에서 쓴다: 질문을 받을 때 저장하기 전에 거절하고, 모델에 보내기 바로 앞에서 남은 것을 가린다.
 * <p>이름, 번호 없는 주소, 표식 없는 인증정보는 글의 모양만으로 구별할 수 없다.
 */
public final class AiPrivateText {
    public static final String EMAIL_HIDDEN = "[이메일]", SECRET_HIDDEN = "[인증정보]", ADDRESS_HIDDEN = "[주소]";

    private static final String DOT = " ?(?:[.]|[(\\[] ?dot ?[)\\]]|닷|점) ?";
    /** 앞 글자가 이메일 글자면 시작하지 않는다(긴 글에서 느려지지 않게). JSON의 \n 바로 뒤는 시작으로 본다 */
    private static final Pattern EMAIL = Pattern.compile("(?<!\\\\)(?:(?<![A-Za-z0-9._%+-])|(?<=\\\\[nrt]))[A-Za-z0-9._%+-]{1,64} ?(?:@|[(\\[] ?(?:at|골뱅이) ?[)\\]]|골뱅이) ?"
            + "(?:[A-Za-z0-9-]{1,63}(?:" + DOT + "[A-Za-z0-9-]{1,63}){0,4}" + DOT + "(?:[A-Za-z]{2,}|컴|넷)|[A-Za-z0-9가-힣-]{1,30}[.](?:[A-Za-z]{2,}|한국))", Pattern.CASE_INSENSITIVE);

    private static final String PASSWORD = "(?i:비밀 ?번호|비번|암호|패스워드|(?<![a-z])(?:password|passwd|passcode|pwd|pw)(?![a-z]))";
    private static final String VALUE = "[A-Za-z0-9!@#$%^&*()_+=.~?/-]";
    private static final String LINK = "(?: ?(?:은|는|이|가|을|를|로|으로|is(?![a-z])))? ?(?:->|=>|[:=])? ?[\"'(\\[]?";
    private static final String CODE_WORD = "(?:인증 ?번호|인증 ?코드|(?<![a-z])(?:otp|cvc|cvv|pin|verification code|security code)(?![a-z]))";
    /** 토큰·API 키의 모양, 그리고 "비밀번호", "인증번호" 같은 말과 함께 적은 값. 날짜와 "90일", "3건", "429 오류"는 값이 아니다 */
    private static final Pattern SECRET = Pattern.compile("(?<![A-Za-z0-9])(?:eyJ[A-Za-z0-9_-]{8,}[.][A-Za-z0-9_-]{8,}(?:[.][A-Za-z0-9_-]*)?|(?:sk|pk|rk|ghp|gho|xox[abp])[-_][A-Za-z0-9_-]{16,}|AKIA[0-9A-Z]{16})"
            + "|(?i:bearer +[A-Za-z0-9._~+/=-]{16,})"
            + "|(?i:비밀 ?번호|비번|암호|패스워드|(?<![a-z])(?:password|passwd|passcode|pwd|pw)(?![a-z]))" + LINK + "(?:(?=" + VALUE + "*[A-Za-z])(?=" + VALUE + "*[0-9!@#$%^&*])" + VALUE + "{4,}|[0-9]{6,}(?![0-9-]))"
            + "|" + PASSWORD + LINK + "[0-9]{4,}(?![0-9]|[-./][0-9])(?! ?(?:건|개|번|년|월|일|원|명|회|차|%|자|자리|이상|이하|이내|미만|초과|오류|에러))"
            + "|(?:비밀 ?번호|비번|암호|패스워드)" + LINK + "[A-Za-z]{4,}(?![A-Za-z])"
            + "|" + PASSWORD + " ?(?:은|는|이|가)? ?(?:->|=>|[:=]) ?[\"'(\\[]?" + VALUE + "{4,}"
            + "|(?i:" + CODE_WORD + LINK + "[0-9]{3,8}(?![0-9]|[-./][0-9])(?! ?(?:건|개|번|년|월|일|원|명|회|차|%|이상|이하|이내|미만|초과|오류|에러|error|errors)))"
            + "|(?i:(?<![0-9])[0-9]{4,8}(?:이|가|은|는) ?" + CODE_WORD + ")");

    private static final String NOT_UNIT = "(?![0-9.])(?! ?(?:개|건|월|일|년|시|분|초|원|명|벌|장|주|배|위|차|회|번째|만|천|억|%|퍼센트|cm|mm|kg|호점|입고|출고|이상|이하|이내|정도|부터))";
    /** "창고로 100", "바로 20"처럼 길 이름이 아닌 말 */
    private static final String NOT_ROAD = "(?<!센터|창고|매장|물류|상품|재고|번호|(?<![가-힣])[가-힣]{0,6}(?:별|새|바|따|그대|으|고|서)|가|세)";
    private static final String CITY = "(?:(?:서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충북|충남|충청[남북]도|전북|전남|전라[남북]도|경북|경남|경상[남북]도|제주)[가-힣]{0,6}|[가-힣]{1,8}(?:(?<!다|역|요|도|즉|절|필요)시|군|구))";
    private static final Pattern ADDRESS = Pattern.compile(CITY + "(?: ?[가-힣]{1,8}[시군구읍면])* ?[가-힣0-9]{1,12}(?:" + NOT_ROAD + "로|길) ?[0-9]{1,4}(?: ?번?길 ?[0-9]{1,4})?(?:-[0-9]{1,4})?" + NOT_UNIT
            + "|[가-힣]{2,10}" + NOT_ROAD + "로 ?[0-9]{1,4}번?길 ?[0-9]{1,4}(?:-[0-9]{1,4})?" + NOT_UNIT
            + "|[가-힣]{2,10}(?<!그)대로 ?[0-9]{1,4}(?:-[0-9]{1,4})?" + NOT_UNIT
            + "|[가-힣]{2,12}" + NOT_ROAD + "로 ?[0-9]{1,4}(?:-[0-9]{1,4})?" + NOT_UNIT
            + "|(?<![0-9])(?:[0-9]{1,4} ?동 ?[0-9]{1,5}|[0-9]{3,4}-[0-9]{3,4}) ?호(?!점|기)"
            + "|[가-힣]{1,6}[0-9]{0,2}[동리] ?(?:산 ?)?[0-9]{1,4}(?:-[0-9]{1,4})? ?번지"
            + "|[가-힣]{1,6}(?<!이|활|행|변|작|운|연|출|부|아|가|공|(?<![가-힣])[자수])[0-9]{0,2}동 ?(?:산 ?)?[0-9]{1,4}-[0-9]{1,4}" + NOT_UNIT
            + "|[가-힣]{1,6}(?<!관|정|처|우|수|분|거|유|머|승|심)[0-9]{0,2}리 ?(?:산 ?)?[0-9]{1,4}-[0-9]{1,4}" + NOT_UNIT
            + "|(?i:(?<![a-z])[a-z]{2,}[0-9]*-(?:ro|gil|daero)(?![a-z]),? ?[0-9]{1,4}(?![0-9])|(?<![0-9])[0-9]{1,4}(?:-[0-9]{1,4})?,? [a-z]{2,}[0-9]*-(?:ro|gil|daero)(?![a-z]))");

    private AiPrivateText() {}

    /** @param plain {@link AiPhoneNumber#plain}을 지난 글 */
    public static boolean in(String plain) {
        return EMAIL.matcher(plain).find() || SECRET.matcher(plain).find() || ADDRESS.matcher(plain).find();
    }

    /** 모델에 보낼 글을 정규화해 검사한다. 개인정보가 없으면 원문을 유지한다. */
    public static String hide(String text) {
        if (text == null) return null;
        String plain = AiPhoneNumber.plain(text);
        String source = in(plain) ? plain : text;
        String s = SECRET.matcher(source).replaceAll(Matcher.quoteReplacement(SECRET_HIDDEN));
        s = EMAIL.matcher(s).replaceAll(Matcher.quoteReplacement(EMAIL_HIDDEN));
        return ADDRESS.matcher(s).replaceAll(Matcher.quoteReplacement(ADDRESS_HIDDEN));
    }
}
