package com.shop.ai.search;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 낱말 점수 (BM25). 상품의 글에 드문 낱말이 있을수록, 글이 짧을수록 높다. 색인 없이 걸러진 상품만 셈한다.
 * ponytail: 글자가 같은 낱말만 안다(영어 복수형의 s만 뗌). 뜻이 비슷한 말은 의미 점수가 맡는다
 */
final class WordOrder implements HitOrder {

    private static final double K = 1.2, B = 0.75;
    /** 상품을 가르지 못하는 말 */
    private static final Set<String> STOP = Set.of("a", "an", "and", "as", "at", "for", "from", "i", "in", "is", "it", "me", "my", "of", "on", "or", "something", "that", "the", "this", "to", "wear", "with", "clothe", "outfit");

    static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            String x = w.length() > 3 && w.endsWith("s") && !w.endsWith("ss") ? w.substring(0, w.length() - 1) : w;
            if (!x.isEmpty() && !STOP.contains(x)) out.add(x);
        }
        return out;
    }

    @Override
    public double[] scores(String wish, List<Doc> docs) {
        Set<String> asked = new java.util.TreeSet<>(words(wish));   // 더하는 차례가 늘 같아야 점수의 끝자리까지 같다
        List<Map<String, Integer>> counts = new ArrayList<>();
        Map<String, Integer> has = new HashMap<>();
        double total = 0;
        int[] length = new int[docs.size()];
        for (int i = 0; i < docs.size(); i++) {
            List<String> w = words(docs.get(i).text());
            Map<String, Integer> n = new HashMap<>();
            w.forEach(x -> n.merge(x, 1, Integer::sum));
            new HashSet<>(w).forEach(x -> has.merge(x, 1, Integer::sum));
            counts.add(n);
            total += length[i] = w.size();
        }
        double average = docs.isEmpty() || total == 0 ? 1 : total / docs.size();
        double[] out = new double[docs.size()];
        for (int i = 0; i < out.length; i++) for (String q : asked) {
            int f = counts.get(i).getOrDefault(q, 0), d = has.getOrDefault(q, 0);
            if (f > 0) out[i] += Math.log(1 + (docs.size() - d + 0.5) / (d + 0.5)) * f * (K + 1) / (f + K * (1 - B + B * length[i] / average));
        }
        return out;
    }
}
