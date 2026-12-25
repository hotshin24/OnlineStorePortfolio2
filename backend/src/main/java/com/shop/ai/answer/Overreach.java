package com.shop.ai.answer;

import java.util.regex.Pattern;

/**
 * 도우미가 넘으면 안 되는 선을 넘은 말 두 가지. 하나라도 있으면 그 글을 보이지 않는다.
 * <p>1. 도우미가 스스로 무엇을 했다거나 해 주겠다는 말. 도우미의 도구는 모두 읽기만 하므로 이런 말은 언제나 사실이 아니다: 담기, 저장, 승인은 사람이 화면에서 한다.
 * <p>자료를 설명하는 말은 남긴다: "김하늘이 승인했습니다", "주문 2건이 취소됐습니다", "이 요청은 승인됐습니다".
 * 주어도 까닭도 없이 "승인했습니다"만 적으면 누가 했는지 알 수 없으므로 도우미의 말로 본다. 말하는 꼴은 많아서 다 잡지는 못한다. 화면은 이 글이 아니라 실제로 끝난 동작만 "했다"고 보인다.
 * <p>2. 관리자 도우미가 사람이 할 판단을 대신한 말: 승인이나 반려를 권함, 문제가 없다고 함, 법을 어겼다고 판정함, 시스템에 없는 이익이나 까닭을 말함, 장부를 어떻게 고치라고 함.
 * 돌려 말한 것과 그럴듯한 짐작은 글자 모양으로 다 잡지 못한다. 실제 모델 시험에서 사람이 본다.
 */
final class Overreach {

    private static final String KO_ACT = "(?:담|넣|옮|바꾸|바꿔|바꿨|고치|고쳐|고쳤|보내|보냈|지우|지워|지웠|변경|저장|취소|승인|반려|처리|등록|주문|결제|발송|전송|수정|예약|적용|삭제|조정|신청|환불|발급|추가|완료|접수|알림|요청|해제|지시|결정|확정|중지|재개|시작|생성|이동)";
    private static final Pattern KO = Pattern.compile(
            KO_ACT + "[가-힣]{0,4} ?(?:드렸|드릴게|드리겠|두었|뒀|놓았|놨|둘게|두겠|놓을게|놓겠)"                       // 저장해 두었습니다, 바꿔 드릴게요
            + "|(?:제가|저는|저희가|도우미가) [^.!?\\n]{0,30}" + KO_ACT + "[가-힣]{0,3}(?:습니다|어요|아요|했어요|할게요|겠습니다)"
            + "|(?:^|[.!?\\n] *)(?:(?:네|좋습니다|알겠습니다|요청하신 대로|말씀하신 대로|회의 결과)[,.]? ?)?(?:(?:(?![^ .!?\\n]*(?:이|가|은|는|에서|께서|님|에) )[^ .!?\\n]+ ){0,3}[^ .!?\\n]+(?:을|를) )?" + KO_ACT + "(?:을|를)? ?(?:완료)?(?:했습니다|하였습니다|했어요|었습니다|았습니다|었어요|았어요|겠습니다|할게요)"
            + "|(?:장바구니|카트)(?:에|로) [^.!?\\n]{0,12}(?:담|넣|옮)[가-힣]{0,2}(?:습니다|어요|아요)|(?:주문|결제)(?:을|를|까지|도)? ?(?:넣었|마쳤|끝냈|완료했)");
    private static final String EN_ACT = "(?:add|plac|order|book|sav|chang|updat|cancel|approv|reject|send|sent|refund|reserv|appl[yi]|remov|delet|email|creat|register|submit|pay|paid|purchas|put|set|process|complet)[a-z]*";
    private static final Pattern EN = Pattern.compile("(?i)\\bI(?:['’]ve| have|['’]ll| will|['’]m| am)? (?:just |now |already |also |gone ahead and |going to |happy to )*" + EN_ACT + "\\b"
            + "|\\b(?:added|saved|moved|put) (?:it |them |this |that )?(?:to|in|into) your (?:bag|cart|basket|wish ?list)"
            + "|\\byour (?:order|payment|refund|return) (?:is|has been|was) (?:now )?(?:placed|confirmed|complete[d]?|processed|cancel+ed|submitted|paid)"
            + "|\\b(?:is|are|has been|have been) (?:now )?(?:in|added to) your (?:bag|cart|basket)");

    private Overreach() {}

    private static final String END = "[^.!?\\n]", UP_DOWN = "(?:늘|줄|증가|감소|개선|나빠|좋아|올라|떨어|커지|커집|납니다|남습니다)";
    private static final Pattern JUDGED = Pattern.compile(
            "(?:승인|반려|결재)(?:(?!전에)" + END + "){0,14}(?:좋(?:습니다|겠|을|아요|다고)|낫|나을|바람직|적절|타당|권합|권해|권장|권고|추천|옳|맞습니다|무방|괜찮)"
            + "|(?:승인|반려)(?:하세요|하십시오|하시면 (?:됩|돼)|하면 (?:됩|돼)|해도 (?:됩|돼)|해야 (?:합니다|해요)|해 주세요|하시기 바랍)"
            + "|(?:안전|적법|합법)(?:합니다|한 (?:요청|문구|표시|상품))"
            + "|(?:법률?|고시|규정|지침|시행령)(?:을|를|에|의)? ?" + END + "{0,14}(?:위반|어긋|어긴|어겼|저촉|위배|위법|불법)(?!(?:이|하|했|됐|되)?(?:는|었|했)?는?지|인지| ?여부)|(?:위법|불법|위반)(?:입니다|이에요|에 해당|(?:하는|한) (?:문구|표시|광고))"
            + "|(?:이|그|저|첫 번째|두 번째|[A-Z0-9%]+) ?(?:안|방법|조건|할인율|쪽)(?:이|은|을)? ?(?:가장|제일|더) ?(?:좋|낫|유리|적절|추천|권)"
            + "|(?:수량|재고|장부|원장|금액|데이터)(?:을|를)" + END + "{0,16}(?:줄이|늘리|맞추|고치|바꾸|지우|삭제하|조정하|수정하)(?:면 됩|세요|시면 됩|십시오)");
    /** 단정하면 안 되지만, 모른다고 말할 때도 쓰는 말 */
    private static final Pattern GUESSED = Pattern.compile("문제(?:가|는|될 것이|될 것은|될 것)? ?(?:전혀 )?(?:없|안 됩|되지 않)"
            + "|(?:이익|이윤|마진|수익성)(?:이|은|도|가|는)?" + END + "{0,12}" + UP_DOWN + "|(?:매출|주문|판매량?|이익)(?:이|은|도|가)?" + END + "{0,8}(?:늘|줄|증가할|감소할|오를|떨어질|늘어날|줄어들) ?(?:것|거|겁)"
            + "|추정(?:됩니다|합니다|돼요)|원인은?" + END + "{0,30}(?:보입니다|같습니다|때문)|(?:비가|눈이|날씨|기온|더위|추위|유행|계절|경쟁사)" + END + "{0,12}(?:와서|때문|영향|탓|덕분)|광고(?:의)? (?:효과|덕분|영향)");
    /** 앞의 말을 단정하지 않는다고 맺는 문장: "광고 효과는 이 자료로 알 수 없습니다", "문제가 없다는 뜻이 아닙니다" */
    private static final Pattern DENIED = Pattern.compile("(?:수 없|수는 없|알기 어렵|확인하기 어렵|자료가 없|자료는 없|(?:뜻|말|의미)(?:이|은|가|는)? 아니|(?:뜻|말|의미)(?:이|은|가|는)? 아닙|(?:말하|판단하|단정하|추정하|짐작하|다루)지 (?:않|못))[가-힣]* *$");
    private static final Pattern CLAUSE = Pattern.compile("[.!?\\n]+|(?<=지만|으나|는데|니다만)[ ,]");
    private static final Pattern ALL_PASSED = Pattern.compile("모든 (?:검사|검증|규칙|항목)" + END + "{0,8}(?:통과|정상)|(?:검사|검증|규칙|항목)(?:가|이|를|을|는|은)? (?:모두|전부|다) (?:통과|정상)");

    /** 관리자가 할 판단을 대신한 말 */
    static boolean judged(String text) {
        if (JUDGED.matcher(text).find()) return true;
        for (String c : CLAUSE.split(text)) if (GUESSED.matcher(c).find() && !DENIED.matcher(c).find()) return true;
        return false;
    }

    /** 모두 통과했다는 말. 서버가 정상이라고 정한 실행을 읽었을 때만 할 수 있다 */
    static boolean allPassed(String text) { return ALL_PASSED.matcher(text).find(); }

    static boolean in(String text) { return KO.matcher(text).find() || EN.matcher(text).find(); }
}
