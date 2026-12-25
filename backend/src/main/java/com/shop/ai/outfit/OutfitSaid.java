package com.shop.ai.outfit;

import com.shop.ai.outfit.OutfitState.Want;
import com.shop.ai.search.Amounts;
import com.shop.ai.search.Said;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.Stated;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 코디에서 고객이 또렷이 말한 총액과, 부위마다 말한 색, 소재, 사이즈 (STB-160). 값은 찾기와 같은 Stated가 읽고, 여기서는 어느 부위의 말인지만 정한다.
 * 부위를 알 수 없으면 짐작해 필수로 넣지 않는다: 모든 부위의 선호로 두고, 없어서 풀면 풀었다고 적는다
 */
final class OutfitSaid {

    private static final Map<String, String> WORDS = new LinkedHashMap<>();
    static {
        WORDS.put("OUTER", "outerwear|outer|coats?|jackets?|blazers?|parkas?|아우터|겉옷|코트|재킷|자켓|점퍼|패딩|블레이저");
        WORDS.put("TOP", "tops?|shirts?|t-shirts?|tees?|knits?|sweaters?|blouses?|cardigans?|상의|윗옷|셔츠|티셔츠|니트|스웨터|블라우스|카디건|가디건");
        WORDS.put("BOTTOM", "bottoms?|pants|trousers|jeans|skirts?|shorts|slacks|하의|아래옷|바지|청바지|팬츠|슬랙스|스커트|치마");
        WORDS.put("DRESS", "dress(?:es)?|원피스|드레스");
        WORDS.put("SHOES", "shoes?|sneakers?|boots?|loafers?|heels|신발|구두|스니커즈|운동화|부츠|로퍼");
        WORDS.put("HAT", "hats?|caps?|beanies?|모자|비니|캡");
        WORDS.put("SCARF", "scarf|scarves|mufflers?|스카프|머플러|목도리");
        WORDS.put("BAG", "bags?|totes?|backpacks?|purses?|가방|백팩|토트백|숄더백|핸드백");
    }
    private static final Pattern PART = Pattern.compile(String.join("|", WORDS.values().stream().map(w -> "((?<![a-z가-힣-])(?:" + w + ")(?![a-z-]))").toList()));
    private static final List<String> NAMES = List.copyOf(WORDS.keySet());
    /** 부위 뒤에 그 부위의 말이 이어진다: "상의는 검정", "a top in black" */
    private static final Pattern AFTER = Pattern.compile("^\\s*(?:은|는|(?:should|must|to|has to|need to) be|in|:)(?=\\s|$)");
    private static final Pattern ALL = Pattern.compile("\\ball[- ](?!the\\b|my\\b|your\\b|these\\b|those\\b|of\\b|items\\b)|\\b(?:everything|entirely|head to toe|top to toe|both|every (?:piece|item)|monochrome)\\b(?!\\s+(?:under|up to|below|within|less|for)\\b)|(?:모두|전부|둘 ?다|(?<![가-힣])다)(?=\\s)(?!\\s*(?:합|해서|총|₩|[0-9]))|통일|올(?=\\s?(?:검정|블랙|화이트|흰))|머리부터");
    /** 총액이 아니라 한 벌의 값: "각각 10만 원 이하", "under 100,000 won each" */
    private static final Pattern EACH = Pattern.compile("\\b(?:each|apiece|per (?:item|piece)|a piece|every (?:item|piece))\\b|각각|각자|하나(?:에|당|씩)|한 ?벌에|벌당|개당|장당|하나하나|한 ?개");
    private static final Pattern WHOLE = Pattern.compile("\\b(?:total|altogether|in all|all together|whole|outfit|look|set|budget|combined|overall|everything)\\b|총|합쳐|합해|합계|전체|전부|모두|다 ?해서|예산|코디|세트|한 ?벌|같이|함께|포함|\\bincluding\\b|(?:신발|가방|모자|구두|스카프)까지");
    private static final Pattern SUM = Pattern.compile("총|합쳐|합해|합계|합이|\\b(?:total|altogether|combined|in all)\\b");
    private static final Pattern MONEY = Pattern.compile("[0-9][0-9,.]*\\s*(?:만|천|k\\b|won|원|krw)|₩\\s*[0-9]|[0-9]{1,3},[0-9]{3}");

    /** @param max 이하로 고친 총액. "미만"이면 1을 뺀 값이고 under가 참 */
    record Budget(long max, boolean under) {}

    private final Said said;
    private final Stated stated;
    private final String text;

    OutfitSaid(Said said) {
        this.said = said;
        this.stated = said.stated();
        this.text = said.text();
    }

    Said said() { return said; }

    /** 또렷이 말한 총액. 없거나 한 부위의 값이면 null */
    Budget budget(List<String> parts) {
        List<String> max = stated.values(Kind.MAX_PRICE), below = stated.values(Kind.PRICE_BELOW);
        if (onePiece(parts)) return null;
        if (max.isEmpty() && below.isEmpty()) return spoken();
        return max.isEmpty() ? new Budget(Long.parseLong(below.getFirst()) - 1, true) : new Budget(Long.parseLong(max.getFirst()), false);
    }

    /** 찾기에서는 상한인지 모르는 금액도, 코디에서 한도나 가진 돈으로 말하면 총액이다: "300,000 won altogether at most", "I've got 300,000 won for this", "300,000 is my limit" */
    private Budget spoken() {
        for (String c : clauses(text)) {
            if (FLOOR.matcher(c).find() || !LIMIT.matcher(c).find() || !stated.values(Kind.MIN_PRICE).isEmpty()) continue;
            List<Long> all = Amounts.in(c).stream().filter(a -> a >= 10_000).toList();
            if (all.size() == 1 && Kind.MAX_PRICE.accepts(all.getFirst().toString()) && !stated.denied(Kind.MAX_PRICE, all.getFirst().toString())) return new Budget(all.getFirst(), false);
        }
        return null;
    }

    private static final Pattern LIMIT = Pattern.compile("\\b(?:i|we)(?:'ve|'d| have| had)? (?:only |just |about |roughly )*(?:got|have|can spend|can do|set aside)\\b|\\bat (?:the )?most\\b|\\b(?:limit|max(?:imum)?|ceiling|cap|tops|to spend|to work with|is all i have)\\b|한도|최대|많아야|가지고 ?있|갖고 ?있|있어요|있는데|쓸 ?수 ?있|안에서");
    private static final Pattern FLOOR = Pattern.compile("\\b(?:at least|minimum|or more|over|above)\\b|이상|최소|부터");

    /** 싫다고 한 색과 소재. 부위에 붙여 말했으면 그 부위만 */
    List<String> refused() {
        List<String> out = new ArrayList<>();
        for (Kind k : List.of(Kind.COLOR, Kind.MATERIAL)) for (String v : stated.refused(k)) {
            Set<String> at = new LinkedHashSet<>();
            for (String c : clauses(text)) {
                at.addAll(right(c, k, v));
            }
            if (at.isEmpty()) out.add(k + "=" + v);
            else at.forEach(p -> out.add(p + ":" + k + "=" + v));
        }
        return out;
    }

    /** 싫다는 값이 바로 붙은 부위만: "검정 하의는 싫어요", "하의는 검정 말고". "흰색은 빼고 상의 하의요"는 부위를 말한 것이 아니다 */
    private Set<String> right(String c, Kind k, String v) {
        Set<String> out = new LinkedHashSet<>();
        List<MatchResult> parts = PART.matcher(c).results().toList();
        for (int i = 0; i < parts.size(); i++) {
            MatchResult m = parts.get(i);
            String[] before = c.substring(0, m.start()).strip().split("[\\s,:]+");
            if (before.length > 0 && !NEGATED.matcher(before[before.length - 1]).find() && said.has(before[before.length - 1], k, v)) out.add(part(m));
            String after = c.substring(m.end(), i + 1 < parts.size() ? parts.get(i + 1).start() : c.length());
            if (AFTER.matcher(after).find() && said.has(after, k, v)) out.add(part(m));
        }
        return out;
    }

    private static final Pattern NEGATED = Pattern.compile("말고|빼고|제외|싫");

    /** 고객이 이 값을 다른 부위에만 붙여 말했다 */
    boolean elsewhere(String part, Kind k, String v) {
        Set<String> at = new LinkedHashSet<>();
        for (String c : clauses(text)) {
            Set<String> here = places(c, k, v);
            if (here == null) continue;
            if (here.isEmpty() || ALL.matcher(c).find()) return false;
            at.addAll(here);
        }
        return !at.isEmpty() && !at.contains(part);
    }

    /** 말한 금액이 총액이 아니라 한 벌이나 한 부위의 값이다. 지킬 수 없으므로 총액으로 쓰지 않고 적는다 */
    boolean onePiece(List<String> parts) {
        if (stated.values(Kind.MAX_PRICE).isEmpty() && stated.values(Kind.PRICE_BELOW).isEmpty() && stated.unclear(Kind.MAX_PRICE).isEmpty()) return false;
        for (String c : clauses(text)) if (MONEY.matcher(c).find()) {
            if (EACH.matcher(c).find() && !SUM.matcher(c).find()) return true;
            Set<String> named = new LinkedHashSet<>();
            PART.matcher(c).results().forEach(m -> named.add(part(m)));
            if (named.size() == 1 && parts.size() > 1 && !WHOLE.matcher(c).find()) return true;
        }
        return false;
    }

    /**
     * 말했지만 코디에 적용하지 못한 것의 이름 (STB-161). 상품 찾기와 같은 이름을 쓴다.
     * 자리에 맞추기는 스타일리스트가 하는 일이고, 싫다고 한 색과 소재는 이미 뺐으므로 적지 않는다. 고객이 가진 옷을 꾸민 말도 적지 않는다
     */
    List<String> unmet(List<String> parts) {
        List<String> out = new ArrayList<>();
        if (onePiece(parts)) out.add("Price per item");
        if (!stated.values(Kind.MIN_PRICE).isEmpty()) out.add("Lowest price");
        if (!stated.values(Kind.ON_SALE).isEmpty()) out.add("On sale");
        new Said(OWNED.matcher(text).replaceAll(" "), List::of).stated().notes(SearchState.EMPTY, Map.of()).stream()
                .filter(n -> !n.equals("Occasion") && !n.startsWith("Not ") && Stream.of(Kind.COLOR, Kind.MATERIAL).noneMatch(k -> k.accepts(n.toUpperCase(Locale.ROOT)))).forEach(out::add);
        return out.stream().distinct().toList();
    }

    /** "my striped shirt", "제 줄무늬 셔츠" */
    private static final Pattern OWNED = Pattern.compile("\\b(?:my|his|her) (?:[a-z-]+ ){0,3}?(?:" + String.join("|", WORDS.values()) + ")\\b|(?<![가-힣])(?:제|내|제가 가진|갖고 있는) (?:[가-힣]+ ){0,3}?(?:" + String.join("|", WORDS.values()) + ")");

    /** 부위마다 말한 색, 소재, 사이즈. must가 거짓이면 어느 부위의 말인지 모르는 것 */
    List<Want> wants(List<String> parts) {
        List<Want> out = new ArrayList<>();
        for (Kind k : List.of(Kind.COLOR, Kind.MATERIAL, Kind.SIZE)) for (String v : values(k)) {
            if (!k.accepts(v)) continue;
            Set<String> at = new LinkedHashSet<>();
            boolean all = false, named = false;
            for (String c : clauses(text)) {
                Set<String> here = places(c, k, v);
                if (here == null) continue;
                named |= !here.isEmpty();
                at.addAll(here);
                all |= here.isEmpty() && ALL.matcher(c).find() || ALL.matcher(c).find() && here.size() <= 1 && !PARTLY.matcher(c).find();
            }
            List<String> fit = parts.stream().filter(p -> k != Kind.SIZE || sized(p, v)).toList();
            if (all) fit.forEach(p -> out.add(new Want(p, k, v, true)));
            else if (named) at.stream().filter(parts::contains).forEach(p -> out.add(new Want(p, k, v, true)));
            else fit.forEach(p -> out.add(new Want(p, k, v, k == Kind.SIZE)));
        }
        for (Kind k : List.of(Kind.COLOR, Kind.MATERIAL, Kind.SIZE)) beside(k, parts, out);
        return out;
    }

    /** 찾기의 Stated는 상품이 없는 마디("모두 검정으로")의 색을 이름일 수 있다고 보고 넣지 않는다. 코디에서 모두라고 한 마디의 색은 또렷하다 */
    private Set<String> values(Kind k) {
        Set<String> out = new LinkedHashSet<>(stated.values(k));
        if (k == Kind.COLOR) for (String c : clauses(text)) if (ALL.matcher(c).find()) for (String v : stated.mentioned(k)) if (said.has(c, k, v) && !stated.denied(k, v) && !stated.doubted(k, v)) out.add(v);
        return out;
    }

    /** 찾기가 조건으로 보지 않았지만 고르는 부위에 바로 붙은 말("가죽 구두"). 가진 옷("my black pants")이면 쓰지 않는다 */
    private void beside(Kind k, List<String> parts, List<Want> out) {
        for (String v : stated.mentioned(k)) if (k.accepts(v) && !stated.values(k).contains(v) && !stated.denied(k, v) && !stated.doubted(k, v)) for (String c : clauses(text)) {
            Set<String> at = places(c, k, v);
            if (at != null) for (String p : at) if (parts.contains(p) && (k != Kind.SIZE || sized(p, v)) && out.stream().noneMatch(w -> w.part().equals(p) && w.kind() == k) && !OWN.matcher(c).find()) out.add(new Want(p, k, v, true));
        }
    }

    private static final Pattern OWN = Pattern.compile("\\b(?:my|his|her|these|those) (?:[a-z]+ ){0,3}?(?:" + String.join("|", WORDS.values()) + ")\\b|(?<![가-힣])(?:제|내|이미|갖고|가진|있는)(?![가-힣])|goes? with|match(?:es|ing)?|어울리");
    private static final Pattern PARTLY = Pattern.compile("\\ball[- ](?:the|my|your|these|those|of|items)\\b|\\bboth of\\b");

    /** 이 마디에서 값이 붙은 부위들. 값이 없으면 null, 값은 있는데 부위를 모르면 빈 것 */
    private Set<String> places(String c, Kind k, String v) {
        if (!said.has(c, k, v)) return null;
        Set<String> out = new LinkedHashSet<>();
        List<MatchResult> parts = PART.matcher(c).results().toList();
        int from = 0;
        for (int i = 0; i < parts.size(); i++) {
            MatchResult m = parts.get(i);
            int next = i + 1 < parts.size() ? parts.get(i + 1).start() : c.length();
            if (from <= m.start() && said.has(c.substring(from, m.start()), k, v)) out.add(part(m));
            from = m.end();
            if (AFTER.matcher(c.substring(m.end(), next)).find()) {
                if (said.has(c.substring(m.end(), next), k, v)) out.add(part(m));
                from = next;
            }
        }
        return out;
    }

    private static boolean sized(String part, String v) {
        return switch (part) {
            case "SHOES" -> v.matches("S[0-9]{3}");
            case "BOTTOM" -> v.matches("W[0-9]{2}|[0-9]{2}|X{0,2}[SML]|XS");
            case "OUTER", "TOP", "DRESS" -> v.matches("X{0,2}[SML]|XS|2XL");
            default -> false;
        };
    }

    private static String part(MatchResult m) {
        for (int i = 0; i < NAMES.size(); i++) if (m.group(i + 1) != null) return NAMES.get(i);
        throw new IllegalStateException();
    }

    private static String[] clauses(String t) { return t.split("[!?;\\n]+|[.](?=\\s|$)|,(?=\\s)"); }
}
