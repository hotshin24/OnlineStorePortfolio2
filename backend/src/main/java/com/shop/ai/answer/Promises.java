package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.Collection;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 고객에게 하는 영어의 말 가운데 자료에 그 말이 있을 때만 할 수 있는 것: 기능, 인증, 값 내림, 상품의 이름 */
final class Promises {

    private Promises() {}

    private static final Pattern CLAIM = Pattern.compile("(?i)\\b(water[- \\u2010-\\u2015]?(?:proof|resist|repel)|rain[- ]?proof|wind[- ]?proof|organic|recycl|sustainab|eco-?friendly|hypoallergenic|anti[- ]?bacterial|vegan|cruelty|certifi|handmade|hand-?made|half[- ]price|on sale|clearance|best[- ]?sell|limited edition|machine[- ]wash|wrinkle[- ]free|scratch[- ]proof)"),
            NAME = Pattern.compile("\\b((?:[A-Z][A-Za-z'-]+ ){1,4}(?:Coat|Trench|Parka|Jacket|Blazer|Knit|Sweater|Cardigan|Shirt|Blouse|Dress|Skirt|Trousers|Pants|Jeans|Boots?|Loafers?|Mules?|Sneakers?|Bag|Tote|Scarf|Hat|Cap)s?)\\b");

    static boolean claim(String word) { return CLAIM.matcher(word).find(); }

    static boolean unfounded(String text, Collection<Outcome> evidence) {
        String data = null;
        for (Pattern p : new Pattern[]{CLAIM, NAME}) {
            Matcher m = p.matcher(text);
            while (m.find()) {
                if (data == null) {
                    StringBuilder b = new StringBuilder();
                    for (Outcome o : evidence) if (o.ok()) b.append(o.rows()).append(o.summary()).append(o.conditions()).append(' ').append(o.state());
                    data = flat(b.toString());
                }
                String said = flat(m.group(1));
                if (p == NAME) said = said.replaceAll("^(?:(?:the|our|this|that|a|an|try|meet|with|and|for|if|in|these|both|it|its|see|wear|pair|add) )+", "").replaceAll("s$", "");
                if (said.contains(" ") || p == CLAIM ? !data.contains(said) : false) return true;
            }
        }
        return false;
    }

    private static String flat(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[- \\u2010-\\u2015]+", " "); }
}
