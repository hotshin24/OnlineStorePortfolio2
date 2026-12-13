package com.shop.product.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * 고객 메뉴용 관리 분류 트리 한 칸 (화면 상품목록 ① 카테고리 메뉴, PC-352 A 구현 넘김, 구현 IM-350 A).
 * 이름은 고객 화면이 영문이라 영문 이름을 쓰고(IM-345 B), styleCnt는 그 채널에 지금 보이는 스타일 수(하위 분류 포함)다.
 */
public class CategoryNode {
    public Long categoryId;
    public Integer level;
    public String pathKey;
    public String parentPathKey;
    public String name;
    public String nameKo;
    public Integer sortSn;
    public long styleCnt;
    public List<CategoryNode> children = new ArrayList<>();
}
