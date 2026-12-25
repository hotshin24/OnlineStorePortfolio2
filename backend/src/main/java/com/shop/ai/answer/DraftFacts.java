package com.shop.ai.answer;

import com.shop.ai.agent.CopyCheck;
import com.shop.ai.search.Materials;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 상품 문구 초안을 등록된 사실과 맞춰 본다 (상품등록-1, 상품등록-4). 근거는 상품 고시, 이름, 분류뿐이다: 앞서 적어 둔 문구는 승인되지 않은 글일 수 있어 근거로 치지 않는다.
 * 옳고 그름은 낱말만으로 정할 수 없으므로 초안을 지우지 않고 사람이 확인할 말을 알린다.
 */
final class DraftFacts {

    private final String facts;
    /** 초안을 쓸 재료가 없을 때 고객 대신 담당자에게 보일 말, 있으면 null */
    final String notReady;

    private DraftFacts(String facts, String notReady) {
        this.facts = facts;
        this.notReady = notReady;
    }

    static DraftFacts of(Collection<Outcome> outcomes) {
        StringBuilder facts = new StringBuilder();
        boolean read = false, material = false;
        Set<String> missing = new LinkedHashSet<>();
        for (Outcome o : outcomes) if (o.ok() && o.tool().equals("style_info")) for (Map<String, Object> r : o.rows()) {
            read = true;
            for (String k : List.of("notice", "styleNm", "category")) if (r.get(k) != null) facts.append(r.get(k)).append('\n');
            if (r.get("notice") instanceof Map<?, ?> n) material |= n.entrySet().stream().anyMatch(e -> e.getKey().toString().contains("소재") && e.getValue() != null && !e.getValue().toString().isBlank());
            if (r.get("missing") instanceof Collection<?> l) l.forEach(x -> missing.add(x.toString()));
        }
        String not = !read ? "상품의 등록 내용을 읽지 않아 초안을 보이지 않습니다. 상품 상세 화면에서 다시 부탁해 주세요."
                : !material ? "상품 고시의 소재가 비어 있어 초안을 만들지 않았습니다. 먼저 채울 항목: " + (missing.isEmpty() ? "소재" : String.join(", ", missing)) : null;
        return new DraftFacts(facts.toString(), not);
    }

    /** 등록된 사실에 없는 소재와 나라, 근거를 확인할 말(waterproof, the best). 초안의 글자 그대로 */
    List<String> toCheck(String draft) {
        Set<String> out = new LinkedHashSet<>(Materials.unsupported(draft, facts));
        String known = facts.toLowerCase(Locale.ROOT);
        for (Map<String, Object> f : CopyCheck.scan(Map.of("draft", draft))) {
            String word = f.get("word").toString().toLowerCase(Locale.ROOT);
            if (!known.contains(word)) out.add(word);
        }
        for (String iso : Locale.getISOCountries()) {
            Locale l = Locale.of("", iso);
            String en = l.getDisplayCountry(Locale.ENGLISH);
            if (Pattern.compile("\\b" + Pattern.quote(en) + "\\b").matcher(draft).find() && !known.contains(en.toLowerCase(Locale.ROOT)) && !known.contains(l.getDisplayCountry(Locale.KOREAN))) out.add(en);
        }
        return new ArrayList<>(out);
    }
}
