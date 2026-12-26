package com.shop.product.service;

import com.shop.product.domain.FabricRows.StyleFabric;

import java.util.*;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;

/**
 * 확인한 원단에서 고객이 보는 소재 글을 만든다 (원단 확정표 4장). DB를 읽지 않는다.
 * 한 자리(구성품, 부위)에 그 컬러의 줄이 있으면 그것만, 없으면 모든 컬러의 줄을 쓴다.
 * 어느 컬러의 어느 구성품이든 겉감이 확인되지 않았으면 null이고 지금의 소재 글을 그대로 보인다.
 */
final class MaterialText {

    private static final List<String> PARTS = List.of("SHELL", "LINING", "FILLING", "TRIM");

    private MaterialText() {}

    /**
     * @param rows   쓸 줄 (확인했고 물러나지 않음)
     * @param colors 컬러 번호 → 표시 이름, 보이는 순서대로
     * @param pieces 구성품 번호 → 이름. 단품과 묶음은 {1: ""}
     * @param name   (공통코드 그룹, 코드) → 이름
     */
    static String of(List<StyleFabric> rows, Map<Long, String> colors, Map<Integer, String> pieces, BinaryOperator<String> name) {
        if (rows.isEmpty() || colors.isEmpty()) return null;
        Map<String, List<String>> byText = new LinkedHashMap<>();   // 소재 글 → 그렇게 쓰는 컬러
        for (Map.Entry<Long, String> c : colors.entrySet()) {
            List<String> texts = new ArrayList<>();
            for (Map.Entry<Integer, String> p : pieces.entrySet()) {
                List<String> parts = new ArrayList<>();
                for (String part : PARTS) {
                    List<StyleFabric> slot = rows.stream().filter(r -> r.pieceSn.equals(p.getKey()) && part.equals(r.fabricPartCd)).toList();
                    List<StyleFabric> own = slot.stream().filter(r -> c.getKey().equals(r.styleColorId)).toList();
                    List<StyleFabric> use = (own.isEmpty() ? slot.stream().filter(r -> r.styleColorId == null) : own.stream()).filter(r -> "Y".equals(r.noticeIncludedYn)).toList();
                    if ("SHELL".equals(part) && use.isEmpty()) return null;
                    use.forEach(r -> parts.add(line(r, name)));
                }
                texts.add((p.getValue().isEmpty() ? "" : p.getValue() + ": ") + String.join(" / ", parts));
            }
            byText.computeIfAbsent(String.join(", ", texts), k -> new ArrayList<>()).add(c.getValue());
        }
        if (byText.size() == 1) return byText.keySet().iterator().next();
        return byText.entrySet().stream().map(e -> "[" + String.join(", ", e.getValue()) + "] " + e.getKey()).collect(Collectors.joining(" "));
    }

    private static String line(StyleFabric r, BinaryOperator<String> name) {
        String part = r.fabricPartNm == null ? name.apply("FABRIC_PART", r.fabricPartCd) : r.fabricPartNm;
        String fibers = Compositions.read(r.noticeCompositionJson).stream().map(p -> name.apply("FIBER", p.fiber()) + " " + p.rate() + "%").collect(Collectors.joining(", "));
        return part + " " + fibers + period(r.applyStartManufacturedYm, r.applyEndManufacturedYm);
    }

    private static String period(String from, String to) {
        if (from == null && to == null) return "";
        if (from == null) return " (" + ym(to) + " 제조까지)";
        return " (" + ym(from) + (to == null ? " 제조부터)" : "~" + ym(to) + " 제조)");
    }

    private static String ym(String v) {
        return v.substring(0, 4) + "-" + v.substring(4);
    }
}
