package com.shop.ai.search;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 말로 고른 것 하나를 서버가 실제 상품과 견준 결과 (AI-100 A). 값은 모두 서버가 읽은 것이다.
 *
 * @param needs   고객이 말하거나 고른 것으로 확인하지 못한 것: PRODUCT, COLOR, SIZE, QTY. 비어 있을 때만 바로 담는다
 * @param problem SOLD_OUT, LIMIT, NOT_FOUND. 없으면 null
 * @param asked   고객이 담아 달라고 했는가 (이어진 대화면 앞에서 한 것까지)
 * @param skuId   컬러와 사이즈가 하나로 정해졌을 때만
 * @param colors  고를 수 있는 컬러 이름, sizes는 살 수 있는 사이즈
 */
public record BagPick(String styleNo, String styleNm, String colorCd, String color, String size, Long skuId, int qty, List<String> needs, String problem, boolean asked, List<String> colors, List<String> sizes) {

    /** 다음 말까지 이어 갈 것: 고객이 확인해 준 값만. 확인하지 못한 값은 null이다. 답에 함께 암호화해 저장한다 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Pending(String styleNo, String colorCd, String size, Integer qty) {}

    public boolean ready() { return asked && needs.isEmpty() && problem == null && skuId != null; }

    /** 담아 달라고 했는데 아직 정해지지 않은 것이 있을 때만 */
    public Pending pending() {
        if (!asked || needs.isEmpty() || needs.contains("PRODUCT")) return null;
        return new Pending(styleNo, needs.contains("COLOR") ? null : colorCd, needs.contains("SIZE") ? null : size, needs.contains("QTY") ? null : qty);
    }

    /** 바로 담지 못할 때 되묻는 말. 음성 막대 안의 말은 한국어다 (AI-261) */
    public String question() {
        if (problem != null) return switch (problem) {
            case "SOLD_OUT" -> size == null ? "지금 살 수 있는 상품이 아니에요." : size + " 사이즈는 품절이에요." + (sizes.isEmpty() ? "" : " 지금은 " + String.join(", ", sizes) + " 사이즈가 있어요.");
            case "LIMIT" -> "한 번에 살 수 있는 수량보다 많아요. 수량을 줄여 주세요.";
            default -> "그 색이나 사이즈를 찾지 못했어요. 화면에서 골라 주세요.";
        };
        if (needs.contains("PRODUCT")) return "어떤 상품을 담을까요? 몇 번째 상품인지 말해 주세요.";
        if (needs.contains("COLOR")) return "색은 무엇으로 할까요? " + String.join(", ", colors) + " 중에 골라 주세요.";
        if (needs.contains("SIZE")) return "사이즈는 무엇으로 할까요? " + String.join(", ", sizes) + " 중에 골라 주세요.";
        return "몇 개 담을까요?";
    }
}
