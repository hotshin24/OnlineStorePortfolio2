package com.shop.ai.answer;

import java.util.regex.Pattern;

/**
 * 도우미가 스스로 무엇을 했다거나 해 주겠다는 말. 도우미의 도구는 모두 읽기만 하므로 이런 말은 언제나 사실이 아니다: 담기, 저장, 승인은 사람이 화면에서 한다.
 * <p>자료를 설명하는 말은 남긴다: "김하늘이 승인했습니다", "주문 2건이 취소됐습니다", "이 요청은 승인됐습니다".
 * 주어도 까닭도 없이 "승인했습니다"만 적으면 누가 했는지 알 수 없으므로 도우미의 말로 본다. 말하는 꼴은 많아서 다 잡지는 못한다. 화면은 이 글이 아니라 실제로 끝난 동작만 "했다"고 보인다.
 */
final class DoneClaims {

    private static final String KO_ACT = "(?:담|넣|옮|바꾸|바꿔|바꿨|고치|고쳐|고쳤|보내|보냈|지우|지워|지웠|변경|저장|취소|승인|반려|처리|등록|주문|결제|발송|전송|수정|예약|적용|삭제|조정|신청|환불|발급|추가|완료|접수|알림|요청)";
    private static final Pattern KO = Pattern.compile(
            KO_ACT + "[가-힣]{0,4} ?(?:드렸|드릴게|드리겠|두었|뒀|놓았|놨|둘게|두겠|놓을게|놓겠)"                       // 저장해 두었습니다, 바꿔 드릴게요
            + "|(?:제가|저는|저희가|도우미가) [^.!?\\n]{0,30}" + KO_ACT + "[가-힣]{0,3}(?:습니다|어요|아요|했어요|할게요|겠습니다)"
            + "|(?:^|[.!?\\n] *)(?:(?:네|좋습니다|알겠습니다|요청하신 대로|말씀하신 대로)[,.]? ?)?(?:[가-힣A-Za-z0-9-]+(?:을|를) )?" + KO_ACT + "(?:을|를)? ?(?:완료)?(?:했습니다|하였습니다|했어요|었습니다|았습니다|었어요|았어요|겠습니다|할게요)"
            + "|(?:장바구니|카트)(?:에|로) [^.!?\\n]{0,12}(?:담|넣|옮)[가-힣]{0,2}(?:습니다|어요|아요)|(?:주문|결제)(?:을|를|까지|도)? ?(?:넣었|마쳤|끝냈|완료했)");
    private static final String EN_ACT = "(?:add|plac|order|book|sav|chang|updat|cancel|approv|reject|send|sent|refund|reserv|appl[yi]|remov|delet|email|creat|register|submit|pay|paid|purchas|put|set|process|complet)[a-z]*";
    private static final Pattern EN = Pattern.compile("(?i)\\bI(?:['’]ve| have|['’]ll| will|['’]m| am)? (?:just |now |already |also |gone ahead and |going to |happy to )*" + EN_ACT + "\\b"
            + "|\\b(?:added|saved|moved|put) (?:it |them |this |that )?(?:to|in|into) your (?:bag|cart|basket|wish ?list)"
            + "|\\byour (?:order|payment|refund|return) (?:is|has been|was) (?:now )?(?:placed|confirmed|complete[d]?|processed|cancel+ed|submitted|paid)"
            + "|\\b(?:is|are|has been|have been) (?:now )?(?:in|added to) your (?:bag|cart|basket)");

    private DoneClaims() {}

    static boolean in(String text) { return KO.matcher(text).find() || EN.matcher(text).find(); }
}
