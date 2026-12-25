package com.shop.ai.answer;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.shop.ai.search.SearchAnswer.Choices;
import com.shop.ai.search.SearchAnswer.Search;

import java.util.List;

/** 화면에 주는 답 (교차검토 3-1). 표의 값, 링크, 출처는 서버가 채운 것이고 모델이 쓴 값이 아니다 */
public record AiAnswer(String text, List<Table> tables, List<Link> links, List<String> checkPoints, List<Draft> drafts,
                       List<Product> products, List<Source> sources, List<String> missingParts,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Search search, @JsonInclude(JsonInclude.Include.NON_NULL) Choices choices, @JsonInclude(JsonInclude.Include.NON_NULL) Meeting meeting,
                       @JsonInclude(JsonInclude.Include.NON_NULL) List<AiPhrases.Pick> picks) {

    /** 모델이 고른 항목 (AI-141 B). text는 그 항목으로 서버가 쓴 문장이고, 고른 것은 맞게 골랐는지 재려고 함께 둔다 */
    public AiAnswer withPicks(List<AiPhrases.Pick> p) { return new AiAnswer(text, tables, links, checkPoints, drafts, products, sources, missingParts, search, choices, meeting, p); }

    /** 운영 회의실의 보고서 */
    public AiAnswer(String text, List<Table> tables, List<Link> links, List<String> checkPoints, List<Draft> drafts, List<Product> products, List<Source> sources, List<String> missingParts, Search search, Choices choices, Meeting meeting) {
        this(text, tables, links, checkPoints, drafts, products, sources, missingParts, search, choices, meeting, null);
    }

    /** 회의실이 아닌 답 */
    public AiAnswer(String text, List<Table> tables, List<Link> links, List<String> checkPoints, List<Draft> drafts, List<Product> products, List<Source> sources, List<String> missingParts, Search search, Choices choices) {
        this(text, tables, links, checkPoints, drafts, products, sources, missingParts, search, choices, null);
    }

    /** 상품 찾기가 아닌 답 */
    public AiAnswer(String text, List<Table> tables, List<Link> links, List<String> checkPoints, List<Draft> drafts, List<Product> products, List<Source> sources, List<String> missingParts) {
        this(text, tables, links, checkPoints, drafts, products, sources, missingParts, null, null, null);
    }

    /** @param rowPaths 줄마다 그 건의 상세 화면 주소 (AI-123). 서버가 번호로 만든다. 열 화면이 없는 줄은 null이고, 하나도 없으면 칸을 두지 않는다 */
    public record Table(String title, List<String> columns, List<List<String>> rows, @JsonInclude(JsonInclude.Include.NON_NULL) List<String> rowPaths) {
        public Table(String title, List<String> columns, List<List<String>> rows) { this(title, columns, rows, null); }
    }

    public record Link(String label, String path) {}

    public record Draft(String field, String label, String value) {}

    /** 저장하는 것은 품번, 까닭, 조건에 맞은 컬러 코드뿐. 화면에 줄 때 지금의 상품 카드로 바꾼다 */
    public record Product(String styleNo, String why, @JsonInclude(JsonInclude.Include.NON_NULL) String colorCd) {
        public Product(String styleNo, String why) { this(styleNo, why, null); }
    }

    /**
     * 운영 회의실의 종합 보고서에만 (켜기-회의 A). 모두 서버가 조회 결과에서 만든 것이다
     * @param conflicts   판단이 갈리는 상품
     * @param notCompared 자료가 모자라 견주지 못한 것과 까닭. 비었다고 갈등이 없다는 뜻이 아니다
     * @param basis       부분마다 무엇을 기준으로 읽었는지
     * @param order       결과를 낸 도우미의 코드, 보일 차례 (AI-142 B)
     */
    public record Meeting(List<Conflict> conflicts, List<String> notCompared, List<Basis> basis, List<String> order) {}

    public record Conflict(String styleNo, String pair, List<Side> sides) {}

    public record Side(String agent, String fact) {}

    public record Basis(String agent, String what, String period, String scope, String readAt, boolean whole) {}

    public record Source(String label, String path, String readAt) {}
}
