package com.shop.ai.answer;

import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 고객의 상품 찾기 답(영어)에서 상품 정보에 있는 말로만 쓴 문장을 남긴다 (STB-156 셋째 판). 막을 과장을 모으는 대신, 문장의 낱말이 조회한 상품 정보,
 * 고객이 물은 말, 찾고 안내하는 데 쓰는 말 가운데 하나여야 한다. 찾은 수와 반대인 말("nothing matches")도 여기서 뺀다
 */
final class ShopTalk {

    private ShopTalk() {}

    private static final Set<String> PLAIN = Set.copyOf(Arrays.asList(("nothing ca wo unfortunately afraid pay payment buy purchase myself yourself a an the this that these those it its they them their there here i we you your our us me my one ones another other others both each all any some none neither either every more most less least few fewer first second third last next "
            + "and or but so if then than as at by for from in into of off on onto over to up down out under above below between with without within about around across along near per via while when where which who what how why because since until before after also too only just even still yet not no nor never don don't doesn didn isn aren wasn weren can can't cannot couldn could would should will won may might must do does did done be is are was were been being am have has had having "
            + "s t d ll ve re m let lets let's want wants need needs like likes prefer prefers looking look looks looked find finds found search searched searching see seen show shows showed shown check checked choose chose chosen pick picked picks select selected compare compared comparing narrow narrowed filter filtered sort sorted leave left kept keep keeps match matches matched matching closest close near fit fits suggest suggests recommend recommends tell ask help try change widen adjust add view open visit go goes went come comes came get gets take takes give gives start starts work works wear wears wearing worn pair pairs paired style styled layer finish finishes together set sets outfit outfits look option options choice choices item items product products piece pieces style styles result results list details detail page below price prices priced cost costs budget range won cheaper cheapest lower lowest higher highest expensive less total "
            + "size sizes color colors colour colours material materials category categories stock available unavailable sold currently now right today well good great nice easy simple sorry please thanks thank yes sure ok okay hello hi happy however instead maybe perhaps possible same different similar various available new also back full details information info condition conditions request question answer sale discount shipping orders order bag cart time way lot bit little much very really quite rather enough made make makes included include includes including comes called named based closes closed fastens features front side sides checkout place placing cancel return returns delivery delivered longer shorter long short bigger smaller starting everything anything something men women men's women's unisex person someone gift work dinner weekend trip day everyday season winter spring summer fall autumn occasion").split(" ")));
    private static final Pattern WORD = Pattern.compile("[\\p{L}][\\p{L}'’]*"), SENTENCE = Pattern.compile("(?<=[.!?])\\s+|\\n");
    private static final Pattern NONE = Pattern.compile("(?i)\\b(?:nothing|no (?:\\w+ ){0,3}(?:match(?:es)?|results?|options?|coats?|items?|products?|pieces?|styles?)|(?:couldn['’]?t|could not|can['’]?t|cannot|didn['’]?t|did not) find|(?:don['’]?t|do not) (?:have|sell|carry|stock|offer))\\b"),
            MANY = Pattern.compile("(?i)\\b(?:plenty|lots?(?= of)|loads|tons|many|several|numerous|countless|a (?:wide |large |great )?(?:range|variety|selection)|a (?:few|handful|number)(?= of|\\s+\\w+s\\b))\\b"),
            HUGE = Pattern.compile("(?i)\\b(?:dozens?|hundreds?|thousands?|millions?|half[- ]price|half off|twice)\\b"),
            SUPER = Pattern.compile("(?i)\\b(?!(?:closest|best|latest|largest|smallest|interest|west|vest|rest|chest|test|request|suggest|highest|lowest|cheapest|longest|shortest|priciest)\\b)[a-z]{3,}est\\b|\\b(?:best|perfect|ideal|unique|exclusive|guaranteed?|ultimate|must-have)\\b");
    private static final List<String> COUNT = List.of("two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty");

    /** 낱말로 쓴 수를 숫자로 (HX-1). "one"은 물건을 가리키는 말이라 두지 않는다 */
    static String digits(String s) {
        for (int i = 0; i < COUNT.size(); i++) s = s.replaceAll("(?i)(?<![\\w-])" + COUNT.get(i) + "(?![\\w-])", String.valueOf(i + 2));
        return s;
    }

    /**
     * 이 거름을 끄려면 -Dshop.ai.shop-words=off. 시연 앞의 안정화 조치다: 상품의 사실(자료에 있어야 함)과 입는 법, 색의 어울림 같은 일반적인 의견(자료가 없어도 됨)을
     * 나눌 자리가 여기다. 나누면 의견은 의견이라고 보이게 하고 사실만 맞댄다 (발표 뒤의 일). 끄면 이 낱말 검사만 꺼지고 값, 소재, 색, 사이즈, 수의 검사는 남는다
     */
    static final boolean ON = !"off".equals(System.getProperty("shop.ai.shop-words"));

    /** @return 남긴 글. 다 빠지면 서버가 찾은 결과로 쓴 문장 */
    static String kept(String text, String given, Collection<Outcome> evidence, Result found) {
        if (!ON) return text;
        Set<String> known = new HashSet<>();
        StringBuilder data = new StringBuilder();
        for (Outcome o : evidence) if (o.ok()) data.append(o.rows()).append(' ').append(o.summary()).append(' ').append(o.conditions()).append(' ');
        words(data.toString()).forEach(w -> known.add(stem(w)));
        boolean read = !data.isEmpty();   // 조회한 것이 없는 이어 묻기에서는 낱말을 맞댈 자료가 없다: 있다, 없다, 많다는 말만 본다
        words(given).stream().filter(w -> !Promises.claim(w) && !SUPER.matcher(w).find()).forEach(w -> known.add(stem(w)));
        String all = data.toString();
        List<String> l = Arrays.stream(SENTENCE.split(text)).filter(s -> !s.isBlank() && says(s, read ? known : null, all, found)).map(String::strip).toList();
        return l.isEmpty() ? found == null ? "Tell us what you are looking for, and we will search for it." : result(found) : String.join(" ", l);
    }

    private static boolean says(String s, Set<String> known, String data, Result found) {
        if (HUGE.matcher(s).find() && !data.toLowerCase(Locale.ROOT).contains(first(HUGE, s))) return false;
        if (SUPER.matcher(s).find() && !data.toLowerCase(Locale.ROOT).contains(first(SUPER, s))) return false;
        if (NONE.matcher(s).find() && found != null && !found.hits().isEmpty() && found.exact() && found.relaxed().isEmpty()) return false;
        if (NONE.matcher(s).find() && found == null || MANY.matcher(s).find() && (found == null || found.total() < 3)) return false;
        boolean not = CardFacts.negative(s) || s.strip().endsWith("?");   // 없는 색을 없다고 하는 말의 색은 자료에 없는 것이 당연하다
        if (known != null) for (String w : words(s)) if (!PLAIN.contains(w) && !known.contains(stem(w)) && !(not && CardFacts.color(w))) return false;
        return true;
    }

    private static String first(Pattern p, String s) {
        Matcher m = p.matcher(s);
        return m.find() ? m.group().toLowerCase(Locale.ROOT) : "";
    }

    /** 찾은 결과로 서버가 쓰는 한 줄 */
    static String result(Result found) {
        if (!found.notApplied().isEmpty()) return found.hits().isEmpty() ? "No styles matched the conditions we could apply." : "Here are results for the conditions we could apply.";
        if (found.hits().isEmpty()) return "Nothing matches all of your conditions right now. Try changing one of them.";
        if (!found.exact() || !found.relaxed().isEmpty()) return "Nothing matches everything you asked for, so here are the closest options.";
        return found.total() == 1 ? "Here is the one style that matches." : "We found " + String.format("%,d", found.total()) + " styles that match. Here are some of them.".replace(found.total() <= found.hits().size() && found.total() <= 4 ? " Here are some of them." : "\0", "");
    }

    /** 낱말의 줄기. 보통 말은 뺀다 */
    static Set<String> stems(String s) { return words(s).stream().filter(w -> !PLAIN.contains(w)).map(ShopTalk::stem).collect(java.util.stream.Collectors.toSet()); }

    private static List<String> words(String s) { return WORD.matcher(s.replaceAll("(?<=[a-z])(?=[A-Z])", " ")).results().map(m -> m.group().toLowerCase(Locale.ROOT).replace('’', '\'')).map(w -> w.replaceAll("(?:'s|'ve|'ll|'re|'d|'m|n't)$", "")).filter(w -> !w.isEmpty()).toList(); }

    static String stem(String w) {
        String x = w.length() > 4 ? w.replaceAll("(?:ies)$", "y").replaceAll("(?:ing|ed|es|s|ly|er)$", "") : w.length() == 4 ? w.replaceAll("s$", "") : w;
        return x.length() > 3 && x.endsWith("e") ? x.substring(0, x.length() - 1) : x;
    }
}
