package com.shop.ai.outfit;

import com.shop.ai.outfit.OutfitState.Want;
import com.shop.ai.search.Said;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.Stated;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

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
        if (max.isEmpty() && below.isEmpty() || onePiece(parts)) return null;
        return max.isEmpty() ? new Budget(Long.parseLong(below.getFirst()) - 1, true) : new Budget(Long.parseLong(max.getFirst()), false);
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

    /** 찾기가 조건으로 보지 않았지만 고르는 부위에 바로 붙은 말("가죽 구두", "shoes in 270"). 사이즈가 아니면 선호로만 쓴다 */
    private void beside(Kind k, List<String> parts, List<Want> out) {
        for (String v : stated.mentioned(k)) if (k.accepts(v) && !stated.values(k).contains(v) && !stated.denied(k, v) && !stated.doubted(k, v)) for (String c : clauses(text)) {
            Set<String> at = places(c, k, v);
            if (at != null) for (String p : at) if (parts.contains(p) && (k != Kind.SIZE || sized(p, v)) && out.stream().noneMatch(w -> w.part().equals(p) && w.kind() == k)) out.add(new Want(p, k, v, k == Kind.SIZE));
        }
    }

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
