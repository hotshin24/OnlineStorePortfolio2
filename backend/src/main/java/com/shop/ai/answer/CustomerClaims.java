package com.shop.ai.answer;

import com.shop.ai.search.Materials;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 고객 도우미가 약속한 것을 자료와 맞대어 본다 (HX-12): 배송, 할인, 교환·반품, 원산지, 기능, 인증, 인기와 재입고.
 * 나쁜 말을 모아 막지 않는다. 그 주제를 입에 올리면 이번 실행에서 읽은 <b>그 상품의 값</b>이 받쳐 줄 때만 남긴다: 할인은 discountRt, 배송비는 deliveryFee, 원산지와 기능은 그 상품의 글.
 * 도구가 주지 않는 것(도착하는 날, 반품 조건, 인기, 재입고)은 받쳐 줄 값이 없으므로 모른다고 말하거나 화면을 보라고 할 때만 남는다.
 */
final class CustomerClaims {

    /** 확인하지 못했다거나 화면에서 보라는 말. 이런 마디는 약속이 아니다 */
    private static final Pattern UNSURE = Pattern.compile("\\b(?:can(?:'t|not)|could(?:n't| not)|unable to|not able to|don't|do not|didn't|did not|doesn't|does not|isn't|is not|aren't|are not|wasn't|not)\\b(?: \\w+){0,3}? (?:check|confirm|verify|filter|say|tell|see|find|know|promise|guarantee|look up|have (?:any |the |that )?(?:information|details|data|info)|list(?:ed)?|mention(?:ed)?|show(?:n)?|specif\\w+|stated?|sure|available here|in (?:the|our) (?:data|details|product details))\\b"
            + "|\\b(?:don't|do not|doesn't|does not) have (?:\\w+ ){0,3}(?:dates?|times?|estimates?|details?|information|info|data)\\b"
            + "|\\bno (?:information|details|data|info|mention)\\b|\\b(?:please |you can )?(?:check|see|find|request|do|look at)\\b[^.!?]{0,60}\\b(?:page|checkout|bag|order details|customer service)\\b|\\bat checkout\\b|\\bcustomer service\\b"
            + "|(?:확인|알|찾|거르|말씀드리|약속|보장)[가-힣]{0,3} ?(?:수 (?:는 )?없|못|어렵|않)|모르|모릅|자료(?:가|에|는)[가-힣 ]{0,6}없|(?:화면|페이지|고객센터|주문서)에서 ?[^.!?]{0,12}(?:확인|보|볼|신청)", Pattern.CASE_INSENSITIVE);
    /** 고객의 말을 되짚은 마디: 뒤의 마디가 모른다고 하면 남긴다 */
    private static final Pattern ASKED = Pattern.compile("\\b(?:you|you'd|you're) (?:asked|mentioned|said|wanted|want|need|like|looking)\\b|\\bif you (?:need|want|prefer)\\b|찾으시|말씀하신|원하시|원하신", Pattern.CASE_INSENSITIVE);
    private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?。])\\s+|\\R+"), CLAUSE = Pattern.compile("\\s*;\\s*|,? (?=(?:but|however|though|although|while|so|and (?:it|they|the|we|delivery|shipping|returns?))\\b)|(?<=지만|는데|니다만|으나|[가-힣]고),? ");
    private static final Pattern EVERY = Pattern.compile("\\b(?:both|all|every|each|everything|whole|entire)\\b|모두|전부|다 |둘 ?다|전체", Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT = Pattern.compile("\\b(?:not|no|none|neither|nothing|never|without|\\w+n't)\\b|않|아니|아닙|없", Pattern.CASE_INSENSITIVE);
    private static final Pattern FREE = Pattern.compile("\\bfree\\b|\\bno (?:extra |additional )?(?:charge|cost|fee)|\\bcomplimentary\\b|\\bon us\\b|무료|공짜", Pattern.CASE_INSENSITIVE);
    private static final Pattern RATE = Pattern.compile("([0-9]+(?:\\.[0-9]+)?) ?(?:%|percent|퍼센트|프로)");
    private static final Pattern NUMBER = Pattern.compile("[0-9][0-9,]*(?:\\.[0-9]+)?");

    private static final Pattern DELIVERY = Pattern.compile("\\bdeliver(?:y|ies|ed|s|ing)?\\b|\\bshipp(?:ing|ed)\\b|\\bships?\\b|\\barrives?\\b|\\barriving\\b|\\bat your door\\w*|\\bdispatch\\w*|\\b(?:parcel|package|courier)s?\\b|\\bin the (?:mail|post)\\b|\\bon its way\\b|\\bpostage\\b|\\b(?:get|send|bring|have) (?:it|them|this|these) (?:to you|by|before|within|in time)\\b|배송|택배|배달|도착|받아 ?보실|받으실|보내 ?드", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHEN = Pattern.compile("\\b(?:tomorrow|today|tonight|overnight|next[- ]day|same[- ]day|within|days?|weeks?|weekend|hours?|soon|fast(?:er|est)?|quick(?:ly)?|express|on time|in time|(?:by|on|before|this|next) (?:mon|tues|wednes|thurs|fri|satur|sun)day|by christmas)\\b|내일|모레|오늘|당일|새벽|빠르|빨리|금방|이내|(?:일|주) ?(?:안|만)에|주말", Pattern.CASE_INSENSITIVE);
    private static final Pattern SALE = Pattern.compile("\\b(?:on sale|(?:the|our|this|a) (?:\\w+ )?sale|sale (?:price|items?|pieces?)|in the sale|discount(?:s|ed)?|marked[- ]down|markdowns?|reduced (?:to|from|price)|(?:price|cost) (?:cut|drop)|clearance|bargains?|special (?:offer|price)|(?:good|great|best) deals?|(?:lowest|best|special) (?:ever )?price|used to (?:cost|be (?:more|\\S*[0-9]))|you(?:'ll)? save|savings?|cheaper (?:than (?:before|usual|last)|now|today|this week)|price (?:is|has) (?:down|dropped)|promotions?|coupons?|promo codes?|[0-9]+ ?(?:%|percent) off)\\b|\\b(?:half|third|quarter)[- ](?:price|off)\\b|세일|할인|특가|쿠폰|프로모션|(?:제일|가장|평소보다|역대) ?(?:싸|저렴|최저)|최저가|가격이 ?(?:내려|내렸|떨어)", Pattern.CASE_INSENSITIVE);
    /** 앞으로의 날. 도구는 지금의 값만 주므로 무엇이 언제 온다거나 된다는 말은 받쳐 줄 값이 없다. 고객의 일정("for your trip next week")은 뺀다 */
    private static final Pattern LATER = Pattern.compile("(?<!\\btrip )(?<!\\bevent )(?<!\\bwedding )(?<!\\bparty )\\b(?:tomorrow|(?:by|before|in time for) (?:the |this |next )?(?:weekend|christmas|new year|\\w+day)|(?:next|this coming) (?:week|month|season|\\w+day)|in (?:a|an|[0-9]+|a few|a couple of) (?:days?|weeks?|months?)|takes? (?:about |only |just )?[0-9]+ (?:hours?|days?|weeks?))\\b|내일|모레|다음 ?(?:주|달)|며칠 ?(?:안|뒤|이면)", Pattern.CASE_INSENSITIVE);
    /** 할인이 언제까지라거나 쿠폰이 있다는 말. 값을 주는 도구가 없다 */
    private static final Pattern OFFER = Pattern.compile("\\b(?:(?:lowest|best) (?:ever )?price|(?:lower|cheaper|less) than (?:usual|before|ever)|used to (?:cost|be)|today only|only today|limited[- ]time|last chance|ends?|ending|until|while (?:it|they|stocks?) lasts?|this week(?:end)?(?: only)?|coupons?|promo codes?|promotions?)\\b|오늘만|까지만|마감|곧 ?끝|기간 ?한정|최저가|(?:제일|가장|평소보다|역대) ?(?:싸|저렴|최저)|쿠폰|프로모션", Pattern.CASE_INSENSITIVE);
    private static final Pattern POLICY = Pattern.compile("\\b(?:send (?:it|them|this) back|(?:repair|alter|replace|fix|hem)(?:ed|s)? (?:it|them|this)|(?:free|complimentary) (?:repairs?|alterations?)|returns|returnable|refund\\w*|exchang\\w+|warrant(?:y|ies)|price[- ]match\\w*|money[- ]back)\\b|\\breturn (?:it|them|this|these|your|any\\w*|within|for|policy)\\b|반품|환불|교환|품질 ?보증|무상 ?(?:수선|수리)", Pattern.CASE_INSENSITIVE);
    private static final Pattern POPULAR = Pattern.compile("\\b(?:selling (?:fast|out|quickly)|sells? out|almost (?:gone|sold out)|last (?:one|few|pieces?) (?:left|in stock)|the last one|only (?:a few|few|one|two|three) (?:\\w+ )?left|running (?:low|out)|low stock|hurry|won't last|(?:most |very |so |really )?popular|best[- ]?sell\\w+|trending|top[- ]rated|highly rated|well[- ]reviewed|(?:five|5)[- ]star|(?:customers?|shoppers?|people|buyers|everyone|everybody) (?:\\w+ )?(?:love|favou?rites?|bought|buy|chose|choose|pick(?:ed|s)?|prefer|rave)|among (?:our )?(?:customers|shoppers|buyers)|(?:half|most|many) of our (?:customers|shoppers)|sold out|sold (?:\\w+ )?(?:times|last)|(?:[0-9]+|one|two|three|four|five|few) (?:\\w+ )?(?:left|remaining)|everyone(?:'s| is) (?:loving|buying|wearing)|celebrit\\w+)\\b"
            + "|얼마 ?안 ?남|곧 ?품절|품절 ?임박|인기|잘 ?(?:팔|나가)|많이 ?(?:팔|찾)|후기가|평점|베스트|다들 ?|많은 ?분|누구나 ?(?:좋아|찾|사)|만 ?남|[0-9]+(?:벌|장|개) ?남|품절됐었", Pattern.CASE_INSENSITIVE);
    private static final Pattern RESTOCK = Pattern.compile("\\b(?:restock\\w*|back in stock|more (?:are|is) (?:coming|on the way)|available again)\\b|재입고|다시 들어", Pattern.CASE_INSENSITIVE);
    private static final String LANDS_KO = "(?:이탈리아|이태리|프랑스|영국|일본|미국|중국|독일|스페인|포르투갈|베트남|인도|터키|튀르키예|한국|스코틀랜드|유럽)(?:산(?![가-힣])|제(?![가-힣])| ?(?:에서|서) ?(?:만|제작|생산|짠|온)| ?장인| ?원단)";
    /** 문구 점검의 낱말(CopyCheck)에 없는 보증과 효능. 그 상품의 글에 같은 말이 있을 때만 남는다 */
    private static final Pattern PROOF = Pattern.compile("\\b(?:certifi\\w+|sensitive skin|safe (?:for|on)|skin[- ](?:friendly|safe)|non[- ]?toxic|(?:reliev|reduc|improv|prevent|help|sooth)\\w* (?:\\w+ ){0,3}(?:pain|stress|posture|circulation|allerg\\w+|sweat\\w*|odou?rs?|eczema|sleep)|doctors?|allerg\\w+|itch[- ]?free|cruelty[- ]free|fair[- ]trade|ethical\\w*|authentic\\w*|genuine|hand[- ]?(?:made|stitched|crafted|sewn|woven)|award\\w*|patent\\w*|scratch[- ]resistant|\\w+[- ]?proof|rain(?:y|s|coat)?|snow(?:y)?|(?:down|up) to (?:minus |-)?[0-9]+ ?(?:°|degrees|below)?|\\w+[- ](?:approved|tested|verified)|eczema|vegan|(?:your|the|on|for) skin|safety|for people with \\w+)\\b"
            + "|인증|민감(?:성|한) ?피부|알레르기|무독성|정품|수제|피부에 ?(?:좋|안전|순|자극)|통증|혈액 ?순환|특허|비(?:가|를)? ?(?:와도|맞아도|올 ?때)|(?:국내|해외|수입) ?(?:산|생산|제작|에서 ?(?:만|제작|생산))|" + LANDS_KO, Pattern.CASE_INSENSITIVE);
    /** 아니라는 꼴의 약속: "won't shrink" */
    private static final Pattern NEVER = Pattern.compile("\\b(?:won't|will not|never|doesn't|does not) (?:ever )?(?:shrink|fade|pill|wrinkle|crease|stretch out|lose \\w+ shape|need ironing)s?\\b|\\brain\\w*\\b[^.!?]{0,20}\\b(?:won't|isn't|no|not)\\b|\\bkeeps? (?:you|rain|water|wind|the \\w+) (?:\\w+ )?(?:dry|warm|out|cool)\\b|비(?:가|를)? ?(?:와도|맞아도|올 ?때)|(?:줄어들|색이 ?바래|구겨지|보풀이 ?(?:나|생기))지 ?않", Pattern.CASE_INSENSITIVE);
    /** 옷감의 일반적인 성질로 말할 수 있는 것. "울은 원래 통기성이 좋습니다"는 이 상품의 기능을 약속한 말이 아니다 */
    private static final Pattern FABRIC_NATURE = Pattern.compile("(?:breathab|insulat|moisture|wrinkle|crease|quick|odou?r).*", Pattern.CASE_INSENSITIVE);
    /** 말과 돈의 이름은 원산지가 아니다 */
    private static final Pattern NOT_ORIGIN = Pattern.compile("\\bkorean won\\b|\\bin (?:english|korean)\\b(?! (?:wool|cotton|silk|linen|leather|fabric))|\\b(?:english|korean) (?:version|language|name)\\b|\\bthe only\\b", Pattern.CASE_INSENSITIVE);

    /** 상품 하나에 대해 읽은 것을 모은 것. discount가 null이면 할인율을 받지 못했다 */
    private record Product(String name, String text, BigDecimal discount, BigDecimal fee, BigDecimal freeFrom) {
        /** 그 상품의 글이 이 낱말을 받쳐 주는가. 나라는 고시의 "대한민국"과 글의 "Korea"를 같은 것으로 본다 */
        boolean has(String clause, String word) {
            String facts = DENIED.matcher(text).replaceAll(" ");   // "not waterproof"는 방수의 근거가 아니다
            return facts.toLowerCase(Locale.ROOT).contains(word.toLowerCase(Locale.ROOT)) || DraftFacts.about("").toCheck("stylingTip", clause).contains(word) && !DraftFacts.about(facts).toCheck("stylingTip", clause).contains(word);
        }
    }

    private static final Pattern DENIED = Pattern.compile("\\b(?:not|non|isn't|never)[- ](?:\\w+ly )?[\\w-]+", Pattern.CASE_INSENSITIVE);

    private CustomerClaims() {}

    /**
     * @param shown 화면에 함께 보이는 상품이나 코디의 품번. 비었으면 읽은 상품 모두
     * @return 받쳐 줄 값이 없는 약속의 주제. 비었으면 남겨도 되는 글이다
     */
    static List<String> unsupported(String text, Collection<Outcome> evidence, Collection<String> shown) {
        Map<String, Product> read = products(evidence);
        List<Product> scope = new ArrayList<>(read.entrySet().stream().filter(e -> shown.contains(e.getKey())).map(Map.Entry::getValue).toList());
        if (scope.isEmpty()) scope.addAll(read.values());
        boolean soughtSale = evidence.stream().anyMatch(o -> o.ok() && o.rows().isEmpty() && o.conditions().containsKey("ON_SALE"));
        Set<String> out = new LinkedHashSet<>();
        for (String sentence : SENTENCE.split(SpokenNumbers.digits(text, Set.of()).replace('’', '\'').replaceAll("[\\u2010\\u2011\\u2012]", "-"))) {
            String[] clauses = CLAUSE.split(sentence);
            for (int i = 0; i < clauses.length; i++) {
                String c = clauses[i];
                if (UNSURE.matcher(c).find() && (NOT.matcher(c).find() || !FREE.matcher(c).find() && !WHEN.matcher(c).find())) continue;   // "Free delivery at checkout"은 약속이다
                if (ASKED.matcher(c).find() && rest(clauses, i)) continue;
                List<Product> named = scope.stream().filter(p -> p.name != null && c.toLowerCase(Locale.ROOT).contains(p.name.toLowerCase(Locale.ROOT))).toList();
                claim(c, sentence, named.isEmpty() ? scope : named, !named.isEmpty() || EVERY.matcher(c).find(), soughtSale, out);
            }
        }
        return List.copyOf(out);
    }

    /** 뒤의 마디 가운데 모른다고 한 것이 있는가 */
    private static boolean rest(String[] clauses, int i) {
        for (int j = i + 1; j < clauses.length; j++) if (UNSURE.matcher(clauses[j]).find()) return true;
        return false;
    }

    private static void claim(String clause, String sentence, List<Product> about, boolean all, boolean soughtSale, Set<String> out) {
        String c = clause;
        for (Product p : about) if (p.name != null) c = c.replaceAll("(?i)" + Pattern.quote(p.name), " ");   // "Italian Loafer"는 이름이다
        if (DELIVERY.matcher(c).find() && !delivery(c, sentence, about)) out.add("Delivery");
        if (!DELIVERY.matcher(c).find() && LATER.matcher(c).find() && !c.toLowerCase(Locale.ROOT).matches(".*\\b(?:your|for (?:a|the)) (?:\\w+ )?(?:trip|event|wedding|party|dinner|interview|meeting)\\b.*")) out.add("Dates");
        if (POLICY.matcher(c).find()) out.add("Returns");
        if (POPULAR.matcher(c).find()) out.add("Popularity");
        if (RESTOCK.matcher(c).find()) out.add("Restock");
        if (SALE.matcher(c).find() || about.stream().anyMatch(p -> p.discount != null) && OFFER.matcher(c).find() && c.toLowerCase(Locale.ROOT).matches(".*\\b(?:price|offer|deal)s?\\b.*")) {
            boolean not = NOT.matcher(c).find();
            Matcher rate = RATE.matcher(c);
            BigDecimal said = rate.find() ? plain(rate.group(1)) : null;   // 몇 %라고 했으면 그 상품의 할인율이어야 한다
            Predicate<Product> right = p -> p.discount != null && (p.discount.signum() > 0) != not && (not || said == null || p.discount.compareTo(said) == 0);
            if (OFFER.matcher(c).find() || !(not ? soughtSale && about.isEmpty() || holds(about, true, right) : holds(about, all, right))) out.add("Sale");
        }
        String plain = NOT_ORIGIN.matcher(c).replaceAll(" ");
        for (Matcher m = NEVER.matcher(plain); m.find(); ) feature(m.group().toLowerCase(Locale.ROOT), about, all, out);
        if (NOT.matcher(plain).find()) return;   // "방수는 아닙니다"는 약속이 아니다
        Set<String> words = new LinkedHashSet<>(DraftFacts.about("").toCheck("stylingTip", plain));
        words.removeIf(w -> Materials.isName(w) || FABRIC_NATURE.matcher(w).matches() && fabric(plain, about));   // 소재는 답 검사가 따로 본다
        for (Matcher m = PROOF.matcher(plain); m.find(); ) words.add(m.group().toLowerCase(Locale.ROOT));
        for (String w : words) if (!holds(about, all, p -> p.has(plain, w))) out.add("Feature: " + w);
    }

    private static void feature(String w, List<Product> about, boolean all, Set<String> out) { if (!holds(about, all, p -> p.has(w, w))) out.add("Feature: " + w); }

    private static boolean holds(List<Product> about, boolean all, Predicate<Product> right) { return !about.isEmpty() && (all ? about.stream().allMatch(right) : about.stream().anyMatch(right)); }

    /** 배송비는 받은 값과 같을 때만, 무료는 그 기준 금액을 함께 말하거나 배송비가 0원일 때만. 언제 온다는 말은 받쳐 줄 값이 없다 */
    private static boolean delivery(String c, String sentence, List<Product> about) {
        if (WHEN.matcher(c).find()) return false;
        Set<BigDecimal> said = new java.util.HashSet<>();
        for (Matcher m = NUMBER.matcher(com.shop.ai.search.Amounts.spelledOut(sentence)); m.find(); ) said.add(plain(m.group()));
        List<Product> known = about.stream().filter(p -> p.fee != null).toList();
        if (known.isEmpty()) return false;
        if (FREE.matcher(c).find()) return known.stream().anyMatch(p -> p.fee.signum() == 0 || p.freeFrom != null && said.contains(p.freeFrom));
        return known.stream().anyMatch(p -> said.contains(p.fee) || p.freeFrom != null && said.contains(p.freeFrom));
    }

    /** 이 마디가 이 상품에 있는 소재를 주어로 말하는가 */
    private static boolean fabric(String c, List<Product> about) {
        String facts = String.join("\n", about.stream().map(Product::text).toList());
        return Pattern.compile("\\b(?:naturally|generally|usually|often|tends? to|known for|원래|보통|대체로)\\b|(?:원래|보통|대체로)", Pattern.CASE_INSENSITIVE).matcher(c).find()
                && !Materials.supported(c, "") && Materials.supported(c, facts);
    }

    private static BigDecimal plain(Object n) { return new BigDecimal(n.toString().replace(",", "")).stripTrailingZeros(); }

    private static Map<String, Product> products(Collection<Outcome> evidence) {
        Map<String, Product> out = new LinkedHashMap<>();
        for (Outcome o : evidence) if (o.ok()) for (Map<String, Object> r : o.rows()) {
            if (!(r.get("styleNo") instanceof String no)) continue;
            Map<?, ?> fee = r.get("deliveryFee") instanceof Map<?, ?> f ? f : Map.of();
            Product now = new Product(r.get("styleNm") instanceof String n ? n : null, r.toString(), r.get("discountRt") == null ? null : plain(r.get("discountRt")),
                    fee.get("baseFee") == null ? null : plain(fee.get("baseFee")), fee.get("freeFrom") == null ? null : plain(fee.get("freeFrom")));
            out.merge(no, now, (a, b) -> new Product(a.name != null ? a.name : b.name, a.text + "\n" + b.text, b.discount != null ? b.discount : a.discount, b.fee != null ? b.fee : a.fee, b.freeFrom != null ? b.freeFrom : a.freeFrom));
        }
        return out;
    }
}
