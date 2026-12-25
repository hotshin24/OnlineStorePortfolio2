package com.shop.ai.answer;

import com.shop.ai.search.Materials;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 고객의 상품 찾기 답에서 색, 사이즈, 소재, 값, 할인, 품절을 말하는 문장이 어느 상품의 말인지 정하고 그 상품의 자료와 맞댄다 (STB-156 셋째 판정).
 * 낱말이 자료 어딘가에 있는 것으로는 모자란다: 다른 상품의 값을 붙인 말도 낱말은 모두 자료에 있다. 어느 상품인지 정해지지 않으면 뺀다. 카드에 같은 값이 이미 보인다
 */
final class CardFacts {

    /** @param text 이 상품에서 읽은 것 모두 */
    private record Card(String no, String name, String text, Set<String> colors, Set<String> sizes, BigDecimal price, BigDecimal discount, boolean soldOut) {}

    private static final int CI = Pattern.CASE_INSENSITIVE;
    private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?])\\s+|\\n"), CLAUSE = Pattern.compile("\\s*;\\s*|,?\\s+(?:and|while|but|whereas|though|although)\\s+", CI),
            NOT = Pattern.compile("\\b(?:not|no|none|neither|nor|never|without|\\w+n['’]?t)\\b", CI), MONEY = Pattern.compile("(?:₩|\\bKRW ?|\\bwon ?)?([0-9][0-9,]*(?:\\.[0-9]+)?)( ?%)?"),
            SIZE = Pattern.compile("(?<![A-Za-z'’-])(XXS|XS|XL|XXL|XXXL|FREE|W[0-9]{2}|S[0-9]{3})(?![A-Za-z-])|\\b(?i:sizes?|in(?: an?)?) (?:an? )?(S|M|L)\\b(?!['’])|(?<=[,/] ?)(S|M|L)\\b|\\b(S|M|L)(?=(?:,| and| or|/) ?(?:S|M|L|X))"),
            SIZE_WORD = Pattern.compile("\\b(?:in|sizes?|an?) (?:an? |size )?(extra small|extra large|small|medium|large)\\b", CI),
            SALE = Pattern.compile("\\b(?:on sale|discount\\w*|marked down|reduced|sale price|off)\\b", CI), SOLD = Pattern.compile("\\b(?:sold[- ]out|out of stock|unavailable|(?:not|isn['’]?t|no longer) (?:currently |now )?(?:available|in stock))\\b", CI),
            // 자료에 없는 견줌: 길이, 무게, 따뜻함. 값만 견줄 수 있다
            THAN = Pattern.compile("\\b(?:than|compared (?:to|with)|the (?:other|former|latter|first|second|third|last)(?: (?:one|two|coat|style|option))?)\\b", CI), LESS = Pattern.compile("\\b(?:cheaper|less expensive|costs? less|(?:is )?priced lower|lower[- ]priced|more affordable)\\b", CI), MORE = Pattern.compile("\\b(?:pricier|more expensive|costs? more|(?:is )?priced higher|higher[- ]priced)\\b", CI),
            CHEAPEST = Pattern.compile("\\b(?:cheapest|lowest[- ]priced|least expensive|most affordable)\\b", CI), DEAREST = Pattern.compile("\\b(?:priciest|most expensive|highest[- ]priced)\\b", CI), ER = Pattern.compile("\\b[a-z]{3,}er than\\b|\\b(?:more|less) \\w+ than\\b", CI),
            BOTH = Pattern.compile("\\b(?:both|all|each|every|they|these|those|them|their)\\b", CI), HAS = Pattern.compile("\\b(?:ha(?:s|ve)|with|features?|comes?|made|includes?)\\b", CI),
            POINTS = Pattern.compile("\\b(?:here (?:are|is)|here['’]s|below|above|take a look|these|this one|have a look|check (?:it|them) out)\\b", CI);
    private static final List<String> COLORS = List.of("black", "white", "ivory", "cream", "beige", "camel", "brown", "grey", "gray", "charcoal", "navy", "blue", "green", "khaki", "olive", "red", "burgundy", "wine", "pink", "purple", "yellow", "orange", "silver", "gold", "mustard", "tan", "teal", "mint", "lavender", "multi");
    private static final Map<String, String> SIZE_NAME = Map.of("extra small", "XS", "small", "S", "medium", "M", "large", "L", "extra large", "XL");

    private CardFacts() {}

    static boolean negative(String s) { return NOT.matcher(s).find(); }

    static boolean color(String w) { return COLORS.contains(w); }

    /** @param shown 화면에 함께 보이는 상품. 비었으면 읽은 상품 모두 @return 맞는 문장만 남긴 글 */
    static String kept(String text, Collection<Outcome> evidence, Result found, Collection<String> shown) {
        Map<String, Card> all = cards(evidence, found);
        Set<String> asked = asked(found);
        List<Card> scope = new ArrayList<>(all.values().stream().filter(c -> shown.contains(c.no)).toList());
        if (scope.isEmpty()) scope.addAll(all.values());
        List<String> out = new ArrayList<>();
        List<Card> last = List.of();
        for (String s : SENTENCE.split(text)) {
            if (s.isBlank()) continue;
            List<Card> named = named(s, all.values());
            boolean ok = found != null && found.hits().isEmpty() && found.soldOutHits().isEmpty() && POINTS.matcher(s).find() && !NOT.matcher(s).find() ? false
                    : !counts(s, all.values(), found, scope.size()) ? false : s.strip().endsWith("?") || all.isEmpty() || (named.size() > 1 ? several(s, named, all.values(), asked) : right(s, named.size() == 1 ? named : last.size() == 1 && !BOTH.matcher(s).find() ? last : scope, all.values(), named.isEmpty() && last.size() != 1 ? asked : Set.of()));
            if (ok) out.add(s.strip());
            if (!named.isEmpty()) last = named;
        }
        return String.join(" ", out);
    }

    /** 상품을 둘 이상 부른 문장: 마디마다 그 상품의 것이어야 하고, 견준 말은 값만 셈해서 맞을 때 남긴다 */
    private static boolean several(String s, List<Card> named, Collection<Card> all, Set<String> asked) {
        if (THAN.matcher(s).find() || ER.matcher(s).find()) {
            if (named.size() != 2 || !LESS.matcher(s).find() == !MORE.matcher(s).find() || NOT.matcher(s).find() || ER.matcher(LESS.matcher(MORE.matcher(s).replaceAll(" ")).replaceAll(" ")).find()) return false;
            Card a = named.get(0), b = named.get(1);
            return a.price != null && b.price != null && (LESS.matcher(s).find() ? a.price.compareTo(b.price) < 0 : a.price.compareTo(b.price) > 0) && plainOnly(s, named, all);
        }
        for (String c : CLAUSE.split(s)) {
            List<Card> here = named(c, all);
            if (!right(c, here.isEmpty() ? named : here, all, Set.of())) return false;
        }
        return true;
    }

    /** 값을 견준 문장에 다른 값까지 있으면 어느 상품의 것인지 정할 수 없다 */
    private static boolean plainOnly(String s, List<Card> named, Collection<Card> all) {
        String rest = without(s, named);
        List<BigDecimal> money = MONEY.matcher(rest).results().filter(m -> m.group(2) == null).map(m -> number(m.group(1))).filter(n -> n.compareTo(BigDecimal.valueOf(1000)) >= 0).toList();
        if (!money.isEmpty() && !money.equals(named.stream().map(Card::price).toList())) return false;   // 두 값을 함께 적었으면 부른 차례와 같아야 한다
        return Materials.unsupported(rest, "").isEmpty() && colors(rest, all).isEmpty() && sizes(rest).isEmpty() && MONEY.matcher(rest).results().allMatch(m -> m.group(2) == null) && !SALE.matcher(rest).find() && !SOLD.matcher(rest).find();
    }

    /** 이 말의 값이 about의 상품 모두에서 맞는가. asked는 고객의 조건으로 이미 걸러 모두에 맞는 값 */
    private static boolean right(String s, List<Card> about, Collection<Card> all, Set<String> asked) {
        if (about.isEmpty()) return true;
        String rest = without(s, about);
        if (about.size() == 1 && all.size() > 1 && LESS.matcher(rest).find() != MORE.matcher(rest).find() && !NOT.matcher(rest).find()) {   // "is the cheaper one", "costs less than the others"
            if (!extreme(about, all, LESS.matcher(rest).find())) return false;
            rest = OTHERS.matcher(LESS.matcher(MORE.matcher(rest).replaceAll(" ")).replaceAll(" ")).replaceAll(" ");
        }
        if (THAN.matcher(rest).find() || ER.matcher(rest).find()) return false;   // 무엇과 견주는지 이름이 없다
        boolean not = NOT.matcher(rest).find();
        if ((CHEAPEST.matcher(rest).find() || DEAREST.matcher(rest).find()) && !extreme(about, all, CHEAPEST.matcher(rest).find())) return false;
        if ((LESS.matcher(rest).find() || MORE.matcher(rest).find())) return false;
        boolean sold = SOLD.matcher(rest).find();
        Set<String> sizes = sizes(rest);
        for (Card c : about) {
            if (sold) {   // 품절은 그 상품이 품절이거나, 말한 사이즈가 남은 사이즈에 없을 때만
                if (!c.soldOut && (sizes.isEmpty() || sizes.stream().anyMatch(c.sizes::contains))) return false;
                continue;
            }
            for (String color : colors(rest, all)) if (!asked.contains(color) && has(c, color) == not) return false;
            for (String size : sizes) if (!asked.contains(size) && c.sizes.contains(size) == not) return false;
            List<String> none = Materials.unsupported(rest, c.text);
            if (!not && about.size() > 1 && each(rest, about)) none = List.of();
            if (!not && ONLY.matcher(rest).find() && about.size() == 1 && Materials.unsupported(rest, "").stream().anyMatch(m -> all.stream().anyMatch(o -> o != c && !Materials.unsupported(rest2(s, about), o.text).contains(m)))) return false;
            if (!shape(rest, c)) return false;
            for (String m : Materials.unsupported(rest, "")) if (!asked.contains(m.toUpperCase(Locale.ROOT)) && none.contains(m) != not) return false;
            if (SALE.matcher(rest).find() && (c.discount == null || c.discount.signum() > 0 == not)) return false;
            if (!not) for (Matcher m = MONEY.matcher(rest); m.find(); ) {
                BigDecimal n = number(m.group(1));
                if (m.group(2) != null ? !(c.discount != null && c.discount.compareTo(n) == 0 && SALE.matcher(rest).find()) && !c.text.contains(m.group(1) + "%") : n.compareTo(BigDecimal.valueOf(1000)) >= 0 && !asked.contains(n.toPlainString()) && !numbers(c.text).contains(n)) return false;
            }
        }
        if (HAS.matcher(rest).find() && !not) {   // "has a removable belt": 다른 상품에만 있는 말을 붙이지 않는다
            Set<String> others = new HashSet<>();
            for (Card c : all) if (!about.contains(c)) others.addAll(ShopTalk.stems(c.text));
            for (String w : ShopTalk.stems(rest)) if (others.contains(w) && about.stream().anyMatch(c -> !ShopTalk.stems(c.text).contains(w))) return false;
        }
        return true;
    }

    private static String rest2(String s, List<Card> about) { return without(s, about); }

    /** "They are made of wool and nylon": 말한 소재가 모두 어느 상품엔가 있고, 상품마다 그 가운데 하나는 있다 */
    private static boolean each(String s, List<Card> about) {
        List<String> said = Materials.unsupported(s, "");
        return said.size() > 1 && said.stream().allMatch(m -> about.stream().anyMatch(c -> !Materials.unsupported(s, c.text).contains(m))) && about.stream().allMatch(c -> Materials.unsupported(s, c.text).size() < said.size());
    }

    /** 모양을 말하는 낱말은 그 상품의 글에 있어야 한다. 자리를 말하는 낱말(front)과 수(one)는 꾸미는 것까지 맞아야 한다. 있는 것을 없다고 하지 않는다 */
    private static boolean shape(String s, Card c) {
        String text = c.text.toLowerCase(Locale.ROOT).replace('-', ' '), said = s.toLowerCase(Locale.ROOT).replace('-', ' ');
        if (ASKED.matcher(said).find()) return true;
        boolean not = NOT.matcher(said).find();
        for (Matcher m = SHAPE.matcher(said); m.find(); ) if (Pattern.compile("\\b" + m.group(1)).matcher(text).find() == not) return false;
        for (Matcher m = PLACE.matcher(said); m.find(); ) {
            String noun = ShopTalk.stem(m.group(2));
            if (Pattern.compile("\\b" + Pattern.quote(noun)).matcher(text).find() && !Pattern.compile("\\b" + m.group(1) + "\\b(?:\\W+\\w+){0,2}\\W+" + Pattern.quote(noun)).matcher(text).find()) return false;
        }
        for (Matcher m = Pattern.compile("\\b(?:no|without(?: an?| any)?|(?:not|n['’]?t) have (?:an?|any)|lacks? (?:an?|any)) (?:\\w+ )?(\\w{3,})").matcher(said); m.find(); ) if (Pattern.compile("\\b" + Pattern.quote(ShopTalk.stem(m.group(1)))).matcher(text).find()) return false;
        for (Matcher m = Pattern.compile("\\b(?:one|a single|single) (?:\\w+ )?(\\w{3,})").matcher(said); m.find(); ) if (Pattern.compile("\\b(?:two|three|four|five|six|double|[2-9])\\b(?:\\W+\\w+){0,2}\\W+" + Pattern.quote(ShopTalk.stem(m.group(1)))).matcher(text).find()) return false;
        return true;
    }

    private static final Pattern OTHERS = Pattern.compile("\\bthan (?:the )?(?:others?|rest)(?: (?:one|ones|two|option|options|coat|style|styles))?\\b|\\bof the (?:two|three|four)\\b|\\bthe (?=(?:one|option)\\b)", CI), ONLY = Pattern.compile("\\bonly\\b", CI),
            ASKED = Pattern.compile("\\byou(?:['’]re| are)? (?:asked|looking|wanted|want|mentioned|need)\\b"),
            SHAPE = Pattern.compile("\\b(long(?!er\\b| time| way)|short(?!er\\b| list)|crop|slim|skinny|relax|loose|oversize|boxy|tight|fitted|tailor|wide(?!r\\b| range| variety| selection)|narrow|straight|flare|taper|thick|thin|heav|lightweight|soft|stiff|rigid|smooth|rough|matte|shiny|glossy|sheer|structured|unstructured|unlined|lined|padded|quilted|hooded|sleeveless|collarless|removable|detachable|fixed|adjustable|stretch|elastic|high waist|low waist|high rise|low rise|round|square|pointed|chunky|flat|ribbed|textured|plain|pattern|striped|checked|printed)\\w*"),
            PLACE = Pattern.compile("\\b(front|back|side|full|inner|outer|open|closed|hidden) (?:\\w+ )?(\\w{3,})"), NUMBERS = Pattern.compile("(?<![₩\\w.,-])([0-9]{1,3})(?![0-9%,.]*[0-9%]|\\w)(?:\\s+(\\w+))?(?:\\s+(\\w+))?");

    /** 1,000보다 작은 수는 찾은 수, 보이는 수이거나 상품의 글에 적힌 것이어야 한다. 어떤 동사로 말하든 같다 */
    private static boolean counts(String s, Collection<Card> all, Result found, int showing) {
        Set<Integer> ok = new HashSet<>(List.of(all.size(), showing));
        if (found != null) ok.addAll(List.of(found.total(), found.hits().size(), found.remaining()));
        if (found != null && SOLD.matcher(s).find()) ok.add(found.soldOut());
        if (Pattern.compile("\\b(?:only|just) (?:one|a single)\\b(?! (?:size|color|colour|pocket|button|made of))", CI).matcher(s).find() && found != null && found.total() != 1) return false;
        if (Pattern.compile("\\b(?:a couple|a pair|both)\\b", CI).matcher(s).find() && all.size() < 2 && !all.isEmpty()) return false;
        String said = ShopTalk.digits(s), data = ShopTalk.digits(all.stream().map(Card::text).collect(java.util.stream.Collectors.joining(" "))).toLowerCase(Locale.ROOT);
        for (Card c : all) said = said.replaceAll("(?i)" + Pattern.quote(c.name.isEmpty() ? c.no : c.name), " ");
        for (Matcher m = NUMBERS.matcher(said); m.find(); ) {
            String next = m.group(2) == null ? "" : m.group(2).toLowerCase(Locale.ROOT), then = m.group(3) == null ? "" : m.group(3).toLowerCase(Locale.ROOT);
            if (said.substring(0, m.start()).matches("(?is).*\\b(?:sizes?|waist|w|s)\\s*$")) continue;
            if (next.matches("colou?rs?|sizes?|shades?")) {
                int n = Integer.parseInt(m.group(1));
                List<Card> named = named(s, all);
                if ((named.isEmpty() ? all : named).stream().noneMatch(c -> (next.startsWith("s") && !next.startsWith("sh") ? c.sizes : c.colors).size() == n)) return false;
                continue;
            }
            if (!next.isEmpty() && (data.contains(m.group(1) + " " + next + (then.isEmpty() ? "" : " " + then)) || data.contains(m.group(1) + " " + next) && !next.matches("coats?|styles?|jackets?|items?|options?"))) continue;
            if (!ok.contains(Integer.parseInt(m.group(1)))) return false;
        }
        return true;
    }

    private static boolean extreme(List<Card> about, Collection<Card> all, boolean low) {
        if (about.size() != 1 || all.size() < 2 || all.stream().anyMatch(c -> c.price == null)) return false;
        Card a = about.getFirst();
        return all.stream().filter(c -> c != a).allMatch(c -> low ? a.price.compareTo(c.price) < 0 : a.price.compareTo(c.price) > 0);
    }

    private static boolean has(Card c, String color) { return c.colors.contains(color) || Pattern.compile("(?<![a-z])" + Pattern.quote(color) + "(?![a-z])").matcher(c.text.toLowerCase(Locale.ROOT)).find(); }

    /** 글에 나온 색. 자료의 색 이름을 긴 것부터 읽고, 남은 글에서 보통 색 이름을 읽는다 */
    private static Set<String> colors(String s, Collection<Card> all) {
        String rest = s.toLowerCase(Locale.ROOT);
        Set<String> out = new LinkedHashSet<>();
        for (String c : java.util.stream.Stream.concat(all.stream().flatMap(x -> x.colors.stream()).distinct().sorted(java.util.Comparator.comparingInt(String::length).reversed()), COLORS.stream()).toList()) {
            Matcher m = Pattern.compile("(?<![a-z])" + Pattern.quote(c) + "(?![a-z])").matcher(rest);
            if (!m.find()) continue;
            out.add(c);
            rest = m.replaceAll(" ");
        }
        return out;
    }

    private static Set<String> sizes(String s) {
        Set<String> out = new LinkedHashSet<>();
        for (Matcher m = SIZE.matcher(s); m.find(); ) out.add(m.group().replaceAll("^(?i:sizes?|in)(?: an?)? (?:an? )?", ""));
        for (Matcher m = SIZE_WORD.matcher(s); m.find(); ) out.add(SIZE_NAME.get(m.group(1).toLowerCase(Locale.ROOT)));
        out.remove("FREE");
        return out;
    }

    private static List<Card> named(String s, Collection<Card> all) {
        String l = s.toLowerCase(Locale.ROOT);
        Map<Card, Integer> at = new LinkedHashMap<>();
        for (Card c : all.stream().sorted(java.util.Comparator.comparingInt((Card c) -> c.name.length()).reversed()).toList()) {   // "Wool Coat"가 "Belted Wool Coat" 안에서 잡히지 않게 긴 이름부터
            int i = c.name.isEmpty() ? -1 : l.indexOf(c.name.toLowerCase(Locale.ROOT)), j = l.indexOf(c.no.toLowerCase(Locale.ROOT));
            if (i < 0 && j < 0) continue;
            at.put(c, i < 0 ? j : i);
            if (i >= 0) l = l.substring(0, i) + "\0".repeat(c.name.length()) + l.substring(i + c.name.length());
        }
        return at.entrySet().stream().sorted(Map.Entry.comparingByValue()).map(Map.Entry::getKey).toList();
    }

    private static String without(String s, List<Card> cards) {
        for (Card c : cards) {
            if (!c.name.isEmpty()) s = s.replaceAll("(?i)" + Pattern.quote(c.name), " ");
            s = s.replace(c.no, " ");
        }
        return s;
    }

    private static Set<String> asked(Result found) {
        Set<String> out = new HashSet<>();
        if (found != null && found.exact() && found.relaxed().isEmpty() && !found.hits().isEmpty()) found.state().conditions().forEach(x -> {
            for (String v : x.value().split(",")) {
                out.add(v);
                out.add(v.toLowerCase(Locale.ROOT).replace('_', ' '));
            }
        });
        return out;
    }

    private static Map<String, Card> cards(Collection<Outcome> evidence, Result found) {
        Map<String, Card> out = new LinkedHashMap<>();
        for (Outcome o : evidence) if (o.ok()) for (Map<String, Object> r : o.rows()) {
            if (!(r.get("styleNo") instanceof String no)) continue;
            if (found != null && found.hits().stream().noneMatch(h -> h.styleNo().equals(no)) && found.soldOutHits().stream().noneMatch(h -> h.styleNo().equals(no)) && o.tool().equals("find_products")) continue;   // 앞의 넓은 검색
            out.merge(no, new Card(no, Objects.toString(r.get("styleNm"), ""), r.toString(), lower(r.get("colors")), strings(r.get("sizesInStock")), r.get("price") instanceof Number n ? number(n.toString()) : null, r.get("discountRt") instanceof Number n ? number(n.toString()) : null, "sold out".equals(r.get("note"))),
                    (a, b) -> new Card(no, a.name.isEmpty() ? b.name : a.name, a.text + "\n" + b.text, both(a.colors, b.colors), both(a.sizes, b.sizes), b.price == null ? a.price : b.price, b.discount == null ? a.discount : b.discount, a.soldOut && b.soldOut));
        }
        if (found != null) for (var h : found.hits()) out.computeIfPresent(h.styleNo(), (no, c) -> new Card(no, c.name.isEmpty() ? h.styleNm() : c.name, c.text + "\n" + h, both(c.colors, lower(h.colors())), both(c.sizes, strings(h.sizesInStock())), c.price == null ? number(h.price().toPlainString()) : c.price, c.discount == null ? BigDecimal.valueOf(h.discountRt()) : c.discount, c.soldOut));
        return out;
    }

    private static Set<String> both(Set<String> a, Set<String> b) {
        Set<String> s = new LinkedHashSet<>(a);
        s.addAll(b);
        return s;
    }

    private static Set<String> strings(Object v) {
        Set<String> s = new LinkedHashSet<>();
        if (v instanceof Collection<?> l) l.forEach(x -> s.add(x.toString()));
        else if (v instanceof String t) s.addAll(Arrays.asList(t.split("\\s*,\\s*")));
        return s;
    }

    private static Set<String> lower(Object v) {
        Set<String> s = new LinkedHashSet<>();
        strings(v).forEach(x -> s.add(x.toLowerCase(Locale.ROOT)));
        return s;
    }

    private static Set<BigDecimal> numbers(String s) {
        Set<BigDecimal> out = new HashSet<>();
        for (Matcher m = Pattern.compile("[0-9][0-9,]*(?:\\.[0-9]+)?").matcher(s); m.find(); ) out.add(number(m.group().replaceAll(",+$", "")));
        return out;
    }

    private static BigDecimal number(String s) {
        BigDecimal n = new BigDecimal(s.replace(",", "")).stripTrailingZeros();
        return n.scale() < 0 ? n.setScale(0) : n;
    }
}
