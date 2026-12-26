package com.shop.ai.search;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 말로 담을 때 고객이 실제로 한 말: 담아 달라는 부탁, 몇 번째, 수량, 사이즈 (AI-100 A). 모델이 짐작한 값과 견줄 때만 쓰고 저장하지 않는다 */
public final class SpokenBag {

    private static final Pattern ASKS = Pattern.compile("담아|담을|담기|담자|넣어|넣을|살게|살래|사고 싶|구매할|주문할|주문해|\\badd\\b|\\bbuy\\b|\\bi'?ll take\\b");
    /** 담지 말라는 말, 그만두겠다는 말, 아직 정하지 않은 물음 */
    private static final Pattern NOT = Pattern.compile("담지|넣지|사지 ?(?:마|말|않)|주문하지|안 (?:담|넣|살|사)|말고|마세요|말아|됐어|취소|그만|나중에|빼|아니|\\b(?:don'?t|do not|not|never|cancel|remove|later|no)\\b|(?:담|넣)(?:을까|아도|어도)|살까");
    private static final Map<String, Integer> COUNT = Map.ofEntries(Map.entry("하나", 1), Map.entry("한", 1), Map.entry("둘", 2), Map.entry("두", 2), Map.entry("셋", 3), Map.entry("세", 3), Map.entry("넷", 4), Map.entry("네", 4),
            Map.entry("다섯", 5), Map.entry("여섯", 6), Map.entry("일곱", 7), Map.entry("여덟", 8), Map.entry("아홉", 9), Map.entry("열", 10), Map.entry("one", 1), Map.entry("two", 2), Map.entry("three", 3), Map.entry("four", 4), Map.entry("five", 5));
    private static final String UNIT = "(?:개|벌|장|켤레|피스)";
    /** "한 개", "두벌", "3개". 혼자 쓰는 것은 "하나", "둘", "셋", "넷"뿐이다: "한번", "네"는 수가 아니다 */
    private static final Pattern QTY = Pattern.compile("(?<![가-힣0-9])(하나|둘|셋|넷)(?=만|씩|요|이요|$|[^가-힣])|(?<![가-힣])(한|두|세|네|다섯|여섯|일곱|여덟|아홉|열) ?" + UNIT + "|(?<![0-9.,])([0-9]{1,3}) ?" + UNIT + "|\\b(one|two|three|four|five)\\b(?! ?(?:size|more|first))");
    private static final Pattern NTH = Pattern.compile("(첫|두|세|네|다섯|여섯) ?번째|(?<![0-9])([1-9]) ?번(?:째)?|(마지막)|\\b(first|second|third|fourth|last)\\b");
    private static final Map<String, Integer> ORDER = Map.of("첫", 1, "두", 2, "세", 3, "네", 4, "다섯", 5, "여섯", 6, "first", 1, "second", 2, "third", 3, "fourth", 4);
    /** 음성 인식이 글자 이름을 한글로 적는 사이즈. 뒤에 조사나 빈칸이 올 때만 */
    private static final List<Map.Entry<Pattern, String>> LETTERS = List.of(letter("투 ?엑스 ?(?:라지|엘)", "XXL"), letter("엑스 ?(?:스몰|에스)", "XS"), letter("엑스 ?(?:라지|엘)", "XL"), letter("에스|스몰", "S"), letter("엠|미디[엄움]|미듐", "M"), letter("엘|라지", "L"));

    private static Map.Entry<Pattern, String> letter(String names, String size) { return Map.entry(Pattern.compile("(?<![가-힣a-z0-9])(?:" + names + ")(?=$|[^가-힣]|사이즈|으로|로(?!우)|이요|요|하나|한|두|를|을|은|는|도)"), " " + size.toLowerCase(java.util.Locale.ROOT) + " "); }

    private final String text;

    public SpokenBag(String said) {
        String t = said == null ? "" : said.toLowerCase(java.util.Locale.ROOT).replace('’', '\'').strip();
        for (var l : LETTERS) t = l.getKey().matcher(t).replaceAll(l.getValue());
        this.text = t;
    }

    /** 사이즈 이름을 글자로 바꾼 글 */
    public String text() { return text; }

    /** 담아 달라고 했는가 */
    public boolean asks() { return (ASKS.matcher(text).find() || more()) && !refuses(); }

    public boolean more() { return text.matches("(?:하나|한 개|한 벌|1개) ?더(?:요| (?:담아|추가해) ?(?:줘|주세요))?[.!]?") && !refuses(); }

    public boolean acknowledgement() { return text.matches("(?:네|예|응|네요|네 맞아요|좋아요|ok|okay|yes)[.!]?"); }

    public boolean refuses() { return NOT.matcher(text).find(); }

    /** 말한 수량. 말하지 않았거나 두 가지를 말했으면 null */
    public Integer qty() {
        Set<Integer> all = new LinkedHashSet<>();
        Matcher m = QTY.matcher(text);
        while (m.find()) all.add(m.group(3) != null ? Integer.valueOf(m.group(3)) : COUNT.get(first(m.group(1), m.group(2), m.group(4))));
        return all.size() == 1 && all.iterator().next() > 0 ? all.iterator().next() : null;
    }

    /** 화면에 보인 차례로 말한 상품. 차례를 말하지 않았거나 두 가지면 null */
    public String nth(List<String> onScreen) {
        Set<String> all = new LinkedHashSet<>();
        Matcher m = NTH.matcher(text);
        while (m.find()) {
            String w = first(m.group(1), m.group(4));
            int n = m.group(3) != null || "last".equals(w) ? onScreen.size() : m.group(2) != null ? Integer.parseInt(m.group(2)) : ORDER.get(w);
            all.add(n >= 1 && n <= onScreen.size() ? onScreen.get(n - 1) : "");
        }
        return all.size() == 1 && !all.iterator().next().isEmpty() ? all.iterator().next() : null;
    }

    /** 차례를 말했는가 */
    public boolean ordered() { return NTH.matcher(text).find(); }

    private static String first(String... all) {
        for (String s : all) if (s != null) return s;
        return null;
    }
}
