package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswer.Action;
import com.shop.ai.answer.AiAnswer.Product;
import com.shop.ai.search.BagPick;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.SearchAnswer;
import java.util.List;

/** 음성 쇼핑의 문장은 서버가 만들고, 모델은 검증된 상품 번호와 동작만 고른다. */
final class VoiceWords {
    private VoiceWords() {}

    static AiAnswer answer(List<Product> selected, ProductSearch.Result found, List<Action> actions, BagPick pick, boolean invalidAction) {
        List<Product> products = (selected.isEmpty() && found != null
                ? found.hits().stream().limit(ProductSearch.SHOWN).map(h -> new Product(h.styleNo(), "", h.colorCd())).toList()
                : selected.stream().map(p -> new Product(p.styleNo(), "", p.colorCd())).toList());
        String text = "어떤 상품을 찾으세요? 분류, 색상, 사이즈나 가격을 말해 주세요.";
        if (found != null) text = products.isEmpty() ? "조건에 맞는 상품을 찾지 못했어요. 조건을 바꿔 말씀해 주세요." : "조회한 상품을 보여 드릴게요. 몇 번째 상품을 볼까요?";
        if (!products.isEmpty() && found == null) text = "조회한 상품을 화면에서 확인해 주세요.";
        if (!actions.isEmpty()) text = String.join(" ", actions.stream().map(a -> switch (a.type()) {
            case "OPEN_BAG" -> "장바구니 화면을 열게요.";
            case "OPEN_CHECKOUT" -> "결제 화면을 열게요. 주문은 화면에서 직접 눌러 주세요.";
            case "OPEN_PRODUCT" -> "상품 화면을 열게요.";
            case "HIGHLIGHT" -> "고른 상품을 표시할게요.";
            case "SELECT_COLOR" -> "고른 색상을 표시할게요.";
            case "SELECT_SIZE" -> "고른 사이즈를 표시할게요.";
            case "ADD_TO_BAG" -> "담을게요.";
            default -> "화면에서 확인해 주세요.";
        }).distinct().toList());
        if (invalidAction) text = "그 일은 말로 할 수 없어요. 화면에서 직접 눌러 주세요.";
        if (pick != null && pick.asked() && !pick.ready()) text = pick.question();
        return new AiAnswer(text, List.of(), List.of(), List.of(), List.of(), products, List.of(), invalidAction ? List.of("화면 동작") : List.of(),
                found == null ? null : SearchAnswer.search(found, products.stream().map(Product::styleNo).toList(), found.hits().size()),
                found == null ? null : SearchAnswer.offered(found), actions, pick == null ? null : pick.pending(), null, null, null, null, null);
    }
}
