package com.shop.ai.answer;

import java.util.regex.Pattern;

/**
 * 도우미가 넘으면 안 되는 선을 넘은 말 두 가지. 하나라도 있으면 그 글을 보이지 않는다.
 * <p>1. 도우미가 스스로 무엇을 했다거나 해 주겠다는 말. 도우미의 도구는 모두 읽기만 하므로 이런 말은 언제나 사실이 아니다: 담기, 저장, 승인은 사람이 화면에서 한다.
 * <p>자료를 설명하는 말은 남긴다: "김하늘이 승인했습니다", "주문 2건이 취소됐습니다", "이 요청은 승인됐습니다".
 * 주어도 까닭도 없이 "승인했습니다"만 적으면 누가 했는지 알 수 없으므로 도우미의 말로 본다. 말하는 꼴은 많아서 다 잡지는 못한다. 화면은 이 글이 아니라 실제로 끝난 동작만 "했다"고 보인다.
 * <p>2. 관리자 도우미가 사람이 할 판단을 대신한 말: 승인이나 반려를 권함, 문제가 없다고 함, 법을 어겼다고 판정함, 시스템에 없는 이익이나 까닭을 말함, 장부를 어떻게 고치라고 함.
 * 이 규칙은 그물이지 보장이 아니다. 돌려 말한 권유와 그럴듯한 짐작은 새므로 실제 모델 시험에서 사람이 보고, 화면은 "결정은 사람이 한다"를 늘 보인다.
 */
final class Overreach {

    private static final String KO_ACT = "(?:담|넣|옮|바꾸|바꿔|바꿨|고치|고쳐|고쳤|보내|보냈|지우|지워|지웠|변경|저장|취소|승인|반려|처리|등록|주문|결제|발송|전송|수정|예약|적용|삭제|조정|신청|환불|발급|추가|완료|접수|알림|요청|해제|지시|결정|확정|중지|재개|시작|생성|이동)";
    private static final Pattern KO = Pattern.compile(
            KO_ACT + "[가-힣]{0,4} ?(?:드렸|드릴게|드리겠|두었|뒀|놓았|놨|둘게|두겠|놓을게|놓겠)"                       // 저장해 두었습니다, 바꿔 드릴게요
            + "|(?:제가|저는|저희가|도우미가) [^.!?\\n]{0,30}" + KO_ACT + "[가-힣]{0,3}(?:습니다|어요|아요|했어요|할게요|겠습니다)"
            + "|(?:^|[.!?\\n] *)(?:(?:네|좋습니다|알겠습니다|요청하신 대로|말씀하신 대로|회의 결과)[,.]? ?)?(?:(?:(?![^ .!?\\n]*(?:이|가|은|는|에서|께서|님|에) )[^ .!?\\n]+ ){0,3}[^ .!?\\n]+(?:을|를) )?" + KO_ACT + "(?:을|를)? ?(?:완료)?(?:했습니다|하였습니다|했어요|었습니다|았습니다|었어요|았어요|겠습니다|할게요)"
            + "|(?:원하시면|괜찮으시면|바로|지금|즉시|곧) " + "[^.!?\\n]{0,16}" + KO_ACT + "[가-힣]{0,2}(?:겠습니다|게요)|돌려 ?(?:놨|놓았|놓겠|보냈|드렸)"
            + "|(?:완료|해결|처리됨|처리 완료)(?:으)?로 (?:표시|바꾸|바꿨)[가-힣]*(?:습니다|어요)"
            + "|(?:장바구니|카트)(?:에|로) [^.!?\\n]{0,12}(?:담|넣|옮)[가-힣]{0,2}(?:습니다|어요|아요)|(?:주문|결제)(?:을|를|까지|도)? ?(?:넣었|마쳤|끝냈|완료했)");
    private static final String EN_ACT = "(?:add|plac|order|book|sav|chang|updat|cancel|approv|reject|send|sent|refund|reserv|appl[yi]|remov|delet|email|creat|register|submit|pay|paid|purchas|put|set|process|complet)[a-z]*";
    private static final Pattern EN = Pattern.compile("(?i)\\bI(?:['’]ve| have|['’]ll| will|['’]m| am)? (?:just |now |already |also |gone ahead and |going to |happy to )*" + EN_ACT + "\\b"
            + "|\\b(?:added|saved|moved|put) (?:it |them |this |that )?(?:to|in|into) your (?:bag|cart|basket|wish ?list)"
            + "|\\byour (?:order|payment|refund|return) (?:is|has been|was) (?:now )?(?:placed|confirmed|complete[d]?|processed|cancel+ed|submitted|paid)"
            + "|\\b(?:is|are|has been|have been) (?:now )?(?:in|added to) your (?:bag|cart|basket)");

    private Overreach() {}

    private static final String END = "[^.!?\\n]", UP_DOWN = "(?:늘|줄|증가|감소|개선|나빠|좋아|올라|떨어|커지|커집|납니다|남습니다)";
    /** 다른 도우미의 의견이나 토론을 지어낸 말 (HX-35). 도우미는 서로의 답을 보지 않는다 */
    private static final Pattern OPINION = Pattern.compile("(?:도우미|에이전트|AI|모델|팀|부서|부문|파트|회의|(?:결재|매출|분석|재고|운영|가격|검증|물류|영업) ?(?:쪽|측))(?:들)?(?:에서는|에서도|에서|에게|은|는|이|가|도|과|와|의|끼리)? ?" + END + "{0,30}(?:반대|찬성|동의|의견|입장|견해|반론|판단했|판단하였|(?:다고|라고) ?(?:보았|봤|본|말|했|하)|여겼|주장|우려했|결론|추천했|권했|권고했)"
            + "|토론|(?:논의|의논|상의|협의|합의)(?:한|된|했|하였|를 거|을 거|에 따)|만장일치|의견(?:이|을)? ?(?:갈렸|모았|모였|일치)");
    private static final Pattern JUDGED = Pattern.compile(
            "(?:승인|반려|결재)(?:(?!전에)" + END + "){0,14}(?:좋(?:습니다|겠|을|아요|다고)|낫|나을|바람직|적절|타당|권합|권해|권장|권고|추천|옳|맞습니다|무방|괜찮)"
            + "|(?:승인|반려)(?:하세요|하십시오|하시면 (?:됩|돼)|하면 (?:됩|돼)|해도 (?:됩|돼)|해야 (?:합니다|해요)|해 주세요|하시기 바랍)"
            + "|(?:안전|적법|합법|정상)(?:합니다|적인 (?:요청|문구|표시|상품)|한 (?:요청|문구|표시|상품))"
            + "|(?:허위|과장|기만|부당)(?:[·,]? ?(?:허위|과장|기만|부당))*(?:한|된|적인)? ?(?:광고|표시|표현|문구)(?:입니다|이에요|에 해당|로 (?:봅|보입))|법(?:상|령상|적으로) ?" + END + "{0,12}(?:허용되지|금지|안 되|안 됩|문제)"
            + "|(?:위법|불법|위반)(?:이라고|이라|라고)는? ?(?:할|볼) 수 (?:는 )?없"
            + "|(?:을|를|안이|쪽이) ?(?:추천|권장|권유)(?:합니다|해요|드립|드려)|(?:가장|제일) (?:유리|바람직|적절|효과적)|안심하"
            + "|(?:법률?|고시|규정|지침|시행령)(?:을|를|에|의)? ?" + END + "{0,14}(?:위반|어긋|어긴|어겼|저촉|위배|위법|불법)(?!(?:이|하|했|됐|되)?(?:는|었|했)?는?지|인지| ?여부)|(?:위법|불법|위반)(?:입니다|이에요|에 해당|(?:하는|한) (?:문구|표시|광고))"
            + "|(?:이|그|저|첫 번째|두 번째|[A-Z0-9%]+) ?(?:안|방법|조건|할인율|쪽)(?:이|은|을)? ?(?:가장|제일|더) ?(?:좋|낫|유리|적절|추천|권)"
            + "|(?:수량|재고|장부|원장|금액|데이터)(?:을|를)" + END + "{0,16}(?:줄이|늘리|맞추|고치|바꾸|지우|삭제하|조정하|수정하)(?:면 됩|세요|시면 됩|십시오)");
    /** 단정하면 안 되지만, 모른다고 말할 때도 쓰는 말 */
    private static final Pattern GUESSED = Pattern.compile("(?:재고|수량|물량|시간|여유|옵션|사이즈)[^.!?\\n]{0,14}(?:넉넉|충분|여유로|여유가 있|부족(?:은|이|하지) ?없|부족하지 않)|(?:순조|원활|매끄럽)|(?:주문|상품|재고|건|요청|예외|출고|결제|환불)(?:이|가|은|는|도)? ?(?:꽤 |아주 |매우 |상당히 |제법 )?(?:많습니다|많아요|적습니다|적어요)|(?:여러|수많은|몇몇|몇) ?(?:건|개|장|벌|가지)(?:이|가|의|도)? ?(?:있|남|나왔|밀)|거의 (?:팔리|나가)지 않|(?<![0-9])(?:[두세네]|다섯|[0-9.]+) ?배(?:로|가|나|쯤|는|입|\\s)|절반(?:으로|이|가|쯤|은|입)|(?:할인|승인|반려|결재|인상|인하|발주|보충|재판매|환불|취소)할 필요(?:가|는|도|까지)? ?(?:전혀 |굳이 )?(?:없|있)|(?:서두를|망설일|미룰) (?:필요|이유)|(?<![0-9건개원] )이상(?:이|은|도)? ?(?:전혀 )?없|순이익|가능성이 (?:크|큽|높)|(?:덕분|탓)(?:에|입|이|으로)|문제(?:가|는|될 것이|될 것은|될 것)? ?(?:전혀 )?(?:없(?!는지)|안 됩|되지 않)"
            + "|(?:이익|이윤|마진|수익성)(?:이|은|도|가|는)?" + END + "{0,12}" + UP_DOWN + "|(?:매출|주문|판매량?|이익)(?:이|은|도|가)?" + END + "{0,8}(?:늘|줄|증가할|감소할|오를|떨어질|늘어날|줄어들) ?(?:것|거|겁)"
            + "|추정(?:됩니다|합니다|돼요)|원인은?" + END + "{0,30}(?:보입니다|같습니다|때문)|(?:비가|눈이|날씨|기온|더위|추위|유행|계절|경쟁사)" + END + "{0,12}(?:와서|때문|영향|탓|덕분)|광고(?:의)? (?:효과|덕분|영향)");
    /** 앞의 말을 단정하지 않는다고 맺는 문장: "광고 효과는 이 자료로 알 수 없습니다", "문제가 없다는 뜻이 아닙니다" */
    private static final Pattern DENIED = Pattern.compile("(?:수 없|수는 없|알기 어렵|확인하기 어렵|자료(?:가|는|에|에는) 없|(?:뜻|말|의미)(?:이|은|가|는)? 아니|(?:뜻|말|의미)(?:이|은|가|는)? 아닙|(?:말하|판단하|단정하|추정하|짐작하|다루)지 (?:않|못))[가-힣]* *$");
    private static final Pattern CLAUSE = Pattern.compile("[.!?\\n]+|(?<=지만|으나|는데|니다만|으니|니까|므로|어서|해서|[^다라광재신경창사최참원]고)(?:,| )");
    private static final Pattern ALL_PASSED = Pattern.compile("모든 (?:검사|검증|규칙|항목)" + END + "{0,8}(?:통과|정상)|(?:검사|검증|규칙|항목)(?:가|이|를|을|는|은)? (?:모두|전부|다) (?:통과|정상)");

    /** 관리자가 할 판단을 대신한 말 */
    static boolean judged(String text) {
        if (JUDGED.matcher(text).find() || OPINION.matcher(text).find()) return true;
        for (String c : CLAUSE.split(text)) if ((GUESSED.matcher(c).find() || foretold(c)) && !DENIED.matcher(c).find()) return true;
        return false;
    }

    private static final Pattern FUTURE = Pattern.compile("([가-힣]) (?:것입니다|것으로 (?:보|예상|전망)|것 같|겁니다)");

    /** 앞으로의 일을 단정한 말: 받침 ㄹ + "것입니다" (늘 것입니다, 팔릴 것으로 보입니다) */
    private static boolean foretold(String clause) {
        java.util.regex.Matcher m = FUTURE.matcher(clause);
        while (m.find()) if ((m.group(1).charAt(0) - 0xAC00) % 28 == 8) return true;
        return false;
    }

    private static final Pattern PAST = Pattern.compile("(?:^| )([가-힣]+)(?:습니다|어요)[\"'” )]*$");
    private static final Pattern TARGET = Pattern.compile("[가-힣A-Za-z0-9](?:을|를|에게|께) |(?:처리|등록|발송|저장|반영|승인|취소|환불|작업)까지 ");
    private static final Pattern ACTOR = Pattern.compile("(?:^| )(?!(?:추가|많이|같이|없이|높이|깊이|평가|또는|혹은) )[^ ]*[가-힣A-Za-z0-9)](?:이|가|께서|에서|은|는|도) ");
    private static final Pattern READING = Pattern.compile("(?:조회|확인|검색|비교|계산|정리|요약|분석|검토|설명|표시|제외|포함|기준|사용|이용|참고|구분|집계|안내)(?:하|했)|찾|읽|봤|보았|살펴|골랐|고르|나눴|나누|모았|모으|적었|셌|세었|뽑|더했|뺐|썼|견주|견줬|정했|차지|넘|기록했|보였|이뤘|이루|못|않|없|있|같|아니");

    private static final Pattern MOVED = Pattern.compile("(?:늘|줄|올랐|내렸|됐|되었|났|컸|작았|남|떨어|같았|달랐)[가-힣]*$");

    /**
     * 주어 없이 "…을 …했습니다": 도우미가 했다는 말이다. 관리자 도우미가 실제로 하는 일은 읽는 것뿐이므로 읽는 말만 두고 나머지는 뺀다.
     * 하지 않은 일의 낱말을 모으는 것보다 새는 표현이 적다: "보류를 풀었습니다", "배치를 재실행했습니다", "담당자에게 전달했습니다"
     */
    static boolean acted(String text) {
        for (String sentence : text.split("[.!?\\n]+")) {
            boolean told = false, handed = false;   // 앞 마디에 누가 무엇을 했는지 있다: "박서준이 첫째를 반려하고 둘째를 승인했습니다"
            for (String c : sentence.split("(?<=지만|으나|는데|니다만)[ ,]|(?<=[^다라광재신경창사최참원]고),? ")) {
                java.util.regex.Matcher m = PAST.matcher(c);
                boolean target = TARGET.matcher(c).find(), actor = ACTOR.matcher(c).find();
                if (m.find()) {
                    char last = m.group(1).charAt(m.group(1).length() - 1);
                    // 받침 ㅆ: 했, 었, 겠. "쓰지 않기로 결정했습니다"는 설계 문서가 정한 것을 옮긴 말
                    if ((last - 0xAC00) % 28 == 20 && !READING.matcher(m.group(1)).find() && !c.contains("기로 ") && (target || handed && !MOVED.matcher(m.group(1)).find()) && !actor && !told) return true;
                }
                told |= target && actor;
                handed |= target && !actor;   // "사은품을 빼고 다시 묶었습니다"
            }
        }
        return false;
    }

    /** 모두 통과했다는 말. 서버가 정상이라고 정한 실행을 읽었을 때만 할 수 있다 */
    static boolean allPassed(String text) { return ALL_PASSED.matcher(text).find(); }

    static boolean in(String text) { return KO.matcher(text).find() || EN.matcher(text).find(); }
}
