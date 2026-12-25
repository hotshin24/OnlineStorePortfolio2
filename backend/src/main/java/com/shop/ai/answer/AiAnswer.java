package com.shop.ai.answer;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.shop.ai.search.BagPick;
import com.shop.ai.search.SearchAnswer.Choices;
import com.shop.ai.search.SearchAnswer.Search;

import java.util.List;

/** 화면에 주는 답 (교차검토 3-1). 표의 값, 링크, 출처는 서버가 채운 것이고 모델이 쓴 값이 아니다 */
public record AiAnswer(String text, List<Table> tables, List<Link> links, List<String> checkPoints, List<Draft> drafts,
                       List<Product> products, List<Source> sources, List<String> missingParts,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Search search, @JsonInclude(JsonInclude.Include.NON_NULL) Choices choices,
                       @JsonInclude(JsonInclude.Include.NON_NULL) List<Action> actions, @JsonInclude(JsonInclude.Include.NON_NULL) BagPick.Pending pending) {

    public AiAnswer(String text, List<Table> tables, List<Link> links, List<String> checkPoints, List<Draft> drafts, List<Product> products, List<Source> sources, List<String> missingParts, Search search, Choices choices) {
        this(text, tables, links, checkPoints, drafts, products, sources, missingParts, search, choices, null, null);
    }

    /** 상품 찾기가 아닌 답 */
    public AiAnswer(String text, List<Table> tables, List<Link> links, List<String> checkPoints, List<Draft> drafts, List<Product> products, List<Source> sources, List<String> missingParts) {
        this(text, tables, links, checkPoints, drafts, products, sources, missingParts, null, null);
    }

    public record Table(String title, List<String> columns, List<List<String>> rows) {}

    public record Link(String label, String path) {}

    public record Draft(String field, String label, String value) {}

    /** 저장하는 것은 품번, 까닭, 조건에 맞은 컬러 코드뿐. 화면에 줄 때 지금의 상품 카드로 바꾼다 */
    public record Product(String styleNo, String why, @JsonInclude(JsonInclude.Include.NON_NULL) String colorCd) {
        public Product(String styleNo, String why) { this(styleNo, why, null); }
    }

    public record Source(String label, String path, String readAt) {}

    /**
     * 화면이 할 동작 (음성 쇼핑). 주문, 결제, 동의, 주소 입력은 없다. 값은 서버가 채운다.
     *
     * @param needs 담기에서 고객이 말하거나 고른 것으로 확인하지 못한 것. 비어 있지 않으면 화면이 바로 담지 않고 단추로 묻는다 (AI-100 A)
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Action(String type, String styleNo, String colorCd, Long skuId, Integer qty, List<String> needs) {}
}
