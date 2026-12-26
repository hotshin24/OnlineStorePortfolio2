package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 질문에 적힌 수가 조회한 값과 다를 때 서버가 적는 한 줄 (HX-34) */
final class Premise {

    private Premise() {}

    static String note(String asked, Collection<Outcome> evidence) {
        String found = asked.endsWith("장") || asked.endsWith("개") || asked.endsWith("벌") ? stock(evidence) : null;
        return "질문에 적힌 " + asked + (last(asked) ? "은" : "는") + " 조회한 자료에 없는 수입니다." + (found == null ? "" : " " + found);
    }

    /** 상품 하나의 재고를 다 읽었을 때만 합계를 적는다. 여러 상품이거나 잘린 조회면 어느 값과 견줄지 알 수 없다 */
    private static String stock(Collection<Outcome> evidence) {
        List<Outcome> l = evidence.stream().filter(o -> o.ok() && o.tool().equals("stock_search") && !o.truncated() && !o.rows().isEmpty()).toList();
        if (l.size() != 1 || l.getFirst().args() != null && (l.getFirst().args().containsKey("soldOut") || l.getFirst().args().containsKey("low"))) return null;
        List<Map<String, Object>> rows = l.getFirst().rows();
        if (rows.stream().map(r -> r.get("styleNo")).distinct().count() != 1 || rows.stream().anyMatch(r -> !(r.get("orderableQty") instanceof Number))) return null;
        BigDecimal sum = rows.stream().map(r -> new BigDecimal(r.get("orderableQty").toString())).reduce(BigDecimal.ZERO, BigDecimal::add);
        return "조회한 값은 주문 가능 재고 " + String.format("%,d", sum.longValue()) + "장" + (l.getFirst().warehouses() != null && l.getFirst().warehouses().all() ? "" : "(담당 창고)") + "입니다.";
    }

    private static boolean last(String s) {
        char c = s.charAt(s.length() - 1);
        return c == '%' ? false : c >= 0xAC00 && c <= 0xD7A3 ? (c - 0xAC00) % 28 != 0 : "013678".indexOf(c) >= 0;
    }
}
