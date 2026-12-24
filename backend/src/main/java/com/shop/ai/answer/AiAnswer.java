package com.shop.ai.answer;

import java.util.List;

/** 화면에 주는 답 (교차검토 3-1). 표의 값, 링크, 출처는 서버가 채운 것이고 모델이 쓴 값이 아니다 */
public record AiAnswer(String text, List<Table> tables, List<Link> links, List<String> checkPoints, List<Draft> drafts,
                       List<Product> products, List<Source> sources, List<String> missingParts) {

    public record Table(String title, List<String> columns, List<List<String>> rows) {}

    public record Link(String label, String path) {}

    public record Draft(String field, String label, String value) {}

    /** 저장하는 것은 품번과 까닭뿐. 화면에 줄 때 지금의 상품 카드로 바꾼다 */
    public record Product(String styleNo, String why) {}

    public record Source(String label, String path, String readAt) {}
}
