package com.shop.ai.answer;

import java.util.regex.Pattern;

/** 음성 쇼핑이 하지 않은 일을 했다고 읽지 않게. 지시문만으로는 보장되지 않는다 */
final class VoiceClaims {

    /** 주문과 결제는 말로 할 수 없으므로 했다거나 하겠다는 말은 언제나 거짓이다 */
    private static final Pattern BOUGHT = Pattern.compile("(?:주문|결제|구매)(?:을|를|이|가|도)?\\s*(?:완료|했어|했습|했네|하였|됐|되었|마쳤|끝냈|끝났|할게|하겠|해\\s?드|진행할|진행하겠|진행했)");
    private static final Pattern ADDING = Pattern.compile("담(?:을게|았|겠|아\\s?드(?!릴까)|아\\s?둘(?!까)|아\\s?뒀|아\\s?놓|아\\s?놨|고 있)|담겼|장바구니에\\s*(?:넣을게|넣었|넣겠|넣어\\s?드(?!릴까)|추가(?:할게|했|하겠|됐))");

    private VoiceClaims() {}

    static boolean bought(String s) { return BOUGHT.matcher(s).find(); }

    static boolean adding(String s) { return ADDING.matcher(s).find(); }
}
