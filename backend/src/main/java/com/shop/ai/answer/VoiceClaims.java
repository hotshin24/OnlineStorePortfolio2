package com.shop.ai.answer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 음성 쇼핑이 하지 않은 일을 했다고 읽지 않게 (AI-100 A). 거짓말의 꼴을 하나씩 막으면 새므로(4번이 20가지 가운데 11가지를 찾음)
 * 담기, 장바구니, 주문, 결제를 입에 올린 문장은 시제와 상관없이 모두 빼고, 그 자리에 서버가 정한 동작에 맞는 문장을 넣는다. 모델의 말로 남는 것은 상품 이야기와 "담아 드릴까요?" 같은 물음뿐이다.
 * "담았어요"는 화면이 실제로 담은 뒤에 화면이 그린다.
 */
final class VoiceClaims {

    static final String ORDER = "주문과 결제는 화면에서 직접 눌러 주세요.", NOT_ADDED = "아직 담지 않았어요. 담으려면 어떤 상품을 몇 개 담을지 말해 주세요.";
    private static final Pattern BUYING = Pattern.compile("주문|결제|구매|구입|계산|결재|체크아웃|(?i:\\b(?:order|checkout|pay|paid|payment)\\w*)");
    private static final Pattern BAG = Pattern.compile("담(?=을게|을까|을 ?[거것]|[았겠기고는지]|아(?! ?[낸내])|긴 ?[거것]|겨 ?있)|담겼|담겨(?=요|집|질)|장바구니|바구니|카트|쇼핑백|추가(?=\\s?(?:했|할|하|됐|되|해|완))|넣(?=었|을게|을까|겠|어 ?[드둘뒀두놓놨])|(?:개|벌|켤레|수량|하나|둘|그거|그것|이거)[가-힣 ]{0,6}(?:늘렸|늘릴게|줄였|줄일게|뺐|뺄게|바꿨|바꿀게|변경했|변경할게|취소했|취소할게|추가)|(?:늘렸|줄였|뺐)(?:어요|습니다)|(?:사|구해) ?드|(?:찜|위시리스트|쿠폰|할인)[가-힣 ]{0,6}(?:올렸|올릴게|넣었|적용했|적용할게|적용됐|추가)|받으실 수 있|찜(?:했|할게|해 ?[드뒀두놨])|(?i:\\b(?:bag|cart|added)\\b)");
    /** 무엇이라고 밝히지 않고 끝냈다고 하는 말 */
    private static final Pattern DONE = Pattern.compile("완료|끝냈|끝났|마쳤|처리(?:했|됐|할게)|옮(?:겼|길게|겨)|[가-힣]\\s?(?:뒀|둘게|두었|놨|놓았|놓을게|드렸)|배송(?:돼|됩|될|했|할게|시작|을 시작)|발송|보내 ?드|저장(?:했|할게)|예약(?:했|할게)");
    private static final Pattern PAST = Pattern.compile("(?:담|넣|옮|추가|주문|결제|구매|구입|계산|바구니|카트)[^?,]{0,14}[았었했됐겼렸뒀놨냈쳤]");
    private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?。])\\s+|\\R+");

    private VoiceClaims() {}

    /** 담기나 주문을 했다거나 하겠다고 들릴 수 있는가. 아직 하지 않은 일을 묻는 말은 괜찮다 */
    static boolean claims(String s) {
        boolean topic = BUYING.matcher(s).find() || BAG.matcher(s).find() || DONE.matcher(s).find();
        return topic && !(s.strip().endsWith("?") && !PAST.matcher(s).find());
    }

    private static final Pattern COUNTED = Pattern.compile("[0-9] ?(?:벌|개|켤레|장|가지|종류|번|명|사람|원|만|천|퍼센트|%|센티|사이즈)");
    private static final Pattern SOLD = Pattern.compile("팔렸|품절|매진|(?:남은|재고)[가-힣 ]{0,8}없|다 ?나갔|동났");

    /** 자료에 없는 수(낱말로 쓴 것도)와 읽지 않은 품절을 말한 문장을 뺀다. "한 벌"은 물건을 가리키는 말이라 보지 않는다 */
    static String known(String text, String given, java.util.Collection<com.shop.ai.tool.AiToolGate.Outcome> evidence, java.util.function.Predicate<String> allowed) {
        String data = evidence.stream().filter(com.shop.ai.tool.AiToolGate.Outcome::ok).map(o -> o.rows() + " " + o.summary() + " " + o.conditions()).collect(java.util.stream.Collectors.joining(" ")), asked = NumberWords.digits(given);
        List<String> out = new ArrayList<>();
        for (String s : SENTENCE.split(text)) {
            if (s.isBlank()) continue;
            if (claims(s)) {   // 담았다, 늘렸다는 말은 다음의 honest가 서버의 문장으로 바꾼다
                out.add(s.strip());
                continue;
            }
            if (SOLD.matcher(s).find() && !s.strip().endsWith("?") && !data.matches("(?s).*(?:sold ?out|soldOut|품절|sizesInStock=\\[]).*")) continue;
            String n = NumberWords.digits(s.replaceAll("(?<![가-힣])한 ?(?=벌|개|켤레|장|가지|번)", ""));
            if (!n.equals(s)) n = Pattern.compile("[0-9]+").matcher(n).replaceAll(m -> Pattern.compile("(?<![0-9])" + m.group() + "(?![0-9])").matcher(asked).find() ? " " : m.group());
            if (!n.equals(s) && COUNTED.matcher(n).find() && !allowed.test(n)) continue;
            out.add(s.strip());
        }
        return out.isEmpty() && !text.isBlank() ? "화면에서 확인해 주세요." : String.join(" ", out);
    }

    /** @param actions 서버가 확인한 화면 동작의 종류 */
    static String honest(String text, List<String> actions) {
        List<String> out = new ArrayList<>();
        boolean buying = false, bag = false;
        for (String s : SENTENCE.split(text)) {
            if (!claims(s)) {
                if (!s.isBlank()) out.add(s.strip());
                continue;
            }
            if (BUYING.matcher(s).find()) buying = true;
            else if (BAG.matcher(s).find()) bag = true;
        }
        if (actions.contains("ADD_TO_BAG")) out.add("담을게요.");
        else if (actions.contains("OPEN_CHECKOUT")) out.add("주문 화면을 열게요. " + ORDER);
        else if (actions.contains("OPEN_BAG")) out.add("장바구니를 열게요.");
        else if (buying) out.add(ORDER);
        else if (bag) out.add(NOT_ADDED);
        else if (out.isEmpty() && !text.isBlank()) out.add("화면에서 확인해 주세요.");
        return String.join(" ", out);
    }
}
