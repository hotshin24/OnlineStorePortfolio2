package com.shop.product.search;

import java.util.List;

/** 고객이 적은 낱말 하나와 그 뜻들. 뜻 가운데 하나라도 맞으면 이 낱말은 맞은 것이다 */
public record SearchTerm(String word, boolean known, List<Meaning> meanings) {

    /**
     * @param nameRegex       상품 이름에서 찾을 것. 없으면 null
     * @param nameCategoryIds 이름으로 찾을 때 볼 분류. 비었으면 가리지 않는다. 종류를 말하는 낱말만 가린다: "셔츠"에 셔츠 원피스, "로퍼"에 로퍼 백이 나오지 않게
     * @param mainCategoryIds 낱말이 가리키는 분류 (3점)
     * @param nearCategoryIds 넓게 본 분류 (2점)
     * @param families        컬러 계열 (3점)
     * @param colorRegex      컬러 이름에서 찾을 것 (3점)
     * @param colorWordRegex  계열은 다르지만 컬러 이름에 그 색이 든 것 (2점)
     * @param anyLike         사전에 없는 한글 낱말: 띄어쓰기를 뺀 이름에서 찾는다
     */
    public record Meaning(String nameRegex, List<Long> nameCategoryIds, List<Long> mainCategoryIds, List<Long> nearCategoryIds, List<String> families, String colorRegex,
                          String colorWordRegex, String anyLike) {}
}
