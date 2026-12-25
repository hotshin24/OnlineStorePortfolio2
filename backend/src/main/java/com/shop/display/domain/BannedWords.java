package com.shop.display.domain;

import java.text.Normalizer;
import java.util.*;

/**
 * 글에서 금칙어를 찾는다 (PM-419 A, IM-1421 A). 정당한 불만을 막지 않는 것이 먼저라, 말과 말을 넓게 붙여 찾지 않는다.
 * 글을 글자와 숫자가 아닌 것(띄어쓰기, 문장 부호)에서 나눈 조각으로 본다. "다시 발라 봤어요"를 붙여 읽어 욕설로 보지 않으려는 것이다.
 * "시 발"처럼 한 글자씩 떼어 피한 것은 조각을 이은 것이 금칙어와 꼭 같을 때만 찾는다.
 */
public final class BannedWords {

    public enum Method { EXACT_WORD, CONTAINS }

    /** keyword는 관리자가 적은 그대로. 여러 낱말이면("카톡 문의 주세요") 띄어쓰기를 다르게 한 글에서도 찾는다 */
    public record Rule(long id, String keyword, Method method, List<String> exceptions) {}

    /** matched는 글에 적힌 조각. 고객에게 어느 말이 걸렸는지 보여 준다 */
    public record Hit(long id, String keyword, String matched) {}

    private static final char CUT = '\n';

    private BannedWords() {}

    /** 같은 말인지 견줄 때 쓰는 모양: 전각을 반각으로, 소문자로, 글자와 숫자만 */
    public static String normalize(String s) {
        return String.join("", pieces(s));
    }

    public static List<Hit> find(String text, Collection<Rule> rules) {
        List<String> pieces = pieces(text);
        if (pieces.isEmpty()) return List.of();
        List<Hit> hits = new ArrayList<>();
        for (Rule r : rules) {
            String m = match(pieces, r);
            if (m != null) hits.add(new Hit(r.id(), r.keyword(), m));
        }
        return hits;
    }

    private static String match(List<String> pieces, Rule r) {
        String word = normalize(r.keyword());
        if (word.isEmpty()) return null;
        List<String> except = r.exceptions() == null ? List.of() : r.exceptions().stream().map(BannedWords::normalize).filter(e -> !e.isEmpty())
                .sorted(Comparator.comparingInt(String::length).reversed()).toList();
        boolean contains = r.method() == Method.CONTAINS;
        if (contains) {
            for (String p : pieces) if (cut(p, except).contains(word)) return p;
        }
        boolean phrase = contains && pieces(r.keyword()).size() > 1;   // 여러 낱말로 된 말은 끝에 조사가 붙어도 찾는다
        for (int i = 0; i < pieces.size(); i++) {
            StringBuilder joined = new StringBuilder();
            for (int j = i; j < pieces.size() && joined.length() < word.length(); j++) {
                joined.append(pieces.get(j));
                String s = joined.toString();
                if (s.equals(word) || phrase && s.startsWith(word)) {
                    String seen = String.join(" ", pieces.subList(i, j + 1));
                    if (!except.contains(s)) return seen;
                }
            }
        }
        return null;
    }

    private static String cut(String piece, List<String> except) {
        for (String e : except) piece = piece.replace(e, String.valueOf(CUT));
        return piece;
    }

    static List<String> pieces(String s) {
        if (s == null) return List.of();
        String t = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        t.codePoints().forEach(c -> {
            if (Character.isLetterOrDigit(c)) b.appendCodePoint(c);
            else if (Character.getType(c) != Character.FORMAT && !b.isEmpty()) {   // 보이지 않는 글자를 끼워 넣은 것은 없는 것으로 본다
                out.add(b.toString());
                b.setLength(0);
            }
        });
        if (!b.isEmpty()) out.add(b.toString());
        return out;
    }
}
